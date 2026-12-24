package com.fitness.app.privacy

import android.content.Context
import com.fitness.core.ui.privacy.SdkInitializer
import com.tencent.mm.opensdk.openapi.WXAPIFactory

/**
 * 第三方 SDK 初始化实现：仅在 [com.fitness.core.ui.privacy.PrivacyConsentGate] 判定已同意后调用。
 * - 微信 OpenSDK：预创建 IWXAPI 实例（不带 appId 预注册，实际登录/支付时再按参数 registerApp）。
 * - 支付宝 SDK：PayTask 依赖前台 Activity，继续保持支付动作时懒初始化。
 * - JNA / Rust：纯本地计算库，UniFFI 首次调用才加载 .so，不收集任何数据。
 * - MVP 未集成第三方统计/推送 SDK。
 */
class ThirdPartySdkInitializer(
    private val context: Context,
) : SdkInitializer {
    override fun initialize() {
        runCatching {
            WXAPIFactory.createWXAPI(context.applicationContext, null, false)
        }
    }
}
