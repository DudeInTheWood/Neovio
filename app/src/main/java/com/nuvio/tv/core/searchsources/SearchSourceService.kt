package com.nuvio.tv.core.searchsources

import com.nuvio.tv.core.usenet.NewznabProtocol
import com.nuvio.tv.core.usenet.UsenetRelease
import com.nuvio.tv.core.usenet.UsenetSearchRequest
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.StreamBehaviorHints
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/** What one source found, or [failed] when it did not answer. */
data class SearchSourceResult(val source: SearchSource, val streams: List<Stream> = emptyList(), val failed: Boolean = false)

/** Looks a title up in every search source the user added. Asks no one else, and logs no title or link. */
@Singleton
class SearchSourceService @Inject constructor(
    private val titles: TitleLookup,
    private val managers: IndexerManagerClient,
    private val definitions: SearchDefinitionClient,
    private val links: TorrentLinks
) {
    /** Each source's results as they come; one that gives links without a hash is heard of again once those are read. */
    fun search(configuration: SearchSourceConfiguration, type: String, videoId: String, season: Int?, episode: Int?,
        contentId: String?): Flow<SearchSourceResult> = channelFlow {
        val sources = configuration.sources.filter { it.enabled }
        if (sources.isEmpty()) return@channelFlow
        val request = titles.find(type, videoId, season, episode, contentId) ?: return@channelFlow
        val query = TitleLookup.query(request)
        sources.forEach { source ->
            launch {
                try {
                    val found = withTimeout(SOURCE_TIMEOUT_MS) { releases(source, query) }.let { wanted(it, request) }
                    val (known, unknown) = found.partition { it.infoHash != null }
                    if (known.isNotEmpty() || unknown.isEmpty()) send(SearchSourceResult(source, streams(known, request)))
                    if (unknown.isNotEmpty()) send(SearchSourceResult(source, streams(links.resolve(unknown), request)))
                } catch (_: TimeoutCancellationException) {
                    send(SearchSourceResult(source, failed = true))
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { send(SearchSourceResult(source, failed = true)) }
            }
        }
    }

    /** How many results [source] gives for a well known film; throws when it does not answer. */
    suspend fun test(source: SearchSource): Int {
        source.validate()
        if (source.kind != SearchSourceKind.DEFINITION) managers.verify(source)
        return withTimeout(SOURCE_TIMEOUT_MS) { releases(source, TEST_QUERY) }.size
    }

    private suspend fun releases(source: SearchSource, query: TorrentQuery): List<TorrentRelease> =
        if (source.kind == SearchSourceKind.DEFINITION) definitions.search(source, query) else managers.search(source, query)

    internal companion object {
        /** All search sources share one group: the same release often comes from several. */
        const val GROUP_NAME = "My sources"
        private const val SOURCE_TIMEOUT_MS = 40_000L
        private const val MAX_RESULTS = 100
        private val TEST_QUERY = TorrentQuery("tt0063350", series = false, season = null, episode = null,
            queries = listOf("Night of the Living Dead 1968"))

        /** The [releases] that are of the title, best seeded first. */
        fun wanted(releases: List<TorrentRelease>, request: UsenetSearchRequest): List<TorrentRelease> =
            releases.map { it.copy(title = cleaned(it.title)) }
                .filter { it.title.isNotEmpty() && NewznabProtocol.matches(UsenetRelease(it.title, ""), request, idSearch = it.byId) }
                .sortedByDescending { it.seeders }
                .distinctBy { it.infoHash ?: it.torrentUrl }
                .take(MAX_RESULTS)

        fun streams(releases: List<TorrentRelease>, request: UsenetSearchRequest): List<Stream> = releases.map { release ->
            val facts = UsenetRelease(release.title, "")
            val pack = request.series && NewznabProtocol.packSeasons(release.title).isNotEmpty()
            val quality = facts.resolution.takeIf { it > 0 }?.let { if (it >= 2160) "4K" else "${it}p" }
            val details = listOfNotNull("👤 ${release.seeders}", release.size.takeIf { it > 0 }?.let { "💾 ${gigabytes(it)}" },
                release.source.takeIf { it.isNotBlank() })
            Stream(
                name = listOfNotNull(quality, "Torrent").joinToString(" "),
                title = release.title,
                description = release.title + "\n" + details.joinToString("  "),
                url = null, ytId = null, infoHash = release.infoHash, fileIdx = null, externalUrl = null,
                // No filename: the title is the release's, and the file to play is picked by episode or size.
                behaviorHints = StreamBehaviorHints(notWebReady = null, bingeGroup = bingeGroup(release.title, request.series),
                    countryWhitelist = null, proxyHeaders = null, videoSize = release.size.takeIf { it > 0 && !pack }),
                addonName = GROUP_NAME, addonLogo = null, sources = trackers(release.magnet),
                quality = quality, qualityValue = facts.resolution.takeIf { it > 0 } ?: -1
            )
        }

        /** An upload's episodes share a group, so the next one plays from the same upload. */
        fun bingeGroup(title: String, series: Boolean): String? {
            val name = title.lowercase(Locale.ROOT)
            if (!series) return "$GROUP_NAME|$name"
            val upload = NewznabProtocol.episodeTemplate(name)?.first
                ?: name.takeIf { NewznabProtocol.packSeasons(it).isNotEmpty() } ?: return null
            return "$GROUP_NAME|$upload"
        }

        /** Some sources put the seeders and size behind the name, or the file's name below it. */
        private fun cleaned(title: String) = title.substringBefore("👤").replace(Regex("\\s+"), " ").trim()

        private fun trackers(magnet: String?): List<String>? = magnet?.substringAfter('?')?.split('&')
            ?.filter { it.startsWith("tr=") }
            ?.mapNotNull { runCatching { "tracker:" + java.net.URLDecoder.decode(it.drop(3), "UTF-8") }.getOrNull() }
            ?.takeIf { it.isNotEmpty() }

        private fun gigabytes(bytes: Long) = "%.2f GB".format(Locale.ROOT, bytes / (1024.0 * 1024 * 1024))
    }
}
