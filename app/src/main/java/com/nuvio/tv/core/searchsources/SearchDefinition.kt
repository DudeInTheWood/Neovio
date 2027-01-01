/*
 * Ported to Kotlin and modified for Neovio on 2027-01-01 from Debrify
 * (https://github.com/varunsalian/debrify, commit a8dfae25), lib/services/engine: config_loader.dart,
 * engine_executor.dart, response_parser.dart, field_mapper.dart and pagination_handler.dart.
 * Copyright © 2025–2026 Varun Salian and contributors.
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 * This file is licensed under the GNU Affero General Public License, version 3: see app/src/main/assets/licenses/AGPL-3.0.txt.
 */
package com.nuvio.tv.core.searchsources

import java.io.StringReader
import java.net.URLEncoder
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.roundToLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings
import org.w3c.dom.Element
import org.xml.sax.InputSource

private typealias Fields = Map<String, Any?>

/** How a search is made: by the title's IMDb id, or by its name. The words are those of the definition files. */
internal enum class DefinitionSearch(val key: String) { KEYWORD("keyword"), IMDB("imdb"), SERIES("series") }

/**
 * A search definition in the YAML format Debrify uses: where to send a search, and where the answer
 * keeps each result's name, hash, size and seeders.
 */
internal class SearchDefinition private constructor(private val yaml: Fields) {
    val id: String = yaml["id"].text().orEmpty()
    val name: String = yaml["display_name"].text() ?: id.replace('_', ' ')
    private val capabilities = yaml["capabilities"].fields()
    private val api = yaml["api"].fields()
    private val urls = api["urls"].fields()
    private val queryParams = yaml["query_params"].fields()
    private val format = yaml["response_format"].fields()
    private val pagination = yaml["pagination"].fields()
    private val paging = pagination["type"].text()?.lowercase(Locale.ROOT) ?: "none"
    /** The pagination's own section (cursor, page or offset), whose settings may also stand beside its type. */
    private val pagingSection = pagination[paging].fields()
    private val pageSize = (pagination["results_per_page"] ?: pagination["page_size"]).int()
    private val maxPages = (pagination["max_pages"].int() ?: MAX_PAGES).coerceIn(1, MAX_PAGES)
    private val post = api["method"].text().equals("POST", ignoreCase = true)

    private val keyword = capabilities["keyword_search"] == true
    private val imdb = capabilities["imdb_search"] == true
    private val series = capabilities["series_support"] == true

    /** The servers a search is sent to. */
    val host: String get() = (urls.values.mapNotNull { it.text() } + listOfNotNull(api["base_url"].text()))
        .mapNotNull { it.substringAfter("://").substringBefore('/').substringBefore('{').ifEmpty { null } }.distinct().joinToString(", ")

    val maxResults: Int = (yaml["settings"] as? List<*>).orEmpty().map { it.fields() }
        .firstOrNull { it["id"] == "max_results" }?.get("default").int()?.coerceIn(1, MAX_RESULTS) ?: DEFAULT_RESULTS

    /** The ways to ask for a title, best first; the next is used when one finds nothing. */
    fun searches(query: TorrentQuery): List<DefinitionSearch> = listOfNotNull(
        when {
            query.imdbId == null || !imdb -> null
            !query.series -> DefinitionSearch.IMDB
            series -> DefinitionSearch.SERIES
            else -> null
        },
        DefinitionSearch.KEYWORD.takeIf { keyword }
    )

