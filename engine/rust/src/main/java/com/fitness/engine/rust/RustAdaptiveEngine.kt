package com.fitness.engine.rust

import com.fitness.core.engine.AdaptiveEngine
import com.fitness.core.engine.AdaptivePlan
import com.fitness.core.engine.AdaptivePlanJson
import com.fitness.core.engine.AdaptivePlanRequest
import com.fitness.core.engine.EngineException
import com.fitness.core.engine.WeekCompletionSummary
import uniffi.fitness_engine_rust.adjustNextWeek
import uniffi.fitness_engine_rust.generatePlan
import javax.inject.Inject

/**
 * 基于 UniFFI 0.33 JNA 绑定的 Rust 引擎实现。
 * 懒加载说明：构造本类不会加载任何 .so；UniFFI 生成的 UniffiLib 对象仅在第一次真正
 * 调用 generatePlan / adjustNextWeek 时初始化并加载 libfitness_engine_rust.so。
 */
class RustAdaptiveEngine @Inject constructor() : AdaptiveEngine {

    private val json = AdaptivePlanJson.json

    override fun generatePlan(request: AdaptivePlanRequest, seed: Long): AdaptivePlan {
        val requestJson = json.encodeToString(AdaptivePlanRequest.serializer(), request)
        return try {
            val resultJson = generatePlan(requestJson, seed)
            json.decodeFromString(AdaptivePlan.serializer(), resultJson)
        } catch (e: uniffi.fitness_engine_rust.EngineException) {
            throw EngineException(e.message ?: "Rust 引擎返回输入错误", e)
        } catch (e: EngineException) {
            throw e
        } catch (e: Exception) {
            throw EngineException("Rust 引擎 FFI 调用失败: ${e.message}", e)
        }
    }

    override fun adjustNextWeek(
        request: AdaptivePlanRequest,
        lastWeek: WeekCompletionSummary,
        currentPlan: AdaptivePlan,
        seed: Long,
    ): AdaptivePlan {
        val requestJson = json.encodeToString(AdaptivePlanRequest.serializer(), request)
        val lastWeekJson = json.encodeToString(WeekCompletionSummary.serializer(), lastWeek)
        val currentPlanJson = json.encodeToString(AdaptivePlan.serializer(), currentPlan)
        return try {
            val resultJson = adjustNextWeek(requestJson, lastWeekJson, currentPlanJson, seed)
            json.decodeFromString(AdaptivePlan.serializer(), resultJson)
        } catch (e: uniffi.fitness_engine_rust.EngineException) {
            throw EngineException(e.message ?: "Rust 引擎返回调整错误", e)
        } catch (e: EngineException) {
            throw e
        } catch (e: Exception) {
            throw EngineException("Rust 引擎 FFI 调整调用失败: ${e.message}", e)
        }
    }
}
