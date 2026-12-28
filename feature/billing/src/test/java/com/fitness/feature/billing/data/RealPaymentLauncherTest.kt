package com.fitness.feature.billing.data

import com.fitness.core.database.entitlement.CachedEntitlement
import com.fitness.core.database.entitlement.EntitlementCache
import com.fitness.core.database.entitlement.Tier
import com.fitness.core.network.api.OrderApi
import com.fitness.core.network.api.SandboxPayApi
import com.fitness.core.network.dto.CreateOrderRequest
import com.fitness.core.network.dto.CreateOrderResponse
import com.fitness.core.network.dto.MeEntitlementDto
import com.fitness.core.network.dto.MyOrdersResponse
import com.fitness.core.network.dto.OrderStatusDto
import com.fitness.core.network.dto.SandboxCallbackRequest
import com.fitness.core.network.dto.SandboxMarkPaidRequest
import com.fitness.core.network.payment.AlipaySdkGateway
import com.fitness.core.network.payment.WechatPayCallbackBus
import com.fitness.core.network.payment.WechatPayGateway
import com.fitness.core.network.payment.WechatPayParams
import com.fitness.feature.billing.ui.PaywallViewModel
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private fun wxPayParamsJson() = buildJsonObject {
    put("appId", "wxd930ea5d5a258f4f")
    put("partnerId", "1900000109")
    put("prepayId", "prepay_123")
    put("packageValue", "Sign=WXPay")
    put("nonceStr", "nonce123")
    put("timeStamp", "1798128000")
    put("sign", "base64sign")
}

@OptIn(ExperimentalCoroutinesApi::class)
class RealPaymentLauncherTest {

    private val dispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() { Dispatchers.setMain(dispatcher) }

    @After
    fun tearDown() { Dispatchers.resetMain() }

    private class FakeWechatPayGateway(
        var sendResult: Boolean = true,
        var onSend: (WechatPayParams) -> Unit = {},
    ) : WechatPayGateway {
        var launched: MutableList<WechatPayParams> = mutableListOf()
        override fun isWechatInstalled(): Boolean = true
        override fun launchPay(params: WechatPayParams): Boolean {
            launched.add(params)
            onSend(params)
            return sendResult
        }
    }

    private class FakeAlipaySdkGateway(
        var result: Map<String, String> = mapOf("resultStatus" to "9000"),
        var error: Throwable? = null,
    ) : AlipaySdkGateway {
        var calls = 0
        override fun payV2(orderString: String): Map<String, String> {
            calls += 1
            error?.let { throw it }
            return result
        }
    }

    private class FakeSandboxPayApi : SandboxPayApi {
        var markPaidCalls = 0
        override suspend fun markPaid(body: SandboxMarkPaidRequest): Map<String, kotlinx.serialization.json.JsonElement> {
            markPaidCalls += 1
            return emptyMap()
        }
        override suspend fun sendSandboxCallback(body: SandboxCallbackRequest): Map<String, kotlinx.serialization.json.JsonElement> = emptyMap()
    }

    private fun wxOrder(payParams: JsonObject? = wxPayParamsJson()) = CreateOrderResponse(
        outTradeNo = "FM_TEST_WX_1",
        status = "PAYING",
        planTier = "PRO",
        durationDays = 365,
        amountFen = 15800,
        channel = "WECHAT",
        payParams = payParams,
        sandboxEnabled = true, // 全局沙箱标记为 true 时也应优先识别真实 payParams
    )

    private fun aliOrder() = CreateOrderResponse(
        outTradeNo = "FM_TEST_ALI_1",
        status = "PAYING",
        planTier = "PRO",
        durationDays = 365,
        amountFen = 15800,
        channel = "ALIPAY",
        payParams = buildJsonObject { put("orderString", "app_id=202100%26...%26sign=abc") },
        sandboxEnabled = true,
    )

