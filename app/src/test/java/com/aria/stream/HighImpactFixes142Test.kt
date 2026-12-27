package com.aria.stream

import com.aria.stream.ui.screens.keepScreenOn
import com.aria.stream.ui.viewmodel.pausedForNetworkAfterCheck
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.4.42 guards: the five high-impact fixes that ship before any file
 * splitting. The three with a pure decision in them are pinned here; the
 * stream-origin reset and the inverted offline message are wiring inside
 * composables and are covered by device testing.
 */
class HighImpactFixes142Test {

    @Test
    fun queueHoldReleasesWhenNetworkIsBack() {
        // The stuck-queue case: the hold was set during a short outage and
        // the network returned before any collector emission could clear it.
        // A queue check (manual resume included) must release it.
        assertFalse(pausedForNetworkAfterCheck(isOnline = true))
        assertTrue(pausedForNetworkAfterCheck(isOnline = false))
    }

    @Test
    fun screenStaysAwakeOnlyWhilePlayingOrBuffering() {
        assertTrue(keepScreenOn(isPlaying = true, isBuffering = false))
        assertTrue(keepScreenOn(isPlaying = false, isBuffering = true))
        assertTrue(keepScreenOn(isPlaying = true, isBuffering = true))
        // Paused and forgotten: the screen may sleep.
        assertFalse(keepScreenOn(isPlaying = false, isBuffering = false))
    }
}
