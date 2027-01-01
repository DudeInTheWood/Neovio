package com.nuvio.tv.core.searchsources

import com.nuvio.tv.core.cloud.CloudLibraryFile
import com.nuvio.tv.core.cloud.CloudLibraryItem
import com.nuvio.tv.core.cloud.CloudLibraryItemType
import com.nuvio.tv.core.cloud.CloudLibraryPlaybackResult
import com.nuvio.tv.core.cloud.TorboxCloudLibraryProviderApi
import com.nuvio.tv.core.debrid.DebridProviders
import com.nuvio.tv.core.usenet.NewznabProtocol
import com.nuvio.tv.core.usenet.UsenetRelease
import com.nuvio.tv.core.usenet.UsenetSearchRequest
import com.nuvio.tv.data.local.DebridSettingsDataStore
import com.nuvio.tv.domain.model.DebridSettings
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.StreamBehaviorHints
import com.nuvio.tv.domain.model.StreamDebridCacheState
import com.nuvio.tv.domain.model.StreamDebridCacheStatus
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** A finished file in the user's Torbox account. */
internal data class AccountFile(val item: CloudLibraryItem, val file: CloudLibraryFile)

/** The files already in the user's Torbox account, listed with a title's other sources when their names say they are of it. */
@Singleton
class TorboxAccountFiles @Inject constructor(
    private val api: TorboxCloudLibraryProviderApi,
    private val settings: DebridSettingsDataStore,
    private val titles: TitleLookup
) {
    private class Listing(val apiKey: String, val at: Long, val items: List<CloudLibraryItem>)

    private val lock = Mutex()
    @Volatile private var listing: Listing? = null
    private val held = ConcurrentHashMap<String, Boolean>()
    private val changes = MutableStateFlow(0)

    /** Increments when another list of files was read, which can change what [has] answers. */
    val revision: StateFlow<Int> = changes.asStateFlow()

    /** The key of the Torbox account that plays links now; null without one. */
    val account: Flow<String?> = settings.settings.map { accountKey(it) }.distinctUntilChanged()

    /** Reads the account's files, unless they were read moments ago. */
    suspend fun refresh(apiKey: String?) { if (apiKey != null) items(apiKey) else forget() }

    /** Whether the account holds a file of the title, by the list read last and the name the details page holds. */
    fun has(type: String, videoId: String, contentId: String): Boolean {
        val items = listing?.items?.takeIf { it.isNotEmpty() } ?: return false
        held["$type|$videoId"]?.let { return it }
        // Until the page holds the title's name there is no answer to remember.
        val request = titles.findHeld(type, videoId, contentId) ?: return false
        return files(items, request).isNotEmpty().also { held["$type|$videoId"] = it }
    }

    suspend fun streams(type: String, videoId: String, season: Int?, episode: Int?, contentId: String?): List<Stream> {
        val apiKey = accountKey(settings.settings.first()) ?: return emptyList()
        val items = items(apiKey).ifEmpty { return emptyList() }
        val request = titles.find(type, videoId, season, episode, contentId) ?: return emptyList()
        val (torrents, others) = files(items, request).partition { it.item.type == CloudLibraryItemType.Torrent && it.item.hash != null }
        // Torbox plays a torrent by its hash, like any result; its other files by a link of their own, asked for now.
        val linked = coroutineScope {
            others.take(MAX_LINKED).map { found ->
                async {
                    (api.resolvePlayback(apiKey, found.item, found.file) as? CloudLibraryPlaybackResult.Success)
                        ?.let { stream(found, request.series, it.url) }
                }
            }.awaitAll().filterNotNull()
        }
        return torrents.map { stream(it, request.series, null) } + linked
    }

    private suspend fun items(apiKey: String): List<CloudLibraryItem> = lock.withLock {
        listing?.takeIf { it.apiKey == apiKey && System.currentTimeMillis() - it.at < LISTING_TTL_MS }?.let { return it.items }
        val items = try { api.listItems(apiKey).getOrThrow() }
            catch (e: CancellationException) { throw e }
            // What was there a while ago is better than nothing, for the same account.
            catch (_: Exception) { return listing?.takeIf { it.apiKey == apiKey }?.items.orEmpty() }
        val changed = items != listing?.items
        listing = Listing(apiKey, System.currentTimeMillis(), items)
        if (changed) { held.clear(); changes.value += 1 }
        items
    }

    private suspend fun forget() = lock.withLock {
        if (listing != null) { listing = null; held.clear(); changes.value += 1 }
    }

    internal companion object {
        const val GROUP_NAME = "Torbox library"
        private const val LISTING_TTL_MS = 2 * 60_000L
        private const val MAX_LINKED = 3
        private const val MAX_FILES = 20

        fun accountKey(settings: DebridSettings): String? = settings.activeResolverCredential
            ?.takeIf { settings.canResolvePlayableLinks && settings.cloudLibraryEnabled && it.provider.id == DebridProviders.TORBOX_ID }
            ?.apiKey

        /** The file to play of each item that holds the title, largest first. */
        fun files(items: List<CloudLibraryItem>, request: UsenetSearchRequest): List<AccountFile> {
            if (request.title == null) return emptyList()
            return items.filter { (it.progressFraction ?: 1f) >= 1f }
                .mapNotNull { item -> file(item, request)?.let { AccountFile(item, it) } }
                .sortedByDescending { it.file.sizeBytes ?: 0 }.take(MAX_FILES)
        }

        private fun file(item: CloudLibraryItem, request: UsenetSearchRequest): CloudLibraryFile? {
            fun named(name: String) = NewznabProtocol.matches(UsenetRelease(name, ""), request, idSearch = false)
            val playable = item.playableFiles
            val files = if (!request.series) {
                // A collection's films are told apart by their own names; one film's file may be called anything.
                playable.filter { named(it.name) }.ifEmpty { if (named(item.name)) playable else emptyList() }
            } else playable.filter { file ->
                val numbered = NewznabProtocol.packSeasons(file.name).isEmpty() &&
                    NewznabProtocol.matches(UsenetRelease(file.name, ""), request, idSearch = true, requireNumbering = true)
                // "S01E02.mkv" in a folder with the show's name.
                if (numbered) named(file.name) || named("${item.name} ${file.name}")
                else playable.size == 1 && NewznabProtocol.packSeasons(item.name).isEmpty() && named(item.name)
            }
            return files.maxByOrNull { it.sizeBytes ?: 0 }
        }

        private fun stream(found: AccountFile, series: Boolean, url: String?): Stream {
            val name = found.file.name
            val resolution = UsenetRelease(name, "").resolution.takeIf { it > 0 } ?: UsenetRelease(found.item.name, "").resolution
            val quality = resolution.takeIf { it > 0 }?.let { if (it >= 2160) "4K" else "${it}p" }
            return Stream(
                name = listOfNotNull(quality, "Torbox").joinToString(" "), title = name, description = name, url = url, ytId = null,
                infoHash = found.item.hash.takeIf { url == null }, fileIdx = null, externalUrl = null,
                behaviorHints = StreamBehaviorHints(notWebReady = null,
                    bingeGroup = SearchSourceService.bingeGroup(name, series), countryWhitelist = null, proxyHeaders = null,
                    videoSize = found.file.sizeBytes, filename = name),
                addonName = GROUP_NAME, addonLogo = null, quality = quality, qualityValue = resolution.takeIf { it > 0 } ?: -1,
                debridCacheStatus = if (url != null) null else StreamDebridCacheStatus(DebridProviders.TORBOX_ID,
                    DebridProviders.Torbox.displayName, StreamDebridCacheState.CACHED, cachedName = name, cachedSize = found.file.sizeBytes)
            )
        }
    }
}
