package com.fitness.feature.billing.data

import com.fitness.core.network.payment.AlipaySdkGateway
import com.fitness.core.network.payment.WechatPayCallbackBus
import com.fitness.core.network.payment.WechatPayGateway
import com.fitness.core.network.payment.WechatPayParams
import com.fitness.core.network.dto.CreateOrderResponse
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/**
 * T06 真实支付拉起器（沙箱订单自动委托 SandboxPaymentLauncher）。
 * 红线：本类绝不持有或写入 EntitlementCache / 本地会员档位；
 * 微信 errCode（0/-1/-2）与支付宝 resultStatus（9000/6001）都只代表客户端流程返回，
 * 统一返回 PaymentLaunchResult.Launched 交由 PaywallViewModel 轮询 + 服务端 /sync 确认到账。
 */
@Singleton
class RealPaymentLauncher @Inject constructor(
    private val sandboxLauncher: SandboxPaymentLauncher,
    private val wechatGateway: WechatPayGateway,
    private val alipayGateway: AlipaySdkGateway,
    private val wechatCallbackBus: WechatPayCallbackBus,
) : PaymentLauncher {

    /** 等待微信客户端回调最长时长（默认 2 分钟），测试可调短。 */
    var wechatCallbackTimeoutMs: Long = 120_000L

    override suspend fun launch(order: CreateOrderResponse): PaymentLaunchResult {
        val payParams = order.payParams
        val isSandboxOrder = payParams.bool("sandbox") == true ||
            (order.sandboxEnabled && payParams.str("prepayId") == null && payParams.str("orderString") == null)
        if (isSandboxOrder) {
            return sandboxLauncher.launch(order)
        }

        val channel = order.channel.uppercase().ifBlank {
            if (payParams.str("orderString") != null) "ALIPAY" else "WECHAT"
        }
        return when (channel) {
            "WECHAT" -> launchWechat(payParams)
            "ALIPAY" -> launchAlipay(payParams)
            else -> PaymentLaunchResult.Failed("不支持的支付渠道")
        }
    }

    private suspend fun launchWechat(payParams: JsonObject?): PaymentLaunchResult {
        val appId = payParams.str("appId")?.takeIf { it.isNotBlank() }
            ?: return PaymentLaunchResult.Failed("微信支付参数缺失，请稍后重试")
        val partnerId = payParams.str("partnerId")?.takeIf { it.isNotBlank() }
            ?: return PaymentLaunchResult.Failed("微信支付参数缺失，请稍后重试")
        val prepayId = payParams.str("prepayId")?.takeIf { it.isNotBlank() }
            ?: return PaymentLaunchResult.Failed("微信支付参数缺失，请稍后重试")
        val nonceStr = payParams.str("nonceStr")?.takeIf { it.isNotBlank() }
            ?: return PaymentLaunchResult.Failed("微信支付参数缺失，请稍后重试")
        val timeStamp = payParams.str("timeStamp")?.takeIf { it.isNotBlank() }
            ?: return PaymentLaunchResult.Failed("微信支付参数缺失，请稍后重试")
        val sign = payParams.str("sign")?.takeIf { it.isNotBlank() }
            ?: return PaymentLaunchResult.Failed("微信支付参数缺失，请稍后重试")

        val params = WechatPayParams(
            appId = appId,
            partnerId = partnerId,
            prepayId = prepayId,
            packageValue = payParams.str("packageValue")?.takeIf { it.isNotBlank() } ?: "Sign=WXPay",
            nonceStr = nonceStr,
            timeStamp = timeStamp,
            sign = sign,
        )

        val sent = try {
            withContext(Dispatchers.Main) { wechatGateway.launchPay(params) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            return PaymentLaunchResult.Failed(e.message ?: "无法拉起微信支付")
        }
        if (!sent) {
            return PaymentLaunchResult.Failed("未能拉起微信支付，请确认手机已安装微信客户端")
        }

        // 等待回调（0/-1/-2 或超时都统一交回 ViewModel 走轮询 + /sync 确认，绝不本地改 tier）
        wechatCallbackBus.awaitErrCode(wechatCallbackTimeoutMs)
        return PaymentLaunchResult.Launched
    }

    private suspend fun launchAlipay(payParams: JsonObject?): PaymentLaunchResult {
        val orderString = payParams.str("orderString")?.takeIf { it.isNotBlank() }
            ?: return PaymentLaunchResult.Failed("支付宝支付参数缺失，请稍后重试")
        return try {
            withContext(Dispatchers.IO) { alipayGateway.payV2(orderString) }
            PaymentLaunchResult.Launched
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            PaymentLaunchResult.Failed(e.message ?: "无法拉起支付宝支付")
        }
    }

    private fun JsonObject?.str(key: String): String? = (this?.get(key) as? JsonPrimitive)?.content

    private fun JsonObject?.bool(key: String): Boolean? =
        (this?.get(key) as? JsonPrimitive)?.booleanOrNull
}
