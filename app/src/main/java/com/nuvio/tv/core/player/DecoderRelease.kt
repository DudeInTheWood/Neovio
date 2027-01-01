package com.nuvio.tv.core.player

import android.os.SystemClock

/**
 * Remembers when a player last gave up its video decoder. TV chips often have a single decoder that
 * takes a moment to become free, so the next player waits out that moment, and only then.
 */
internal object DecoderRelease {
    private const val SETTLE_MS = 120L

    @Volatile
    private var lastReleaseAtMs: Long? = null

    fun mark(nowMs: Long = SystemClock.elapsedRealtime()) {
        lastReleaseAtMs = nowMs
    }

    /** Time left before a new player should be built, or 0 if no decoder was released recently. */
    fun remainingSettleMs(nowMs: Long = SystemClock.elapsedRealtime()): Long {
        val releasedAt = lastReleaseAtMs ?: return 0L
        return (releasedAt + SETTLE_MS - nowMs).coerceIn(0L, SETTLE_MS)
    }
}
