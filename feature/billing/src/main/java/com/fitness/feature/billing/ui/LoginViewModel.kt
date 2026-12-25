package com.fitness.feature.billing.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitness.core.network.auth.WechatBridge
import com.fitness.feature.billing.data.AuthRepository
import com.fitness.feature.billing.data.WorkoutSyncer
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class LoginUiState(
    val phone: String = "",
    val code: String = "",
    val countdownSeconds: Int = 0,
    val isSendingCode: Boolean = false,
    val isSubmitting: Boolean = false,
    val isWechatAvailable: Boolean = false,
    val errorMessage: String? = null,
    val loginSucceeded: Boolean = false,
)

@HiltViewModel
class LoginViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val wechatBridge: WechatBridge,
    private val workoutSyncer: WorkoutSyncer,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        LoginUiState(isWechatAvailable = wechatBridge.isWechatInstalled()),
    )
    val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

    private var countdownJob: Job? = null

    fun onPhoneChange(value: String) {
        _uiState.value = _uiState.value.copy(phone = value.filter { it.isDigit() }.take(11), errorMessage = null)
    }

    fun onCodeChange(value: String) {
        _uiState.value = _uiState.value.copy(code = value.filter { it.isDigit() }.take(6), errorMessage = null)
    }

    fun sendSmsCode() {
        val state = _uiState.value
        if (state.countdownSeconds > 0 || state.isSendingCode) return
        if (!PHONE_REGEX.matches(state.phone)) {
            _uiState.value = state.copy(errorMessage = "请输入有效的 11 位大陆手机号")
            return
        }
        _uiState.value = state.copy(isSendingCode = true, errorMessage = null)
        viewModelScope.launch {
            val result = authRepository.sendSmsCode(state.phone)
            if (result.isSuccess) {
                _uiState.value = _uiState.value.copy(
                    isSendingCode = false,
                    countdownSeconds = result.getOrDefault(60),
                )
                startCountdown()
            } else {
                _uiState.value = _uiState.value.copy(
                    isSendingCode = false,
                    errorMessage = result.exceptionOrNull()?.message ?: "发送验证码失败，请稍后重试",
                )
            }
        }
    }

    private fun startCountdown() {
        countdownJob?.cancel()
        countdownJob = viewModelScope.launch {
            while (_uiState.value.countdownSeconds > 0) {
                delay(1_000)
                _uiState.value = _uiState.value.copy(
                    countdownSeconds = (_uiState.value.countdownSeconds - 1).coerceAtLeast(0),
                )
            }
        }
    }

    fun loginWithSms() {
        val state = _uiState.value
        if (state.isSubmitting) return
        if (!PHONE_REGEX.matches(state.phone)) {
            _uiState.value = state.copy(errorMessage = "请输入有效的 11 位大陆手机号")
            return
        }
        if (state.code.length != 6) {
            _uiState.value = state.copy(errorMessage = "请输入 6 位数字验证码")
            return
        }
        _uiState.value = state.copy(isSubmitting = true, errorMessage = null)
        viewModelScope.launch {
            val result = authRepository.loginWithSms(state.phone, state.code)
            handleLoginResult(result.map { })
        }
    }

    fun loginWithWechat() {
        val state = _uiState.value
        if (state.isSubmitting) return
        _uiState.value = state.copy(isSubmitting = true, errorMessage = null)
        viewModelScope.launch {
            try {
                val wxCode = wechatBridge.requestAuthCode()
                val result = authRepository.loginWithWechat(wxCode)
                handleLoginResult(result.map { })
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(
                    isSubmitting = false,
                    errorMessage = e.message ?: "微信登录暂不可用，请使用手机号登录",
                )
            }
        }
    }

    private suspend fun handleLoginResult(result: Result<Unit>) {
        if (result.isFailure) {
            _uiState.value = _uiState.value.copy(
                isSubmitting = false,
                errorMessage = result.exceptionOrNull()?.message ?: "登录失败，请检查验证码或稍后重试",
            )
            return
        }
        // 登录成功保存 token 后自动合并上传本地未同步打卡记录（失败不阻塞登录，可稍后手动同步）
        val syncResult = workoutSyncer.syncUnsyncedRecords()
        _uiState.value = _uiState.value.copy(
            isSubmitting = false,
            loginSucceeded = true,
            errorMessage = syncResult.errorMessage,
        )
    }

    override fun onCleared() {
        super.onCleared()
        countdownJob?.cancel()
    }

    companion object {
        val PHONE_REGEX = Regex("^1[3-9]\\d{9}$")
    }
}
