package com.fitness.feature.workout.ui.logger

import com.fitness.app.backup.ButtonSize
import com.fitness.app.backup.InjuryTag
import com.fitness.app.backup.InputColumnOrder
import com.fitness.app.backup.PrefillMode
import com.fitness.app.backup.RestTimerMode
import com.fitness.app.backup.RestVolumeLevel
import com.fitness.core.database.entity.MeasurementType
import com.fitness.core.database.entity.SetFeel
import com.fitness.core.database.entity.SetSide
import com.fitness.core.database.entity.SetType
import com.fitness.core.database.entity.WeightUnit
import com.fitness.core.database.entity.WorkoutExerciseEntity
import com.fitness.core.database.entity.WorkoutSessionEntity
import com.fitness.core.database.entity.WorkoutSetEntity
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round

enum class LoggerLayoutMode(val displayName: String) {
    /** A · 手账表格流（默认） */
    JOURNAL_TABLE("手账表格"),

    /** B · 大字版聚焦模式（吸收大圆钮聚焦手感） */
    BIG_TEXT_FOCUS("大字聚焦"),
}

enum class ActiveKeyboardField(val label: String) {
    WEIGHT("重量"),
    REPS("次数"),
}

object WeightUnitConverter {
    const val KG_TO_LBS: Double = 2.20462262185

    fun kgToDisplay(kg: Double, unit: WeightUnit): Double = when (unit) {
        WeightUnit.KG -> kg
        WeightUnit.LBS -> round(kg * KG_TO_LBS * 100.0) / 100.0
    }

    fun displayToKg(displayValue: Double, unit: WeightUnit): Double = when (unit) {
        WeightUnit.KG -> displayValue
        WeightUnit.LBS -> round((displayValue / KG_TO_LBS) * 100.0) / 100.0
    }

    fun formatValue(value: Double): String {
        val rounded = round(value)
        return if (abs(value - rounded) < 1e-6) {
            rounded.toLong().toString()
        } else {
            val oneDecimal = round(value * 10.0) / 10.0
            if (abs(value - oneDecimal) < 1e-6) {
                String.format(Locale.US, "%.1f", value)
            } else {
                String.format(Locale.US, "%.2f", value)
            }
        }
    }

    fun formatWeight(kg: Double, unit: WeightUnit): String =
        formatValue(kgToDisplay(kg, unit))
}

data class LoggerSetRow(
    val id: String,
    val setIndex: Int,
    val setType: SetType = SetType.WORKING,
    val weightKg: Double? = null,
    val reps: Int? = null,
    val durationSec: Int? = null,
    val distanceM: Double? = null,
    val placeholderWeightKg: Double? = null,
    val placeholderReps: Int? = null,
    val side: SetSide = SetSide.BOTH,
    val feel: SetFeel? = null,
    val rpe: Double? = null,
    val isDone: Boolean = false,
    val note: String = "",
) {
    val effectiveWeightKg: Double? get() = weightKg ?: placeholderWeightKg
    val effectiveReps: Int? get() = reps ?: placeholderReps
    val isShowingWeightPlaceholder: Boolean get() = weightKg == null && placeholderWeightKg != null
    val isShowingRepsPlaceholder: Boolean get() = reps == null && placeholderReps != null

    /**
     * 转为 Room 实体用于容量/落库：严格使用真实 weightKg / reps 与 isDone，
     * 绝不把未采纳的灰字占位混入真实容量。
     */
    fun toEntity(workoutExerciseId: Long = 0L, updatedAtEpochMs: Long = 0L): WorkoutSetEntity =
        WorkoutSetEntity(
            uuid = id,
            workoutExerciseId = workoutExerciseId,
            setIndex = setIndex,
            setType = setType.name,
            weightKg = weightKg,
            reps = reps,
            durationSec = durationSec,
            distanceM = distanceM,
            side = side.name,
            feel = feel?.name,
            rpe = rpe,
            isDone = isDone,
            note = note,
            updatedAtEpochMs = updatedAtEpochMs,
        )
}

data class LoggerExerciseBlock(
    val uuid: String,
    val exerciseId: Int,
    val name: String,
    val bodyPart: String,
    val equipment: String,
    val measurementType: MeasurementType,
    val unit: WeightUnit,
    val barbellWeightKg: Double,
    val restSeconds: Int,
    val pinnedNote: String,
    val lottieAsset: String,
    val thumbnailAsset: String,
    val sets: List<LoggerSetRow>,
    val supersetGroup: Int? = null,
    val alternativeExerciseUuids: List<String> = emptyList(),
) {
    val doneSetCount: Int get() = sets.count { it.isDone }
}

