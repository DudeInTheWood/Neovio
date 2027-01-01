package com.nuvio.tv.ui.screens.player

import kotlin.math.ceil
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** When the prepared next episode may take over from the one on screen. */
internal enum class NextEpisodeStart {
    /** Nothing happened yet: keep playing the credits. */
    WHEN_EPISODE_ENDS,
    EPISODE_ENDED,
    /** The viewer pressed Play on the card and does not want to wait. */
    NOW,
}

internal enum class EpisodeEndAction { KEEP_WAITING, STOP, PLAY_NEXT, RESET }

internal data class CreditsReading(
    val positionMs: Long,
    val durationMs: Long,
    val speed: Float = 1f,
)

internal object NextEpisodeHandoff {
    const val COUNTDOWN_SECONDS = 10

    /** Holds the last frame briefly, and lets the finished episode be saved before the switch. */
    const val SETTLE_MS = 400L

    /** A link prepared longer ago than this (a long pause in the credits) is prepared again. */
    const val MAX_PREPARED_AGE_MS = 10 * 60_000L

    /** How far before the card's start a rewind must land to take the card away. */
    const val REWIND_MARGIN_MS = 5_000L

    /** Seconds of real time left, or null while the end is not close or not known. */
    fun countdownSeconds(reading: CreditsReading): Int? {
        if (reading.durationMs <= 0L) return null
        val speed = reading.speed.takeIf { it > 0f } ?: 1f
        val remainingMs = (reading.durationMs - reading.positionMs).coerceAtLeast(0L) / speed
        val seconds = ceil(remainingMs / 1_000f).toInt().coerceAtLeast(1)
        return seconds.takeIf { it <= COUNTDOWN_SECONDS }
    }

    /**
     * Suspends until the episode has really ended or the viewer asks for the next one. The position
     * only drives the countdown, never the start, so a pause or a rewind simply waits longer.
     */
    suspend fun awaitStart(
        readings: Flow<CreditsReading>,
        start: Flow<NextEpisodeStart>,
        onCountdown: (Int?) -> Unit,
    ): NextEpisodeStart = coroutineScope {
        val countdown = launch {
            readings.map(::countdownSeconds).distinctUntilChanged().collect { onCountdown(it) }
        }
        val reason = start.first { it != NextEpisodeStart.WHEN_EPISODE_ENDS }
        countdown.cancel()
        if (reason == NextEpisodeStart.EPISODE_ENDED) delay(SETTLE_MS)
        reason
    }

    fun actionAtEpisodeEnd(
        state: PlayerUiState,
        hasInFlightNextEpisode: Boolean,
        autoPlayNextEpisodeEnabled: Boolean,
        canPlayNextEpisode: Boolean,
    ): EpisodeEndAction = when {
        !shouldResetPostPlayStateAfterPlaybackEnded(state, hasInFlightNextEpisode) ->
            EpisodeEndAction.KEEP_WAITING
        state.nextEpisodeDeclined -> EpisodeEndAction.STOP
        autoPlayNextEpisodeEnabled && canPlayNextEpisode &&
            (state.postPlayDismissedForCurrentEpisode || state.postPlayMode == null) ->
            EpisodeEndAction.PLAY_NEXT
        else -> EpisodeEndAction.RESET
    }
}
