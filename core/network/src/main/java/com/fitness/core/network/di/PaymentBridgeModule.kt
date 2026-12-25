package com.fitness.core.network.di

import com.fitness.core.network.payment.AlipaySdkGateway
import com.fitness.core.network.payment.DefaultAlipaySdkGateway
import com.fitness.core.network.payment.DefaultWechatPayGateway
import com.fitness.core.network.payment.WechatPayCallbackBus
import com.fitness.core.network.payment.WechatPayGateway
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class PaymentBridgeModule {

    @Binds
    @Singleton
    abstract fun bindWechatPayGateway(impl: DefaultWechatPayGateway): WechatPayGateway

    @Binds
    @Singleton
    abstract fun bindAlipaySdkGateway(impl: DefaultAlipaySdkGateway): AlipaySdkGateway

    companion object {
        @Provides
        @Singleton
        @JvmStatic
        fun provideWechatPayCallbackBus(): WechatPayCallbackBus = WechatPayCallbackBus.shared
    }
}
