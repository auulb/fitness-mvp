package com.fitness.feature.billing.data

import android.content.Context
import androidx.core.content.edit
import com.fitness.core.database.dao.PlanDao
import com.fitness.core.database.entitlement.EntitlementProvider
import com.fitness.core.database.entitlement.Tier
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 自选离线计划包的元数据存储（SharedPreferences）。
 * 说明：所有训练计划与 Lottie 示范本就内置在 App 本地可离线使用，
 * 这里的「离线包」是快速直达与预加载收藏标记，不是额外下载媒体文件。
 * 预置首包 = 4 套 Free 计划，始终存在不可删除。
 */
@Singleton
class OfflinePlanStore @Inject constructor(
    @ApplicationContext context: Context,
    private val planDao: PlanDao,
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    suspend fun presetPlanIds(): List<Int> {
        val freeIds = planDao.getAll().filter { it.isFree }.map { it.id }.sorted()
        return freeIds.ifEmpty { DEFAULT_PRESET_IDS }
    }

    fun customPlanIds(): List<Int> =
        prefs.getStringSet(KEY_CUSTOM_IDS, emptySet()).orEmpty()
            .mapNotNull { it.toIntOrNull() }
            .distinct()
            .sorted()

    fun setCustomPlanIds(ids: Collection<Int>) {
        prefs.edit { putStringSet(KEY_CUSTOM_IDS, ids.map { it.toString() }.toSet()) }
    }

    companion object {
        const val PREFS_NAME: String = "offline_plans"
        val DEFAULT_PRESET_IDS: List<Int> = listOf(1, 2, 3, 4)
        private const val KEY_CUSTOM_IDS: String = "custom_plan_ids"
    }
}

sealed interface AddOfflinePackResult {
    data object Added : AddOfflinePackResult
    data class Rejected(val message: String) : AddOfflinePackResult
}

data class OfflineCacheSnapshot(
    val presetIds: List<Int>,
    val customIds: List<Int>,
    val tier: Tier,
)

@Singleton
class OfflineCacheManager @Inject constructor(
    private val store: OfflinePlanStore,
    private val entitlementProvider: EntitlementProvider,
) {
    suspend fun snapshot(): OfflineCacheSnapshot = OfflineCacheSnapshot(
        presetIds = store.presetPlanIds(),
        customIds = store.customPlanIds(),
        tier = entitlementProvider.currentTier(),
    )

    suspend fun addCustomPlan(planId: Int): AddOfflinePackResult {
        if (entitlementProvider.currentTier() == Tier.FREE) {
            return AddOfflinePackResult.Rejected("自选离线包需升级 Pro 解锁")
        }
        val preset = store.presetPlanIds()
        if (planId in preset) {
            return AddOfflinePackResult.Rejected("该计划已包含在预置离线包中")
        }
        store.setCustomPlanIds(store.customPlanIds() + planId)
        return AddOfflinePackResult.Added
    }

    fun removeCustomPlan(planId: Int) {
        store.setCustomPlanIds(store.customPlanIds() - planId)
    }

    /** 会员到期/回落 Free 时自动清理非预置自选离线包；返回是否执行了清理。 */
    suspend fun syncForCurrentTier(): Boolean {
        if (entitlementProvider.currentTier() != Tier.FREE) return false
        val preset = store.presetPlanIds().toSet()
        val current = store.customPlanIds()
        val retained = current.filter { it in preset }
        if (retained.size != current.size) {
            store.setCustomPlanIds(retained)
            return true
        }
        return false
    }
}
