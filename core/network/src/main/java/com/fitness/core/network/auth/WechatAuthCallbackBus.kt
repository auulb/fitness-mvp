package com.fitness.core.network.auth

import com.tencent.mm.opensdk.modelbase.BaseResp
import com.tencent.mm.opensdk.modelmsg.SendAuth
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull

/** 微信授权回调总线单例：与 WechatPayCallbackBus 完全隔离，避免 PayResp 与 SendAuth.Resp 串单。 */
class WechatAuthCallbackBus {
    private val channel = Channel<SendAuth.Resp>(Channel.UNLIMITED)

    fun publish(resp: SendAuth.Resp) {
        channel.trySend(resp)
    }

    /** 每次发起新授权前清理残留旧回调事件。 */
    fun clear() {
        while (channel.tryReceive().isSuccess) {
            // drain stale events
        }
    }

    suspend fun awaitResp(timeoutMs: Long): SendAuth.Resp? =
        withTimeoutOrNull(timeoutMs) { channel.receive() }

    companion object {
        val shared: WechatAuthCallbackBus by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { WechatAuthCallbackBus() }
    }
}

/** WXEntryActivity.onResp 分发：仅处理 SendAuth.Resp，返回是否已消费。 */
fun dispatchWechatAuthResp(
    resp: BaseResp?,
    bus: WechatAuthCallbackBus = WechatAuthCallbackBus.shared,
): Boolean {
    if (resp !is SendAuth.Resp) return false
    bus.publish(resp)
    return true
}
