package com.fitness.core.database.di

import com.fitness.core.database.entitlement.EntitlementProvider
import com.fitness.core.database.entitlement.PreviewEntitlementProvider
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * 默认权益绑定（本地预览 FREE）。
 * T05 接入真实订阅权益源时：将下方绑定替换为 BillingEntitlementProvider（或移除本模块后在 :feature:billing 绑定）。
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class EntitlementModule {
    @Binds
    @Singleton
    abstract fun bindEntitlementProvider(impl: PreviewEntitlementProvider): EntitlementProvider
}
