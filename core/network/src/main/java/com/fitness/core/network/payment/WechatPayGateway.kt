package com.fitness.core.network.payment

import android.content.Context
import com.tencent.mm.opensdk.modelpay.PayReq
import com.tencent.mm.opensdk.openapi.IWXAPI
import com.tencent.mm.opensdk.openapi.WXAPIFactory
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

data class WechatPayParams(
    val appId: String,
    val partnerId: String,
    val prepayId: String,
    val packageValue: String = "Sign=WXPay",
    val nonceStr: String,
    val timeStamp: String,
    val sign: String,
)

/** 微信支付客户端 SDK 桥：仅负责把后端二次签名参数交给微信并发起拉起请求。 */
interface WechatPayGateway {
    fun isWechatInstalled(): Boolean
    /** @return sendReq 是否成功发起（false 通常表示微信未安装或 SDK 调起失败） */
    fun launchPay(params: WechatPayParams): Boolean
}

@Singleton
class DefaultWechatPayGateway @Inject constructor(
    @ApplicationContext private val context: Context,
) : WechatPayGateway {
    /** 懒初始化：统一走 WechatOpenSdkFactory 共享实例，绝不在 Application.onCreate 创建。 */
    private fun obtainApi(appId: String? = null): IWXAPI =
        com.fitness.core.network.auth.WechatOpenSdkFactory.obtain(context.applicationContext, appId)

    override fun isWechatInstalled(): Boolean = try {
        obtainApi().isWXAppInstalled
    } catch (_: Throwable) {
        false
    }

    override fun launchPay(params: WechatPayParams): Boolean {
        val api = obtainApi(params.appId)
        val req = PayReq().apply {
            appId = params.appId
            partnerId = params.partnerId
            prepayId = params.prepayId
            packageValue = params.packageValue
            nonceStr = params.nonceStr
            timeStamp = params.timeStamp
            sign = params.sign
        }
        return api.sendReq(req)
    }
}
