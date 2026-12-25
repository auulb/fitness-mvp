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
- Docker 生产基线：`cd server && docker compose up --build`（`server/docker-compose.yml`：app + postgres:16，生产安全基线：`JWT_SECRET`、`POSTGRES_PASSWORD` 必填注入、`ENABLE_SANDBOX_PAY=false`、`DEV_AUTH_MOCK=false`、`SMS_EXPOSE_CODE_IN_DEV=false`）。
- Docker 本地联调便利配置已拆分到 `server/docker-compose.dev.yml`，用 `docker compose -f docker-compose.yml -f docker-compose.dev.yml up --build` 启动（dev override 才注入沙箱与 dev mock/暴露验证码开关）。
- 生产安全 fail-fast：`src/index.ts` 启动首先执行 `assertProductionSecurity()`（`server/src/security.ts`），`NODE_ENV=production` 下遇到弱/短 `JWT_SECRET`（含 `JWT_SECRET=""` 空串）、`ENABLE_SANDBOX_PAY=true`、`DEV_AUTH_MOCK=true` 或 `SMS_EXPOSE_CODE_IN_DEV=true` 直接拒绝启动。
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
  - `captchaToken` / `captchaAnswer`：人机验证令牌与算术答案（见下方人机验证接口）。
- 成功响应：`201 { "lead_id": 123, "message": "提交成功，顾问将在 1 个工作日内联系您", "captchaRequired": false }`。
- 校验失败：`400 { "error": "<中文原因>", "field": "<字段名>" }`。
- 防刷规则：
  - 真实客户端 IP：默认直连不信任伪造 `x-forwarded-for`（仅当 `TRUST_PROXY=true` 或 `createApp({ trustProxy: true })` 时才取 XFF 首段，兜底 `x-real-ip`）；同一 IP 60 秒内最多 1 次成功落库提交，超限返回 `429 { "error": "已收到提交，请勿重复操作", "message": "已收到提交，请勿重复操作" }`。
  - 同一 `contact_info` 在 24 小时内若 `company_name` / `contact_name` / `headcount_range` / `notes` 完全一致，直接返回首次的 `lead_id`（201），不新增行、不重复推群（通过事务咨询锁 + 条件查询保证并发安全，不阻塞 24h 后的正常再咨询）。
  - 同一 IP 近 24 小时已有 ≥3 条线索（本次为第 4 次及以上）时响应 `captchaRequired: true`；设置 `ENTERPRISE_CAPTCHA_ENABLED=true` 后强制校验人机验证：调 `GET /api/v1/enterprise/captcha` 获取 `{ challengeToken, question: "a + b = ?" }`（无状态 HMAC-SHA256 签名令牌，存答案 SHA-256 与过期时间），提交时带 `captchaToken` 与 `captchaAnswer`。未通过返回 `400 { error: "请先完成人机验证后再提交", captchaRequired: true }`。Android `EnterpriseInquiryScreen` 收到该响应会自动拉题、保留已填表单并在下次提交带上答案；成功后回执卡替换表单，点「继续填写新需求」可恢复表单。`createApp({ verifyCaptcha })` 自定义钩子仍兼容；`createApp({ trustProxy })` 控制是否信任 XFF（`index.ts` 按 `TRUST_PROXY === 'true'` 注入）。
- 企微 Webhook 异步投递（`server/src/modules/enterprise/deliveries.ts`）：
  - 环境变量 `WECOM_WEBHOOK_URL`（测试或调用方可通过 `createApp({ wecomWebhookUrl })` 覆盖，覆盖值优先于环境变量）。
  - **未配置（空字符串）时的明确行为**：不发起任何外部网络请求，投递记录保持未投递（`delivered_at = NULL`、`attempt_count` 不增加、不消耗 4 次重试额度），记 `last_error = 'WECOM_WEBHOOK_URL 未配置'` 并将 `next_retry_at` 推迟 5 分钟，打 `logger.warn` 日志；补配 URL 后下一轮 10s 扫描即可正常投递。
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

# 如需改后端地址（debug 默认模拟器 http://10.0.2.2:3000，用 -PapiBaseUrl 或环境变量 API_BASE_URL 覆盖）
./gradlew :app:assembleDebug -PapiBaseUrl=http://192.168.1.10:3000
```

- `BASE_URL` 读取位置：`BuildConfig.API_BASE_URL`（`:core:network` 与 `:app` 均已注入，网络层 `NetworkModule` 统一使用 `com.fitness.core.network.BuildConfig.API_BASE_URL`）。
- 模拟器直连宿主机后端需后端监听 `0.0.0.0`（`src/index.ts` 默认 `HOST=0.0.0.0`）；明文 HTTP 放行 `10.0.2.2`/`localhost`/`127.0.0.1` 仅在 `app/src/debug/res/xml/network_security_config.xml`（debug 构建），`main` 的 `network_security_config.xml` 默认 `cleartextTrafficPermitted="false"`。
- `API_BASE_URL` 统一解析（`:core:network` 与 `:app` 一致）：`-PapiBaseUrl` > 环境变量 `API_BASE_URL` > 默认值（debug `http://10.0.2.2:3000`，release `https://api.example.invalid` 占位并打 Gradle warning）。Release 遇回环地址自动替换为占位地址；传 `-PrequireRealApiUrl=true` 时若仍为占位/回环地址直接 `error(...)` 拒绝打包。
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
- `POST /api/v1/auth/sms/send`：入参 `{ phone }`（11 位大陆手机号 `^1[3-9]\d{9}$`）。6 位验证码、5 分钟过期、单手机号 60s 限发 1 条（超限 429，附 `resendAfter`）、24h 滚动窗口上限 10 条（超限 429）、单 IP 1 分钟最多发 5 条（滑动窗口，超限 429）。成功返回 `200 { ok: true, expiresIn: 300, resendAfter: 60 }`。
  - 短信通道抽象 `SmsSender`（`server/src/modules/auth/sms.ts`）：非生产默认 `ConsoleSmsSender`（日志只打 `codeMasked` 脱敏码如 `12****`，不打明文）；生产未配置真实通道时 `/auth/sms/send` 返回 `503` 且不生成可登录验证码（测试/联调可通过 `createApp({ smsSender, now })` 注入发送器与时钟）。
  - 真实短信服务商：`SMS_PROVIDER=tencent`（腾讯云 TC3-HMAC-SHA256 签名，需 `SMS_SECRET_ID`、`SMS_SECRET_KEY`、`SMS_SDK_APP_ID`、`SMS_SIGN_NAME`、`SMS_TEMPLATE_ID`，可选 `SMS_REGION`）或 `SMS_PROVIDER=aliyun`（阿里云 RPC HMAC-SHA1 签名，需 `SMS_SECRET_ID`、`SMS_SECRET_KEY`、`SMS_SIGN_NAME`、`SMS_TEMPLATE_ID`），返回非成功 Code 视为发送失败。
  - 防爆破与存储：验证码哈希改为 **HMAC-SHA256**（pepper 取 `SMS_CODE_HMAC_SECRET` → `JWT_SECRET` → 非生产默认 pepper），落库不存明文；校验错误累计 5 次该最新验证码原子失效，返回 `400 { error: "尝试次数过多，请重新获取验证码" }`。
  - `debugCode` 可见性：默认在 `NODE_ENV !== 'production'` 或 `SMS_EXPOSE_CODE_IN_DEV=true` 时响应附带 `debugCode`；生产（`NODE_ENV=production`）不返回。
