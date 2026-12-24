package com.fitness.feature.billing.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitness.core.database.dao.WorkoutRecordDao
import com.fitness.core.database.entitlement.EntitlementCache
import com.fitness.core.database.entitlement.Tier
import com.fitness.feature.billing.data.AuthRepository
import com.fitness.feature.billing.data.BillingProduct
import com.fitness.feature.billing.data.BillingRepository
import com.fitness.feature.billing.data.EntitlementSyncer
import com.fitness.feature.billing.data.SyncResult
import com.fitness.feature.billing.data.WorkoutSyncer
import dagger.hilt.android.lifecycle.HiltViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface ProfileEvent {
    data class Toast(val message: String) : ProfileEvent
}

data class ProfileUiState(
    val isLoading: Boolean = true,
    val products: List<BillingProduct> = emptyList(),
    val isLocalFallbackPrice: Boolean = false,
    val currentTier: String = "Free",
    val currentTierCode: String = "FREE",
    val expirySummary: String = "永久免费",
    val validUntilEpochMs: Long? = null,
    val isLoggedIn: Boolean = false,
    val userLabel: String = "",
    val unsyncedCount: Int = 0,
    val isSyncing: Boolean = false,
    val syncMessage: String? = null,
)

@HiltViewModel
class ProfileViewModel @Inject constructor(
    private val repository: BillingRepository,
    private val authRepository: AuthRepository,
    private val workoutRecordDao: WorkoutRecordDao,
    private val workoutSyncer: WorkoutSyncer,
    private val entitlementSyncer: EntitlementSyncer,
    private val entitlementCache: EntitlementCache,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ProfileUiState())
    val uiState: StateFlow<ProfileUiState> = _uiState.asStateFlow()

    private val _events = Channel<ProfileEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    /** 补偿二次核对延迟：生产 1.5s，测试可置 0。 */
    var compensationRecheckDelayMs: Long = 1_500L

    init {
        loadProducts()
        applyEntitlementSnapshot()
        viewModelScope.launch {
            workoutRecordDao.observeUnsyncedCount().collect { count ->
                _uiState.update { it.copy(unsyncedCount = count) }
            }
        }
        viewModelScope.launch {
            entitlementCache.snapshot.collect {
                applyEntitlementSnapshot()
            }
        }
        viewModelScope.launch {
            authRepository.authState.collect { auth ->
                _uiState.update {
                    it.copy(
                        isLoggedIn = auth.isLoggedIn,
                        userLabel = auth.displayLabel,
                    )
                }
                if (!auth.isLoggedIn) {
                    entitlementCache.clear()
                    applyEntitlementSnapshot()
                }
            }
        }
    }

    private fun applyEntitlementSnapshot() {
        val snap = entitlementCache.currentSnapshot()
        _uiState.update {
            it.copy(
                currentTier = tierDisplayName(snap.tier),
                currentTierCode = snap.tier.name,
                validUntilEpochMs = snap.validUntilEpochMs,
                expirySummary = formatExpirySummary(snap.tier, snap.validUntilEpochMs),
            )
        }
    }

    fun loadProducts() {
        _uiState.update { it.copy(isLoading = true) }
        viewModelScope.launch {
            val result = repository.getProducts()
            _uiState.update {
                it.copy(
                    isLoading = false,
                    products = result.products,
                    isLocalFallbackPrice = result.isLocalFallback,
                )
            }
        }
    }

    /** 页面恢复可见时核对一次 TokenStore，并同步后端权益（触发 48h 未完结订单补偿检查）。 */
    fun refreshAuthState() {
        authRepository.refreshAuthState()
        refreshEntitlementAndCompensate()
    }

    /** 进入 Profile 时调用 GET /me/entitlement；若本地权益由 FREE/低档升至 PRO/MAX 则提示「会员权益已到账」。 */
    fun refreshEntitlementAndCompensate() {
        val beforeTier = entitlementCache.currentSnapshot().tier
        viewModelScope.launch {
            entitlementSyncer.refreshFromServer()
            applyEntitlementSnapshot()
            val afterFirst = entitlementCache.currentSnapshot().tier
            var notified = rank(afterFirst) > rank(beforeTier)
            if (notified) {
                _events.send(ProfileEvent.Toast("会员权益已到账"))
            }
            if (compensationRecheckDelayMs > 0L) {
                delay(compensationRecheckDelayMs)
                entitlementSyncer.refreshFromServer()
                applyEntitlementSnapshot()
                val afterSecond = entitlementCache.currentSnapshot().tier
                if (!notified && rank(afterSecond) > rank(beforeTier)) {
                    _events.send(ProfileEvent.Toast("会员权益已到账"))
                }
            }
        }
    }

    fun syncNow() {
        if (_uiState.value.isSyncing || !_uiState.value.isLoggedIn) return
        _uiState.update { it.copy(isSyncing = true, syncMessage = null) }
        viewModelScope.launch {
            val result: SyncResult = workoutSyncer.syncUnsyncedRecords()
            _uiState.update {
                it.copy(
                    isSyncing = false,
                    syncMessage = result.errorMessage
                        ?: if (result.uploadedCount > 0) "已同步 ${result.uploadedCount} 条打卡记录" else "打卡记录已全部同步",
                )
            }
            entitlementSyncer.refreshFromServer()
        }
    }

    private fun rank(tier: Tier): Int = when (tier) {
        Tier.FREE -> 0
        Tier.PRO -> 1
        Tier.MAX -> 2
    }

    private fun tierDisplayName(tier: Tier): String = when (tier) {
        Tier.FREE -> "Free"
        Tier.PRO -> "Pro"
        Tier.MAX -> "Max"
    }

    private fun formatExpirySummary(tier: Tier, validUntilEpochMs: Long?): String {
        if (tier == Tier.FREE) return "永久免费 · 基础功能可用"
        val ms = validUntilEpochMs ?: return "有效期以服务端为准"
        val dateText = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date(ms))
        val remainingMs = ms - System.currentTimeMillis()
        val days = if (remainingMs <= 0L) 0L else (remainingMs + 86_399_999L) / 86_400_000L
        return "有效期至 $dateText · 剩余 $days 天"
    }
}
