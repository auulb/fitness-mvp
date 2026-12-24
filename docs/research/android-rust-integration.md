# 调研：安卓 Kotlin 与 Rust 高性能集成方案与工具链

- 日期：2026-12-24
- 对应事项：`auulb/fitness-mvp` Issue #4
- 分支：`research/android-rust-integration`
- 业务约束：国内安卓 App，最高工程优先级为「性能最大化」（见仓库 `AGENTS.md`）。基线为 Kotlin + Jetpack Compose 原生 UI 壳，Rust 只承接计算密集与确需跨端复用的核心。
- 调研方法：只采信官方文档、官方仓库源码/tag/release、crates.io API 与 Google Maven/官方 release notes；所有关键判断附一手链接。本报告中的**包体积增量区间、FFI 单次耗时区间和性能收益阈值是工程预算/待验证假设**，不是官方保证值，必须由第 4 节原型基准实测确认。

---

## 0. 执行摘要（供后续票据直接做决策）

1. **首发主 UI 坚持 Kotlin + Jetpack Compose，不用纯 Rust UI 作主界面。** Rust 适合放在「训练计划约束求解/周期化规则校验、批量统计聚合、跨端一致性业务规则、密集缓冲区处理」之后；Compose、Activity/生命周期、权限、导航、Room CRUD、微信/支付宝/推送等仍留在 Kotlin 层。Slint 虽能跑在 `NativeActivity` 上，Dioxus mobile 主力是 WebView，Makepad 是自绘 GPU runtime，三者都无法消除国内 SDK 强依赖 Android `Activity`/`Service`/Manifest 回调的桥接成本（见 [Slint Android 文档](https://docs.slint.dev/latest/docs/slint/guide/platforms/mobile/android/) 等，完整链接见 3.4 节）。
2. **FFI 首选 UniFFI `0.33.0`（默认 JNA direct mapping 后端），手写 JNI（`jni-rs 0.22.5`）作为热路径对照组。** UniFFI 维护活跃（crates.io 最新稳定 `0.33.0`，2026-11-25 发布），但尚未 1.0；默认 Kotlin 生成物仍用 JNA direct mapping，0.33.0 新增的 `uniffi-bindgen-kotlin-jni` 是**实验性**后端，建议只做原型对比，不作 MVP 默认依赖（[tags](https://github.com/mozilla/uniffi-rs/tags)、[crates.io uniffi](https://crates.io/crates/uniffi)、[CHANGELOG](https://github.com/mozilla/uniffi-rs/blob/main/CHANGELOG.md)）。
3. **FFI 成败主要不在空函数调用，而在数据封送和批大小。** UniFFI 的 `String`/`ByteArray`/`List<Record>` 跨 C ABI 走序列化 buffer 并发生分配/复制；`&[u8]` 对 direct `ByteBuffer` 的零拷贝借用仅限同步参数。规则：**按批调用，使「跨界+封送」占总计算耗时 <5%–10%，单次 Rust 批量任务以 ≥1 ms 起步设计**，严禁逐组训练、逐 set、逐行调用 FFI（[UniFFI internals](https://mozilla.github.io/uniffi-rs/latest/internals/foreign_calls.html)、[types/bytes](https://mozilla.github.io/uniffi-rs/latest/types/bytes.html)）。
4. **持久化单一真相源：国内 Android MVP 用 Kotlin Room 作为唯一 DB 与 migration 所有者，Rust 做无状态/内存计算核心。** 坚决禁止「Rust `rusqlite` 存一份 + Kotlin Room 再存一份」双数据源；也不建议为了未来假设中的 iOS 提前把 MVP 绑到 `rusqlite(bundled)` 或 Room KMP RC 上（[Room](https://developer.android.com/training/data-storage/room)、[Room KMP](https://developer.android.com/kotlin/multiplatform/room)、[rusqlite](https://github.com/rusqlite/rusqlite)）。
5. **Rust 工具链选型：用 Gradle `Exec` 包装 `cargo-ndk 4.1.2` 为默认方案。** 输出到 `build/` 下 variant 专属 `jniLibs` 目录，不写源码目录；Mozilla `rust-android-gradle` 并未停更（`0.11.0` 要求 AGP 9+/Gradle 9.1+，AGP 8 用 `0.10.0`），但版本与 AGP 耦合，原型优先显式 `Exec` 方案（[cargo-ndk](https://github.com/bbqsrc/cargo-ndk)、[rust-android-gradle](https://github.com/mozilla/rust-android-gradle)）。
6. **ABI 与国内渠道：** release 主包 `abiFilters` 只放 `arm64-v8a`；`armeabi-v7a` 仅在明确支持 32 位老机时单独出渠道包；`x86_64` 仅 debug/模拟器；`x86` 不发布。这样也符合 Google Play 64 位约束（若上架海外 Play）与 NDK 打包规则（[NDK ABIs](https://developer.android.com/ndk/guides/abis)、[64-bit](https://developer.android.com/distribute/best-practices/develop/64-bit)、[ABI filters](https://developer.android.com/ndk/guides/abis)）。
7. **包体积与冷启动：** release 推荐 `opt-level = 3` + `lto = "thin"` + `codegen-units = 1` + `strip = "symbols"` + `panic = "unwind"`。**Android Rust 默认支持 unwind，`panic="abort"` 在 Android 也能链接，但它会让 UniFFI/jni-rs 的 `catch_unwind` 兜底失效、panic 直接杀进程，首发不建议开。** 只在原型实测证明收益后再对比 `opt-level="s"/"z"`、`lto="fat"`、`panic="abort"`（[Cargo profiles](https://doc.rust-lang.org/cargo/reference/profiles.html)、[Rust panic](https://doc.rust-lang.org/reference/panic.html)、[Android target](https://doc.rust-lang.org/rustc/platform-support/android.html)）。不要在 `Application.onCreate` 主线程无条件 `System.loadLibrary`；非首屏必需时在首帧后工作线程 lazy 加载，首屏必需时分别测 `loadLibrary` 与首次 FFI 初始化耗时并打 trace section。
8. **基准体系：** 端到端用 Jetpack Macrobenchmark `1.5.0`（TTID/TTFD、FrameTimingMetric、TraceSectionMetric、Baseline Profiles）；Kotlin 纯函数与全链路 JNI 往返用 Microbenchmark `1.5.0`（真机 ART，不用桌面 JMH 代替）；Rust 内核用 Criterion.rs `0.8.2` **交叉编译后推送到真机执行**。同时警惕国内渠道 Baseline Profile 已知限制（见 4.2.5）。

---

## 1. 核验后的版本与维护状态（2026-12-24 查询）

| 组件 | 核验版本 / 状态 | 一手来源与说明 |
|---|---|---|
| UniFFI | `0.33.0` 最新稳定（crates.io `max_stable_version=0.33.0`，`updated_at=2026-11-25`；CHANGELOG 标 2026-11-20，tag 提交 2026-11-25）。近几次：0.32.2（2026-09-22）、0.32.1（2026-09-08）、0.32.0（2026-06-30） | [crates.io uniffi](https://crates.io/crates/uniffi)、[GitHub tags](https://github.com/mozilla/uniffi-rs/tags)、[CHANGELOG.md](https://github.com/mozilla/uniffi-rs/blob/main/CHANGELOG.md)。GitHub Releases 页为空，仓库用 git tag 发版；Mozilla Firefox mobile 生产使用，README 称 production-ready，但未达 1.0，升级高级特性可能 break。 |
| UniFFI Kotlin JNI 后端 | `uniffi-bindgen-kotlin-jni` / runtime `0.33.0`，官方标为实验性 | [crates.io](https://crates.io/crates/uniffi-bindgen-kotlin-jni)、[CHANGELOG](https://github.com/mozilla/uniffi-rs/blob/main/CHANGELOG.md)。官方基准报告提升显著，但代码很新。 |
| JNA | UniFFI 要求 `>= 5.12.0` 且用 `@aar`；JNA 官方 README 当前版本 `5.19.1` | [UniFFI kotlin/gradle](https://mozilla.github.io/uniffi-rs/latest/kotlin/gradle.html)、[JNA](https://github.com/java-native-access/jna)。原型可先固定 UniFFI 文档基线 `5.12.0` 验证，再单独测试升级 JNA。 |
| `jni`（jni-rs） | `0.22.5`（crates.io 2026-12-15 更新） | [crates.io jni](https://crates.io/crates/jni)、[GitHub jni-rs/jni-rs](https://github.com/jni-rs/jni-rs)（正确组织是 `jni-rs`，不是 `rust-mobile`）。 |
| `cargo-ndk` | `4.1.2`（2025-08-09） | [crates.io cargo-ndk](https://crates.io/crates/cargo-ndk)、[README](https://github.com/bbqsrc/cargo-ndk)。 |
| Mozilla `rust-android-gradle` | `0.11.0`（2026-11-16），要求 AGP 9+ / Gradle 9.1+；AGP 8 用 `0.10.0`。仓库未归档 | [GitHub releases](https://github.com/mozilla/rust-android-gradle/releases)、[README](https://github.com/mozilla/rust-android-gradle)。 |
| `cargo-ndk-android-gradle`（willir） | README 0.3.4，最后提交 2021-02-16，严重过时 | [GitHub](https://github.com/willir/cargo-ndk-android-gradle)。不建议用于新项目。 |
| Android Rust target | Tier 2、`std`、ELF，默认支持所用 NDK 的 API levels | [rustc Android platform support](https://doc.rust-lang.org/rustc/platform-support/android.html)。targets：`aarch64-linux-android`、`armv7-linux-androideabi`、`x86_64-linux-android` 等。 |
| `rusqlite` | README 当前示例 `0.44.0`；`bundled` 编译内置 SQLite 3.55.0（`libsqlite3-sys 0.41.0`） | [rusqlite README](https://github.com/rusqlite/rusqlite)。 |
| Room / Room KMP | Android Room 官方页稳定版 `3.0.3`（`androidx.room3`）；Room KMP 官方页示例 `androidx.room3` `3.1.0-rc01` + `androidx.sqlite:sqlite-bundled:2.7.1`（RC 预发布） | [Room](https://developer.android.com/training/data-storage/room)、[Room KMP](https://developer.android.com/kotlin/multiplatform/room)。 |
| SQLDelight | 插件及 `android-driver` 示例版本 `2.4.0` | [SQLDelight Android 文档](https://sqldelight.github.io/sqldelight/2.4.0/android_sqlite/)。 |
| Slint | crates.io `1.19.1`（2026-11-24）；Android 文档 feature `backend-android-activity-06` | [crates.io slint](https://crates.io/crates/slint)、[Slint Android](https://docs.slint.dev/latest/docs/slint/guide/platforms/mobile/android/)。 |
| Dioxus | crates.io `0.7.10`（2026-07-30）；预发布 `0.8.0-alpha.4`（2026-11-27） | [crates.io dioxus](https://crates.io/crates/dioxus)、[Dioxus 0.7 mobile](https://dioxuslabs.com/learn/0.7/guides/platforms/mobile/)。 |
| Makepad | `makepad-widgets` crates.io `1.0.0`（2025-05-13）；git main 活跃演进 | [GitHub makepad](https://github.com/makepad/makepad)、[crates.io](https://crates.io/crates/makepad-widgets)。 |
| Macrobenchmark / Microbenchmark | `1.5.0` 稳定版（2026-09-09）；`1.6.0-alpha04` 为预发布 | [Benchmark release notes](https://developer.android.com/jetpack/androidx/releases/benchmark)。 |
| ProfileInstaller / Baseline Profile Gradle 插件 | ProfileInstaller 稳定版 `1.4.1`；Baseline Profile Gradle 插件 `androidx.baselineprofile` 最新稳定 `1.5.0`（Google Maven `androidx.baselineprofile.gradle.plugin` / `benchmark-baseline-profile-gradle-plugin` 已核实 `1.5.0`）；官方最低稳定组合 Macrobenchmark `1.5.0` + ProfileInstaller `1.4.1` | [ProfileInstaller release](https://developer.android.com/jetpack/androidx/releases/profileinstaller)、[Baseline Profiles overview](https://developer.android.com/topic/performance/baselineprofiles/overview)、[Google Maven group-index](https://dl.google.com/dl/android/maven2/androidx/baselineprofile/group-index.xml)。 |
| Compose runtime-tracing | 官方示例 `1.13.1`（BOM `2026.12.00`）；recomposition tracing 需 >=`1.13.0` | [Composition tracing](https://developer.android.com/develop/ui/compose/tooling/tracing)。 |
| Criterion.rs | crates.io 最新稳定 `0.8.2`（2026-02-04）。注意官网 book getting started 示例仍写 `"0.3"`，命令行页随开发版更新，实测时先 `--help` 核对参数 | [crates.io criterion](https://crates.io/crates/criterion)、[Criterion book](https://bheisler.github.io/criterion.rs/book/getting_started.html)、[CLI options](https://bheisler.github.io/criterion.rs/book/user_guide/command_line_options.html)。 |

---

## 2. FFI 方案对比与接入细节

### 2.1 UniFFI 架构现状：默认 JNA direct mapping，JNI 后端尚属实验

- **默认 Kotlin 后端仍是 JNA**：生成模板使用 JNA **direct mapping**（`external fun` + `Native.register(...)`），不是 interface mapping；`UniffiLib` 初始化块触发 `Native.register`、contract version 和逐函数 checksum 校验。UniFFI 生成的初始化函数可在 Kotlin 侧调用 `uniffiEnsureInitialized()` 提前触发（或延后到后台线程提前触发），避免第一次业务调用混入初始化耗时。来源：[UniFFI Kotlin configuration](https://mozilla.github.io/uniffi-rs/latest/kotlin/configuration.html)、[生成模板源码仓库](https://github.com/mozilla/uniffi-rs)（`NamespaceLibraryTemplate.kt`）。
- **0.33.0 JNA 性能改进**：call status 不再每次跨 FFI 分配 JNA `Structure`，改为可复用线程本地缓冲区，仅失败路径分配 `Structure`，降低 primitive/object 调用固定开销（[CHANGELOG](https://github.com/mozilla/uniffi-rs/blob/main/CHANGELOG.md)）。
- **0.33.0 实验 JNI 后端 `uniffi-bindgen-kotlin-jni`**：官方 CHANGELOG/README 称基准提升明显，长期维护潜力优于 JNA，但明确要求谨慎使用。限制差异：UDL 递归类型不支持；存对象的 record/enum 不再实现 `Disposable` 而由 GC 释放。接入方式与默认后端不同（顶层 crate 加 `uniffi-bindgen-kotlin-jni-runtime` 依赖、`uniffi-bindgen-kotlin-jni` build-dependency 并在 `build.rs` 调 `generate_scaffolding()`，用 `bindings` 生成 Kotlin）。原型可把它列为第 5 组对照，但 MVP 默认不押注。
- **JNA 依赖必须是 AAR**：
  ```kotlin
  dependencies {
      implementation("net.java.dev.jna:jna:5.12.0@aar") // 若升级 JNA，保持 @aar 并重新验证
      implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.6.4")
  }
  ```
  漏掉 `@aar` 会拉入普通 jar，缺 Android 所需的 `libjnidispatch.so`，运行时报 `UnsatisfiedLinkError`（[UniFFI kotlin/gradle](https://mozilla.github.io/uniffi-rs/latest/kotlin/gradle.html)）。

### 2.2 Kotlin 类型映射与序列化代价

官方来源：[records](https://mozilla.github.io/uniffi-rs/latest/types/records.html)、[enumerations](https://mozilla.github.io/uniffi-rs/latest/types/enumerations.html)、[builtin_types](https://mozilla.github.io/uniffi-rs/latest/types/builtin_types.html)、[bytes](https://mozilla.github.io/uniffi-rs/latest/types/bytes.html)、[errors](https://mozilla.github.io/uniffi-rs/latest/types/errors.html)、[lifetimes](https://mozilla.github.io/uniffi-rs/latest/kotlin/lifetimes.html)。

| Rust 侧 | Kotlin 侧 | 开销与边界限制 |
|---|---|---|
| `#[derive(uniffi::Record)] struct` | `data class`（默认可变 `var`；`generate_immutable_records = true` 改 `val`；支持字段默认值） | 字段须为 owned 类型；record 内持有对象引用需 `Arc<T>`；不可直接递归同一 record；不支持构造函数。**Record 方法每次调用按值复制整个 record**。 |
| 无载荷 enum | `enum class` | 枚举方法也按值复制整个 enum。 |
| 带载荷 enum | `sealed class`（无字段分支为 `object`，带字段为 `data class`） | 递归用 `Box`；复杂分支跨 FFI 走 buffer 序列化。 |
| `Option<T>` | `T?`（默认 `= null`） | 通过 buffer 编码 option tag。 |
| `Vec<T>` | `List<T>` | 逐项编码进 `RustBuffer`，Kotlin 侧再逐条构造对象；**大批 `List<Record>` 的主要成本是分配、序列化/反序列化和 GC，而不是 C 调用本身**。 |
| `Vec<u8>` / UDL `bytes` | `ByteArray` | `FfiConverterByteArray` 读写长度前缀 + 字节内容，**跨 FFI 有拷贝**。适合批量块传输，仍要避免每次调用反复分配大数组。 |
| `&[u8]`（UDL `[ByRef] bytes`，0.32+） | `java.nio.ByteBuffer` | **必须是 direct ByteBuffer**（`ByteBuffer.allocateDirect`），范围取 `position()` 到 `limit()`；非 direct 抛 `IllegalArgumentException`。仅允许 foreign→Rust 的同步参数位置借用，不能存入结构体、跨调用保存、用于 async 或作为返回值。0.33.0 新增同步 `&mut [u8]`（`[ByMutRef]`）可写 direct ByteBuffer（同样不可 async）。 |
| `HashMap` / `HashSet` | `Map` / `Set` | 逐项序列化，复杂 key/value 时成本高；热路径不如扁平 primitive 数组。 |
| 对象 interface / trait object | Kotlin class / interface，底层 `void*` handle | 句柄调用；Kotlin 包装对象实现 `Disposable`/`AutoCloseable`（有 `close()`/`destroy()`/`.use {}`），Cleaner 仅兜底。列表/Map 中若嵌套对象句柄，须逐项关闭，避免 native 对象泄漏；注意 Rust/Kotlin 对象相互强引用形成环导致泄漏。 |
| `Result<T, E>` | 成功返回 `T`，`Err` 抛 Kotlin 异常 | `E` 须为 enum 并实现 `std::error::Error`（推荐 `thiserror`）；`anyhow::Error` 不能直接导出，需自定义错误枚举 + `From` 转换。 |

**序列化机制**：UniFFI 在 C ABI 上对 `String`、`bytes`、`Option`、`sequence`、`record`、`map`、`enum` 等复杂类型通过 `RustBuffer` 以自定义定长/大端格式 lifting/lowering；primitive 数值直接 cast。因此原型传输格式对比至少包含三组：
1. `List<TrainingRecord>`（UniFFI Record 列表，最省事但序列化最重）；
2. 扁平 `IntArray`/`FloatArray`（字段结构固定、可预测、原生数组复制）；
3. direct `ByteBuffer` + `&[u8]` / `&mut [u8]` 零拷贝同步借用（可配合 Rust 侧自定义紧凑布局，但需 Kotlin 侧编码成本纳入端到端测量）。

### 2.3 suspend / 异步、取消与回调

来源：[UniFFI futures](https://mozilla.github.io/uniffi-rs/latest/futures.html)、[foreign_traits](https://mozilla.github.io/uniffi-rs/latest/foreign_traits.html)、[callback_interfaces](https://mozilla.github.io/uniffi-rs/latest/types/callback_interfaces.html)、[interfaces](https://mozilla.github.io/uniffi-rs/latest/types/interfaces.html)。

- **Rust async → Kotlin `suspend`**：Rust `async fn`（`#[uniffi::export]`）或 UDL `[Async]` 方法生成 Kotlin `suspend fun`。UniFFI 由 foreign 侧提供 executor 驱动 Rust future 的 poll，Rust 侧不强制依赖特定 event loop；也可按 `async_runtime = "tokio"` 配置特定 runtime 行为。
- **取消必须显式设计**：官方 `futures.md` 明确写明 UniFFI **不直接支持 cancellation**，建议暴露 `cancel()` 方法设置标志位，由 Rust 任务定期检查并返回特定错误。虽然 Kotlin 生成模板使用 `suspendCancellableCoroutine` 并在 finally 释放 future 句柄，但**不能假定协程 `cancel()` 会自动中断正在跑的 Rust CPU 计算**。对 50–300 ms 以上的求解任务，建议接口设计为 `solve(input, cancellation_flag)` 或持有任务句柄提供 `cancelTask(handle)`，并在求解循环每若干节点检查原子布尔值。
- **异步构造限制**：0.32.0 起 Kotlin/Python 的 async primary constructor 会报错拒绝生成，可改用普通工厂对象方法或 `excludes = ["MyObject.new"]`。
- **回调接口（Callback interface）已软弃用**：UDL `callback interface` 在文档中标记为 `(soft) deprecated`，推荐 **foreign traits**（`#[uniffi::export(foreign)]` 或 Rust 导出供 Kotlin 实现 trait）。
  - Kotlin 实现 foreign trait 的函数通常要求 `Send + Sync`；trait 方法参数按值传递（引用参数受限，见上游 issue 讨论）；建议返回 `Result<_, CompatibleError>`，否则 Kotlin 回调抛出的异常可能转成 Rust panic。
  - **性能陷阱**：在 Rust 内层循环里逐元素回调 Kotlin trait，每次都要反向跨 FFI + 可能线程 attach，代价远高于正向调用。应把回调限制在阶段进度（例如每 5% 一次，且放到后台），或者让 Rust 同步算完一次性返回结果。
  - 反方向：当 Rust 持有并 drop 掉一个 Kotlin foreign async future 时，UniFFI 会通过 dropped callback 取消对应的 Kotlin `Job`。

### 2.4 UniFFI 配置、minSdk 与 R8/ProGuard

来源：[Kotlin configuration](https://mozilla.github.io/uniffi-rs/latest/kotlin/configuration.html)、[通用 configuration](https://mozilla.github.io/uniffi-rs/latest/configuration.html)、[kotlin/gradle](https://mozilla.github.io/uniffi-rs/latest/kotlin/gradle.html)、[JNA FAQ](https://github.com/java-native-access/jna/blob/master/www/FrequentlyAskedQuestions.md)。

- `uniffi.toml` 内 Kotlin 段为 `[bindings.kotlin]`（如 `package_name`、`cdylib_name`、`java_8_compatible`）。`cdylib_name` 决定 native 库名，最终加载 `lib<cdylib_name>.so`。
- 全局配置文件用 `[defaults.bindings.kotlin]`、`[crates.<crate>.bindings.kotlin]`；0.32 起全局 config 拒绝旧的扁平格式。0.33 起 Rust package name 与 library name 不同时默认取 library name。
- **minSdk < 28 必查**：0.33.0 起原 `disable_java_cleaner` 更名为 `java_8_compatible`。默认 `false` 会使用 Java 9+ API（如 `java.lang.ref.Cleaner` / Java Cleaner 相关路径），在 Android 上对应 API 28；**minSdk < 28 必须设置**：
  ```toml
  [bindings.kotlin]
  package_name = "com.example.fitness.ffi"
  cdylib_name = "fitness_core"
  java_8_compatible = true # 若 minSdk < 28 必须开启；官方提示有轻微性能代价
  ```
  若 minSdk >= 28，默认 `false` 即可。
- `omit_checksums` 可以省掉初始化时逐函数 checksum 检查，但官方警告仅在构建管线绝对可靠时开启；原型保留默认 `false`（保留检查）。
- 推荐 **proc-macro + library mode**（避免单 UDL 文件 `generate` 路径已标记 deprecated）：
  - Rust：`crate-type = ["cdylib"]`，导出函数用 `#[uniffi::export]`，lib 根部 `uniffi::setup_scaffolding!();`。
  - 构建后生成 Kotlin（在 workspace 根执行）：
    ```bash
    cargo run --features=uniffi/cli --bin uniffi-bindgen generate \
      target/aarch64-linux-android/release/libfitness_core.so \
      --language kotlin --out-dir build/generated/uniffi
    ```
    原型也可用 host 目标编译一次 `dylib`/`cdylib` 供 `uniffi-bindgen` 生成绑定（生成的是接口绑定，不随架构改变），Gradle 任务需声明对 Rust 源码与 `Cargo.lock` 的输入依赖，避免每次构建全量重跑。
- **AGP 集成**：新版 AGP 可用 `androidComponents.onVariants` 配合 `variant.sources.kotlin.addGeneratedSourceDirectory(...)` 把生成目录挂入编译（UniFFI `kotlin/gradle.html` 提供 AGP 9 built-in Kotlin 示例）。若 AGP 8 兼容性更优先，`android.sourceSets` 加生成目录更通用。
- **R8 规则（UniFFI JNA 方案）**：JNA 官方 FAQ 给出基础规则；由于 UniFFI JNA direct mapping 的 `Structure` 依赖反射字段与注解、`Native.register` 绑定 `external fun`，**原型第一版先保守保留生成包**，用 minify release 包跑通后再按 R8 mapping 收窄：
  ```text
  -dontwarn java.awt.*
  -keep class com.sun.jna.* { *; }
  -keep class * extends com.sun.jna.* { *; }
  -keepclassmembers class * extends com.sun.jna.* { public *; }

  # 原型保守保留：与 [bindings.kotlin].package_name 对应，先确保 R8 release/benchmark 包通过，再按 mapping 收窄
  -keep class com.example.fitness.ffi.** { *; }
  ```
  （关键是先保留配置的生成包、JNA `Structure` 子类字段及回调类；验证时开启 R8 full mode 跑 release/benchmark，不能只测 debug。）

### 2.5 手写 JNI / `jni-rs` 对比：开销、样板、错误、体积、混淆

来源：JNA FAQ（[FrequentlyAskedQuestions.md](https://github.com/java-native-access/jna/blob/master/www/FrequentlyAskedQuestions.md)）、Android NDK 官方 [JNI Tips](https://developer.android.com/training/articles/perf-jni)、`jni-rs` [0.22 文档](https://docs.rs/jni/0.22.5/jni/)。

| 维度 | UniFFI 0.33.0（默认 JNA direct mapping） | 手写 JNI（`jni-rs 0.22.5` 或原生 C/JNI） |
|---|---|---|
| 单次跨界开销 | JNA 官方 FAQ：interface mapping 比 custom JNI 慢约一个数量级（约 10x）；**direct mapping 接近 custom JNI，custom JNI 通常还快约 2–3 倍**。FAQ 的「几十/几百微秒」是跨平台历史经验值，**不可直接当作现代 Android 真机绝对值**。原型量级假设（待实测）：primitive 手写 JNI 常在亚微秒至低微秒级，JNA direct mapping 空转也常在低微秒级，复杂 DTO 序列化则可达数十至数百微秒。 | 最快。Android 12+ 已编译托管代码调用参数全部可放寄存器的 `@CriticalNative` 时，官方称开销几乎等同非内联 C/C++ 调用（[JNI Tips](https://developer.android.com/training/articles/perf-jni)）。 |
| 批处理要求 | 核心原则相同：把「跨界+封送」压到总耗时 5%–10% 以下；批次以数百至数千条记录或 ≥1 ms 计算量起步。 | 同左；额外注意 `List<T>` 在 JNI 中逐个 `get` 极慢，应先在 Kotlin 转成 `IntArray`/`FloatArray`/`ByteArray` 或 direct `ByteBuffer`。 |
| Kotlin 类型支持 | `data class`、无载荷 `enum`、带载荷 `sealed class`、`List`、`ByteArray`、Map/Set、Option、异常自动生成。 | Kotlin `data class` 要手写构造器签名 `(Ljava/lang/String;I)V`、field/method ID 缓存与逐字段 set/get；`enum`/`sealed class` 需手动映射 ordinal 或类名；工作量大但完全可控。 |
| 协程 / async | `async fn` 自动生成 `suspend fun`；但取消需自建协议。 | JNI 本身不能返回 Kotlin `suspend`；Kotlin 侧用 `withContext(Dispatchers.Default) { nativeCompute(...) }` 包装阻塞式 native 调用即可（前提 native 不阻塞主线程、不无限占用线程池），复杂异步再手写 callback/future。 |
| 回调 | foreign traits 自动生成；跨边界频率受限。 | 手动 `CallVoidMethod`/`CallObjectMethod`，缓存 `jmethodID`（不需 `NewGlobalRef`）；Rust 工作线程回调 Java 前必须 `attach_current_thread`，不能跨线程共享 `JNIEnv`。 |
| 错误与 panic | Rust `Result<T, E>` → Kotlin 异常；unwind 模式下 UniFFI 内部 `catch_unwind` 把 panic 转 FFI 异常。 | `jni` 0.22：`extern "system"` 首参用 `EnvUnowned`，内部 `unowned_env.with_env(|env| -> Result<_, jni::errors::Error> { ... })`（内含 attach guard 与 `catch_unwind`），返回前用 `.resolve::<jni::errors::ThrowRuntimeExAndDefault>()` 把错误或 panic 抛为 Java 异常。若 `panic="abort"` 则直接杀进程，无异常可抛。 |
| 二进制体积 | 需要 JNA AAR 的 DEX + 每个 ABI 的 `libjnidispatch.so` + 生成的 Kotlin 序列化代码 + Rust `lib*.so`；JNA 在运行时 `Native.register` 做符号注册。 | 不需要 JNA jar 和 `libjnidispatch.so`；生成的胶水代码少。手写 `extern "system"` 函数体积小；推荐 `JNI_OnLoad` 中 `env.register_native_methods(...)` 显式注册，减少导出符号和 `dlsym` 查找，并提前发现签名不匹配。 |
| ProGuard / R8 | 需保 JNA 类、`Structure` 字段与 UniFFI 生成类（原型按生成包窄范围 keep 后实测）。 | 承载 `external fun` 的 Kotlin 类/方法声明必须保留（不被 R8 移除/改名，或配合 `RegisterNatives` 同步处理）；方法内逻辑可正常优化。 |
| 适用场景 | MVP 默认：接口演进快、数据模型多、需要 suspend 与错误映射、希望降低维护成本。 | 原型中已证实是瓶颈的 1–3 个窄接口：如大块 `ByteBuffer`/`FloatArray` 输入输出、极高频固定签名内核。可在一个 App 内混用（UniFFI 管主接口 + 单模块手写 JNI 管最热函数），不必全有或全无。 |

**JNI / `@CriticalNative` 安全底线**（[JNI Tips](https://developer.android.com/training/articles/perf-jni)）：
- `@CriticalNative` 自 Android 8 实现、Android 14 起为 CTS 保证公开 API（Android 8–13 可用 `RegisterNatives`）。它**不能接收或返回任何托管对象**（含 `String`、`byte[]`、`ByteBuffer`），也不能是实例方法（带 `this`）；执行期间 GC 不能暂停该线程，因此严禁长耗时、无界 I/O 或长锁。满足纯数值/短计算条件时性能极佳，否则用普通 JNI 或 `@FastNative`（`@FastNative` 允许部分托管参数但仍不能阻塞过久）。
- 循环内 JNI 局部引用及时清理（`PushLocalFrame`/`PopLocalFrame` 或局部 `DeleteLocalRef`；JNI 只保证 16 个 local ref 槽）；跨调用持有的 `jclass`/回调对象用 `GlobalRef` 并在析构时释放。
- `GetByteArrayElements` 可能 pin 也可能复制，必须与 `ReleaseByteArrayElements` 配对；一次性整块拷贝优先用 `GetByteArrayRegion`/`SetByteArrayRegion` 降低出错率。有 pending exception 时禁止继续调用大多数 JNI 函数。
- 原生线程 `AttachCurrentThread` 后若长期常驻可保持 attach，退出前需 `DetachCurrentThread` 或清理 local refs；Java 回调抛异常时立即返回 Rust，不继续调用 JNI。

### 2.6 Rust 接入构建：`cargo-ndk` 与 Gradle 插件

来源：[`cargo-ndk` README](https://github.com/bbqsrc/cargo-ndk)、[Mozilla `rust-android-gradle` README](https://github.com/mozilla/rust-android-gradle)。

命令行基线（`cargo-ndk 4.1.2`）：

```bash
cargo install cargo-ndk --locked # 或 cargo binstall cargo-ndk
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android

# 直接产出 Android 标准 jniLibs/<abi>/lib*.so 布局
cargo ndk -t arm64-v8a -p 26 -o ../app/build/rustJniLibs/release build --release

# 在真机上运行 Rust 单元测试（cargo-ndk 通过 adb 执行）
cargo ndk-test -t arm64-v8a
```

- NDK 探测：自动查找 Android Studio 默认路径下最新 NDK，可用 `ANDROID_NDK_HOME` 覆盖。环境变量支持 `CARGO_NDK_TARGET`、`CARGO_NDK_PLATFORM`、`CARGO_NDK_OUTPUT_PATH`。**Gradle 集成时显式把 platform（`-p` 或 `CARGO_NDK_PLATFORM`）设为 App 的 `minSdk`**，避免 cargo-ndk 默认值与 App `minSdk` 不一致（`minSdk` 设 26 只是示例，按项目真实值改）。
- 链接注意：若遇 Rust 内置 compiler-rt builtins 链接报错加 `--link-builtins`；若依赖链有 C++ 静态库且多个 `.so` 共存，注意 `--link-libcxx-shared` 会引入 `libc++_shared.so` 打包要求（见 3.3.4）。
- Gradle 推荐路线（与 AGP 8/9 解耦、参数透明）：用 `Exec` 输出到 `build/rustJniLibs/<variant>`，再作为 variant `jniLibs.srcDir` 加入。  可照抄骨架（`app/build.gradle.kts`，无需额外 import）：

  ```kotlin
  val minSdkApi = 26 // 改成项目真实 minSdk 数值
  val rustOutRoot = layout.buildDirectory.dir("rustJniLibs")

  android {
      defaultConfig {
          ndk { abiFilters += setOf("arm64-v8a") }
      }
      sourceSets {
          getByName("release") {
              jniLibs.srcDir(layout.buildDirectory.dir("rustJniLibs/release").get().asFile)
          }
          getByName("debug") {
              jniLibs.srcDir(layout.buildDirectory.dir("rustJniLibs/debug").get().asFile)
          }
      }
  }

  val buildRustArm64Release = tasks.register<Exec>("buildRustArm64Release") {
      val outDir = rustOutRoot.get().dir("release").asFile
      val ndkHome = providers.environmentVariable("ANDROID_NDK_HOME").orNull
          ?: providers.environmentVariable("ANDROID_NDK_ROOT").orNull
          ?: error("请设置 ANDROID_NDK_HOME 指向已安装 NDK")
      workingDir = rootProject.file("rust")
      environment("ANDROID_NDK_HOME", ndkHome)
      environment("CARGO_NDK_PLATFORM", minSdkApi.toString())
      commandLine("cargo", "ndk", "-t", "arm64-v8a", "-o", outDir.absolutePath, "build", "--release")
      inputs.dir(rootProject.file("rust/src"))
      inputs.file(rootProject.file("rust/Cargo.toml"))
      if (rootProject.file("rust/Cargo.lock").exists()) inputs.file(rootProject.file("rust/Cargo.lock"))
      outputs.dir(outDir)
  }

  tasks.configureEach {
      if (name.startsWith("mergeRelease") && name.endsWith("JniLibFolders")) {
          dependsOn(buildRustArm64Release)
      }
  }
  ```
  要点：不要把输出写进 `src/main/jniLibs`（污染 Git 且破坏 clean）；`build/` 输出目录不要提交 Git；debug 模拟器若需 `x86_64`，单独建 `buildRustX86_64Debug` 任务并把输出只挂到 debug sourceSet 的对应配置（或 debug 多 target 后仍用 release `abiFilters` 区分打包），同时确保第三方 SDK 的 `.so` ABI 齐全。
- 若团队偏好插件：使用 `org.mozilla.rust-android-gradle.rust-android`，AGP 9+/Gradle 9.1+ 用 `0.11.0`，AGP 8 用 `0.10.0`；`cargo { module = "../rust"; libname = "fitness_core"; targets = ["arm64"]; apiLevel = 26 }`（`targets` 具体字符串写法以对应版本 README 为准），任务 `cargoBuild` 会处理 `jniLibs` merge。Cargo workspace 多 crate 时检查 `targetDirectory` 是否指向 workspace 根 target。

### 2.7 ABI 打包策略（国内渠道）

来源：[NDK ABIs](https://developer.android.com/ndk/guides/abis)、[64-bit 要求](https://developer.android.com/distribute/best-practices/develop/64-bit)、[配置 ABI](https://developer.android.com/ndk/guides/abis)。

- NDK 当前支持的 ABI：`armeabi-v7a`、`arm64-v8a`、`x86`、`x86_64`（`armeabi` 与 MIPS 已在 NDK r17 移除）。`.so` 在 APK 内路径必须为 `lib/<abi>/lib<name>.so`，Package Manager 安装时只提取匹配设备主/次 ABI 的库；Gradle 不配过滤时会打 fat APK。
- **国内多渠道 APK 建议**：
  - **`arm64-v8a`：必需，release 唯一默认 ABI。** 现代国产主流真机均为 arm64，纯 64 位环境也必须依赖它。
  - **`armeabi-v7a`：不进主分发包。** 只有业务明确要覆盖 32 位老机时单独打 32 位 APK 渠道包；且必须检查所有第三方 native SDK（推送、支付、安全加固等）在该 ABI 都有对应 `.so`。
  - **`x86_64`：只进 debug/本地模拟器构建。** Apple Silicon 模拟器也常原生跑 arm64 镜像，按开发机实际需要启用，不进 release。
  - **`x86`：不发布**，仅临时调试 32 位老模拟器时使用。
  - `abiFilters` 与 `cargo ndk -t ...` 的 target 列表必须严格一致，否则会出现「构建了 `.so` 却被 ABI filter 滤掉」或「声明了 ABI 却没编出 `.so`」，在部分机型引发 `UnsatisfiedLinkError`。
  - 若未来上架 Google Play，使用 AAB 自动按设备 ABI 分发，并满足 64 位配对规则（提供 `armeabi-v7a` 必须同时提供 `arm64-v8a`）。

---

## 3. Rust 模块边界、数据库、包体积/冷启动与纯 Rust UI

### 3.1 Rust vs Kotlin/JVM（ART AOT/JIT）：预期与适用阈值

官方 ART 事实：Baseline Profiles 在关键路径做 AOT 预编译，官方称可带来约 **30% 代码速度提升**并减少 JIT 抖动，Startup Profile 还能辅助 DEX 布局（[Baseline Profiles overview](https://developer.android.com/topic/performance/baselineprofiles/overview)、[ART Baseline Profiles](https://developer.android.com/topic/performance/baselineprofiles/art-baseline-profiles)）。因此不能笼统说「Rust 一定比 Kotlin 快几倍」。

| 比较点 | Rust native（LLVM AOT） | Kotlin/JVM（ART） |
|---|---|---|
| 编译与预热 | 安装即 native 机器码，无 JIT 预热、无 JIT 抖动；LTO 可跨 crate 内联。 | 解释/Quickened + JIT + Baseline Profile AOT；冷启动首次跑复杂代码可能未充分 AOT，预热后性能显著提升。 |
| 内存与 GC | 所有权 + 紧凑 `Vec<T>`/struct-of-arrays，控制布局、容量复用、缓存局部性；无托管 GC。 | `IntArray`/`FloatArray` 接近原生数组，但 `List<Int>`、`List<data class>` 有装箱/对象头/指针间接引用开销，分配多时会触发 GC。 |
| 分支/搜索类算法 | 约束回溯、启发式搜索、组合剪枝、位运算、紧凑状态表通常明显受益。 | 深度递归搜索加对象分配多容易受 GC/栈帧/装箱影响；若改写为扁平 `IntArray` 迭代式搜索，差距会缩小。 |
| 工具链生态 | 与 Compose/Room/Android SDK 集成必须过桥；第三方 C/C++ 库需交叉编译验证。 | Android API、协程、Room Flow、Compose 状态直接调用，开发迭代快。 |

**适合放进 Rust 的模块**：
1. 训练计划生成的约束满足/搜索求解（动作库匹配、肌群频率、器械限制、时长上限、恢复间隔等多约束组合搜索）。
2. 周期化/进阶规则引擎与跨端一致性要求极高的业务规则（若确定未来 iOS/Web/后端共用同一份规则，Rust 一份代码价值最大）。
3. 批量训练历史统计/复杂聚合（如数千到数万组记录的多维窗口计算、PR/容量/疲劳指标批处理）——**当单次计算达毫秒至数十毫秒级**。
4. 大缓冲区编解码、数据压缩/校验、传感器高频信号处理（连续数组输入输出，不是逐样本跨 FFI）。

**不适合放进 Rust 的模块**：
- Compose UI、动画、状态收集、导航、Activity/Fragment、生命周期、权限、通知、深链。
- 常规 Room CRUD、简单 SQL `SUM`/`AVG`/`GROUP BY`（SQLite 引擎本身已是 C，Room 查询下推到 SQL 通常比「读出全部行 → 序列化 → Rust → 序列化回来」更快）。
- 微信登录/分享/支付、支付宝支付、厂商推送、Keystore/生物识别、相册/分享弹窗。
- 单次亚毫秒级的小函数、或必须逐元素回调 Kotlin 的算法。

**工程判定阈值（供《Rust 核心模块与 Compose 性能基准原型》采用，属项目判定线非官方常数）**：
- **端到端口径**：必须在真机上比较「Kotlin 拿到业务输入 → 出最终结果」与「Kotlin 封送输入 → FFI → Rust 计算 → FFI 解包 → Kotlin 拿到结果」的总耗时，且两者输入输出经过同样处理。
- 建议 Rust 端到端中位数至少比优化后的 Kotlin 实现快 **1.5–2 倍**，且绝对节省时间（例如每次生成节省 ≥10–20 ms 或可感知的后台阻塞显著减少）值得增加 `.so` 体积、冷启动/加载成本和维护复杂度，否则留在 Kotlin。
- 同时检查批大小曲线：若任务总耗时 <1 ms 且不能合并批处理，跨界固定成本占比通常过高，直接留 Kotlin。

### 3.2 本地存储：`rusqlite` vs Room（含 Room KMP）/ SQLDelight，严禁双数据源

来源：[Room](https://developer.android.com/training/data-storage/room)、[Room KMP](https://developer.android.com/kotlin/multiplatform/room)、[rusqlite README](https://github.com/rusqlite/rusqlite)、[SQLDelight Android](https://sqldelight.github.io/sqldelight/2.4.0/android_sqlite/)。

| 方案 | 优势 | 代价与限制 |
|---|---|---|
| **Android Room（当前稳定 3.0.3）** | 编译期 SQL 校验、DAO 代码生成、结构化 Migration 校验与测试、原生 suspend DAO 与 `Flow`（直接驱动 Compose）、国内 Android MVP 生态最稳。官方明确推荐 Room 而非直接裸 SQLite API。 | 数据模型在 Kotlin；若坚持 Rust 拥有 repository 层则需额外桥接。 |
| **Room KMP** | 一套 Room DAO/Entity 在 Android、iOS、JVM Desktop 复用；官方页当前示例 `androidx.room3:3.1.0-rc01`（**RC 非稳定**）+ `sqlite-bundled:2.7.1` + `BundledSQLiteDriver`。 | 非 Android 平台 DAO 原则上须 `suspend`；`LiveData` 要换 `Flow`；`SupportSQLite*` API 在 common 不可用；`createFromAsset`/`enableMultiInstanceInvalidation` 等为 Android-only；事务改 `useWriterConnection`/`useReaderConnection`。官方文字明确展示 Android/iOS/Desktop，页面未在支持平台正文列 Web（依赖列表虽见 js/wasm 变体，不能据此承诺 Web 支持）。仅做国内 Android 首发时不必背这些限制。 |
| **`rusqlite`（0.44 示例）** | Rust 完全掌控 SQL、事务、连接；若未来 iOS 也复用 Rust repository，可跨端共享数据层。`features = ["bundled"]` 从源码编译 SQLite（README 标 3.55.0），各端 SQLite 版本一致。 | `bundled` 额外静态编译一份 SQLite：增加 `.so` 体积、增加 NDK C 编译耗时；无 Room 式编译期 Kotlin DAO 校验与官方迁移校验器；需自己处理后台线程封装、WAL/`busy_timeout`/单写者并发，再通过 UniFFI 把查询结果序列化回 Kotlin。不选 `bundled` 链系统 SQLite 则 Android 各系统版本 SQLite 版本差异大。 |
| **SQLDelight `2.4.0`** | `.sq` 文件生成类型安全查询、编译期 SQL 校验、自动建库/迁移（`AndroidSqliteDriver(Schema, context, "name.db")`）。 | `executeAsList()` 等查询默认同步执行，需自行调度到 IO 线程/协程；Flow 支持需另配扩展；按 `minSdk` 选择系统 SQLite dialect 版本。与 Rust 核心无天然协同，只有明确不用 Room 时才考虑。 |

**红线：严禁双数据源。** 「Rust `rusqlite` 写一份业务库 + Kotlin Room 再存一份相同业务数据」会造成：
- 两个真相源，同步协议复杂（漏同步、乱序、崩溃中途不一致、冲突解决歧义）；
- Schema 与 migration 双轨漂移，升级路径易炸；
- 两套缓存失效与 Flow/回调通知不一致；
- 两个连接层/缓存池并发读写（WAL 下读者不阻塞写者但写者互斥、busy/锁等待、共享内存与句柄开销翻倍、磁盘与电量浪费）。

**推荐架构（MVP 默认）**：
- **Kotlin Room = 唯一 DB 文件拥有者 + 唯一 migration 所有者 + 唯一写库入口**。
- Rust 是无状态（或仅持可丢弃内存缓存）计算库，不直接打开业务 SQLite 文件。流程：Kotlin 从 Room 一次性读取紧凑输入快照（或扁平 primitive 数组/direct ByteBuffer）→ 后台线程调 Rust 求解/统计 → Kotlin 拿到结果后在 Room 单写事务里落库 → Compose 订阅 Room `Flow` 刷新。
- 若未来跨端复用被原型证明确有价值，才演进为 **Rust `rusqlite` 作为唯一 DB 所有者**，Kotlin 只通过其 repository 接口读写并桥接变更通知；仍**不要**再为同一业务数据建第二套 Room 表，也避免两个独立连接层并发打开同一 SQLite 文件写业务数据。

### 3.3 冷启动开销与包体积控制

#### 3.3.1 `.so` 加载与首次 FFI 初始化

- `System.loadLibrary("fitness_core")` 触发 Android linker 查找并映射 ELF 段、重定位、加载依赖 `.so`（如 `libc++_shared.so`）以及执行 ELF `.init_array` 构造函数。它通常在首次访问生成类时由 `companion object { init { System.loadLibrary(...) } }` 隐式触发，或手动提前调用。
- 若是 UniFFI 默认 JNA 方案，首次初始化还会叠加：加载 JNA 的 `libjnidispatch.so`、JNA `Native.register` 注册所有 direct 方法、执行 contract version 检查与逐函数 checksum 调用。0.33.0 起 `java_8_compatible` 与 Cleaner 选择也会影响初始化。
- 官方启动优化指南建议在 Perfetto trace 中重点查 `library load times` 和 **>20 ms** 的阻塞段；非首帧必需的工作延后到首帧/TTFD 之后，长任务移到后台（注意后台线程与首帧渲染争 CPU 也会拖慢 TTID），并通过 R8、Baseline Profile、Startup Profile 做构建期优化（[App startup analysis and optimization](https://developer.android.com/topic/performance/appstartup/analysis-optimization)）。
- **Baseline Profiles 只优化 ART 托管字节码和 DEX 布局，不会把 Rust 机器码再 AOT 一遍。** Rust 自身的启动收益或代价只来自算法速度和 native 库加载/初始化。
- 落地策略：
  1. 不在 `Application.onCreate` 或 ContentProvider 主线程无条件加载 Rust。
  2. 首屏非必需：先出 Compose 骨架并尽快 TTID，首帧后（例如首次进入「生成计划」页或协程延迟调度）在工作线程触发 lazy 加载；用 `synchronized`/`OnceLock`/Kotlin `by lazy(LazyThreadSafetyMode.SYNCHRONIZED)` 保证只加载一次且线程安全。
  3. 首屏确实依赖 Rust 才能「业务可用」：在后台线程提前加载 `.so` 和跑首次小调用，同时用 `ReportDrawnWhen` / `FullyDrawnReporter` 定义准确的 TTFD（不要在 TTID 前乱调 `reportFullyDrawn()`）。用 `androidx.tracing.Trace.beginSection("RustLoadLibrary")` / `Trace.beginSection("RustFirstCall")` 分段，配合 Macrobenchmark `TraceSectionMetric` 精确归因。
  4. 官方启动参考目标：冷启动 TTID <500 ms（[衡量应用性能](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-overview) / [app startup](https://developer.android.com/topic/performance/vitals/launch-time)）。原型以「基线 Compose 壳 vs 集成 Rust 壳」的 TTID median 增量作为是否允许首屏前加载的判据（例如要求 TTID median 回归不超过 20–30 ms 或 5%）。

#### 3.3.2 `panic` 策略在 Android 的支持核实（已查编译器源码与官方 Reference）

- Rust 编译器源码 `compiler/rustc_target/src/spec/targets/aarch64_linux_android.rs` 与 `base/android.rs` **没有覆盖 `panic` 策略**；`TargetOptions` 默认 `PanicStrategy::Unwind`，即 **Android Rust target 默认支持并采用 unwind**（target 本身官方 Tier 2：[Android platform support](https://doc.rust-lang.org/rustc/platform-support/android.html)，源码见 [rustc target spec](https://github.com/rust-lang/rust/tree/HEAD/compiler/rustc_target/src/spec)）。
- [Rust Reference — Panic](https://doc.rust-lang.org/reference/panic.html) 与 [Cargo profiles](https://doc.rust-lang.org/cargo/reference/profiles.html) 明确：
  - `abort` 让优化器假设 Rust 帧间不展开，可减少代码体积并提升部分代码运行速度。
  - **混链规则**：unwind 编译的 crate 可以链接 abort handler，因此官方预编译 unwind `std` 能链接 `panic="abort"` 的 `cdylib`；反之 abort 编译的 crate 不能链接 unwind handler。所以 **`panic="abort"` 在 Android 上官方支持且能正常构建 cdylib**。
  - Cargo 的 `panic` 设置对 `tests`、`benchmarks`、`build-override`（build scripts / proc macros）被忽略（libtest harness 要求 unwind，除非 nightly `panic-abort-tests`）。
- **业务代价（首发不建议 abort 的原因）**：unwind 下 UniFFI 与 `jni-rs` 用 `catch_unwind` 把 Rust panic 转成 Kotlin/Java 异常，App 有机会捕获并提示用户；`panic="abort"` 时任何 panic（包括第三方 crate 里的 `unwrap`/越界、foreign callback 异常转 panic）都会直接触发 `SIGABRT` **杀掉整个 App**，且不执行局部对象析构。因此 MVP release 保留 `panic = "unwind"`，把 `panic="abort"` 只作为原型体积对比实验项。

#### 3.3.3 Cargo release profile 与体积/性能权衡

来源：[Cargo profiles — opt-level / lto / codegen-units / strip / panic](https://doc.rust-lang.org/cargo/reference/profiles.html)。

官方事实要点：
- release 默认 `opt-level = 3`；`"s"` 为体积优化，`"z"` 在 `"s"` 基础上关闭循环向量化。官方明确 `"s"`/`"z"` **不保证产出最小二进制**，且可能伤害热点计算内核性能——「性能最大化」项目应以 `opt-level = 3` 为基准，`"s"`/`"z"` 仅作为实测对比组。
- `lto = "thin"` 接近 fat LTO 的优化效果但链接更快；`lto = "fat"`（等价 `true`）跨 crate 全程序优化更充分但链接慢。
- release 默认 `codegen-units = 16` 且默认开启 thin local LTO；显式设 `codegen-units = 1` 通常利于集中优化，但**若同时 `lto = false` 会连默认 thin local LTO 一起关掉**，务必显式配合 `lto` 测量。编译时间会明显变长。
- `strip = "symbols"` 去掉符号表。**归档一份未 strip 的 `.so` 与 Build ID**，否则 simpleperf、tombstone 和 native 崩溃栈无法正确符号化。

推荐原型默认 `[profile.release]`（可直接照抄）：

```toml
[lib]
crate-type = ["cdylib"]

[profile.release]
opt-level = 3
lto = "thin"
codegen-units = 1
strip = "symbols"
panic = "unwind"
```

原型 A/B 对比组（一次只改一个变量）：
- B1：`opt-level = "s"`（观察 `.so` 缩小 vs 求解耗时回归）
- B2：`lto = "fat"`（对比 thin LTO 的体积/耗时/链接时长）
- B3：`panic = "abort"`（仅在显式接受 panic 杀进程风险的前提下评估体积收益；业务代码必须改用返回 `Result` 并消除 unwrap）
- 其他体积手段：只开必要 crate default-features 裁剪；避免重依赖树；**只产出一个 Rust `cdylib`**（多个 Rust `.so` 会各自静态链一份 `std` 和依赖，体积膨胀显著）。UniFFI 上游一次 futures 单态化优化就给其二进制减少约 100–200 KB（上游 PR 记录见 CHANGELOG），说明接口形态与版本对体积影响很大。
- **包体积预算区间（明确为估算，非官方保证）**：单 ABI、仅含核心算法和 Rust `std` 的精简 stripped `cdylib` 常见在解压后约 **0.5–2 MB** 量级；叠加 UniFFI JNA 序列化胶水和较多依赖后可能到数 MB；若再含 `rusqlite(bundled)` 静态 SQLite 或 Skia 等原生大库会进一步增加。JNA 方案还额外含 `libjnidispatch.so`（按 ABI）和 JNA DEX。必须以 Android Studio APK Analyzer Compare 对比「纯 Compose 基线 release」与「加 Rust 核心 release」的 raw APK size 与 download size 差值为准，并把原型包体积预算线建议先定为 **arm64-v8a release 下载体积增量 ≤ 1.5–2 MB**（超出则必须有明显端到端性能收益支撑）。

#### 3.3.4 `libc++` 链接与第三方 native 依赖

NDK 官方 C++ 库文档（[C++ Library Support](https://developer.android.com/ndk/guides/cpp-support)）要点：
- 若整个 App **只有一个 native `.so`** 用到 C++，静态链接 `libc++_static`（链接时可被裁剪与内联）最省体积。
- 若 App 内存在 **多个 `.so`** 使用 C++（例如 Rust 引了 C++ 库，同时第三方 AAR 也带自己的 `.so`），应使用 `libc++_shared.so` 并确保 APK 每个 ABI 只有一份它，避免两个 `.so` 各静态链一份 STL 导致跨库释放内存、异常穿越 ABI 或 ODR 问题。
- `libc++_shared.so` 不在 Android 系统里，必须从 NDK 打进 APK，也要计入体积与 `loadLibrary` 依赖加载检查。

### 3.4 纯 Rust UI 框架在 Android 的成熟度与首发结论

**明确结论：纯 Rust UI 不能作为本项目首发主 UI。首发主 UI 用 Kotlin + Jetpack Compose。** 理由不是「Rust 画不出界面」，而是国内 App 的账号、支付、推送、系统权限与原生组件生态全部长在 Android Java/Kotlin `Activity`/`Service`/Manifest 组件模型上；自绘/WebView 主 UI 会把这些交互变成大量 Kotlin 宿主 ↔ Rust UI 状态机双向桥接，并把首屏性能、包体积、无障碍、IME/安全区与系统返回栈风险一起背上。

#### 3.4.1 三个框架横向评估

| 框架 | Android 技术路线与成熟度 | 主要限制（对国内首发的影响） |
|---|---|---|
| **Slint**（1.19.1） | 基于 `android-activity` + `NativeActivity`（或子类），入口 `android_main(app: AndroidApp)`，feature `backend-android-activity-06`。自绘控件 + Skia 渲染，有 Material 风格组件；官方文档说明 IME 通过小 Java helper 接系统输入法（含中文 composition 等），`AndroidApp.vm_as_ptr()` 可拿 `JavaVM*` 用 `jni` crate 桥 Java。官方明确支持用 `cargo-ndk` 编进 `jniLibs` 后由 Gradle 打包，专门适用于「添加 Java/Kotlin 代码」或构建 AAB（[Slint Android 文档](https://docs.slint.dev/latest/docs/slint/guide/platforms/mobile/android/)）。 | Activity 必须是 `NativeActivity` 系；不是原生 Android View 树（系统焦点、无障碍 TalkBack、原生 View 嵌入需逐项验证，不能拿 Web 无障碍结论套 Android）。Android 文档注明官方预编译 Skia renderer 需要 **NDK r30+ 的 C++ 标准库**，旧 NDK 可能编译成功但启动崩溃，除非设 `FORCE_SKIA_BUILD=1` 源码编 Skia（构建很慢、增大包体）。`minSdk` 官方示例 26。 |
| **Dioxus**（0.7.10 稳定） | 官方 0.7 mobile 文档定位移动为 first-class target，提供 `dx` 打包和 `dx serve`，支持 JNI/Java 调用；但默认渲染器是平台 **WebView**（WGPU/Blitz 渲染标为 experimental）（[Dioxus 0.7 mobile](https://dioxuslabs.com/learn/0.7/guides/platforms/mobile/)）。 | 官方文档明确：**当前不支持原生 Android 动画和原生 widgets**，用 CSS 动画/样式替代。WebView 冷启动初始化、渲染开销、内存和 DOM/bridge 调度与「性能最大化 + Compose 原生体验」目标冲突。 |
| **Makepad** | 自研 GPU UI runtime、自研 DSL/Splash 与 Studio/live-edit 工具链；Android 用自研 `cargo makepad` / `cargo-makepad` 安装工具链与运行。git main 活跃（[GitHub](https://github.com/makepad/makepad)）。 | crates.io `makepad-widgets` 最新 `1.0.0`（2025-05）但开发重心在 git 主分支滚动演进；生态、现成业务组件、Android 原生 View 嵌入、无障碍和国内第三方 SDK 集成均偏小，工程发布与排障需自建。 |

#### 3.4.2 桥接国内仅有官方 Java/Kotlin Android 包的 SDK 的真实成本

这些 SDK 并不是简单「同步调一个 Java 方法返回字符串」，而是深度绑定 Manifest 组件、Activity 栈和生命周期：

1. **微信 OpenSDK（登录/分享）**（[微信 Android 接入指南](https://developers.weixin.qq.com/doc/oplatform/Mobile_App/Access_Guide/Android.html)）：
   - 用 `WXAPIFactory.createWXAPI` 拿 `IWXAPI`，`registerApp`、`sendReq`/`sendResp`。
   - **硬性要求**：必须在 `<applicationId>.wxapi.WXEntryActivity` 建一个继承 `android.app.Activity` 的类实现 `IWXAPIEventHandler`，Manifest 配 `exported="true"`、`taskAffinity` 为包名、`launchMode="singleTask"`、透明主题，且**不要加 intent-filter**（官方说明 Android 13 起带 intent-filter 会拦截不匹配 intent 导致无法回跳）。在 `onCreate`/`onNewIntent` 调 `api.handleIntent`。
   - ProGuard keep：`com.tencent.mm.opensdk.**`、`com.tencent.wxop.**`、`com.tencent.mm.sdk.**`。
2. **微信支付**（[微信支付 Android 调起文档](https://pay.weixin.qq.com/wiki/doc/apiv3/open/pay/chapter2_5_2.shtml)）：
   - 另要求 `<applicationId>.wxapi.WXPayEntryActivity`。
   - `onResp` 返回码只能作前端展示参考，最终支付结果必须由商户后端查单/异步通知确认。UI 若在 Rust 自绘界面，支付中中断返回、弱网查单、订单状态刷新都要在 Kotlin 回调与 Rust 页面状态间同步。
3. **支付宝 App 支付 SDK**（[支付宝 Android SDK 接入说明](https://opendocs.alipay.com/open/08nz3k?pathHash=a2a5f4f6)）：
   - 官方文档已写明：从 **15.8.09** 起由本地 AAR 改为 Maven 依赖 `api 'com.alipay.sdk:alipaysdk-android:+@aar'` 替代旧本地 AAR（本质仍是 Android AAR Java/native 组件，不是纯 C 接口）。
   - 需 `INTERNET`、`ACCESS_NETWORK_STATE`、`ACCESS_WIFI_STATE` 权限。`PayTask(activity)` **构造器要求 `Activity` 实例**；`payV2(orderInfo, true)` **必须在非 UI 线程调用**，结果通过 Activity 的 `Handler` 回调；最终订单状态以服务端异步通知/查单为准。UI 栈在 Rust 时，支付 loading/取消/返回恢复也要跨层同步。
4. **厂商推送（以华为为例，其他国产厂商同构）**（[华为推送接收消息](https://developer.huawei.com/consumer/cn/doc/hmscore-guides/android-basic-receivemsg-0000001087370610)）：
   - 必须写继承 `HmsMessageService`（继承 Android `Service`）的 Java/Kotlin 类并在 `AndroidManifest.xml` 注册 `<service android:exported="false">` 与 intent-filter `com.huawei.push.action.MESSAGING_EVENT`。
   - 回调需在 **10 秒内**处理完，否则框架另起任务处理；需处理 `onNewToken`、`onMessageReceived`，以及通知点击后的 Intent 深链路由、通知权限申请和前台/后台状态判断。

**桥接成本拆解**：
- **可以做到的部分**：在同一个 APK 的 Manifest 里同时注册 `WXEntryActivity`、`PayTask` 所在壳 Activity、`HmsMessageService` 与 Slint 的主 `NativeActivity`。这些壳完全可以用纯 Kotlin 写（几十到几百行），再通过 UniFFI 把事件通知 Rust 状态机。所以「纯 Rust UI 完全接不了微信支付宝」是错误的。
- **真正高昂的部分（主 UI 不在原生 View/Activity 树内时）**：
  - 支付/授权中途切后台、进程被杀后重建：原生 Compose 壳的 ViewModel/SavedState/Navigation 与 Activity 栈天然一致；Rust 自绘状态机要自己恢复页面路由、订单上下文和 loading 状态。
  - 推送点击深链与多任务栈（`taskAffinity`、`singleTask`/`onNewIntent`）→ 原生导航目的地映射。
  - 系统权限弹窗、相册/相机/分享/生物识别弹窗、键盘 IME 与安全区、返回手势、横竖屏/字体缩放变化。
  - 无障碍（TalkBack 焦点/内容描述）与系统文本选择/剪贴板一致性，自绘框架必须单独实测。
  - 原生 Compose 壳则可以把这些回调直接写在对应 Activity/Service 旁，SDK 对象直接在 Kotlin 内存用，**不需要跨 JNI 来回转对象**。

因此，首发主 UI 用 Compose 是明确低风险高收益的选择；Rust 把精力放在能被基准量化收益的核心算法上。

---

## 4. 基准工具链（原型票据可直接照抄执行）

本章目标：为《Rust 核心模块与 Compose 性能基准原型》提供可直接落地的模块配置、测试代码、真机命令与实验矩阵。

### 4.1 原型工程结构与统一约束

推荐模块布局：
```text
fitness-mvp/
├── app/                      # Compose 主壳 + Room 唯一 DB；含 release 与 benchmark buildType
├── rust/                     # Cargo crate，crate-type=["cdylib"]，纯内核 + 薄 FFI 层
├── benchmark/                # Macrobenchmark + BaselineProfileRule（Android Studio Benchmark 模板生成）
├── microbenchmark/           # Microbenchmark（Kotlin 算法、Kotlin→FFI 往返）或放在 benchmark 模块独立测试类
└── scripts/run_all_bench.sh  # 可选：串起基线 APK 生成、Macrobenchmark、adb push Criterion 执行
```

构建配置统一要求：
- 所有性能对比包必须 **non-debuggable、开启 R8（`isMinifyEnabled = true`）与资源压缩、配置 `<profileable android:shell="true"/>`**，不得用 debuggable debug 包跑性能结论（[Macrobenchmark project setup](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-overview)、[Profileable apps](https://developer.android.com/studio/profile#profileable-v-debuggable)）。
- 物理真机、非模拟器；设备电量充足、关闭省电模式、关闭无关后台自启与同步；被测包名固定。
- 为保证「纯 Compose 基线」与「含 Rust」可公平对比：建议用同一个 `app` 模块的两个 build variant 或用功能开关 Gradle property（如 `-PuseRustCore=false/true`）产出两个 APK 做 A/B，而不是手改源码后凭记忆对比。

### 4.2 Jetpack Macrobenchmark + Baseline Profiles

来源：[Macrobenchmark overview](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-overview)、[Write a Macrobenchmark](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-overview)、[Macrobenchmark metrics](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-metrics)、[Create Baseline Profiles](https://developer.android.com/topic/performance/baselineprofiles/create-baselineprofile)、[Baseline Profiles overview](https://developer.android.com/topic/performance/baselineprofiles/overview)。

#### 4.2.1 模块创建与依赖

优先用 Android Studio **New > Module > Benchmark > Macrobenchmark** 模板创建 `:benchmark`（生成 `com.android.test` 模块、`targetProjectPath = ":app"`、JUnit runner 和 variant 匹配）。

若要手写核对，先在**根项目** `build.gradle.kts` 声明插件版本（供 `:app` 与 `:benchmark` 共用）：

```kotlin
plugins {
    id("androidx.baselineprofile") version "1.5.0" apply false // Google Maven 已核实最新稳定版
}
```

再配置 `:benchmark/build.gradle.kts` 核心部分：

```kotlin
plugins {
    id("com.android.test")
    id("androidx.baselineprofile")
}

android {
    namespace = "com.example.fitness.benchmark"
    compileSdk = 36 // 与项目 compileSdk 一致

    defaultConfig {
        minSdk = 26 // 与被测 App 对齐（若测更低 API 行为再按目标调整）
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    // 如项目含 productFlavors，在此配 missingDimensionStrategy 或同名 flavor
    targetProjectPath = ":app"
}

dependencies {
    implementation("androidx.benchmark:benchmark-macro-junit4:1.5.0")
    implementation("androidx.test.uiautomator:uiautomator:2.4.1") // Google Maven 已核实稳定版
    implementation("androidx.test.ext:junit:1.3.0") // Google Maven 已核实稳定版
    // 仅采集 composition trace 时加（严禁把 tracing-perfetto-binary 放进 :app 生产包）：
    implementation("androidx.tracing:tracing-perfetto:1.0.0")
    implementation("androidx.tracing:tracing-perfetto-binary:1.0.0")
}
```
（注：`:app` 也需在 `plugins {}` 中加 `id("androidx.baselineprofile")` 并在 `dependencies {}` 加 `baselineProfile(project(":benchmark"))`（若由 `:benchmark` 模块内的 `BaselineProfileRule` 生成 profile）；若按官方最佳实践用独立的 Baseline Profile Generator 模块拆分生成与压测，则 `:app` 的 `baselineProfile(project(...))` 指向该生成模块。核心基准库固定官方稳定 `benchmark-macro-junit4:1.5.0`。）

`:app/build.gradle.kts` 关键配置（同时在 `plugins {}` 中加 `id("androidx.baselineprofile")`）：

```kotlin
android {
    buildTypes {
        getByName("release") {
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        create("benchmark") {
            initWith(getByName("release"))
            isDebuggable = false
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release") // 多模块时 :benchmark 的 benchmark buildType 同样加
        }
    }
}

dependencies {
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
}
```

`app/src/main/AndroidManifest.xml`（或对应 benchmark manifest）确保 `<application>` 内存在：

```xml
<profileable android:shell="true" />
```

多模块时若库模块没有 `benchmark` buildType，给 `:app` 和 `:benchmark` 的 `benchmark` buildType 都加 `matchingFallbacks += listOf("release")`，并在 Build Variants 面板同步选择 `benchmark`。同步后执行 `./gradlew tasks` 确认存在 `:benchmark:connectedBenchmarkAndroidTest` 或官方通用的 `:benchmark:connectedCheck`（官方文档用 `./gradlew :macrobenchmark:connectedCheck`）。

#### 4.2.2 冷启动 TTID / TTFD / 帧耗时测试代码（可直接放 `:benchmark/src/androidTest/kotlin/...`）

```kotlin
package com.example.fitness.benchmark

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.TraceSectionMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val TARGET_PACKAGE = "com.example.fitness" // 改成被测 applicationId（注意 benchmark buildType 若有 applicationIdSuffix 也要对应）

@OptIn(ExperimentalMetricApi::class)
@LargeTest
@RunWith(AndroidJUnit4::class)
class StartupBenchmark {
    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    @Test
    fun coldStartupBaselineProfiles() = benchmarkRule.measureRepeated(
        packageName = TARGET_PACKAGE,
        metrics = listOf(
            StartupTimingMetric(),
            FrameTimingMetric(),
            TraceSectionMetric("RustLoadLibrary", TraceSectionMetric.Mode.Sum),
            TraceSectionMetric("RustFirstCall", TraceSectionMetric.Mode.Sum),
        ),
        iterations = 12, // 原型建议 10–15，噪声大时增大
        startupMode = StartupMode.COLD, // setupBlock 与 measureBlock 之间杀进程
        // 已用 javap 核实 Macrobenchmark 1.5.0 API：无 Default() 类，
        // 安装 Baseline Profile 的默认模式是 CompilationMode.DEFAULT（即 Partial(UseIfAvailable)）。
        compilationMode = CompilationMode.Partial(),
        setupBlock = {
            pressHome()
        },
    ) {
        uiAutomator { startApp(TARGET_PACKAGE) }
        // 若需测试「点击生成训练计划并首屏完成」，在此用 uiAutomator 点击并等待结果节点。
    }

    @Test
    fun coldStartupNoBaselineProfile() = benchmarkRule.measureRepeated(
        packageName = TARGET_PACKAGE,
        metrics = listOf(StartupTimingMetric()),
        iterations = 12,
        startupMode = StartupMode.COLD,
        compilationMode = CompilationMode.None(), // 无预编译对照，凸显 ART 预热影响
        setupBlock = { pressHome() },
    ) {
        uiAutomator { startApp(TARGET_PACKAGE) }
    }
}
```

（注：以上 import 与 `CompilationMode.Partial()`/`None()` 已针对 Google Maven `benchmark-macro:1.5.0` 和 `benchmark-macro-junit4:1.5.0` 的 `classes.jar` 用 `javap` 逐一核实：`ExperimentalMetricApi` 位于 `androidx.benchmark.macro` 包；也可省略 `compilationMode` 参数使用默认 `CompilationMode.DEFAULT`。如果未在 App 中埋对应 trace 名称，`TraceSectionMetric` 不会输出有效数值，属预期。）

指标口径（官方定义）：
- `timeToInitialDisplayMs`（TTID）：系统收到 launch intent 到目标首帧渲染的时间。
- `timeToFullDisplayMs`（TTFD）：launch intent 到 App 报告 fully drawn 后（或包含该信号的）首帧完成渲染的时间；**API 29 及以下可能不可用**（测 API 29 以下设备时只用 TTID）。
- 输出 min/median/max，**评估改善看 median**；不要只拿 min 对比。
- `FrameTimingMetric`：`frameDurationCpuMs` 给 P50/P90/P95/P99；`frameOverrunMs` **仅 API 31+** 可用，正值代表超过帧 deadline（可见掉帧/卡顿）。
- 自定义 trace 段：App 或 Kotlin 桥接层加 `androidx.tracing.Trace.beginSection("RustLoadLibrary")` / `Trace.endSection()`（注意包名参数长度限制或过长 trace 截断），Compose 可组合项用 `androidx.compose.runtime.trace("EntryRowCustomTrace") { ... }`（`trace` 在 Compose runtime 1.7+ 提供，若项目 Compose 版本较老则用 `androidx.tracing.trace("name") { ... }` 包普通函数）。`TraceSectionMetric.Mode.Sum` 同时输出总耗时与 Count（次数），可判断某 composable 是否异常重组。

**TTFD 正确埋点（Compose 官方推荐）**：不要手动调 `activity.reportFullyDrawn()`，在首屏 composable 用 `androidx.activity.compose.ReportDrawnWhen { viewModel.planReady.value }`、`ReportDrawn()` 或 `ReportDrawnAfter { ... }`（来源：[StartupTimingMetric 说明](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-metrics)、[Create Baseline Profiles — TTFD](https://developer.android.com/topic/performance/baselineprofiles/create-baselineprofile)）。若首屏加载数据由多个异步源组成，可用 `LocalActivity.current.fullyDrawnReporter` 获取 reporter 并按子任务 add/remove（在 `DisposableEffect` 中保证释放）。

运行与结果位置：

```bash
# 若 benchmark 变体任务已生成：
./gradlew :benchmark:connectedBenchmarkAndroidTest
# 或按官方 Write a Macrobenchmark 文档通用命令：
./gradlew :benchmark:connectedCheck -Pandroid.testInstrumentationRunnerArguments.class=com.example.fitness.benchmark.StartupBenchmark#coldStartupBaselineProfiles
```
结果输出：
- Android Studio Benchmark 标签页汇总（min/median/max）。
- JSON 与每次迭代 `.perfetto-trace` 在 `benchmark/build/outputs/connected_android_test_additional_output/...` 下，可用 Perfetto UI / Android Studio Profiler 打开逐次分析（[Access trace files](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-overview)）。
- Android 14（API 34）+ 对编译状态重置更友好（旧版本切换 compilationMode 可能需重装 APK，耗时且影响状态，见官方说明）。

#### 4.2.3 Baseline Profiles 与 Startup Profiles 生成

优先用 Android Studio **New > Module > Baseline Profile Generator** 模板（官方 AGP 8.2+ 推荐路径），它会生成 `:baselineprofile`（或同名）模块、`androidx.baselineprofile` 插件配置和 `:app:generateBaselineProfile` 任务。测试规则示例（官方 API）：

```kotlin
import androidx.benchmark.macro.junit4.BaselineProfileRule
import org.junit.Rule
import org.junit.Test

class BaselineProfileGenerator {
    @get:Rule
    val baselineProfileRule = BaselineProfileRule()

    @Test
    fun appStartupAndPlanJourney() = baselineProfileRule.collect(
        packageName = "com.example.fitness",
        profileBlock = {
            startActivityAndWait()
            // 在此继续覆盖关键用户旅程（CUJ）：进入计划页、滚动核心列表等
        },
    )
}
```
- 生成命令：`./gradlew :app:generateBaselineProfile`（或带 variant 的 `:app:generateReleaseBaselineProfile`）；生成文件落在 `app/src/<variant>/generated/baselineProfiles/baseline-prof.txt` 与 `startup-prof.txt`（[Create Baseline Profiles](https://developer.android.com/topic/performance/baselineprofiles/create-baselineprofile)、[Configure Baseline Profiles](https://developer.android.com/topic/performance/baselineprofiles/configure-baselineprofiles)）。
- 在 Baseline Profile Generator 模板里，启动相关规则设置 `includeInStartupProfile = true`（**只有首屏 TTID 必需路径才放 Startup Profile**）；非启动的长滚动/进入深层页 CUJ 不要塞进 Startup Profile，只进 Baseline Profile（[官方说明](https://developer.android.com/topic/performance/baselineprofiles/overview)）。
- **Baseline Profile vs Startup Profile**：前者供 ART 对关键方法做安装时/首次运行部分 AOT 预编译；后者在编译期供 D8/R8 优化 DEX 布局（让启动关键代码集中在主 DEX）。官方 overview 数据：R8 规则重写（AGP 8.2+）约提升 30% 规则方法覆盖、约 15% 应用性能，Startup Profile 额外提升约 15% 启动性能（具体幅度视 App 而定）。建议两者一起启用，并用 `CompilationMode.None()` vs `CompilationMode.Partial()` 实测。

#### 4.2.4 国内渠道特别风险（必须写进后续技术栈锁定决策）

官方 [Baseline Profiles overview — Known issues](https://developer.android.com/topic/performance/baselineprofiles/overview) 明确列出：
- **非 Google Play 商店分发渠道可能不支持安装时 Baseline Profile**：国内各大应用商店（华为、小米、OPPO、vivo、应用宝等）通常不是 Google Play 安装链路，用户可能要到系统后台 dexopt（通常夜间充电空闲）后才享受完整 AOT 优化。
- 部分设备（如部分华为设备）电池优化可能干扰 profile 安装；部分一加设备权限设置导致生成失败（官方建议在开发者选项关闭「停用权限监控」）。
- **对策**：
  1. 首发性能验收**同时报告** `CompilationMode.None()`（最接近用户刚从国内商店下载后第一次打开）与 `CompilationMode.Partial()`（或默认 `CompilationMode.DEFAULT`）（夜间 dexopt 后或 profile 生效后）两组数据，不能只报安装默认 Baseline Profile 后的漂亮数字。
  2. 国内首发首屏 TTID 本身要把 `None()` 控制在业务目标内，Baseline Profile 当增量收益，不当救命稻草。
  3. 原型在目标真机上验证 Baseline Profile 是否实际安装生效（用 Macrobenchmark 输出与 Perfetto 中 JIT/AOT 行为交叉确认）。

### 4.3 Compose 性能检查：Composition tracing、Recomposition、Layout Inspector、Profiler/simpleperf

来源：[Composition tracing](https://developer.android.com/develop/ui/compose/tooling/tracing)、[Jetpack Compose Performance](https://developer.android.com/develop/ui/compose/performance)、[Layout Inspector](https://developer.android.com/develop/ui/compose/tooling/layout-inspector)、[simpleperf](https://android.googlesource.com/platform/system/extras/+/master/simpleperf/doc/README.md)。

#### 4.3.1 Layout Inspector（看重组次数与 Skipped，不作最终性能结论）

- 在 Android Studio 用 profileable/debug 构建打开 Layout Inspector，开启 **Show Recomposition Counts**，查看每个 composable 的 Recomposition 次数和 Skipped 次数。
- 定位问题模式：父 composable 一次点击导致整屏长列表 item 全部非 skip 重组；不稳定类型参数（未标注稳定性的可变集合/类）阻止 skip；把高频读取的 `State`（如滚动 offset、动画值）读在顶层 composable 而不是读在 lambda 内（使用 `derivedStateOf` 或延迟到布局/绘制阶段读取）。
- **注意**：重组次数本身不是性能基准——即使全部 skip 也有 slot table 查找与参数比较开销；最终帧率结论必须用 4.2 的 Macrobenchmark `FrameTimingMetric` 验证。

#### 4.3.2 Composition tracing（在系统 trace 里看到 composable 名）

- `:app` 加依赖（Compose UI/Compiler 需 >= 1.3.0，**设备 API >= 30**）：
  ```kotlin
  implementation("androidx.compose.runtime:runtime-tracing:1.13.1") // 或 Compose BOM 2026.12.00 后不带版本
  ```
- 在 Android Studio CPU Profiler 选 **System Trace** 录制，时间线里能看到 composable 函数名与耗时。优先用 **System Trace**；Method tracing 追踪每个函数调用、开销极大、严重扰动时序，只用于调用关系排查，**绝不拿 method tracing 的耗时做基准结论**。
- 用 Macrobenchmark 自动采集 composition trace：
  1. `:app` 加 `runtime-tracing`；
  2. `:benchmark` 测试模块加 `androidx.tracing:tracing-perfetto:1.0.0` 和 `androidx.tracing:tracing-perfetto-binary:1.0.0`（**`tracing-perfetto-binary` 严禁打进生产 App**，对包体积影响很大）；
  3. 运行 benchmark 时传 instrumentation 参数：
     ```bash
     ./gradlew :benchmark:connectedCheck \
       -Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.fullTracing.enable=true
     ```
  4. 用 `TraceSectionMetric("%EntryRow%", TraceSectionMetric.Mode.Sum)` 统计某 composable 总耗时和调用/重组次数（通配符 `%` 匹配全名）。
- **包体积注意**：Compose compiler 自 1.3 起会在所有 App 中注入未混淆的 trace 字符串（增大 APK）。生产 release 若不需要 composition tracing，可用官方给出的 R8 规则剔除（但去掉后 profile 的 release 包与用户实际运行包略有差异）：

  ```text
  -assumenosideeffects public class androidx.compose.runtime.ComposerKt {
     boolean isTraceInProgress();
     void traceEventStart(int,int,int,java.lang.String);
     void traceEventStart(int,java.lang.String);
     void traceEventEnd();
  }
  ```
  做基准对比实验时，**基线组和 Rust 组必须统一是否保留该规则**，保证两组 APK 配置完全一致。

#### 4.3.3 Recomposition tracing（定位「哪次状态写导致了哪次重组」）

- 条件：`:app` 加 `androidx.compose.runtime:runtime-tracing`（>= `1.13.0`，BOM `2026.11.00+`），设备 **API >= 29**。
- 官方脚本来自 `android/performance-samples` 仓库 `RecompositionTracing` 目录（[仓库链接](https://github.com/android/performance-samples/tree/main/RecompositionTracing)）：
  ```bash
  # 先启动 App 并停在目标页面，再执行（10 秒窗口）
  ./record_recomposition_trace.py -p com.example.fitness -t 10
  # 输出 <package>-recompose-<timestamp>.zip，拖进 https://ui.perfetto.dev 打开
  ```
  在 trace 中点选 state write 可看到改变状态的调用栈和指向对应重组的 flow 箭头。
- **官方警告**：recomposition tracing 开销高于 composition tracing，**只用于诊断重组根因，不用于测性能数值**。同时跟踪的 Rust 计算若在主线程被阻塞触发长帧，先用 `Trace.beginSection` 区段或 simpleperf 确认是 CPU 计算还是调度等待。

#### 4.3.4 simpleperf 与 Android Studio Profiler（native / Rust CPU 热点归因）

当 Macrobenchmark / Microbenchmark 证明「某次 Rust 调用或整块时间」慢，需要看 Rust 内部函数热点时：

- 准备：保留一份 **未 strip 的** `libfitness_core.so`（如 cargo target 目录原始产物）和带符号的 APK/映射关系；真机开启 USB 调试。
- Android Studio CPU Profiler 可直接打开 `.trace` / Perfetto trace 或用 Sampling/Callstack sampling（Profiler 的 native sampling 在受支持设备和系统版本更完整）。
- 命令行 simpleperf（NDK 自带，也可 push 到 `/data/local/tmp` 独立运行）常用分析：
  ```bash
  # 查看录制数据（simpleperf report 在本机解析，数据可由 Profiler/simpleperf record 产生）
  simpleperf report --sort dso                      # 各 .so 占用 CPU 周期占比
  simpleperf report --dsos libfitness_core.so --sort symbol  # Rust 库内函数热点（需未 strip 符号）
  simpleperf report --sort tid,comm                 # 看热点集中在哪个线程（主线程 vs Rust worker）
  simpleperf report -g                              # 调用图
  ```
  （子命令与离线符号路径在复杂情况需 `--symfs <包含未 strip .so 的目录>`；以本机 NDK simpleperf 版本 `--help` 为准。）
- 原型建议：先用 Macrobenchmark 的 trace section 证明时间花在 Rust 段，再用 `--profile-time`（Criterion，见 4.5.2）或 simpleperf 采样定位到具体 Rust 函数，不要一开始就凭感觉优化非热点。

### 4.4 Kotlin/JVM 与 Rust 微基准（避免 JIT 与消除干扰）

#### 4.4.1 Jetpack Microbenchmark（测 Android ART 上的 Kotlin 和全链路 FFI）

来源：[Microbenchmark overview](https://developer.android.com/topic/performance/benchmarking/microbenchmark-overview)、[Microbenchmark release notes](https://developer.android.com/jetpack/androidx/releases/benchmark)、[BlackHole API](https://developer.android.com/reference/androidx/benchmark/BlackHole)。

- **不要用桌面 JMH 结果代替 Android 结论**：ART 的 JIT/AOT 编译器、GC、对象内存模型与桌面 HotSpot 不同。在 Android 上测 Kotlin/Java 与 Kotlin→FFI 往返用 Microbenchmark。
- 用 Android Studio **Microbenchmark** 模块模板创建模块，或复用测试模块配 `testInstrumentationRunner = "androidx.benchmark.junit4.AndroidBenchmarkRunner"`，依赖：
  ```kotlin
  dependencies {
      implementation("androidx.benchmark:benchmark-junit4:1.5.0")
  }
  ```
- 基准包同样使用 `benchmark` / release 非 debuggable 配置；Benchmark >= `1.3.0-beta01` + AGP >= `8.4` 默认对 microbenchmark APK 做完整 AOT 编译（可在 `gradle.properties` 设 `androidx.benchmark.forceaotcompilation=false` 关闭做对照——该开关名已从官方 Microbenchmark overview 核实）。
- 示例代码（同一输入阶梯测 Kotlin 纯算法 vs UniFFI 往返 vs 手写 JNI 往返）：

  ```kotlin
  package com.example.fitness.microbenchmark

  import androidx.benchmark.BlackHole
  import androidx.benchmark.junit4.BenchmarkRule
  import androidx.benchmark.junit4.measureRepeated
  import androidx.test.ext.junit.runners.AndroidJUnit4
  import org.junit.Rule
  import org.junit.Test
  import org.junit.runner.RunWith

  @RunWith(AndroidJUnit4::class)
  class PlanSolveMicrobenchmark {
      @get:Rule
      val benchmarkRule = BenchmarkRule()

      // 预先构造固定 seed 的输入，避免把测试数据生成成本算进被测函数
      private val input1000 = TestFixtures.planInput(recordCount = 1_000, seed = 42L)

      @Test
      fun kotlinSolver_1k() {
          benchmarkRule.measureRepeated {
              // runWithTimingDisabled 中准备每次变化的副本，避免只测缓存/同一内存对象效应
              val snapshot = runWithTimingDisabled { TestFixtures.copyInput(input1000) }
              val result = KotlinPlanSolver.solve(snapshot)
              BlackHole.consume(result)
          }
      }

      @Test
      fun uniffiFfiRoundTrip_1k() {
          // 预初始化 FFI：把 System.loadLibrary + Native.register + checksum 排除出单次求解基准
          FfiWarmup.ensureInitialized() // 项目自行实现的初始化函数；另写单独测试测首次初始化耗时

          benchmarkRule.measureRepeated {
              val snapshot = runWithTimingDisabled { TestFixtures.copyInput(input1000) }
              val result = RustFfiBridge.solve(snapshot)
              BlackHole.consume(result)
          }
      }
  }
  ```
  （`KotlinPlanSolver`/`RustFfiBridge`/`TestFixtures`/`FfiWarmup` 为原型中需对应命名的业务与桥接符号；`BlackHole.consume(...)` 防止返回值未使用导致计算被当作死代码消除；断言结果正确性的代码放在 `measureRepeated` 循环**外**——例如测试开头用 `assertEquals` 对 `solve(input)` 抽样校验一次，循环内不要再跑昂贵断言。）

**JIT / 缓存 / 代码路径陷阱清单**：
1. Microbenchmark 会自动循环并做 warmup 直到 JIT 稳定，所以它测到的是**热路径稳态性能**；冷启动首次执行慢速路径要单独用 Macrobenchmark `StartupMode.COLD` + `CompilationMode.None()` 测，不能用微基准稳态数据推断冷启动。
2. 循环内反复计算完全相同且不变的对象可能被 JIT 常量折叠/内联优化或命中缓存：用不同 slice 的输入副本池（`runWithTimingDisabled` 轮换），并用 `BlackHole.consume` 消费返回值。
3. 小对象分配 GC 也算真实成本（特别是 `List<Record>` 跨 FFI），**不要为了「纯 CPU」而把所有分配移出计时**；计时内分配排除、只放循环外的一次性输入生成。
4. 同一台设备上按随机顺序交替跑 A/B 测试类，避免第一个测试总是占着「凉机」红利。

#### 4.4.2 Rust 纯内核微基准：Criterion.rs `0.8.2` 在 Android 真机执行

来源：[Criterion getting started](https://bheisler.github.io/criterion.rs/book/getting_started.html)、[CLI options](https://bheisler.github.io/criterion.rs/book/user_guide/command_line_options.html)、[benchmarking](https://bheisler.github.io/criterion.rs/book/user_guide/timing_loops.html)、[`cargo-ndk` README](https://github.com/bbqsrc/cargo-ndk)。

**为什么必须推真机**：Mac/PC 上直接 `cargo bench` 测的是桌面 CPU（x86_64 或 Apple Silicon），指令集、缓存、分支预测器、功耗调度与手机 ARM 核完全不同，只能说明算法在桌面上的相对趋势，不能作为移动端性能锁定依据。

`rust/Cargo.toml`：
```toml
[dev-dependencies]
criterion = "0.8.2"

[[bench]]
name = "plan_bench"
harness = false
```

`rust/benches/plan_bench.rs` 骨架（纯 Rust 函数基准，不含 JNI）：
```rust
use std::hint::black_box; // 0.8.2 源码中 criterion::black_box 已标记 deprecated，官方指向 std::hint::black_box
use criterion::{criterion_group, criterion_main, BatchSize, BenchmarkId, Criterion, Throughput};

fn bench_solver(c: &mut Criterion) {
    let mut group = c.benchmark_group("plan_solver");
    for n in [100usize, 1_000, 10_000] {
        let input = build_test_input(n, 42); // 与 Kotlin TestFixtures 用同一 seed 和同一逻辑生成等价数据
        group.throughput(Throughput::Elements(n as u64));
        group.bench_with_input(BenchmarkId::from_parameter(n), &input, |b, inp| {
            b.iter(|| my_crate::solve_plan(black_box(inp))) // 返回值在计时内 Drop；大结果集可比较 iter_with_large_drop
        });
    }
    group.finish();

    // 需要每次独立可变输入时，避免用 BatchSize::PerIteration（每轮 setup 开销可能比计算大几个数量级）
    let mut g2 = c.benchmark_group("plan_solver_batched");
    let input = build_test_input(10_000, 42);
    g2.bench_function("10k_iter_batched", |b| {
        b.iter_batched(|| input.clone(), |mut i| my_crate::solve_plan(&mut i), BatchSize::SmallInput)
    });
    g2.finish();
}

fn build_test_input(n: usize, seed: u64) -> Vec<u32> {
    (0..n).map(|i| ((i as u64).wrapping_mul(6364136223846793005).wrapping_add(seed) % 97) as u32).collect()
}

criterion_group! {
    name = benches;
    config = Criterion::default().sample_size(100); // 样本量 >= 10，长任务可配合 .measurement_time(...) 调整
    targets = bench_solver
}
criterion_main!(benches);
```
（Criterion 官方建议大返回值需避免 Drop 主导测量时参考 book 的 `iter_with_large_drop` 或手动处理；示例使用 `u32` 生成器保持无外部随机 crate 依赖。）

**交叉编译并推到 Android arm64 真机运行**：

直接在宿主机 `cargo bench` 会测桌面 CPU；裸跑 `cargo bench --target aarch64-linux-android` 若未配 NDK linker 还会链接失败或链入错误的动态链接器。可靠做法是用 `cargo-ndk` 注入 NDK clang/linker 环境交叉编译 benches，再用 `adb push` 到真机执行（`cargo-ndk 4.1.2` 源码 `src/cargo.rs` 已核实会把 `build --release --benches` 等参数透传给 `cargo` 并自动附加 `--target aarch64-linux-android` 与 NDK 链接配置）：

   ```bash
   # 1) 安装 target 与 cargo-ndk（若未安装）
   rustup target add aarch64-linux-android
   cargo install cargo-ndk --locked

   # 2) 交叉编译 benches（cargo ndk 设置 NDK clang/ar/linker 环境并传给 cargo build；只编译不在宿主机运行）
   cargo ndk -t arm64-v8a -p 26 build --release --benches

   # 3) 找到可执行 bench 二进制（无 .so 后缀、带 hash、有可执行权限，排除 .d 等文件）
   ls -l target/aarch64-linux-android/release/deps/plan_bench-*

   # 4) 推送到真机可执行目录并执行（不要推到 /sdcard，/sdcard 默认 noexec）
   adb shell mkdir -p /data/local/tmp/plan_bench_criterion
   adb push target/aarch64-linux-android/release/deps/plan_bench-<hash> /data/local/tmp/plan_bench_criterion/plan_bench
   adb shell chmod 755 /data/local/tmp/plan_bench_criterion/plan_bench

   # 5) 先看真机二进制支持的 CLI 参数，再运行
   adb shell "cd /data/local/tmp/plan_bench_criterion && ./plan_bench --help"
   # 已下载 criterion-0.8.2.crate 源码核实：支持 --noplot；不支持 --output-directory CLI 参数，
   # 报告目录通过环境变量 CRITERION_HOME 指定（不设时会回退调用 cargo metadata 或 ./target/criterion，
   # 真机上没有 cargo，因此必须显式设置 CRITERION_HOME 指向可写目录）。
   adb shell "cd /data/local/tmp/plan_bench_criterion && CRITERION_HOME=/data/local/tmp/plan_bench_criterion/criterion ./plan_bench --noplot"

   # 6) 拉回 Criterion 报告（各 benchmark 目录下 estimates.json / sample.json 等）
   adb pull /data/local/tmp/plan_bench_criterion/criterion ./rust/target/criterion-device-arm64
   ```
   核心检查标准：push 前的产物必须是 `target/aarch64-linux-android/release/deps/plan_bench-<hash>` 下**无后缀的 ARM64 ELF 可执行文件**（可用 `file` 命令确认），不是 `.so` 也不是宿主 Mac 二进制；`--noplot` 在 0.8.2 源码中用于禁用绘图和 HTML 生成（真机无 gnuplot/浏览器），其余 CLI 参数以第 5 步设备上 `--help` 输出为准。
   - 若要采集 simpleperf 热点，可用 `./plan_bench --profile-time 10`（固定跑 10 秒不做 Criterion 统计分析，官方 CLI 文档说明该模式专用于 profiling），同时外挂 simpleperf 采样。
   - 纯 Rust Criterion 与 Kotlin↔Rust Microbenchmark 分工：**Criterion 测「不含封送的 Rust 内核上限」，Microbenchmark 测「用户真正付出的端到端往返成本」**，两者差值就是 FFI 序列化/拷贝/GC 成本。

### 4.5 热节流（thermal throttling）、JIT 与实验控制

来源：[Microbenchmark overview — Obtain consistent benchmarks](https://developer.android.com/topic/performance/benchmarking/microbenchmark-overview)、[Macrobenchmark instrumentation arguments](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-instrumentation-args)、[Macrobenchmark in CI](https://developer.android.com/studio/profile/benchmarking-in-ci)。

手机 SoC 在持续高负载 30–120 秒后会触发温控降频，导致后半程结果比前半程慢 20%–50%，A/B 顺序稍偏就会得出完全错误的「Rust 更快」或「Rust 更慢」结论。

规避措施（按优先级）：
1. **优先用带温控降频保护的 Microbenchmark runner**：默认 `AndroidBenchmarkRunner` 会启动全屏不透明 Activity 并用 `Window.setSustainedPerformanceMode()`（设备支持时）压低峰值频率以换取长期频率稳定；若设备不支持 sustained mode 且未 lock clocks，Benchmark 内置周期性内部检测，发现降频会暂停测试等降温后重测当前轮。自定义 runner 请继承 `AndroidBenchmarkRunner` 而不是裸用 `AndroidJUnitRunner`。
2. **锁频（`./gradlew lockClocks`）效果最好但通常要求 rooted 真机**：锁频既防高温降频又防频率上不去。普通无 root 商业真机跑不了时，靠下面第 3、4 条。
3. **无 root 真机流程**：
   - 测试前屏幕亮度固定（关闭自动亮度，设为中等固定值，如 30%–50%，高亮度本身会加发热并限制 SoC 功耗预算）；关闭省电模式/高性能模式（固定一种系统性能模式并记录），摘掉厚保护壳，用散热底座或风扇对着背板吹可显著延长不降频窗口。
   - 每组测量前让设备静置冷却到稳定机身温度（可记录电池温度 `adb shell dumpsys battery` 的 `temperature` 字段作为粗略监控，或 Perfetto thermal track 精确监控 CPU skin temp/throttling）。
   - 采用 **A/B/A 交替块**：不要「Rust 连跑 200 轮再 Kotlin 连跑 200 轮」，改成 `[Kotlin, Rust]` 交替轮次（Macrobenchmark 拆成两组相邻运行、Microbenchmark 用独立 `@Test` 交错或外部脚本循环交替调用），报告 median 与 IQR，观察后半程是否比前半程系统性变慢（若慢 >5%–10%，说明出现热漂移，该轮作废冷却后重跑）。
   - 被测计算若耗时过长（例如单次 >100 ms 连续满载多核），在 Microbenchmark 外层设置每组测量时长上限并穿插冷却窗口；纯 Rust Criterion 把 `measurement_time` 控制在 5–10 秒级而非几十秒连续烤机，或用 `--profile-time` 做非统计热点分析。
4. **充电与 USB**：长时间插 USB 快充会让机身升温更快，做长时间微基准时可充到 80%–100% 后拔线跑（保证全程电量充足不触发低电降频）， Macrobenchmark 安装/卸载包间隙再补电。

---

## 5. 原型票据测试矩阵与决策门槛（建议直接放进验收标准）

### 5.1 必测对照组

同一组固定 seed 数据集、同一真机、同一 R8/profile 配置下跑以下组：

| 组别 | 测量工具 | 测量对象 | 目的 |
|---|---|---|---|
| G0 | Macrobenchmark | 纯 Compose 基线（不含 Rust `.so`）冷启动 | TTID/TTFD median/min/max 基线，FrameTimingMetric P50/P95/P99 |
| G1 | Macrobenchmark | 集成 Rust，但 `Application.onCreate` 主线程同步 `loadLibrary`（故意设计的对照） | 量化错误放置方式对 TTID 的伤害 |
| G2 | Macrobenchmark | 集成 Rust，首帧后后台 lazy 加载（且首屏不调 Rust） | 验证 lazy 策略能否做到 TTID 与 G0 无统计显著回归 |
| G3 | Macrobenchmark | 集成 Rust，首屏必须依赖 Rust（首帧前预加载 + `ReportDrawnWhen`） | 量化必须首屏用 Rust 时的真实 TTID/TTFD 代价 |
| G4 | Microbenchmark | Kotlin 求解器（优化前朴素版 vs 扁平 `IntArray` 优化版） | 给 Kotlin 一个公平的高性能对手，避免「拿 Kotlin 差实现对比 Rust」 |
| G5 | Microbenchmark | UniFFI 0.33.0 默认 JNA 往返（`List<Record>` / 扁平数组 / direct ByteBuffer） | 测端到端含封送成本与批大小曲线 |
| G6 | Microbenchmark | 手写 JNI（`jni-rs 0.22.5`）往返同 G5 数据格式 | 验证是否值得用样板代码换取额外 FFI 速度（若 G5 与 G6 差 <5%，MVP 留在 UniFFI） |
| G7（可选） | Microbenchmark | UniFFI `uniffi-bindgen-kotlin-jni` 实验后端 | 探索未来升级路径，不作首发依赖承诺 |
| G8 | 真机 Criterion 0.8.2 | Rust 纯内核各数据规模 | 剥离封送后看 Rust 算法理论上限与扩展性 |
| G9（可选） | Microbenchmark + Criterion | `panic="abort"` / `opt-level="s"` / `lto="fat"` 变体 | 只为体积/性能权衡提供数据，不预设它们更好 |

### 5.2 数据规模与批大小阶梯

- 约束规模阶梯：例如 `100 / 1,000 / 10,000 / 100,000` 条历史记录；约束求解同时按候选动作数、约束数或搜索空间阶梯分档（而不只是历史记录行数，因为约束求解复杂度往往随约束组合非线性增长）。
- 批大小阶梯：`batch = 1, 10, 100, 1,000, 全量`。对每批画「总耗时 / 批内条数」折线，找到边际成本摊平点。验收时确认热路径落在边际摊平区右侧，跨界+封送 < 总耗时 10%（理想 <5%）。
- 结果一致性：用相同输入校验 Kotlin 与 Rust 的输出计划/统计值一致（数值允许明确的浮点精度容差，离散约束结果要求完全等价），基准只测通过一致性的实现。

### 5.3 包体积、内存与冷启动量化

1. **包体积**：用 Android Studio APK Analyzer Compare（或 `apkanalyzer` / 解压 `du` 复核）对比 G0 与 G2/G3 在单 ABI `arm64-v8a` 下的 raw size、下载估算大小，分解到 `lib/arm64-v8a/libfitness_core.so`、`libjnidispatch.so`（若有）、JNA DEX 和 Rust 生成 Kotlin DEX 各多少。
2. **内存**：在 Macrobenchmark 或 `adb shell dumpsys meminfo <package>` 记录冷启动首屏稳定后与一次求解峰值后的 `Native Heap` PSS（Rust 分配计入 Native Heap，不在 Java Heap 里）与 `Java Heap`，确认没有 Rust 对象未 `close()` 导致的 Native Heap 持续上涨（循环调 1,000 次小任务后 Native Heap 应回落到平台期，不线性增长）。
3. **冷启动判定建议线**（供票据评审参考，可按产品实际调整）：
   - Rust 内核在目标规模下端到端 median 至少比优化后 Kotlin 快 **1.5–2x**，或提供不可替代的跨端一致性收益；
   - G2（lazy load）相对 G0 的 TTID median 回归在噪声范围内（例如 <10 ms 或 <3%）；若首屏必须用 Rust（G3），TTID median 回归建议控制在 **20–30 ms** 预算内且 TTID 仍满足业务目标（参考官方 <500 ms）；
   - 单 ABI release 下载体积增量建议 ≤ **1.5–2 MB**；
   - 开启 `isMinifyEnabled = true` 的 R8 release/benchmark 包上 UniFFI/JNI、回调、suspend、错误抛出、协程取消全链路测试通过。

---

## 6. 给《Rust 核心模块与 Compose 性能基准原型》和《技术栈锁定与 Rust 性能边界决策》的建议要点

1. 原型优先实现一个真实业务代表模块（推荐「训练计划约束求解」或「批量历史统计聚合」中数据最真实的一个），同时准备 Kotlin 优化版与 Rust 版，接口保持同一份输入/输出语义。
2. FFI 第一版用 UniFFI 0.33.0 默认 JNA direct mapping + 单个 Rust cdylib + `cargo-ndk 4.1.2` Gradle Exec 构建；Kotlin 侧对象用 `.use {}`/`close()` 显式释放，minSdk < 28 时设 `java_8_compatible = true`。
3. 传输格式对比至少测 `List<Record>` 与扁平数组/direct ByteBuffer 两组；批大小曲线是核心交付物之一。
4. 存储保持 Kotlin Room 唯一真相源，不在原型里引入 rusqlite 第二份库，避免把「跨进程/跨模块序列化」与「数据库迁移复杂度」混在一个原型里。
5. 冷启动同时测 `CompilationMode.None()`（国内非 Play 渠道安装初期关键参考）与 `CompilationMode.Partial()`（或默认 `CompilationMode.DEFAULT`）（Baseline Profiles 生效后），并对比 lazy load 与首屏同步 loadLibrary 两种加载时机。
6. 决策时只信真机 release-like（minify + non-debuggable + profileable）结果，报告 median 与波动、温控状态、APK 体积差与 Native PSS 差；不满足第 5.3 门槛的模块边界留在 Kotlin。

---

## 附：核心一手来源索引

- UniFFI：[GitHub](https://github.com/mozilla/uniffi-rs)、[tags](https://github.com/mozilla/uniffi-rs/tags)、[CHANGELOG](https://github.com/mozilla/uniffi-rs/blob/main/CHANGELOG.md)、[用户手册](https://mozilla.github.io/uniffi-rs/latest/index.html)、[Kotlin 配置](https://mozilla.github.io/uniffi-rs/latest/kotlin/configuration.html)、[Kotlin Gradle](https://mozilla.github.io/uniffi-rs/latest/kotlin/gradle.html)、[Kotlin 生命周期](https://mozilla.github.io/uniffi-rs/latest/kotlin/lifetimes.html)、[Futures/Async](https://mozilla.github.io/uniffi-rs/latest/futures.html)、[Foreign traits](https://mozilla.github.io/uniffi-rs/latest/foreign_traits.html)、[Types bytes](https://mozilla.github.io/uniffi-rs/latest/types/bytes.html)、[Types records](https://mozilla.github.io/uniffi-rs/latest/types/records.html)、[Types enums](https://mozilla.github.io/uniffi-rs/latest/types/enumerations.html)、[Types errors](https://mozilla.github.io/uniffi-rs/latest/types/errors.html)、[crates.io uniffi](https://crates.io/crates/uniffi)、[crates.io uniffi-bindgen-kotlin-jni](https://crates.io/crates/uniffi-bindgen-kotlin-jni)。
- JNI / JNA / 构建：[JNA](https://github.com/java-native-access/jna)、[JNA FAQ](https://github.com/java-native-access/jna/blob/master/www/FrequentlyAskedQuestions.md)、[Android JNI Tips](https://developer.android.com/training/articles/perf-jni)、[jni-rs](https://github.com/jni-rs/jni-rs)、[docs.rs jni](https://docs.rs/jni/0.22.5/jni/)、[cargo-ndk](https://github.com/bbqsrc/cargo-ndk)、[rust-android-gradle](https://github.com/mozilla/rust-android-gradle)、[rustc Android](https://doc.rust-lang.org/rustc/platform-support/android.html)、[Rust panic Reference](https://doc.rust-lang.org/reference/panic.html)、[Cargo profiles](https://doc.rust-lang.org/cargo/reference/profiles.html)、[NDK ABIs](https://developer.android.com/ndk/guides/abis)、[NDK C++ support](https://developer.android.com/ndk/guides/cpp-support)。
- 存储 / ART：[Room](https://developer.android.com/training/data-storage/room)、[Room KMP](https://developer.android.com/kotlin/multiplatform/room)、[rusqlite](https://github.com/rusqlite/rusqlite)、[SQLDelight](https://sqldelight.github.io/sqldelight/2.4.0/android_sqlite/)、[Baseline Profiles overview](https://developer.android.com/topic/performance/baselineprofiles/overview)、[Create Baseline Profiles](https://developer.android.com/topic/performance/baselineprofiles/create-baselineprofile)、[Configure Baseline Profiles](https://developer.android.com/topic/performance/baselineprofiles/configure-baselineprofiles)。
- 纯 Rust UI 与国内 SDK：[Slint Android](https://docs.slint.dev/latest/docs/slint/guide/platforms/mobile/android/)、[Dioxus 0.7 mobile](https://dioxuslabs.com/learn/0.7/guides/platforms/mobile/)、[Makepad](https://github.com/makepad/makepad)、[微信 Android 接入](https://developers.weixin.qq.com/doc/oplatform/Mobile_App/Access_Guide/Android.html)、[微信支付](https://pay.weixin.qq.com/wiki/doc/apiv3/open/pay/chapter2_5_2.shtml)、[支付宝 SDK](https://opendocs.alipay.com/open/08nz3k?pathHash=a2a5f4f6)、[华为推送接收](https://developer.huawei.com/consumer/cn/doc/hmscore-guides/android-basic-receivemsg-0000001087370610)。
- 性能工具链：[Macrobenchmark](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-overview)、[Macrobenchmark metrics](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-metrics)、[Microbenchmark](https://developer.android.com/topic/performance/benchmarking/microbenchmark-overview)、[Benchmark release notes](https://developer.android.com/jetpack/androidx/releases/benchmark)、[ProfileInstaller](https://developer.android.com/jetpack/androidx/releases/profileinstaller)、[App startup optimization](https://developer.android.com/topic/performance/appstartup/analysis-optimization)、[Compose tracing](https://developer.android.com/develop/ui/compose/tooling/tracing)、[RecompositionTracing sample](https://github.com/android/performance-samples/tree/main/RecompositionTracing)、[simpleperf](https://android.googlesource.com/platform/system/extras/+/master/simpleperf/doc/README.md)、[Criterion](https://bheisler.github.io/criterion.rs/book/getting_started.html)、[Criterion CLI](https://bheisler.github.io/criterion.rs/book/user_guide/command_line_options.html)。
