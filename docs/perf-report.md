# T10 性能与打包验收报告（规格 8.3、11.3）

测量日期：2026-12-25（分支 `impl/t10-release-compliance`）。

> 结论摘要：**Release APK 包体积与 ABI 红线通过**（3.583 MB / 3.417 MiB，远小于 25 MB；仅含 `arm64-v8a`；Rust `.so` 约 541 KiB，远小于 1.5–2 MB 增量预算；R8 与 Baseline Profile 均已真实打包生效）。**模拟器冷启动基准已真实跑通**：Partial TTID 中位数 952.1 ms、None 中位数 1676.8 ms，模拟器上未达到 <500ms 目标（且首启首帧为隐私弹窗）。**滚动 `FrameTimingMetric` 在本机 API 33 无头模拟器上未产出帧样本**，已记录确切错误与根因证据，**未编造任何帧率数字**，需按文末命令在真机复测验收。

---

## 1. Release APK 实测（发布产物接缝）

- 构建命令：`./gradlew :app:assembleRelease`（Rust 交叉编译任务 `:engine:rust:buildRustAndroidRelease` 自动执行成功，使用 NDK 26.3.11579264 `aarch64-linux-android24-clang` 链接器）。
- 产物路径：`app/build/outputs/apk/release/app-release.apk`
- **精确大小**：
  - `3,583,014` 字节 = **3.583 MB**（十进制，÷1,000,000）/ **3.4170 MiB**（÷1,048,576）
  - 红线 `< 25 MB`：**通过**（约为上限的 14.3%）。
- 压缩与混淆配置（`app/build.gradle.kts`）：
  - `isMinifyEnabled = true`、`isShrinkResources = true`、`isDebuggable = false`
  - R8 mapping 文件：`app/build/outputs/mapping/release/mapping.txt`（40,259,282 字节）
  - `proguard-rules.pro` 补全 kotlinx.serialization、Retrofit/OkHttp、Hilt/Room、JNA/UniFFI（含 `com.sun.jna.Callback` 与 `Structure` 字段）、微信 OpenSDK、支付宝 SDK keep 规则；构建期仅有微信 SDK 旧字节码 stack map 提示性 WARNING，无 Missing class 错误。
  - APK 内保留完整 80 个 Lottie JSON 与 80 张 WebP 缩略图；`uniffi.fitness_engine_rust.UniffiLib` 等类未被 R8 裁掉（`apkanalyzer dex packages` 已确认）。
- 签名说明：**本地测试签名**（非生产密钥）：
  - 默认使用 Android SDK 自带 debug keystore（`apksigner verify --print-certs`：Signer certificate DN = `C=US, O=Android, CN=Android Debug`，v2 签名校验通过）。
  - 也支持根目录 `keystore.properties`（已 gitignore）注入本地临时测试 keystore；生产上架必须替换为正式 `storeFile`/密码（见 `docs/release-checklist.md`）。

### `lib/` 目录 `.so` 清单（仅 `arm64-v8a`）

`unzip -l` 实测 `lib/` 下只有 `arm64-v8a` 一个 ABI 目录（release `ndk.abiFilters` 已裁剪掉 JNA AAR 自带的其他 ABI `libjnidispatch.so`）：

| 路径 | 未压缩字节数 | 约合 KiB | 说明 |
|---|---:|---:|---|
| `lib/arm64-v8a/libfitness_engine_rust.so` | 554,016 | 541.03 KiB（0.528 MiB） | T07 Rust 自适应引擎 UniFFI 库 |
| `lib/arm64-v8a/libjnidispatch.so` | 157,720 | 154.02 KiB | JNA 5.14 原生桥（仅 arm64 保留） |
| `lib/arm64-v8a/libandroidx.graphics.path.so` | 10,096 | 9.86 KiB | AndroidX graphics-path 自带原生库（非 JNA） |

