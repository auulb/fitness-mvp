package com.fitness.core.network.di

import com.fitness.core.network.auth.OpenSdkWechatBridge
import com.fitness.core.network.auth.WechatBridge
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class AuthBridgeModule {
    @Binds
    @Singleton
    abstract fun bindWechatBridge(impl: OpenSdkWechatBridge): WechatBridge
}
