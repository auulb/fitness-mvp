package com.fitness.core.database.di

import com.fitness.core.database.entitlement.EntitlementCache
import com.fitness.core.database.entitlement.EntitlementProvider
import com.fitness.core.database.entitlement.SharedPreferencesEntitlementCache
import com.fitness.core.database.entitlement.Tier
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * 纯本地离线版权益源：所有计划、动作、自适应引擎与统计功能均永久免费本地开放，
 * 零登录、零订阅墙、零联网校验。
 */
@Singleton
class LocalFullAccessEntitlementProvider @Inject constructor() : EntitlementProvider {
    override suspend fun currentTier(): Tier = Tier.MAX
    override fun observeTier(): Flow<Tier> = flowOf(Tier.MAX)
}

@Module
@InstallIn(SingletonComponent::class)
abstract class EntitlementModule {
    @Binds
    @Singleton
    abstract fun bindEntitlementProvider(impl: LocalFullAccessEntitlementProvider): EntitlementProvider

    @Binds
    @Singleton
    abstract fun bindEntitlementCache(impl: SharedPreferencesEntitlementCache): EntitlementCache
}
