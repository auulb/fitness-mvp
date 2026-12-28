package com.fitness.feature.workout.timer

import com.fitness.app.backup.RestTimerMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class RestTimerControllerTest {

    private class FakeElapsedClock(var nowMs: Long = 1_000_000L) : ElapsedClock {
        override fun elapsedRealtimeMs(): Long = nowMs
    }

    private class MutableWallClock(var nowMs: Long = 1_700_000_000_000L) : Clock() {
        override fun getZone() = ZoneOffset.UTC
        override fun withZone(zone: java.time.ZoneId?) = this
        override fun instant(): Instant = Instant.ofEpochMilli(nowMs)
    }

    @Test
    fun `countdown compensates background gap accurately and fires completion event exactly once`() {
        val elapsed = FakeElapsedClock(500_000L)
        val wall = MutableWallClock(1_700_000_000_000L)
        val controller = RestTimerController(elapsed, wall)

        controller.start(durationSeconds = 90, mode = RestTimerMode.COUNTDOWN, exerciseIndex = 0, exerciseId = 10)
        val initial = controller.snapshot()
        assertEquals(RestTimerMode.COUNTDOWN, initial.mode)
        assertTrue(initial.isRunning)
        assertFalse(initial.isCompleted)
        assertEquals(90, initial.displaySeconds)
        assertEquals(90, initial.totalSeconds)
        assertEquals(590_000L, initial.anchorElapsedMs)
        assertEquals(1_700_000_090_000L, initial.anchorWallClockMs)

        // Simulate app in background for 45 seconds without any tick loop
        elapsed.nowMs += 45_000L
        wall.nowMs += 45_000L
        val mid = controller.snapshot()
        assertEquals(45, mid.displaySeconds)
        assertTrue(mid.isRunning)
        assertEquals(0.5f, mid.progress, 0.01f)
        assertFalse(controller.consumeCompletionEvent())

        // Simulate app in background past completion (another 120s)
        elapsed.nowMs += 120_000L
        wall.nowMs += 120_000L
        val done = controller.snapshot()
        assertEquals(0, done.displaySeconds)
        assertFalse(done.isRunning)
        assertTrue(done.isCompleted)
        assertEquals(0f, done.progress, 0.001f)

        // Completion cue fires exactly once
        assertTrue(controller.consumeCompletionEvent())
        assertFalse(controller.consumeCompletionEvent())
    }

    @Test
    fun `stopwatch counts up monotonically across background gap without drift`() {
        val elapsed = FakeElapsedClock(10_000L)
        val wall = MutableWallClock(1_700_000_000_000L)
        val controller = RestTimerController(elapsed, wall)

        controller.start(durationSeconds = 60, mode = RestTimerMode.STOPWATCH, exerciseIndex = 1, exerciseId = 20)
        val startSnap = controller.snapshot()
        assertEquals(RestTimerMode.STOPWATCH, startSnap.mode)
        assertTrue(startSnap.isRunning)
        assertEquals(0, startSnap.displaySeconds)
        assertEquals(10_000L, startSnap.anchorElapsedMs)
        assertEquals(1_700_000_000_000L, startSnap.anchorWallClockMs)

        // Background for 78 seconds
        elapsed.nowMs += 78_000L
        wall.nowMs += 78_000L
        val later = controller.snapshot()
        assertEquals(78, later.displaySeconds)
        assertTrue(later.isRunning)
        assertFalse(later.isCompleted)
        assertEquals(1f, later.progress, 0.001f)
        assertFalse(controller.consumeCompletionEvent())

        // Notification spec matches exact anchor start timestamp
        val spec = NotificationTimerSpec.from(later, "杠铃深蹲")
        assertNotNull(spec)
        assertTrue(spec!!.usesChronometer)
        assertFalse(spec.isCountDown)
        assertEquals(1_700_000_000_000L, spec.whenWallClockMs)
    }

    @Test
    fun `switching between countdown and stopwatch preserves elapsed duration`() {
        val elapsed = FakeElapsedClock(100_000L)
        val wall = MutableWallClock(1_700_000_000_000L)
        val controller = RestTimerController(elapsed, wall)

        controller.start(durationSeconds = 90, mode = RestTimerMode.COUNTDOWN)
        elapsed.nowMs += 25_000L
        wall.nowMs += 25_000L
        assertEquals(65, controller.snapshot().displaySeconds)

        controller.setMode(RestTimerMode.STOPWATCH)
        val sw = controller.snapshot()
        assertEquals(RestTimerMode.STOPWATCH, sw.mode)
        assertTrue(sw.isRunning)
        assertEquals(25, sw.displaySeconds)

        elapsed.nowMs += 10_000L
        wall.nowMs += 10_000L
        assertEquals(35, controller.snapshot().displaySeconds)

        controller.setMode(RestTimerMode.COUNTDOWN)
        val cd = controller.snapshot()
        assertEquals(RestTimerMode.COUNTDOWN, cd.mode)
        assertTrue(cd.isRunning)
        assertEquals(55, cd.displaySeconds)
    }

    @Test
    fun `adjust plus minus 15s respects restAdjustUpdatesDefault flag`() {
        val elapsed = FakeElapsedClock(0L)
        val wall = MutableWallClock(1_700_000_000_000L)
        val controller = RestTimerController(elapsed, wall)

        var defaultUpdatedTo: Int? = null
        controller.start(durationSeconds = 60, mode = RestTimerMode.COUNTDOWN, exerciseIndex = 0, exerciseId = 5)

        // Flag = false -> timer adjusts, default callback NOT invoked
        val resFalse = controller.adjustSeconds(deltaSeconds = 15, updateDefault = false) { _, _, sec ->
            defaultUpdatedTo = sec
        }
        assertNull(resFalse)
        assertNull(defaultUpdatedTo)
        assertEquals(75, controller.snapshot().displaySeconds)

        // Flag = true -> timer adjusts AND default callback invoked
        val resTrue = controller.adjustSeconds(deltaSeconds = -15, updateDefault = true) { exIdx, exId, sec ->
            assertEquals(0, exIdx)
            assertEquals(5, exId)
            defaultUpdatedTo = sec
        }
        assertEquals(45, resTrue)
        assertEquals(45, defaultUpdatedTo)
        assertEquals(60, controller.snapshot().displaySeconds)

        // Subtract past 0 finishes countdown cleanly without going negative
        elapsed.nowMs += 55_000L
        wall.nowMs += 55_000L
        assertEquals(5, controller.snapshot().displaySeconds)
        controller.subtract15Seconds(updateDefault = false)
        assertEquals(0, controller.snapshot().displaySeconds)
        assertFalse(controller.snapshot().isRunning)
    }

    @Test
    fun `notification spec returns null when timer is idle or skipped`() {
        val elapsed = FakeElapsedClock(0L)
        val wall = MutableWallClock(1_700_000_000_000L)
        val controller = RestTimerController(elapsed, wall)

        assertNull(NotificationTimerSpec.from(controller.snapshot(), "卧推"))

        controller.start(60, RestTimerMode.COUNTDOWN)
        val activeSpec = NotificationTimerSpec.from(controller.snapshot(), "卧推")
        assertNotNull(activeSpec)
        assertTrue(activeSpec!!.isCountDown)
        assertTrue(activeSpec.usesChronometer)
        assertEquals(1_700_000_060_000L, activeSpec.whenWallClockMs)

        controller.skip()
        assertFalse(controller.snapshot().isRunning)
        assertNull(NotificationTimerSpec.from(controller.snapshot(), "卧推"))
    }
}
