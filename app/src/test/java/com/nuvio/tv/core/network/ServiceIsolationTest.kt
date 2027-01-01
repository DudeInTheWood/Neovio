package com.nuvio.tv.core.network

import com.nuvio.tv.core.sync.serviceClientId
import com.nuvio.tv.ui.screens.player.PlayerPlaybackNetworking
import com.nuvio.tv.ui.screens.settings.hostOnly
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ServiceIsolationTest {
    private val server = MockWebServer()
    private val headers = mapOf(
        "Authorization" to "Bearer a", "Cookie" to "s=1", "X-Plex-Token" to "t", "Referer" to "https://source.test/"
    )

    @After
    fun tearDown() {
        ServiceSwitches.setOn(OutsideService.TORBOX, true)
        server.shutdown()
    }

    private fun redirectTo(host: String) {
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "http://$host:${server.port}/b"))
        server.enqueue(MockResponse().setBody("ok"))
    }

    private fun checkRedirect(client: OkHttpClient, toHost: String, keepsLogin: Boolean) {
        redirectTo(toHost)
        val request = Request.Builder().url("http://localhost:${server.port}/a")
            .apply { headers.forEach { (name, value) -> header(name, value) } }.build()
        client.newCall(request).execute().close()
        assertEquals("t", server.takeRequest().getHeader("X-Plex-Token"))
        val second = server.takeRequest()
        assertEquals("https://source.test/", second.getHeader("Referer"))
        if (keepsLogin) {
            assertEquals("t", second.getHeader("X-Plex-Token"))
            assertEquals("s=1", second.getHeader("Cookie"))
        } else {
            listOf("X-Plex-Token", "Cookie", "Authorization").forEach { assertNull(it, second.getHeader(it)) }
        }
    }

    @Test
    fun `a stream login is dropped when a redirect leaves its service`() {
        checkRedirect(PlayerPlaybackNetworking.playbackHttpClient, "127.0.0.1", keepsLogin = false)
        checkRedirect(PlayerPlaybackNetworking.createHttpClient(headers), "127.0.0.1", keepsLogin = false)
    }

    @Test
    fun `a stream login stays on a redirect inside its service`() {
        checkRedirect(PlayerPlaybackNetworking.createHttpClient(headers), "localhost", keepsLogin = true)
    }

    @Test
    fun `a service that is off is never contacted`() {
        val client = OkHttpClient.Builder().addInterceptor(ServiceSwitchInterceptor).build()
        ServiceSwitches.setOn(OutsideService.TORBOX, false)
        assertThrows(ServiceSwitchedOffException::class.java) {
            client.newCall(Request.Builder().url("https://api.torbox.app/v1/api/user/me").build()).execute()
        }
        assertTrue(ServiceSwitches.isOn(OutsideService.TRAKT))
        server.enqueue(MockResponse().setBody("ok"))
        client.newCall(Request.Builder().url(server.url("/")).build()).execute().use { assertEquals(200, it.code) }
    }

    @Test
    fun `hosts map to the service that owns them only`() {
        assertEquals(OutsideService.TRAKT, OutsideService.forHost("api.trakt.tv"))
        assertEquals(OutsideService.YOUTUBE, OutsideService.forHost("img.youtube.com"))
        assertNull(OutsideService.forHost("nottrakt.tv"))
        assertNull(OutsideService.forHost("torbox.app.evil.com"))
    }

    @Test
    fun `each service sees its own device id`() {
        val plex = serviceClientId("nuvio-tv-abc", "plex")
        assertNotEquals(plex, serviceClientId("nuvio-tv-abc", "jellyfin"))
        assertEquals(plex, serviceClientId("nuvio-tv-abc", "plex"))
        assertFalse("nuvio" in plex || "abc" == plex)
    }

    @Test
    fun `an address is shown without the key inside it`() {
        assertEquals("addon.test", hostOnly("https://user:pass@addon.test/torbox=SECRET/manifest.json?key=SECRET"))
    }
}
