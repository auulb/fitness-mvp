package com.fitness.core.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FallbackAdaptiveEngineTest {

    private val request = AdaptivePlanRequest(
        goal = AdaptiveGoal.MUSCLE_GAIN,
        experienceLevel = ExperienceLevel.BEGINNER,
        availableEquipment = listOf(EquipmentOption.BODYWEIGHT, EquipmentOption.DUMBBELL),
        daysPerWeek = 3,
        sessionMinutes = 45,
        exercises = listOf(
            ExerciseSummary(1, "深蹲", "腿臀", "徒手", 1, 4, 12, 60),
            ExerciseSummary(2, "俯卧撑", "胸", "徒手", 1, 3, 12, 45),
            ExerciseSummary(3, "划船", "背", "哑铃", 1, 4, 10, 60),
            ExerciseSummary(4, "推举", "肩", "哑铃", 2, 3, 10, 60),
            ExerciseSummary(5, "平板支撑", "核心", "徒手", 1, 3, 30, 40),
        ),
    )

    private class BrokenRustEngine : AdaptiveEngine {
        override fun generatePlan(request: AdaptivePlanRequest, seed: Long): AdaptivePlan =
            throw UnsatisfiedLinkError("dlopen failed: libfitness_engine_rust.so not found")

        override fun adjustNextWeek(
            request: AdaptivePlanRequest,
            lastWeek: WeekCompletionSummary,
            currentPlan: AdaptivePlan,
            seed: Long,
        ): AdaptivePlan = throw NoClassDefFoundError("RustBridge")
    }

    @Test
    fun `Rust 抛 UnsatisfiedLinkError 与 LinkageError 时回退 Kotlin 结果一致并打警告`() {
        val warnings = mutableListOf<String>()
        val kotlinEngine = KotlinAdaptiveEngine()
        val wrapped = FallbackAdaptiveEngine(
            primary = BrokenRustEngine(),
            fallback = kotlinEngine,
            logger = { msg, _ -> warnings.add(msg) },
        )

        val expectedPlan = kotlinEngine.generatePlan(request, 42L)
        assertEquals(expectedPlan, wrapped.generatePlan(request, 42L))

        val lastWeek = WeekCompletionSummary(weekIndex = 1, completionRate = 0.9, averageRpe = 7.0)
        val expectedAdjusted = kotlinEngine.adjustNextWeek(request, lastWeek, expectedPlan, 43L)
        assertEquals(expectedAdjusted, wrapped.adjustNextWeek(request, lastWeek, expectedPlan, 43L))
        assertEquals(2, warnings.size)
    }

    @Test
    fun `AdaptiveEngineProvider 开启 useRustEngine 后内部自动包装安全回退`() {
        val provider = AdaptiveEngineProvider(
            rustEngineProvider = { BrokenRustEngine() },
            useRustEngine = true,
        )
        val plan = provider.currentEngine().generatePlan(request, 7L)
        assertEquals(KotlinAdaptiveEngine().generatePlan(request, 7L), plan)
        assertTrue(plan.weekPlans.isNotEmpty())
    }
}
