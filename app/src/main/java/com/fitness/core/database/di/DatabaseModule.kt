package com.fitness.core.database.di

import android.content.Context
import com.fitness.core.database.DatabaseHolder
import com.fitness.core.database.FitnessDatabase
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
    fun provideDatabaseHolder(@ApplicationContext context: Context): DatabaseHolder =
        DatabaseHolder(context)

    @Provides
    fun provideFitnessDatabase(holder: DatabaseHolder): FitnessDatabase = holder.get()

    @Provides
    @Singleton
    fun provideClock(): Clock = Clock.systemDefaultZone()

    @Provides
    fun provideWorkoutRecordDao(holder: DatabaseHolder): WorkoutRecordDao =
        holder.get().workoutRecordDao()

    @Provides
    fun provideExerciseDao(holder: DatabaseHolder): ExerciseDao = holder.get().exerciseDao()

    @Provides
    fun providePlanDao(holder: DatabaseHolder): PlanDao = holder.get().planDao()

    @Provides
    fun provideTrialUsageDao(holder: DatabaseHolder): TrialUsageDao = holder.get().trialUsageDao()

    @Provides
    fun provideSessionDraftDao(holder: DatabaseHolder): SessionDraftDao = holder.get().sessionDraftDao()

    @Provides
    fun provideWorkoutSessionDao(holder: DatabaseHolder): WorkoutSessionDao = holder.get().workoutSessionDao()

    @Provides
    fun provideSupersetDao(holder: DatabaseHolder): SupersetDao = holder.get().supersetDao()

    @Provides
    fun providePeriodizationDao(holder: DatabaseHolder): PeriodizationDao = holder.get().periodizationDao()

    @Provides
    fun provideExercisePrDao(holder: DatabaseHolder): ExercisePrDao = holder.get().exercisePrDao()

    @Provides
    fun provideToolDao(holder: DatabaseHolder): ToolDao = holder.get().toolDao()

    @Provides
    fun provideBodyMetricDao(holder: DatabaseHolder): BodyMetricDao = holder.get().bodyMetricDao()

    @Provides
    fun provideDietDao(holder: DatabaseHolder): DietDao = holder.get().dietDao()
}
