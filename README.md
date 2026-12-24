# 健身 App MVP（Fitness MVP）

国内安卓原生健身 App（Kotlin 2 + Jetpack Compose M3 + Hilt + Room + Retrofit + Navigation Compose）+ Node 22 / TypeScript / Hono / PostgreSQL 后端。

主规格见 `docs/specs/fitness-mvp-spec.md`，领域词汇见 `GLOSSARY.md`，架构决策见 `docs/adr/`。

---

## 1. 后端启动与测试（`server/`）

要求：Node.js 22 LTS、本地 PostgreSQL（开发默认 `127.0.0.1:55432`，生产参考 `server/docker-compose.yml` 中的 PostgreSQL 16）。

```bash
cd server
npm ci

# 可选：创建开发库并配置环境变量（默认连接串见下）
# createdb -h 127.0.0.1 -p 55432 -U postgres fitness_dev
export DATABASE_URL="postgresql://postgres@127.0.0.1:55432/fitness_dev"
# export PORT=3000

# 启动开发服务器（启动时自动执行幂等 SQL 迁移）
npm run dev        # 或 npm start（tsx src/index.ts）

# 单独执行迁移 / 类型检查 / 测试
npm run migrate    # 使用 DATABASE_URL
npm run typecheck
npm test           # 默认连接独立测试库 fitness_test_t01（可用 TEST_DATABASE_URL 覆盖）
```

- 本地开发库不存在时先 `createdb -h 127.0.0.1 -p 55432 -U postgres fitness_dev`；测试库 `fitness_test_t01` 不存在时迁移测试会自动创建。
- `.npmrc` 已配置 `https://registry.npmmirror.com` 镜像；环境变量示例见 `server/.env.example`。
- Docker 部署参考：`cd server && docker compose up --build`（`server/docker-compose.yml`：app + postgres:16）。
- 健康检查：`GET /healthz`；公开价格接口：`GET http://localhost:3000/api/v1/billing/products`（无需 Token）。

### `GET /api/v1/billing/products` 响应契约

```json
{
  "products": [
    { "productCode": "PRO_MONTH", "tier": "PRO", "durationDays": 30, "amountFen": 2500 },
    { "productCode": "PRO_YEAR", "tier": "PRO", "durationDays": 365, "amountFen": 15800 },
    { "productCode": "MAX_MONTH", "tier": "MAX", "durationDays": 30, "amountFen": 4900 },
    { "productCode": "MAX_YEAR", "tier": "MAX", "durationDays": 365, "amountFen": 29800 }
  ]
}
```

### 后端代码结构（后续票据扩展位置）
- 入口：`server/src/index.ts`（启动先跑迁移，再 `@hono/node-server` 监听；`SIGINT/SIGTERM` 优雅退出）。
- Hono 应用装配：`server/src/app.ts`（`createApp()`，测试用 `app.fetch` 直接测 HTTP 接缝）。
- 迁移器：`server/src/migrate.ts`（`runMigrations({ databaseUrl, migrationsDir? })`；`schema_migrations` 记录表 + `pg_advisory_xact_lock` 事务内幂等执行）。
- SQL 迁移文件：`server/migrations/NNN_name.sql`（按文件名升序执行；已执行文件名不再重跑）。
- 数据库客户端：`server/src/db.ts`（`postgres.js` 工厂）；日志：`server/src/logger.ts`（Pino）；配置：`server/src/config.ts`（Zod 校验环境变量）。
- 价格常量真值：`server/src/modules/billing/products.ts`（`BILLING_PRODUCTS`），下单与回调验签金额必须复用此表。

---

## 2. 安卓编译与测试

- JDK：**Temurin JDK 17**（不要用 OpenJDK 27）。
- Android SDK：`platforms/android-35`、`build-tools/35.0.0`（各模块已显式固定 `buildToolsVersion = "35.0.0"`，避免离线环境自动下载 SDK）、NDK `26.3.11579264`。
- 仓库根目录写 `local.properties`（已 gitignore）：
  ```properties
  sdk.dir=/Users/jwj/Library/Android/sdk
  ```
- Gradle Wrapper 固定 `8.10.2`（`distributionUrl` 指向腾讯云镜像）；仓库配置为阿里云 google/central/gradle-plugin 镜像优先 + `google()` / `mavenCentral()` 兜底。

