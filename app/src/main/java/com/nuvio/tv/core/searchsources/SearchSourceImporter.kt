package com.nuvio.tv.core.searchsources

import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.core.searchsources.SearchDefinition.Companion.fields
import com.nuvio.tv.core.searchsources.SearchDefinition.Companion.text
import com.nuvio.tv.data.repository.isTrackingAddon
import com.nuvio.tv.domain.repository.AddonRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request

/** What a pasted link led to. */
sealed interface ImportResult {
    /** [skipped] counts the list's entries that could not be read or used. */
    data class Sources(val sources: List<SearchSource>, val skipped: Int) : ImportResult
    data class Addon(val name: String) : ImportResult
    enum class Problem : ImportResult { INVALID_LINK, UNREACHABLE, NOT_A_SOURCE, TRACKING_ADDON }
}

/**
 * Reads a link the user gives: a search definition, a list of them, or a stream addon. Neovio has no
 * such link of its own, and only reads the one given, when asked.
 */
@Singleton
class SearchSourceImporter @Inject constructor(
    private val http: SearchHttp,
    private val settings: SearchSourceSettings,
    private val addons: AddonRepository
) {
    /** Saves what [link] leads to for the active profile, everything in a list at once. */
    suspend fun import(link: String): ImportResult {
        val url = address(link) ?: return ImportResult.Problem.INVALID_LINK
        val answer = try { http.text(Request.Builder().url(url).build()) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { return ImportResult.Problem.UNREACHABLE }
        val content = try { SearchDefinition.yaml(answer) } catch (_: Exception) { emptyMap() }
        if (content["resources"] is List<*> && content["id"].text() != null) return addon(url)
        val entries = (content["engines"] ?: content["sources"]) as? List<*>
        val result = when {
            entries != null -> list(url, entries)
            content["api"] != null -> ImportResult.Sources(listOfNotNull(source(answer, url)), 0)
            else -> return ImportResult.Problem.NOT_A_SOURCE
        }
        if (result.sources.isEmpty()) return ImportResult.Problem.NOT_A_SOURCE
        settings.update { it.with(result.sources) }
        return result
    }

    private suspend fun addon(url: HttpUrl): ImportResult {
        val base = url.toString()
        val addon = (addons.fetchAddon(base) as? NetworkResult.Success)?.data ?: return ImportResult.Problem.UNREACHABLE
        // One that is told what is watched needs the question the Addons screen asks.
        if (addon.isTrackingAddon) return ImportResult.Problem.TRACKING_ADDON
        addons.addAddon(base)
        return ImportResult.Addon(addon.name)
    }

    private suspend fun list(url: HttpUrl, entries: List<*>): ImportResult.Sources = coroutineScope {
        val permits = Semaphore(PARALLEL)
        val paths = entries.mapNotNull { entry ->
            entry as? String ?: entry.fields().let { it["url"] ?: it["path"] ?: it["file"] }.text()
        }.take(SearchSourceConfiguration.MAX_SOURCES)
        val sources = paths.map { path ->
            async { permits.withPermit { places(url, path).firstNotNullOfOrNull { read(it) } } }
        }.awaitAll().filterNotNull().distinctBy { it.id }
        ImportResult.Sources(sources, entries.size - sources.size)
    }

    private suspend fun read(url: HttpUrl): SearchSource? = try { source(http.text(Request.Builder().url(url).build()), url) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { null }

    internal companion object {
        private const val PARALLEL = 6

        fun source(text: String, url: HttpUrl): SearchSource? = try {
            val definition = SearchDefinition.parse(text)
            SearchSource("definition:${definition.id}", definition.name, SearchSourceKind.DEFINITION, url.toString(), definition = text)
        } catch (_: Exception) { null }

        /** Where a list's entry can be: its path counts from the list's own folder, or from the folder above it. */
        fun places(list: HttpUrl, path: String): List<HttpUrl> =
            listOfNotNull(list.resolve(path), list.resolve(path.trimEnd('/').substringAfterLast('/'))).distinct()

        /** [link] as the address of a file: a page on GitHub or GitLab that shows a file or folder becomes the file itself. */
        fun address(link: String): HttpUrl? {
            val text = link.trim().replace(Regex("^stremio://", RegexOption.IGNORE_CASE), "https://")
            if (text.isEmpty() || text.any { it.isWhitespace() }) return null
            val url = (if (text.contains("://")) text else "https://$text").toHttpUrlOrNull() ?: return null
            val parts = url.pathSegments.filter { it.isNotEmpty() }
            fun raw(host: String, segments: List<String>, folder: Boolean) = HttpUrl.Builder().scheme("https").host(host).apply {
                segments.forEach(::addPathSegment)
                if (folder) addPathSegment(LIST_FILE)
            }.build()
            if (url.host == "github.com" && parts.size >= 4 && parts[2] in setOf("blob", "tree", "raw")) {
                return raw("raw.githubusercontent.com", parts.take(2) + parts.drop(3), folder = parts[2] == "tree")
            }
            val marker = parts.indexOf("-")
            if (url.host.startsWith("gitlab.") && marker >= 2 && parts.size > marker + 2 && parts[marker + 1] in setOf("blob", "tree")) {
                return raw(url.host, parts.take(marker + 1) + "raw" + parts.drop(marker + 2), folder = parts[marker + 1] == "tree")
            }
            return url
        }

        private const val LIST_FILE = "metadata.yaml"
    }
}
