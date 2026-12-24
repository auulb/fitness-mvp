package com.fitness.core.network.payment

import com.tencent.mm.opensdk.modelbase.BaseResp
import com.tencent.mm.opensdk.modelpay.PayResp
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WechatPayCallbackBusTest {

    @Test
    fun `WXPayEntryActivity 回调分发 PayResp errCode 0 与 -2 原样进入回调总线`() = runTest {
        val bus = WechatPayCallbackBus()

        assertTrue(dispatchWechatPayResp(PayResp().apply { errCode = 0 }, bus))
        assertEquals(0, bus.awaitErrCode(100))

        assertTrue(dispatchWechatPayResp(PayResp().apply { errCode = -2 }, bus))
        assertEquals(-2, bus.awaitErrCode(100))

        assertTrue(dispatchWechatPayResp(PayResp().apply { errCode = -1 }, bus))
        assertEquals(-1, bus.awaitErrCode(100))
    }

    @Test
    fun `非 PayResp 忽略且不向总线投递`() = runTest {
        val bus = WechatPayCallbackBus()
        val nonPay: BaseResp = object : BaseResp() {
            override fun getType(): Int = 999
            override fun checkArgs(): Boolean = true
        }.apply { errCode = 0 }
        assertFalse(dispatchWechatPayResp(nonPay, bus))
        assertNull(withTimeoutOrNull(50) { bus.awaitErrCode(100) })
    }
}
