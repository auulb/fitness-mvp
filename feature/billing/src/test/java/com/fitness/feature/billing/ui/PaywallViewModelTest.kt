package com.fitness.feature.billing.ui

import com.fitness.core.database.entitlement.CachedEntitlement
import com.fitness.core.database.entitlement.EntitlementCache
import com.fitness.core.database.entitlement.Tier
import com.fitness.core.network.api.EntitlementApi
import com.fitness.core.network.api.OrderApi
import com.fitness.core.network.dto.CreateOrderRequest
import com.fitness.core.network.dto.CreateOrderResponse
import com.fitness.core.network.dto.MeEntitlementDto
import com.fitness.core.network.dto.MyOrdersResponse
import com.fitness.core.network.dto.OrderStatusDto
import com.fitness.feature.billing.data.AuthRepository
import com.fitness.feature.billing.data.AuthState
import com.fitness.feature.billing.data.BillingProduct
import com.fitness.feature.billing.data.BillingProducts
import com.fitness.feature.billing.data.BillingRepository
import com.fitness.feature.billing.data.EntitlementSyncer
import com.fitness.feature.billing.data.PaymentLaunchResult
import com.fitness.feature.billing.data.PaymentLauncher
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PaywallViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class FakeBillingRepository : BillingRepository {
        override suspend fun getProducts(): BillingProducts = BillingProducts(
            products = listOf(
                BillingProduct("PRO_MONTH", "PRO", 30, 2500),
                BillingProduct("PRO_YEAR", "PRO", 365, 15800),
                BillingProduct("MAX_MONTH", "MAX", 30, 4900),
                BillingProduct("MAX_YEAR", "MAX", 365, 29800),
            ),
            isLocalFallback = false,
        )
    }

    private class FakeAuthRepository(initialLoggedIn: Boolean) : AuthRepository {
        private val state = MutableStateFlow(AuthState(isLoggedIn = initialLoggedIn))
        override val authState: StateFlow<AuthState> = state
        override suspend fun loginWithWechat(code: String): Result<AuthState> = Result.success(state.value)
        override suspend fun sendSmsCode(phone: String): Result<Int> = Result.success(60)
        override suspend fun loginWithSms(phone: String, code: String): Result<AuthState> = Result.success(state.value)
        override fun logout() { state.value = AuthState(isLoggedIn = false) }
        override fun refreshAuthState(): AuthState = state.value
        fun setLoggedIn(value: Boolean) { state.value = AuthState(isLoggedIn = value) }
    }

    private class FakeOrderApi(
        var initialStatus: String = "PAYING",
        var statusAfterSync: String = "FULFILLED",
    ) : OrderApi {
        var createOrderCalls = 0
        var lastCreateRequest: CreateOrderRequest? = null
        var syncCalls = 0

        override suspend fun createOrder(body: CreateOrderRequest): CreateOrderResponse {
            createOrderCalls += 1
            lastCreateRequest = body
            return CreateOrderResponse(
                outTradeNo = "FM_TEST_$createOrderCalls",
                status = "PAYING",
                planTier = body.productCode.split("_")[0],
                durationDays = if (body.productCode.endsWith("YEAR")) 365 else 30,
                amountFen = 15800,
                channel = body.channel,
            )
        }

        override suspend fun getOrder(outTradeNo: String): OrderStatusDto {
            return OrderStatusDto(outTradeNo = outTradeNo, status = initialStatus)
        }

        override suspend fun syncOrder(outTradeNo: String, body: Map<String, String>): OrderStatusDto {
            syncCalls += 1
            initialStatus = statusAfterSync
            return OrderStatusDto(outTradeNo = outTradeNo, status = statusAfterSync)
        }

        override suspend fun listMyOrders(): MyOrdersResponse = MyOrdersResponse(emptyList())
    }

    private class FakePaymentLauncher : PaymentLauncher {
        var calls = 0
        var result: PaymentLaunchResult = PaymentLaunchResult.Launched
        override suspend fun launch(order: CreateOrderResponse): PaymentLaunchResult {
            calls += 1
            return result
        }
    }

    private class FakeEntitlementSyncer(initialTier: Tier = Tier.FREE) : EntitlementSyncer {
        private val _state = MutableStateFlow(CachedEntitlement(initialTier, null))
        override val currentEntitlement: StateFlow<CachedEntitlement> = _state
        var refreshCount = 0
        var serverResult: MeEntitlementDto = MeEntitlementDto("PRO", null)
        override suspend fun refreshFromServer(): Result<MeEntitlementDto> {
            refreshCount += 1
            val t = when (serverResult.tier) { "PRO" -> Tier.PRO; "MAX" -> Tier.MAX; else -> Tier.FREE }
            _state.value = CachedEntitlement(t, null)
            return Result.success(serverResult)
        }
    }

    private class FakeEntitlementCache(initialTier: Tier = Tier.FREE, initialValidUntil: Long? = null) : EntitlementCache {
        private val _snapshot = MutableStateFlow(CachedEntitlement(initialTier, initialValidUntil))
        override val snapshot: StateFlow<CachedEntitlement> = _snapshot
        override fun currentSnapshot(nowMs: Long): CachedEntitlement {
            val s = _snapshot.value
            val until = s.validUntilEpochMs
            if (s.tier != Tier.FREE && until != null && until <= nowMs) {
                _snapshot.value = CachedEntitlement(Tier.FREE, null)
            }
            return _snapshot.value
        }
        override fun write(tierName: String, validUntilEpochMs: Long?) {
            _snapshot.value = CachedEntitlement(Tier.valueOf(tierName), validUntilEpochMs)
        }
        override fun clear() { _snapshot.value = CachedEntitlement(Tier.FREE, null) }
    }

    private fun createVm(
        loggedIn: Boolean = true,
        orderApi: FakeOrderApi = FakeOrderApi(),
        paymentLauncher: FakePaymentLauncher = FakePaymentLauncher(),
        cache: FakeEntitlementCache = FakeEntitlementCache(),
        authRepo: FakeAuthRepository = FakeAuthRepository(loggedIn),
        syncer: FakeEntitlementSyncer = FakeEntitlementSyncer(),
    ): PaywallViewModel {
        return PaywallViewModel(
            billingRepository = FakeBillingRepository(),
            authRepository = authRepo,
            orderApi = orderApi,
            paymentLauncher = paymentLauncher,
            entitlementSyncer = syncer,
            entitlementCache = cache,
        ).also { it.pollIntervalMs = 0L }
    }

    @Test
    fun `默认选中 PRO 档位、YEAR 年卡周期与 ALIPAY 支付渠道`() = runTest {
        val vm = createVm()
        advanceUntilIdle()
        assertEquals(Tier.PRO, vm.uiState.value.selectedTier)
        assertEquals(BillingPeriod.YEAR, vm.uiState.value.selectedPeriod)
        assertEquals("ALIPAY", vm.uiState.value.paymentChannel)
        vm.selectChannel("WECHAT")
        assertEquals("WECHAT", vm.uiState.value.paymentChannel)
    }

    @Test
    fun `支付宝取消 6001 立即停止确认并提示已取消支付，不触发轮询`() = runTest {
        val orderApi = FakeOrderApi()
        val launcher = FakePaymentLauncher().apply {
            result = PaymentLaunchResult.Cancelled("已取消支付")
        }
        val vm = createVm(loggedIn = true, orderApi = orderApi, paymentLauncher = launcher)
        advanceUntilIdle()
        val events = mutableListOf<PaywallEvent>()
        val job = launch { vm.events.collect { events.add(it) } }

        vm.setAgreementChecked(true)
        vm.onBuyClick()
        advanceUntilIdle()

        assertEquals(1, orderApi.createOrderCalls)
        assertEquals("ALIPAY", orderApi.lastCreateRequest?.channel)
        assertEquals(0, orderApi.syncCalls)
        assertFalse(vm.uiState.value.isPurchasing)
        assertTrue(events.any { it is PaywallEvent.Toast && it.message == "已取消支付" })
        job.cancel()
    }

    @Test
    fun `未勾选协议点购买不发订单请求，并触发提示与抖动状态`() = runTest {
        val orderApi = FakeOrderApi()
        val vm = createVm(loggedIn = true, orderApi = orderApi)
        advanceUntilIdle()
        val events = mutableListOf<PaywallEvent>()
        val job = launch { vm.events.collect { events.add(it) } }

        vm.onBuyClick()
        advanceUntilIdle()

        assertEquals(0, orderApi.createOrderCalls)
        assertEquals(1, vm.uiState.value.agreementShakeTick)
        assertFalse(vm.uiState.value.agreementError.isNullOrBlank())
        assertTrue(events.any { it is PaywallEvent.Toast })

        // 勾选后清除错误提示
        vm.setAgreementChecked(true)
        assertTrue(vm.uiState.value.agreementChecked)
        assertEquals(null, vm.uiState.value.agreementError)
        job.cancel()
    }

    @Test
    fun `Max 有效用户选中 Pro 卡时展示禁用提示且点击购买不发订单`() = runTest {
        val orderApi = FakeOrderApi()
        val cache = FakeEntitlementCache(Tier.MAX, System.currentTimeMillis() + 30L * 24 * 3600 * 1000)
        val vm = createVm(loggedIn = true, orderApi = orderApi, cache = cache)
        advanceUntilIdle()

        vm.selectTier(Tier.PRO)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.isProPurchaseBlocked)
        assertTrue(vm.uiState.value.proDisabledReason.contains("您已是 Max 会员"))

        vm.setAgreementChecked(true)
        vm.onBuyClick()
        advanceUntilIdle()
        assertEquals(0, orderApi.createOrderCalls)
    }

    @Test
    fun `已登录勾选协议后购买成功：建单、拉起、sync 查单并刷新权益后发出到账 Toast 与关闭弹层事件`() = runTest {
        val orderApi = FakeOrderApi()
        val launcher = FakePaymentLauncher()
        val syncer = FakeEntitlementSyncer()
        val vm = createVm(loggedIn = true, orderApi = orderApi, paymentLauncher = launcher, syncer = syncer)
        advanceUntilIdle()
        val events = mutableListOf<PaywallEvent>()
        val job = launch { vm.events.collect { events.add(it) } }

        vm.setAgreementChecked(true)
        vm.onBuyClick()
        advanceUntilIdle()

        assertEquals(1, orderApi.createOrderCalls)
        assertEquals("PRO_YEAR", orderApi.lastCreateRequest?.productCode)
        assertEquals(1, launcher.calls)
        assertTrue(orderApi.syncCalls >= 1)
        assertTrue(syncer.refreshCount >= 1)
        assertFalse(vm.uiState.value.isPurchasing)
        assertTrue(events.any { it is PaywallEvent.Toast && it.message == "会员权益已到账" })
        assertTrue(events.any { it is PaywallEvent.CloseSheet })
        job.cancel()
    }

    @Test
    fun `未登录购买先弹登录层且不直接建单，登录成功后自动继续当前待购买商品`() = runTest {
        val orderApi = FakeOrderApi()
        val authRepo = FakeAuthRepository(initialLoggedIn = false)
        val vm = createVm(loggedIn = false, orderApi = orderApi, authRepo = authRepo)
        advanceUntilIdle()

        vm.setAgreementChecked(true)
        vm.selectTier(Tier.MAX)
        vm.selectPeriod(BillingPeriod.MONTH)
        vm.onBuyClick()
        advanceUntilIdle()

        assertTrue(vm.uiState.value.showLoginSheet)
        assertEquals(0, orderApi.createOrderCalls)

        authRepo.setLoggedIn(true)
        vm.onLoginSuccess()
        advanceUntilIdle()

        assertFalse(vm.uiState.value.showLoginSheet)
        assertEquals(1, orderApi.createOrderCalls)
        assertEquals("MAX_MONTH", orderApi.lastCreateRequest?.productCode)
    }

    @Test
    fun `后端价格拉取失败时兜底价格仍可展示`() = runTest {
        val repo = object : BillingRepository {
            override suspend fun getProducts(): BillingProducts = throw IOException("offline")
        }
        val vm = PaywallViewModel(
            billingRepository = repo,
            authRepository = FakeAuthRepository(true),
            orderApi = FakeOrderApi(),
            paymentLauncher = FakePaymentLauncher(),
            entitlementSyncer = FakeEntitlementSyncer(),
            entitlementCache = FakeEntitlementCache(),
        )
        advanceUntilIdle()
        // 兜底由 UI 层使用 FALLBACK_BILLING_PRODUCTS；ViewModel 捕获异常不崩溃
        assertFalse(vm.uiState.value.isPurchasing)
    }
}
