package com.fitness.feature.workout.ui.logger

import com.fitness.app.backup.PrefillMode
import com.fitness.core.database.entity.SetType
import com.fitness.core.database.entity.WorkoutSetEntity
import com.fitness.core.database.stats.BodyweightVolumeCalculator
import com.fitness.core.database.stats.VolumeResult
import java.util.UUID

/**
 * 纯 JVM 训练记录领域规则（无 Android / Room 依赖），供 ViewModel 与单测共用。
 */
object LoggerOperations {

    /** 点击组号直接循环切换组类型：W → N → D → F → W。 */
    fun cycleSetType(current: SetType): SetType = when (current) {
        SetType.WARMUP -> SetType.WORKING
        SetType.WORKING -> SetType.DROP
        SetType.DROP -> SetType.FAILURE
        SetType.FAILURE -> SetType.WARMUP
    }

    /**
     * 历史自动回填：
     * - GRAY_PLACEHOLDER（默认）：灰字占位，未勾选，不计入完成组数与容量；
     * - DIRECT_VALUE：直接填实值，未勾选；
     * - NONE：全部留空；
     * - 仅当 copySetNotes = true 且非 NONE 时复制每组备注。
     */
    fun applyPrefill(
        previousSets: List<WorkoutSetEntity>,
        targetCount: Int,
        prefillMode: PrefillMode,
        copySetNotes: Boolean,
        idFactory: () -> String = { UUID.randomUUID().toString() },
    ): List<LoggerSetRow> {
        val safeTarget = targetCount.coerceAtLeast(1)
        if (prefillMode == PrefillMode.NONE || previousSets.isEmpty()) {
            return List(safeTarget) { idx ->
                LoggerSetRow(
                    id = idFactory(),
                    setIndex = idx,
                    setType = SetType.WORKING,
                    isDone = false,
                )
            }
        }

        val rowCount = maxOf(safeTarget, previousSets.size)
        return List(rowCount) { idx ->
            val prev = previousSets.getOrNull(idx)
            if (prev == null) {
                LoggerSetRow(id = idFactory(), setIndex = idx, setType = SetType.WORKING, isDone = false)
            } else {
                val note = if (copySetNotes) prev.note else ""
                val setType = SetType.fromNameOrDefault(prev.setType)
                when (prefillMode) {
                    PrefillMode.GRAY_PLACEHOLDER -> LoggerSetRow(
                        id = idFactory(),
                        setIndex = idx,
                        setType = setType,
                        weightKg = null,
                        reps = null,
                        placeholderWeightKg = prev.weightKg,
                        placeholderReps = prev.reps,
                        isDone = false,
                        note = note,
                    )

                    PrefillMode.DIRECT_VALUE -> LoggerSetRow(
                        id = idFactory(),
                        setIndex = idx,
                        setType = setType,
                        weightKg = prev.weightKg,
                        reps = prev.reps,
                        placeholderWeightKg = null,
                        placeholderReps = null,
                        isDone = false,
                        note = note,
                    )

                    PrefillMode.NONE -> LoggerSetRow(id = idFactory(), setIndex = idx)
                }
            }
        }
    }

    /**
     * 切换勾选状态：
     * - 未勾选 → 已勾选时，若某字段尚未填实值，自动采纳灰字参考值；
     * - 已勾选 → 未勾选时保留已填/已采纳值，仅取消勾选（容量实时回退）。
     */
    fun toggleSetChecked(row: LoggerSetRow): LoggerSetRow {
        return if (!row.isDone) {
            row.copy(
                weightKg = row.weightKg ?: row.placeholderWeightKg,
                reps = row.reps ?: row.placeholderReps,
                isDone = true,
            )
        } else {
            row.copy(isDone = false)
        }
    }

    /** 一键改向上：将 fromIndex 的有效重量/次数同步到所有前置组（0 until fromIndex）。 */
    fun syncSetsUpward(sets: List<LoggerSetRow>, fromIndex: Int): List<LoggerSetRow> {
        val source = sets.getOrNull(fromIndex) ?: return sets
        val srcWeight = source.effectiveWeightKg
        val srcReps = source.effectiveReps
        return sets.mapIndexed { idx, row ->
            if (idx < fromIndex) {
                row.copy(
                    weightKg = srcWeight,
                    reps = srcReps,
                    placeholderWeightKg = null,
                    placeholderReps = null,
                )
            } else {
                row
            }
        }
    }

    /** 一键改向下：将 fromIndex 的有效重量/次数同步到所有后续组（fromIndex+1 .. last）。 */
    fun syncSetsDownward(sets: List<LoggerSetRow>, fromIndex: Int): List<LoggerSetRow> {
        val source = sets.getOrNull(fromIndex) ?: return sets
        val srcWeight = source.effectiveWeightKg
        val srcReps = source.effectiveReps
        return sets.mapIndexed { idx, row ->
            if (idx > fromIndex) {
                row.copy(
                    weightKg = srcWeight,
                    reps = srcReps,
                    placeholderWeightKg = null,
                    placeholderReps = null,
                )
            } else {
                row
            }
        }
    }

