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

### `POST /api/v1/enterprise/leads` 企业咨询线索契约（规格 6.2、9.2、11.2）

公开接口（无鉴权、有限流），迁移文件 `server/migrations/002_enterprise_leads.sql`（建表 `enterprise_leads` 与 `webhook_deliveries`）。

- 请求 JSON：
  - `company_name`：必填，去首尾空格后 2–60 字（入库为去空格后的值）。
  - `contact_name`：必填，1–30 字。
  - `contact_info`：必填，5–40 字；若前 11 位为纯数字则整体须满足 `^1[3-9]\d{9}$`（微信号等不满足 11 位纯数字前缀的按 5–40 长度校验）。
  - `headcount_range`：必填枚举 `20-50 | 50-200 | 200-500 | 500+`。
  - `notes`：选填，≤500 字（空串按 `NULL` 存储）。
  - `captchaToken`：选填，人机验证令牌。
- 成功响应：`201 { "lead_id": 123, "message": "提交成功，顾问将在 1 个工作日内联系您", "captchaRequired": false }`。
- 校验失败：`400 { "error": "<中文原因>", "field": "<字段名>" }`。
- 防刷规则：
  - IP 取 `x-forwarded-for` 首段（兜底 `x-real-ip` / `127.0.0.1`）；同一 IP 60 秒内最多 1 次成功落库提交，超限返回 `429 { "error": "已收到提交，请勿重复操作", "message": "已收到提交，请勿重复操作" }`。
  - 同一 `contact_info` 在 24 小时内若 `company_name` / `contact_name` / `headcount_range` / `notes` 完全一致，直接返回首次的 `lead_id`（201），不新增行、不重复推群（通过事务咨询锁 + 条件查询保证并发安全，不阻塞 24h 后的正常再咨询）。
  - 同一 IP 近 24 小时已有 ≥3 条线索（本次为第 4 次及以上）时响应 `captchaRequired: true`；设置 `ENTERPRISE_CAPTCHA_ENABLED=true` 后强制校验 `captchaToken`（默认要求非空，可通过 `createApp({ verifyCaptcha })` 注入滑块/图形验证码核验钩子）。
- 企微 Webhook 异步投递（`server/src/modules/enterprise/deliveries.ts`）：
  - 环境变量 `WECOM_WEBHOOK_URL`（测试或调用方可通过 `createApp({ wecomWebhookUrl })` 覆盖，覆盖值优先于环境变量）。
  - **未配置（空字符串）时的明确行为**：不发起任何外部网络请求，后台异步将对应 `webhook_deliveries.delivered_at` 置为当前时间、`last_error = NULL` 并记录 `wecom_webhook_not_configured_marked_delivered` 日志（视为本地未接入企微、无需外发）。
  - 配置了 URL 时：事务提交后立即返回 201（后台 `setImmediate` 触发首次投递，绝不 await 企微网络）；POST Markdown 消息（`msgtype: "markdown"`，含规格 6.2 模板），请求超时 `AbortSignal.timeout(5000)`。仅 HTTP 2xx 且响应 JSON `errcode === 0` 判成功。
  - 失败（网络错误、超时、非 2xx 或 `errcode !== 0`）记录 `last_error`，按 **1m / 5m / 15m** 排定 `next_retry_at`（即初始尝试失败后重试 3 次，共最多 4 次尝试，`attempt_count` 达 4 后停止重试并打 ERROR 日志、触发 `onExhausted` 告警钩子）。
  - `src/index.ts` 启动时开启 10 秒周期定时器调用 `processDueDeliveries()` 扫描数据库到期任务（进程重启后自动从未完成的 `webhook_deliveries` 恢复）；测试可直接调用公开的 `createEnterpriseDeliveryService({ sql, webhookUrl }).processDueDeliveries(now)` 注入时间驱动，无需 sleep。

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
| `:feature:enterprise` | `feature/enterprise/` · `com.fitness.feature.enterprise` | `EnterpriseInquiryScreen(onBack, viewModel)`（`EnterpriseScreen(onBack)` 直接委托给它，`FitnessApp` 路由 `"enterprise"` 无需改动）；`EnterpriseViewModel`（表单校验、防重复提交、失败保留表单可重试、成功清空展示 `lead_id` 回执） |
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
- **权益抽象（T05 已切真实权益源）**：接口 `com.fitness.core.database.entitlement.EntitlementProvider`（`Tier` 枚举 `FREE/PRO/MAX` 同包），默认 `@Binds` 在 `com.fitness.core.database.di.EntitlementModule` 绑定到 `CachedEntitlementProvider`（读取 `EntitlementCache` 本地缓存并做本地到期校验，由 `EntitlementSyncer` 同步后端写入）。`PreviewEntitlementProvider` 类仍保留供测试与本地预览直接实例化使用。
- **页面与路由**：`com.fitness.feature.workout.ui.ExerciseLibraryScreen` / `ExerciseDetailScreen` / `ExerciseDetailViewModel`；内部路由 `ExerciseLibraryRoutes`（`exercise_library`、`exercise_detail/{exerciseId}`）由 `ExerciseLibraryNavHost(onUpgradeClick)` 承载；`:app` 路由为 `FitnessRoutes.EXERCISE_LIBRARY`（底部「动作库」Tab 与「训练」页入口均可进入）。
- **测试**：`ExerciseDaoTest`（Room 预置/过滤/替代/<16ms 基准）、`ExerciseDetailViewModelTest`（Free 锁前 2 步与 PRO 解锁）、`ExerciseSeedIntegrityTest`（文案条数与 Lottie/WebP 资源合法性）。

