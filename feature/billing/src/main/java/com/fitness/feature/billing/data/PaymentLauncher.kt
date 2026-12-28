package com.fitness.feature.billing.data

import com.fitness.core.network.api.SandboxPayApi
import com.fitness.core.network.dto.CreateOrderResponse
import com.fitness.core.network.dto.SandboxCallbackRequest
import com.fitness.core.network.dto.SandboxMarkPaidRequest
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 客户端支付拉起抽象（T05 沙箱实现，T06 实现真实微信/支付宝 SDK launcher 并替换 Hilt 绑定）。
 * 注意：返回 Launched 仅代表客户端侧调起/模拟动作完成，绝不作为发货依据；发货由后端回调或查单确认。
 */
interface PaymentLauncher {
    suspend fun launch(order: CreateOrderResponse): PaymentLaunchResult
}

sealed interface PaymentLaunchResult {
    data object Launched : PaymentLaunchResult
    data class Cancelled(val message: String) : PaymentLaunchResult
    data class Failed(val message: String) : PaymentLaunchResult
}

/**
 * 沙箱支付拉起器：
 * 1. 调 /api/v1/sandbox/mark-paid 模拟「用户在渠道完成扣款」（不动后端 orders 状态）；
 * 2. 默认不立即发 /callbacks/sandbox，由调用方轮询 /orders/{id} + /orders/{id}/sync 展示「支付结果确认中」并验证防掉单；
 * 3. 若联调需要模拟渠道正常异步回调，可将 [notifyCallbackImmediately] 置 true（或外部自行调回调接口）。
 */
@Singleton
class SandboxPaymentLauncher @Inject constructor(
    private val sandboxPayApi: SandboxPayApi,
) : PaymentLauncher {
    var notifyCallbackImmediately: Boolean = false

    override suspend fun launch(order: CreateOrderResponse): PaymentLaunchResult {
        return try {
            sandboxPayApi.markPaid(SandboxMarkPaidRequest(outTradeNo = order.outTradeNo))
            if (notifyCallbackImmediately) {
                runCatching {
                    sandboxPayApi.sendSandboxCallback(SandboxCallbackRequest(outTradeNo = order.outTradeNo))
                }
            }
            PaymentLaunchResult.Launched
        } catch (e: Throwable) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            PaymentLaunchResult.Failed(e.message ?: "沙箱支付失败")
        }
    }
}
