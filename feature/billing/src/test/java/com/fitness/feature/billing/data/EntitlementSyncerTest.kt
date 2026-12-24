package com.fitness.feature.billing.data

import com.fitness.core.database.entitlement.CachedEntitlement
import com.fitness.core.database.entitlement.EntitlementCache
import com.fitness.core.database.entitlement.EntitlementProvider
import com.fitness.core.database.entitlement.Tier
import com.fitness.core.database.entitlement.CachedEntitlementProvider
import com.fitness.core.network.api.EntitlementApi
import com.fitness.core.network.auth.InMemoryTokenStore
import com.fitness.core.network.dto.MeEntitlementDto
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class EntitlementSyncerTest {

    private class InMemoryEntitlementCache : EntitlementCache {
        private val _snapshot = MutableStateFlow(CachedEntitlement(Tier.FREE, null))
        override val snapshot: StateFlow<CachedEntitlement> = _snapshot
        override fun currentSnapshot(nowMs: Long): CachedEntitlement {
            val s = _snapshot.value
            val until = s.validUntilEpochMs
            if (s.tier != Tier.FREE && (until == null || until <= nowMs)) {
                _snapshot.value = CachedEntitlement(Tier.FREE, null)
            }
            return _snapshot.value
        }
        override fun write(tierName: String, validUntilEpochMs: Long?) {
            _snapshot.value = CachedEntitlement(Tier.valueOf(tierName), validUntilEpochMs)
        }
        override fun clear() { _snapshot.value = CachedEntitlement(Tier.FREE, null) }
    }

    @Test
    fun `已登录拉取后端权益写入缓存后 CachedEntitlementProvider 立即返回对应档位`() = runTest {
        val tokenStore = InMemoryTokenStore().apply { saveTokens("tok", "ref") }
        val cache = InMemoryEntitlementCache()
        val api = object : EntitlementApi {
            override suspend fun getEntitlement(): MeEntitlementDto =
                MeEntitlementDto("PRO", "2099-01-15T08:00:00.000Z")
        }
        val authRepo = object : AuthRepository {
            override val authState: StateFlow<AuthState> = MutableStateFlow(AuthState(isLoggedIn = true))
            override suspend fun loginWithWechat(code: String): Result<AuthState> = error("unused")
            override suspend fun sendSmsCode(phone: String): Result<Int> = error("unused")
            override suspend fun loginWithSms(phone: String, code: String): Result<AuthState> = error("unused")
            override fun logout() {}
            override fun refreshAuthState(): AuthState = authState.value
        }
        val syncer = EntitlementSyncerImpl(api, cache, tokenStore, authRepo)
        val provider: EntitlementProvider = CachedEntitlementProvider(cache)

        assertEquals(Tier.FREE, provider.currentTier())
        syncer.refreshFromServer()
        assertEquals(Tier.PRO, provider.currentTier())
    }

    @Test
    fun `本地缓存的权益已过期时 EntitlementProvider 回落 FREE`() = runTest {
        val cache = InMemoryEntitlementCache()
        cache.write("MAX", System.currentTimeMillis() - 1000)
        val provider = CachedEntitlementProvider(cache)
        assertEquals(Tier.FREE, provider.currentTier())
    }
}
