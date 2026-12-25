package com.fitness.mvp.wxapi

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import com.fitness.core.network.payment.WechatPayCallbackBus
import com.fitness.core.network.payment.dispatchWechatPayResp
import com.tencent.mm.opensdk.modelbase.BaseReq
import com.tencent.mm.opensdk.modelbase.BaseResp
import com.tencent.mm.opensdk.openapi.IWXAPI
import com.tencent.mm.opensdk.openapi.IWXAPIEventHandler
import com.fitness.core.network.auth.WechatOpenSdkFactory

/**
 * 微信 App 支付回调入口 Activity。
 * 微信 SDK 要求路径必须为 \${applicationId}.wxapi.WXPayEntryActivity（applicationId = com.fitness.mvp）。
 * 红线：只把 PayResp.errCode 投递到 WechatPayCallbackBus 并 finish()，绝不修改本地会员档位。
 */
class WXPayEntryActivity : Activity(), IWXAPIEventHandler {

    private val api: IWXAPI by lazy(LazyThreadSafetyMode.NONE) {
        WechatOpenSdkFactory.obtain(applicationContext)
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
        if (!handled) {
            finish()
        }
    }

    override fun onReq(req: BaseReq?) {
        // App 支付无需处理微信发来的请求回调
    }

    override fun onResp(resp: BaseResp?) {
        dispatchWechatPayResp(resp, WechatPayCallbackBus.shared)
        finish()
    }
}
