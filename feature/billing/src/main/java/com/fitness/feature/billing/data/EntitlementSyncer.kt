package com.fitness.feature.billing.data

import com.fitness.core.database.entitlement.CachedEntitlement
import com.fitness.core.database.entitlement.EntitlementCache
import com.fitness.core.network.api.EntitlementApi
import com.fitness.core.network.auth.TokenStore
import com.fitness.core.network.dto.MeEntitlementDto
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 权益同步器：拉取 GET /api/v1/me/entitlement 写入本地 EntitlementCache（同时触发后端 48h PAYING 订单后台补偿）。
 * 冷启动（MainActivity）、登录态变化、进入 Profile、弹 Paywall、购买成功时调用 refreshFromServer()。
 */
interface EntitlementSyncer {
    val currentEntitlement: StateFlow<CachedEntitlement>
    suspend fun refreshFromServer(): Result<MeEntitlementDto>
}

@Singleton
class EntitlementSyncerImpl @Inject constructor(
    private val entitlementApi: EntitlementApi,
    private val entitlementCache: EntitlementCache,
    private val tokenStore: TokenStore,
    private val authRepository: AuthRepository,
) : EntitlementSyncer {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val refreshMutex = Mutex()

    override val currentEntitlement: StateFlow<CachedEntitlement> = entitlementCache.snapshot

    init {
        scope.launch {
            authRepository.authState
                .map { it.isLoggedIn }
                .distinctUntilChanged()
                .collect { loggedIn ->
                    if (loggedIn) refreshFromServer()
                    else entitlementCache.clear()
                }
        }
    }

    override suspend fun refreshFromServer(): Result<MeEntitlementDto> = refreshMutex.withLock {
        if (tokenStore.getAccessToken().isNullOrBlank()) {
            entitlementCache.clear()
            return Result.success(MeEntitlementDto(tier = "FREE", validUntil = null))
        }
        return try {
            val dto = entitlementApi.getEntitlement()
            val validUntilEpochMs = dto.validUntil?.let { iso ->
                runCatching { Instant.parse(iso).toEpochMilli() }.getOrNull()
            }
            if (dto.tier != "FREE" && validUntilEpochMs != null && validUntilEpochMs <= System.currentTimeMillis()) {
                entitlementCache.write("FREE", null)
            } else {
                entitlementCache.write(dto.tier, validUntilEpochMs)
            }
            Result.success(dto)
        } catch (e: Throwable) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            Result.failure(e)
        }
    }
}