```bash
export JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home
./gradlew :app:assembleDebug testDebugUnitTest

# 如需改后端地址（默认模拟器 http://10.0.2.2:3000，覆盖 gradle.properties 的 apiBaseUrl）
./gradlew :app:assembleDebug -PapiBaseUrl=http://192.168.1.10:3000
```

- `BASE_URL` 读取位置：`BuildConfig.API_BASE_URL`（`:core:network` 与 `:app` 均已注入，网络层 `NetworkModule` 统一使用 `com.fitness.core.network.BuildConfig.API_BASE_URL`）。
- 模拟器直连宿主机后端需后端监听 `0.0.0.0`（`src/index.ts` 默认 `HOST=0.0.0.0`）；`network_security_config.xml` 已放行 `10.0.2.2`/`localhost`/`127.0.0.1` 明文 HTTP。
- Robolectric：本地 JVM 测试走 `org.robolectric:robolectric:4.13`（测试指定 `@Config(sdk = [34])`），根 `build.gradle.kts` 已为所有 `Test` 任务配置 `robolectric.dependency.repo.url` 指向阿里云 central。

---

## 3. 模块结构与关键约定（供 T02–T10 复用）

规格 8.2 全部 10 个 Gradle 模块已在 `settings.gradle.kts` 注册，后续票据**不需要改 `settings.gradle.kts` 或根 `build.gradle.kts`**。

| 模块 | 目录 / namespace | 现有骨架与入口 |
|---|---|---|
| `:app` | `app/` · `com.fitness.app`（applicationId `com.fitness.mvp`） | `FitnessApplication`、`MainActivity`、`FitnessApp.kt`（`FitnessRoutes` + 底部导航 `首页/训练/我的` + `enterprise` 路由）；`Theme.Fitness`；release R8+资源压缩+`arm64-v8a`，Baseline Profile 插件已挂载 |
| `:core:ui` | `core/ui/` · `com.fitness.core.ui` | `com.fitness.core.ui.theme.FitnessTheme`（深色 M3 主题，`FitnessAccent` 等颜色常量） |
| `:core:database` | `core/database/` · `com.fitness.core.database` | `FitnessDatabase`（version 1，schema 导出至 `core/database/schemas`）、`WorkoutRecordEntity`、`WorkoutRecordDao`、`DatabaseModule`（Hilt 提供 DB/DAO） |
| `:core:network` | `core/network/` · `com.fitness.core.network` | `NetworkModule`（Json/OkHttp/Retrofit/`BillingApi`）、`BillingApi`、`BillingProductDto`、`BillingProductsResponse` |
| `:core:engine` | `core/engine/` · `com.fitness.core.engine`（纯 Kotlin JVM 模块） | `AdaptiveEngine` 接口、`KotlinAdaptiveEngine` 参考实现占位 |
| `:feature:home` | `feature/home/` · `com.fitness.feature.home` | `HomeScreen(onNavigateToProfile)` 占位 |
| `:feature:workout` | `feature/workout/` · `com.fitness.feature.workout` | `WorkoutScreen()` 占位 |
| `:feature:billing` | `feature/billing/` · `com.fitness.feature.billing` | `BillingRepository` / `BillingRepositoryImpl`、`FALLBACK_BILLING_PRODUCTS`、`BillingRepositoryModule`、`ProfileViewModel`、`ProfileScreen`（文件：`feature/billing/src/main/java/com/fitness/feature/billing/ui/ProfileScreen.kt`，显示四档价格卡片及兜底「本地缓存价格」横幅） |
| `:feature:enterprise` | `feature/enterprise/` · `com.fitness.feature.enterprise` | `EnterpriseScreen(onBack)` 占位 |
| `:engine:rust` | `engine/rust/`（Gradle projectDir 映射）· `com.fitness.engine.rust` | Android library 空壳，`RustEngineBridge` 占位，已配 JNA `aar` 依赖供 UniFFI 使用 |

