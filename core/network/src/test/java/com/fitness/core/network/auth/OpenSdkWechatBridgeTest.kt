package com.fitness.core.network.auth

import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.tencent.mm.opensdk.modelbase.BaseReq
import com.tencent.mm.opensdk.modelbase.BaseResp
import com.tencent.mm.opensdk.modelmsg.SendAuth
import com.tencent.mm.opensdk.openapi.IWXAPI
import com.tencent.mm.opensdk.openapi.IWXAPIEventHandler
import com.tencent.mm.opensdk.openapi.SendReqCallback
import com.tencent.mm.opensdk.utils.ILog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OpenSdkWechatBridgeTest {

    private val dispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() { Dispatchers.setMain(dispatcher) }

    @After
    fun tearDown() { Dispatchers.resetMain() }

    private class FakeIWXAPI(
        val installed: Boolean = true,
        val onSend: (BaseReq, WechatAuthCallbackBus) -> Unit = { _, _ -> },
    ) : IWXAPI {
        var lastReq: BaseReq? = null
        var registeredAppId: String? = null
        var bus: WechatAuthCallbackBus? = null
        private var sendCallback: SendReqCallback? = null

        override fun registerApp(appId: String?): Boolean { registeredAppId = appId; return true }
        override fun registerApp(appId: String?, checkSignature: Long): Boolean = registerApp(appId)
        override fun unregisterApp() {}
        override fun handleIntent(intent: Intent?, handler: IWXAPIEventHandler?): Boolean = false
        override fun isWXAppInstalled(): Boolean = installed
        override fun getWXAppSupportAPI(): Int = 0
        override fun openWXApp(): Boolean = true
        override fun sendReq(req: BaseReq?): Boolean {
            lastReq = req
            req?.let { bus?.let { b -> onSend(it, b) } }
            return true
        }
        override fun sendReq(req: BaseReq?, callback: SendReqCallback?): Boolean {
            sendCallback = callback
            return sendReq(req)
        }
        override fun sendResp(resp: BaseResp?): Boolean = true
        override fun detach() {}
        override fun setLogImpl(log: ILog?) {}
    }

    private fun bridge(fake: FakeIWXAPI, bus: WechatAuthCallbackBus): OpenSdkWechatBridge =
        OpenSdkWechatBridge(ApplicationProvider.getApplicationContext()).apply {
            apiOverride = fake
            appIdOverride = "wx_test_appid"
            callbackBus = bus
            authTimeoutMs = 500L
            fake.bus = bus
        }

    @Test
    fun `未安装微信时 isWechatInstalled 为 false 且 requestAuthCode 抛出可读提示`() = runTest {
        val fake = FakeIWXAPI(installed = false)
        val b = bridge(fake, WechatAuthCallbackBus())
        assertFalse(b.isWechatInstalled())
        val err = runCatching { b.requestAuthCode() }.exceptionOrNull()
        assertTrue(err?.message.orEmpty().contains("未安装微信"))
    }

    @Test
    fun `已安装时发起 snsapi_userinfo 授权 先清陈旧回调 收到 errCode 0 返回 code`() = runTest {
        val bus = WechatAuthCallbackBus()
        bus.publish(SendAuth.Resp().apply { errCode = -2 }) // 上一次残留取消回调
        val fake = FakeIWXAPI { _, b ->
            b.publish(SendAuth.Resp().apply {
                errCode = 0
                code = "wx-auth-code-123"
            })
        }
        val bridge = bridge(fake, bus)
        val code = bridge.requestAuthCode()
        assertEquals("wx-auth-code-123", code)
        val req = fake.lastReq as SendAuth.Req
        assertEquals("snsapi_userinfo", req.scope)
        assertNotNull(req.state)
        assertTrue(req.state.isNotBlank())
        assertEquals("wx_test_appid", fake.registeredAppId)
    }

    @Test
    fun `errCode -2 取消与 -4 拒绝返回明确失败信息`() = runTest {
        val cancelBus = WechatAuthCallbackBus()
        val cancelBridge = bridge(FakeIWXAPI { _, b -> b.publish(SendAuth.Resp().apply { errCode = -2 }) }, cancelBus)
        assertEquals("已取消微信授权", runCatching { cancelBridge.requestAuthCode() }.exceptionOrNull()?.message)

        val denyBridge = bridge(FakeIWXAPI { _, b -> b.publish(SendAuth.Resp().apply { errCode = -4 }) }, WechatAuthCallbackBus())
        assertEquals("微信授权被拒绝，请使用手机号登录", runCatching { denyBridge.requestAuthCode() }.exceptionOrNull()?.message)
    }

    @Test
    fun `授权回调总线只消费 SendAuth Resp 与支付回调总线隔离`() = runTest {
        val bus = WechatAuthCallbackBus()
        val payBus = com.fitness.core.network.payment.WechatPayCallbackBus()
        assertFalse(dispatchWechatAuthResp(null, bus))
        assertTrue(dispatchWechatAuthResp(SendAuth.Resp().apply { errCode = 0; code = "ok" }, bus))
        assertEquals("ok", bus.awaitResp(100)?.code)
        assertEquals(null, payBus.awaitErrCode(50))
    }
}