---

## 5. 双通道登录与打卡云同步（T04）

### 后端 API（前缀 `/api/v1`，迁移文件 `server/migrations/003_auth_workout_sync.sql`）
- `POST /api/v1/auth/sms/send`：入参 `{ phone }`（11 位大陆手机号 `^1[3-9]\d{9}$`）。6 位验证码、5 分钟过期、单手机号 60s 限发 1 条（超限 429，附 `resendAfter`）、24h 滚动窗口上限 10 条（超限 429）。成功返回 `200 { ok: true, expiresIn: 300, resendAfter: 60 }`。
  - 短信通道抽象 `SmsSender`（`server/src/modules/auth/sms.ts`），默认 `ConsoleSmsSender` 打日志；测试/联调可通过 `createApp({ smsSender, now })` 注入发送器与时钟（`now: () => number`，epoch ms），无需 sleep。
  - `debugCode` 可见性：默认在 `NODE_ENV !== 'production'` 或 `SMS_EXPOSE_CODE_IN_DEV=true` 时响应附带 `debugCode`；生产（`NODE_ENV=production`）不返回。
- `POST /api/v1/auth/sms/login`：入参 `{ phone, code }`。校验成功即一次性消费（`used_at` 置位，重放 400），错误码或过期码返回 `400 { error: '验证码错误或已过期' }`。事务内按手机号咨询锁查/建用户并确保 `user_entitlements` 存在（新用户 `FREE` 行）。
- `POST /api/v1/auth/wechat`：入参 `{ code }`。`WechatAuthClient.exchangeCode(code): Promise<string /* openid */>`：配置 `WECHAT_APP_ID`/`WECHAT_APP_SECRET` 走微信 `sns/oauth2/access_token`；显式 `DEV_AUTH_MOCK=true`（或测试传 `createApp({ devAuthMock: true })`）启用 `MockWechatAuthClient`（code → 确定性 `mock_openid_*`），`src/index.ts` 默认 `false`。未配置任何通道返回 503。
- 登录成功响应（`/auth/wechat` 与 `/auth/sms/login` 一致）：
  ```json
  {
    "accessToken": "<JWT>",
    "refreshToken": "<JWT>",
    "user": { "id": 1, "nickname": "健身用户", "phone": "138...", "maskedPhone": "138****..." },
    "entitlement": { "tier": "FREE", "validUntil": null }
  }
  ```
- JWT 与鉴权：`createAuthMiddleware({ sql, jwtSecret? })`（`server/src/modules/auth/middleware.ts`，基于 `hono/jwt` HS256）。密钥取 `options.jwtSecret ?? process.env.JWT_SECRET ?? 开发默认值`。校验签名、`exp`、`type === 'access'`，并查 `users` 行存在（**账号删除后旧 accessToken 立即 401**，供 T10 注销复用）。通过后当前用户 ID 用 **`c.get('userId')`**（`number`）读取。受保护路由子应用泛型用 `Hono<{ Variables: AuthVariables }>`。
- `GET /api/v1/me/entitlement`（Token）：本票据基础实现返回 `{ tier, validUntil }`（`validUntil` 为 ISO 字符串或 `null`）。T05 在此扩展有效期顺延/查询补偿（权益 service 在 `server/src/modules/auth/service.ts` 的 `getUserEntitlement` / `ensureEntitlementAndGet`）。`POST /orders` 与 `GET /orders/:id`（T05）可直接复用 `createAuthMiddleware` 保护并用 `c.get('userId')` 取用户。
- `POST /api/v1/workout-records/sync`（Token）：入参 `{ records: [{ clientUuid, planSlug?, durationSeconds?, completedSets?, volumeKg?, bodyParts? (string 或 string[]), finishedAtEpochMs }] }`（camelCase，单次 ≤500 条）。按 `UNIQUE (user_id, client_uuid)` 执行 `ON CONFLICT (user_id, client_uuid) DO NOTHING` 幂等合并，返回 `{ records: [...服务端该用户最新全量记录（camelCase，含 finishedAtEpochMs）...], serverTime }`。不同用户可拥有相同 `clientUuid` 而互不冲突。

