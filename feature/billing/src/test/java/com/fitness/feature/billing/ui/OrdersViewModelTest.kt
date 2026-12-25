package com.fitness.feature.billing.ui

import com.fitness.core.database.entitlement.CachedEntitlement
import com.fitness.core.database.entitlement.Tier
import com.fitness.core.network.api.OrderApi
import com.fitness.core.network.dto.CreateOrderRequest
import com.fitness.core.network.dto.CreateOrderResponse
import com.fitness.core.network.dto.MeEntitlementDto
import com.fitness.core.network.dto.MyOrdersResponse
import com.fitness.core.network.dto.OrderStatusDto
import com.fitness.feature.billing.data.EntitlementSyncer
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher as UTD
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
class OrdersViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() { Dispatchers.setMain(dispatcher) }

    @After
    fun tearDown() { Dispatchers.resetMain() }

    private class FakeOrderApi : OrderApi {
        val items = mutableListOf(
            OrderStatusDto(outTradeNo = "FM_2", status = "PAYING", planTier = "PRO", durationDays = 30, amountFen = 2500, channel = "ALIPAY", productCode = "PRO_MONTH", createdAt = "2026-12-24T11:00:00Z"),
            OrderStatusDto(outTradeNo = "FM_1", status = "FULFILLED", planTier = "MAX", durationDays = 365, amountFen = 29800, channel = "WECHAT", productCode = "MAX_YEAR", createdAt = "2026-12-23T10:00:00Z"),
        )
        var syncCalls = mutableListOf<String>()
        var failSync = false

        override suspend fun createOrder(body: CreateOrderRequest) = throw UnsupportedOperationException()
        override suspend fun getOrder(outTradeNo: String) = items.first { it.outTradeNo == outTradeNo }
        override suspend fun syncOrder(outTradeNo: String, body: Map<String, String>): OrderStatusDto {
            syncCalls.add(outTradeNo)
            if (failSync) throw IOException("网络异常")
            val idx = items.indexOfFirst { it.outTradeNo == outTradeNo }
            items[idx] = items[idx].copy(status = "FULFILLED")
            return items[idx]
        }
        override suspend fun listMyOrders(): MyOrdersResponse = MyOrdersResponse(items.toList())
    }

    private class FakeSyncer : EntitlementSyncer {
        override val currentEntitlement: StateFlow<CachedEntitlement> = MutableStateFlow(CachedEntitlement(Tier.FREE, null))
        var refreshCount = 0
        override suspend fun refreshFromServer(): Result<MeEntitlementDto> {
            refreshCount += 1
            return Result.success(MeEntitlementDto("PRO", null))
        }
    }

    @Test
    fun `加载历史订单列表，非终态订单同步成功后刷新列表、提示会员权益已到账并刷新权益缓存`() = runTest {
        val api = FakeOrderApi()
        val syncer = FakeSyncer()
        val vm = OrdersViewModel(api, syncer)
        advanceUntilIdle()

        assertEquals(2, vm.uiState.value.orders.size)
        assertFalse(vm.uiState.value.isLoading)
        assertTrue(vm.uiState.value.orders.none { it.outTradeNo == "FM_1" && isOrderNonTerminal(it.status) })

        val messages = mutableListOf<String>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) { vm.messages.take(1).toList(messages) }
        vm.syncOrderStatus("FM_2")
        advanceUntilIdle()
        job.join()

        assertEquals(listOf("FM_2"), api.syncCalls)
        assertEquals("FULFILLED", vm.uiState.value.orders.first { it.outTradeNo == "FM_2" }.status)
        assertEquals(listOf("会员权益已到账"), messages)
        assertTrue(syncer.refreshCount >= 1)
        assertFalse(isOrderNonTerminal(vm.uiState.value.orders.first { it.outTradeNo == "FM_2" }.status))
    }

    @Test
    fun `同步网络失败时保留原列表并给出中文提示`() = runTest {
        val api = FakeOrderApi().apply { failSync = true }
        val vm = OrdersViewModel(api, FakeSyncer())
        advanceUntilIdle()

        val messages = mutableListOf<String>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) { vm.messages.take(1).toList(messages) }
        vm.syncOrderStatus("FM_2")
        advanceUntilIdle()
        job.join()

        assertEquals("PAYING", vm.uiState.value.orders.first { it.outTradeNo == "FM_2" }.status)
        assertEquals(listOf("同步订单状态失败，请稍后重试"), messages)
    }

    @Test
    fun `订单展示格式助手：分转元、套餐名、渠道、中文状态与终态判断`() {
        assertEquals("¥25.00", formatOrderAmountYuan(2500))
        assertEquals("¥158.00", formatOrderAmountYuan(15800))
        assertEquals("¥0.05", formatOrderAmountYuan(5))

        assertEquals("支付中", orderStatusLabel("PAYING"))
        assertEquals("支付中", orderStatusLabel("CREATED"))
        assertEquals("已到账", orderStatusLabel("FULFILLED"))
        assertEquals("已关闭", orderStatusLabel("CLOSED"))
        assertEquals("已退款", orderStatusLabel("REFUNDED"))
        assertEquals("退款中", orderStatusLabel("REFUNDING"))

        assertTrue(isOrderNonTerminal("PAYING"))
        assertFalse(isOrderNonTerminal("FULFILLED"))
        assertFalse(isOrderNonTerminal("CLOSED"))
        assertFalse(isOrderNonTerminal("REFUNDED"))

        val dto = OrderStatusDto(outTradeNo = "x", status = "PAYING", planTier = "PRO", durationDays = 365, channel = "WECHAT")
        assertEquals("Pro 年卡", orderPlanTitle(dto))
        assertEquals("微信支付", orderChannelLabel(dto.channel))
        assertEquals("支付宝", orderChannelLabel("ALIPAY"))
    }
}
