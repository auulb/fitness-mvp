package com.fitness.feature.billing.ui

import com.fitness.core.database.entitlement.CachedEntitlement
import com.fitness.core.database.entitlement.EntitlementCache
import com.fitness.core.network.api.AccountApi
import com.fitness.core.network.dto.DeactivateResponseDto
import com.fitness.feature.billing.data.AccountLocalCleaner
import com.fitness.feature.billing.data.AuthRepository
import com.fitness.feature.billing.data.AuthState
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AccountViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() { Dispatchers.setMain(dispatcher) }

    @After
    fun tearDown() { Dispatchers.resetMain() }

    private class FakeAccountApi(var failNext: Boolean = false) : AccountApi {
        var calls = 0
        override suspend fun deactivateAccount(): DeactivateResponseDto {
            calls++
            if (failNext) throw IOException("网络连接失败")
            return DeactivateResponseDto(ok = true, message = "账号已注销")
        }
    }

    private class FakeAuthRepository : AuthRepository {
        private val _authState = MutableStateFlow(AuthState(isLoggedIn = true, userId = 42L))
        override val authState: StateFlow<AuthState> = _authState
        var logoutCalls = 0
        override suspend fun loginWithWechat(code: String) = Result.success(_authState.value)
        override suspend fun sendSmsCode(phone: String) = Result.success(60)
        override suspend fun loginWithSms(phone: String, code: String) = Result.success(_authState.value)
        override fun logout() {
            logoutCalls++
            _authState.value = AuthState()
        }
        override fun refreshAuthState(): AuthState = _authState.value
    }

    private class FakeEntitlementCache : EntitlementCache {
        private val _snapshot = MutableStateFlow(CachedEntitlement())
        override val snapshot: StateFlow<CachedEntitlement> = _snapshot
        var clearCalls = 0
        override fun currentSnapshot(nowMs: Long): CachedEntitlement = _snapshot.value
        override fun write(tierName: String, validUntilEpochMs: Long?) {}
        override fun clear() {
            clearCalls++
            _snapshot.value = CachedEntitlement()
        }
    }

    private class FakeLocalCleaner : AccountLocalCleaner {
        var clearCalls = 0
        override suspend fun clearLocalData() {
            clearCalls++
        }
    }

    @Test
    fun deactivateSuccess_clearsLoginAndLocalDataAndCompletes() = runTest {
        val api = FakeAccountApi()
        val auth = FakeAuthRepository()
        val cache = FakeEntitlementCache()
        val cleaner = FakeLocalCleaner()
        val vm = AccountViewModel(api, auth, cache, cleaner)
        var completed = 0

        vm.deactivateAccount(onDeactivated = { completed++ })

        assertEquals(1, api.calls)
        assertEquals(1, auth.logoutCalls)
        assertFalse(auth.authState.value.isLoggedIn)
        assertEquals(1, cache.clearCalls)
        assertEquals(1, cleaner.clearCalls)
        assertEquals(1, completed)
        assertFalse(vm.uiState.value.isDeactivating)
        assertNull(vm.uiState.value.errorMessage)
    }

    @Test
    fun deactivateFailure_keepsLoginStateAndAllowsRetry() = runTest {
        val api = FakeAccountApi(failNext = true)
        val auth = FakeAuthRepository()
        val cache = FakeEntitlementCache()
        val cleaner = FakeLocalCleaner()
        val vm = AccountViewModel(api, auth, cache, cleaner)
        var completed = 0

        vm.deactivateAccount(onDeactivated = { completed++ })

        assertEquals(1, api.calls)
        assertEquals(0, auth.logoutCalls)
        assertTrue(auth.authState.value.isLoggedIn)
        assertEquals(0, cache.clearCalls)
        assertEquals(0, cleaner.clearCalls)
        assertEquals(0, completed)
        assertFalse(vm.uiState.value.isDeactivating)
        assertNotNull(vm.uiState.value.errorMessage)

        // 重试成功
        api.failNext = false
        vm.deactivateAccount(onDeactivated = { completed++ })

        assertEquals(2, api.calls)
        assertEquals(1, auth.logoutCalls)
        assertFalse(auth.authState.value.isLoggedIn)
        assertEquals(1, cleaner.clearCalls)
        assertEquals(1, completed)
        assertNull(vm.uiState.value.errorMessage)
    }
}