### 安卓（复用 Room v3，不改表结构；Token 存 SharedPreferences）
- `:core:network`：
  - `com.fitness.core.network.auth.TokenStore`：`getAccessToken(): String?`、`getRefreshToken(): String?`、`saveTokens(accessToken: String, refreshToken: String)`、`clear()`；默认 Hilt 绑定 `SharedPreferencesTokenStore`，测试可用 `InMemoryTokenStore`。
  - `AuthInterceptor`：非 `/api/v1/auth/` 路径自动附 `Authorization: Bearer ...`；401 时仅当请求所带 token 仍等于当前 TokenStore token 时清理（避免误清新登录 token），已加入 `NetworkModule.provideOkHttpClient`。
  - `AuthApi`（`wechatLogin` / `sendSmsCode` / `smsLogin`）、`WorkoutSyncApi`（`syncWorkoutRecords`），baseUrl 沿用 `BuildConfig.API_BASE_URL`。
  - `WechatBridge`（`isWechatInstalled()` / `requestAuthCode()`）：默认 `DefaultWechatBridge` 返回 `false` 不拉起（避免未接 SDK 点了无反应），`<queries>` 已声明 `com.tencent.mm`；T06 接入真实 SDK 时替换 `AuthBridgeModule` 绑定。
- `:core:database` `WorkoutRecordDao` 新增：`getUnsynced()`、`countUnsynced()`、`observeUnsyncedCount(): Flow<Int>`、`markSyncedByClientUuids(uuids)`（同时更新 `isSynced=1` 与 `uploadedToCloud=1`）。
- `:feature:billing`：
  - `com.fitness.feature.billing.data.AuthState`：`isLoggedIn: Boolean`、`userId: Long?`、`nickname: String?`、`phone: String?`、`maskedPhone: String?`、`tier: String`、`displayLabel: String`。
  - `com.fitness.feature.billing.data.AuthRepository`（Hilt 绑定 `AuthRepositoryImpl`）：`authState: StateFlow<AuthState>`、`suspend fun loginWithWechat(code: String): Result<AuthState>`、`suspend fun sendSmsCode(phone: String): Result<Int>`（返回重发秒数）、`suspend fun loginWithSms(phone: String, code: String): Result<AuthState>`、`logout()`、`refreshAuthState()`。
  - `WorkoutSyncCoordinator`（`WorkoutSyncer` 接口）：`syncUnsyncedRecords(): SyncResult`（查询 `isSynced=false` 上传，服务端确认 `clientUuid` 后本地批量标记已同步；网络/服务异常保留本地未同步可重试）。
  - `LoginSheet(onDismiss: () -> Unit, onSuccess: () -> Unit, modifier: Modifier = Modifier, viewModel: LoginViewModel = hiltViewModel())`（`com.fitness.feature.billing.ui.LoginSheet`）：T05 购买未登录时直接调用弹层，成功后 `onSuccess` 回调内继续购买流程即可。`LoginViewModel` 在登录成功后自动触发本地未同步记录上传。
  - 触发入口：「我的」Profile 顶部账号卡片「点击登录」、本地有未同步记录提示「登录可云端备份」，以及统计页「登录可云端备份」横幅（回调至 `FitnessApp` 弹出统一 `LoginSheet`）。保留四档价格卡片与所有 T03 路由。

---

## 6. 定价弹层与订单/订阅权益闭环（T05）

