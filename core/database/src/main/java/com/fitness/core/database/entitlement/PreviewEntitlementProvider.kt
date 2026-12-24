package com.fitness.core.database.entitlement

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** 默认本地预览档位源：默认 FREE，可通过 [setPreviewTier] 切换预览档位，T05 替换绑定后自动失效。 */
@Singleton
class PreviewEntitlementProvider @Inject constructor() : EntitlementProvider {
    private val tierState = MutableStateFlow(Tier.FREE)

    val previewTier: Tier
        get() = tierState.value

    override suspend fun currentTier(): Tier = tierState.value

    override fun observeTier(): Flow<Tier> = tierState

    fun setPreviewTier(tier: Tier) {
        tierState.value = tier
    }

    fun setTier(tier: Tier) = setPreviewTier(tier)
}
