package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.data.local.PlayerSettings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NextEpisodeHandoffTest {

    private val episodeMs = 40 * 60_000L
    private val nextInfo = NextEpisodeInfo(
        videoId = "v2",
        season = 1,
        episode = 2,
        title = "Ep",
        thumbnail = null,
        overview = null,
        released = null,
        hasAired = true,
        unairedMessage = null,
    )

    private inner class Credits(scope: TestScope, secondsLeft: Int) {
        val readings = MutableStateFlow(reading(secondsLeft))
        val start = MutableStateFlow(NextEpisodeStart.WHEN_EPISODE_ENDS)
        val shown = mutableListOf<Int?>()
        val result = scope.backgroundScope.async {
            NextEpisodeHandoff.awaitStart(readings, start) { shown += it }
        }
    }

    private fun reading(secondsLeft: Int, speed: Float = 1f) =
        CreditsReading(episodeMs - secondsLeft * 1_000L, episodeMs, speed)

    @Test
    fun `a ready episode waits through the credits without a countdown`() = runTest {
        val credits = Credits(this, secondsLeft = 90)
        runCurrent()
        for (left in 89 downTo 11) {
            credits.readings.value = reading(left)
            runCurrent()
        }
        assertFalse(credits.result.isCompleted)
        assertEquals(listOf<Int?>(null), credits.shown)
    }

    @Test
    fun `reaching the last second counts down but does not start before the real end`() = runTest {
        val credits = Credits(this, secondsLeft = 11)
        runCurrent()
        for (left in 10 downTo 0) {
            credits.readings.value = reading(left)
            runCurrent()
        }
        testScheduler.advanceTimeBy(60_000L)
        assertFalse(credits.result.isCompleted)
        assertEquals(listOf(null, 10, 9, 8, 7, 6, 5, 4, 3, 2, 1), credits.shown)

        credits.start.value = NextEpisodeStart.EPISODE_ENDED
        assertEquals(NextEpisodeStart.EPISODE_ENDED, credits.result.await())
    }

    @Test
    fun `the natural end settles before the switch`() = runTest {
        val credits = Credits(this, secondsLeft = 0)
        runCurrent()
        val endedAt = currentTime
        credits.start.value = NextEpisodeStart.EPISODE_ENDED
        runCurrent()
        assertFalse(credits.result.isCompleted)
        credits.result.await()
        assertEquals(NextEpisodeHandoff.SETTLE_MS, currentTime - endedAt)
    }

    @Test
    fun `pressing play starts at once`() = runTest {
        val credits = Credits(this, secondsLeft = 90)
        runCurrent()
        val pressedAt = currentTime
        credits.start.value = NextEpisodeStart.NOW
        assertEquals(NextEpisodeStart.NOW, credits.result.await())
        assertEquals(pressedAt, currentTime)
    }

    @Test
    fun `an episode that ended during the search starts as soon as the source is ready`() = runTest {
        val reason = NextEpisodeHandoff.awaitStart(
            MutableStateFlow(reading(0)),
            MutableStateFlow(NextEpisodeStart.EPISODE_ENDED)
        ) {}
        assertEquals(NextEpisodeStart.EPISODE_ENDED, reason)
        assertEquals(NextEpisodeHandoff.SETTLE_MS, currentTime)
    }

    @Test
    fun `seeking back during the countdown removes the countdown`() = runTest {
        val credits = Credits(this, secondsLeft = 5)
        runCurrent()
        credits.readings.value = reading(60)
        runCurrent()
        assertEquals(listOf(5, null), credits.shown)
        assertFalse(credits.result.isCompleted)
    }

    @Test
    fun `cancelling the wait stops it for good`() = runTest {
        val credits = Credits(this, secondsLeft = 20)
        runCurrent()
        credits.result.cancel()
        credits.start.value = NextEpisodeStart.EPISODE_ENDED
        credits.readings.value = reading(5)
        runCurrent()
        assertTrue(credits.result.isCancelled)
        assertEquals(listOf<Int?>(null), credits.shown)
    }

    @Test
    fun `countdown follows playback speed and needs a known duration`() {
        assertEquals(8, NextEpisodeHandoff.countdownSeconds(reading(16, speed = 2f)))
        assertNull(NextEpisodeHandoff.countdownSeconds(reading(8, speed = 0.5f)))
        assertNull(NextEpisodeHandoff.countdownSeconds(CreditsReading(5_000L, 0L)))
    }

    private fun actionAtEnd(
        state: PlayerUiState,
        inFlight: Boolean = false,
        enabled: Boolean = true,
        playable: Boolean = true,
    ) = NextEpisodeHandoff.actionAtEpisodeEnd(state, inFlight, enabled, playable)

    @Test
    fun `backing out of the card is respected when the episode ends`() {
        val declined = PlayerUiState(
            nextEpisode = nextInfo,
            postPlayDismissedForCurrentEpisode = true,
            nextEpisodeDeclined = true,
        )
        assertEquals(EpisodeEndAction.STOP, actionAtEnd(declined))
    }

    @Test
    fun `the end of the episode keeps a prepared next episode`() {
        val waiting = PlayerUiState(
            nextEpisode = nextInfo,
            postPlayMode = PostPlayMode.AutoPlay(nextInfo, sourceName = "X", waitingForEnd = true),
        )
        assertEquals(EpisodeEndAction.KEEP_WAITING, actionAtEnd(waiting, inFlight = true))
    }

    @Test
    fun `an end that never showed the card still goes on, unless auto-play is off or nothing is next`() {
        val state = PlayerUiState(nextEpisode = nextInfo)
        assertEquals(EpisodeEndAction.PLAY_NEXT, actionAtEnd(state))
        assertEquals(EpisodeEndAction.RESET, actionAtEnd(state, enabled = false))
        assertEquals(EpisodeEndAction.RESET, actionAtEnd(state, playable = false))
    }

    @Test
    fun `next episode is on and prepared ahead by default`() {
        assertTrue(PlayerSettings().streamAutoPlayNextEpisodeEnabled)
        assertTrue(PlayerSettings().preloadNextEpisodeSources)
    }
}
