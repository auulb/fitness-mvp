package com.fitness.feature.workout.timer

import com.fitness.app.backup.RestTimerMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ActiveWorkoutTrackerTest {

    private class FakeElapsedClock(var nowMs: Long = 10_000L) : ElapsedClock {
        override fun elapsedRealtimeMs(): Long = nowMs
    }

    @Test
    fun `tracker exposes monotonic elapsed time across tab switches and clears on discard`() {
        val clock = FakeElapsedClock(100_000L)
        val tracker = ActiveWorkoutTracker(clock)

        assertFalse(tracker.state.value.isActive)
        assertEquals(0, tracker.elapsedSecondsNow())

        tracker.activate(
            sessionUuid = "draft-1",
            title = "推日训练",
            planId = 1,
            dayIndex = 2,
            baseElapsedSeconds = 120,
        )
        assertTrue(tracker.state.value.isActive)
        assertEquals("draft-1", tracker.state.value.sessionUuid)
        assertEquals(120, tracker.elapsedSecondsNow())

        // Navigate away to another tab while 45s pass
        tracker.markNavigatedAway()
        assertTrue(tracker.state.value.isNavigatedAway)
        clock.nowMs += 45_000L
        assertEquals(165, tracker.elapsedSecondsNow())

        // Propagate rest snapshot
        val restSnap = RestTimerSnapshot(
            mode = RestTimerMode.COUNTDOWN,
            isRunning = true,
            isCompleted = false,
            displaySeconds = 30,
            totalSeconds = 90,
            progress = 1f / 3f,
            anchorElapsedMs = clock.nowMs + 30_000L,
            anchorWallClockMs = 1_700_000_030_000L,
            exerciseIndex = 0,
            exerciseId = 10,
        )
        tracker.updateRestSnapshot(restSnap)
        assertEquals(30, tracker.state.value.restSnapshot?.displaySeconds)

        // Return to workout keeps elapsed continuous
        tracker.markReturnedToWorkout()
        assertFalse(tracker.state.value.isNavigatedAway)
        clock.nowMs += 15_000L
        assertEquals(180, tracker.elapsedSecondsNow())

        // Discard / finish clears everything
        tracker.clear()
        assertFalse(tracker.state.value.isActive)
        assertNull(tracker.state.value.restSnapshot)
        assertEquals(0, tracker.elapsedSecondsNow())
    }
}
