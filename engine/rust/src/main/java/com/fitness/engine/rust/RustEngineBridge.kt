package com.fitness.engine.rust

/**
 * Rust UniFFI 引擎桥接占位模块。
 * T07 在此接入 UniFFI 生成的 Kotlin 绑定与 cargo-ndk arm64-v8a .so（JNA @aar 已配置）。
 * 注意：库加载必须懒加载，禁止在 Application.onCreate 主线程无条件 System.loadLibrary。
 */
object RustEngineBridge {
    const val ABI_FILTER: String = "arm64-v8a"
}
