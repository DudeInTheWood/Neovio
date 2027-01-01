/*
 * Ported to Kotlin and modified for Neovio on 2027-01-01 from Debrify
 * (https://github.com/varunsalian/debrify, commit a8dfae25), lib/services/indexer_manager_service.dart.
 * Copyright © 2025–2026 Varun Salian and contributors.
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * This file is licensed under the GNU Affero General Public License, version 3: see app/src/main/assets/licenses/AGPL-3.0.txt.
 */
package com.nuvio.tv.core.searchsources

import java.io.StringReader
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl
import okhttp3.Request
import org.w3c.dom.Element
import org.xml.sax.InputSource

/** Searches the user's Jackett or Prowlarr, which search the indexers set up in them. */
@Singleton
class IndexerManagerClient @Inject constructor(private val http: SearchHttp) {
    private class Indexers(val at: Long, val items: List<JsonObject>)

    /** Prowlarr's indexers by address and key: a list that rarely changes, asked for with every title. */
    private val prowlarrIndexers = ConcurrentHashMap<String, Indexers>()

    /**
     * Asks by IMDb id and by name at once. Many indexers only know one of the two, so either failing
     * leaves the other's results; only when every request failed does this throw.
     */
    suspend fun search(source: SearchSource, query: TorrentQuery): List<TorrentRelease> = coroutineScope {
        val attempts = listOfNotNull(query.imdbId?.let { id -> async { attempt { byImdb(source, query, id).map { it.copy(byId = true) } } } }) +
            query.queries.map { text -> async { attempt { byText(source, query, text) } } }
        val results = attempts.awaitAll()
        if (results.isNotEmpty() && results.all { it.isFailure }) throw results.first().exceptionOrNull()!!
        results.flatMap { it.getOrDefault(emptyList()) }
    }

    /** Throws when the address or the key is wrong. */
    suspend fun verify(source: SearchSource) {
        when (source.kind) {
            // Jackett answers "caps" without checking the key, so a search is what proves it.
            SearchSourceKind.JACKETT -> torznab(jackettUrl(source, mapOf("t" to "search", "q" to "test", "limit" to "1")), source.name)
            SearchSourceKind.PROWLARR -> indexers(source, fresh = true)
            SearchSourceKind.DEFINITION -> error("Not an indexer manager")
        }
    }

    private suspend fun <T> attempt(block: suspend () -> T): Result<T> =
        try { Result.success(block()) } catch (e: CancellationException) { throw e } catch (e: Exception) { Result.failure(e) }

    private suspend fun byText(source: SearchSource, query: TorrentQuery, text: String): List<TorrentRelease> {
        val category = category(query)
        if (source.kind == SearchSourceKind.JACKETT) {
            return torznab(jackettUrl(source, mapOf("t" to "search", "q" to text, "cat" to category)), source.name)
        }
        val url = base(source).newBuilder().addPathSegments("api/v1/search")
            .addQueryParameter("query", text).addQueryParameter("type", "search")
            .addQueryParameter("categories", category).addQueryParameter("limit", "100").build()
        return prowlarrJson(source, url).mapNotNull { prowlarrRelease(it, source.name) }
    }

    private suspend fun byImdb(source: SearchSource, query: TorrentQuery, imdbId: String): List<TorrentRelease> {
        val parameters = buildMap {
            put("t", if (query.series) "tvsearch" else "movie")
            put("imdbid", imdbId.removePrefix("tt"))
            put("cat", category(query))
            if (query.series) {
                query.season?.let { put("season", it.toString()) }
                query.episode?.let { put("ep", it.toString()) }
            }
        }
        if (source.kind == SearchSourceKind.JACKETT) return torznab(jackettUrl(source, parameters), source.name)
        // Prowlarr's own search drops the IMDb id without saying so and answers with each indexer's newest
        // uploads; its Torznab address for one indexer honors it.
        val ids = indexers(source).mapNotNull { imdbCapableId(it, query.series) }
        val answers = coroutineScope {
            ids.map { id ->
                async {
                    attempt {
                        val url = base(source).newBuilder().addPathSegments("$id/api").addQueryParameter("apikey", source.apiKey.trim())
                        parameters.forEach { (name, value) -> url.addQueryParameter(name, value) }
                        torznab(url.build(), source.name)
                    }
                }
            }.awaitAll()
        }
        if (answers.isNotEmpty() && answers.all { it.isFailure }) throw answers.first().exceptionOrNull()!!
        return answers.flatMap { it.getOrDefault(emptyList()) }
    }

    /**
     * The id of an enabled torrent indexer that may be asked by IMDb id. One whose abilities Prowlarr has
     * not read yet is asked too: it answers with nothing when it cannot.
     */
    internal fun imdbCapableId(indexer: JsonObject, series: Boolean): Int? {
        if (indexer.string("enable") != "true" || !indexer.string("protocol").equals("torrent", ignoreCase = true)) return null
        val parameters = (indexer["capabilities"] as? JsonObject)?.get(if (series) "tvSearchParams" else "movieSearchParams") as? JsonArray
        if (parameters != null && parameters.none { (it as? JsonPrimitive)?.contentOrNull.equals("imdbId", ignoreCase = true) }) return null
        return indexer.string("id")?.toIntOrNull()
    }

    private suspend fun indexers(source: SearchSource, fresh: Boolean = false): List<JsonObject> {
        val key = "${source.baseUrl}|${source.apiKey}"
        prowlarrIndexers[key]?.takeIf { !fresh && System.currentTimeMillis() - it.at < INDEXERS_TTL_MS }?.let { return it.items }
        val items = prowlarrJson(source, base(source).newBuilder().addPathSegments("api/v1/indexer").build())
        prowlarrIndexers[key] = Indexers(System.currentTimeMillis(), items)
        return items
    }