### `gradle/libs.versions.toml` 常用 alias（后续直接用 `libs.*`，不要写死版本）
- 插件：`libs.plugins.android.application` / `android.library` / `kotlin.android` / `kotlin.jvm` / `kotlin.compose` / `kotlin.serialization` / `ksp` / `hilt` / `baselineprofile`
- Compose：`libs.compose.bom`（platform）、`compose.ui`、`compose.ui.graphics`、`compose.ui.tooling(.preview)`、`compose.material3`、`compose.material.icons.extended`、`compose.ui.test.junit4`、`compose.ui.test.manifest`、`androidx.activity.compose`、`androidx.lifecycle.runtime.compose`、`androidx.lifecycle.viewmodel.compose`
- 导航/Hilt：`androidx.navigation.compose`、`hilt.android`、`hilt.compiler`、`hilt.navigation.compose`
- Room：`room.runtime`、`room.ktx`、`room.compiler`、`room.testing`
- 网络/序列化/协程：`retrofit`、`retrofit.converter.kotlinx.serialization`、`okhttp`、`okhttp.logging.interceptor`、`kotlinx.serialization.json`、`kotlinx.coroutines.android` / `kotlinx.coroutines.core` / `kotlinx.coroutines.test`
- 图片/动画/Rust：`coil.compose`、`lottie.compose`、`jna`
- 测试：`junit`、`androidx.test.core`、`androidx.test.ext.junit`、`robolectric`

### 测试接缝说明
- 后端 HTTP：`server/test/billing-products.test.ts`（`createApp().fetch` 断言规格常量，不依赖后端实现代码里的常量）。
- 后端迁移幂等：`server/test/migration.test.ts`（在 `fitness_test_t01` 连跑两次迁移器，验证表存在、`schema_migrations` 不重复、`tier` CHECK 约束生效）。
- Android `BillingRepository`：`feature/billing/src/test/java/com/fitness/feature/billing/BillingRepositoryTest.kt`（Fake `BillingApi`，验证映射、网络 IOException 兜底、非 IOException 异常兜底）。
- Android Room DAO：`core/database/src/test/java/com/fitness/core/database/WorkoutRecordDaoTest.kt`（Robolectric 内存库，验证插入查询与 `clientUuid` 去重）。

---

## 4. 动作库与权益预览（T02）

- **预置数据**：`core/database/src/main/assets/seed/exercises.json`（80 个动作，`id` 1..80，前 40 个 `is_free=true`；`body_part` 取值为 `胸/背/肩/腿臀/手臂/核心`，`equipment` 取值为 `徒手/哑铃/器械`）。Room DB 版本为 2，首次建库通过 `ExerciseSeedCallback`（`onCreate` 事务内原子导入）写入；离线重生成脚本：`scripts/generate_exercise_content.py`。
- **Lottie 与首帧图**：位于 `:feature:workout` assets 下 `lottie/<slug>.json`（2.4s 循环）与 `thumbnails/<slug>.webp`（240×240 首帧静态图，避免闪白）。可复用组件：`com.fitness.feature.workout.ui.components.ExerciseLottie`。
- **权益抽象（供 T05 替换）**：接口 `com.fitness.core.database.entitlement.EntitlementProvider`（`Tier` 枚举 `FREE/PRO/MAX` 同包），默认 `@Binds` 在 `com.fitness.core.database.di.EntitlementModule` 绑定到 `PreviewEntitlementProvider`（默认 FREE，可 `setPreviewTier(Tier)` 或动作库右上角「预览档位」胶囊切换）。T05 接入真实权益源时修改 `EntitlementModule` 绑定目标即可。
- **页面与路由**：`com.fitness.feature.workout.ui.ExerciseLibraryScreen` / `ExerciseDetailScreen` / `ExerciseDetailViewModel`；内部路由 `ExerciseLibraryRoutes`（`exercise_library`、`exercise_detail/{exerciseId}`）由 `ExerciseLibraryNavHost(onUpgradeClick)` 承载；`:app` 路由为 `FitnessRoutes.EXERCISE_LIBRARY`（底部「动作库」Tab 与「训练」页入口均可进入）。
- **测试**：`ExerciseDaoTest`（Room 预置/过滤/替代/<16ms 基准）、`ExerciseDetailViewModelTest`（Free 锁前 2 步与 PRO 解锁）、`ExerciseSeedIntegrityTest`（文案条数与 Lottie/WebP 资源合法性）。