    private fun makeLauncher(
        bus: WechatPayCallbackBus = WechatPayCallbackBus(),
        wxGateway: FakeWechatPayGateway = FakeWechatPayGateway(),
        aliGateway: FakeAlipaySdkGateway = FakeAlipaySdkGateway(),
        sandboxApi: FakeSandboxPayApi = FakeSandboxPayApi(),
    ): RealPaymentLauncher = RealPaymentLauncher(
        sandboxLauncher = SandboxPaymentLauncher(sandboxApi),
        wechatGateway = wxGateway,
        alipayGateway = aliGateway,
        wechatCallbackBus = bus,
    ).also { it.wechatCallbackTimeoutMs = 200L }

    @Test
    fun `沙箱 payParams 含 sandbox=true 时委托 SandboxPaymentLauncher 不调用真实 SDK`() = runTest {
        val sandboxApi = FakeSandboxPayApi()
        val wxGateway = FakeWechatPayGateway()
        val launcher = makeLauncher(wxGateway = wxGateway, sandboxApi = sandboxApi)
        val sandboxOrder = wxOrder(
            payParams = buildJsonObject { put("sandbox", true); put("channel", "WECHAT") },
        ).copy(sandboxEnabled = true)

        assertEquals(PaymentLaunchResult.Launched, launcher.launch(sandboxOrder))
        assertEquals(1, sandboxApi.markPaidCalls)
        assertTrue(wxGateway.launched.isEmpty())
    }

    @Test
    fun `WECHAT 拉起成功收到 errCode 0、-2、超时均返回 Launched 交由服务端查单确认`() = runTest {
        val bus0 = WechatPayCallbackBus()
        val launcher0 = makeLauncher(bus = bus0, wxGateway = FakeWechatPayGateway(onSend = { bus0.publish(0) }))
        assertEquals(PaymentLaunchResult.Launched, launcher0.launch(wxOrder()))

        val busCancel = WechatPayCallbackBus()
        val launcherCancel = makeLauncher(bus = busCancel, wxGateway = FakeWechatPayGateway(onSend = { busCancel.publish(-2) }))
        assertEquals(PaymentLaunchResult.Launched, launcherCancel.launch(wxOrder()))

        val busTimeout = WechatPayCallbackBus()
        val launcherTimeout = makeLauncher(bus = busTimeout).also { it.wechatCallbackTimeoutMs = 30L }
        assertEquals(PaymentLaunchResult.Launched, launcherTimeout.launch(wxOrder()))
    }

    @Test
    fun `WECHAT sendReq 成功不等回调立即返回 Launched 且清理陈旧回调`() = runTest {
        val bus = WechatPayCallbackBus()
        bus.publish(-2) // 拉起前残留旧取消事件
        val launcher = makeLauncher(bus = bus, wxGateway = FakeWechatPayGateway()).also {
            it.wechatCallbackTimeoutMs = 120_000L // 若错误地等回调，本测试会超时或极慢
        }
        val startNs = System.nanoTime()
        val result = launcher.launch(wxOrder())
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
        assertEquals(PaymentLaunchResult.Launched, result)
        assertTrue("应立即返回，实际耗时 ${elapsedMs}ms", elapsedMs < 2_000.0)
    }

    @Test
    fun `WECHAT SDK 调不起（sendReq=false）或参数缺失返回 Failed`() = runTest {
        val launcher = makeLauncher(wxGateway = FakeWechatPayGateway(sendResult = false))
        assertTrue(launcher.launch(wxOrder()) is PaymentLaunchResult.Failed)
        assertTrue(launcher.launch(wxOrder(payParams = buildJsonObject { put("appId", "only") }).copy(sandboxEnabled = false)) is PaymentLaunchResult.Failed)
    }

