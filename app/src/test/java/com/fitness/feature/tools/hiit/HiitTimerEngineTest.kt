package com.fitness.feature.tools.hiit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HiitTimerEngineTest {

    @Test
    fun `formula matches standard tabata defaults`() {
        val config = HiitConfig(
            name = "Tabata",
            warmupSec = 30,
            workSec = 40,
            restSec = 20,
            exercises = List(8) { "动作 ${it + 1}" },
            rounds = 1,
            roundRestSec = 60,
            cooldownSec = 30,
        )
        // 30 + 1 * (8 * 40 + 7 * 20) + 0 * 60 + 30 = 30 + 460 + 30 = 520
        assertEquals(520, HiitFormula.totalDurationSec(config))
        assertEquals(
            "30 + 1×(8×40 + 7×20) + 0×60 + 30 = 520s",
            HiitFormula.formulaDisplay(config),
        )
        val schedule = HiitFormula.buildSchedule(config)
        assertEquals(520, schedule.sumOf { it.durationSec })
    }

    @Test
    fun `formula handles multiple rounds and round rest`() {
        val config = HiitConfig(
            name = "燃脂循环",
            warmupSec = 20,
            workSec = 30,
            restSec = 10,
            exercises = listOf("波比跳", "高抬腿", "登山跑"),
            rounds = 3,
            roundRestSec = 45,
            cooldownSec = 15,
        )
        // 20 + 3 * (3*30 + 2*10) + 2*45 + 15 = 20 + 330 + 90 + 15 = 455
        assertEquals(455, HiitFormula.totalDurationSec(config))
        val schedule = HiitFormula.buildSchedule(config)
        assertEquals(455, schedule.sumOf { it.durationSec })
        assertEquals(2, schedule.count { it.phase == HiitPhaseType.ROUND_REST })
        assertEquals(9, schedule.count { it.phase == HiitPhaseType.WORK })
        assertEquals(6, schedule.count { it.phase == HiitPhaseType.REST })
    }

    @Test
    fun `formula handles edge cases single exercise zero rest warmup cooldown`() {
        val singleNoExtras = HiitConfig(
            name = "极简冲刺",
            warmupSec = 0,
            workSec = 45,
            restSec = 0,
            exercises = listOf("冲刺跑"),
            rounds = 1,
            roundRestSec = 0,
            cooldownSec = 0,
        )
        assertEquals(45, HiitFormula.totalDurationSec(singleNoExtras))
        val steps = HiitFormula.buildSchedule(singleNoExtras)
        assertEquals(1, steps.size)
        assertEquals(HiitPhaseType.WORK, steps.first().phase)
        assertEquals("冲刺跑", steps.first().exerciseName)

        // Empty exercise list defaults to 1 slot safely
        val emptyListConfig = singleNoExtras.copy(exercises = emptyList(), rounds = 2, restSec = 30, roundRestSec = 20)
        // 0 + 2 * (1*45 + 0*30) + 1*20 + 0 = 110
        assertEquals(110, HiitFormula.totalDurationSec(emptyListConfig))
        assertEquals(110, HiitFormula.buildSchedule(emptyListConfig).sumOf { it.durationSec })
    }

    @Test
    fun `state machine advances through phases with pause resume and monotonic clock`() {
        var nowMs = 1_000L
        val clock = com.fitness.feature.workout.timer.ElapsedClock { nowMs }
        val config = HiitConfig(
            name = "测试",
            warmupSec = 5,
            workSec = 10,
            restSec = 5,
            exercises = listOf("深蹲跳", "俯卧撑"),
            rounds = 1,
            roundRestSec = 0,
            cooldownSec = 5,
        )
        val machine = HiitTimerStateMachine(config = config, clock = clock)
        assertEquals(HiitRunStatus.READY, machine.state.value.status)
        assertEquals(HiitPhaseType.WARMUP, machine.state.value.currentPhase)
        assertEquals(5, machine.state.value.remainingSec)

        machine.start()
        assertEquals(HiitRunStatus.RUNNING, machine.state.value.status)

        // 3s elapsed inside warmup
        nowMs = 4_000L
        var events = machine.tick()
        assertTrue(events.isEmpty())
        assertEquals(2, machine.state.value.remainingSec)
        assertEquals(HiitPhaseType.WARMUP, machine.state.value.currentPhase)

        // Pause for 10s wall time; remaining must NOT decrease
        machine.pause()
        nowMs = 14_000L
        machine.tick()
        assertEquals(2, machine.state.value.remainingSec)
        assertEquals(HiitRunStatus.PAUSED, machine.state.value.status)

        // Resume and cross into WORK (深蹲跳)
        machine.resume()
        nowMs = 16_000L // +2s -> finishes warmup
        events = machine.tick()
        assertTrue(HiitTimerEvent.PHASE_CHANGED in events)
        assertEquals(HiitPhaseType.WORK, machine.state.value.currentPhase)
        assertEquals("深蹲跳", machine.state.value.currentExerciseName)
        assertEquals(10, machine.state.value.remainingSec)

        // Jump all the way through remaining 30s (10 work + 5 rest + 10 work + 5 cooldown)
        nowMs = 46_000L
        events = machine.tick()
        assertTrue(HiitTimerEvent.COMPLETED in events)
        assertEquals(HiitRunStatus.COMPLETED, machine.state.value.status)
        assertEquals(HiitPhaseType.FINISHED, machine.state.value.currentPhase)
        assertEquals(0, machine.state.value.remainingSec)
        assertEquals(35, machine.state.value.totalElapsedSec)
        assertFalse(machine.state.value.isRunning)
    }

    @Test
    fun `state machine supports skip phase and reset`() {
        var nowMs = 0L
        val clock = com.fitness.feature.workout.timer.ElapsedClock { nowMs }
        val config = HiitConfig(
            name = "跳过测试",
            warmupSec = 10,
            workSec = 20,
            restSec = 10,
            exercises = listOf("A", "B"),
            rounds = 1,
            roundRestSec = 0,
            cooldownSec = 0,
        )
        val machine = HiitTimerStateMachine(config, clock)
        machine.start()
        val ev = machine.skipPhase()
        assertTrue(HiitTimerEvent.PHASE_CHANGED in ev)
        assertEquals(HiitPhaseType.WORK, machine.state.value.currentPhase)
        assertEquals("A", machine.state.value.currentExerciseName)

        machine.reset()
        assertEquals(HiitRunStatus.READY, machine.state.value.status)
        assertEquals(HiitPhaseType.WARMUP, machine.state.value.currentPhase)
        assertEquals(10, machine.state.value.remainingSec)
    }
}