    private suspend fun prowlarrJson(source: SearchSource, url: HttpUrl): List<JsonObject> {
        val text = http.text(Request.Builder().url(url).header("X-Api-Key", source.apiKey.trim()).header("Accept", "application/json").build())
        // A login page, or another server at this address, is not a list.
        return (Json.parseToJsonElement(text) as? JsonArray ?: error("Unexpected answer")).filterIsInstance<JsonObject>()
    }

    private suspend fun torznab(url: HttpUrl, source: String): List<TorrentRelease> =
        torznabReleases(http.text(Request.Builder().url(url).build()), source)

    private fun base(source: SearchSource): HttpUrl = requireNotNull(source.baseUrl) { "Invalid address" }

    private fun jackettUrl(source: SearchSource, parameters: Map<String, String>): HttpUrl =
        base(source).newBuilder().addPathSegments("api/v2.0/indexers/all/results/torznab/api")
            .addQueryParameter("apikey", source.apiKey.trim())
            .apply { parameters.forEach { (name, value) -> addQueryParameter(name, value) } }.build()

    private fun category(query: TorrentQuery) = if (query.series) "5000" else "2000"

    internal companion object {
        private const val INDEXERS_TTL_MS = 5 * 60_000L
        private val HASH = Regex("(?<![A-Za-z0-9])(?:[a-fA-F0-9]{40}|[a-zA-Z2-7]{32})(?![A-Za-z0-9])")

        fun torznabReleases(xml: String, source: String): List<TorrentRelease> {
            require(!xml.contains("<!DOCTYPE", true) && !xml.contains("<!ENTITY", true)) { "Invalid answer" }
            val root = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true; isExpandEntityReferences = false }
                .newDocumentBuilder().parse(InputSource(StringReader(xml))).documentElement
            require(root.localName == "rss") { "The source refused the search" }
            val items = root.getElementsByTagName("item")
            return (0 until items.length).mapNotNull { torznabRelease(items.item(it) as Element, source) }
        }

        private fun torznabRelease(item: Element, source: String): TorrentRelease? {
            fun text(tag: String) = item.getElementsByTagName(tag).item(0)?.textContent?.trim()?.takeIf { it.isNotEmpty() }
            val enclosure = item.getElementsByTagName("enclosure").item(0) as? Element
            val nodes = item.getElementsByTagNameNS("*", "attr")
            val attributes = (0 until nodes.length).map { nodes.item(it) as Element }
                .associate { it.getAttribute("name").lowercase(Locale.ROOT) to it.getAttribute("value").trim() }
            val links = listOf(enclosure?.getAttribute("url"), text("link"))
            return release(
                title = text("title") ?: return null,
                hash = attributes["infohash"],
                links = listOf(attributes["magneturl"]) + links + text("guid"),
                torrentLinks = links,
                size = (attributes["size"] ?: text("size") ?: enclosure?.getAttribute("length"))?.toLongOrNull(),
                seeders = attributes["seeders"]?.toIntOrNull(),
                source = text("jackettindexer") ?: text("prowlarrindexer") ?: source
            )
        }

        fun prowlarrRelease(item: JsonObject, source: String): TorrentRelease? {
            if (item.string("protocol")?.equals("torrent", ignoreCase = true) == false) return null
            val download = item.string("downloadUrl")
            return release(
                title = item.string("title") ?: return null,
                hash = item.string("infoHash"),
                links = listOf(item.string("magnetUrl"), download, item.string("guid")),
                // Prowlarr's magnetUrl can be its own http link that leads to the magnet.
                torrentLinks = listOf(download, item.string("magnetUrl")),
                size = item.string("size")?.toLongOrNull(),
                seeders = item.string("seeders")?.toIntOrNull(),
                source = item.string("indexer") ?: source
            )
        }

        private fun release(title: String, hash: String?, links: List<String?>, torrentLinks: List<String?>, size: Long?,
            seeders: Int?, source: String): TorrentRelease? {
            val magnet = links.firstOrNull { it?.startsWith("magnet:", ignoreCase = true) == true }
            val url = torrentLinks.firstOrNull { it?.startsWith("http://", true) == true || it?.startsWith("https://", true) == true }
            val infoHash = normalizedHash(hash) ?: magnetHash(magnet)
            if (infoHash == null && url == null) return null
            return TorrentRelease(title, infoHash, magnet, url.takeIf { infoHash == null }, (size ?: 0).coerceAtLeast(0),
                (seeders ?: 0).coerceAtLeast(0), source)
        }

        fun magnetHash(magnet: String?): String? =
            magnet?.substringAfter("urn:btih:", "")?.substringBefore('&')?.let(::normalizedHash)

        /** A hash as lowercase hex, the form debrid services answer with, also from its base32 form. */
        fun normalizedHash(value: String?): String? {
            val text = value?.trim()?.takeIf { HASH.matches(it) } ?: return null
            if (text.length == 40) return text.lowercase(Locale.ROOT).takeIf { hash -> hash.any { it != '0' } }
            var bits = 0L
            var count = 0
            return buildString {
                for (c in text.uppercase(Locale.ROOT)) {
                    bits = (bits shl 5) or "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567".indexOf(c).toLong()
                    count += 5
                    while (count >= 4) {
                        count -= 4
                        append("0123456789abcdef"[((bits shr count) and 0xF).toInt()])
                    }
                    bits = bits and ((1L shl count) - 1)
                }
            }
        }

        private fun JsonObject.string(name: String): String? =
            (this[name] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
    }
}