    /** 严谨单动作容量统计：依赖 BodyweightVolumeCalculator，未勾选灰字组严格排除。 */
    fun computeExerciseVolume(
        block: LoggerExerciseBlock,
        userBodyweightKg: Double?,
    ): ExerciseVolumeSummary {
        var completed = 0
        var totalVolume = 0.0
        var missingBwHint: String? = null

        for (row in block.sets) {
            if (!row.isDone) continue
            completed++
            when (val res = BodyweightVolumeCalculator.evaluate(block.measurementType, row.toEntity(), userBodyweightKg)) {
                is VolumeResult.Computed -> totalVolume += res.volumeKg
                is VolumeResult.NeedsBodyweight -> {
                    if (missingBwHint == null) {
                        missingBwHint = BodyweightVolumeCalculator.formatUnavailableHint(res)
                    }
                }
                VolumeResult.NotApplicable -> Unit
            }
        }

        return ExerciseVolumeSummary(
            completedSetCount = completed,
            totalVolumeKg = totalVolume,
            hasUnavailableBodyweightVolume = missingBwHint != null,
            unavailableHint = missingBwHint,
        )
    }

    /** 汇总整场容量与已完成组数。 */
    fun computeSessionVolume(
        blocks: List<LoggerExerciseBlock>,
        userBodyweightKg: Double?,
    ): ExerciseVolumeSummary {
        var completed = 0
        var totalVolume = 0.0
        var firstHint: String? = null
        for (block in blocks) {
            val summary = computeExerciseVolume(block, userBodyweightKg)
            completed += summary.completedSetCount
            totalVolume += summary.totalVolumeKg
            if (firstHint == null && summary.unavailableHint != null) {
                firstHint = summary.unavailableHint
            }
        }
        return ExerciseVolumeSummary(
            completedSetCount = completed,
            totalVolumeKg = totalVolume,
            hasUnavailableBodyweightVolume = firstHint != null,
            unavailableHint = firstHint,
        )
    }

    fun duplicateSet(
        sets: List<LoggerSetRow>,
        index: Int,
        idFactory: () -> String = { UUID.randomUUID().toString() },
    ): List<LoggerSetRow> {
        val target = sets.getOrNull(index) ?: return sets
        val copy = target.copy(
            id = idFactory(),
            isDone = false,
        )
        val mutable = sets.toMutableList()
        mutable.add(index + 1, copy)
        return reindex(mutable)
    }

    fun deleteSet(
        sets: List<LoggerSetRow>,
        index: Int,
    ): Pair<List<LoggerSetRow>, LoggerSetRow?> {
        if (index !in sets.indices) return sets to null
        val mutable = sets.toMutableList()
        val removed = mutable.removeAt(index)
        return reindex(mutable) to removed
    }

    fun restoreSet(
        sets: List<LoggerSetRow>,
        snapshotIndex: Int,
        row: LoggerSetRow,
    ): List<LoggerSetRow> {
        val mutable = sets.toMutableList()
        val safeIdx = snapshotIndex.coerceIn(0, mutable.size)
        mutable.add(safeIdx, row)
        return reindex(mutable)
    }

    fun clearSetValues(row: LoggerSetRow): LoggerSetRow =
        row.copy(
            weightKg = null,
            reps = null,
            durationSec = null,
            distanceM = null,
            rpe = null,
            feel = null,
            note = "",
            isDone = false,
        )

    fun reindex(sets: List<LoggerSetRow>): List<LoggerSetRow> =
        sets.mapIndexed { idx, row -> row.copy(setIndex = idx) }

    /** 自定义力量数字键盘输入缓冲处理（杜绝系统软键盘）。 */
    fun applyKeyboardDigit(buffer: String, token: String, allowDecimal: Boolean): String {
        return when (token) {
            "CLEAR" -> ""
            "BACKSPACE" -> if (buffer.isEmpty()) "" else buffer.dropLast(1)
            "." -> {
                if (!allowDecimal || buffer.contains('.')) buffer
                else if (buffer.isEmpty()) "0."
                else "$buffer."
            }
            else -> {
                if (token.length != 1 || !token[0].isDigit()) return buffer
                if (buffer.length >= 6) return buffer
                if (buffer == "0") token else "$buffer$token"
            }
        }
    }

    val RPE_PRESETS: List<Double> = listOf(6.0, 6.5, 7.0, 7.5, 8.0, 8.5, 9.0, 9.5, 10.0)
}
