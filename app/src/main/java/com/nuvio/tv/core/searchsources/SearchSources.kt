package com.nuvio.tv.core.searchsources

import java.util.UUID
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

@Serializable
enum class SearchSourceKind { JACKETT, PROWLARR, DEFINITION }

/**
 * A place the user added for Neovio to look for a title. Neovio has none of its own: a source is the
 * user's Jackett or Prowlarr, or a search definition file they imported from a link.
 */
@Serializable
data class SearchSource(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val kind: SearchSourceKind = SearchSourceKind.DEFINITION,
    /** The address of Jackett or Prowlarr; for a definition, the link it was imported from. */
    val url: String = "",
    val apiKey: String = "",
    /** The YAML text of a [SearchSourceKind.DEFINITION]. */
    val definition: String = "",
    val enabled: Boolean = true
) {
    /** The server's address without a trailing slash; null when it is not a usable HTTP(S) address. */
    val baseUrl: HttpUrl?
        get() {
            val text = url.trim().trimEnd('/')
            val withScheme = if (text.contains("://")) text else "http://$text"
            return withScheme.toHttpUrlOrNull()
                ?.takeIf { it.username.isEmpty() && it.password.isEmpty() && it.query == null && it.fragment == null }
        }

    fun validate() {
        require(name.isNotBlank()) { "A name is required" }
        when (kind) {
            SearchSourceKind.DEFINITION -> SearchDefinition.parse(definition)
            else -> require(baseUrl != null && apiKey.isNotBlank()) { "An address and API key are required" }
        }
    }

    // Never print the key.
    override fun toString() = "SearchSource(id=$id, kind=$kind, enabled=$enabled)"
}

@Serializable
data class SearchSourceConfiguration(val sources: List<SearchSource> = emptyList()) {
    val ready: Boolean get() = sources.any { it.enabled }

    /** Adds [added], each replacing a saved source with its id, which keeps its on/off state. */
    fun with(added: List<SearchSource>): SearchSourceConfiguration {
        val merged = LinkedHashMap<String, SearchSource>()
        sources.forEach { merged[it.id] = it }
        added.forEach { new -> merged[new.id] = merged[new.id]?.let { new.copy(enabled = it.enabled) } ?: new }
        return SearchSourceConfiguration(merged.values.toList())
    }

    fun validate() {
        require(sources.size <= MAX_SOURCES) { "Too many search sources" }
        require(sources.distinctBy { it.id }.size == sources.size)
        sources.forEach { it.validate() }
    }

    companion object { const val MAX_SOURCES = 50 }
}

/** One result of a search. At least one of [infoHash], [magnet] and [torrentUrl] is set. */
data class TorrentRelease(
    val title: String,
    /** Lowercase hex. */
    val infoHash: String? = null,
    val magnet: String? = null,
    /** A link that leads to a magnet or a .torrent file; it can hold the indexer's API key, so it is never shown or saved. */
    val torrentUrl: String? = null,
    val size: Long = 0,
    val seeders: Int = 0,
    val source: String = "",
    /** Found by the title's IMDb id, so its name may be in any language. */
    val byId: Boolean = false
)

/** What a source is asked for. [queries] are the text searches, best first. */
data class TorrentQuery(
    val imdbId: String?,
    val series: Boolean,
    val season: Int?,
    val episode: Int?,
    val queries: List<String>
)