- `POST /api/v1/auth/sms/login`：入参 `{ phone, code }`。校验成功即一次性消费（`used_at` 置位，重放 400），错误码或过期码返回 `400 { error: '验证码错误或已过期' }`（单码错 5 次返回「尝试次数过多，请重新获取验证码」）。事务内按手机号咨询锁查/建用户并确保 `user_entitlements` 存在（新用户 `FREE` 行）。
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
- JWT 与鉴权：`createAuthMiddleware({ sql, jwtSecret? })`（`server/src/modules/auth/middleware.ts`，基于 `hono/jwt` HS256）。密钥取 `resolveJwtSecret(options.jwtSecret)`（`trim()` 非空优先，`JWT_SECRET=""` 空串回退开发默认密钥；`NODE_ENV=production` 无有效密钥直接抛错）。登录返回的 `entitlement` 在服务端做**惰性到期回落**（过期即事务落库为 `FREE/null` 并返回 FREE），Android `AuthRepositoryImpl` 同步写入 `EntitlementCache`（本地也做 `validUntil` 到期兜底）。校验签名、`exp`、`type === 'access'`，并查 `users` 行存在（**账号删除后旧 accessToken 立即 401**，供 T10 注销复用）。通过后当前用户 ID 用 **`c.get('userId')`**（`number`）读取。受保护路由子应用泛型用 `Hono<{ Variables: AuthVariables }>`。
- `GET /api/v1/me/entitlement`（Token）：本票据基础实现返回 `{ tier, validUntil }`（`validUntil` 为 ISO 字符串或 `null`）。T05 在此扩展有效期顺延/查询补偿（权益 service 在 `server/src/modules/auth/service.ts` 的 `getUserEntitlement` / `ensureEntitlementAndGet`）。`POST /orders` 与 `GET /orders/:id`（T05）可直接复用 `createAuthMiddleware` 保护并用 `c.get('userId')` 取用户。
- `POST /api/v1/workout-records/sync`（Token）：入参 `{ records: [{ clientUuid, planSlug?, durationSeconds?, completedSets?, volumeKg?, bodyParts? (string 或 string[]), finishedAtEpochMs }] }`（camelCase，单次 ≤500 条）。按 `UNIQUE (user_id, client_uuid)` 执行 `ON CONFLICT (user_id, client_uuid) DO NOTHING` 幂等合并，返回 `{ records: [...服务端该用户最新全量记录（camelCase，含 finishedAtEpochMs）...], serverTime }`。不同用户可拥有相同 `clientUuid` 而互不冲突。

### 安卓（复用 Room v3，不改表结构；Token 存 SharedPreferences）
- `:core:network`：
  - `com.fitness.core.network.auth.TokenStore`：`getAccessToken(): String?`、`getRefreshToken(): String?`、`saveTokens(accessToken: String, refreshToken: String)`、`clear()`；默认 Hilt 绑定 `SharedPreferencesTokenStore`，测试可用 `InMemoryTokenStore`。
  - `AuthInterceptor`：非 `/api/v1/auth/` 路径自动附 `Authorization: Bearer ...`；401 时仅当请求所带 token 仍等于当前 TokenStore token 时清理（避免误清新登录 token），已加入 `NetworkModule.provideOkHttpClient`。
  - `AuthApi`（`wechatLogin` / `sendSmsCode` / `smsLogin`）、`WorkoutSyncApi`（`syncWorkoutRecords`），baseUrl 沿用 `BuildConfig.API_BASE_URL`。
  - `WechatBridge`（`isWechatInstalled()` / `requestAuthCode()`）：生产默认绑定已改为真实 `OpenSdkWechatBridge`（`AuthBridgeModule` → `OpenSdkWechatBridge`），调微信 OpenSDK `SendAuth.Req(scope="snsapi_userinfo", state=UUID 随机)`，通过独立 `WechatAuthCallbackBus`（发起前清旧事件、与支付总线隔离）挂起等待一次性 code，区分 `errCode` `0` / `-2`（取消）/ `-4`（拒绝）；`IWXAPI` 由 `WechatOpenSdkFactory` 与支付/微信回调页共享复用。
  - 回调入口 `app/src/main/java/com/fitness/mvp/wxapi/WXEntryActivity.kt` 已注册到 Manifest（`com.fitness.mvp.wxapi.WXEntryActivity`，`exported="true"`、`launchMode="singleTop"`），仅分发 `SendAuth.Resp` 到 `WechatAuthCallbackBus.shared`（支付 `PayResp` 仍走 `WXPayEntryActivity`）。需配置 `wechatAppId` Gradle 属性或 `WECHAT_APP_ID` 环境变量注入 `BuildConfig.WECHAT_APP_ID`。旧 `DefaultWechatBridge` 类保留兼容但不再作为默认绑定。
- `:core:database` `WorkoutRecordDao` 新增：`getUnsynced()`、`countUnsynced()`、`observeUnsyncedCount(): Flow<Int>`、`markSyncedByClientUuids(uuids)`（同时更新 `isSynced=1` 与 `uploadedToCloud=1`）。
- `:feature:billing`：
  - `com.fitness.feature.billing.data.AuthState`：`isLoggedIn: Boolean`、`userId: Long?`、`nickname: String?`、`phone: String?`、`maskedPhone: String?`、`tier: String`、`displayLabel: String`。
  - `com.fitness.feature.billing.data.AuthRepository`（Hilt 绑定 `AuthRepositoryImpl`）：`authState: StateFlow<AuthState>`、`suspend fun loginWithWechat(code: String): Result<AuthState>`、`suspend fun sendSmsCode(phone: String): Result<Int>`（返回重发秒数）、`suspend fun loginWithSms(phone: String, code: String): Result<AuthState>`、`logout()`、`refreshAuthState()`。
  - `WorkoutSyncCoordinator`（`WorkoutSyncer` 接口）：`syncUnsyncedRecords(): SyncResult`（上传本地 `isSynced=false` 记录——本地 0 条 pending 也传 `records: []` 拉取服务端全量；将服务端有而本地无的 `clientUuid` 以 `isSynced=true`、`uploadedToCloud=true` 插入 Room（`OnConflictStrategy.IGNORE` 不覆盖已有本地行），本地已确认 `clientUuid` 批量标已同步；网络/服务异常保留本地未同步可重试）。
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
  - `POST /orders` `{ productCode, channel }`：服务端定价（忽略客户端金额字段）；渠道网关不可用时（见下方 resolveGateway 策略）返回 `503 { error, message: "支付渠道暂未开通或未完成配置，请稍后再试" }`，绝不生成假可支付订单；Max 有效期内买 PRO 返回 `409 { error, message }`；同用户同商品**同支付渠道（`AND channel = ${channel}`）30 分钟内 `CREATED/PAYING` 单复用同一 `outTradeNo`；首次下单 `pay_params` 持久化到订单列（迁移 `006_order_pay_params.sql`），复用 `PAYING` 单若已有 `pay_params` 直接复用参数不重复调 `gateway.createOrder`，否则按 `resolveGateway(order.channel)` 补拉参数并落库。否则新单置 `PAYING` 并返回 `{ outTradeNo, status, planTier, durationDays, amountFen, channel, payParams, sandboxEnabled }`。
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