### 后端（迁移 `server/migrations/004_orders.sql`）
- `orders` 表严格按规格 9.2（`channel` 仅 `WECHAT`/`ALIPAY`，状态 `CREATED/PAYING/PAID/FULFILLED/CLOSED/REFUNDING/REFUNDED`）；沙箱支付同样落 `WECHAT`/`ALIPAY` channel。
- 沙箱渠道侧账本表 `sandbox_provider_payments(out_trade_no, paid, transaction_id, paid_amount_fen, updated_at)`：模拟「微信/支付宝那边的账」，与商户 `orders` 解耦。
- 沙箱开关 `ENABLE_SANDBOX_PAY`：`NODE_ENV !== 'production'` 默认 true，`production` 默认 false（除非显式 `true`），也可由 `createApp({ enableSandboxPay })` 显式指定。仅在开启时挂载以下无 JWT 公开路由：
  - `POST /api/v1/sandbox/mark-paid` `{ outTradeNo, amountFen? }`：模拟用户在渠道完成扣款，**只写 `sandbox_provider_payments`，不动 `orders`**。
  - `POST /api/v1/callbacks/sandbox` `{ outTradeNo, amountFen?, transactionId? }`：模拟渠道异步回调到达商户后端 → 调正式 `OrderService.fulfillOrder` 幂等发货。
- 受 JWT 保护接口（`/api/v1` 前缀）：
  - `POST /orders` `{ productCode, channel }`：服务端定价（忽略客户端金额字段）；Max 有效期内买 PRO 返回 `409 { error, message }`；同用户同商品 30 分钟内 `CREATED/PAYING` 单复用同一 `outTradeNo`，否则新单置 `PAYING` 并返回 `{ outTradeNo, status, planTier, durationDays, amountFen, channel, payParams, sandboxEnabled }`。
  - `GET /orders/{outTradeNo}`：仅本人可查（越权/不存在 404），返回 `outTradeNo, productCode, planTier, durationDays, amountFen, channel, status, transactionId, paidAt, fulfilledAt, createdAt`。
  - `POST /orders/{outTradeNo}/sync`：非终态才调 `gateway.queryOrder`，`SUCCESS` 走 `fulfillOrder`；终态直接返回本地状态与最新权益（返回顶层订单字段 + `order` + `entitlement`）。
  - `GET /me/entitlement`：惰性到期回落（`tier != 'FREE' && valid_until <= now` 持久化为 `FREE/null` 并返回），同时 fire-and-forget 触发 48h 内 `CREATED/PAYING` 订单后台查单补偿（单订单并发去重，不拖慢接口响应）。

#### T06 支付网关与回调扩展点（交接指针）
- **`PaymentGateway` 接口**：`server/src/modules/billing/gateway.ts`
  ```ts
  interface PaymentGateway {
    createOrder(order: OrderRow, product: BillingProduct): Promise<{ payParams: Record<string, unknown> }>;
    queryOrder(outTradeNo: string): Promise<
      | { status: 'SUCCESS'; transactionId?: string; paidAmountFen?: number }
      | { status: 'NOTPAY' }
      | { status: 'CLOSED' }
    >;
    closeOrder(outTradeNo: string): Promise<void>;
  }
  ```
- **当前 provider 选择/分发位置**：`server/src/modules/billing/service.ts` 的 `OrderService.resolveGateway(channel: PaymentChannel): PaymentGateway`。查找顺序：`paymentGateways[channel]` → `paymentGateway` → `SandboxPaymentGateway`。T06 实现 `WechatPaymentGateway` / `AlipayPaymentGateway` 后，通过 `createApp({ paymentGateways: { WECHAT: ..., ALIPAY: ... } })`（或 `src/index.ts` 装配时传入）注入即可，订单创建、`/sync`、`fulfillOrder` 均无需改动。
- **`fulfillOrder` 签名**：`OrderService.fulfillOrder(outTradeNo: string, transactionId: string, paidAt: Date | number, providerAmountFen: number): Promise<FulfillResult>`（文件 `server/src/modules/billing/service.ts`）。事务内 `SELECT ... FOR UPDATE` 锁订单行 + 权益行；金额不符打 ERROR 日志并拒绝发货；已 `FULFILLED` 幂等返回；有效期 `max(now, current_valid_until) + duration_days` 天。`OrderService` 构造参数：`new OrderService({ sql, clock?, paymentGateway?, paymentGateways?, sandboxEnabled? })`；`Clock` 接口在 `server/src/modules/billing/clock.ts`（`nowEpochMs(): number`）。
- **回调路由挂载位置**：`server/src/app.ts` 中 `app.route('/api/v1/callbacks', createPublicCallbackRoutes(...))`（公开、无 JWT、位于受保护路由挂载之前）。T06 在 `server/src/modules/billing/routes.ts` 的 `createPublicCallbackRoutes` 内（或同路径公开子路由）添加 `/wechat-pay`（验签 + AES-GCM 解密 + 核对金额后 `fulfillOrder` → `{ code: 'SUCCESS' }`）与 `/alipay`（RSA2 验签 + 核对金额 + `TRADE_SUCCESS`/`TRADE_FINISHED` → 纯文本 `success`）。**切勿对 `/api/v1/callbacks/*` 加 JWT 中间件**（受保护子路由已按 `/api/v1/me`、`/api/v1/orders`、`/api/v1/workout-records` 精确前缀挂载 JWT）。
- **订单状态枚举与查询**：`ORDER_STATUSES` / `OrderStatus` / `isTerminalOrderStatus` / `OrderRow` / `OrderDto` / `toOrderDto` 均在 `server/src/modules/billing/types.ts`；用户订单查询 `OrderService.getOrderForUser(userId, outTradeNo)`，主动查单 `OrderService.syncOrder(userId, outTradeNo)`。对账辅助 `OrderService.reconcileStuckPayingOrders()`（扫描 2–48h 前仍为 `PAYING` 的订单，未在 `createApp` 内自动起 timer）。

