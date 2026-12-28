package com.fitness.app.backup.json

import com.fitness.app.backup.AppPreferences
import com.fitness.app.backup.BackupExercise
import com.fitness.app.backup.BackupExerciseOverride
import com.fitness.app.backup.BackupPlan
import com.fitness.app.backup.BackupSession
import com.fitness.app.backup.BackupWorkoutExercise
import com.fitness.app.backup.BackupWorkoutSet
import com.fitness.app.backup.ButtonSize
import com.fitness.app.backup.InjuryTag
import com.fitness.app.backup.InputColumnOrder
import com.fitness.app.backup.PrefillMode
import com.fitness.app.backup.RestTimerMode
import com.fitness.app.backup.RestVolumeLevel
import com.fitness.app.backup.WeekStartDay
import com.fitness.core.ui.theme.ThemeMode
import kotlinx.serialization.Serializable

/**
 * 全量本地备份格式 v2（纯离线 JSON，无敏感信息，完整覆盖 v0.04a 全部业务表与偏好）。
 * 向后兼容 v1：导入时若检测到 `schemaVersion == 1`，通过现有 `BackupManager` 解析并无损升级为 v2 内存模型。
 */
@Serializable
data class FitnessBackupV2(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val exportedAt: Long,
    val appVersion: String,
    val customExercises: List<BackupExerciseV2> = emptyList(),
    val exerciseOverrides: List<BackupExerciseOverrideV2> = emptyList(),
    val templateFolders: List<BackupTemplateFolder> = emptyList(),
    val customPlans: List<BackupPlanV2> = emptyList(),
    val periodizationSchedules: List<BackupPeriodizationSchedule> = emptyList(),
    val exercisePresetPacks: List<BackupExercisePresetPack> = emptyList(),
    val supersetGroups: List<BackupSupersetGroup> = emptyList(),
    val sessions: List<BackupSessionV2> = emptyList(),
    val prSnapshots: List<BackupExercisePrSnapshot> = emptyList(),
    val hiitTemplates: List<BackupHiitTemplate> = emptyList(),
    val trainingMemos: List<BackupTrainingMemo> = emptyList(),
    val bodyMetrics: List<BackupBodyMetric> = emptyList(),
    val dietEntries: List<BackupDietEntry> = emptyList(),
    val customFoods: List<BackupCustomFood> = emptyList(),
    val waterLogs: List<BackupWaterLog> = emptyList(),
    val carbCycleTemplates: List<BackupCarbCycleTemplate> = emptyList(),
    val workoutRecords: List<BackupWorkoutRecord> = emptyList(),
    val preferences: BackupPreferencesV2 = BackupPreferencesV2(),
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION: Int = 2
    }
}

@Serializable
data class BackupExerciseV2(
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
    val isArchived: Boolean = false,
    val injuryTags: String = "",
    val alternativeExerciseUuids: String = "",
    val updatedAtEpochMs: Long = 0L,
) {
    companion object {
        fun fromV1(v1: BackupExercise): BackupExerciseV2 = BackupExerciseV2(
            uuid = v1.uuid,
            slug = v1.slug,
            nameZh = v1.nameZh,
            bodyPart = v1.bodyPart,
            equipment = v1.equipment,
            difficulty = v1.difficulty,
            measurementType = v1.measurementType,
            defaultSets = v1.defaultSets,
            defaultReps = v1.defaultReps,
            restSeconds = v1.restSeconds,
            defaultUnit = v1.defaultUnit,
            barbellWeightKg = v1.barbellWeightKg,
            isPinned = v1.isPinned,
            pinnedNote = v1.pinnedNote,
            breathingTip = v1.breathingTip,
            stepsJson = v1.stepsJson,
            mistakesJson = v1.mistakesJson,
            secondaryMusclesJson = v1.secondaryMusclesJson,
            substitutionIdsJson = v1.substitutionIdsJson,
            updatedAtEpochMs = v1.updatedAtEpochMs,
        )
    }
}

