# ADR-0002: 客户端原生 Kotlin/Compose 为主，Rust 仅承接 Max 自适应计划引擎

日期：2026-12-24
状态：已接受

## 背景

项目最高优先级工程偏好为「性能最大化」，用户希望评估 Rust 的作用。调研（`research/android-rust-integration`）表明：UniFFI 0.33 已稳定可用但跨边界有序列化拷贝开销；Room 是 Android 本地数据库与迁移的最佳单一所有者；Slint/Dioxus 等纯 Rust UI 接入微信/支付宝官方 AAR SDK、推送深链与原生生命周期成本高。

## 决策

- 客户端 UI 与业务外壳使用 **Kotlin + Jetpack Compose（Material 3）+ Hilt + Room + Retrofit/OkHttp + Coil**，Room 为唯一本地数据库所有者，严禁 Rust/SQLite 双数据源。
- Rust 只承接 **Max 自适应计划引擎**（计划生成、周期化约束校验、周度强度调整算法），通过 **UniFFI（默认 JNA 后端）** 暴露纯函数接口。
- Rust 库采用首帧后懒加载（禁止在 `Application.onCreate` 主线程无条件 `System.loadLibrary`），release profile 使用 `lto="thin", strip="symbols", panic="unwind"`，release 包仅内置 `arm64-v8a`。
- 上线前以 Kotlin 实现同接口作为基准对照：Rust 引擎端到端耗时须快 1.5–2x 且单次生成 <50ms；不达标则默认回退 Kotlin 实现，对外接口不变。

## 后果

- 正面：保住原生交互与 SDK 兼容性，同时把最重计算放到 Rust；包体与冷启动增量可控（预算 ≤1.5–2 MB）。
- 代价：需维护 Kotlin 与 Rust 两侧 FFI 构建链（cargo-ndk + UniFFI 生成绑定）及 CI 交叉编译环境。
