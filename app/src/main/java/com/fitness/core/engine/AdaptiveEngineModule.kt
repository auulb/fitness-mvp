package com.fitness.core.engine

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * 纯 Kotlin 自适应计划引擎绑定（已移除 Rust/UniFFI：实测 Kotlin 端到端快 11.4x 且零 .so 体积增量）。
 */
@Module
@InstallIn(SingletonComponent::class)
object AdaptiveEngineModule {
    @Provides
    @Singleton
    fun provideAdaptiveEngine(): AdaptiveEngine = KotlinAdaptiveEngine()
}