data class ExerciseVolumeSummary(
    val completedSetCount: Int,
    val totalVolumeKg: Double,
    val hasUnavailableBodyweightVolume: Boolean = false,
    val unavailableHint: String? = null,
)

data class DeletedSetSnapshot(
    val exerciseIndex: Int,
    val setIndex: Int,
    val row: LoggerSetRow,
)

data class DeletedSessionSnapshot(
    val session: WorkoutSessionEntity,
    val exercises: List<Pair<WorkoutExerciseEntity, List<WorkoutSetEntity>>>,
)

data class LoggerExerciseSeed(
    val exerciseId: Int,
    val name: String,
    val bodyPart: String,
    val equipment: String,
    val measurementType: MeasurementType = MeasurementType.STRENGTH,
    val defaultUnit: WeightUnit = WeightUnit.KG,
    val barbellWeightKg: Double = 20.0,
    val targetSets: Int = 3,
    val targetReps: Int = 10,
    val restSeconds: Int = 90,
    val pinnedNote: String = "",
    val lottieAsset: String = "",
    val thumbnailAsset: String = "",
    val supersetGroup: Int? = null,
    val alternativeExerciseUuids: List<String> = emptyList(),
)

fun parseAlternativeUuids(raw: String): List<String> =
    raw.split(',')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()

data class LoggerUiState(
    val isInitialized: Boolean = false,
    val sessionUuid: String = "",
    val title: String = "力量训练",
    val planId: Int? = null,
    val dayIndex: Int? = null,
    val startedAtEpochMs: Long = 0L,
    val finishedAtEpochMs: Long? = null,
    val durationSec: Int = 0,
    val note: String = "",
    val isDraft: Boolean = true,
    val isCompleted: Boolean = false,
    val isDeleted: Boolean = false,
    val exercises: List<LoggerExerciseBlock> = emptyList(),
    val currentExerciseIndex: Int = 0,
    val selectedSetIndex: Int = 0,
    val activeField: ActiveKeyboardField = ActiveKeyboardField.WEIGHT,
    val keyboardVisible: Boolean = false,
    val keyboardInputBuffer: String = "",
    val showPlateDrawer: Boolean = false,
    val plateTargetKg: Double = 60.0,
    val plateBarWeightKg: Double = 20.0,
    val userBodyweightKg: Double? = null,
    val showTimeEditDialog: Boolean = false,
    val showDeleteSessionDialog: Boolean = false,
    val showExportSheet: Boolean = false,
    val lastDeletedSet: DeletedSetSnapshot? = null,
    val lastDeletedSession: DeletedSessionSnapshot? = null,
    val restRemainingSeconds: Int = 0,
    val restDisplaySeconds: Int = 0,
    val restTotalSeconds: Int = 90,
    val restProgress: Float = 0f,
    val isResting: Boolean = false,
    val totalElapsedSeconds: Int = 0,
    val inlineNotice: String? = null,
    // 响应式偏好镜像
    val layoutMode: LoggerLayoutMode = LoggerLayoutMode.JOURNAL_TABLE,
    val showVolume: Boolean = true,
    val buttonSize: ButtonSize = ButtonSize.STANDARD,
    val columnOrder: InputColumnOrder = InputColumnOrder.KG_REPS,
    val hideImages: Boolean = false,
    val hideAnimations: Boolean = false,
    val keepScreenOn: Boolean = true,
    val vibrateOnButton: Boolean = true,
    val prefillMode: PrefillMode = PrefillMode.GRAY_PLACEHOLDER,
    val copySetNotes: Boolean = false,
    val restTimerMode: RestTimerMode = RestTimerMode.COUNTDOWN,
    val restAutoStart: Boolean = true,
    val restAdjustUpdatesDefault: Boolean = false,
    val restVolumeLevel: RestVolumeLevel = RestVolumeLevel.MEDIUM,
    val injuryTags: Set<InjuryTag> = emptySet(),
) {
    val currentExercise: LoggerExerciseBlock? get() = exercises.getOrNull(currentExerciseIndex)
    val currentSet: LoggerSetRow? get() = currentExercise?.sets?.getOrNull(selectedSetIndex)
    val sessionVolumeSummary: ExerciseVolumeSummary
        get() = LoggerOperations.computeSessionVolume(exercises, userBodyweightKg)
    val currentExerciseVolumeSummary: ExerciseVolumeSummary
        get() = currentExercise?.let { LoggerOperations.computeExerciseVolume(it, userBodyweightKg) }
            ?: ExerciseVolumeSummary(0, 0.0)
}