---

## 7. 微信/支付宝真实 App 支付、防掉单补偿与「我的订单」（T06）

### 7.1 后端网关与环境变量开关

- **真实网关实现**（均实现 T05 `PaymentGateway` 接口 `createOrder` / `queryOrder` / `closeOrder`，构造函数支持 `config.fetchImpl` 或第二位置参数注入 mock `fetch`，测试绝不发起真实支付外网请求）：
  - `server/src/modules/billing/wechat-gateway.ts`：`WechatPaymentGateway`
    - 下单 `POST /v3/pay/transactions/app`：`Authorization: WECHATPAY2-SHA256-RSA2048` 五行串商户私钥 RSA-SHA256 签名；二次签名 `appId\ntimeStamp\nnonceStr\nprepayId\n` 返回 `{ appId, partnerId, prepayId, packageValue: "Sign=WXPay", nonceStr, timeStamp, sign }`。
    - 回调验签（`verifyCallback`）：校验 `Wechatpay-Timestamp` 在 ±5 分钟内 + `Wechatpay-Signature`（平台公钥 PEM，或由平台证书 `extractPublicKeyFromCertPem` 提取 X.509 公钥）+ APIv3 32 字节密钥 `aes-256-gcm` 解密 `resource.ciphertext`（auth tag 取密文末尾 16 字节）+ 核对 `appid`/`mchid`/`amount.total`/`trade_state === 'SUCCESS'`。
    - 查单 `/v3/pay/transactions/out-trade-no/{out_trade_no}?mchid=...`：`SUCCESS`→`SUCCESS`、`NOTPAY`/`USERPAYING`→`NOTPAY`、`CLOSED`/`PAYERROR`/`REVOKED`→`CLOSED`；关单 `POST .../close` body `{ mchid }`。**所有非空 JSON 响应强制验证微信平台 RSA-SHA256 签名头（`Wechatpay-Timestamp`/`Nonce`/`Signature`）**，验签失败抛错不发货。
  - `server/src/modules/billing/alipay-gateway.ts`：`AlipayPaymentGateway`
    - 下单组装 `alipay.trade.app.pay` 公共参数 + `biz_content`（`QUICK_MSECURITY_PAY`、`total_amount` 两位小数字符串、`timeout_express: '2h'`），排除 `sign` 按 ASCII 升序拼 `k=v` 后 RSA2（SHA256withRSA）签名并整体 URL 编码为 `payParams.orderString`。
    - 回调验签（`verifyCallback` + `parseAlipayFormBody`）：路由直接 `await c.req.text()` 读原始 form 报文（`+` 转空格、`decodeURIComponent`），排除 `sign`、`sign_type` 及解码后为空串的参数后按解码值 ASCII 排序拼接，用 `ALIPAY_PUBLIC_KEY`（支持裸 base64 自动补 PEM 头尾）做 RSA2 验签；核对 `app_id`、强制核对 `seller_id`（必须等于 `ALIPAY_SELLER_ID`）与 `total_amount`（`parseYuanToFen` 纯字符串解析元转分，拒绝 `25.005` 三位小数，不用浮点乘法）。
    - 查单 `alipay.trade.query`（`TRADE_SUCCESS`/`TRADE_FINISHED`→`SUCCESS` 并带元转分金额，`WAIT_BUYER_PAY`→`NOTPAY`，`TRADE_CLOSED`→`CLOSED`）、关单 `alipay.trade.close`（非 `10000` 抛错）；支付宝网关 `verifyResponseSign` 默认/强制 `true`（含 `alipay.trade.query` 响应 `sign` 强制验签）。
- **私钥/公钥读取**：`WECHAT_PRIVATE_KEY` / `ALIPAY_PRIVATE_KEY` / `WECHAT_PLATFORM_PUBLIC_KEY` / `ALIPAY_PUBLIC_KEY` 支持 PEM 字符串（支持 `\n` 转义），也可用对应 `_PATH`（`WECHAT_PRIVATE_KEY_PATH`、`ALIPAY_PRIVATE_KEY_PATH` 等）从文件读取；微信平台证书可用 `WECHAT_PLATFORM_CERT` 或 `WECHAT_PLATFORM_CERT_PATH` 自动提取公钥。完整键列表见 `server/.env.example`。
- **启用与回落策略**：
  - `createApp` 按 `paymentEnv`（默认 `process.env`）检查配置完整性：微信需 `WECHAT_APP_ID`、`WECHAT_MCH_ID`、`WECHAT_MCH_SERIAL_NO`、`WECHAT_PRIVATE_KEY(_PATH)`、`WECHAT_APIV3_KEY`（32 字节）、`WECHAT_PLATFORM_PUBLIC_KEY(_PATH)`（或 `WECHAT_PLATFORM_CERT(_PATH)`）、`WECHAT_NOTIFY_URL` 齐全才构造 `WechatPaymentGateway`；支付宝需 `ALIPAY_APP_ID`、`ALIPAY_PRIVATE_KEY(_PATH)`、`ALIPAY_PUBLIC_KEY(_PATH)`、`ALIPAY_NOTIFY_URL`、`ALIPAY_SELLER_ID` 齐全（`ALIPAY_SELLER_ID` 必填）才构造 `AlipayPaymentGateway`。`createApp({ paymentGateways })` 显式注入优先于 env 自动装配。
  - **回调公开路由安全开关**：`POST /api/v1/callbacks/wechat-pay` 与 `/alipay` 始终挂在 JWT 保护之外，但**仅在解析到对应真实网关/显式注入 `wechatCallbackVerifier`/`alipayCallbackVerifier` 时才注册**，未配置密钥时请求返回 404（绝不裸奔）。沙箱 `/callbacks/sandbox` 仍受 `ENABLE_SANDBOX_PAY` 控制。
  - **网关解析与渠道不可用策略**：`OrderService.resolveGateway(channel)` 优先 `paymentGateways[channel] ?? paymentGateway` 真实网关，仅当 `sandboxEnabled === true`（即显式沙箱开启，非 production 默认开，生产默认关且 fail-fast 禁开）才回落 `SandboxPaymentGateway`，否则抛 `PaymentChannelUnavailableError`（建单转 HTTP 503 中文提示）。`queryAndMaybeFulfill` 在渠道查单返回 `SUCCESS` 但 `paidAmountFen` 为 null/非有限数时**拒绝发货**并打 `logger.error`（`sync_missing_paid_amount_fulfillment_rejected`），彻底去掉 `?? order.amountFen` 盲目兜底。生产环境沙箱 mark-paid/callback 路由不挂载（fail-closed）。
