package com.fitness.feature.workout.di

import com.fitness.feature.workout.timer.ElapsedClock
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object WorkoutModule {
    @Provides
    @Singleton
    fun provideElapsedClock(): ElapsedClock = ElapsedClock.systemDefault()
}
