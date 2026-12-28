package com.fitness.core.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveEngineContractTest {
    private val engine: AdaptiveEngine = KotlinAdaptiveEngine()

    private fun sampleExercises(): List<ExerciseSummary> {
        val parts = listOf("胸", "背", "肩", "腿臀", "手臂", "核心")
        val equipments = listOf("徒手", "哑铃", "器械")
        val list = mutableListOf<ExerciseSummary>()
        var id = 1
        for (part in parts) {
            for (eq in equipments) {
                for (n in 0 until 3) {
                    list.add(
                        ExerciseSummary(
                            id = id,
                            nameZh = "${eq}${part}动作$n",
                            bodyPart = part,
                            equipment = eq,
                            difficulty = (n % 3) + 1,
                            defaultSets = 3,
                            defaultReps = 10 + n,
                            restSeconds = 60,
                        ),
                    )
                    id++
                }
            }
        }
        return list
    }

    private fun baseRequest(
        daysPerWeek: Int = 4,
        sessionMinutes: Int = 60,
        availableEquipment: List<String> = listOf("徒手", "哑铃"),
        goal: AdaptiveGoal = AdaptiveGoal.MUSCLE_GAIN,
        experience: ExperienceLevel = ExperienceLevel.BEGINNER,
    ) = AdaptivePlanRequest(
        goal = goal,
        experienceLevel = experience,
        availableEquipment = availableEquipment,
        daysPerWeek = daysPerWeek,
        sessionMinutes = sessionMinutes,
        exercises = sampleExercises(),
        weeks = 4,
    )

    @Test
    fun `固定seed两次生成自适应计划结果完全一致`() {
        val req = baseRequest()
        val a = engine.generatePlan(req, seed = 42L)
        val b = engine.generatePlan(req, seed = 42L)
        assertEquals(a, b)
    }

    @Test
    fun `每周训练日数精确匹配1到7且周数结构合法`() {
        for (days in 1..7) {
            val plan = engine.generatePlan(baseRequest(daysPerWeek = days), seed = 7L)
            assertEquals(4, plan.weeks)
            assertEquals(days, plan.daysPerWeek)
            assertEquals(4, plan.weekPlans.size)
            for ((idx, week) in plan.weekPlans.withIndex()) {
                assertEquals(idx + 1, week.weekIndex)
                assertEquals(days, week.days.size)
                assertTrue(week.days.all { it.exercises.isNotEmpty() })
                assertEquals(week.days.sumOf { d -> d.exercises.sumOf { it.sets } }, week.weeklyTotalSets)
            }
        }
    }

    @Test
    fun `所有选入动作器械均在可用器械内且动作ID属于请求动作库`() {
        val req = baseRequest(daysPerWeek = 6, availableEquipment = listOf("哑铃"))
        val plan = engine.generatePlan(req, seed = 99L)
        val byId = req.exercises.associateBy { it.id }
        for (week in plan.weekPlans) {
            for (day in week.days) {
                for (pe in day.exercises) {
                    val ex = byId[pe.exerciseId]
                    assertTrue("动作必须来自请求动作库", ex != null)
                    assertTrue("器械 ${ex!!.equipment} 必须在可用器械内", ex.equipment in req.availableEquipment)
                    assertTrue("组数须在 2..20 内: ${pe.sets}", pe.sets in 2..20)
                    assertTrue("组间休息须为正", pe.restSeconds > 0)
                    assertTrue("RPE 须在合理区间", pe.rpe in 4.0..10.0)
                }
            }
        }
    }

    @Test
    fun `单次训练时长预算约束各训练日估算时长不超过预算上限`() {
        val req = baseRequest(daysPerWeek = 3, sessionMinutes = 30)
        val plan = engine.generatePlan(req, seed = 11L)
        for (day in plan.weekPlans.first().days) {
            val estimatedSeconds = day.exercises.sumOf { it.sets * (40 + it.restSeconds) }
            assertTrue("估算时长 $estimatedSeconds 不应明显超出 ${req.sessionMinutes} 分钟", estimatedSeconds <= req.sessionMinutes * 60 + 60)
        }
    }

    @Test
    fun `非法输入抛出明确EngineException而不崩溃`() {
        assertThrows(EngineException::class.java) {
            engine.generatePlan(baseRequest(daysPerWeek = 0), seed = 1L)
        }
        assertThrows(EngineException::class.java) {
            engine.generatePlan(baseRequest(daysPerWeek = 8), seed = 1L)
        }
        assertThrows(EngineException::class.java) {
            engine.generatePlan(baseRequest(sessionMinutes = 0), seed = 1L)
        }
        assertThrows(EngineException::class.java) {
            engine.generatePlan(baseRequest(availableEquipment = listOf("杠铃"), daysPerWeek = 3).copy(
                exercises = sampleExercises().filter { it.equipment == "徒手" },
            ), seed = 1L)
        }
        assertThrows(EngineException::class.java) {
            engine.generatePlan(baseRequest().copy(exercises = emptyList()), seed = 1L)
        }
    }

    @Test
    fun `完成率100且RPE低时下一周强度或总组数上调`() {
        val req = baseRequest()
        val current = engine.generatePlan(req, seed = 5L)
        val lastWeek = current.weekPlans.first()
        val summary = WeekCompletionSummary(weekIndex = lastWeek.weekIndex, completionRate = 1.0, averageRpe = 6.5)
        val adjusted = engine.adjustNextWeek(req, summary, current, seed = 5L)
        val nextWeek = adjusted.weekPlans.first()
        assertEquals(lastWeek.weekIndex + 1, nextWeek.weekIndex)
        assertEquals(req.daysPerWeek, nextWeek.days.size)
        assertTrue(nextWeek.intensityMultiplier > lastWeek.intensityMultiplier || nextWeek.weeklyTotalSets > lastWeek.weeklyTotalSets)
        assertTrue(adjusted.adjustmentReason?.isNotBlank() == true)
    }

    @Test
    fun `完成率40时下一周强度或总组数下调且不低于下限`() {
        val req = baseRequest()
        val current = engine.generatePlan(req, seed = 5L)
        val lastWeek = current.weekPlans.first()
        val summary = WeekCompletionSummary(weekIndex = lastWeek.weekIndex, completionRate = 0.4, averageRpe = 7.0)
        val adjusted = engine.adjustNextWeek(req, summary, current, seed = 5L)
        val nextWeek = adjusted.weekPlans.first()
        assertEquals(req.daysPerWeek, nextWeek.days.size)
        assertTrue(nextWeek.intensityMultiplier < lastWeek.intensityMultiplier || nextWeek.weeklyTotalSets < lastWeek.weeklyTotalSets)
        assertTrue(nextWeek.intensityMultiplier >= 0.6)
        assertTrue(nextWeek.days.flatMap { it.exercises }.all { it.sets >= 2 })

        // RPE >= 9.0 即使完成率高也下调
        val highRpe = engine.adjustNextWeek(
            req,
            WeekCompletionSummary(weekIndex = 1, completionRate = 0.95, averageRpe = 9.5),
            current,
            seed = 5L,
        )
        assertTrue(highRpe.weekPlans.first().intensityMultiplier < lastWeek.intensityMultiplier)
        assertTrue(highRpe.weekPlans.first().days.flatMap { it.exercises }.all { it.sets >= 2 })
    }

    @Test
    fun `中等完成率与中等RPE时下周维持当前强度`() {
        val req = baseRequest()
        val current = engine.generatePlan(req, seed = 8L)
        val lastWeek = current.weekPlans.first()
        val adjusted = engine.adjustNextWeek(
            req,
            WeekCompletionSummary(weekIndex = lastWeek.weekIndex, completionRate = 0.8, averageRpe = 8.0),
            current,
            seed = 8L,
        )
        assertEquals(lastWeek.intensityMultiplier, adjusted.weekPlans.first().intensityMultiplier, 1e-6)
        assertEquals(lastWeek.weeklyTotalSets, adjusted.weekPlans.first().weeklyTotalSets)
    }
}