- **回调结果与告警**：微信成功 HTTP 200 `{ "code": "SUCCESS" }`（重复回调幂等不叠加时长）；失败返回非 200（400/401/404/409）+ `{ code: "FAIL", message }` 并 `logger.error` + 触发告警。支付宝成功 HTTP 200 `text/plain` 纯文本 `success`；`WAIT_BUYER_PAY`、验签失败、金额/app_id/seller_id 不符均返回 `failure` 且不发货。告警钩子：`PAYMENT_ALERT_WEBHOOK_URL`（企微机器人 text 兼容 JSON POST，异步不阻塞应答）与 `alertHook`（测试/自定义注入，经 `alertHook` 同步调用且异常隔离）。

### 7.2 防掉单补偿与「我的订单」API

- `OrderService.reconcileStuckPayingOrders()`：扫描 2–48 小时前仍为 `PAYING` 的订单（最多 200 条），带进程内防重入锁（并发调用直接返回 0 跳过）；统一走 `queryAndMaybeFulfill`：**先 `queryOrder`**，`SUCCESS` 走 `fulfillOrder` 幂等发货，`NOTPAY` 且订单创建已满 2h 先调 `gateway.closeOrder` 成功后再将本地置 `CLOSED`（`closeOrder` 失败保留原状态下次重试），provider 已 `CLOSED` 同步置本地 `CLOSED`。该 2h 超时「先查后关」逻辑在 `/sync` 主动查单中同样生效（不足 2h 的 `NOTPAY` 绝不关单）。
- `server/src/index.ts` 启动时创建共享 `OrderService` 并注册每日定时器 `setInterval(..., 24h)`（`.unref()`，进程退出前 `clearInterval`）调用 `reconcileStuckPayingOrders()`。`/me/entitlement` 保持 T05 的 48h 内 PAYING 订单异步查单补偿（并发去重、不阻塞接口返回）。
- `GET /api/v1/me/orders`（JWT 保护）：返回 `{ "orders": [...] }`，仅当前登录用户订单，按 `created_at DESC, id DESC` 排序，元素字段与 `OrderDto` 一致（`outTradeNo, productCode, planTier, durationDays, amountFen, channel, status, transactionId, paidAt, fulfilledAt, createdAt`）。

### 7.2.1 人工售后退款运营口径（`OrderService.processManualRefund`）
- 由客服/运营后台核实后调用服务方法 `processManualRefund(outTradeNo, reason?)`（非客户端公开接口）：`PAID`/`FULFILLED`/`REFUNDING` 订单事务行锁内流转 `REFUNDING` → `REFUNDED`，已 `REFUNDED` 直接幂等返回 `alreadyRefunded: true` 绝不二次扣减天数。
- 扣减口径：会员有效期回退 **该订单 `durationDays` 天**（`newValidUntil = currentValidUntil - durationDays`）；扣减后 `validUntil <= now` 立即回落为 `FREE`（`valid_until = NULL`）。
- 渠道侧退款由运营在商户平台原路发起（本方法负责本地订单状态与权益扣减对账），每次处理打 `logger.warn`（`manual_refund_processed_reconcile_required`）供财务对账。
- Android「我的 → 我的订单」对 `PAID`/`FULFILLED` 订单提供「申请售后」对话框（一键复制订单号、客服处理说明；配置了非占位 `SUPPORT_EMAIL` 时显示邮箱与 `mailto:`，绝不展示 `support@example.com`）。「我的 → 意见反馈」对话框带版本号与邮箱复制/`mailto:`。隐私政策全文 `PrivacyPolicyContent.fullText(contactEmail)` 读取构建配置 `SUPPORT_EMAIL`（`-PsupportEmail` 或环境变量 `SUPPORT_EMAIL`），不再硬编码占位邮箱。

### 7.3 安卓 SDK 接入与回调/订单页

- **SDK 依赖方式**（`gradle/libs.versions.toml` 末尾仅追加 alias，`core/network/build.gradle.kts` 引用）：
  - 微信官方 OpenSDK `com.tencent.mm.opensdk:wechat-sdk-android:6.8.34`（Maven Central / 阿里云 central 均有 AAR，用 `api` 暴露给 `:app` 供 `wxapi` 入口继承 `IWXAPIEventHandler`）。封装在 `com.fitness.core.network.payment.WechatPayGateway`（默认实现 `DefaultWechatPayGateway`），**懒初始化 `WXAPIFactory.createWXAPI`**（只在首次支付/查询安装时创建并 `registerApp`，绝不在 `Application.onCreate` 初始化）。
  - 支付宝官方 SDK `com.alipay.sdk:alipaysdk-android:15.8.17`（Maven Central / 阿里云 central AAR 已验证可直接拉取，已直接接入，无需反射兜底）。桥接口 `AlipaySdkGateway`（`payV2(orderString)`）+ 默认实现 `DefaultAlipaySdkGateway`：使用 `ForegroundActivityTracker`（在 `FitnessApplication.onCreate` 通过系统 `Application.ActivityLifecycleCallbacks` 幂等注册，`onActivityResumed` 写入弱引用、`onActivityPaused` 清空；非第三方 SDK 初始化不受隐私弹窗限制），首次 `payV2` 即取当前前台 resumed Activity 调 `PayTask(activity).payV2(orderString, true)`（无前台 Activity 抛中文异常由 launcher 转 `Failed`）。Hilt 绑定集中在 `core/network/.../di/PaymentBridgeModule.kt`。
  - `app/src/main/AndroidManifest.xml` 已声明 `com.tencent.mm` 与支付宝包名 `<queries>`，并注册 `com.fitness.mvp.wxapi.WXPayEntryActivity`（`exported="true"`、`launchMode="singleTop"`、透明主题）。
