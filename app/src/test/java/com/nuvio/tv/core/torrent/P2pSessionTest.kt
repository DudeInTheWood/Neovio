package com.nuvio.tv.core.torrent

import android.content.Context
import com.nuvio.tv.R
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class P2pSessionTest {
    @Test
    fun `P2P starts off and cannot be turned on while its switch is hidden`() {
        val session = P2pSession()
        assertFalse(session.enabled.value)
        session.setEnabled(true)
        assertFalse(session.enabled.value)
    }

    @Test
    fun `a new launch turns P2P off and hides its switch`() {
        val session = P2pSession()
        session.showControls()
        session.setEnabled(true)
        assertTrue(session.enabled.value)

        session.reset()
        assertFalse(session.enabled.value)
        assertFalse(session.controlsVisible.value)
    }

    @Test
    fun `no torrent starts while P2P is off`() {
        val context = mockk<Context>(relaxed = true) { every { getString(R.string.p2p_off_message) } returns "off" }
        val settings = mockk<TorrentSettings> { every { p2pSession } returns P2pSession() }
        val service = TorrentService(context, settings)
        val error = assertThrows(IllegalStateException::class.java) {
            runBlocking { service.startStream("a".repeat(40), 0) }
        }
        assertEquals("off", error.message)
    }
}
