package com.fitness.core.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class InjuryAndWizardEngineTest {
    private val engine: AdaptiveEngine = KotlinAdaptiveEngine()

    private fun richExercises(): List<ExerciseSummary> = listOf(
        // Shoulders
        ExerciseSummary(1, "杠铃推举", "肩", "器械", 2, 4, 8, 90),
        ExerciseSummary(2, "哑铃侧平举", "肩", "哑铃", 1, 3, 12, 60),
        ExerciseSummary(3, "绳索面拉", "肩", "器械", 1, 3, 15, 60, isWarmup = true),
        // Chest
        ExerciseSummary(4, "杠铃平板卧推", "胸", "器械", 2, 4, 8, 120),
        ExerciseSummary(5, "俯卧撑", "胸", "徒手", 1, 3, 12, 60),
        ExerciseSummary(6, "跪姿俯卧撑", "胸", "徒手", 1, 3, 12, 45, isWarmup = true),
        // Back / Lower back
        ExerciseSummary(7, "杠铃硬拉", "背", "器械", 3, 4, 5, 150),
        ExerciseSummary(8, "高位下拉", "背", "器械", 1, 4, 10, 90),
        ExerciseSummary(9, "坐姿器械划船", "背", "器械", 1, 3, 12, 90),
        ExerciseSummary(10, "悬垂肩胛引体", "背", "徒手", 1, 2, 10, 45, isWarmup = true),
        // Legs / Knee
        ExerciseSummary(11, "杠铃深蹲", "腿臀", "器械", 3, 4, 6, 150),
        ExerciseSummary(12, "臀桥", "腿臀", "徒手", 1, 3, 15, 45, isWarmup = true),
        ExerciseSummary(13, "哑铃臀推", "腿臀", "哑铃", 2, 4, 10, 90),
        ExerciseSummary(14, "徒手弓步蹲", "腿臀", "徒手", 1, 3, 12, 60),
        // Core
        ExerciseSummary(15, "死虫式", "核心", "徒手", 1, 3, 12, 45, isWarmup = true),
        ExerciseSummary(16, "鸟狗式", "核心", "徒手", 1, 3, 10, 45, isWarmup = true),
        ExerciseSummary(17, "健腹轮卷腹", "核心", "器械", 3, 3, 10, 60),
        // Arms
        ExerciseSummary(18, "哑铃弯举", "手臂", "哑铃", 1, 3, 12, 60),
        ExerciseSummary(19, "自定义动作", "胸", "哑铃", 2, 3, 10, 60, injuryTags = "SHOULDER,LOWER_BACK"),
    )

    @Test
    fun `parseInjuryTags 支持英文码与中文标签混合解析`() {
        val parsed = InjuryContraindication.parseInjuryTags("SHOULDER, 腰, knee, invalid")
        assertEquals(setOf(InjuryRegion.SHOULDER, InjuryRegion.LOWER_BACK, InjuryRegion.KNEE), parsed)
        assertTrue(InjuryContraindication.parseInjuryTags("").isEmpty())
    }

    @Test
    fun `inferContraindications 识别显式标签与高风险内置动作`() {
        assertTrue(InjuryRegion.SHOULDER in InjuryContraindication.inferContraindications("杠铃推举", "肩", "器械"))
        assertTrue(InjuryRegion.LOWER_BACK in InjuryContraindication.inferContraindications("杠铃硬拉", "背", "器械"))
        assertTrue(InjuryRegion.KNEE in InjuryContraindication.inferContraindications("杠铃深蹲", "腿臀", "器械"))
        assertTrue(InjuryRegion.LOWER_BACK in InjuryContraindication.inferContraindications("杠铃深蹲", "腿臀", "器械"))
        assertTrue(InjuryRegion.KNEE in InjuryContraindication.inferContraindications("徒手弓步蹲", "腿臀", "徒手"))

        // 显式自定义标签必须生效
        val explicit = InjuryContraindication.inferContraindications("任意动作", "手臂", "徒手", explicitTags = "KNEE")
        assertEquals(setOf(InjuryRegion.KNEE), explicit)

        // 安全激活/核心动作不误伤
        assertTrue(InjuryContraindication.inferContraindications("臀桥", "腿臀", "徒手").isEmpty())
        assertTrue(InjuryContraindication.inferContraindications("死虫式", "核心", "徒手").isEmpty())
    }

    @Test
    fun `五步向导生成计划严格过滤伤痛冲突动作且同seed完全确定`() {
        val req = AdaptivePlanRequest(
            goal = AdaptiveGoal.MUSCLE_GAIN,
            experienceLevel = ExperienceLevel.BEGINNER,
            availableEquipment = listOf("徒手", "哑铃", "器械"),
            daysPerWeek = 3,
            sessionMinutes = 60,
            exercises = richExercises(),
            weeks = 4,
            injuryTags = setOf("SHOULDER", "LOWER_BACK", "KNEE"),
            focusBodyParts = listOf("背", "腿臀"),
            scene = "健身房",
        )

        val planA = engine.generatePlan(req, seed = 2026L)
        val planB = engine.generatePlan(req, seed = 2026L)
        assertEquals(planA, planB)

        val byId = req.exercises.associateBy { it.id }
        val activeInjuries = setOf(InjuryRegion.SHOULDER, InjuryRegion.LOWER_BACK, InjuryRegion.KNEE)
        val allMain = planA.weekPlans.flatMap { it.days }.flatMap { it.exercises }
        val allWarmups = planA.weekPlans.flatMap { it.days }.flatMap { it.warmupExercises }
        assertTrue(allMain.isNotEmpty())
        for (pe in allMain + allWarmups) {
            val ex = byId.getValue(pe.exerciseId)
            val conflicts = InjuryContraindication.inferContraindications(ex.nameZh, ex.bodyPart, ex.equipment, ex.injuryTags)
            assertTrue("动作 ${ex.nameZh} 与伤痛 $conflicts 冲突", conflicts.intersect(activeInjuries).isEmpty())
        }
    }

    @Test
    fun `五步向导独立热身池自动挑选2到3个安全热身动作`() {
        val req = AdaptivePlanRequest(
            goal = AdaptiveGoal.STRENGTH,
            experienceLevel = ExperienceLevel.INTERMEDIATE,
            availableEquipment = listOf("徒手", "哑铃", "器械"),
            daysPerWeek = 3,
            sessionMinutes = 60,
            exercises = richExercises(),
            weeks = 1,
            injuryTags = setOf("KNEE"),
            scene = "健身房",
            warmupExerciseIds = listOf(12, 15, 16, 10, 3),
        )
        val plan = engine.generatePlan(req, seed = 42L)
        for (day in plan.weekPlans.first().days) {
            assertTrue("每日热身应在 2..3 个，实际 ${day.warmupExercises.size}", day.warmupExercises.size in 2..3)
            assertTrue(day.warmupExercises.all { it.exerciseId in req.warmupExerciseIds })
        }
    }

    @Test
    fun `五步向导主动作白名单与重点部位优先规则生效`() {
        val req = AdaptivePlanRequest(
            goal = AdaptiveGoal.MUSCLE_GAIN,
            experienceLevel = ExperienceLevel.BEGINNER,
            availableEquipment = listOf("徒手", "哑铃", "器械"),
            daysPerWeek = 2,
            sessionMinutes = 60,
            exercises = richExercises(),
            weeks = 1,
            selectedMainExerciseIds = listOf(8, 9, 13, 18),
            focusBodyParts = listOf("背", "腿臀"),
        )
        val plan = engine.generatePlan(req, seed = 10L)
        val mainIds = plan.weekPlans.first().days.flatMap { it.exercises }.map { it.exerciseId }.toSet()
        assertTrue(mainIds.all { it in req.selectedMainExerciseIds })
        // 重点部位（背、腿臀）应出现在计划中
        val bodyParts = plan.weekPlans.first().days.flatMap { it.exercises }.map { it.bodyPart }.toSet()
        assertTrue("背" in bodyParts)
        assertTrue("腿臀" in bodyParts)
    }

    @Test
    fun `全部动作被伤痛过滤时抛出明确EngineException`() {
        val req = AdaptivePlanRequest(
            goal = AdaptiveGoal.MUSCLE_GAIN,
            experienceLevel = ExperienceLevel.BEGINNER,
            availableEquipment = listOf("器械"),
            daysPerWeek = 3,
            sessionMinutes = 45,
            exercises = listOf(
                ExerciseSummary(1, "杠铃推举", "肩", "器械", 2, 4, 8, 90),
                ExerciseSummary(4, "杠铃平板卧推", "胸", "器械", 2, 4, 8, 120),
            ),
            injuryTags = setOf("SHOULDER"),
        )
        val ex = assertThrows(EngineException::class.java) {
            engine.generatePlan(req, seed = 1L)
        }
        assertFalse(ex.message.isNullOrBlank())
    }
}
