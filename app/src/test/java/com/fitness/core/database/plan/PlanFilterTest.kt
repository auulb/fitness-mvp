package com.fitness.core.database.plan

import com.fitness.core.database.entity.TrainingPlanEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanFilterTest {
    private val samplePlans = listOf(
        plan(1, "增肌", "居家无器械", "新手", "BUILTIN"),
        plan(2, "增肌", "健身房", "进阶", "BUILTIN"),
        plan(3, "减脂", "居家哑铃", "新手", "BUILTIN"),
        plan(4, "塑形", "居家无器械", "进阶", "BUILTIN"),
        plan(1001, "增肌", "健身房", "进阶", "TEMPLATE"),
        plan(1002, "减脂", "居家无器械", "新手", "GENERATED"),
    )

    private fun plan(id: Int, goal: String, location: String, difficulty: String, source: String) =
        TrainingPlanEntity(
            id = id,
            slug = "p-$id",
            name = "计划 $id",
            goal = goal,
            location = location,
            difficulty = difficulty,
            durationWeeks = 4,
            sessionsPerWeek = 3,
            estimatedMinutes = 40,
            targetAudience = "测试",
            requiredTier = "FREE",
            daysJson = "[]",
            uuid = "u-$id",
            isCustom = source != "BUILTIN",
            source = source,
        )

    @Test
    fun `三轴筛选支持目标 难度 器械任意组合`() {
        assertEquals(6, PlanFilter.filter(samplePlans, null, null, null).size)
        assertEquals(listOf(2, 1001), PlanFilter.filter(samplePlans, "增肌", "健身房", "进阶").map { it.id })
        assertEquals(listOf(3), PlanFilter.filter(samplePlans, "减脂", "居家哑铃", "新手").map { it.id })
        assertTrue(PlanFilter.filter(samplePlans, "拉伸", "健身房", "进阶").isEmpty())
    }

    @Test
    fun `来源筛选准确区分内置 个人模板 本地智能生成`() {
        assertEquals(4, PlanFilter.filter(samplePlans, null, null, null, source = PlanFilter.SOURCE_BUILTIN).size)
        assertEquals(listOf(1001), PlanFilter.filter(samplePlans, null, null, null, source = PlanFilter.SOURCE_TEMPLATE).map { it.id })
        assertEquals(listOf(1002), PlanFilter.filter(samplePlans, null, null, null, source = PlanFilter.SOURCE_GENERATED).map { it.id })
        assertEquals(listOf(2), PlanFilter.filter(samplePlans, "增肌", "健身房", "进阶", source = PlanFilter.SOURCE_BUILTIN).map { it.id })
    }

    @Test
    fun `器械标签映射与数据库场地值一一对应`() {
        assertEquals("居家无器械", PlanFilter.equipmentLabelForLocation("居家无器械").first)
        assertEquals("居家哑铃", PlanFilter.LOCATIONS[1])
        assertEquals("健身房", PlanFilter.LOCATIONS[2])
    }
}
