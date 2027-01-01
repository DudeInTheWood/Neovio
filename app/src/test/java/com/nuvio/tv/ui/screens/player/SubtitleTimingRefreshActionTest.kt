package com.nuvio.tv.ui.screens.player

import org.junit.Assert.assertEquals
import org.junit.Test

class SubtitleTimingRefreshActionTest {

    @Test
    fun resolveSubtitleTimingRefreshAction_picksTheActiveRenderer() {
        assertEquals(
            SubtitleTimingRefreshAction.NONE,
            resolveSubtitleTimingRefreshAction(
                isMpvEngine = true,
                hasSelectedSubtitle = true,
                isSidecarAddonActive = false,
            ),
        )
        assertEquals(
            SubtitleTimingRefreshAction.NONE,
            resolveSubtitleTimingRefreshAction(
                isMpvEngine = false,
                hasSelectedSubtitle = false,
                isSidecarAddonActive = false,
            ),
        )
        assertEquals(
            SubtitleTimingRefreshAction.REPAINT_SIDECAR,
            resolveSubtitleTimingRefreshAction(
                isMpvEngine = false,
                hasSelectedSubtitle = true,
                isSidecarAddonActive = true,
            ),
        )
        assertEquals(
            SubtitleTimingRefreshAction.BOUNCE_MEDIA3_TEXT_TRACKS,
            resolveSubtitleTimingRefreshAction(
                isMpvEngine = false,
                hasSelectedSubtitle = true,
                isSidecarAddonActive = false,
            ),
        )
    }
}
