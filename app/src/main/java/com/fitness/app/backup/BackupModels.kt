package com.fitness.app.backup

import kotlinx.serialization.Serializable

/**
 * 全量本地备份格式（v1，纯离线 JSON，无敏感信息）。
 */
@Serializable
data class FitnessBackupV1(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val exportedAt: Long,
    val appVersion: String,
    val customExercises: List<BackupExercise> = emptyList(),
    val exerciseOverrides: List<BackupExerciseOverride> = emptyList(),
    val customPlans: List<BackupPlan> = emptyList(),
    val sessions: List<BackupSession> = emptyList(),
    val preferences: BackupPreferences = BackupPreferences(),
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION: Int = 1
    }
}

@Serializable
data class BackupExercise(
    val uuid: String,
    val slug: String,
    val nameZh: String,
    val bodyPart: String,
    val equipment: String,
    val difficulty: Int = 1,
    val measurementType: String = "STRENGTH",
    val defaultSets: Int = 3,
    val defaultReps: Int = 10,
    val restSeconds: Int = 90,
    val defaultUnit: String = "KG",
    val barbellWeightKg: Double = 20.0,
    val isPinned: Boolean = false,
    val pinnedNote: String = "",
    val breathingTip: String = "",
    val stepsJson: String = "[]",
    val mistakesJson: String = "[]",
    val secondaryMusclesJson: String = "[]",
    val substitutionIdsJson: String = "[]",
    val updatedAtEpochMs: Long = 0L,
)

@Serializable
data class BackupExerciseOverride(
    val uuid: String,
    val isPinned: Boolean = false,
    val defaultUnit: String = "KG",
    val restSeconds: Int = 90,
    val barbellWeightKg: Double = 20.0,
    val pinnedNote: String = "",
    val substitutionIdsJson: String = "[]",
    val updatedAtEpochMs: Long = 0L,
)

@Serializable
data class BackupPlan(
    val uuid: String,
    val slug: String,
    val name: String,
    val goal: String,
    val location: String,
    val difficulty: String,
    val durationWeeks: Int,
    val sessionsPerWeek: Int,
    val estimatedMinutes: Int,
    val targetAudience: String = "",
    val daysJson: String = "[]",
    val updatedAtEpochMs: Long = 0L,
)

@Serializable
data class BackupSession(
    val uuid: String,
    val title: String,
    val planUuid: String? = null,
    val dayIndex: Int? = null,
    val startedAtEpochMs: Long,
    val finishedAtEpochMs: Long? = null,
    val durationSec: Int = 0,
    val note: String = "",
    val isDraft: Boolean = false,
    val updatedAtEpochMs: Long = 0L,
    val exercises: List<BackupWorkoutExercise> = emptyList(),
)

@Serializable
data class BackupWorkoutExercise(
    val uuid: String,
    val exerciseUuid: String,
    val orderIndex: Int,
    val unit: String = "KG",
    val measurementType: String = "STRENGTH",
    val restSec: Int = 90,
    val supersetGroup: Int? = null,
    val note: String = "",
    val updatedAtEpochMs: Long = 0L,
    val sets: List<BackupWorkoutSet> = emptyList(),
)

@Serializable
data class BackupWorkoutSet(
    val uuid: String,
    val setIndex: Int,
    val setType: String = "WORKING",
    val weightKg: Double? = null,
    val reps: Int? = null,
    val durationSec: Int? = null,
    val distanceM: Double? = null,
    val side: String = "BOTH",
    val feel: String? = null,
    val rpe: Double? = null,
    val isDone: Boolean = false,
    val note: String = "",
    val updatedAtEpochMs: Long = 0L,
)

@Serializable
data class BackupPreferences(
    val hideAnimations: Boolean = false,
    val keepScreenOn: Boolean = true,
    val vibrateOnButton: Boolean = true,
    val inputColumnOrder: String = "KG_REPS",
    val buttonSize: String = "STANDARD",
    val restTimerMode: String = "COUNTDOWN",
)

data class BackupPreview(
    val schemaVersion: Int,
    val exportedAt: Long,
    val appVersion: String,
    val sessionCount: Int,
    val setCount: Int,
    val customExerciseCount: Int,
    val overrideCount: Int,
    val customPlanCount: Int,
)

enum class ImportMode(val displayName: String) {
    MERGE("按 UUID 合并（保留较新记录）"),
    REPLACE("清空本地并全量恢复"),
}

enum class CsvRange(val displayName: String) {
    ALL("全部历史"),
    LAST_30_DAYS("近 30 天"),
    THIS_YEAR("今年"),
}

data class ImportResult(
    val sessionsAdded: Int,
    val sessionsUpdated: Int,
    val sessionsSkipped: Int,
    val customExercisesUpserted: Int,
    val overridesApplied: Int,
    val customPlansUpserted: Int,
    val setsImported: Int,
)
