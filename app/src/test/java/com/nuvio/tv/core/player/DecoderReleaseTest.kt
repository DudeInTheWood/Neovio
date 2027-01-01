package com.nuvio.tv.core.player

import org.junit.Assert.assertEquals
import org.junit.Test

class DecoderReleaseTest {
    @Test
    fun `only the time left since the last release is waited out`() {
        DecoderRelease.mark(nowMs = 1_000)
        assertEquals(120, DecoderRelease.remainingSettleMs(nowMs = 1_000))
        assertEquals(20, DecoderRelease.remainingSettleMs(nowMs = 1_100))
        assertEquals(0, DecoderRelease.remainingSettleMs(nowMs = 5_000))
    }
}