@Serializable
data class BackupExerciseOverrideV2(
    val uuid: String,
    val isPinned: Boolean = false,
    val defaultUnit: String = "KG",
    val restSeconds: Int = 90,
    val barbellWeightKg: Double = 20.0,
    val pinnedNote: String = "",
    val substitutionIdsJson: String = "[]",
    val isArchived: Boolean = false,
    val injuryTags: String = "",
    val alternativeExerciseUuids: String = "",
    val updatedAtEpochMs: Long = 0L,
) {
    companion object {
        fun fromV1(v1: BackupExerciseOverride): BackupExerciseOverrideV2 = BackupExerciseOverrideV2(
            uuid = v1.uuid,
            isPinned = v1.isPinned,
            defaultUnit = v1.defaultUnit,
            restSeconds = v1.restSeconds,
            barbellWeightKg = v1.barbellWeightKg,
            pinnedNote = v1.pinnedNote,
            substitutionIdsJson = v1.substitutionIdsJson,
            updatedAtEpochMs = v1.updatedAtEpochMs,
        )
    }
}

@Serializable
data class BackupTemplateFolder(
    val uuid: String,
    val name: String,
    val colorHex: String = "",
    val sortOrder: Int = 0,
    val updatedAtEpochMs: Long = 0L,
)

@Serializable
data class BackupPlanV2(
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
    val folderUuid: String? = null,
    val colorHex: String = "",
    val source: String = "TEMPLATE",
    val updatedAtEpochMs: Long = 0L,
) {
    companion object {
        fun fromV1(v1: BackupPlan): BackupPlanV2 = BackupPlanV2(
            uuid = v1.uuid,
            slug = v1.slug,
            name = v1.name,
            goal = v1.goal,
            location = v1.location,
            difficulty = v1.difficulty,
            durationWeeks = v1.durationWeeks,
            sessionsPerWeek = v1.sessionsPerWeek,
            estimatedMinutes = v1.estimatedMinutes,
            targetAudience = v1.targetAudience,
            daysJson = v1.daysJson,
            source = "TEMPLATE",
            updatedAtEpochMs = v1.updatedAtEpochMs,
        )
    }
}

@Serializable
data class BackupPeriodizationSchedule(
    val uuid: String,
    val name: String,
    val scheduleType: String = "WEEKLY",
    val cycleLengthDays: Int = 7,
    val slotsJson: String = "[]",
    val anchorDateEpochDay: Long = 0L,
    val postponeOffsetDays: Int = 0,
    val isActive: Boolean = false,
    val updatedAtEpochMs: Long = 0L,
)

@Serializable
data class BackupExercisePresetPack(
    val uuid: String,
    val name: String,
    val bodyPartFocus: String = "",
    val exerciseUuidsJson: String = "[]",
    val isWarmupPool: Boolean = false,
    val isBuiltin: Boolean = false,
    val updatedAtEpochMs: Long = 0L,
)

@Serializable
data class BackupSupersetGroup(
    val uuid: String,
    val name: String,
    val note: String = "",
    val restSec: Int = 90,
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L,
    val items: List<BackupSupersetGroupItem> = emptyList(),
)

@Serializable
data class BackupSupersetGroupItem(
    val exerciseUuid: String,
    val orderIndex: Int,
    val defaultSets: Int = 3,
    val defaultReps: Int = 10,
    val restSec: Int = 0,
)