- AGP 对原生库采用页对齐未压缩存储（zip 内 `compressed_size == file_size`），因此 `libfitness_engine_rust.so` 对 APK 的直接体积增量为 **554,016 字节（0.528 MiB）**，满足 **≤1.5–2 MB** 预算红线。
- 未发现任何 `armeabi-v7a` / `x86` / `x86_64` `.so`。

## 2. Baseline Profiles 接入与实测

- `:app` 保持 `androidx.baselineprofile` 插件（1.3.4）与 `profileinstaller` 依赖；新增 `:baselineprofile` 模块（`baselineprofile/`，`com.android.test` + `androidx.baselineprofile` 插件）与 `BaselineProfileGenerator` 测试，并在 `:app` 声明 `"baselineProfile"(project(":baselineprofile"))`。
- **真实采集过程**：
  1. 构建非混淆 `nonMinifiedRelease` 目标包（避免混淆名在二次 R8 映射时不匹配）：`./gradlew :app:assembleNonMinifiedRelease :baselineprofile:assembleNonMinifiedRelease`。
  2. 在模拟器上通过 `am instrument` 执行 `BaselineProfileRule.collect`（覆盖冷启动 → 隐私同意 → 首页/动作/计划/我的 Tab 切换），两次运行分别耗时 **83.6s**、**78.2s**，均 `OK (1 test)`。
  3. 生成未混淆文本 Profile（2,319,395 字节，9 千余条规则）入库于：
     `app/src/release/generated/baselineProfiles/baseline-prof.txt`（AGP `mergeReleaseArtProfile` 官方输入目录之一，且仅作用于 `release` 变体，避免与 `nonMinifiedRelease` 混淆名冲突）。
  4. 重新 `./gradlew :app:assembleRelease`：`mergeReleaseArtProfile` → `expandReleaseArtProfileWildcards` → `compileReleaseArtProfile` 全部真实重跑；R8 映射后规则文本 420,052 字节，APK 内打包产物：
     - `assets/dexopt/baseline.prof`：**8,001 字节**
     - `assets/dexopt/baseline.profm`：**874 字节**

## 3. 模拟器环境与 Hypervisor 检查

- `emulator -accel-check` 输出（退出码 0，**Hypervisor 可用**）：
  ```text
  accel:
  0
  Hypervisor.Framework OS X Version 26.6
  ```
  macOS 上 `/dev/kvm` 不存在属正常，使用 macOS Hypervisor.framework 加速。
- 专用 AVD：`fitness_avd`（`system-images;android-33;google_apis;arm64-v8a`，API 33，`ro.build.type=userdebug`，支持 `adb root` 与 ART `cmd package compile`）。
- 启动命令（仅针对 `emulator-5556`）：
  `emulator -avd fitness_avd -port 5556 -no-window -no-audio -gpu swiftshader_indirect -no-boot-anim -no-snapshot`
  轮询 `getprop sys.boot_completed` 约 **15 秒**返回 `1` 完成启动，测试结束后已用 `adb -s emulator-5556 emu kill` 关闭。
- **用户其他模拟器保护**：本机当时已有用户模拟器 `xunji_test`（`emulator-5554`）在运行。由于 AGP `connected*AndroidTest` 会向所有在线设备并发分发测试，本次全程使用 `adb -s emulator-5556` 定点安装与 `am instrument` 运行基准，**绝未触碰 `xunji_test`**（结束后核验 `emulator-5554` 上健身相关包数量为 0，进程保持在线）。

## 4. Macrobenchmark 1.5.0 冷启动 TTID 实测

