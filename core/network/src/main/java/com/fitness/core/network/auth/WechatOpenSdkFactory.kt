package com.fitness.core.network.auth

import android.content.Context
import com.tencent.mm.opensdk.openapi.IWXAPI
import com.tencent.mm.opensdk.openapi.WXAPIFactory

/** 微信 OpenSDK IWXAPI 共享实例工厂：WXPayEntryActivity / WXEntryActivity / 登录 / 支付统一复用。 */
object WechatOpenSdkFactory {
    @Volatile
    private var instance: IWXAPI? = null

    @Volatile
    private var registeredAppId: String? = null

    fun obtain(context: Context, appId: String? = null): IWXAPI {
        val existing = instance
        if (existing != null) {
            if (!appId.isNullOrBlank() && registeredAppId != appId) {
                existing.registerApp(appId)
                registeredAppId = appId
            }
            return existing
        }
        return synchronized(this) {
            val current = instance
            if (current != null) {
                if (!appId.isNullOrBlank() && registeredAppId != appId) {
                    current.registerApp(appId)
                    registeredAppId = appId
                }
                current
            } else {
                val created = WXAPIFactory.createWXAPI(context.applicationContext, appId, false)
                if (!appId.isNullOrBlank()) {
                    created.registerApp(appId)
                    registeredAppId = appId
                }
                instance = created
                created
            }
        }
    }
}