@Serializable
data class BackupSessionV2(
    val uuid: String,
    val title: String,
    val planUuid: String? = null,
    val dayIndex: Int? = null,
    val startedAtEpochMs: Long,
    val finishedAtEpochMs: Long? = null,
    val durationSec: Int = 0,
    val note: String = "",
    val isDraft: Boolean = false,
    val sessionType: String = "STRENGTH",
    val cardioMode: String? = null,
    val cardioActivity: String? = null,
    val distanceM: Double? = null,
    val caloriesKcal: Int? = null,
    val isCalorieEstimate: Boolean = false,
    val avgHeartRate: Int? = null,
    val updatedAtEpochMs: Long = 0L,
    val exercises: List<BackupWorkoutExercise> = emptyList(),
) {
    companion object {
        fun fromV1(v1: BackupSession): BackupSessionV2 = BackupSessionV2(
            uuid = v1.uuid,
            title = v1.title,
            planUuid = v1.planUuid,
            dayIndex = v1.dayIndex,
            startedAtEpochMs = v1.startedAtEpochMs,
            finishedAtEpochMs = v1.finishedAtEpochMs,
            durationSec = v1.durationSec,
            note = v1.note,
            isDraft = v1.isDraft,
            updatedAtEpochMs = v1.updatedAtEpochMs,
            exercises = v1.exercises,
        )
    }
}

@Serializable
data class BackupExercisePrSnapshot(
    val exerciseUuid: String,
    val maxWeightKg: Double = 0.0,
    val maxWeightSessionUuid: String = "",
    val maxWeightDateEpochMs: Long = 0L,
    val maxVolumeKg: Double = 0.0,
    val maxVolumeSessionUuid: String = "",
    val maxVolumeDateEpochMs: Long = 0L,
    val bestE1rmKg: Double = 0.0,
    val bestE1rmSessionUuid: String = "",
    val bestE1rmDateEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L,
)

@Serializable
data class BackupHiitTemplate(
    val uuid: String,
    val name: String,
    val warmupSec: Int = 30,
    val workSec: Int = 40,
    val restSec: Int = 20,
    val rounds: Int = 8,
    val cycles: Int = 1,
    val roundRestSec: Int = 60,
    val cooldownSec: Int = 30,
    val updatedAtEpochMs: Long = 0L,
)

@Serializable
data class BackupTrainingMemo(
    val uuid: String,
    val title: String,
    val content: String,
    val tags: String = "",
    val isPinned: Boolean = false,
    val createdAtEpochMs: Long = 0L,
    val updatedAtEpochMs: Long = 0L,
)

@Serializable
data class BackupBodyMetric(
    val uuid: String,
    val recordedAtEpochMs: Long,
    val weightKg: Double? = null,
    val targetWeightKg: Double? = null,
    val bodyFatPct: Double? = null,
    val chestCm: Double? = null,
    val waistCm: Double? = null,
    val hipCm: Double? = null,
    val armCm: Double? = null,
    val thighCm: Double? = null,
    val note: String = "",
    val updatedAtEpochMs: Long = recordedAtEpochMs,
)

@Serializable
data class BackupDietEntry(
    val uuid: String,
    val dateEpochDay: Long,
    val mealType: String = "LUNCH",
    val name: String,
    val proteinG: Double = 0.0,
    val carbsG: Double = 0.0,
    val fatG: Double = 0.0,
    val caloriesKcal: Int = 0,
    val note: String = "",
    val updatedAtEpochMs: Long = 0L,
)

@Serializable
data class BackupCustomFood(
    val uuid: String,
    val name: String,
    val servingDesc: String = "1 份",
    val proteinG: Double = 0.0,
    val carbsG: Double = 0.0,
    val fatG: Double = 0.0,
    val caloriesKcal: Int = 0,
    val isFavorite: Boolean = false,
    val updatedAtEpochMs: Long = 0L,
)

@Serializable
data class BackupWaterLog(
    val uuid: String,
    val dateEpochDay: Long,
    val amountMl: Int,
    val loggedAtEpochMs: Long,
    val updatedAtEpochMs: Long = loggedAtEpochMs,
)

@Serializable
data class BackupCarbCycleTemplate(
    val uuid: String,
    val name: String,
    val tier: String = "MEDIUM",
    val proteinG: Double = 0.0,
    val carbsG: Double = 0.0,
    val fatG: Double = 0.0,
    val caloriesKcal: Int = 0,
    val isActive: Boolean = false,
    val updatedAtEpochMs: Long = 0L,
)

