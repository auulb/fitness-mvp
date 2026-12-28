package com.fitness.feature.home.periodization

import com.fitness.core.database.entity.PeriodizationScheduleEntity
import java.time.LocalDate

/**
 * 纯 JVM 周期编排与 N 天滚动循环计算器（零 Android 依赖）。
 *
 * 核心公式：`(daysBetween(anchorDate, targetDate) - skipOffsetDays).mod(cycleLength)`
 * - Kotlin 的 `Long.mod(Int)` 恒返回 `[0, cycleLength - 1]`，对过去/负偏移日期同样安全。
 * - 点击「今天跳过 / 整体顺延 1 天」时仅将 `postponeOffsetDays` + 1 并在历史记录中记今天为休息日，
 *   不改写任何槽位定义，明天起所有训练日自动整体后移 1 天。
 */
object PeriodizationCalculator {
    /** 固定周循环参考周一（2024-01-01 为周一），保证 slotIndex 0 = 周一 .. 6 = 周日。 */
    val WEEKLY_MONDAY_ANCHOR_EPOCH_DAY: Long = LocalDate.of(2024, 1, 1).toEpochDay()

    val WEEKDAY_LABELS = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

    fun computeSlotIndex(
        anchorEpochDay: Long,
        targetEpochDay: Long,
        skipOffsetDays: Int,
        cycleLengthDays: Int,
    ): Int {
        require(cycleLengthDays > 0) { "周期长度必须大于 0，当前为 $cycleLengthDays" }
        val daysBetween = targetEpochDay - anchorEpochDay
        val shifted = daysBetween - skipOffsetDays.toLong()
        return shifted.mod(cycleLengthDays)
    }

    fun resolveForDate(
        schedule: PeriodizationScheduleEntity,
        targetDate: LocalDate,
        forcedRestDates: Set<LocalDate> = emptySet(),
    ): TodayScheduleResolution {
        val type = ScheduleType.fromNameOrDefault(schedule.scheduleType)
        val cycleLength = when (type) {
            ScheduleType.WEEKLY -> 7
            ScheduleType.ROLLING -> schedule.cycleLengthDays.coerceAtLeast(1)
        }
        val anchorEpochDay = when (type) {
            ScheduleType.WEEKLY -> WEEKLY_MONDAY_ANCHOR_EPOCH_DAY
            ScheduleType.ROLLING -> schedule.anchorDateEpochDay
        }
        val slotIndex = computeSlotIndex(
            anchorEpochDay = anchorEpochDay,
            targetEpochDay = targetDate.toEpochDay(),
            skipOffsetDays = schedule.postponeOffsetDays,
            cycleLengthDays = cycleLength,
        )
        val slots = PeriodizationSlotsCodec.decode(schedule.slotsJson)
        val slot = slots.firstOrNull { it.slotIndex == slotIndex } ?: slots.getOrNull(slotIndex)
        return TodayScheduleResolution(
            date = targetDate,
            slotIndex = slotIndex,
            slot = slot,
            cycleLength = cycleLength,
            postponeOffsetDays = schedule.postponeOffsetDays,
            isForcedRestToday = targetDate in forcedRestDates,
        )
    }

    fun previewUpcomingDays(
        schedule: PeriodizationScheduleEntity,
        startDate: LocalDate,
        count: Int = 7,
        forcedRestDates: Set<LocalDate> = emptySet(),
    ): List<TodayScheduleResolution> =
        (0 until count.coerceAtLeast(0)).map { offset ->
            resolveForDate(schedule, startDate.plusDays(offset.toLong()), forcedRestDates)
        }

    fun defaultWeeklySlots(): List<ScheduleSlot> = listOf(
        ScheduleSlot(0, "推日（胸肩臂）", colorHex = "#5E9CFF"),
        ScheduleSlot(1, "拉日（背与二头）", colorHex = "#4ECDC4"),
        ScheduleSlot(2, "主动恢复/休息", isRestDay = true),
        ScheduleSlot(3, "腿臀强化", colorHex = "#FF9F43"),
        ScheduleSlot(4, "上肢综合", colorHex = "#B388FF"),
        ScheduleSlot(5, "核心与有氧", colorHex = "#C8F542"),
        ScheduleSlot(6, "休息日", isRestDay = true),
    )

    fun defaultRollingSlots(cycleLengthDays: Int): List<ScheduleSlot> {
        val safeLen = cycleLengthDays.coerceIn(2, 14)
        return when (safeLen) {
            3 -> listOf(
                ScheduleSlot(0, "上肢力量", colorHex = "#5E9CFF"),
                ScheduleSlot(1, "下肢力量", colorHex = "#FF9F43"),
                ScheduleSlot(2, "休息日", isRestDay = true),
            )
            4 -> listOf(
                ScheduleSlot(0, "推日", colorHex = "#5E9CFF"),
                ScheduleSlot(1, "拉日", colorHex = "#4ECDC4"),
                ScheduleSlot(2, "腿臀日", colorHex = "#FF9F43"),
                ScheduleSlot(3, "休息日", isRestDay = true),
            )
            5 -> listOf(
                ScheduleSlot(0, "胸与三头", colorHex = "#5E9CFF"),
                ScheduleSlot(1, "背与二头", colorHex = "#4ECDC4"),
                ScheduleSlot(2, "休息日", isRestDay = true),
                ScheduleSlot(3, "腿臀强化", colorHex = "#FF9F43"),
                ScheduleSlot(4, "肩与核心", colorHex = "#B388FF"),
            )
            else -> (0 until safeLen).map { idx ->
                if (idx == safeLen - 1) {
                    ScheduleSlot(idx, "休息日", isRestDay = true)
                } else {
                    ScheduleSlot(idx, "第 ${idx + 1} 天训练", colorHex = "#5E9CFF")
                }
            }
        }
    }
}