    /** One page of a search; null when there is no address for it. */
    fun request(search: DefinitionSearch, query: TorrentQuery, text: String, page: Int, cursor: String?): Request? {
        val values = buildMap<String, String> {
            if (search == DefinitionSearch.KEYWORD) put("query", text) else {
                query.imdbId?.let { put("imdbId", it) }
                query.season?.let { put("season", it.toString()) }
                query.episode?.let { put("episode", it.toString()) }
            }
        }
        val pageValues = pageValues(page, cursor)
        val location = pagingSection["location"].text() ?: "query"
        val inUrl = linkedMapOf<String, String>()
        val inBody = linkedMapOf<String, JsonPrimitive>()
        for (parameter in (api["params"] as? List<*>).orEmpty().map { it.fields() }) {
            val name = parameter["name"].text() ?: continue
            if (parameter["applies_to"].text().let { it != null && it != search.key }) continue
            val value = parameter["value"].text() ?: parameter["source"].text()?.let { values[it] }
            if (value.isNullOrEmpty()) continue
            if (parameter["location"] == "body") inBody[name] = typed(value, parameter["value_type"].text()) else inUrl[name] = value
        }
        yaml["extra_params"].fields()[search.key].fields().forEach { (name, value) -> value.text()?.let { inUrl[name] = it } }
        val type = yaml["path_params"].fields().let { path -> if (path.isEmpty()) queryParams["type"].text() else path["type"].text() ?: "path_params" }
            ?: "query_params"
        val parameterName = queryParams["param_name"].let { if (it is Map<*, *>) it[search.key].text() else it.text() }
        val main = if (search == DefinitionSearch.KEYWORD) text else query.imdbId
        if (parameterName != null && !main.isNullOrEmpty()) {
            if (post && type == "query_params") inBody[parameterName] = JsonPrimitive(main) else inUrl[parameterName] = main
        }
        when (location) {
            "body" -> pageValues.forEach { (name, value) -> inBody[name] = typed(value, "int") }
            "path" -> Unit
            else -> inUrl += pageValues
        }
        var address = address(search, query) ?: return null
        val placeholders = values + if (location == "path") pageValues else emptyMap()
        address = PLACEHOLDER.replace(address) { match ->
            val name = match.groupValues[1]
            placeholders[PLACEHOLDER_NAMES[name] ?: name]?.let(::encoded) ?: match.value
        }
        if (type == "path" && search == DefinitionSearch.KEYWORD) address = address.trimEnd('/') + "/" + encoded(text)
        val url = (address.toHttpUrlOrNull() ?: return null).newBuilder()
            .apply { inUrl.forEach { (name, value) -> setQueryParameter(name, value) } }.build()
        return Request.Builder().url(url).header("Accept", if (format["type"] == "rss") "application/rss+xml, application/xml" else "application/json")
            .apply { if (post) post(JsonObject(inBody).toString().toRequestBody("application/json".toMediaType())) }.build()
    }

    private fun address(search: DefinitionSearch, query: TorrentQuery): String? {
        val keys = when (search) {
            DefinitionSearch.KEYWORD -> listOf("keyword")
            DefinitionSearch.SERIES -> listOf("series", "imdb")
            DefinitionSearch.IMDB -> listOf("movie", "imdb")
        }
        return keys.firstNotNullOfOrNull { urls[it].text()?.takeIf(String::isNotEmpty) } ?: api["base_url"].text()
    }

    private fun pageValues(page: Int, cursor: String?): Map<String, String> = when (paging) {
        "cursor" -> cursor?.let { mapOf(pagingName("cursor_param", "cursor") to it) }.orEmpty()
        "page" -> mapOf(pagingName("page_param", "page") to (paging("start_page").int().let { (it ?: 1) + page }).toString())
        "offset" -> mapOf(pagingName("offset_param", "offset") to
            (page * (pageSize ?: DEFAULT_PAGE) + (paging("start_offset").int() ?: 0)).toString())
        else -> emptyMap()
    }

    private fun paging(name: String): Any? = pagingSection[name] ?: pagination[name]
    private fun pagingName(alias: String, default: String): String =
        (pagingSection["param_name"] ?: pagination[alias] ?: pagination["param_name"]).text() ?: default

    /** [next] is whether another page may follow, and [cursor] what asks for it. */
    class Page(val releases: List<TorrentRelease>, val next: Boolean, val cursor: String?)

