package com.fitness.feature.billing.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitness.core.database.entitlement.EntitlementCache
import com.fitness.core.database.entitlement.Tier
import com.fitness.core.network.api.OrderApi
import com.fitness.core.network.dto.CreateOrderRequest
import com.fitness.feature.billing.data.AuthRepository
import com.fitness.feature.billing.data.BillingProduct
import com.fitness.feature.billing.data.BillingRepository
import com.fitness.feature.billing.data.EntitlementSyncer
import com.fitness.feature.billing.data.FALLBACK_BILLING_PRODUCTS
import com.fitness.feature.billing.data.PaymentLaunchResult
import com.fitness.feature.billing.data.PaymentLauncher
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class BillingPeriod(val label: String) {
    MONTH("月卡"),
    YEAR("年卡"),
}

/** 档位与购买周期到商品编码的唯一映射。 */
fun productCodeFor(tier: Tier, period: BillingPeriod): String? = when (tier) {
    Tier.FREE -> null
    Tier.PRO -> if (period == BillingPeriod.MONTH) "PRO_MONTH" else "PRO_YEAR"
    Tier.MAX -> if (period == BillingPeriod.MONTH) "MAX_MONTH" else "MAX_YEAR"
}

val SUPPORTED_PAYMENT_CHANNELS: Set<String> = setOf("WECHAT", "ALIPAY")

sealed interface PaywallEvent {
    data class Toast(val message: String) : PaywallEvent
    data object CloseSheet : PaywallEvent
}

data class PaywallUiState(
    val selectedTier: Tier = Tier.PRO,
    val selectedPeriod: BillingPeriod = BillingPeriod.YEAR,
    val products: List<BillingProduct> = FALLBACK_BILLING_PRODUCTS,
    val isLocalFallbackPrice: Boolean = false,
    val currentTier: Tier = Tier.FREE,
    val currentValidUntilEpochMs: Long? = null,
    val agreementChecked: Boolean = false,
    val agreementShakeTick: Int = 0,
    val agreementError: String? = null,
    val isPurchasing: Boolean = false,
    val purchaseStatusText: String? = null,
    val showLoginSheet: Boolean = false,
    val paymentChannel: String = "ALIPAY",
) {
    val maxValidNow: Boolean get() = currentTier == Tier.MAX
    val isProPurchaseBlocked: Boolean get() = selectedTier == Tier.PRO && maxValidNow
    val proDisabledReason: String get() = "您已是 Max 会员，Max 到期后可开通 Pro"

    val selectedProductCode: String?
        get() = productCodeFor(selectedTier, selectedPeriod)

    fun priceFenFor(tier: Tier, period: BillingPeriod): Int {
        val code = productCodeFor(tier, period) ?: return 0
        return products.firstOrNull { it.productCode == code }?.amountFen
            ?: FALLBACK_BILLING_PRODUCTS.first { it.productCode == code }.amountFen
    }
}

