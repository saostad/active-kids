package com.activekids.game

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IdleTimeoutTrackerTest {
    @Test
    fun defaultTenMinuteTimeoutWarnsInFinalThirtySecondsAndClosesAtTenMinutes() {
        val tracker = IdleTimeoutTracker()
        val t0 = 10_000L
        val tenMinMs = 10 * 60_000L

        // Initial check starts the idle clock
        val start = tracker.evaluate(t0, isPlayingGame = false, timeoutMinutes = 10)
        assertFalse(start.shouldClose)
        assertNull(start.warningSecondsLeft)

        // 9m 29s: outside the 30s warning window
        val beforeWarn = tracker.evaluate(t0 + tenMinMs - 31_000L, isPlayingGame = false, timeoutMinutes = 10)
        assertFalse(beforeWarn.shouldClose)
        assertNull(beforeWarn.warningSecondsLeft)

        // 9m 30s: 30 seconds left
        val warn30 = tracker.evaluate(t0 + tenMinMs - 30_000L, isPlayingGame = false, timeoutMinutes = 10)
        assertFalse(warn30.shouldClose)
        assertEquals(30, warn30.warningSecondsLeft)

        // 9m 59s: 1 second left
        val warn1 = tracker.evaluate(t0 + tenMinMs - 900L, isPlayingGame = false, timeoutMinutes = 10)
        assertFalse(warn1.shouldClose)
        assertEquals(1, warn1.warningSecondsLeft)

        // 10m 00s: closes cleanly
        val done = tracker.evaluate(t0 + tenMinMs, isPlayingGame = false, timeoutMinutes = 10)
        assertTrue(done.shouldClose)
        assertEquals(0, done.warningSecondsLeft)
    }

    @Test
    fun playingGameResetsTimerSoLongSessionsStayOpen() {
        val tracker = IdleTimeoutTracker()
        tracker.evaluate(0L, isPlayingGame = false, timeoutMinutes = 10)

        // Playing at 9m50s resets the idle window cleanly
        val playing = tracker.evaluate(590_000L, isPlayingGame = true, timeoutMinutes = 10)
        assertFalse(playing.shouldClose)
        assertNull(playing.warningSecondsLeft)

        // 30 minutes into active gameplay still never closes
        val stillPlaying = tracker.evaluate(1_800_000L, isPlayingGame = true, timeoutMinutes = 10)
        assertFalse(stillPlaying.shouldClose)
        assertNull(stillPlaying.warningSecondsLeft)

        // Stopping the game at 30m gives another full 10m idle window
        val justStopped = tracker.evaluate(1_801_000L, isPlayingGame = false, timeoutMinutes = 10)
        assertFalse(justStopped.shouldClose)
        val afterNineMinutes = tracker.evaluate(1_800_000L + 9 * 60_000L, isPlayingGame = false, timeoutMinutes = 10)
        assertFalse(afterNineMinutes.shouldClose)
        assertNull(afterNineMinutes.warningSecondsLeft)
    }

    @Test
    fun interactionResetsCountdownAndClearsWarning() {
        val tracker = IdleTimeoutTracker()
        tracker.evaluate(0L, isPlayingGame = false, timeoutMinutes = 10)

        val warn = tracker.evaluate(580_000L, isPlayingGame = false, timeoutMinutes = 10)
        assertEquals(20, warn.warningSecondsLeft)

        tracker.recordActivity(585_000L)
        val afterTap = tracker.evaluate(590_000L, isPlayingGame = false, timeoutMinutes = 10)
        assertFalse(afterTap.shouldClose)
        assertNull(afterTap.warningSecondsLeft)

        val closeAfterNewWindow = tracker.evaluate(585_000L + 10 * 60_000L, isPlayingGame = false, timeoutMinutes = 10)
        assertTrue(closeAfterNewWindow.shouldClose)
    }

    @Test
    fun zeroMinutesDisablesAutoCloseAndDynamicSettingChangeTakesEffect() {
        val tracker = IdleTimeoutTracker()
        tracker.evaluate(0L, isPlayingGame = false, timeoutMinutes = 0)

        val disabled = tracker.evaluate(2 * 60 * 60_000L, isPlayingGame = false, timeoutMinutes = 0)
        assertFalse(disabled.shouldClose)
        assertNull(disabled.warningSecondsLeft)

        // Switching to a 5-minute timeout starts counting from now
        val enabled = tracker.evaluate(2 * 60 * 60_000L + 1_000L, isPlayingGame = false, timeoutMinutes = 5)
        assertFalse(enabled.shouldClose)
        assertNull(enabled.warningSecondsLeft)

        val fiveMinutesLater = tracker.evaluate(2 * 60 * 60_000L + 1_000L + 5 * 60_000L, isPlayingGame = false, timeoutMinutes = 5)
        assertTrue(fiveMinutesLater.shouldClose)
    }
}
