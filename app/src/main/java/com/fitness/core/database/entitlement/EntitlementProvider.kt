package com.fitness.core.database.entitlement

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * 订阅权益来源抽象（T02 本地预览，T05 由 :feature:billing 提供真实实现替换）。
 */
interface EntitlementProvider {
    suspend fun currentTier(): Tier

    /** 默认实现仅发射一次当前档位；支持实时权益源覆写该方法以主动推送档位变化。 */
    fun observeTier(): Flow<Tier> = flow { emit(currentTier()) }
}
