package com.fitness.core.network.payment

import com.tencent.mm.opensdk.modelbase.BaseResp
import com.tencent.mm.opensdk.modelpay.PayResp
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 微信客户端支付结果回调总线单例。
 * WXPayEntryActivity 把 PayResp.errCode 投递到本总线；RealPaymentLauncher 挂起等待回调。
 * 注意：errCode（0 / -1 / -2）只代表客户端流程返回结果，绝不作为本地发货或解锁会员的依据。
 */
class WechatPayCallbackBus {
    private val channel = Channel<Int>(Channel.UNLIMITED)

    fun publish(errCode: Int) {
        channel.trySend(errCode)
    }

    /** 每次发起新支付前清理残留旧回调事件，防串单。 */
    fun clear() {
        while (channel.tryReceive().isSuccess) {
            // drain stale events
        }
    }

    /** 挂起等待微信客户端回调 errCode；超时返回 null。 */
    suspend fun awaitErrCode(timeoutMs: Long = 120_000L): Int? =
        withTimeoutOrNull(timeoutMs) { channel.receive() }

    companion object {
        /** 供非 Hilt 注入的 WXPayEntryActivity 与 Hilt 共享的同一个进程内总线实例。 */
        val shared: WechatPayCallbackBus by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { WechatPayCallbackBus() }
    }
}

/**
 * WXPayEntryActivity.onResp 的核心分发逻辑（独立纯函数便于 JVM 单测直接验证）：
 * 仅处理 PayResp，投递 errCode 到总线并返回 true；其它 BaseResp 类型忽略并返回 false。
 */
fun dispatchWechatPayResp(
    resp: BaseResp?,
    bus: WechatPayCallbackBus = WechatPayCallbackBus.shared,
): Boolean {
    if (resp !is PayResp) return false
    bus.publish(resp.errCode)
    return true
}
