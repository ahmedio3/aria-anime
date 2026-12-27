package com.aria.stream

import com.aria.stream.ui.components.player.PLAYER_BACK_BUFFER_MS
import com.aria.stream.ui.components.player.PLAYER_PROGRESS_SAVE_INTERVAL_MS
import com.aria.stream.ui.components.player.playerTickerDelayMs
import com.aria.stream.ui.components.player.portraitVideoContainerAspect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase E guards: the player ticker only wakes as often as what needs the
 * position, and progress saves are less frequent (pause/exit still save
 * exactly).
 */
class PhaseETest {

    @Test
    fun tickerIsPromptOnlyWhenControlsNeedThePosition() {
        assertEquals(500L, playerTickerDelayMs(controlsVisible = true))
        // Controls hidden: half the wake-ups of before.
        assertEquals(1_000L, playerTickerDelayMs(controlsVisible = false))
    }

    @Test
    fun portraitContainerFollowsTheVideoShape() {
        // Unknown size keeps 16:9; landscape shapes pass through.
        assertEquals(
            16f / 9f,
            portraitVideoContainerAspect(null, 360f, 740f),
            0.001f
        )
        assertEquals(
            4f / 3f,
            portraitVideoContainerAspect(4f / 3f, 360f, 740f),
            0.001f
        )
        // A vertical 9:16 video on a 360x740 phone: the container is
        // capped at 80% of the screen height, so it is tall and
        // nearly full width instead of a small picture in a 16:9 box.
        val vertical = portraitVideoContainerAspect(9f / 16f, 360f, 740f)
        assertEquals(360f / (740f * 0.80f), vertical, 0.001f)
        assertTrue(360f / vertical > 500f)
        // A near-square video keeps its own shape under the cap.
        assertEquals(
            0.9f,
            portraitVideoContainerAspect(0.9f, 360f, 740f),
            0.001f
        )
    }

    @Test
    fun backBufferCoversARewindFromMemory() {
        // At least two ten-second rewinds stay in memory instead of
        // loading again, without growing without bound on a small
        // phone.
        assertTrue(PLAYER_BACK_BUFFER_MS >= 20_000)
        assertTrue(PLAYER_BACK_BUFFER_MS <= 60_000)
    }

    @Test
    fun progressSaveIntervalIsTenSeconds() {
        assertEquals(10_000L, PLAYER_PROGRESS_SAVE_INTERVAL_MS)
    }
}