@Serializable
data class BackupWorkoutRecord(
    val clientUuid: String,
    val planSlug: String,
    val durationSeconds: Int,
    val completedSets: Int,
    val volumeKg: Double,
    val finishedAtEpochMs: Long,
    val uploadedToCloud: Boolean = false,
    val bodyParts: String = "",
    val isSynced: Boolean = false,
    val planUuid: String? = null,
    val dayIndex: Int? = null,
)

@Serializable
data class BackupPreferencesV2(
    val themeMode: String = ThemeMode.SYSTEM.name,
    val buttonSize: String = ButtonSize.STANDARD.name,
    val bigTextMode: Boolean = false,
    val hideImages: Boolean = false,
    val hideAnimations: Boolean = false,
    val vibrateOnButton: Boolean = true,
    val keepScreenOn: Boolean = true,
    val showVolume: Boolean = true,
    val showPrBadges: Boolean = true,
    val inputColumnOrder: String = InputColumnOrder.KG_REPS.name,
    val prefillMode: String = PrefillMode.GRAY_PLACEHOLDER.name,
    val copySetNotes: Boolean = false,
    val weekStartDay: String = WeekStartDay.MONDAY.name,
    val restTimerMode: String = RestTimerMode.COUNTDOWN.name,
    val restAutoStart: Boolean = true,
    val restAdjustUpdatesDefault: Boolean = false,
    val restVolumeLevel: String = RestVolumeLevel.MEDIUM.name,
    val bodyMetricsEnabled: Boolean = false,
    val dietEnabled: Boolean = false,
    val periodTrackingEnabled: Boolean = false,
    val injuryTags: List<String> = emptyList(),
    val analyticsCardOrder: List<String> = AppPreferences.DEFAULT_ANALYTICS_CARD_ORDER,
    val lastBackupEpochMs: Long = 0L,
    val workoutsSinceBackup: Int = 0,
    val backupReminderDays: Int = 7,
    val backupReminderWorkouts: Int = 5,
) {
    fun toAppPreferences(): AppPreferences = AppPreferences(
        themeMode = ThemeMode.fromNameOrDefault(themeMode),
        buttonSize = ButtonSize.fromNameOrDefault(buttonSize),
        bigTextMode = bigTextMode,
        hideImages = hideImages,
        hideAnimations = hideAnimations,
        vibrateOnButton = vibrateOnButton,
        keepScreenOn = keepScreenOn,
        showVolume = showVolume,
        showPrBadges = showPrBadges,
        inputColumnOrder = InputColumnOrder.fromNameOrDefault(inputColumnOrder),
        prefillMode = PrefillMode.fromNameOrDefault(prefillMode),
        copySetNotes = copySetNotes,
        weekStartDay = WeekStartDay.fromNameOrDefault(weekStartDay),
        restTimerMode = RestTimerMode.fromNameOrDefault(restTimerMode),
        restAutoStart = restAutoStart,
        restAdjustUpdatesDefault = restAdjustUpdatesDefault,
        restVolumeLevel = RestVolumeLevel.fromNameOrDefault(restVolumeLevel),
        bodyMetricsEnabled = bodyMetricsEnabled,
        dietEnabled = dietEnabled,
        periodTrackingEnabled = periodTrackingEnabled,
        injuryTags = injuryTags.mapNotNull { InjuryTag.fromNameOrNull(it) }.toSet(),
        analyticsCardOrder = analyticsCardOrder.ifEmpty { AppPreferences.DEFAULT_ANALYTICS_CARD_ORDER },
        lastBackupEpochMs = lastBackupEpochMs,
        workoutsSinceBackup = workoutsSinceBackup,
        backupReminderDays = backupReminderDays,
        backupReminderWorkouts = backupReminderWorkouts,
    )

    companion object {
        fun fromAppPreferences(prefs: AppPreferences): BackupPreferencesV2 = BackupPreferencesV2(
            themeMode = prefs.themeMode.name,
            buttonSize = prefs.buttonSize.name,
            bigTextMode = prefs.bigTextMode,
            hideImages = prefs.hideImages,
            hideAnimations = prefs.hideAnimations,
            vibrateOnButton = prefs.vibrateOnButton,
            keepScreenOn = prefs.keepScreenOn,
            showVolume = prefs.showVolume,
            showPrBadges = prefs.showPrBadges,
            inputColumnOrder = prefs.inputColumnOrder.name,
            prefillMode = prefs.prefillMode.name,
            copySetNotes = prefs.copySetNotes,
            weekStartDay = prefs.weekStartDay.name,
            restTimerMode = prefs.restTimerMode.name,
            restAutoStart = prefs.restAutoStart,
            restAdjustUpdatesDefault = prefs.restAdjustUpdatesDefault,
            restVolumeLevel = prefs.restVolumeLevel.name,
            bodyMetricsEnabled = prefs.bodyMetricsEnabled,
            dietEnabled = prefs.dietEnabled,
            periodTrackingEnabled = prefs.periodTrackingEnabled,
            injuryTags = prefs.injuryTags.map { it.name }.sorted(),
            analyticsCardOrder = prefs.analyticsCardOrder,
            lastBackupEpochMs = prefs.lastBackupEpochMs,
            workoutsSinceBackup = prefs.workoutsSinceBackup,
            backupReminderDays = prefs.backupReminderDays,
            backupReminderWorkouts = prefs.backupReminderWorkouts,
        )
    }
}

