package com.nuvio.tv.ui.screens.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.R
import com.nuvio.tv.core.network.OutsideService
import com.nuvio.tv.core.network.ServiceSwitches
import com.nuvio.tv.data.local.DebridSettingsDataStore
import com.nuvio.tv.data.local.MDBListSettingsDataStore
import com.nuvio.tv.data.local.PlayerSettingsDataStore
import com.nuvio.tv.data.local.TraktAuthDataStore
import com.nuvio.tv.data.mdblist.MdbListAuthStore
import com.nuvio.tv.data.mediaserver.ServerRepository
import com.nuvio.tv.data.simkl.SimklAuthRepository
import com.nuvio.tv.domain.repository.AddonRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import javax.inject.Inject

internal sealed interface ServiceTarget {
    data class Addon(val baseUrl: String) : ServiceTarget
    data class MediaServer(val connectionId: String) : ServiceTarget
    data class Outside(val service: OutsideService) : ServiceTarget
    data object SkipTimes : ServiceTarget
    data object ContentWarnings : ServiceTarget
}

/** [name] is null when [nameRes] gives it. [host] is never a full address, which can hold a key. */
internal data class ServiceRow(
    val target: ServiceTarget,
    val name: String?,
    @param:StringRes val nameRes: Int? = null,
    @param:StringRes val seesRes: Int,
    val host: String? = null,
    val isOn: Boolean
)

internal fun hostOnly(address: String): String? = address.toHttpUrlOrNull()?.host

@HiltViewModel
class ServicePrivacyViewModel @Inject constructor(
    private val addons: AddonRepository,
    private val servers: ServerRepository,
    private val playerSettings: PlayerSettingsDataStore,
    debrid: DebridSettingsDataStore,
    mdbListSettings: MDBListSettingsDataStore,
    mdbListAuth: MdbListAuthStore,
    trakt: TraktAuthDataStore,
    simkl: SimklAuthRepository
) : ViewModel() {
    private val addonRows = addons.getInstalledAddons().onStart { emit(emptyList()) }.map { installed ->
        installed.map {
            ServiceRow(
                ServiceTarget.Addon(it.baseUrl), it.displayName,
                seesRes = R.string.services_sees_addon, host = hostOnly(it.baseUrl), isOn = it.enabled
            )
        }
    }

    private val serverRows = servers.uiState.map { state ->
        state.connections.map {
            ServiceRow(
                ServiceTarget.MediaServer(it.id), it.name,
                seesRes = R.string.services_sees_server, host = hostOnly(it.address), isOn = it.enabled
            )
        }
    }

    private val connected = combine(
        debrid.settings, mdbListSettings.settings, mdbListAuth.state, trakt.isAuthenticated, simkl.state
    ) { debridSettings, mdbList, mdbListState, traktConnected, simklState ->
        buildSet {
            if (debridSettings.torboxApiKey.isNotBlank()) add(OutsideService.TORBOX)
            if (debridSettings.premiumizeApiKey.isNotBlank()) add(OutsideService.PREMIUMIZE)
            if (debridSettings.realDebridApiKey.isNotBlank()) add(OutsideService.REAL_DEBRID)
            if (mdbListState.isAuthenticated || mdbList.apiKey.isNotBlank()) add(OutsideService.MDBLIST)
            if (traktConnected) add(OutsideService.TRAKT)
            if (simklState.isAuthenticated) add(OutsideService.SIMKL)
            if (BuildConfig.TMDB_API_KEY.isNotBlank()) add(OutsideService.TMDB)
            add(OutsideService.YOUTUBE)
            add(OutsideService.GITHUB)
        }
    }

    private val serviceRows = combine(connected, ServiceSwitches.off) { services, off ->
        // One that is off stays listed even if it was disconnected meanwhile, so it can be turned on again.
        OutsideService.entries.filter { it in services || it.id in off }.map {
            ServiceRow(ServiceTarget.Outside(it), it.displayName, seesRes = it.seesRes(), isOn = it.id !in off)
        }
    }

    private val lookupRows = playerSettings.playerSettings.map {
        listOf(
            ServiceRow(
                ServiceTarget.SkipTimes, null, R.string.playback_skip_intro_online,
                R.string.services_sees_playing, isOn = it.skipIntroOnlineLookupEnabled
            ),
            ServiceRow(
                ServiceTarget.ContentWarnings, null, R.string.playback_parental_guide,
                R.string.services_sees_playing, isOn = it.parentalGuideEnabled
            )
        )
    }

    internal val rows: StateFlow<List<ServiceRow>> =
        combine(serviceRows, addonRows, serverRows, lookupRows) { a, b, c, d -> a + b + c + d }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        servers.ensureLoaded()
    }

    internal fun toggle(row: ServiceRow) {
        val on = !row.isOn
        viewModelScope.launch {
            when (val target = row.target) {
                is ServiceTarget.Addon -> addons.setAddonEnabled(target.baseUrl, on)
                is ServiceTarget.MediaServer -> servers.setEnabled(target.connectionId, on)
                is ServiceTarget.Outside -> ServiceSwitches.setOn(target.service, on)
                ServiceTarget.SkipTimes -> playerSettings.setSkipIntroOnlineLookupEnabled(on)
                ServiceTarget.ContentWarnings -> playerSettings.setParentalGuideEnabled(on)
            }
        }
    }
}

@StringRes
private fun OutsideService.seesRes(): Int = when (this) {
    OutsideService.TORBOX, OutsideService.PREMIUMIZE, OutsideService.REAL_DEBRID -> R.string.services_sees_debrid
    OutsideService.TRAKT, OutsideService.SIMKL, OutsideService.MDBLIST -> R.string.services_sees_tracker
    OutsideService.TMDB -> R.string.services_sees_details
    OutsideService.YOUTUBE -> R.string.services_sees_youtube
    OutsideService.GITHUB -> R.string.services_sees_github
}

/** One switch for each service the app can contact, with what that service sees while it is on. */
@Composable
internal fun ServicePrivacyCard(viewModel: ServicePrivacyViewModel = hiltViewModel()) {
    val rows by viewModel.rows.collectAsStateWithLifecycle()
    SettingsGroupCard(
        modifier = Modifier.fillMaxWidth(),
        title = stringResource(R.string.services_title),
        subtitle = stringResource(R.string.services_subtitle)
    ) {
        rows.forEach { row ->
            val sees = stringResource(row.seesRes)
            SettingsToggleRow(
                title = row.name ?: row.nameRes?.let { stringResource(it) }.orEmpty(),
                subtitle = when {
                    !row.isOn && row.seesRes == R.string.services_sees_debrid -> stringResource(R.string.services_off_debrid)
                    !row.isOn -> stringResource(R.string.services_off)
                    row.host != null -> "${row.host} · $sees"
                    else -> sees
                },
                checked = row.isOn,
                onToggle = { viewModel.toggle(row) }
            )
        }
    }
}