- **`WXPayEntryActivity` 与回调总线**：位于 `app/src/main/java/com/fitness/mvp/wxapi/WXPayEntryActivity.kt`（包名 `com.fitness.mvp.wxapi`，对应正式 `applicationId = com.fitness.mvp`；注意 debug 构建带 `.debug` applicationId 后缀，微信开放平台登记的包名/签名需与安装包一致）。`onResp` 调 `dispatchWechatPayResp(resp, WechatPayCallbackBus.shared)`（仅处理 `PayResp`，非 `PayResp` 忽略）后 `finish()`；`onReq` 空实现。`WechatPayCallbackBus` 单例内部用 `Channel.UNLIMITED` 缓冲 `errCode`（避免 `sendReq` 后立即回调而订阅者尚未挂起导致丢帧），Hilt 注入的也是同一个 `.shared` 实例。
- **`RealPaymentLauncher`**（`feature/billing/.../data/RealPaymentLauncher.kt`，已在 `BillingRepositoryModule` 绑定替换 `SandboxPaymentLauncher`）：
  - `payParams.sandbox == true` 或沙箱标记且无真实参数时委托构造注入的 `SandboxPaymentLauncher`；真实 `WECHAT` 拉起前先 `wechatCallbackBus.clear()` 清陈旧事件，`sendReq` 成功后**立即返回 `PaymentLaunchResult.Launched`**（不阻塞等待微信客户端回调，`wechatCallbackTimeoutMs` 仅保留兼容字段），`ALIPAY` 调 `payV2` 后返回 `Launched`。
  - 类本身**不注入也不持有 `EntitlementCache`**：微信 `errCode` 为 `0/-1/-2` 或超时、支付宝 `9000/6001` 均只返回 `PaymentLaunchResult.Launched` 交给 `PaywallViewModel` 轮询 + `/sync` 确认（只有 `sendReq` 返回 false、参数缺失或 SDK 抛异常才返回 `Failed`）。
- **`OrdersScreen` 与 `FitnessApp.kt` 改动位置**：
  - `OrdersScreen` / `OrdersViewModel` / 纯格式化助手（`ui/OrdersScreen.kt`、`OrdersViewModel.kt`、`OrderFormatters.kt`）：从 `OrderApi.listMyOrders()`（`GET api/v1/me/orders`，`OrderStatusDto` 追加默认可选字段 `productCode/transactionId/createdAt`）拉历史订单卡片（套餐名如 `Pro 年卡`、分转元 `¥158.00`、渠道、中文状态标签、本地时间）；非终态（非 `FULFILLED/CLOSED/REFUNDED`）显示「同步订单状态」按钮调 `/sync` 并刷新列表，若状态为 `FULFILLED` 则 `entitlementSyncer.refreshFromServer()` 并提示「会员权益已到账」。
  - `FitnessApp.kt` 仅改 3 处：① `FitnessRoutes` 增加 `const val MY_ORDERS = "my_orders"`（外加顶部 `OrdersScreen` import）；② `ProfileScreen` 的 `onMyOrdersClick = { navController.navigate(FitnessRoutes.MY_ORDERS) }`（`ProfileScreen` 函数签名未动）；③ `NavHost` 在 `ENTERPRISE` 前新增 `composable(FitnessRoutes.MY_ORDERS)` 挂载 `OrdersScreen(onBack = { navController.popBackStack() })`。

### 7.4 T06 测试接缝与独立测试库

- 后端 `server/test/real-payments.test.ts`（固定独立库 `fitness_test_t06`，自跑迁移与 TRUNCATE 清理，新增 14 个用例；裸跑 `npm test` 不设 `TEST_DATABASE_URL` 全库 48 用例全过）：
  1. 密码学/回调接缝：测试内 `crypto.generateKeyPairSync('rsa', 2048)` 独立生成商户与平台密钥对并用独立参考函数签名，验证微信 V3 商户请求签名与客户端二次签名、`PayResp`/回调 AES-GCM 解密验签发货与幂等重放、篡改 1 分/改单号/错误签名/超 5min 时间戳拒绝且不发货并触发告警；支付宝 RSA2 orderString 与表单签名验证、`TRADE_SUCCESS`/`TRADE_FINISHED` 返回 `success` 发货、`WAIT_BUYER_PAY`/`24.99`/`25.005`/错 `seller_id`/错 `app_id`/篡改签名均 `failure` 不发货；env 自动装配（含 `_PATH` 私钥文件）端到端打通；未配置密钥时回调路由 404。
  2. 补偿接缝：provider `queryOrder` 返回 `SUCCESS` 本地 `PAYING` → `/sync` 变 `FULFILLED` 且只发一次（终态不再查单）；`NOTPAY` 超 2h 在 `/sync` 与 `reconcileStuckPayingOrders` 中均先 `query` 后 `close` 置 `CLOSED`，不足 2h 不关单；`GET /api/v1/me/orders` JWT 与倒序本人列表。
- 安卓单测（新增 10 个用例，全套 `testDebugUnitTest` 66 个用例全过）：
  - `:core:network` `WechatPayCallbackBusTest`（`dispatchWechatPayResp` 分发 `PayResp` `0`/`-2`/`-1` 进总线、非 `PayResp` 忽略）。
  - `:feature:billing` `RealPaymentLauncherTest`（沙箱委托、errCode 0/-2/超时返回 `Launched`、`sendReq=false` 与参数缺失返回 `Failed`、支付宝 9000/6001 返回 `Launched`、异常 `Failed`，以及 `PaywallViewModel` 接缝：errCode=0 与 -2 服务端未确认时 tier 保持 `FREE`、仅服务端确认 `FULFILLED` 后解锁）与 `OrdersViewModelTest`（列表加载、同步刷新与提示、失败提示、金额/状态/套餐格式化）。

---

## 8. T10 合规、打包与性能验收

本节为完整本地启动、全量测试、Release 打包、沙箱购买与验收的总收口指引。性能实测细节见 `docs/perf-report.md`，上线前逐项核对见 `docs/release-checklist.md`。

### 8.1 本地后端启动（两种方式）

要求：Node.js 22 LTS（`server/package.json` `engines.node >= 22`），迁移由服务启动自动幂等执行（`001`–`006` SQL 按文件名升序写入 `schema_migrations`）。

**方式 A：Docker Compose（含 PostgreSQL 16）**

```bash
cd server
docker compose up --build
# 健康检查
curl http://localhost:3000/healthz
```

- Compose 内 PostgreSQL 映射宿主机 `5432`，`app` 映射宿主机 `3000`。
- `server/docker-compose.yml` 为生产安全基线（`NODE_ENV=production`、`ENABLE_SANDBOX_PAY=false`、`DEV_AUTH_MOCK=false`、`SMS_EXPOSE_CODE_IN_DEV=false`，`POSTGRES_PASSWORD`/`JWT_SECRET` 通过 `${VAR:?...}` 强制从环境/.env 注入）。本地联调需要沙箱/dev mock 时请用 `docker compose -f docker-compose.yml -f docker-compose.dev.yml up --build` 叠加 `server/docker-compose.dev.yml`。

**方式 B：免 Docker（本机已运行 PostgreSQL，例如 Homebrew `postgresql@18` 监听 55432）**

```bash
cd server
npm ci
export DATABASE_URL="postgresql://postgres@127.0.0.1:55432/fitness_dev"
# 首次建库（若不存在）：
/opt/homebrew/opt/postgresql@18/bin/createdb -h 127.0.0.1 -p 55432 -U postgres fitness_dev 2>/dev/null || true

npm run dev        # 或 npm start（tsx src/index.ts）；监听 0.0.0.0:3000，启动时自动迁移
curl http://localhost:3000/api/v1/billing/products
```