data class BackupV2Preview(
    val sourceSchemaVersion: Int,
    val exportedAt: Long,
    val appVersion: String,
    val sessionCount: Int,
    val setCount: Int,
    val customExerciseCount: Int,
    val overrideCount: Int,
    val supersetCount: Int,
    val templateFolderCount: Int,
    val customPlanCount: Int,
    val periodizationCount: Int,
    val presetPackCount: Int,
    val prSnapshotCount: Int,
    val hiitTemplateCount: Int,
    val memoCount: Int,
    val bodyMetricCount: Int,
    val dietEntryCount: Int,
    val customFoodCount: Int,
    val waterLogCount: Int,
    val carbCycleCount: Int,
)

data class ImportV2Result(
    val sourceSchemaVersion: Int,
    val sessionsAdded: Int,
    val sessionsUpdated: Int,
    val sessionsSkipped: Int,
    val setsImported: Int,
    val customExercisesUpserted: Int,
    val overridesApplied: Int,
    val supersetGroupsUpserted: Int,
    val templateFoldersUpserted: Int,
    val customPlansUpserted: Int,
    val periodizationsUpserted: Int,
    val presetPacksUpserted: Int,
    val prSnapshotsUpserted: Int,
    val hiitTemplatesUpserted: Int,
    val memosUpserted: Int,
    val bodyMetricsUpserted: Int,
    val dietEntriesUpserted: Int,
    val customFoodsUpserted: Int,
    val waterLogsUpserted: Int,
    val carbCycleTemplatesUpserted: Int,
)

// ==================== 细粒度 JSON 片段 DTO ====================

@Serializable
data class ExercisesFragmentV1(
    val format: String = FORMAT_ID,
    val version: Int = 1,
    val exportedAt: Long,
    val customExercises: List<BackupExerciseV2> = emptyList(),
    val exerciseOverrides: List<BackupExerciseOverrideV2> = emptyList(),
) {
    companion object {
        const val FORMAT_ID = "exercises_with_notes"
    }
}

@Serializable
data class TemplatesFragmentV1(
    val format: String = FORMAT_ID,
    val version: Int = 1,
    val exportedAt: Long,
    val templateFolders: List<BackupTemplateFolder> = emptyList(),
    val customPlans: List<BackupPlanV2> = emptyList(),
    val periodizationSchedules: List<BackupPeriodizationSchedule> = emptyList(),
    val exercisePresetPacks: List<BackupExercisePresetPack> = emptyList(),
) {
    companion object {
        const val FORMAT_ID = "templates_and_periodization"
    }
}
