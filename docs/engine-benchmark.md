# T07 自适应计划引擎基准实测与默认引擎决策（ADR-0002 / 规格 8.3）

## 结论

**默认启用 Kotlin 实现（`AdaptiveEngineDefaults.USE_RUST_ENGINE = false`）**。

Rust 引擎与 Kotlin 参考实现实现完全相同的 `AdaptiveEngine` 接口，同 seed 同输入下两端选入的动作 ID 序列、每周训练日数与周总组数完全一致；单次生成耗时远低于 50ms 预算（Rust UniFFI 端到端约 0.24ms），但**未达到比 Kotlin 快 1.5–2x 的启用条件**（在宿主 JVM 对照中 Rust FFI 调用因 JNA 跨边界拷贝与 JSON 序列化反而比纯 JVM Kotlin 慢约一个数量级）。按 ADR-0002 与票据规则回退默认 Kotlin；Rust `.so` 正常随包内置并仅在真正调用 Rust 引擎时懒加载。

## 基准方法与环境

- 测量时间：2026-12-25。
- 测量端：macOS arm64 宿主（Apple Silicon），Temurin JDK 17.0.20.1 JVM。
- Kotlin 端：`KotlinAdaptiveEngine`（JVM 字节码，经 JIT 预热）。
- Rust 端：UniFFI 0.33.0 生成 Kotlin JNA 绑定 → 宿主 release 动态库 `libfitness_engine_rust.dylib`（`opt-level=3, lto="thin", codegen-units=1, panic="unwind"`）→ `RustAdaptiveEngine`（含 kotlinx.serialization 请求/响应 JSON 编解码 + JNA RustBuffer 跨边界拷贝的真实端到端 FFI 调用）。
- 固定输入：`AdaptiveGoal.MUSCLE_GAIN`、新手、可用器械 `徒手/哑铃/器械`（54 个动作候选）、`daysPerWeek = 4`、`sessionMinutes = 60`、`weeks = 4`、固定 `seed = 2026`。
- 流程：两端各**预热 50 次**（含 generate 与 generate+adjust）；随后 **3 轮 × 200 次**（共每端 600 个样本），逐次交替且轮换先后顺序（奇偶轮/次交换 K-R 与 R-K 顺序）以减轻热节流与 JIT 偏差；每次调用用 `System.nanoTime()` 单独计时。
- 复现命令：
  - JVM 端到端基准（写 `engine/rust/build/reports/engine-benchmark.json`）：
    `./gradlew :engine:rust:testDebugUnitTest`（自动交叉/宿主构建 Rust release dylib、生成 UniFFI Kotlin 绑定并经 JNA 真调用 `.dylib`）
  - Rust 纯内部无 FFI 对照（示例程序）：
    `cd engine/rust && cargo run --release --example bench_native`

## 实测数字（ms）

| 口径 | 均值 (ms) | P50 (ms) | P95 (ms) | 最小–最大 (ms) |
|---|---:|---:|---:|---:|
| Kotlin `generatePlan`（JVM 端到端） | **0.0214** | 0.0170 | 0.0549 | 0.0115 – 0.0861 |
| Rust UniFFI JNA `generatePlan`（FFI 端到端） | **0.2434** | 0.2046 | 0.3292 | 0.1828 – 0.7117 |
| Kotlin `generatePlan + adjustNextWeek` | **0.0441** | 0.0320 | 0.1047 | 0.0216 – 1.5720 |
| Rust UniFFI JNA `generatePlan + adjustNextWeek` | **0.5459** | 0.4310 | 0.7991 | 0.3740 – 1.7374 |
| 参考：Rust 纯内部 release（无 FFI / 无 JSON，600 次均值） | 0.1038 | — | 0.1489 | — |
| 参考：Rust 纯内部 release `generate + adjust`（无 FFI / 无 JSON） | 0.1843 | — | 0.2647 | — |

判定：
- `< 50ms`：Kotlin 与 Rust 两端在 generate 及 generate+adjust 上均**远小于 50ms**（最大 P95 约 0.80ms）。
- `快 1.5–2x`：**不满足**。Rust UniFFI 端到端均值约为 Kotlin 的 0.088x（慢约 11.4x）；即使纯 Rust 内部计算（无 FFI）在宿主上也约为 0.104ms，慢于 JIT 后 JVM Kotlin 的 0.021ms。本问题的候选规模仅 80 动作、输出约 4×4×4 个计划项，Kotlin 直接内存计算极快，而跨边界序列化/拷贝固定开销占优。
- 后续若上线 Android 真机需复核：真机 ART 解释/JIT 特性不同，可在 `:engine:rust` 现有 `微基准` 测试接缝上改为 Android Instrumentation 复测；切换开关只需改 `AdaptiveEngineDefaults.USE_RUST_ENGINE`（或通过 Hilt 注入 `AdaptiveEngineProvider` 时传 `useRustEngine = true`），`AdaptiveEngine` 接口不变。

## 包体与交叉编译集成说明

- Android 目标 `aarch64-linux-android`（仅 `arm64-v8a`）release `.so`：`libfitness_engine_rust.so` 大小 **554,024 字节（≈ 541 KB，strip 后）**，远低于 ADR-0002 的 ≤1.5–2 MB 预算增量。
- 交叉编译未使用 cargo-ndk，也未提交机器绝对路径 `.cargo/config.toml`：`:engine:rust` 的 Gradle `Exec` task（`buildRustAndroidRelease`）通过环境变量 `CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER` 指向 NDK `aarch64-linux-android24-clang`（路径由 `ANDROID_HOME` / `local.properties` 的 `sdk.dir` 动态解析，NDK 版本 26.3.11579264，API 24）。
- UniFFI 0.33.0 Kotlin 绑定在构建期生成到模块 `build/generated/uniffi`（包名 `uniffi.fitness_engine_rust`），通过本机 debug dylib 提取宏元数据生成（`uniffi-bindgen` 以 Cargo feature `bindgen-cli` 独立编译，避免把 clap/askama 等 CLI 依赖交叉编进 Android `.so`）。
- `.so` 复制到 `build/generated/rustJniLibs/arm64-v8a/` 并挂入模块 `jniLibs.srcDir`，Gradle 声明了输入输出实现增量跳过 cargo。
- 懒加载：应用启动（`Application.onCreate` / 类静态初始化）不加载 `.so`；默认 Kotlin 引擎时 Hilt `Lazy<RustAdaptiveEngine>` 不实例化 Rust 引擎；即便实例化 `RustAdaptiveEngine` 也不触发加载，UniFFI 生成的 `UniffiLib` 对象在第一次 FFI 方法调用时才初始化并加载库。
- `cargo test`（Rust 契约测试 4 项）与宿主 dylib JVM 单测（UniFFI 真 FFI 契约/跨语言一致性/微基准 3 项）均通过。
