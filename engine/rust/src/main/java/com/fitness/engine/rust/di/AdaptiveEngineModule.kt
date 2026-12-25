package com.fitness.engine.rust.di

import com.fitness.core.engine.AdaptiveEngine
import com.fitness.core.engine.AdaptiveEngineProvider
import com.fitness.engine.rust.RustAdaptiveEngine
import dagger.Lazy
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AdaptiveEngineModule {

    @Provides
    @Singleton
    fun provideAdaptiveEngineProvider(
        rustEngineLazy: Lazy<RustAdaptiveEngine>,
    ): AdaptiveEngineProvider = AdaptiveEngineProvider(
        rustEngineProvider = { rustEngineLazy.get() },
    )

    @Provides
    @Singleton
    fun provideAdaptiveEngine(provider: AdaptiveEngineProvider): AdaptiveEngine = provider.currentEngine()
}
