package com.nuvio.tv.data.repository

import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.core.network.SavedCatalogCacheInterceptor
import com.nuvio.tv.core.network.SavedCatalogRequestPrivacyInterceptor
import com.nuvio.tv.data.local.LayoutPreferenceDataStore
import com.nuvio.tv.data.remote.api.AddonApi
import com.nuvio.tv.domain.model.CatalogRow
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import okhttp3.Cache
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.util.concurrent.TimeUnit

class SavedCatalogTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val server = MockWebServer()
    private lateinit var repository: CatalogRepositoryImpl

    @Before
    fun setUp() {
        server.start()
        repository = newRepository()
    }

    @After
    fun tearDown() = server.shutdown()

    @Test
    fun `nothing saved gives no row and no request`() = runBlocking {
        assertNull(saved())
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `public catalogs are saved and normal loads still ask the addon`() = runBlocking {
        val policies = listOf(null, "no-cache", "public, max-age=0, must-revalidate")
        policies.forEachIndexed { index, policy ->
            enqueue("old$index", policy)
            enqueue("new$index", policy)
            val catalogId = "cat$index"
            assertEquals(policy, listOf("old$index"), fetch(catalogId).ids())
            assertEquals(policy, listOf("old$index"), saved(catalogId)?.ids())
            assertEquals("$policy must not be served as fresh", listOf("new$index"), fetch(catalogId).ids())
            assertEquals(policy, listOf("new$index"), saved(catalogId)?.ids())
        }
        assertEquals(policies.size * 2, server.requestCount)
    }

    @Test
    fun `a not-modified no-store answer removes the saved copy`() = runBlocking {
        enqueue("a", "no-cache", etag = "v1")
        fetch()
        server.enqueue(MockResponse().setResponseCode(304).setHeader("Cache-Control", "no-store").setHeader("ETag", "v1"))
        assertEquals(listOf("a"), fetch().ids())
        assertNull(saved())
    }

    @Test
    fun `private and no-store catalogs never become Home snapshots`() = runBlocking {
        listOf("no-store", "private, max-age=60", "private, no-store").forEachIndexed { index, policy ->
            val catalogId = "sensitive$index"
            enqueue("sensitive", policy)
            assertEquals(listOf("sensitive"), fetch(catalogId).ids())
            repository = newRepository()
            assertNull(saved(catalogId))
        }
        assertEquals(3, server.requestCount)
    }

    @Test
    fun `failed answers and searches are not saved`() = runBlocking {
        enqueue("a", null)
        fetch()
        server.enqueue(MockResponse().setResponseCode(500))
        repository.load("top").last()
        assertEquals(listOf("a"), saved()?.ids())

        enqueue("hit", "no-store")
        repository.load("top", mapOf("search" to "hit")).last()
        assertNull(repository.getSavedCatalog(base(), "addon", "Addon", "top", "Top", "movie", extraArgs = mapOf("search" to "hit")))
    }

    /** Old and new time to the first row with an addon that takes [ADDON_DELAY_MS] to answer. */
    @Test
    fun `the saved copy does not wait for a slow addon`() = runBlocking {
        enqueue("a", "no-cache")
        fetch()
        server.enqueue(
            MockResponse().setBody(body("b")).setHeadersDelay(ADDON_DELAY_MS, TimeUnit.MILLISECONDS)
        )
        // A new process: same disk, nothing in memory.
        repository = newRepository()
        val savedMs = timeMs { assertEquals(listOf("a"), saved()?.ids()) }
        val networkMs = timeMs { assertEquals(listOf("b"), fetch().ids()) }
        println("SAVED_CATALOG_TIMING saved=${savedMs}ms network=${networkMs}ms addonDelay=${ADDON_DELAY_MS}ms")
        assert(savedMs < networkMs)
    }

    private inline fun timeMs(block: () -> Unit): Long {
        val start = System.nanoTime()
        block()
        return (System.nanoTime() - start) / 1_000_000
    }

    private var cache: Cache? = null

    private fun newRepository(): CatalogRepositoryImpl {
        cache?.close()
        val disk = Cache(folder.root.resolve("http"), 10L * 1024 * 1024).also { cache = it }
        val client = OkHttpClient.Builder()
            .cache(disk)
            .addInterceptor(SavedCatalogRequestPrivacyInterceptor)
            .addNetworkInterceptor(SavedCatalogCacheInterceptor(disk))
            .build()
        val api = Retrofit.Builder()
            .baseUrl(server.url("/"))
            .client(client)
            .addConverterFactory(
                MoshiConverterFactory.create(Moshi.Builder().add(KotlinJsonAdapterFactory()).build())
            )
            .build()
            .create(AddonApi::class.java)
        return CatalogRepositoryImpl(
            context = mockk(relaxed = true),
            api = api,
            layoutPreferenceDataStore = mockk<LayoutPreferenceDataStore>(relaxed = true) {
                every { customPosterUrlPattern } returns flowOf("")
                every { customPosterEnabledScreens } returns flowOf(emptySet())
            },
            serverCatalog = mockk(relaxed = true)
        )
    }

    private fun base() = server.url("/").toString().trimEnd('/')

    private fun body(id: String) = """{"metas":[{"id":"$id","type":"movie","name":"$id"}]}"""

    private fun enqueue(id: String, cacheControl: String?, etag: String? = null) {
        val response = MockResponse().setBody(body(id))
        cacheControl?.let { response.setHeader("Cache-Control", it) }
        etag?.let { response.setHeader("ETag", it) }
        server.enqueue(response)
    }

    private fun CatalogRepositoryImpl.load(catalogId: String, extraArgs: Map<String, String> = emptyMap()) =
        getCatalog(base(), "addon", "Addon", catalogId, "Top", "movie", extraArgs = extraArgs)

    private suspend fun fetch(catalogId: String = "top"): CatalogRow =
        (repository.load(catalogId).last() as NetworkResult.Success).data

    private suspend fun saved(catalogId: String = "top"): CatalogRow? =
        repository.getSavedCatalog(base(), "addon", "Addon", catalogId, "Top", "movie")

    private fun CatalogRow.ids() = items.map { it.id }

    private companion object {
        const val ADDON_DELAY_MS = 800L
    }
}