### 安卓（`:core:database` / `:core:network` / `:feature:billing` / `:app`）
- **权益源**：`EntitlementCache` 接口与 `SharedPreferencesEntitlementCache` 在 `core/database/src/main/java/com/fitness/core/database/entitlement/EntitlementCache.kt`；`EntitlementModule`（`core/database/.../di/EntitlementModule.kt`）默认 `@Binds` `CachedEntitlementProvider`（含本地到期校验）与 `SharedPreferencesEntitlementCache`。
- **`EntitlementSyncer`**：`feature/billing/src/main/java/com/fitness/feature/billing/data/EntitlementSyncer.kt`（接口 `EntitlementSyncer { val currentEntitlement: StateFlow<CachedEntitlement>; suspend fun refreshFromServer(): Result<MeEntitlementDto> }`，实现 `EntitlementSyncerImpl`）。触发点：`MainActivity` 冷启动、登录态变化（自动监听 `AuthRepository.authState`）、进入 Profile（`ProfileViewModel.refreshEntitlementAndCompensate()`）、打开 `PaywallSheet`、购买成功。
- **`PaywallSheet`**：`feature/billing/src/main/java/com/fitness/feature/billing/ui/PaywallSheet.kt`
  `PaywallSheet(onDismiss: () -> Unit, onNavigateEnterprise: () -> Unit, modifier: Modifier = Modifier, viewModel: PaywallViewModel = hiltViewModel())`。
  全局入口 `FitnessApp.kt` 中 `onShowPaywall: () -> Unit` 已改为置 `showPaywallSheet = true`；T08 跟练中换动作/自定义等付费墙点继续调用 `onShowPaywall` 即可。
- **`PaymentLauncher` 接口与 Hilt 绑定（T06 真实 SDK 接入点）**：
  - 接口与 `SandboxPaymentLauncher`：`feature/billing/src/main/java/com/fitness/feature/billing/data/PaymentLauncher.kt`
    ```kotlin
    interface PaymentLauncher {
        suspend fun launch(order: CreateOrderResponse): PaymentLaunchResult
    }
    sealed interface PaymentLaunchResult {
        data object Launched : PaymentLaunchResult
        data class Failed(val message: String) : PaymentLaunchResult
    }
    ```
  - Hilt 绑定：`feature/billing/src/main/java/com/fitness/feature/billing/di/BillingRepositoryModule.kt` 的 `bindPaymentLauncher(impl: SandboxPaymentLauncher): PaymentLauncher`。T06 实现 `WechatPaymentLauncher` / `AlipayPaymentLauncher` 后替换该绑定（或新建按渠道/BuildConfig 选择的 launcher 绑定到 `PaymentLauncher`）即可，支付后轮询与权益刷新逻辑由 `PaywallViewModel` 统一处理（每 `pollIntervalMs` 默认 2s 轮询最多 5 次 + 主动 `/sync`）。
  - Retrofit 接口：`core/network/src/main/java/com/fitness/core/network/api/OrderApi.kt`（`OrderApi`：`createOrder` / `getOrder` / `syncOrder`；`EntitlementApi`：`getEntitlement`；`SandboxPayApi`：`markPaid` / `sendSandboxCallback`），DTO 在 `core/network/src/main/java/com/fitness/core/network/dto/OrderDtos.kt`。
- **Profile「我的订单」入口（T06 挂订单列表页用）**：
  - `ProfileScreen` 新增参数 `onMyOrdersClick: () -> Unit = {}`（`feature/billing/.../ui/ProfileScreen.kt`，`MemberCard` 内 `testTag = "profile_my_orders_entry"` 按钮）。
  - `app/src/main/java/com/fitness/app/FitnessApp.kt` 中 `ProfileScreen(onMyOrdersClick = { /* T06 导航到订单列表页 */ })` 挂载点。