@HiltViewModel
class PaywallViewModel @Inject constructor(
    private val billingRepository: BillingRepository,
    private val authRepository: AuthRepository,
    private val orderApi: OrderApi,
    private val paymentLauncher: PaymentLauncher,
    private val entitlementSyncer: EntitlementSyncer,
    private val entitlementCache: EntitlementCache,
) : ViewModel() {

    private val _uiState = MutableStateFlow(PaywallUiState())
    val uiState: StateFlow<PaywallUiState> = _uiState.asStateFlow()

    private val _events = Channel<PaywallEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    /** 测试可覆盖为 0 避免真等；生产默认每 2s 轮询一次，最多 5 次。 */
    var pollIntervalMs: Long = 2_000L
    var maxPollAttempts: Int = 5

    private var pendingPurchaseAfterLogin: Boolean = false

    init {
        refreshCurrentTierFromCache()
        loadProducts()
        viewModelScope.launch {
            entitlementCache.snapshot.collect { snap ->
                refreshCurrentTierFromCache()
            }
        }
    }

    private fun refreshCurrentTierFromCache() {
        val snap = entitlementCache.currentSnapshot()
        _uiState.update {
            it.copy(currentTier = snap.tier, currentValidUntilEpochMs = snap.validUntilEpochMs)
        }
    }

    fun onSheetOpened() {
        refreshCurrentTierFromCache()
        loadProducts()
        viewModelScope.launch {
            entitlementSyncer.refreshFromServer()
            refreshCurrentTierFromCache()
        }
    }

    private fun loadProducts() {
        viewModelScope.launch {
            val result = try {
                billingRepository.getProducts()
            } catch (_: Throwable) {
                null
            }
            if (result != null) {
                _uiState.update {
                    it.copy(
                        products = result.products.ifEmpty { FALLBACK_BILLING_PRODUCTS },
                        isLocalFallbackPrice = result.isLocalFallback,
                    )
                }
            } else {
                _uiState.update { it.copy(products = FALLBACK_BILLING_PRODUCTS, isLocalFallbackPrice = true) }
            }
        }
    }

    fun selectTier(tier: Tier) {
        _uiState.update { it.copy(selectedTier = tier) }
    }

    fun selectPeriod(period: BillingPeriod) {
        _uiState.update { it.copy(selectedPeriod = period) }
    }

    fun selectChannel(channel: String) {
        val normalized = channel.uppercase()
        require(normalized in SUPPORTED_PAYMENT_CHANNELS) { "不支持的支付渠道：$channel" }
        _uiState.update { it.copy(paymentChannel = normalized) }
    }

    fun setAgreementChecked(checked: Boolean) {
        _uiState.update {
            it.copy(
                agreementChecked = checked,
                agreementError = if (checked) null else it.agreementError,
            )
        }
    }

    fun onLoginDismiss() {
        pendingPurchaseAfterLogin = false
        _uiState.update { it.copy(showLoginSheet = false) }
    }

    fun onLoginSuccess() {
        _uiState.update { it.copy(showLoginSheet = false) }
        if (pendingPurchaseAfterLogin) {
            pendingPurchaseAfterLogin = false
            viewModelScope.launch { entitlementSyncer.refreshFromServer() }
            startPurchase()
        }
    }

    fun onBuyClick() {
        val state = _uiState.value
        if (state.selectedTier == Tier.FREE) {
            _events.trySend(PaywallEvent.CloseSheet)
            return
        }
        if (state.isProPurchaseBlocked) {
            _events.trySend(PaywallEvent.Toast(state.proDisabledReason))
            return
        }
        if (!state.agreementChecked) {
            val tip = "请先阅读并勾选会员服务协议"
            _uiState.update {
                it.copy(agreementShakeTick = it.agreementShakeTick + 1, agreementError = tip)
            }
            _events.trySend(PaywallEvent.Toast(tip))
            return
        }
        if (state.isPurchasing) return

        authRepository.refreshAuthState()
        if (!authRepository.authState.value.isLoggedIn) {
            pendingPurchaseAfterLogin = true
            _uiState.update { it.copy(showLoginSheet = true) }
            return
        }
        startPurchase()
    }

    private fun startPurchase() {
        if (_uiState.value.isPurchasing) return
        val state = _uiState.value
        val productCode = state.selectedProductCode ?: return
        _uiState.update { it.copy(isPurchasing = true, purchaseStatusText = "正在创建订单…") }

        viewModelScope.launch {
            try {
                val order = orderApi.createOrder(
                    CreateOrderRequest(productCode = productCode, channel = state.paymentChannel),
                )
                when (val launched = paymentLauncher.launch(order)) {
                    is PaymentLaunchResult.Cancelled -> {
                        _uiState.update { it.copy(isPurchasing = false, purchaseStatusText = null) }
                        _events.send(PaywallEvent.Toast(launched.message))
                        return@launch
                    }
                    is PaymentLaunchResult.Failed -> {
                        _uiState.update { it.copy(isPurchasing = false, purchaseStatusText = null) }
                        _events.send(PaywallEvent.Toast(launched.message))
                        return@launch
                    }
                    PaymentLaunchResult.Launched -> Unit
                }

                _uiState.update { it.copy(purchaseStatusText = "支付结果确认中") }
                var fulfilled = false
                for (attempt in 0 until maxPollAttempts) {
                    if (fulfilled) break
                    val polledStatus = runCatching { orderApi.getOrder(order.outTradeNo).status }.getOrNull()
                    val status = if (polledStatus == "FULFILLED") {
                        "FULFILLED"
                    } else {
                        runCatching { orderApi.syncOrder(order.outTradeNo).status }.getOrNull() ?: polledStatus
                    }
                    if (status == "FULFILLED") {
                        fulfilled = true
                    } else if (attempt < maxPollAttempts - 1 && pollIntervalMs > 0L) {
                        delay(pollIntervalMs)
                    }
                }

                _uiState.update { it.copy(isPurchasing = false, purchaseStatusText = null) }
                if (fulfilled) {
                    entitlementSyncer.refreshFromServer()
                    refreshCurrentTierFromCache()
                    _events.send(PaywallEvent.Toast("会员权益已到账"))
                    _events.send(PaywallEvent.CloseSheet)
                } else {
                    _events.send(PaywallEvent.Toast("支付结果确认中，会员权益到账后将自动开通"))
                }
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _uiState.update { it.copy(isPurchasing = false, purchaseStatusText = null) }
                _events.send(PaywallEvent.Toast("下单失败，请稍后重试"))
            }
        }
    }
}