- 依赖版本：`androidx.benchmark:benchmark-macro-junit4:1.5.0`（模块 `macrobenchmark/`）。
- 被测包：`com.fitness.mvp` 的 release APK（已含上节生成的 Baseline Profile，非 debuggable，R8 开启）。
- 参数：`StartupTimingMetric()`、`StartupMode.COLD`、每组 `iterations = 10`，测试前 `pressHome()`。模拟器运行需显式豁免 `EMULATOR` 检查（传 `-e androidx.benchmark.suppressErrors EMULATOR`，或在 `macrobenchmark/build.gradle.kts` 已配置的 `testInstrumentationRunnerArguments` 中默认豁免）。
- 执行命令（在 `:app:assembleRelease` 后安装目标 APK 与 `:macrobenchmark:assembleBenchmark` 产出的测试 APK）：
  ```bash
  adb -s emulator-5556 shell am instrument -w -r \
    -e androidx.benchmark.suppressErrors EMULATOR \
    -e class com.fitness.macrobenchmark.StartupBenchmark \
    com.fitness.macrobenchmark/androidx.test.runner.AndroidJUnitRunner
  ```
  结果：`Time: 98.48`，`OK (2 tests)`。

| 测试方法 | CompilationMode | 迭代数 | TTID min (ms) | TTID median (ms) | TTID max (ms) |
|---|---|---:|---:|---:|---:|
| `StartupBenchmark.startupPartial` | `Partial()` | 10 | 736.8 | **952.1** | 1704.9 |
| `StartupBenchmark.startupNone` | `None()` | 10 | 529.7 | **1676.8** | 2114.6 |

分析（诚实记录，不外推为真机数字）：
- Partial 中位数较 None 降低约 **43.2%**（952.1 vs 1676.8 ms），Baseline Profile 收益方向明确。
- 两组中位数均**高于 500ms 目标**。原因/口径说明：
  1. 模拟器为无头软件渲染（`swiftshader_indirect`），CPU/GPU 调度与真机差异大，Macrobenchmark 自身也输出 `Running on Emulator ... not representative of real user devices` 警告。
  2. 测量模式为未清同意状态的 fresh 数据清理（Macrobenchmark 默认清应用数据），因此冷启动首个可视界面是**隐私政策弹窗**（首屏 TTID 口径为初始界面显示，非首页列表内容显示）。
- 判定：**模拟器 TTID <500ms 未达标**，必须按第 6 节命令在真机（联网/断网与已同意隐私状态分别说明）复测验收。

## 5. 滚动帧率基准实测尝试与确切失败原因

- 测试类：`macrobenchmark/src/main/java/com/fitness/macrobenchmark/ScrollBenchmark.kt`
  - `FrameTimingMetric()`、`CompilationMode.Partial()`、`iterations = 5`、`StartupMode.COLD`
  - `setupBlock`：冷启动 → 若出现隐私弹窗点击「同意并继续」→ 点击底部「动作」进入动作库 → 等待 `By.scrollable(true)` 出现。
  - 测量块：定位垂直滚动 `LazyColumn`（过滤掉横向筛选 Chip 行，取高度大于宽度的 `scrollable` 节点）并上下滑动。
- 执行命令：
  ```bash
  adb -s emulator-5556 shell am instrument -w -r \
    -e androidx.benchmark.suppressErrors EMULATOR \
    -e class com.fitness.macrobenchmark.ScrollBenchmark \
    com.fitness.macrobenchmark/androidx.test.runner.AndroidJUnitRunner
  ```
- **两次尝试均失败（如实记录）**：
  - 第一次用 `UiObject2.swipe(Direction.UP/DOWN, 0.85f)`：耗时 `42.438s`，报 `java.lang.IllegalArgumentException: At least one result is necessary, 0 found for frameDurationCpuMs`。
  - 第二次改为显式 60 步 `device.swipe(...)` 慢速触控手势：耗时 `79.092s`，同样报 `0 found for frameDurationCpuMs`。
- 根因排查证据：
  - 节点定位与滑动本身未抛错（列表节点存在且手势已发出），5 个迭代的 `.perfetto-trace` 文件均已生成（单份约 2.29 MB）。
  - 拉取 trace 用 `strings` 检索 `actual_frame_timeline` / `expected_timeline` / `Choreographer` / `DrawFrame` / 包名均无帧时间线切片——本镜像 `system-images;android-33;google_apis;arm64-v8a` 无头模拟器的 SurfaceFlinger FrameTimeline 未进入 Perfetto trace，导致 Macrobenchmark `FrameTimingMetric` 解析 `frameDurationCpuMs` 得到 0 个样本。
  - 旁证：手动滑动后执行 `dumpsys gfxinfo com.fitness.mvp` 显示 `Total frames rendered: 91`（其中软件渲染下 `Janky frames: 71 (78.02%)`）——说明 App 确实在渲染与滚动，只是模拟器 trace 缺帧时间线数据。该 gfxinfo 数字仅为软件 GPU 诊断参考，**不作为 Macrobenchmark 帧率验收结果，也不用于宣称 60Hz 无 jank 通过**。