    fun parse(answer: String, search: DefinitionSearch, page: Int, source: String): Page {
        val root = when (format["type"].text()) {
            "rss" -> rss(answer)
            // A reader service in between wraps the real answer, as text, in data.content.
            "jina_wrapped" -> json(answer).let { outer -> (at(outer, "data.content") as? String)?.let(::json) ?: outer }
            else -> json(answer)
        }
        val path = format["results_path"].let { if (it is Map<*, *>) (it[search.key] ?: it["default"]).text() else it.text() }.orEmpty()
        val found = if (isEmpty(root)) null else at(root, path)
        val items = (if (found is List<*>) found else listOfNotNull(found)).map { it.fields() }.filter { it.isNotEmpty() }.let(::flattened)
        val releases = items.mapNotNull { release(it, source) }
        val cursor = if (paging == "cursor") at(root, (pagingSection["response_field"] ?: pagination["cursor_field"]
            ?: pagination["response_field"]).text().orEmpty().ifEmpty { "-" }).text()?.takeIf { it.isNotEmpty() } else null
        val more = when (paging) {
            "cursor" -> cursor != null
            "page" -> paging("has_more_field").text()?.let { at(root, it).text().orEmpty().lowercase(Locale.ROOT) !in NOTHING_MORE } ?: true
            "offset" -> items.size >= (pageSize ?: DEFAULT_PAGE)
            else -> false
        }
        return Page(releases, more && items.isNotEmpty() && page + 1 < maxPages, cursor)
    }

    private fun isEmpty(root: Any?): Boolean {
        val check = yaml["empty_check"].fields()
        if (check["type"] != "field_value") return false
        val expected = check["equals"].text() ?: return false
        return at(root, check["field"].text() ?: return false).text() == expected
    }

    /** Results listed inside parents (a movie holding its torrents), each given its parent's fields. */
    private fun flattened(items: List<Fields>): List<Fields> {
        val nested = (format["nested_results"] ?: yaml["nested_results"]).fields()
        if (nested["enabled"] != true) return items
        val parents = (nested["parent_fields"] as? List<*>).orEmpty().map { it.fields() }
        return items.flatMap { parent ->
            val inherited = parents.mapNotNull { field ->
                val target = (field["target"] ?: field["name"]).text() ?: return@mapNotNull null
                val value = parent[field["source"].text()].takeUnless { it == null || it == "" } ?: parent[field["fallback"].text()]
                value?.let { target to transformed(it, field["transform"] ?: field["type"]) }
            }
            (parent[nested["items_field"].text()] as? List<*>).orEmpty().map { it.fields() }.filter { it.isNotEmpty() }.map { it + inherited }
        }
    }

    private fun release(item: Fields, source: String): TorrentRelease? {
        val hash = IndexerManagerClient.normalizedHash(field(item, "infohash").text())
            ?: IndexerManagerClient.magnetHash(field(item, "magnet").text()) ?: return null
        val title = field(item, "name").text()?.takeIf { it.isNotBlank() } ?: return null
        return TorrentRelease(title, hash, size = (field(item, "size_bytes").long() ?: 0).coerceAtLeast(0),
            seeders = (field(item, "seeders").int() ?: 0).coerceAtLeast(0), source = source)
    }

    private fun field(item: Fields, name: String): Any? {
        val mapping = yaml["field_mappings"].fields()[name]
        val details = mapping.fields()
        val parser = yaml["special_parsers"].fields()[name].fields().ifEmpty { details.takeIf { it["pattern"] != null }.orEmpty() }
        if (parser.isNotEmpty()) return matched(item, parser, name)
        val source = mapping as? String ?: (details["template"] ?: details["source"]).text() ?: return null
        var value = if (source.contains('{')) filled(source, item) else at(item, source)
        value = when (val conversion = details["conversion"]) {
            null -> value
            is Map<*, *> -> transformed(value, conversion)
            else -> transformed(value, conversion)
        }
        return transformed(value, yaml["transforms"].fields()[name])
    }

    private fun matched(item: Fields, parser: Fields, name: String): Any? {
        val text = at(item, parser["source"].text() ?: name).text() ?: return parser["default_value"]
        val match = Regex(parser["pattern"].text().orEmpty()).find(text) ?: return parser["default_value"]
        val group = (parser["capture_group"].int() ?: 1).takeIf { it in match.groupValues.indices }?.let { match.groups[it] }
            ?: return parser["default_value"]
        val value = group.value
        return when ((parser["parser_type"] ?: parser["output_type"]).text()) {
            "size_with_unit" -> size(value + text.substring(group.range.last + 1).take(UNIT_LENGTH))
            else -> value
        }
    }

