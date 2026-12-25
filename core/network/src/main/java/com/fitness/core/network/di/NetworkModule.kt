package com.fitness.core.network.di

import com.fitness.core.network.BuildConfig
import com.fitness.core.network.api.AuthApi
import com.fitness.core.network.api.BillingApi
import com.fitness.core.network.api.EnterpriseApi
import com.fitness.core.network.api.WorkoutSyncApi
import com.fitness.core.network.auth.AuthInterceptor
import com.fitness.core.network.auth.TokenStore
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit
import javax.inject.Singleton
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {
    @Provides
    @Singleton
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    @Provides
    @Singleton
    fun provideOkHttpClient(tokenStore: TokenStore): OkHttpClient =
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .addInterceptor(AuthInterceptor(tokenStore))
            .readTimeout(15, TimeUnit.SECONDS)
            .addInterceptor(
                HttpLoggingInterceptor().apply {
                    level = if (BuildConfig.DEBUG) {
                        HttpLoggingInterceptor.Level.BASIC
                    } else {
                        HttpLoggingInterceptor.Level.NONE
                    }
                },
            )
            .build()

    @Provides
    @Singleton
    fun provideRetrofit(json: Json, okHttpClient: OkHttpClient): Retrofit =
        Retrofit.Builder()
            .baseUrl(BuildConfig.API_BASE_URL.trimEnd('/') + "/")
            .client(okHttpClient)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()

    @Provides
    @Singleton
    fun provideBillingApi(retrofit: Retrofit): BillingApi =
        retrofit.create(BillingApi::class.java)

    @Provides
    @Singleton
    fun provideEnterpriseApi(retrofit: Retrofit): EnterpriseApi =
        retrofit.create(EnterpriseApi::class.java)

    @Provides
    @Singleton
    fun provideAuthApi(retrofit: Retrofit): AuthApi =
        retrofit.create(AuthApi::class.java)

    @Provides
    @Singleton
    fun provideWorkoutSyncApi(retrofit: Retrofit): WorkoutSyncApi =
        retrofit.create(WorkoutSyncApi::class.java)

    @Provides
    @Singleton
    fun provideOrderApi(retrofit: Retrofit): com.fitness.core.network.api.OrderApi =
        retrofit.create(com.fitness.core.network.api.OrderApi::class.java)

    @Provides
    @Singleton
    fun provideEntitlementApi(retrofit: Retrofit): com.fitness.core.network.api.EntitlementApi =
        retrofit.create(com.fitness.core.network.api.EntitlementApi::class.java)

    @Provides
    @Singleton
    fun provideSandboxPayApi(retrofit: Retrofit): com.fitness.core.network.api.SandboxPayApi =
        retrofit.create(com.fitness.core.network.api.SandboxPayApi::class.java)

    @Provides
    @Singleton
    fun provideAccountApi(retrofit: Retrofit): com.fitness.core.network.api.AccountApi =
        retrofit.create(com.fitness.core.network.api.AccountApi::class.java)
}
