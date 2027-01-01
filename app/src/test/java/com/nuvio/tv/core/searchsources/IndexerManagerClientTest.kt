package com.nuvio.tv.core.searchsources

import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private const val HASH = "0123456789abcdef0123456789abcdef01234567"

class IndexerManagerClientTest {
    private val server = MockWebServer()
    private val client = IndexerManagerClient(SearchHttp())
    private val movie = TorrentQuery("tt0000001", false, null, null, listOf("Some Film 2001"))

    @Before fun start() = server.start()
    @After fun stop() = server.close()

    private fun serve(answer: (RecordedRequest) -> MockResponse) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = answer(request)
        }
    }

    private fun ok(body: String) = MockResponse(body = body)
    private fun source(kind: SearchSourceKind) =
        SearchSource(name = "Mine", kind = kind, url = server.url("/").toString(), apiKey = "secret")

    private fun feed(vararg items: String) = "<rss xmlns:torznab=\"http://torznab.com/schemas/2015/feed\"><channel>" +
        items.joinToString("") { "<item>$it</item>" } + "</channel></rss>"

    @Test
    fun `jackett is asked by id and by name`() = runBlocking {
        serve { request ->
            val url = request.url
            assertEquals("/api/v2.0/indexers/all/results/torznab/api", url.encodedPath)
            assertEquals("secret", url.queryParameter("apikey"))
            when (url.queryParameter("t")) {
                "movie" -> { assertEquals("0000001", url.queryParameter("imdbid"))
                    ok(feed("<title>By.Id</title><link>https://x.example/a</link><torznab:attr name=\"infohash\" value=\"$HASH\"/><torznab:attr name=\"seeders\" value=\"4\"/><size>9</size>")) }
                else -> { assertEquals("Some Film 2001", url.queryParameter("q"))
                    ok(feed("<title>By.Name</title><link>https://x.example/b</link><jackettindexer id=\"i\">Index</jackettindexer>")) }
            }
        }
        val found = client.search(source(SearchSourceKind.JACKETT), movie)
        assertEquals(TorrentRelease("By.Id", HASH, size = 9, seeders = 4, source = "Mine", byId = true), found[0])
        assertEquals(TorrentRelease("By.Name", torrentUrl = "https://x.example/b", source = "Index"), found[1])
    }

    @Test
    fun `one failing search leaves the other's results, and both failing throws`() {
        serve { if (it.url.queryParameter("t") == "movie") MockResponse(code = 500) else ok(feed("<title>A</title><link>magnet:?xt=urn:btih:$HASH</link>")) }
        assertEquals(HASH, runBlocking { client.search(source(SearchSourceKind.JACKETT), movie) }.single().infoHash)
        serve { MockResponse(code = 401) }
        assertEquals(401, assertThrows(SearchHttpException::class.java) {
            runBlocking { client.search(source(SearchSourceKind.JACKETT), movie) } }.code)
    }

    @Test
    fun `prowlarr is searched by name, and by id at each indexer that knows ids`() = runBlocking {
        serve { request ->
            val path = request.url.encodedPath
            if (path != "/1/api") assertEquals("secret", request.headers["X-Api-Key"])
            when (path) {
                "/api/v1/indexer" -> ok("""[{"id":1,"enable":true,"protocol":"torrent","capabilities":{"movieSearchParams":["q","imdbId"]}},
                    {"id":2,"enable":true,"protocol":"torrent","capabilities":{"movieSearchParams":["q"]}},
                    {"id":3,"enable":true,"protocol":"usenet"},{"id":4,"enable":false,"protocol":"torrent"}]""")
                "/1/api" -> ok(feed("<title>By.Id</title><link>magnet:?xt=urn:btih:$HASH</link>"))
                "/api/v1/search" -> ok("""[{"title":"By.Name","protocol":"torrent","downloadUrl":"http://p.example/dl","size":3,"seeders":2,"indexer":"Index"},
                    {"title":"News","protocol":"usenet","downloadUrl":"http://p.example/nzb"}]""")
                else -> MockResponse(code = 404)
            }
        }
        assertEquals(listOf("By.Id", "By.Name"), client.search(source(SearchSourceKind.PROWLARR), movie).map { it.title })
        client.verify(source(SearchSourceKind.PROWLARR))
    }

    @Test
    fun `hashes are read in both spellings`() {
        assertEquals(HASH, IndexerManagerClient.normalizedHash(HASH.uppercase()))
        assertEquals("00443214c74254b635cf84653a56d7c675be77df", IndexerManagerClient.normalizedHash("ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"))
        assertNull(IndexerManagerClient.normalizedHash("0".repeat(40)))
        assertNull(IndexerManagerClient.normalizedHash("abc"))
    }

    @Test
    fun `a download link leads to its hash, by a redirect or by the file`() = runBlocking {
        val info = "d6:lengthi5e4:name4:filee"
        val file = "d8:announce10:http://a.b4:info${info}e".toByteArray()
        serve { when (it.url.encodedPath) {
            "/magnet" -> MockResponse(code = 302, headers = okhttp3.Headers.headersOf("Location", "magnet:?xt=urn:btih:$HASH&tr=udp"))
            "/file" -> MockResponse.Builder().code(200).body(Buffer().write(file)).build()
            else -> ok("<html>log in</html>")
        } }
        fun link(path: String) = TorrentRelease(path, torrentUrl = server.url(path).toString())
        val resolved = TorrentLinks(SearchHttp()).resolve(listOf(link("/magnet"), link("/file"), link("/login")))
        assertEquals(listOf("/magnet", "/file"), resolved.map { it.title })
        assertEquals(HASH, resolved[0].infoHash)
        assertEquals(java.security.MessageDigest.getInstance("SHA-1").digest(info.toByteArray()).joinToString("") { "%02x".format(it) },
            resolved[1].infoHash)
        assertTrue(resolved.all { it.torrentUrl == null })
        assertNull(TorrentLinks.infoHash("d4:infod3:abc".toByteArray()))
    }
}