- 模拟器连接宿主机后端：debug 默认 `API_BASE_URL = http://10.0.2.2:3000`；可用 `./gradlew ... -PapiBaseUrl=http://<电脑局域网IP>:3000` 或环境变量 `API_BASE_URL` 覆盖（`gradle.properties` 中写死的 `apiBaseUrl` 已注释，避免 `project.findProperty` 屏蔽环境变量）。明文回环地址仅 debug 构建放行；release 构建强制关闭明文且校验真实 HTTPS `API_BASE_URL`。

### 8.2 环境变量总表与 `.env.example` 指引

完整注释模板在 **`server/.env.example`**（复制为 `server/.env` 或直接 export；`config.ts` / `app.ts` 从 `process.env` 读取）。关键键速查：

| 变量 | 默认 / 开发行为 | 生产要求 |
|---|---|---|
| `PORT` / `HOST` | `3000` / `0.0.0.0` | 按需配置反向代理后的端口 |
| `DATABASE_URL` | `postgresql://postgres@127.0.0.1:55432/fitness_dev` | 生产 PG 连接串（独立账号密码） |
| `TEST_DATABASE_URL` | 部分旧测试默认 `fitness_test_t01`（各票据测试文件内部固定独立库） | 仅测试使用 |
| `JWT_SECRET` | 留空时回退内置开发密钥 `DEFAULT_DEV_JWT_SECRET` | **必须设置强随机密钥**（长度 ≥32 随机串） |
| `DEV_AUTH_MOCK` | `true` 时启用 `code->确定性 openid` 微信登录 mock | **必须 `false`**（未配置凭据时微信登录返回 503 安全关闭） |
| `SMS_EXPOSE_CODE_IN_DEV` | `NODE_ENV !== 'production'` 或为 `true` 时 `/auth/sms/send` 返回 `debugCode` | **必须 `false`**（`NODE_ENV=production` 下默认 false） |
| `WECOM_WEBHOOK_URL` | 空字符串：不外发请求，投递保持待投递记 `last_error` 每 5min 重查（不耗重试次数） | 企业群机器人 Webhook URL（未配置企业群可留空） |
| `TRUST_PROXY` | `false`（不信任客户端伪造 XFF，`index.ts` 按 `TRUST_PROXY === 'true'` 注入） | 反向代理后需按真实客户端 IP 限流时设 `true` |
| `ENTERPRISE_CAPTCHA_ENABLED` | `false`（第 4 次线索仅标 `captchaRequired: true`） | 建议开启；客户端配合 `GET /enterprise/captcha` + `captchaToken`/`captchaAnswer` |
| `SMS_PROVIDER` / `SMS_SECRET_ID` / `SMS_SECRET_KEY` / `SMS_SDK_APP_ID` / `SMS_SIGN_NAME` / `SMS_TEMPLATE_ID` / `SMS_REGION` | 未配置时非生产用 `ConsoleSmsSender`（打码日志） | 生产必填 `tencent` 或 `aliyun` 及对应凭据（否则发码 503） |
| `SMS_CODE_HMAC_SECRET` | 缺省用 `JWT_SECRET` 作为 HMAC pepper | 可独立设置 ≥32 随机 pepper |
| `ENABLE_SANDBOX_PAY` | 非 production 默认 `true`，`NODE_ENV=production` 默认 `false` | **显式 `ENABLE_SANDBOX_PAY=false`**（关闭 `/api/v1/sandbox/*`） |
| `WECHAT_APP_ID` / `WECHAT_APP_SECRET` | 两者均配置时启用后端真实微信 code→openid 换取 | 微信开放平台移动应用凭据（注意与支付 `WECHAT_APP_ID` 同源一致） |
| `WECHAT_MCH_ID` / `WECHAT_MCH_SERIAL_NO` / `WECHAT_PRIVATE_KEY(_PATH)` / `WECHAT_APIV3_KEY` / `WECHAT_PLATFORM_PUBLIC_KEY(_PATH)`（或 `_CERT`） | 不全时不构造微信真实网关，回落沙箱（非生产） | 微信支付 V3 全套参数（APIv3 Key 32 字节） |
| `WECHAT_NOTIFY_URL` | 无默认公网值 | `https://<域名>/api/v1/callbacks/wechat-pay` |
| `ALIPAY_APP_ID` / `ALIPAY_PRIVATE_KEY(_PATH)` / `ALIPAY_PUBLIC_KEY(_PATH)` / `ALIPAY_SELLER_ID` | 不全时不构造支付宝真实网关（沙箱未开则建单 503） | 支付宝开放平台 App 支付 RSA2 参数，`ALIPAY_SELLER_ID` **必填** |
| `ALIPAY_NOTIFY_URL` | 无默认公网值 | `https://<域名>/api/v1/callbacks/alipay` |
| `PAYMENT_ALERT_WEBHOOK_URL` | 空则只打 ERROR 日志 | 支付验签/金额异常告警企微 Webhook |

安卓侧构建参数（Gradle property / env）：
- `apiBaseUrl`（或环境变量 `API_BASE_URL`）：后端地址（debug 默认 `http://10.0.2.2:3000`，release 默认 `https://api.example.invalid` 占位并警告）。
- `requireRealApiUrl=true`：Release 打包时强制要求非占位非回环 `apiBaseUrl`。
- `wechatAppId`（或环境变量 `WECHAT_APP_ID`）：注入 `core:network` 与 `:app` 的 `BuildConfig.WECHAT_APP_ID` 供微信登录/支付 OpenSDK `registerApp`。
- `supportEmail`（或环境变量 `SUPPORT_EMAIL`）：注入 `BuildConfig.SUPPORT_EMAIL` 供售后、意见反馈、隐私政策联系邮箱展示（留空则不展示邮箱，绝不显示 `support@example.com`）。
- `icpFilingNumber`（或环境变量 `ICP_FILING_NUMBER`）：注入 `BuildConfig.ICP_FILING_NUMBER`（`app` 与 `feature:billing`），默认占位 `"京ICP备XXXXXXXX号"`，上架前必须替换。

### 8.3 本地一键构建 Debug / Release APK

```bash
export JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home
export ANDROID_HOME=/Users/jwj/Library/Android/sdk
# 确保 ~/.cargo/bin 在 PATH（用于 Rust 引擎交叉编译与 UniFFI 绑定生成）
export PATH="$HOME/.cargo/bin:$PATH"
echo "sdk.dir=$ANDROID_HOME" > local.properties

# Debug APK（applicationId 为 com.fitness.mvp.debug，含多 ABI）
./gradlew :app:assembleDebug
# 输出：app/build/outputs/apk/debug/app-debug.apk

# Release APK（开启 R8 + 资源压缩 + arm64-v8a 裁剪 + Baseline Profile，applicationId 为 com.fitness.mvp）
# 正式上架建议显式传真实 API 域名、备案号、客服邮箱、微信 AppID 并加 -PrequireRealApiUrl=true
./gradlew :app:assembleRelease -PapiBaseUrl=https://api.yourdomain.cn -PrequireRealApiUrl=true -PicpFilingNumber="京ICP备XXXXXXXX号-1A" -PsupportEmail=support@yourdomain.cn
# 输出：app/build/outputs/apk/release/app-release.apk
```

