package com.fitness.app.privacy

import android.content.Context
import com.fitness.core.ui.privacy.PrivacyConsentGate
import com.fitness.core.ui.privacy.PrivacyConsentStore
import com.fitness.core.ui.privacy.SdkInitializer
import com.fitness.core.ui.privacy.SharedPreferencesPrivacyConsentStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object PrivacyModule {

    @Provides
    @Singleton
    fun providePrivacyConsentStore(@ApplicationContext context: Context): PrivacyConsentStore =
        SharedPreferencesPrivacyConsentStore(context)

    @Provides
    @Singleton
    fun provideSdkInitializer(@ApplicationContext context: Context): SdkInitializer =
        ThirdPartySdkInitializer(context)

    @Provides
    @Singleton
    fun providePrivacyConsentGate(
        store: PrivacyConsentStore,
        sdkInitializer: SdkInitializer,
    ): PrivacyConsentGate = PrivacyConsentGate(store, sdkInitializer)
}
