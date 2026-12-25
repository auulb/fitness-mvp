package com.fitness.core.database.di

import com.fitness.core.database.entitlement.CachedEntitlementProvider
import com.fitness.core.database.entitlement.EntitlementCache
import com.fitness.core.database.entitlement.EntitlementProvider
import com.fitness.core.database.entitlement.SharedPreferencesEntitlementCache
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * 默认权益绑定：真实后端权益的本地缓存（CachedEntitlementProvider，由 EntitlementSyncer 刷新写入）。
 * T02 的 PreviewEntitlementProvider 类仍保留，供本地预览与测试直接实例化使用。
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class EntitlementModule {
    @Binds
    @Singleton
    abstract fun bindEntitlementProvider(impl: CachedEntitlementProvider): EntitlementProvider

    @Binds
    @Singleton
    abstract fun bindEntitlementCache(impl: SharedPreferencesEntitlementCache): EntitlementCache
}
