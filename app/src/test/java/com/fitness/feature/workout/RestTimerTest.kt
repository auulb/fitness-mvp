package com.fitness.feature.workout

import com.fitness.feature.workout.timer.ElapsedClock
import com.fitness.feature.workout.timer.RestTimer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RestTimerTest {

    private class FakeClock(var nowMs: Long = 0L) : ElapsedClock {
        override fun elapsedRealtimeMs(): Long = nowMs
    }

    @Test
    fun `休息倒计时默认60秒经过37秒剩23秒切后台200秒后回前台归零不漂移`() {
        val clock = FakeClock(1_000_000L)
        val timer = RestTimer(clock)

        timer.start()
        assertEquals(60, timer.remainingSeconds)
        assertTrue(timer.isRunning)

        clock.nowMs += 37_000L
        assertEquals(23, timer.remainingSeconds)
        assertTrue(timer.isRunning)

        // 切后台 200 秒期间不执行任何定时器回调，回来后按截止时刻差值计算
        clock.nowMs += 200_000L
        assertEquals(0, timer.remainingSeconds)
        assertFalse(timer.isRunning)

        // 再次回前台也不会变负或漂移
        clock.nowMs += 60_000L
        assertEquals(0, timer.remainingSeconds)
    }

    @Test
    fun `休息倒计时支持加15秒和跳过且多次后台往返不累计误差`() {
        val clock = FakeClock(500L)
        val timer = RestTimer(clock)
        timer.start(60)

        clock.nowMs += 10_000L
        timer.add15Seconds()
        assertEquals(65, timer.remainingSeconds)

        clock.nowMs += 5_000L
        assertEquals(60, timer.remainingSeconds)
        timer.skip()
        assertEquals(0, timer.remainingSeconds)
        assertFalse(timer.isRunning)

        timer.start(60)
        clock.nowMs += 20_000L
        timer.skip()
        assertEquals(0, timer.remainingSeconds)
    }
}
