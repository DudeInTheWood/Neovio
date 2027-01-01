package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.data.repository.SkipIntroRepository
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.ui.screens.player.audiosync.usesOpenSubtitles
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerLookupPrivacyTest {
    private val skipTimes = mockk<SkipIntroRepository>(relaxed = true)

    private fun controller(online: Boolean) = mockk<PlayerRuntimeController>(relaxed = true) {
        every { skipIntroEnabled } returns true
        every { skipIntroOnlineLookupEnabled } returns online
        every { contentType } returns "series"
        every { scope } returns CoroutineScope(Dispatchers.Unconfined)
        every { skipIntroRepository } returns skipTimes
        every { currentVideoId } returns "mal:57658:1"
    }

    @Test
    fun `skip times are only looked up online when allowed`() {
        val off = controller(online = false)
        off.fetchSkipIntervals("mal:57658", 1, 1)
        coVerify(exactly = 0) { skipTimes.getSkipIntervalsForMal(any(), any(), any(), any(), any()) }

        val on = controller(online = true)
        on.fetchSkipIntervals("mal:57658", 1, 1)
        coVerify(exactly = 1) { skipTimes.getSkipIntervalsForMal("57658", 1, any(), any(), any()) }
    }

    @Test
    fun `OpenSubtitles is not asked once its addon is gone or off`() {
        fun addon(url: String, on: Boolean) = mockk<Addon> {
            every { baseUrl } returns url
            every { enabled } returns on
        }
        val cinemeta = addon("https://v3-cinemeta.strem.io", true)

        assertTrue(usesOpenSubtitles(listOf(cinemeta, addon("https://opensubtitles-v3.strem.io", true))))
        assertFalse(usesOpenSubtitles(listOf(cinemeta, addon("https://opensubtitles-v3.strem.io", false))))
        assertFalse(usesOpenSubtitles(listOf(cinemeta)))
    }

    @Test
    fun `asking for online subtitles covers only the video that is playing`() {
        var video = "tt1:1:1"
        val player = mockk<PlayerRuntimeController>(relaxed = true) {
            every { contentId } returns "tt1"
            every { contentType } returns "series"
            every { currentVideoId } answers { video }
            every { onlineSubtitlesRequestedFor } returns SubtitleFetchRequest("series", "tt1", "tt1:1:1")
        }
        assertTrue(player.wantsOnlineSubtitles())
        video = "tt1:1:2"
        assertFalse(player.wantsOnlineSubtitles())
    }
}
