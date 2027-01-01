package com.nuvio.tv.core.streams

import com.nuvio.tv.core.usenet.builtInUsenetCanSearch
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.model.OnlineSubtitles
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.domain.model.ScraperInfo
import com.nuvio.tv.domain.model.Video

internal fun Addon.supportsStreamResource(type: String, videoId: String): Boolean =
    supportsResource("stream", type, videoId)

internal fun Addon.supportsResource(name: String, type: String, id: String): Boolean =
    resources.any { resource ->
        resource.name == name &&
            (resource.types.isEmpty() || resource.types.contains(type)) &&
            run {
                val prefixes = resource.idPrefixes?.takeIf { it.isNotEmpty() }
                    ?: idPrefixes.takeIf { it.isNotEmpty() }
                prefixes == null || prefixes.any { id.startsWith(it) }
            }
    }

internal data class PlaybackAvailability(
    val addons: List<Addon> = emptyList(),
    val scrapers: List<ScraperInfo> = emptyList(),
    val isLoaded: Boolean = false,
    /** True when the built-in Usenet sources are enabled and have a provider and an indexer. */
    val usenetReady: Boolean = false,
    /** True when the user added a search source, which is searched like the built-in Usenet ones. */
    val searchReady: Boolean = false,
    /** Changes with the files in the debrid account, so that what [accountHas] answered is asked again. */
    val accountRevision: Int = 0,
    private val cachedMeta: (String, String) -> Meta? = { _, _ -> null },
    private val serverStreams: (String, String) -> Boolean = { _, _ -> false },
    /** Whether the debrid account itself holds a file of a title: type, video id, title id. */
    private val accountHas: (String, String, String) -> Boolean = { _, _, _ -> false }
) {
    /**
     * True when nothing installed can look up streams at all, so no title can play until the user adds
     * a source. A connected debrid account does not count: beyond its own files it only plays what a source finds.
     * An addon with no resources is still loading its manifest, so it is not counted as missing.
     */
    val needsStreamSource: Boolean =
        isLoaded && !usenetReady && !searchReady && scrapers.none { it.enabled } &&
            addons.none { addon ->
                addon.enabled && !OnlineSubtitles.isPublicService(addon) &&
                    (addon.resources.isEmpty() || addon.resources.any { it.name == "stream" })
            }

    fun canStream(
        type: String,
        videoId: String,
        contentId: String = videoId,
        video: Video? = null
    ): Boolean = video?.takeIf { it.id == videoId }?.streams?.isNotEmpty() == true ||
        cachedMeta(type, contentId)?.videos?.any { it.id == videoId && it.streams.isNotEmpty() } == true ||
        addons.any { it.enabled && it.supportsStreamResource(type, videoId) } ||
        scrapers.any { it.enabled && it.supportsType(type) } ||
        // Built-in sources are searched on play, so a title can play even with no addon installed.
        ((usenetReady || searchReady) && builtInUsenetCanSearch(type, videoId)) ||
        serverStreams(type, videoId) ||
        accountHas(type, videoId, contentId)
}