    @Test
    fun `ALIPAY payV2 返回 9000 与未知状态返回 Launched，6001 返回 Cancelled，4000 与异常返回 Failed`() = runTest {
        val ok9000 = FakeAlipaySdkGateway(mapOf("resultStatus" to "9000"))
        assertEquals(PaymentLaunchResult.Launched, makeLauncher(aliGateway = ok9000).launch(aliOrder()))
        assertEquals(1, ok9000.calls)

        val processing8000 = FakeAlipaySdkGateway(mapOf("resultStatus" to "8000"))
        assertEquals(PaymentLaunchResult.Launched, makeLauncher(aliGateway = processing8000).launch(aliOrder()))

        val cancel = FakeAlipaySdkGateway(mapOf("resultStatus" to "6001"))
        val cancelResult = makeLauncher(aliGateway = cancel).launch(aliOrder())
        assertTrue(cancelResult is PaymentLaunchResult.Cancelled)
        assertEquals("已取消支付", (cancelResult as PaymentLaunchResult.Cancelled).message)

        val failed4000 = FakeAlipaySdkGateway(mapOf("resultStatus" to "4000", "memo" to "系统繁忙"))
        val failedResult = makeLauncher(aliGateway = failed4000).launch(aliOrder())
        assertTrue(failedResult is PaymentLaunchResult.Failed)
        assertEquals("系统繁忙", (failedResult as PaymentLaunchResult.Failed).message)

        val failing = FakeAlipaySdkGateway(error = IllegalStateException("未找到 Activity"))
        assertTrue(makeLauncher(aliGateway = failing).launch(aliOrder()) is PaymentLaunchResult.Failed)
    }

    // ---------- ViewModel 接缝：模拟 errCode=0 / -2 不直接改本地 tier，只触发轮询/查单 ----------

    private class FakeOrderApiForCallback(
        var statusAfterSync: String,
    ) : OrderApi {
        var syncCalls = 0
        override suspend fun createOrder(body: CreateOrderRequest) = CreateOrderResponse(
            outTradeNo = "FM_VM_${syncCalls}_${body.channel}",
            status = "PAYING",
            planTier = "PRO",
            durationDays = 365,
            amountFen = 15800,
            channel = body.channel,
            payParams = wxPayParamsJson(),
            sandboxEnabled = true,
        )
        override suspend fun getOrder(outTradeNo: String) = OrderStatusDto(outTradeNo = outTradeNo, status = "PAYING")
        override suspend fun syncOrder(outTradeNo: String, body: Map<String, String>): OrderStatusDto {
            syncCalls += 1
            return OrderStatusDto(outTradeNo = outTradeNo, status = statusAfterSync)
        }
        override suspend fun listMyOrders(): MyOrdersResponse = MyOrdersResponse(emptyList())
    }

    private class FakeAuthRepo : AuthRepository {
        private val state = MutableStateFlow(AuthState(isLoggedIn = true))
        override val authState: StateFlow<AuthState> = state
        override suspend fun loginWithWechat(code: String): Result<AuthState> = Result.success(state.value)
        override suspend fun sendSmsCode(phone: String): Result<Int> = Result.success(60)
        override suspend fun loginWithSms(phone: String, code: String): Result<AuthState> = Result.success(state.value)
        override fun logout() {}
        override fun refreshAuthState(): AuthState = state.value
    }

    private class FakeBillingRepo : BillingRepository {
        override suspend fun getProducts(): BillingProducts = BillingProducts(FALLBACK_BILLING_PRODUCTS, false)
    }

    private class FakeCache : EntitlementCache {
        private val _snapshot = MutableStateFlow(CachedEntitlement(Tier.FREE, null))
        override val snapshot: StateFlow<CachedEntitlement> = _snapshot
        override fun currentSnapshot(nowMs: Long) = _snapshot.value
        override fun write(tierName: String, validUntilEpochMs: Long?) {
            _snapshot.value = CachedEntitlement(Tier.valueOf(tierName), validUntilEpochMs)
        }
        override fun clear() { _snapshot.value = CachedEntitlement(Tier.FREE, null) }
    }

