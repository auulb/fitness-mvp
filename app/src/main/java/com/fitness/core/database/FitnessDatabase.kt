package com.fitness.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import com.fitness.core.database.dao.ExerciseDao
import com.fitness.core.database.dao.PlanDao
import com.fitness.core.database.dao.SessionDraftDao
import com.fitness.core.database.dao.TrialUsageDao
import com.fitness.core.database.dao.WorkoutRecordDao
import com.fitness.core.database.dao.WorkoutSessionDao
import com.fitness.core.database.entity.ExerciseEntity
import com.fitness.core.database.entity.SessionDraftEntity
import com.fitness.core.database.entity.TrainingPlanEntity
import com.fitness.core.database.entity.TrialUsageEntity
import com.fitness.core.database.entity.WorkoutExerciseEntity
import com.fitness.core.database.entity.WorkoutRecordEntity
import com.fitness.core.database.entity.WorkoutSessionEntity
import com.fitness.core.database.entity.WorkoutSetEntity

/** Room 唯一本地数据库入口（v0.04：含规范化逐组日志 5 核心表）。 */
@Database(
    entities = [
        WorkoutRecordEntity::class,
        ExerciseEntity::class,
        TrainingPlanEntity::class,
        TrialUsageEntity::class,
        SessionDraftEntity::class,
        WorkoutSessionEntity::class,
        WorkoutExerciseEntity::class,
        WorkoutSetEntity::class,
    ],
    version = 4,
    exportSchema = true,
)
abstract class FitnessDatabase : RoomDatabase() {
    abstract fun workoutRecordDao(): WorkoutRecordDao
    abstract fun exerciseDao(): ExerciseDao
    abstract fun planDao(): PlanDao
    abstract fun trialUsageDao(): TrialUsageDao
    abstract fun sessionDraftDao(): SessionDraftDao
    abstract fun workoutSessionDao(): WorkoutSessionDao
}
