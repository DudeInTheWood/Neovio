package com.nuvio.tv.core.network

import com.nuvio.tv.core.searchsources.SearchHttp
import kotlinx.coroutines.runBlocking
import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.TimeUnit

class TransportPrivacyTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun `loopback and LAN HTTP can keep same origin credentials`() {
        for (host in listOf("127.0.0.1", "192.168.1.10", "localhost")) {
            assertTrue(CredentialRedirectGuard.isSameService(
                "http://$host:8096/a".toHttpUrl(), "http://$host:8096/b".toHttpUrl()))
        }
        assertTrue(CredentialRedirectGuard.isSameService(
            "https://api.example.com/a".toHttpUrl(), "https://api.example.com/b".toHttpUrl()))
    }

    @Test fun `HTTPS sibling hosts require verified registered domain evidence`() {
        val source = "https://api.example.com/a".toHttpUrl()
        val target = "https://cdn.example.com/b".toHttpUrl()

        // JVM tests using OkHttp's Android variant may not have the public suffix asset
        // initialized. A missing list must fail closed, not be treated as a trusted CDN.
        val sourceDomain = runCatching { source.topPrivateDomain() }.getOrNull()
        val targetDomain = runCatching { target.topPrivateDomain() }.getOrNull()
        val verifiedSiblings = sourceDomain == "example.com" && targetDomain == "example.com"
        assertEquals(verifiedSiblings, CredentialRedirectGuard.isSameService(source, target))
    }

    @Test fun `scheme port and plaintext cross host are separate credential boundaries`() {
        val origin = "https://api.example.com/a".toHttpUrl()
        for (target in listOf("http://api.example.com/b", "http://cdn.example.com/b",
            "https://api.example.com:8443/b", "https://other.com/b")) {
            assertFalse(target, CredentialRedirectGuard.isSameService(origin, target.toHttpUrl()))
        }
        assertFalse(CredentialRedirectGuard.isSameService(
            "http://api.example.com/a".toHttpUrl(), "http://cdn.example.com/b".toHttpUrl()))
    }

    @Test fun `credentials are removed on a cross port redirect but local playback still succeeds`() {
        MockWebServer().use { source ->
            MockWebServer().use { destination ->
                source.enqueue(MockResponse().setResponseCode(302).setHeader("Location", destination.url("/video")))
                destination.enqueue(MockResponse().setBody("local video"))
                val request = Request.Builder().url(source.url("/video"))
                    .header("X-Plex-Token", "test")
                    .header("Cookie", "session=test")
                    .header("Range", "bytes=0-")
                    .build()
                val client = OkHttpClient.Builder().addNetworkInterceptor(CredentialRedirectGuard).build()
                client.newCall(request).execute().use { assertEquals("local video", it.body!!.string()) }
                assertEquals("test", source.takeRequest(2, TimeUnit.SECONDS)!!.getHeader("X-Plex-Token"))
                val received = destination.takeRequest(2, TimeUnit.SECONDS)!!
                assertNull(received.getHeader("X-Plex-Token"))
                assertNull(received.getHeader("Cookie"))
                assertEquals("bytes=0-", received.getHeader("Range"))
            }
        }
    }

    @Test fun `same origin HTTP redirect retains playback credentials`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/video"))
            server.enqueue(MockResponse().setBody("local video"))
            val request = Request.Builder().url(server.url("/start"))
                .header("X-Plex-Token", "test").build()
            val client = OkHttpClient.Builder().addNetworkInterceptor(CredentialRedirectGuard).build()
            client.newCall(request).execute().use { assertEquals("local video", it.body!!.string()) }
            assertEquals("test", server.takeRequest(2, TimeUnit.SECONDS)!!.getHeader("X-Plex-Token"))
            assertEquals("test", server.takeRequest(2, TimeUnit.SECONDS)!!.getHeader("X-Plex-Token"))
        }
    }

    @Test fun `redirect to a known public HTTP endpoint is blocked before sending request`() {
        MockWebServer().use { source ->
            MockWebServer().use { destination ->
                source.enqueue(MockResponse().setResponseCode(302)
                    .setHeader("Location", "http://api.torbox.app:${destination.port}/"))
                destination.enqueue(MockResponse().setBody("must not be contacted"))
                val client = OkHttpClient.Builder()
                    .dns(object : Dns {
                        override fun lookup(hostname: String) = listOf(InetAddress.getByName("127.0.0.1"))
                    })
                    .addInterceptor(ServiceSwitchInterceptor)
                    .addNetworkInterceptor(ServiceSwitchInterceptor)
                    .build()
                val error = assertThrows(IOException::class.java) {
                    client.newCall(Request.Builder().url(source.url("/")).build()).execute()
                }
                assertTrue(error.message!!.contains("requires HTTPS"))
                assertEquals(0, destination.requestCount)
            }
        }
    }

    @Test fun `user configured search source keeps local HTTP but never forwards a key to another origin`() = runBlocking {
        MockWebServer().use { source ->
            MockWebServer().use { destination ->
                source.enqueue(MockResponse().setResponseCode(302).setHeader("Location", destination.url("/result")))
                destination.enqueue(MockResponse().setBody("search result"))
                val request = Request.Builder().url(source.url("/search"))
                    .header("X-Api-Key", "test-key").build()
                assertEquals("search result", SearchHttp().text(request))
                assertEquals("test-key", source.takeRequest(2, TimeUnit.SECONDS)!!.getHeader("X-Api-Key"))
                assertNull(destination.takeRequest(2, TimeUnit.SECONDS)!!.getHeader("X-Api-Key"))
            }
        }
    }

    @Test fun `known public services require HTTPS but loopback is allowed`() {
        val client = OkHttpClient.Builder().addInterceptor(ServiceSwitchInterceptor).build()
        val error = assertThrows(IOException::class.java) {
            client.newCall(Request.Builder().url("http://api.torbox.app/test").build()).execute()
        }
        assertTrue(error.message!!.contains("requires HTTPS"))
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("local"))
            client.newCall(Request.Builder().url(server.url("/")).build()).execute().use {
                assertEquals("local", it.body!!.string())
            }
        }
    }

    @Test fun `no store and private responses do not survive a cache lookup`() {
        MockWebServer().use { server ->
            Cache(folder.newFolder(), 1024 * 1024).use { cache ->
                val client = client(cache)
                listOf("no-store", "private, max-age=3600", "private, no-store").forEachIndexed { i, policy ->
                    val url = server.url("/catalog/movie/$i.json")
                    server.enqueue(MockResponse().setHeader("Cache-Control", policy).setBody("sensitive"))
                    client.newCall(Request.Builder().url(url).build()).execute().use {
                        assertEquals("sensitive", it.body!!.string())
                    }
                    assertCacheMiss(client, url.toString())
                }
                assertEquals(3, server.requestCount)
            }
        }
    }

    @Test fun `public no-cache catalog still supports fast Home snapshots`() {
        MockWebServer().use { server ->
            Cache(folder.newFolder(), 1024 * 1024).use { cache ->
                val client = client(cache)
                val url = server.url("/catalog/movie/public.json")
                server.enqueue(MockResponse().setHeader("Cache-Control", "no-cache").setBody("public"))
                client.newCall(Request.Builder().url(url).build()).execute().use { it.body!!.string() }
                client.newCall(Request.Builder().url(url).cacheControl(CacheControl.FORCE_CACHE).build())
                    .execute().use { assertEquals("public", it.body!!.string()) }
                assertEquals(1, server.requestCount)
            }
        }
    }

    @Test fun `a 304 with no-store evicts prior public catalog`() {
        MockWebServer().use { server ->
            Cache(folder.newFolder(), 1024 * 1024).use { cache ->
                val client = client(cache)
                val url = server.url("/catalog/movie/old.json")
                server.enqueue(MockResponse().setHeader("Cache-Control", "no-cache")
                    .setHeader("ETag", "v1").setBody("old"))
                client.newCall(Request.Builder().url(url).build()).execute().use { it.body!!.string() }
                server.enqueue(MockResponse().setResponseCode(304).setHeader("ETag", "v1")
                    .setHeader("Cache-Control", "no-store"))
                client.newCall(Request.Builder().url(url).build()).execute().use { assertEquals("old", it.body!!.string()) }
                assertCacheMiss(client, url.toString())
                assertEquals(2, server.requestCount)
            }
        }
    }

    @Test fun `credentialed request bypasses existing cache and does not persist response`() {
        MockWebServer().use { server ->
            Cache(folder.newFolder(), 1024 * 1024).use { cache ->
                val client = client(cache)
                val url = server.url("/catalog/movie/private.json")
                server.enqueue(MockResponse().setHeader("Cache-Control", "public, max-age=3600").setBody("anonymous"))
                val initial = Request.Builder().url(url).build()
                client.newCall(initial).execute().use { it.body!!.string() }
                val authenticated = initial.newBuilder().header("Authorization", "Bearer example").build()
                server.enqueue(MockResponse().setHeader("Cache-Control", "public, max-age=3600").setBody("personal"))
                client.newCall(authenticated).execute().use { assertEquals("personal", it.body!!.string()) }
                assertCacheMiss(client, url.toString())
                client.newCall(authenticated.newBuilder().cacheControl(CacheControl.FORCE_CACHE).build()).execute()
                    .use { assertEquals(504, it.code) }
                assertEquals(2, server.requestCount)
            }
        }
    }

    private fun client(cache: Cache) = OkHttpClient.Builder()
        .cache(cache)
        .addInterceptor(SavedCatalogRequestPrivacyInterceptor)
        .addNetworkInterceptor(SavedCatalogCacheInterceptor(cache))
        .build()

    private fun assertCacheMiss(client: OkHttpClient, url: String) {
        client.newCall(Request.Builder().url(url).cacheControl(CacheControl.FORCE_CACHE).build())
            .execute().use { assertEquals(504, it.code) }
    }
}
