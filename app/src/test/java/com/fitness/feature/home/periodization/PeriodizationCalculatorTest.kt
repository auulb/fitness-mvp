package com.fitness.feature.home.periodization

import com.fitness.core.database.entity.PeriodizationScheduleEntity
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PeriodizationCalculatorTest {

    @Test
    fun `N天滚动周期模运算覆盖锚点当天 未来日期 过去负偏移日期`() {
        val anchor = LocalDate.of(2026, 12, 1).toEpochDay()
        // 4 天一轮：0 -> 1 -> 2 -> 3 -> 0
        assertEquals(0, PeriodizationCalculator.computeSlotIndex(anchor, anchor, skipOffsetDays = 0, cycleLengthDays = 4))
        assertEquals(1, PeriodizationCalculator.computeSlotIndex(anchor, anchor + 1, skipOffsetDays = 0, cycleLengthDays = 4))
        assertEquals(2, PeriodizationCalculator.computeSlotIndex(anchor, anchor + 2, skipOffsetDays = 0, cycleLengthDays = 4))
        assertEquals(3, PeriodizationCalculator.computeSlotIndex(anchor, anchor + 3, skipOffsetDays = 0, cycleLengthDays = 4))
        assertEquals(0, PeriodizationCalculator.computeSlotIndex(anchor, anchor + 4, skipOffsetDays = 0, cycleLengthDays = 4))

        // 过去日期（负偏移）必须返回非负索引
        assertEquals(3, PeriodizationCalculator.computeSlotIndex(anchor, anchor - 1, skipOffsetDays = 0, cycleLengthDays = 4))
        assertEquals(2, PeriodizationCalculator.computeSlotIndex(anchor, anchor - 2, skipOffsetDays = 0, cycleLengthDays = 4))
        assertEquals(0, PeriodizationCalculator.computeSlotIndex(anchor, anchor - 4, skipOffsetDays = 0, cycleLengthDays = 4))
        assertEquals(3, PeriodizationCalculator.computeSlotIndex(anchor, anchor - 5, skipOffsetDays = 0, cycleLengthDays = 4))
    }

    @Test
    fun `今天跳过顺延1天仅递增偏移而不修改槽位定义`() {
        val anchorDate = LocalDate.of(2026, 12, 1)
        val slots = listOf(
            ScheduleSlot(0, "推日", planId = 5, dayIndex = 1, colorHex = "#5E9CFF"),
            ScheduleSlot(1, "拉日", planId = 5, dayIndex = 2, colorHex = "#4ECDC4"),
            ScheduleSlot(2, "腿日", planId = 5, dayIndex = 3, colorHex = "#FF9F43"),
            ScheduleSlot(3, "休息", isRestDay = true),
        )
        val baseSchedule = PeriodizationScheduleEntity(
            id = 1,
            uuid = "sched-ppl-4",
            name = "4天推拉腿休",
            scheduleType = ScheduleType.ROLLING.name,
            cycleLengthDays = 4,
            slotsJson = PeriodizationSlotsCodec.encode(slots),
            anchorDateEpochDay = anchorDate.toEpochDay(),
            postponeOffsetDays = 0,
            isActive = true,
        )

        // 原始 Dec 2 应该是「拉日」，Dec 3 应该是「腿日」
        assertEquals("拉日", PeriodizationCalculator.resolveForDate(baseSchedule, LocalDate.of(2026, 12, 2)).slot?.label)
        assertEquals("腿日", PeriodizationCalculator.resolveForDate(baseSchedule, LocalDate.of(2026, 12, 3)).slot?.label)

        // 在 Dec 2 点「今天跳过 / 整体顺延 1 天」-> offset + 1，且今日标记强制休息
        val postponed = baseSchedule.copy(postponeOffsetDays = baseSchedule.postponeOffsetDays + 1)
        val dec2Resolved = PeriodizationCalculator.resolveForDate(
            postponed,
            LocalDate.of(2026, 12, 2),
            forcedRestDates = setOf(LocalDate.of(2026, 12, 2)),
        )
        assertTrue(dec2Resolved.isForcedRestToday)
        assertEquals(1, dec2Resolved.postponeOffsetDays)

        // 顺延后 Dec 3 变成「拉日」，Dec 4 变成「腿日」，Dec 5 变成「休息」
        val dec3Resolved = PeriodizationCalculator.resolveForDate(postponed, LocalDate.of(2026, 12, 3))
        val dec4Resolved = PeriodizationCalculator.resolveForDate(postponed, LocalDate.of(2026, 12, 4))
        val dec5Resolved = PeriodizationCalculator.resolveForDate(postponed, LocalDate.of(2026, 12, 5))
        assertFalse(dec3Resolved.isForcedRestToday)
        assertEquals("拉日", dec3Resolved.slot?.label)
        assertEquals("腿日", dec4Resolved.slot?.label)
        assertEquals("休息", dec5Resolved.slot?.label)

        // 过去日期（Dec 1）依然有效非负索引
        val dec1Resolved = PeriodizationCalculator.resolveForDate(postponed, LocalDate.of(2026, 12, 1))
        assertTrue(dec1Resolved.slotIndex in 0 until 4)

        // 原始 slotsJson 未被破坏
        assertEquals(slots, PeriodizationSlotsCodec.decode(postponed.slotsJson))
    }

    @Test
    fun `固定周循环按周一到周日严格对齐并支持未来7天预览`() {
        val slots = listOf(
            ScheduleSlot(0, "周一 · 胸"),
            ScheduleSlot(1, "周二 · 背"),
            ScheduleSlot(2, "周三 · 休", isRestDay = true),
            ScheduleSlot(3, "周四 · 腿"),
            ScheduleSlot(4, "周五 · 肩"),
            ScheduleSlot(5, "周六 · 手臂"),
            ScheduleSlot(6, "周日 · 休", isRestDay = true),
        )
        val monday = LocalDate.of(2026, 12, 7) // Monday
        val schedule = PeriodizationScheduleEntity(
            id = 2,
            uuid = "sched-weekly",
            name = "标准周计划",
            scheduleType = ScheduleType.WEEKLY.name,
            cycleLengthDays = 7,
            slotsJson = PeriodizationSlotsCodec.encode(slots),
            anchorDateEpochDay = monday.toEpochDay(),
            postponeOffsetDays = 0,
            isActive = true,
        )

        val preview = PeriodizationCalculator.previewUpcomingDays(schedule, monday, count = 7)
        assertEquals(7, preview.size)
        assertEquals("周一 · 胸", preview[0].slot?.label)
        assertEquals("周四 · 腿", preview[3].slot?.label)
        assertEquals("周日 · 休", preview[6].slot?.label)
        assertTrue(preview[6].slot?.isRestDay == true)

        // 即使周期锚点是一个周三，固定周循环依然按周一索引 0 对齐
        val wednesdayAnchor = schedule.copy(anchorDateEpochDay = LocalDate.of(2026, 12, 9).toEpochDay())
        assertEquals("周一 · 胸", PeriodizationCalculator.resolveForDate(wednesdayAnchor, monday).slot?.label)
        assertEquals("周三 · 休", PeriodizationCalculator.resolveForDate(wednesdayAnchor, LocalDate.of(2026, 12, 9)).slot?.label)
    }

    @Test
    fun `非法周期长度抛出明确异常`() {
        assertThrows(IllegalArgumentException::class.java) {
            PeriodizationCalculator.computeSlotIndex(0L, 1L, 0, cycleLengthDays = 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            PeriodizationCalculator.computeSlotIndex(0L, 1L, 0, cycleLengthDays = -3)
        }
    }
}