- Release 默认使用 debug keystore 测试签名（仅为本地验证 R8/体积跑通）；若根目录存在已 gitignore 的 `keystore.properties`（含 `storeFile/storePassword/keyAlias/keyPassword`），自动改用该测试/正式 keystore 签名。
- 本次审查收口后 Release 实测大小 **3,582,906 字节（3.583 MB / 3.418 MiB）**，仅含 `lib/arm64-v8a` 下 3 个 `.so`（含 `libfitness_engine_rust.so` 541 KiB 与 JNA `libjnidispatch.so`），包内打包真实生成的 `baseline.prof`（来源 `app/src/release/generated/baselineProfiles/baseline-prof.txt`）。
- T07 Rust Gradle 集成说明：`:engine:rust/build.gradle.kts` 的 `buildRustAndroidRelease` 自动调用 `cargo build --release --target aarch64-linux-android` 并用 NDK clang linker（按宿主 OS 选 `darwin-arm64`/`darwin-x86_64`/`linux-x86_64` prebuilt 目录，从 `ANDROID_HOME`/`local.properties` 解析 NDK 26.3）；本机 macOS 宿主链接会自动选 `/Library/Developer/CommandLineTools/SDKs/MacOSX15..26.sdk` 作为 `SDKROOT` 避开 macOS 27 SDK `.tbd` 兼容问题。Rust 引擎基准与 `cargo test` 细节见 `docs/engine-benchmark.md`。

### 8.4 全量测试命令

```bash
export JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home
export ANDROID_HOME=/Users/jwj/Library/Android/sdk
export PATH="$HOME/.cargo/bin:/Users/jwj/.workbuddy/binaries/node/platforms/darwin-arm64/versions/22.23.4-6/bin:$PATH"

# 1. 后端（裸跑 npm test 使用各测试文件固定独立测试库，自动建库+迁移；含 T10 fitness_test_t10）
cd server
npm ci
npm run typecheck
npm test
cd ..

# 2. Rust 引擎 crate 测试
# 注意：macOS 27 本机 CLT 默认 MacOSX27.sdk 会导致链接报 .tbd 不兼容，命令行直接跑 cargo test 需指定 SDKROOT（15–26 任一已装 SDK）：
cd engine/rust
SDKROOT=/Library/Developer/CommandLineTools/SDKs/MacOSX15.sdk cargo test --locked
cd ../..
# （也可先 ls /Library/Developer/CommandLineTools/SDKs/MacOSX15*.sdk 确认本机实际 SDK 目录名；Gradle 构建任务已自动处理 SDKROOT）

# 3. 安卓全模块单测 + Debug / Release 打包（含 :core:engine:test、Robolectric、Rust 宿主 dylib UniFFI 单测）
./gradlew :app:assembleDebug testDebugUnitTest :core:engine:test :app:assembleRelease
```

- T10 新增测试接缝：
  - 后端 `server/test/account-deactivation.test.ts`（固定独立库 `fitness_test_t10`，自带迁移与 TRUNCATE 清理，3 个用例；本次审查收口后后端 `npm test` 裸跑 8 个测试文件共 **68** 个测试全过，其中新增 `review-fixes.test.ts` 17 个用例）。
  - 安卓 `:core:ui` `PrivacyConsentGateTest`（纯 JVM spy 计数：未同意 0 次、同意后恰 1 次、重复调用不重复初始化、跨实例持久化读取）。
  - 安卓 `:feature:billing` `AccountViewModelTest`（注销 loading/成功清理登录态与本地缓存并回调、失败保留登录态可重试）。

### 8.5 本地沙箱会员购买体验与测试账号说明

**测试账号 / 验证码获取方式（开发模式）**：
- 无需预置账号——任意合法 11 位大陆手机号（如 `13800000001`）首次短信登录即自动注册新用户。
- 获取验证码（满足 `NODE_ENV !== 'production'` 或 `SMS_EXPOSE_CODE_IN_DEV=true`）：
  - 方式一：调接口直接在响应 JSON 拿 `debugCode`：
    `curl -X POST http://localhost:3000/api/v1/auth/sms/send -H 'content-type: application/json' -d '{"phone":"13800000001"}'`
  - 方式二：直接看后端控制台日志 `sms_verification_code_dispatched_console` 中的 `codeMasked` 脱敏字段仅用于核对前缀（生产明文验证码由短信通道下发到手机，不在日志打明文）。
  - 限流规则：同一手机号 60 秒只能发 1 次、24 小时上限 10 次；验证码 6 位数字、5 分钟有效、一次性使用。
  - 微信登录：客户端已接 `OpenSdkWechatBridge`（微信安装时登录弹层展示微信按钮，拉起 `snsapi_userinfo` 授权拿 code 调 `/auth/wechat`）。后端联调可设 `DEV_AUTH_MOCK=true` 接受任意非空 `code`（非 production 专用，生产 fail-fast 禁止），正式环境配置 `WECHAT_APP_ID`/`WECHAT_APP_SECRET` 与客户端 `-PwechatAppId` 一致，且微信开放平台登记包名与签名一致。

**沙箱购买会员完整流程（非 production 默认 `ENABLE_SANDBOX_PAY=true`）**：
1. 后端按 8.1 启动（免 Docker 方式确保未设 `NODE_ENV=production` 或显式 `ENABLE_SANDBOX_PAY=true`）；模拟器/真机 App 指向该后端。
2. 首启弹「隐私政策与用户协议」→ 点「同意并继续」（同意状态写入 SharedPreferences 持久化）。
3. 游客可正常浏览首页、计划与动作库并免费跟练 Free 计划（全程不强制登录）。
4. 点击 Pro / Max 付费入口弹出 `PaywallSheet` 三档定价弹层（价格来自后端 `GET /api/v1/billing/products`：Pro 月 ¥25 / 年 ¥158，Max 月 ¥49 / 年 ¥298）。
5. 选择套餐发起购买：未登录会先弹出登录弹层 → 输入手机号与上一步获取的 `debugCode` 登录。
6. 选择 `WECHAT` 或 `ALIPAY` 渠道下单 → 后端 `POST /api/v1/orders` 按 `productCode` 服务端定价建单（`CREATED`→`PAYING`），因沙箱开关开启返回 `sandboxEnabled: true` 与 `payParams.sandbox=true`。
7. 客户端 `RealPaymentLauncher` 检测到沙箱参数自动委托 `SandboxPaymentLauncher`：调 `POST /api/v1/sandbox/mark-paid` 只在渠道侧沙箱账本标记扣款（不直接改 `orders`），随后 `PaywallViewModel` 轮询 `/orders/{outTradeNo}` 与 `/orders/{outTradeNo}/sync` 触发服务端查单补偿确认到账（模拟「支付结果确认中 → 防掉单补偿到账」路径；默认 `notifyCallbackImmediately=false` 不立即发模拟回调）。
8. 服务端确认沙箱账本已支付后按顺延规则发放权益并幂等置 `FULFILLED`，客户端写 `EntitlementCache` 显示 Pro/Max 解锁，可去「我的 → 我的订单」查看订单或测试 Max 有效期内买 Pro 返回 409 拦截。

