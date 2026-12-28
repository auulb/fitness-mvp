package com.fitness.core.database.entitlement

import android.content.Context
import androidx.core.content.edit
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class CachedEntitlement(
    val tier: Tier = Tier.FREE,
    val validUntilEpochMs: Long? = null,
)

/** 本地缓存权益抽象：由 :feature:billing 的 EntitlementSyncer 写入，供全局 EntitlementProvider 读取。 */
interface EntitlementCache {
    val snapshot: StateFlow<CachedEntitlement>

    /** 读取本地缓存并做本地到期兜底（非 FREE 且 validUntil <= nowMs 视为 FREE）。 */
    fun currentSnapshot(nowMs: Long = System.currentTimeMillis()): CachedEntitlement

    fun write(tierName: String, validUntilEpochMs: Long?)

    fun clear()
}

@Singleton
class SharedPreferencesEntitlementCache @Inject constructor(
    @ApplicationContext context: Context,
) : EntitlementCache {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _snapshot = MutableStateFlow(readSnapshot(System.currentTimeMillis()))
    override val snapshot: StateFlow<CachedEntitlement> = _snapshot.asStateFlow()

    override fun currentSnapshot(nowMs: Long): CachedEntitlement {
        val effective = resolve(readRaw(), nowMs)
        if (_snapshot.value != effective) _snapshot.value = effective
        return effective
    }

    override fun write(tierName: String, validUntilEpochMs: Long?) {
        prefs.edit {
            putString(KEY_TIER, tierName)
            if (validUntilEpochMs != null) {
                putLong(KEY_VALID_UNTIL, validUntilEpochMs)
            } else {
                remove(KEY_VALID_UNTIL)
            }
        }
        _snapshot.value = resolve(CachedEntitlement(parseTier(tierName), validUntilEpochMs), System.currentTimeMillis())
    }

    override fun clear() {
        prefs.edit { clear() }
        _snapshot.value = CachedEntitlement(Tier.FREE, null)
    }

    private fun readRaw(): CachedEntitlement {
        val tierName = prefs.getString(KEY_TIER, "FREE") ?: "FREE"
        val validUntil = if (prefs.contains(KEY_VALID_UNTIL)) prefs.getLong(KEY_VALID_UNTIL, 0L) else null
        return CachedEntitlement(parseTier(tierName), validUntil)
    }

    private fun readSnapshot(nowMs: Long): CachedEntitlement = resolve(readRaw(), nowMs)

    private fun resolve(raw: CachedEntitlement, nowMs: Long): CachedEntitlement {
        if (raw.tier == Tier.FREE) return CachedEntitlement(Tier.FREE, null)
        val until = raw.validUntilEpochMs ?: return CachedEntitlement(Tier.FREE, null)
        return if (until > nowMs) raw else CachedEntitlement(Tier.FREE, null)
    }

    private fun parseTier(name: String): Tier = when (name.uppercase()) {
        "PRO" -> Tier.PRO
        "MAX" -> Tier.MAX
        else -> Tier.FREE
    }

    private companion object {
        const val PREFS_NAME = "fitness_entitlement_cache"
        const val KEY_TIER = "tier"
        const val KEY_VALID_UNTIL = "valid_until_epoch_ms"
    }
}

/** 默认权益源：读取本地缓存的真实订阅权益（含本地到期校验），替换 T02 的 PreviewEntitlementProvider 默认绑定。 */
@Singleton
class CachedEntitlementProvider @Inject constructor(
    private val cache: EntitlementCache,
) : EntitlementProvider {
    override suspend fun currentTier(): Tier = cache.currentSnapshot().tier

    override fun observeTier(): Flow<Tier> = cache.snapshot.map { it.tier }
}
