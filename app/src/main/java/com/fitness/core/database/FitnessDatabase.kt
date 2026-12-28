package com.fitness.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import com.fitness.core.database.dao.BodyMetricDao
import com.fitness.core.database.dao.DietDao
import com.fitness.core.database.dao.ExerciseDao
import com.fitness.core.database.dao.ExercisePrDao
import com.fitness.core.database.dao.PeriodizationDao
import com.fitness.core.database.dao.PlanDao
import com.fitness.core.database.dao.SessionDraftDao
import com.fitness.core.database.dao.SupersetDao
import com.fitness.core.database.dao.ToolDao
import com.fitness.core.database.dao.TrialUsageDao
import com.fitness.core.database.dao.WorkoutRecordDao
import com.fitness.core.database.dao.WorkoutSessionDao
import com.fitness.core.database.entity.BodyMetricEntity
import com.fitness.core.database.entity.CarbCycleTemplateEntity
import com.fitness.core.database.entity.CustomFoodEntity
import com.fitness.core.database.entity.DietEntryEntity
import com.fitness.core.database.entity.ExerciseEntity
import com.fitness.core.database.entity.ExercisePrSnapshotEntity
import com.fitness.core.database.entity.ExercisePresetPackEntity
import com.fitness.core.database.entity.HiitTemplateEntity
import com.fitness.core.database.entity.PeriodizationScheduleEntity
import com.fitness.core.database.entity.SessionDraftEntity
import com.fitness.core.database.entity.SupersetGroupEntity
import com.fitness.core.database.entity.SupersetGroupItemEntity
import com.fitness.core.database.entity.TemplateFolderEntity
import com.fitness.core.database.entity.TrainingMemoEntity
import com.fitness.core.database.entity.TrainingPlanEntity
import com.fitness.core.database.entity.TrialUsageEntity
import com.fitness.core.database.entity.WaterLogEntity
import com.fitness.core.database.entity.WorkoutExerciseEntity
import com.fitness.core.database.entity.WorkoutRecordEntity
import com.fitness.core.database.entity.WorkoutSessionEntity
import com.fitness.core.database.entity.WorkoutSetEntity

/** Room 唯一本地数据库入口（v0.04a / schema v5：全量表模型统一收敛）。 */
@Database(
    entities = [
        // 既有 v1–v4 表
        WorkoutRecordEntity::class,
        ExerciseEntity::class,
        TrainingPlanEntity::class,
        TrialUsageEntity::class,
        SessionDraftEntity::class,
        WorkoutSessionEntity::class,
        WorkoutExerciseEntity::class,
        WorkoutSetEntity::class,
        // v0.04a (v5) 新增表
        SupersetGroupEntity::class,
        SupersetGroupItemEntity::class,
        TemplateFolderEntity::class,
        PeriodizationScheduleEntity::class,
        ExercisePresetPackEntity::class,
        ExercisePrSnapshotEntity::class,
        HiitTemplateEntity::class,
        TrainingMemoEntity::class,
        BodyMetricEntity::class,
        DietEntryEntity::class,
        CustomFoodEntity::class,
        WaterLogEntity::class,
        CarbCycleTemplateEntity::class,
    ],
    version = 5,
    exportSchema = true,
)
abstract class FitnessDatabase : RoomDatabase() {
    abstract fun workoutRecordDao(): WorkoutRecordDao
    abstract fun exerciseDao(): ExerciseDao
    abstract fun planDao(): PlanDao
    abstract fun trialUsageDao(): TrialUsageDao
    abstract fun sessionDraftDao(): SessionDraftDao
    abstract fun workoutSessionDao(): WorkoutSessionDao
    abstract fun supersetDao(): SupersetDao
    abstract fun periodizationDao(): PeriodizationDao
    abstract fun exercisePrDao(): ExercisePrDao
    abstract fun toolDao(): ToolDao
    abstract fun bodyMetricDao(): BodyMetricDao
    abstract fun dietDao(): DietDao
}
