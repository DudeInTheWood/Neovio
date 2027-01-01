package com.nuvio.tv.ui.screens.settings

import android.content.Context
import android.graphics.Bitmap
import android.widget.Toast
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.R
import com.nuvio.tv.core.qr.QrCodeGenerator
import com.nuvio.tv.core.searchsources.ImportResult
import com.nuvio.tv.core.searchsources.SearchDefinition
import com.nuvio.tv.core.searchsources.SearchHttpException
import com.nuvio.tv.core.searchsources.SearchSource
import com.nuvio.tv.core.searchsources.SearchSourceConfiguration
import com.nuvio.tv.core.searchsources.SearchSourceImporter
import com.nuvio.tv.core.searchsources.SearchSourceKind
import com.nuvio.tv.core.searchsources.SearchSourceService
import com.nuvio.tv.core.searchsources.SearchSourceSettings
import com.nuvio.tv.core.server.DeviceIpAddress
import com.nuvio.tv.core.server.PhoneSearchSource
import com.nuvio.tv.core.server.SearchSourceOutcome
import com.nuvio.tv.core.server.SearchSourcesConfigServer
import com.nuvio.tv.core.server.SearchSourcesPhoneSetup
import com.nuvio.tv.core.server.SearchSourcesWebPage
import com.nuvio.tv.core.server.UsenetSourcesWebPage
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/** A source with the server it asks, so that the user sees who learns what is searched. */
data class SearchSourceRow(val source: SearchSource, val host: String)

/** The QR code shown while a phone can add sources; [status] says how its last change went. */
data class SearchSourcesPhoneUiState(val url: String, val qrCode: Bitmap, val status: String? = null)

