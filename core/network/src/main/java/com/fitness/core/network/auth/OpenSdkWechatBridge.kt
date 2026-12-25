package com.fitness.core.network.auth

import android.content.Context
import com.fitness.core.network.BuildConfig
import com.tencent.mm.opensdk.modelmsg.SendAuth
import com.tencent.mm.opensdk.openapi.IWXAPI
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 微信 OpenSDK 真实授权登录桥：懒获取 IWXAPI（首次由登录界面在用户同意隐私政策后调用）。
 */
@Singleton
class OpenSdkWechatBridge @Inject constructor(
    @ApplicationContext private val context: Context,
) : WechatBridge {

    internal var apiOverride: IWXAPI? = null
    internal var appIdOverride: String? = null
    internal var callbackBus: WechatAuthCallbackBus = WechatAuthCallbackBus.shared
    var authTimeoutMs: Long = 120_000L

    private fun resolveAppId(): String? =
        appIdOverride ?: BuildConfig.WECHAT_APP_ID.takeIf { it.isNotBlank() }

    private fun api(): IWXAPI =
        apiOverride ?: WechatOpenSdkFactory.obtain(context.applicationContext, resolveAppId())

    override fun isWechatInstalled(): Boolean = try {
        api().isWXAppInstalled
    } catch (_: Throwable) {
        false
    }

    override suspend fun requestAuthCode(): String {
        val wxApi = api()
        if (!wxApi.isWXAppInstalled) {
            throw IllegalStateException("未安装微信客户端，请使用手机号验证码登录")
        }
        resolveAppId()?.let { appId -> runCatching { wxApi.registerApp(appId) } }

        // 发起前清理总线残留事件，防上一笔回调串单
        callbackBus.clear()

        val req = SendAuth.Req().apply {
            scope = "snsapi_userinfo"
            state = UUID.randomUUID().toString()
        }
        val sent = withContext(Dispatchers.Main) { wxApi.sendReq(req) }
        if (!sent) {
            throw IllegalStateException("未能拉起微信授权，请确认微信可用后重试")
        }

        val resp = callbackBus.awaitResp(authTimeoutMs)
            ?: throw IllegalStateException("微信授权超时，请重试或使用手机号登录")

        return when (resp.errCode) {
            0 -> resp.code?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("微信授权未返回有效 code，请重试")
            -2 -> throw IllegalStateException("已取消微信授权")
            -4 -> throw IllegalStateException("微信授权被拒绝，请使用手机号登录")
            else -> throw IllegalStateException("微信授权失败（错误码 ${resp.errCode}），请稍后重试")
        }
    }
}