## 6. 真机一键复现命令与前置条件

前置条件：
1. 一台 **非模拟器**的实体 Android 手机（建议 60Hz 或 120Hz 目标机型各一），开启「开发者选项 → USB 调试」，`adb devices` 只连这一台测试设备（避免向无关模拟器分发任务）；关闭省电模式、解锁屏幕并保持亮屏。
2. 本机环境：Temurin JDK 17、`ANDROID_HOME` 已配置、Rust `~/.cargo/bin` 在 `PATH`；macOS 27 本机执行 Rust 相关任务前确保 `SDKROOT` 指向 15–26 SDK（Gradle `:engine:rust` 已内置自动选择 15–26 SDK 逻辑，命令行直接跑 `cargo test` 时需 `export SDKROOT=/Library/Developer/CommandLineTools/SDKs/MacOSX15.sdk` 或对应 15–26 版本目录）。
3. 目标包名固定 `com.fitness.mvp`（release / benchmark 变体无 applicationId 后缀）。

一键构建与跑基准（只连一台真机时可直接用 Gradle connected 任务）：

```bash
export JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home
export ANDROID_HOME=/Users/jwj/Library/Android/sdk

# 方式 A：Gradle 标准任务（重新生成 Profile 并跑 Macrobenchmark 1.5.0）
./gradlew :app:assembleRelease :macrobenchmark:assembleBenchmark :baselineprofile:assembleNonMinifiedRelease
./gradlew :baselineprofile:connectedNonMinifiedReleaseAndroidTest
./gradlew :macrobenchmark:connectedBenchmarkAndroidTest

# 方式 B：多设备在线但只测指定真机（推荐，-s <serial> 定点不碰其他设备；真机无需 EMULATOR 豁免）
./gradlew :app:assembleRelease :macrobenchmark:assembleBenchmark
adb -s <真机序列号> install -r -d app/build/outputs/apk/release/app-release.apk
adb -s <真机序列号> install -r -d macrobenchmark/build/outputs/apk/benchmark/macrobenchmark-benchmark.apk
adb -s <真机序列号> shell am instrument -w -r \
  -e class com.fitness.macrobenchmark.StartupBenchmark \
  com.fitness.macrobenchmark/androidx.test.runner.AndroidJUnitRunner
adb -s <真机序列号> shell am instrument -w -r \
  -e class com.fitness.macrobenchmark.ScrollBenchmark \
  com.fitness.macrobenchmark/androidx.test.runner.AndroidJUnitRunner
```

- 若要在真机重新生成 Baseline Profile 并固化进源码：执行 `./gradlew :baselineprofile:generateReleaseBaselineProfile`（插件会把 Profile 写入 `app/src/release/generated/baselineProfiles/` 对应源集目录；若手动 `BaselineProfileRule` 采集，记得把 `app/src/release/generated/baselineProfiles/baseline-prof.txt` 同步更新后再 `./gradlew :app:assembleRelease`）。
- 验收判定标准（规格 8.3 / 11.3）：
  - 冷启动 TTID 中位数 `Partial()` < 500ms（对比 `None()` 记录提升幅度）；若希望单独测「已同意后首页内容 TTID」而非隐私弹窗，可在测试 `setupBlock` 中预先同意或测试已同意状态重启，需与本次口径区分记录。
  - 滚动 `FrameTimingMetric` 正常产出 `frameDurationCpuMs` / `frameOverrunMs` 样本，60Hz 设备无 jank、120Hz 设备目标 >110fps。
