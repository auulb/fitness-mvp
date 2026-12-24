package com.fitness.core.database.di

import android.content.Context
import androidx.room.Room
import com.fitness.core.database.FitnessDatabase
import com.fitness.core.database.dao.ExerciseDao
import com.fitness.core.database.dao.WorkoutRecordDao
import com.fitness.core.database.seed.ExerciseSeedCallback
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun provideFitnessDatabase(@ApplicationContext context: Context): FitnessDatabase =
        Room.databaseBuilder(context, FitnessDatabase::class.java, "fitness.db")
            .addCallback(ExerciseSeedCallback(context))
            .fallbackToDestructiveMigration()
            .build()

    @Provides
    fun provideWorkoutRecordDao(database: FitnessDatabase): WorkoutRecordDao =
        database.workoutRecordDao()

    @Provides
    fun provideExerciseDao(database: FitnessDatabase): ExerciseDao = database.exerciseDao()
}
