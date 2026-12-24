package com.fitness.feature.billing.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitness.core.database.entitlement.EntitlementCache
import com.fitness.core.network.api.AccountApi
import com.fitness.feature.billing.data.AccountLocalCleaner
import com.fitness.feature.billing.data.AuthRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class AccountUiState(
    val isDeactivating: Boolean = false,
    val errorMessage: String? = null,
)

@HiltViewModel
class AccountViewModel @Inject constructor(
    private val accountApi: AccountApi,
    private val authRepository: AuthRepository,
    private val entitlementCache: EntitlementCache,
    private val localCleaner: AccountLocalCleaner,
) : ViewModel() {

    private val _uiState = MutableStateFlow(AccountUiState())
    val uiState: StateFlow<AccountUiState> = _uiState.asStateFlow()

    /**
     * 发起账号注销：成功后清理 Token、权益缓存与本地数据并回调 [onDeactivated]；
     * 失败时保留登录态与本地数据，写入 errorMessage 供重试。
     */
    fun deactivateAccount(onDeactivated: () -> Unit = {}) {
        if (_uiState.value.isDeactivating) return
        _uiState.value = AccountUiState(isDeactivating = true, errorMessage = null)
        viewModelScope.launch {
            try {
                val response = accountApi.deactivateAccount()
                if (!response.ok) {
                    _uiState.value = AccountUiState(isDeactivating = false, errorMessage = "注销失败，请稍后重试")
                    return@launch
                }
                authRepository.logout()
                entitlementCache.clear()
                localCleaner.clearLocalData()
                _uiState.value = AccountUiState(isDeactivating = false, errorMessage = null)
                onDeactivated()
            } catch (e: Exception) {
                val message = when (e) {
                    is retrofit2.HttpException -> when (e.code()) {
                        401 -> "登录已过期，请重新登录后再注销"
                        else -> "注销失败（${e.code()}），请稍后重试"
                    }
                    is IOException -> "网络连接失败，注销未完成，请检查网络后重试"
                    else -> e.message ?: "注销失败，请稍后重试"
                }
                _uiState.value = AccountUiState(isDeactivating = false, errorMessage = message)
            }
        }
    }
}
