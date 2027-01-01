package com.nuvio.tv.core.searchsources

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

private const val HASH = "0123456789abcdef0123456789abcdef01234567"
private const val OTHER = "89abcdef0123456789abcdef0123456789abcdef"

class SearchDefinitionTest {
    private val movie = TorrentQuery("tt0000001", false, null, null, listOf("Some Film 2001"))
    private val episode = TorrentQuery("tt0000002", true, 1, 2, listOf("Some Show S01E02", "Some Show S01"))

    private fun definition(body: String, capabilities: String = "keyword_search: true") = SearchDefinition.parse(
        "id: sample\ndisplay_name: Sample\ncapabilities: { $capabilities }\n" + body.trimIndent())

    @Test
    fun `a text search puts the name in the query and reads plain fields`() {
        val sample = definition("""
            api: { urls: { keyword: "https://a.example/search?limit=5" } }
            query_params: { type: query_params, param_name: q }
            response_format: { type: direct_json, results_path: "$" }
            empty_check: { type: field_value, field: "[0].name", equals: "No results" }
            field_mappings: { infohash: info_hash, name: { source: name }, size_bytes: size, seeders: { source: seeders, conversion: string_to_int } }
        """)
        assertEquals(listOf(DefinitionSearch.KEYWORD), sample.searches(movie))
        assertEquals("a.example", sample.host)
        val request = sample.request(DefinitionSearch.KEYWORD, movie, "Some Film 2001", 0, null)!!
        assertEquals("https://a.example/search?limit=5&q=Some%20Film%202001", request.url.toString())
        val page = sample.parse("""[{"info_hash":"${HASH.uppercase()}","name":"Some.Film.2001","size":"1000","seeders":"7"},
            {"info_hash":"0000000000000000000000000000000000000000","name":"nothing"}]""", DefinitionSearch.KEYWORD, 0, "Sample")
        assertEquals(listOf(TorrentRelease("Some.Film.2001", HASH, size = 1000, seeders = 7, source = "Sample")), page.releases)
        assertTrue(!page.next)
        assertTrue(sample.parse("""[{"info_hash":"$HASH","name":"No results"}]""", DefinitionSearch.KEYWORD, 0, "").releases.isEmpty())
    }

    @Test
    fun `an id search fills the address and reads seeders and size from the name`() {
        val sample = definition("""
            api: { urls: { movie: "https://b.example/movie/{imdb_id}.json", series: "https://b.example/series/{imdb_id}:{season}:{episode}.json" } }
            path_params: { type: path_params }
            response_format: { type: json, results_path: streams }
            field_mappings: { infohash: { source: infoHash, conversion: lowercase }, name: { source: title, conversion: { type: replace, find: "\n", replace: " " } } }
            special_parsers:
              seeders: { source: title, pattern: "S:(\\d+)", capture_group: 1 }
              size_bytes: { source: title, pattern: "Z:([\\d.]+)\\s*(MB|GB)", parser_type: size_with_unit }
        """, "imdb_search: true, series_support: true")
        assertEquals("https://b.example/movie/tt0000001.json",
            sample.request(DefinitionSearch.IMDB, movie, "", 0, null)!!.url.toString())
        assertEquals("https://b.example/series/tt0000002:1:2.json",
            sample.request(DefinitionSearch.SERIES, episode, "", 0, null)!!.url.toString())
        val release = sample.parse("""{"streams":[{"infoHash":"$HASH","title":"Some.Film\nS:12 Z:1.5 GB"}]}""",
            DefinitionSearch.IMDB, 0, "x").releases.single()
        assertEquals(12, release.seeders)
        assertEquals(1610612736L, release.size)
        assertEquals("Some.Film S:12 Z:1.5 GB", release.title)
    }

    @Test
    fun `nested results take their parent's fields into the name`() {
        val sample = definition("""
            api: { urls: { imdb: "https://c.example/list" } }
            query_params: { param_name: query }
            response_format: { type: json, results_path: data.movies }
            nested_results: { enabled: true, items_field: torrents, parent_fields: [ { source: title_long, fallback: title, name: _movie } ] }
            field_mappings: { infohash: hash, name: "{_movie} [{quality} {type}]", size_bytes: size_bytes, seeders: seeds }
        """, "imdb_search: true")
        val page = sample.parse("""{"data":{"movies":[{"title":"Film","torrents":[
            {"hash":"$HASH","quality":"1080p","type":"web","size_bytes":5,"seeds":1},{"hash":"$OTHER","quality":"720p","seeds":2}]}]}}""",
            DefinitionSearch.IMDB, 0, "")
        assertEquals(listOf("Film [1080p web]", "Film [720p ]"), page.releases.map { it.title })
    }

