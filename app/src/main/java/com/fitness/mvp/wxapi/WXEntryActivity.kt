package com.fitness.mvp.wxapi

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import com.fitness.core.network.BuildConfig
import com.fitness.core.network.auth.WechatAuthCallbackBus
import com.fitness.core.network.auth.WechatOpenSdkFactory
import com.fitness.core.network.auth.dispatchWechatAuthResp
import com.tencent.mm.opensdk.modelbase.BaseReq
import com.tencent.mm.opensdk.modelbase.BaseResp
import com.tencent.mm.opensdk.openapi.IWXAPI
import com.tencent.mm.opensdk.openapi.IWXAPIEventHandler

/**
 * 微信授权登录回调入口 Activity。
 * 路径固定为 ${applicationId}.wxapi.WXEntryActivity（applicationId = com.fitness.mvp）。
 * 只处理 SendAuth.Resp 投递到 WechatAuthCallbackBus 并 finish()，不处理 PayResp。
 */
class WXEntryActivity : Activity(), IWXAPIEventHandler {

    private val api: IWXAPI by lazy(LazyThreadSafetyMode.NONE) {
        WechatOpenSdkFactory.obtain(
            applicationContext,
            BuildConfig.WECHAT_APP_ID.takeIf { it.isNotBlank() },
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIntentSafely(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntentSafely(intent)
    }

    private fun handleIntentSafely(intent: Intent?) {
        val handled = try {
            intent != null && api.handleIntent(intent, this)
        } catch (_: Throwable) {
            false
        }
        if (!handled) finish()
    }

    override fun onReq(req: BaseReq?) {
        // 客户端授权登录无需处理微信发来的请求
    }

    override fun onResp(resp: BaseResp?) {
        dispatchWechatAuthResp(resp, WechatAuthCallbackBus.shared)
        finish()
    }
}
