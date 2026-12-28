package com.fitness.core.database.di

import android.content.Context
import androidx.room.Room
import com.fitness.core.database.FitnessDatabase
import com.fitness.core.database.MIGRATION_1_2
import com.fitness.core.database.MIGRATION_2_3
import com.fitness.core.database.MIGRATION_3_4
import com.fitness.core.database.dao.ExerciseDao
import com.fitness.core.database.dao.PlanDao
import com.fitness.core.database.dao.SessionDraftDao
import com.fitness.core.database.dao.TrialUsageDao
import com.fitness.core.database.dao.WorkoutRecordDao
import com.fitness.core.database.dao.WorkoutSessionDao
import com.fitness.core.database.seed.ExerciseSeedCallback
import com.fitness.core.database.seed.PlanSeedCallback
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.time.Clock
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun provideFitnessDatabase(@ApplicationContext context: Context): FitnessDatabase =
        Room.databaseBuilder(context, FitnessDatabase::class.java, "fitness.db")
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
            .addCallback(ExerciseSeedCallback(context))
            .addCallback(PlanSeedCallback(context))
            .build()

    @Provides
    @Singleton
    fun provideClock(): Clock = Clock.systemDefaultZone()

    @Provides
    fun provideWorkoutRecordDao(database: FitnessDatabase): WorkoutRecordDao =
        database.workoutRecordDao()

    @Provides
    fun provideExerciseDao(database: FitnessDatabase): ExerciseDao = database.exerciseDao()

    @Provides
    fun providePlanDao(database: FitnessDatabase): PlanDao = database.planDao()

    @Provides
    fun provideTrialUsageDao(database: FitnessDatabase): TrialUsageDao = database.trialUsageDao()

    @Provides
    fun provideSessionDraftDao(database: FitnessDatabase): SessionDraftDao = database.sessionDraftDao()

    @Provides
    fun provideWorkoutSessionDao(database: FitnessDatabase): WorkoutSessionDao = database.workoutSessionDao()
}