    @Test
    fun `pages follow a number in the address, a cursor, and an offset in the body`() {
        val numbered = definition("""
            api: { urls: { keyword: "https://d.example/{query}/?page={page}" } }
            path_params: { type: path_params }
            pagination: { type: page, max_pages: 2, page: { param_name: page, start_page: 1, has_more_field: links.next, location: path } }
            response_format: { results_path: results }
            field_mappings: { infohash: h, name: n }
        """)
        assertEquals("https://d.example/Some%20Film/?page=2",
            numbered.request(DefinitionSearch.KEYWORD, movie, "Some Film", 1, null)!!.url.toString())
        val answer = """{"results":[{"h":"$HASH","n":"a"}],"links":{"next":"more"}}"""
        assertTrue(numbered.parse(answer, DefinitionSearch.KEYWORD, 0, "").next)
        assertTrue(!numbered.parse(answer, DefinitionSearch.KEYWORD, 1, "").next)

        val cursor = definition("""
            api: { urls: { keyword: "https://e.example/s" } }
            query_params: { param_name: q }
            pagination: { type: cursor, cursor_field: meta.next, cursor_param: after }
            response_format: { results_path: items }
            field_mappings: { infohash: h, name: n }
        """)
        val first = cursor.parse("""{"items":[{"h":"$HASH","n":"a"}],"meta":{"next":"abc"}}""", DefinitionSearch.KEYWORD, 0, "")
        assertEquals("abc", first.cursor)
        assertEquals("https://e.example/s?q=x&after=abc", cursor.request(DefinitionSearch.KEYWORD, movie, "x", 1, "abc")!!.url.toString())

        val posted = definition("""
            api: { method: POST, base_url: "https://f.example/s", params: [ { name: size, value: 10, location: body, value_type: int } ] }
            query_params: { type: query_params, param_name: text }
            pagination: { type: offset, page_size: 10, offset: { param_name: from, location: body } }
            response_format: { results_path: hits }
            field_mappings: { infohash: h, name: n }
        """)
        val body = okio.Buffer().also { posted.request(DefinitionSearch.KEYWORD, movie, "x", 1, null)!!.body!!.writeTo(it) }.readUtf8()
        assertEquals("""{"size":10,"text":"x","from":10}""", body)
    }

    @Test
    fun `a feed and a wrapped answer are read too`() {
        val feed = definition("""
            api: { base_url: "https://g.example/rss" }
            query_params: { param_name: q }
            response_format: { type: rss, results_path: channel.item }
            field_mappings: { infohash: infoHash, name: title, size_bytes: size_bytes, seeders: seeders }
        """)
        val item = feed.parse("""<rss xmlns:x="urn:x"><channel><item><title>A</title><x:infoHash>$HASH</x:infoHash>
            <x:seeders>3</x:seeders><x:size>1.5 GiB</x:size></item></channel></rss>""", DefinitionSearch.KEYWORD, 0, "").releases.single()
        assertEquals(3, item.seeders)
        assertEquals(1610612736L, item.size)
        val wrapped = definition("""
            api: { base_url: "https://h.example" }
            response_format: { type: jina_wrapped, results_path: results }
            field_mappings: { infohash: h, name: n }
        """)
        assertEquals(1, wrapped.parse("""{"data":{"content":"{\"results\":[{\"h\":\"$HASH\",\"n\":\"a\"}]}"}}""",
            DefinitionSearch.KEYWORD, 0, "").releases.size)
    }

    @Test
    fun `a series without id support is searched by name`() {
        val sample = definition("""
            api: { urls: { keyword: "https://a.example" } }
        """, "keyword_search: true, imdb_search: true, series_support: false")
        assertEquals(listOf(DefinitionSearch.KEYWORD), sample.searches(episode))
        assertEquals(listOf(DefinitionSearch.IMDB, DefinitionSearch.KEYWORD), sample.searches(movie))
    }

    @Test
    fun `what cannot be searched is refused`() {
        assertThrows(Exception::class.java) { SearchDefinition.parse("just text") }
        assertThrows(Exception::class.java) { definition("""api: { base_url: "ftp://a.example" }""") }
        assertThrows(Exception::class.java) { definition("""api: { base_url: "https://a.example" }""", "keyword_search: false") }
        assertNull(SearchDefinition.size("none"))
        assertEquals(366_999_961L, SearchDefinition.size("350 MB")?.minus(1639))
    }
}
