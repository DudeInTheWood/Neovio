package com.nuvio.tv.domain.model

import java.net.URI

/**
 * OpenSubtitles is a public service, and asking it for subtitles tells it which title is being
 * watched. It is therefore only asked when the viewer chooses online subtitles for a video.
 */
object OnlineSubtitles {
    fun isPublicService(addon: Addon): Boolean {
        val host = runCatching { URI(addon.baseUrl.trim()).host }.getOrNull() ?: return false
        return host.contains("opensubtitles", ignoreCase = true)
    }

    fun isAvailable(addons: List<Addon>): Boolean = addons.any { it.enabled && isPublicService(it) }
}
