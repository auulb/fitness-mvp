package com.fitness.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import com.fitness.core.database.dao.ExerciseDao
import com.fitness.core.database.dao.WorkoutRecordDao
import com.fitness.core.database.entity.ExerciseEntity
import com.fitness.core.database.entity.WorkoutRecordEntity

/** Room 唯一本地数据库入口（ADR-0002：Room 为本地数据库与 Migration 单一所有者）。 */
@Database(
    entities = [WorkoutRecordEntity::class, ExerciseEntity::class],
    version = 2,
    exportSchema = true,
)
abstract class FitnessDatabase : RoomDatabase() {
    abstract fun workoutRecordDao(): WorkoutRecordDao
    abstract fun exerciseDao(): ExerciseDao
}
