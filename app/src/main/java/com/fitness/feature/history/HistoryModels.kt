package com.fitness.feature.history

import com.fitness.app.backup.WeekStartDay
import com.fitness.core.database.entity.ExerciseEntity
import com.fitness.core.database.entity.WorkoutExerciseEntity
import com.fitness.core.database.entity.WorkoutSessionEntity
import com.fitness.core.database.entity.WorkoutSetEntity
import java.time.LocalDate
import java.time.YearMonth

/** 历史会话类型（与 WorkoutSessionEntity.sessionType 字符串对齐）。 */
enum class HistorySessionType(val displayName: String) {
    STRENGTH("力量"),
    CARDIO("有氧"),
    HIIT("HIIT"),
    REST("休息日"),
    ;

    companion object {
        fun fromNameOrDefault(raw: String?): HistorySessionType =
            entries.firstOrNull { it.name == raw } ?: STRENGTH
    }
}

/** 月历单个日期格渲染模型。 */
data class CalendarDayCell(
    val date: LocalDate,
    val isCurrentMonth: Boolean,
    val isToday: Boolean,
    val sessionCount: Int,
    val muscleTags: List<String>,
    val templateColorHexes: List<String>,
    val hasRestDay: Boolean,
    val totalVolumeKg: Double,
)

/** 月历整月网格数据。 */
data class CalendarMonthGrid(
    val yearMonth: YearMonth,
    val weekStartDay: WeekStartDay,
    val weekdayHeaders: List<String>,
    val cells: List<CalendarDayCell>,
)

/** 单日详情 4 项核心 KPI（热量粗估固定带 `本地估算` 标注）。 */
data class DaySummaryKpis(
    val totalVolumeKg: Double,
    val hasUnavailableVolume: Boolean,
    val durationSec: Int,
    val totalSets: Int,
    val estimatedCaloriesKcal: Int,
    val calorieLabel: String = CALORIE_LOCAL_ESTIMATE_LABEL,
) {
    companion object {
        const val CALORIE_LOCAL_ESTIMATE_LABEL = "本地估算"
    }
}

data class DayExerciseDetail(
    val workoutExercise: WorkoutExerciseEntity,
    val exercise: ExerciseEntity?,
    val sets: List<WorkoutSetEntity>,
    val volumeKg: Double,
    val hasUnavailableVolume: Boolean,
    val hasPrMilestone: Boolean,
)

data class DaySessionDetail(
    val session: WorkoutSessionEntity,
    val sessionType: HistorySessionType,
    val planColorHex: String?,
    val exercises: List<DayExerciseDetail>,
    val totalVolumeKg: Double,
    val hasUnavailableVolume: Boolean,
    val totalSets: Int,
    val uncheckedSetCount: Int,
    val estimatedCaloriesKcal: Int,
)