@HiltViewModel
class SearchSourcesViewModel @Inject constructor(
    @ApplicationContext context: Context,
    private val settings: SearchSourceSettings,
    private val importer: SearchSourceImporter,
    private val service: SearchSourceService
) : ViewModel() {
    private val context = UsenetSourcesWebPage.localized(context)

    val rows = settings.snapshots.map { (_, result) -> rows(result.getOrDefault(SearchSourceConfiguration())) }
        .flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val phoneState = MutableStateFlow<SearchSourcesPhoneUiState?>(null)
    val phone = phoneState.asStateFlow()
    private var server: SearchSourcesConfigServer? = null

    private val busyState = MutableStateFlow(false)
    val busy = busyState.asStateFlow()

    fun import(link: String, onDone: (SearchSourceOutcome) -> Unit) = run(onDone) { imported(link) }

    fun addServer(kind: SearchSourceKind, url: String, apiKey: String, onDone: (SearchSourceOutcome) -> Unit) =
        run(onDone) { serverAdded(kind, url, apiKey) }

    fun test(source: SearchSource, onDone: (SearchSourceOutcome) -> Unit) = run(onDone) { tested(source) }

    fun setEnabled(id: String, enabled: Boolean) = run({ if (!it.ok) toast(it.message) }) {
        saved("") { current -> current.copy(sources = current.sources.map { if (it.id == id) it.copy(enabled = enabled) else it }) }
    }

    fun remove(id: String) = run({ if (!it.ok) toast(it.message) }) { removed(id) }

    private fun run(onDone: (SearchSourceOutcome) -> Unit, block: suspend () -> SearchSourceOutcome) {
        if (!busyState.compareAndSet(expect = false, update = true)) return
        viewModelScope.launch {
            try { onDone(withContext(Dispatchers.IO) { block() }) } finally { busyState.value = false }
        }
    }

    private suspend fun imported(link: String): SearchSourceOutcome = try {
        when (val result = importer.import(link)) {
            is ImportResult.Sources -> {
                val added = context.resources.getQuantityString(R.plurals.search_sources_imported, result.sources.size, result.sources.size)
                good(if (result.skipped == 0) added else "$added " +
                    context.resources.getQuantityString(R.plurals.search_sources_skipped, result.skipped, result.skipped))
            }
            is ImportResult.Addon -> good(context.getString(R.string.search_sources_addon_added, result.name))
            ImportResult.Problem.INVALID_LINK -> bad(R.string.search_sources_invalid_link)
            ImportResult.Problem.UNREACHABLE -> bad(R.string.search_sources_unreachable)
            ImportResult.Problem.NOT_A_SOURCE -> bad(R.string.search_sources_not_a_source)
            ImportResult.Problem.TRACKING_ADDON -> bad(R.string.search_sources_tracking_addon)
        }
    } catch (e: CancellationException) { throw e } catch (_: Exception) { bad(R.string.search_sources_not_saved) }

    /** Saved only once the server answered with this key: a typo is easier to fix now than on a title. */
    private suspend fun serverAdded(kind: SearchSourceKind, url: String, apiKey: String): SearchSourceOutcome {
        val name = if (kind == SearchSourceKind.PROWLARR) "Prowlarr" else "Jackett"
        val address = SearchSource(name = name, kind = kind, url = url.trim(), apiKey = apiKey.trim()).let { it.copy(id = "server:${it.baseUrl}") }
        if (runCatching { address.validate() }.isFailure) return bad(R.string.search_sources_server_invalid)
        val test = tested(address)
        if (!test.ok) return test
        return saved(context.getString(R.string.search_sources_server_added, name)) { it.with(listOf(address)) }
    }

    private suspend fun tested(source: SearchSource): SearchSourceOutcome = try {
        good(context.getString(R.string.search_sources_test_ok, service.test(source)))
    } catch (e: SearchHttpException) {
        bad(if (e.code == 401 || e.code == 403) R.string.search_sources_test_key else R.string.search_sources_test_failed)
    } catch (e: kotlinx.coroutines.TimeoutCancellationException) { bad(R.string.search_sources_test_failed) }
    catch (e: CancellationException) { throw e }
    catch (_: Exception) { bad(R.string.search_sources_test_failed) }

    private fun removed(id: String) = saved(context.getString(R.string.search_sources_removed)) { current ->
        current.copy(sources = current.sources.filterNot { it.id == id })
    }

    private fun saved(message: String, change: (SearchSourceConfiguration) -> SearchSourceConfiguration): SearchSourceOutcome =
        try { settings.update(change = change); good(message) } catch (_: Exception) { bad(R.string.search_sources_not_saved) }

    private fun good(message: String) = SearchSourceOutcome(true, message)
    private fun bad(message: Int) = SearchSourceOutcome(false, context.getString(message))

    private fun rows(configuration: SearchSourceConfiguration) = configuration.sources.map { source ->
        SearchSourceRow(source, when (source.kind) {
            SearchSourceKind.DEFINITION -> runCatching { SearchDefinition.parse(source.definition).host }.getOrNull()
            else -> source.baseUrl?.host
        }.orEmpty())
    }

    fun startPhoneSetup() {
        val ip = DeviceIpAddress.get(context) ?: return toast(context.getString(R.string.error_network_required))
        stopPhoneSetup()
        val started = SearchSourcesConfigServer.startOnAvailablePort(PhoneSetup()) { SearchSourcesWebPage.html(context) }
            ?: return toast(context.getString(R.string.error_server_ports_unavailable))
        server = started
        val url = "http://$ip:${started.listeningPort}/?t=${started.token}"
        phoneState.value = SearchSourcesPhoneUiState(url, QrCodeGenerator.generate(url, 512))
    }

    fun stopPhoneSetup() {
        server?.stop()
        server = null
        phoneState.value = null
    }

    override fun onCleared() {
        stopPhoneSetup()
        super.onCleared()
    }

    private fun toast(message: String) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()

    /** Runs on the server's threads. */
    private inner class PhoneSetup : SearchSourcesPhoneSetup {
        override fun sources() = rows(runCatching { settings.read() }.getOrDefault(SearchSourceConfiguration()))
            .map { PhoneSearchSource(it.source.id, it.source.name, it.host) }

        override fun import(link: String) = shown { imported(link) }
        override fun addServer(kind: SearchSourceKind, url: String, apiKey: String) = shown { serverAdded(kind, url, apiKey) }
        override fun remove(id: String) = shown { removed(id) }
        override fun refused() = bad(R.string.usenet_phone_link_expired)

        private fun shown(block: suspend () -> SearchSourceOutcome): SearchSourceOutcome = runBlocking { block() }.also { outcome ->
            if (outcome.ok) phoneState.update { it?.copy(status = outcome.message) }
        }
    }
}