    private class FakeSyncer(val cache: EntitlementCache, var serverTier: String = "FREE") : EntitlementSyncer {
        override val currentEntitlement: StateFlow<CachedEntitlement> = cache.snapshot
        override suspend fun refreshFromServer(): Result<MeEntitlementDto> {
            cache.write(serverTier, null)
            return Result.success(MeEntitlementDto(serverTier, null))
        }
    }

    @Test
    fun `PaywallViewModel 接缝：errCode 0 与 -2 但服务端未确认支付时本地 tier 保持 FREE，仅服务端确认后才解锁`() = runTest {
        val cache = FakeCache()
        val bus = WechatPayCallbackBus()
        val launcher = makeLauncher(bus = bus, wxGateway = FakeWechatPayGateway(onSend = { bus.publish(0) }))
        val orderApi = FakeOrderApiForCallback(statusAfterSync = "PAYING")
        val vm = PaywallViewModel(
            billingRepository = FakeBillingRepo(),
            authRepository = FakeAuthRepo(),
            orderApi = orderApi,
            paymentLauncher = launcher,
            entitlementSyncer = FakeSyncer(cache, "FREE"),
            entitlementCache = cache,
        ).also { it.pollIntervalMs = 0L; it.maxPollAttempts = 2 }

        vm.selectChannel("WECHAT")
        vm.setAgreementChecked(true)
        vm.onBuyClick()
        advanceUntilIdle()
        assertEquals(Tier.FREE, vm.uiState.value.currentTier)
        assertEquals(Tier.FREE, cache.currentSnapshot().tier)
        assertTrue(orderApi.syncCalls > 0) // 确实触发了查单轮询

        // errCode = -2（用户取消回调）且服务端仍未支付：同样不直接改 tier
        val bus2 = WechatPayCallbackBus()
        val launcher2 = makeLauncher(bus = bus2, wxGateway = FakeWechatPayGateway(onSend = { bus2.publish(-2) }))
        val orderApi2 = FakeOrderApiForCallback(statusAfterSync = "PAYING")
        val vm2 = PaywallViewModel(
            billingRepository = FakeBillingRepo(),
            authRepository = FakeAuthRepo(),
            orderApi = orderApi2,
            paymentLauncher = launcher2,
            entitlementSyncer = FakeSyncer(cache, "FREE"),
            entitlementCache = cache,
        ).also { it.pollIntervalMs = 0L; it.maxPollAttempts = 2 }
        vm2.selectChannel("WECHAT")
        vm2.setAgreementChecked(true)
        vm2.onBuyClick()
        advanceUntilIdle()
        assertEquals(Tier.FREE, vm2.uiState.value.currentTier)
        assertEquals(Tier.FREE, cache.currentSnapshot().tier)
        assertTrue(orderApi2.syncCalls > 0)

        // 对照组：服务端 /sync 确认 FULFILLED 且权益接口返回 PRO 后才变 PRO
        val orderApiPaid = FakeOrderApiForCallback(statusAfterSync = "FULFILLED")
        val cachePaid = FakeCache()
        val bus3 = WechatPayCallbackBus()
        val launcher3 = makeLauncher(bus = bus3, wxGateway = FakeWechatPayGateway(onSend = { bus3.publish(0) }))
        val vmPaid = PaywallViewModel(
            billingRepository = FakeBillingRepo(),
            authRepository = FakeAuthRepo(),
            orderApi = orderApiPaid,
            paymentLauncher = launcher3,
            entitlementSyncer = FakeSyncer(cachePaid, "PRO"),
            entitlementCache = cachePaid,
        ).also { it.pollIntervalMs = 0L; it.maxPollAttempts = 2 }
        vmPaid.selectChannel("WECHAT")
        vmPaid.setAgreementChecked(true)
        vmPaid.onBuyClick()
        advanceUntilIdle()
        assertEquals(Tier.PRO, vmPaid.uiState.value.currentTier)
        assertEquals(Tier.PRO, cachePaid.currentSnapshot().tier)
    }
}