### 8.6 T10 合规与设置入口位置速查

- `PrivacyConsentGate` / `PrivacyConsentStore` / `SdkInitializer` / `PrivacyPolicyContent`：`:core:ui` `com.fitness.core.ui.privacy`。
- `ThirdPartySdkInitializer`（同意后才预创建微信 `IWXAPI`，支付宝 `PayTask` 继续按需懒初始化）与 `PrivacyConsentHost`（不可 dismiss 首启弹窗 + 不同意二次确认退出）：`:app` `com.fitness.app.privacy` 与 `MainActivity`。
- 「我的」底部「设置与关于」卡：隐私政策与第三方 SDK 清单（`privacy_policy` 路由 → `PrivacyPolicyScreen`）、关于与备案号（版本名 + BuildConfig 备案号，点击跳 `https://beian.miit.gov.cn`）、清除缓存（Toast「缓存已清理」）、账号注销（勾选确认 → `AccountViewModel` 调 `AccountApi.deactivateAccount()` `POST /api/v1/me/deactivate` → 后端迁移 `005_account_deactivation.sql` 事务匿名化/删云端训练记录/权益重置 FREE/未完结单关单，`createAuthMiddleware` 校验 `deactivated_at IS NULL` 使旧 Token 立即 401 → 客户端 `logout()` 清 Token、清权益缓存与本地打卡/草稿/个性化偏好并回首页 Toast「账号已注销」）。
- Macrobenchmark 1.5.0（`macrobenchmark/`：`StartupBenchmark` Partial/None + `ScrollBenchmark`）与 Baseline Profile 生成模块（`baselineprofile/`）：运行命令、实测 TTID 与滚动基准在模拟器上的已知限制详见 `docs/perf-report.md`。

## 9. GitHub Actions CI 与版本发布

- 工作流：`.github/workflows/ci.yml`（名称 `CI & Release`），触发条件：
  - push 到 `main` / `integration/mvp`、任意 Pull Request、`workflow_dispatch` 手动触发：跑后端 typecheck+test、Rust 宿主单测、安卓 `testDebugUnitTest` + `assembleDebug` / `assembleRelease` / `bundleRelease`，并上传 APK/AAB 构建产物（保留 14 天）。
  - push Tag `v*`（如 `v0.01`）：除上述全部检查外，额外自动创建 GitHub Release 并上传 `fitness-mvp-<versionName>.apk` 与 `.aab`（同时标记为 Latest）。
- **正式签名 Secrets**（已配置在本仓库 Actions Secrets，勿提交进代码库）：
  - `RELEASE_KEYSTORE_BASE64`（`renhe-fitness-release-rsa2048.keystore` 的 base64）
  - `RELEASE_STORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD`
  - 流水线会自动解码生成根目录临时 `keystore.properties`（`app/build.gradle.kts` 检测到后使用 `releaseTest` 签名配置），并在构建后用 `apksigner` 校验 APK 证书 MD5 必须为 `fd3570b6f8ad7aaa3f6bed9272154043`，确保证书与本地正式包一致、支持覆盖升级。未配置 Secret 时回退 debug 签名。
- **可选 Variables（Settings → Secrets and variables → Actions → Variables）**：
  - `API_BASE_URL`：Release 包内置的后端 HTTPS 地址（默认 `https://api.example.invalid` 占位，正式联调前建议配置）。
  - `WECHAT_APP_ID`：微信开放平台移动应用 AppID（注入 `BuildConfig.WECHAT_APP_ID`）。
  - `ICP_FILING_NUMBER`：ICP 备案号（未配置时不在构建参数中覆盖，备案通过后再设）。
  - `SUPPORT_EMAIL`：客服/支持邮箱。
- **发布新版本流程**：
  1. 修改 `app/build.gradle.kts` 的 `versionName`（并按需递增 `versionCode`）。
  2. 提交并合并到 `main`。
  3. 打 tag 并推送：
     ```bash
     git tag -a v0.02 -m "v0.02"
     git push origin main v0.02
     ```
  4. 在 GitHub Actions 页面等待 `CI & Release` 完成，Release 页面会自动产出带正式签名的 APK/AAB。

## 9. GitHub Actions CI 与版本发布

- 工作流：`.github/workflows/ci.yml`（名称 `CI & Release`），触发条件：
  - push 到 `main` / `integration/mvp`、任意 Pull Request、`workflow_dispatch` 手动触发：跑后端 typecheck+test、Rust 宿主单测、安卓 `testDebugUnitTest` + `assembleDebug` / `assembleRelease` / `bundleRelease`，并上传 APK/AAB 构建产物（保留 14 天）。
  - push Tag `v*`（如 `v0.01`）：除上述全部检查外，额外自动创建 GitHub Release 并上传 `fitness-mvp-<versionName>.apk` 与 `.aab`（同时标记为 Latest）。
- **正式签名 Secrets**（已配置在本仓库 Actions Secrets，勿提交进代码库）：
  - `RELEASE_KEYSTORE_BASE64`（`renhe-fitness-release-rsa2048.keystore` 的 base64）
  - `RELEASE_STORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD`
  - 流水线会自动解码生成根目录临时 `keystore.properties`（`app/build.gradle.kts` 检测到后使用 `releaseTest` 签名配置），并在构建后用 `apksigner` 校验 APK 证书 MD5 必须为 `fd3570b6f8ad7aaa3f6bed9272154043`，确保证书与本地正式包一致、支持覆盖升级。未配置 Secret 时回退 debug 签名。
- **可选 Variables（Settings → Secrets and variables → Actions → Variables）**：
  - `API_BASE_URL`：Release 包内置的后端 HTTPS 地址（默认 `https://api.example.invalid` 占位，正式联调前建议配置）。
  - `WECHAT_APP_ID`：微信开放平台移动应用 AppID（注入 `BuildConfig.WECHAT_APP_ID`）。
  - `ICP_FILING_NUMBER`：ICP 备案号（未配置时不在构建参数中覆盖，备案通过后再设）。
  - `SUPPORT_EMAIL`：客服/支持邮箱。
- **发布新版本流程**：
  1. 修改 `app/build.gradle.kts` 的 `versionName`（并按需递增 `versionCode`）。
  2. 提交并合并到 `main`。
  3. 打 tag 并推送：
     ```bash
     git tag -a v0.02 -m "v0.02"
     git push origin main v0.02
     ```
  4. 在 GitHub Actions 页面等待 `CI & Release` 完成，Release 页面会自动产出带正式签名的 APK/AAB。
