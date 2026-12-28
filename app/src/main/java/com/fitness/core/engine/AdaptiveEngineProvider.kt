package com.fitness.core.engine

import java.util.logging.Logger

/**
 * 默认引擎开关（由 docs/engine-benchmark.md 实测数据决定）。
 * 仅当 Rust 同时满足单次 <50ms 且端到端快 Kotlin 1.5x 以上时才设为 true。
 */
object AdaptiveEngineDefaults {
    const val USE_RUST_ENGINE: Boolean = false
}

/**
 * Rust 引擎运行时故障兜底包装：捕获 Exception 与 LinkageError（如 .so 缺失/ABI 不符抛出的 UnsatisfiedLinkError），
 * 自动回退到 Kotlin 参考实现并打警告日志；严重 JVM 错误（OOM 等）不拦截。
 */
class FallbackAdaptiveEngine(
    private val primary: AdaptiveEngine,
    private val fallback: AdaptiveEngine,
    private val logger: (String, Throwable) -> Unit = { msg, err ->
        Logger.getLogger("AdaptiveEngine").warning("$msg: ${err.javaClass.simpleName}: ${err.message}")
    },
) : AdaptiveEngine {
    override fun generatePlan(request: AdaptivePlanRequest, seed: Long): AdaptivePlan =
        runOrFallback("generatePlan") { primary.generatePlan(request, seed) }
            ?: fallback.generatePlan(request, seed)

    override fun adjustNextWeek(
        request: AdaptivePlanRequest,
        lastWeek: WeekCompletionSummary,
        currentPlan: AdaptivePlan,
        seed: Long,
    ): AdaptivePlan =
        runOrFallback("adjustNextWeek") { primary.adjustNextWeek(request, lastWeek, currentPlan, seed) }
            ?: fallback.adjustNextWeek(request, lastWeek, currentPlan, seed)

    private inline fun <T> runOrFallback(op: String, block: () -> T): T? = try {
        block()
    } catch (t: Throwable) {
        if (t is Exception || t is LinkageError) {
            logger("Rust adaptive engine failed during $op, falling back to Kotlin engine", t)
            null
        } else {
            throw t
        }
    }
}

/**
 * 引擎选择器：对外统一返回 [AdaptiveEngine] 接口。
 * [useRustEngine] 为 false 时默认走 Kotlin 参考实现；为 true 时优先 Rust（不可用时安全回退 Kotlin）。
 * [rustEngineProvider] 为惰性工厂，保证默认 Kotlin 时不会触发 Rust .so 加载。
 */
class AdaptiveEngineProvider(
    private val kotlinEngine: AdaptiveEngine = KotlinAdaptiveEngine(),
    private val rustEngineProvider: () -> AdaptiveEngine? = { null },
    val useRustEngine: Boolean = AdaptiveEngineDefaults.USE_RUST_ENGINE,
) {
    fun currentEngine(): AdaptiveEngine {
        if (!useRustEngine) return kotlinEngine
        val rust = runCatching { rustEngineProvider() }.getOrNull() ?: return kotlinEngine
        return FallbackAdaptiveEngine(primary = rust, fallback = kotlinEngine)
    }

    fun activeEngineTag(): String = currentEngineTagName()

    private fun currentEngineTagName(): String =
        if (useRustEngine) "rust" else "kotlin"
}
