package com.fitness.app

import com.fitness.app.backup.AppPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppNavigationSpecTest {

    @Test
    fun `底栏固定4个Tab_训练动作历史我的_无挑战Tab`() {
        val tabs = AppNavigationSpec.bottomTabs
        assertEquals(4, tabs.size)
        assertEquals(listOf("训练", "动作", "历史", "我的"), tabs.map { it.label })
        assertEquals(
            listOf(
                FitnessRoutes.HOME,
                FitnessRoutes.EXERCISE_LIBRARY,
                FitnessRoutes.HISTORY,
                FitnessRoutes.SETTINGS,
            ),
            tabs.map { it.route },
        )
        assertFalse(tabs.any { it.label.contains("挑战") })
    }

    @Test
    fun `全局单一FAB默认含5项核心入口_可选模块默认隐藏`() {
        val defaultSlots = AppNavigationSpec.buildFabLaunchSlots(AppPreferences())
        assertEquals(
            listOf(
                QuickStartAction.TODAY_PLAN,
                QuickStartAction.FREE_STRENGTH,
                QuickStartAction.CARDIO,
                QuickStartAction.HIIT,
                QuickStartAction.REST_DAY,
            ),
            defaultSlots.map { it.action },
        )
        assertFalse(defaultSlots.any { it.action == QuickStartAction.BODY_METRICS })
        assertFalse(defaultSlots.any { it.action == QuickStartAction.DIET })
        assertFalse(defaultSlots.any { it.action == QuickStartAction.PERIOD_TRACKING })
    }

    @Test
    fun `可选模块开启后动态挂载进FAB启动槽位`() {
        val prefs = AppPreferences(
            bodyMetricsEnabled = true,
            dietEnabled = true,
            periodTrackingEnabled = true,
        )
        val slots = AppNavigationSpec.buildFabLaunchSlots(prefs)
        assertEquals(8, slots.size)
        assertTrue(slots.any { it.action == QuickStartAction.BODY_METRICS && it.label == "身体数据" })
        assertTrue(slots.any { it.action == QuickStartAction.DIET && it.label == "饮食" })
        assertTrue(slots.any { it.action == QuickStartAction.PERIOD_TRACKING && it.label == "经期预留位" })
    }

    @Test
    fun `首页溢出工具菜单与FAB入口零重复`() {
        val allFabLabels = AppNavigationSpec.buildFabLaunchSlots(
            AppPreferences(
                bodyMetricsEnabled = true,
                dietEnabled = true,
                periodTrackingEnabled = true,
            ),
        ).map { it.label }.toSet()

        val overflowLabels = AppNavigationSpec.homeOverflowTools.map { it.label }.toSet()
        assertEquals(
            setOf("计划库", "统计看板", "智能向导", "RM计算器", "备忘录"),
            overflowLabels,
        )
        assertTrue(
            "溢出菜单与 FAB 存在重复入口: ${allFabLabels.intersect(overflowLabels)}",
            allFabLabels.intersect(overflowLabels).isEmpty(),
        )
    }
}
