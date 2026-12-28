# Fitness MVP（纯本地离线 · 高性能精简版）

> **v0.03 架构重置（PR1）**：项目从 12 模块商业化全栈精简为 **3 模块纯本地离线健身记录 App**。
> 原 `v0.02` 商业化/服务端/Rust 版本完整存档于 Git Tag `archive/commercial-mvp-v0.02` 与分支 `legacy/commercial`（基线 `27ca79e`）。

## 核心原则

- **高性能低占用**：纯 Kotlin + Jetpack Compose + Room，零 Rust/JNA 跨边界拷贝（实测纯 Kotlin 自适应引擎比 Rust UniFFI 快 11.4x），Release 开启 R8 + 资源压缩 + Baseline Profile，仅打包 `arm64-v8a`。
- **零联网 · 零第三方 SDK**：`AndroidManifest.xml` 不申请 `INTERNET` 权限，仅保留 `VIBRATE` 震动提醒。
- **数据归用户所有**：100% 离线本地存储（即将于 PR2 接入 SAF JSON 全量备份/恢复 + CSV UTF-8 BOM 逐组流水导出）。
- **无订阅墙**：内置 80 个标准动作（含 80 套 Lottie 骨骼动画与 WebP 缩略图）、16 套预制训练计划、纯 Kotlin 自适应计划引擎及完整统计全部免费本地可用。

## 模块结构（3 模块）

```text
:app               # 单主应用模块（内部按 com.fitness.{app, core.ui, core.database, core.engine, feature.home, feature.workout} 分域）
:baselineprofile   # Baseline Profile 采集模块
:macrobenchmark    # 启动 TTID 与滚动帧率基准测试模块（Macrobenchmark 1.5.0）
```

## 演进路线（分批小 PR）

- [x] **PR1（本分支 `refactor/local-first-slim` / `v0.03`）**：移除 `server/`、`:engine:rust`、`:core:network`、`:feature:billing`、`:feature:enterprise`、微信/支付宝 SDK、JNA、首启隐私弹窗；合并为 3 模块；纯 Kotlin 自适应引擎免费开放；精简 CI 与 `AndroidManifest`。
- [ ] **PR2**：Room 逐组明细 Schema（含 8 种动作计量类型 + 备选动作 + 自定义动作）+ 自由空白训练 + SAF JSON v1 全量备份/恢复 + CSV UTF-8 BOM 逐组流水导出。
- [ ] **PR3**：复用 `prototype/xunji-workout-ui`（A · 手账表格流 + 大字版吸收 B 手感）+ 力量专属定制数字键盘 + 杠铃片 0/1 DP 计算抽屉 + 历史回填 + 显式草稿条 + 悬浮正/倒双计时（`setUsesChronometer`）。
- [ ] **PR4**：`今日 / 计划 / 动作 / 统计` 4 Tab 重排 + 健身房开关（按钮大小/列序/常亮/震动/纯文本隐藏动画模式）+ 单动作 1RM 与容量趋势图 + 包体/TTID 基准报告。

## 构建与测试

```bash
export JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home
export ANDROID_HOME="$HOME/Library/Android/sdk"

# 单元测试 + Debug 构建
./gradlew :app:testDebugUnitTest :app:assembleDebug

# Release 构建（R8 + 资源压缩 + 仅 arm64-v8a）
./gradlew :app:assembleRelease
```

## 目录与历史资料

- `docs/`：历史规格、性能报告与基准报告（待 PR2–PR4 逐步更新对齐新架构）。
- `archive/commercial-mvp-v0.02` / `legacy/commercial`：`v0.02` 完整商业化栈与服务端代码存档。
- `prototype/xunji-workout-ui`：增强跟练页 A/B/C 三套交互原型分支。
- `research/xunji-*`：训记领域模型、1RM/杠铃片/容量、计时器等专题调研分支。
