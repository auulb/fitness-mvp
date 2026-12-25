package com.fitness.feature.billing.di

import com.fitness.feature.billing.data.BillingRepository
import com.fitness.feature.billing.data.BillingRepositoryImpl
import com.fitness.feature.billing.data.EntitlementSyncer
import com.fitness.feature.billing.data.EntitlementSyncerImpl
import com.fitness.feature.billing.data.PaymentLauncher
import com.fitness.feature.billing.data.RealPaymentLauncher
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

    /** T06 真实支付拉起器（内部按 payParams 判断沙箱时自动委托 SandboxPaymentLauncher）。 */
    @Binds
    @Singleton
    abstract fun bindPaymentLauncher(impl: RealPaymentLauncher): PaymentLauncher

    @Binds
    @Singleton
    abstract fun bindEntitlementSyncer(impl: EntitlementSyncerImpl): EntitlementSyncer
}
