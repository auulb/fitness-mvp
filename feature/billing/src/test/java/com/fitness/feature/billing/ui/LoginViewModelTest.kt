package com.fitness.feature.billing.ui

import com.fitness.core.network.auth.WechatBridge
import com.fitness.feature.billing.data.AuthRepository
import com.fitness.feature.billing.data.AuthState
import com.fitness.feature.billing.data.SyncResult
import com.fitness.feature.billing.data.WorkoutSyncer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LoginViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class FakeAuthRepository : AuthRepository {
        private val _state = MutableStateFlow(AuthState())
        override val authState: StateFlow<AuthState> get() = _state
        var smsLoginResult: Result<AuthState> = Result.success(
            AuthState(isLoggedIn = true, userId = 1L, phone = "13812345678", maskedPhone = "138****5678"),
        )
        var sentPhones = mutableListOf<String>()
        var wechatCodes = mutableListOf<String>()

        override suspend fun loginWithWechat(code: String): Result<AuthState> {
            wechatCodes.add(code)
            _state.value = smsLoginResult.getOrThrow()
            return smsLoginResult
        }

        override suspend fun sendSmsCode(phone: String): Result<Int> {
            sentPhones.add(phone)
            return Result.success(60)
        }

        override suspend fun loginWithSms(phone: String, code: String): Result<AuthState> {
            val r = smsLoginResult
            if (r.isSuccess) _state.value = r.getOrThrow()
            return r
        }

        override fun logout() {
            _state.value = AuthState()
        }

        override fun refreshAuthState(): AuthState = _state.value
    }

    private class FakeSyncer(var result: SyncResult = SyncResult(success = true)) : WorkoutSyncer {
        var calls = 0
        override suspend fun syncUnsyncedRecords(): SyncResult {
            calls++
            return result
        }
        override suspend fun getUnsyncedCount(): Int = 0
    }

    private fun bridge(installed: Boolean, code: String = "wx-fake-code") = object : WechatBridge {
        override fun isWechatInstalled(): Boolean = installed
        override suspend fun requestAuthCode(): String = code
    }

    @Test
    fun `未安装微信隐藏主按钮，安装微信时点击走 WechatBridge 换 code 并在登录后自动同步`() = runTest {
        val noWx = LoginViewModel(FakeAuthRepository(), bridge(false), FakeSyncer())
        assertFalse(noWx.uiState.value.isWechatAvailable)

        val repo = FakeAuthRepository()
        val syncer = FakeSyncer()
        val vm = LoginViewModel(repo, bridge(true, "code-xyz"), syncer)
        assertTrue(vm.uiState.value.isWechatAvailable)

        vm.loginWithWechat()
        advanceUntilIdle()

        assertEquals(listOf("code-xyz"), repo.wechatCodes)
        assertEquals(1, syncer.calls)
        assertTrue(vm.uiState.value.loginSucceeded)
        assertNull(vm.uiState.value.errorMessage)
    }

    @Test
    fun `手机号格式校验拦截发码，60s 倒计时内不可重复发码，过期后可重发`() = runTest {
        val repo = FakeAuthRepository()
        val vm = LoginViewModel(repo, bridge(false), FakeSyncer())

        vm.onPhoneChange("123")
        vm.sendSmsCode()
        advanceUntilIdle()
        assertTrue(repo.sentPhones.isEmpty())
        assertTrue(vm.uiState.value.errorMessage != null)

        vm.onPhoneChange("13812345678")
        vm.sendSmsCode()
        runCurrent()
        assertEquals(listOf("13812345678"), repo.sentPhones)
        assertEquals(60, vm.uiState.value.countdownSeconds)

        // 倒计时内重复点击被忽略
        vm.sendSmsCode()
        runCurrent()
        assertEquals(1, repo.sentPhones.size)

        advanceTimeBy(61_000)
        runCurrent()
        assertEquals(0, vm.uiState.value.countdownSeconds)

        vm.sendSmsCode()
        runCurrent()
        assertEquals(2, repo.sentPhones.size)

    }

    @Test
    fun `短信登录需 6 位验证码，成功保存后触发同步并标记 loginSucceeded`() = runTest {
        val repo = FakeAuthRepository()
        val syncer = FakeSyncer()
        val vm = LoginViewModel(repo, bridge(false), syncer)

        vm.onPhoneChange("13812345678")
        vm.onCodeChange("123")
        vm.loginWithSms()
        advanceUntilIdle()
        assertFalse(vm.uiState.value.loginSucceeded)

        vm.onCodeChange("654321")
        vm.loginWithSms()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.loginSucceeded)
        assertEquals(1, syncer.calls)
    }
}
