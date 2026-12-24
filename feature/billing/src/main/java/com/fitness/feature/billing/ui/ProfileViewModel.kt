package com.fitness.feature.billing.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitness.core.database.dao.WorkoutRecordDao
import com.fitness.feature.billing.data.AuthRepository
import com.fitness.feature.billing.data.BillingProduct
import com.fitness.feature.billing.data.BillingRepository
import com.fitness.feature.billing.data.SyncResult
import com.fitness.feature.billing.data.WorkoutSyncer
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class ProfileUiState(
    val isLoading: Boolean = true,
    val products: List<BillingProduct> = emptyList(),
    val isLocalFallbackPrice: Boolean = false,
    val currentTier: String = "Free",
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
) : ViewModel() {

    private val _uiState = MutableStateFlow(ProfileUiState())
    val uiState: StateFlow<ProfileUiState> = _uiState.asStateFlow()

    init {
        loadProducts()
        viewModelScope.launch {
            workoutRecordDao.observeUnsyncedCount().collect { count ->
                _uiState.value = _uiState.value.copy(unsyncedCount = count)
            }
        }
        viewModelScope.launch {
            authRepository.authState.collect { auth ->
                val tierDisplay = when (auth.tier.uppercase()) {
                    "PRO" -> "Pro"
                    "MAX" -> "Max"
                    else -> "Free"
                }
                _uiState.value = _uiState.value.copy(
                    isLoggedIn = auth.isLoggedIn,
                    userLabel = auth.displayLabel,
                    currentTier = tierDisplay,
                )
            }
        }
    }

    fun loadProducts() {
        _uiState.value = _uiState.value.copy(isLoading = true)
        viewModelScope.launch {
            val result = repository.getProducts()
            _uiState.value = _uiState.value.copy(
                isLoading = false,
                products = result.products,
                isLocalFallbackPrice = result.isLocalFallback,
            )
        }
    }

    /** 页面恢复可见时核对一次 TokenStore（如 401 清理后同步刷新为未登录态）。 */
    fun refreshAuthState() {
        authRepository.refreshAuthState()
    }

    fun syncNow() {
        if (_uiState.value.isSyncing || !_uiState.value.isLoggedIn) return
        _uiState.value = _uiState.value.copy(isSyncing = true, syncMessage = null)
        viewModelScope.launch {
            val result: SyncResult = workoutSyncer.syncUnsyncedRecords()
            _uiState.value = _uiState.value.copy(
                isSyncing = false,
                syncMessage = result.errorMessage
                    ?: if (result.uploadedCount > 0) "已同步 ${result.uploadedCount} 条打卡记录" else "打卡记录已全部同步",
            )
        }
    }
}
