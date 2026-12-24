package com.fitness.feature.billing.di

import com.fitness.feature.billing.data.BillingRepository
import com.fitness.feature.billing.data.BillingRepositoryImpl
import com.fitness.feature.billing.data.EntitlementSyncer
import com.fitness.feature.billing.data.EntitlementSyncerImpl
import com.fitness.feature.billing.data.PaymentLauncher
import com.fitness.feature.billing.data.SandboxPaymentLauncher
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class BillingRepositoryModule {
    @Binds
    @Singleton
    abstract fun bindBillingRepository(impl: BillingRepositoryImpl): BillingRepository

    /** T06 接入真实微信/支付宝 SDK 时：将此处绑定替换为真实 PaymentLauncher（或按 BuildConfig 选择实现）。 */
    @Binds
    @Singleton
    abstract fun bindPaymentLauncher(impl: SandboxPaymentLauncher): PaymentLauncher

    @Binds
    @Singleton
    abstract fun bindEntitlementSyncer(impl: EntitlementSyncerImpl): EntitlementSyncer
}