    internal companion object {
        const val MAX_RESULTS = 100
        private const val DEFAULT_RESULTS = 50
        private const val MAX_PAGES = 4
        private const val DEFAULT_PAGE = 20
        private const val UNIT_LENGTH = 12
        private val PLACEHOLDER = Regex("\\{([^}]+)\\}")
        private val PLACEHOLDER_NAMES = mapOf("imdb_id" to "imdbId", "s" to "season", "e" to "episode")
        private val NOTHING_MORE = setOf("", "false", "0", "no", "null")
        private val SIZE = Regex("([0-9][0-9,]*(?:\\.[0-9]+)?)\\s*([KMGTP]?)i?B?(?![A-Za-z])", RegexOption.IGNORE_CASE)

        /** Throws when [text] is not a definition that can be searched. */
        fun parse(text: String): SearchDefinition {
            val definition = SearchDefinition(yaml(text))
            require(definition.id.isNotBlank()) { "The definition has no id" }
            require(definition.keyword || definition.imdb) { "The definition cannot search" }
            val addresses = definition.urls.values.mapNotNull { it.text() } + listOfNotNull(definition.api["base_url"].text())
            require(addresses.isNotEmpty() && addresses.all { it.startsWith("https://", true) || it.startsWith("http://", true) }) {
                "The definition has no address"
            }
            return definition
        }

        fun yaml(text: String): Fields =
            Load(LoadSettings.builder().setCodePointLimit(512 * 1024).build()).loadFromString(text).fields()

        fun json(text: String): Any? = plain(Json.parseToJsonElement(text))

        private fun plain(element: JsonElement): Any? = when (element) {
            is JsonObject -> element.mapValues { plain(it.value) }
            is JsonArray -> element.map { plain(it) }
            JsonNull -> null
            is JsonPrimitive -> if (element.isString) element.content
                else element.booleanOrNull ?: element.longOrNull ?: element.doubleOrNull ?: element.content
        }

        private fun rss(xml: String): Any? {
            require(!xml.contains("<!DOCTYPE", true) && !xml.contains("<!ENTITY", true)) { "Invalid answer" }
            val root = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true; isExpandEntityReferences = false }
                .newDocumentBuilder().parse(InputSource(StringReader(xml))).documentElement
            val items = root.getElementsByTagName("item")
            val rows = (0 until items.length).map { index ->
                val children = items.item(index).childNodes
                val row = (0 until children.length).mapNotNull { children.item(it) as? Element }
                    .associate { it.localName to it.textContent.trim() }
                row + ("size_bytes" to size(row["size"].orEmpty()))
            }
            return mapOf("channel" to mapOf("item" to rows))
        }

        /** Bytes of "1.4 GiB", "350 MB" or a bare number. */
        fun size(text: String): Long? {
            val match = SIZE.find(text) ?: return null
            val power = "KMGTP".indexOf(match.groupValues[2].uppercase(Locale.ROOT).ifEmpty { "-" }) + 1
            var bytes = match.groupValues[1].replace(",", "").toDoubleOrNull() ?: return null
            repeat(power) { bytes *= 1024 }
            return bytes.roundToLong()
        }

        private fun at(data: Any?, path: String): Any? {
            if (path.isEmpty() || path == "$") return data
            return path.replace("[", ".").replace("]", "").removePrefix(".").split('.').fold(data) { current, part ->
                when (current) {
                    is Map<*, *> -> current[part]
                    is List<*> -> part.toIntOrNull()?.let(current::getOrNull)
                    else -> null
                }
            }
        }

        private fun filled(template: String, item: Fields): String =
            PLACEHOLDER.replace(template) { at(item, it.groupValues[1]).text().orEmpty() }
                .replace(Regex("\\[\\s*]|\\(\\s*\\)"), "").replace(Regex("\\s+"), " ").trim()

