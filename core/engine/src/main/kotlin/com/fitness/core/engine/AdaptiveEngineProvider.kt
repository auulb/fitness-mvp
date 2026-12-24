package com.fitness.core.engine

/**
 * 默认引擎开关（由 docs/engine-benchmark.md 实测数据决定）。
 * 仅当 Rust 同时满足单次 <50ms 且端到端快 Kotlin 1.5x 以上时才设为 true。
 */
object AdaptiveEngineDefaults {
    const val USE_RUST_ENGINE: Boolean = false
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
        return runCatching { rustEngineProvider() }.getOrNull() ?: kotlinEngine
    }

    fun activeEngineTag(): String = currentEngineTagName()

    private fun currentEngineTagName(): String =
        if (useRustEngine) "rust" else "kotlin"
}
