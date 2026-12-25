package com.fitness.feature.billing.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitness.core.network.api.OrderApi
import com.fitness.core.network.dto.OrderStatusDto
import com.fitness.feature.billing.data.EntitlementSyncer
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class OrdersUiState(
    val isLoading: Boolean = true,
    val orders: List<OrderStatusDto> = emptyList(),
    val syncingOutTradeNo: String? = null,
    val errorMessage: String? = null,
)

@HiltViewModel
class OrdersViewModel @Inject constructor(
    private val orderApi: OrderApi,
    private val entitlementSyncer: EntitlementSyncer,
) : ViewModel() {

    private val _uiState = MutableStateFlow(OrdersUiState())
    val uiState: StateFlow<OrdersUiState> = _uiState.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch { loadOrders() }
    }

    private suspend fun loadOrders() {
        _uiState.update { it.copy(isLoading = true) }
        try {
            val resp = orderApi.listMyOrders()
            _uiState.update { it.copy(isLoading = false, orders = resp.orders, errorMessage = null) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            _uiState.update { it.copy(isLoading = false, errorMessage = "订单加载失败，请检查网络后重试") }
        }
    }

    /** 对非终态订单调用服务端 /sync 主动查单补偿，并刷新列表；若已到账 FULFILLED 则提示并刷新本地权益缓存。 */
    fun syncOrderStatus(outTradeNo: String) {
        if (_uiState.value.syncingOutTradeNo != null) return
        viewModelScope.launch {
            _uiState.update { it.copy(syncingOutTradeNo = outTradeNo) }
            try {
                val synced = orderApi.syncOrder(outTradeNo)
                try {
                    val list = orderApi.listMyOrders()
                    _uiState.update { it.copy(orders = list.orders, errorMessage = null) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    _uiState.update { state ->
                        state.copy(
                            orders = state.orders.map { old ->
                                if (old.outTradeNo == synced.outTradeNo) {
                                    synced.copy(
                                        planTier = synced.planTier.ifBlank { old.planTier },
                                        productCode = synced.productCode.ifBlank { old.productCode },
                                        durationDays = if (synced.durationDays != 0) synced.durationDays else old.durationDays,
                                        amountFen = if (synced.amountFen != 0) synced.amountFen else old.amountFen,
                                        createdAt = synced.createdAt ?: old.createdAt,
                                    )
                                } else old
                            },
                        )
                    }
                }

                if (synced.status == "FULFILLED") {
                    entitlementSyncer.refreshFromServer()
                    _messages.emit("会员权益已到账")
                } else {
                    _messages.emit("已同步最新订单状态")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _messages.emit("同步订单状态失败，请稍后重试")
            } finally {
                _uiState.update { it.copy(syncingOutTradeNo = null) }
            }
        }
    }
}