        private fun transformed(value: Any?, transform: Any?): Any? {
            if (value == null || transform == null) return value
            if (transform is Map<*, *>) {
                val text = value.text() ?: return value
                return when (transform["type"].text()) {
                    "replace" -> text.replace((transform["from"] ?: transform["find"]).text() ?: return value,
                        (transform["to"] ?: transform["replace"]).text().orEmpty())
                    "regex_replace" -> text.replace(Regex(transform["pattern"].text() ?: return value),
                        Regex.escapeReplacement(transform["replacement"].text().orEmpty()))
                    "prefix" -> transform["value"].text().orEmpty() + text
                    "suffix" -> text + transform["value"].text().orEmpty()
                    else -> value
                }
            }
            return when (transform.text()) {
                "lowercase" -> value.text()?.lowercase(Locale.ROOT)
                "uppercase" -> value.text()?.uppercase(Locale.ROOT)
                "trim" -> value.text()?.trim()
                "join_comma" -> if (value is List<*>) value.mapNotNull { it.text() }.joinToString(", ") else value
                "first_element" -> if (value is List<*>) value.firstOrNull() else value
                else -> value
            }
        }

        private fun typed(value: String, type: String?): JsonPrimitive = when (type?.lowercase(Locale.ROOT)) {
            "int", "integer" -> value.toLongOrNull()?.let { JsonPrimitive(it) }
            "bool", "boolean" -> value.toBooleanStrictOrNull()?.let { JsonPrimitive(it) }
            else -> null
        } ?: JsonPrimitive(value)

        private fun encoded(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

        fun Any?.fields(): Fields = (this as? Map<*, *>)?.entries?.associate { it.key.toString() to it.value }.orEmpty()
        fun Any?.text(): String? = when (this) { null, is Map<*, *>, is List<*> -> null; else -> toString() }
        private fun Any?.long(): Long? = when (this) { is Number -> toLong(); is String -> trim().toLongOrNull(); else -> null }
        private fun Any?.int(): Int? = long()?.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong())?.toInt()
    }
}

/** Runs the searches that imported definitions describe. */
@Singleton
class SearchDefinitionClient @Inject constructor(private val http: SearchHttp) {
    suspend fun search(source: SearchSource, query: TorrentQuery): List<TorrentRelease> {
        val definition = SearchDefinition.parse(source.definition)
        var failure: Exception? = null
        for (search in definition.searches(query)) {
            val texts = if (search == DefinitionSearch.KEYWORD) query.queries else listOf("")
            val results = coroutineScope {
                texts.map { text ->
                    async {
                        try { Result.success(pages(definition, search, query, text, source.name)) }
                        catch (e: CancellationException) { throw e }
                        catch (e: Exception) { Result.failure(e) }
                    }
                }.awaitAll()
            }
            results.forEach { result -> (result.exceptionOrNull() as? Exception)?.let { failure = it } }
            val found = results.flatMap { it.getOrDefault(emptyList()) }
            if (found.isNotEmpty()) return found
            if (results.any { it.isSuccess }) failure = null
        }
        failure?.let { throw it }
        return emptyList()
    }

    private suspend fun pages(definition: SearchDefinition, search: DefinitionSearch, query: TorrentQuery, text: String,
        source: String): List<TorrentRelease> {
        val found = mutableListOf<TorrentRelease>()
        var page = 0
        var cursor: String? = null
        while (true) {
            val request = definition.request(search, query, text, page, cursor) ?: break
            val answer = try { definition.parse(http.text(request), search, page, source) }
                catch (e: CancellationException) { throw e }
                // Later pages only add to what the first one found.
                catch (e: Exception) { if (page == 0) throw e else break }
            found += answer.releases
            if (!answer.next || found.size >= definition.maxResults) break
            cursor = answer.cursor
            page++
            delay(PAGE_DELAY_MS)
        }
        return found.take(definition.maxResults).map { it.copy(byId = search != DefinitionSearch.KEYWORD) }
    }

    private companion object { const val PAGE_DELAY_MS = 200L }
}
