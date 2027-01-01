package com.nuvio.tv.core.searchsources

import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.repository.AddonRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class SearchSourceImporterTest {
    private val server = MockWebServer()
    private val files = mutableMapOf<String, String>()
    private var saved = SearchSourceConfiguration()
    private val settings = mockk<SearchSourceSettings> {
        every { update(any(), any()) } answers {
            secondArg<(SearchSourceConfiguration) -> SearchSourceConfiguration>()(saved).also { saved = it }
        }
    }
    private val addons = mockk<AddonRepository>()
    private val importer = SearchSourceImporter(SearchHttp(), settings, addons)

    @Before
    fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) =
                files[request.url.encodedPath]?.let { MockResponse(body = it) } ?: MockResponse(code = 404)
        }
        server.start()
    }

    @After fun stop() = server.close()

    private fun definition(id: String) = """
        id: $id
        capabilities: { keyword_search: true }
        api: { base_url: "https://$id.example/search" }
    """.trimIndent()

    private fun import(path: String) = runBlocking { importer.import(server.url(path).toString()) }

    @Test
    fun `everything in a list is added at once, and again without doubling`() {
        files["/lists/index.yaml"] = "engines:\n  - { name: One, path: one.yaml }\n  - { path: lists/two.yaml }\n  - missing.yaml"
        files["/lists/one.yaml"] = definition("one")
        files["/lists/two.yaml"] = definition("two")
        val result = import("/lists/index.yaml") as ImportResult.Sources
        assertEquals(listOf("one", "two"), result.sources.map { it.name })
        assertEquals(1, result.skipped)
        saved = saved.copy(sources = saved.sources.map { it.copy(enabled = it.name != "one") })
        import("/lists/index.yaml")
        assertEquals(listOf("one" to false, "two" to true), saved.sources.map { it.name to it.enabled })
    }

    @Test
    fun `one definition, a page, and a dead link`() {
        files["/one.yaml"] = definition("one")
        files["/page"] = "<html><body>hello: there</body></html>"
        assertEquals(1, (import("/one.yaml") as ImportResult.Sources).sources.size)
        assertEquals(ImportResult.Problem.NOT_A_SOURCE, import("/page"))
        assertEquals(ImportResult.Problem.UNREACHABLE, import("/gone"))
        assertEquals(ImportResult.Problem.INVALID_LINK, runBlocking { importer.import("not a link") })
    }

    @Test
    fun `a stream addon's link adds the addon`() {
        files["/manifest.json"] = """{"id":"a.b","name":"Mine","resources":["stream"],"types":["movie"]}"""
        val addon = mockk<Addon>(relaxed = true) { every { name } returns "Mine" }
        coEvery { addons.fetchAddon(any()) } returns NetworkResult.Success(addon)
        coEvery { addons.addAddon(any()) } returns Unit
        assertEquals(ImportResult.Addon("Mine"), import("/manifest.json"))
        coVerify { addons.addAddon(server.url("/manifest.json").toString()) }
    }

    @Test
    fun `a page that shows a file is read as the file`() {
        fun address(link: String) = SearchSourceImporter.address(link).toString()
        assertEquals("https://raw.githubusercontent.com/o/r/main/a/list.yaml", address("https://github.com/o/r/blob/main/a/list.yaml"))
        assertEquals("https://raw.githubusercontent.com/o/r/main/a/metadata.yaml", address("github.com/o/r/tree/main/a"))
        assertEquals("https://gitlab.com/o/g/r/-/raw/main/list.yaml", address("https://gitlab.com/o/g/r/-/blob/main/list.yaml"))
        assertEquals("https://a.example/manifest.json", address(" stremio://a.example/manifest.json "))
    }
}
