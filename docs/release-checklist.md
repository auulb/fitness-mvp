# 上线前人工与配置核对清单（Release Checklist）

依据：`docs/specs/fitness-mvp-spec.md` 第 10、11、12 节及调研报告（Issue #2 / `research/cn-payment-compliance`）。

负责人标签说明：
- **[人工资质]**：需要运营/法务/法人在商户平台、管局、商店后台或线下办理，代码仓库无法代办。
- **[开发配置]**：开发/CI 在构建参数、环境变量、密钥文件、代码常量中注入或修改。
- **[测试验收]**：QA/开发在测试环境或真机上执行用例并留存结果。

---

## 1. 主体、域名备案与软著（第 12 节第 0 周立即启动）

- [ ] **[人工资质]** **主体与 ICP 许可证确认**：先向省通信管理局与目标应用商店工单确认「自营固定时长健身会员订阅是否需增值电信业务经营许可证（ICP 许可证）」。
  - 确认不需要 → 注册**个体工商户**（最低成本快速闭环）。
  - 确认需要 → 注册公司且**注册资本 ≥ 100 万元**，办理 ICP 许可证。
- [ ] **[人工资质]** **网站 ICP 备案**：域名 + 服务器（境内云厂商）提交备案，管局法定审核时限 **20 个工作日**。
- [ ] **[人工资质]** **工信部 App 备案**：在网站 ICP 备案完成后提交 App 备案（法定 **20 个工作日**）；取得 App 备案号（格式如「京ICP备XXXXXXXX号-1A」）。
- [ ] **[人工资质]** **四方主体名称统一**：App 名称、备案主体、ICP 备案官网域名、微信开放平台主体与商户号主体保持一致（不一致将卡在移动应用审核或支付进件）。
- [ ] **[人工资质]** **软件著作权（软著）**：自办官费 0 元（受理后约 60 日）；若急需上要求软著的商店，购买 **200–800 元 APP 电子版权证书**加速。
- [ ] **[开发配置]** **备案号写入 BuildConfig 并核对跳转**：上架构建时传入真实 App 备案号（不可沿用占位值 `京ICP备XXXXXXXX号`）：
  ```bash
  ./gradlew :app:assembleRelease     -PapiBaseUrl="https://api.你的正式域名.cn"     -PrequireRealApiUrl=true     -PicpFilingNumber="京ICP备XXXXXXXX号-1A"     -PsupportEmail="support@你的正式域名.cn"     -PwechatAppId="wx你的正式AppID"
  # 也可通过环境变量 API_BASE_URL、ICP_FILING_NUMBER、SUPPORT_EMAIL、WECHAT_APP_ID 注入
  # （app 模块 BuildConfig 与 feature/billing / core:network BuildConfig 均已接入）
  ```
  在「我的 → 关于与备案号」核对显示真实备案号，点击跳转到 `https://beian.miit.gov.cn`（无浏览器机型有 Toast 兜底）。

## 2. 支付商户号与开放平台审核（第 10 节、第 12 节第 0 周）

- [ ] **[人工资质]** **支付宝 App 支付先行签约**：
  - 未上架时可凭「首页截图 / 商品服务页截图 / 支付流程页截图」三截图 + 拟定 App 名称签约。
  - **30 天提额窗口**：未上架低额商户须在签约后 **30 天内完成上架并提额**，列入上线倒计时看板（第 4–5 周收口前核对剩余天数）。
  - 支付宝开放平台自研应用必须走通「**应用上线**」审核（拿正式生效的 `ALIPAY_APP_ID` 能力）。
- [ ] **[人工资质]** **微信新商户号入驻时同步申请 APP 支付**：
  - **切勿先开商户号留空、事后再补 APP 支付权限**（后补强制要求主流商店上架链接且需手动绑定 AppID）。
  - 新商户号同步申请 APP 支付时「上架链接」**选填**，按引导提交产品交互图即可。
- [ ] **[人工资质]** **微信开放平台开发者认证与移动应用审核（未上架官网提审方案）**：
  - 缴纳开发者认证费 **300 元**。
  - 创建移动应用时**勾选「未上架」**，提交**已完成 ICP 备案的官网地址 + 完整交互流程图**（不要只填一个 APK 下载直链），官网域名备案主体与开放平台主体一致，审核通过后取得 `WECHAT_APP_ID`。
- [x] **[开发配置]** **安卓微信登录与支付 OpenSDK 桥接已接入，上线需配正式 AppID 与包名签名**：生产默认 `WechatBridge` 已绑定 `OpenSdkWechatBridge`（`SendAuth.Req` `scope="snsapi_userinfo"` + 随机 `state`，通过独立 `WechatAuthCallbackBus` 一次性取 code 交 `POST /api/v1/auth/wechat`；`WXEntryActivity` 已在 Manifest 注册，`IWXAPI` 由 `WechatOpenSdkFactory` 共享）。上线核对：
  - 客户端构建传入正式 `-PwechatAppId`（或环境变量 `WECHAT_APP_ID`）与后端 `WECHAT_APP_ID`/`WECHAT_APP_SECRET` 一致；
  - 微信开放平台登记的 Android 包名（正式 `com.fitness.mvp`）与正式签名 MD5 必须和 Release 包一致（debug `.debug` 后缀包不可用于正式微信授权验证）；
  - 若选择首发仅手机号登录，需确保 UI 隐藏微信入口（未安装微信时 `isWechatInstalled()=false` 自动隐藏），并在隐私政策/协议说明中保持一致。
- [ ] **[开发配置]** **正式签名替换测试签名**：生产上架必须使用正式签名 keystore（严禁把生产密码提交进 git）：
  - 方案一：CI 注入签名配置；方案二：本地根目录创建已 gitignore 的 `keystore.properties`（字段 `storeFile`、`storePassword`、`keyAlias`、`keyPassword`），`app/build.gradle.kts` 会自动用它替代 debug keystore。
  - 微信开放平台登记的 Android 应用包名（正式 `com.fitness.mvp`）与签名 MD5/SHA256 必须与正式包一致；debug 包带 `.debug` 后缀不可用于正式微信登录/支付审核。

## 3. 生产密钥、公网回调与安全开关

- [ ] **[开发配置]** **微信支付 V3 生产密钥与参数注入**（参考 `server/.env.example`）：
  - `WECHAT_APP_ID`、`WECHAT_MCH_ID`、`WECHAT_MCH_SERIAL_NO`、`WECHAT_APIV3_KEY`（严格 32 字节）、`WECHAT_PRIVATE_KEY` 或 `WECHAT_PRIVATE_KEY_PATH`、`WECHAT_PLATFORM_PUBLIC_KEY(_PATH)`（或平台证书 `WECHAT_PLATFORM_CERT(_PATH)`）。
  - `WECHAT_NOTIFY_URL=https://<正式域名>/api/v1/callbacks/wechat-pay`（公网可达 **HTTPS**，域名已备案）。
- [ ] **[开发配置]** **支付宝生产密钥与参数注入**：
  - `ALIPAY_APP_ID`、`ALIPAY_PRIVATE_KEY(_PATH)`（RSA2 商户应用私钥）、`ALIPAY_PUBLIC_KEY(_PATH)`（支付宝公钥）、`ALIPAY_SELLER_ID`（2088 开头 16 位 PID，**必填**：缺失则不构造真实支付宝网关，且回调强制核对 `seller_id` 与请求金额）。
  - `ALIPAY_NOTIFY_URL=https://<正式域名>/api/v1/callbacks/alipay`（公网可达 **HTTPS**）。
- [ ] **[开发配置]** **关闭沙箱与开发联调后门（上线红线，代码已 fail-fast 兜底）**：
  - 生产进程必须设置 `NODE_ENV=production` **且显式** `ENABLE_SANDBOX_PAY=false`；`src/index.ts` 启动入口 `assertProductionSecurity` 在生产下强制校验：`JWT_SECRET` 非空（`JWT_SECRET=""` 也不行）且长度 ≥32 非默认弱口令、`ENABLE_SANDBOX_PAY !== 'true'`、`DEV_AUTH_MOCK !== 'true'`、`SMS_EXPOSE_CODE_IN_DEV !== 'true'`，任一违规拒绝启动。
  - `server/docker-compose.yml` 已改为生产安全基线（`ENABLE_SANDBOX_PAY: "false"`、`DEV_AUTH_MOCK: "false"`、`SMS_EXPOSE_CODE_IN_DEV: "false"`，且 `${JWT_SECRET:?}`、`${POSTGRES_PASSWORD:?}` 缺失即报错）；本地联调便利变量已移到 `server/docker-compose.dev.yml`，本地联调用 `docker compose -f docker-compose.yml -f docker-compose.dev.yml up --build`，生产只用 `docker-compose.yml` 并配好 `.env`。
  - 未配置真实支付网关的渠道：非生产仅当显式 `sandboxEnabled === true` 才用沙箱，否则建单返回 HTTP 503「支付渠道暂未开通或未完成配置」；查单 `paidAmountFen` 缺失拒绝发货，支付宝响应 `sign` 与微信查单平台签名头均强制验签。
- [ ] **[开发配置]** **真实短信通道与验证码安全（上线必配）**：
  - 生产必须配置 `SMS_PROVIDER=tencent`（腾讯云 TC3-HMAC-SHA256，需 `SMS_SECRET_ID`、`SMS_SECRET_KEY`、`SMS_SDK_APP_ID`、`SMS_SIGN_NAME`、`SMS_TEMPLATE_ID`）或 `SMS_PROVIDER=aliyun`（阿里云 HMAC-SHA1，需 `SMS_SECRET_ID`、`SMS_SECRET_KEY`、`SMS_SIGN_NAME`、`SMS_TEMPLATE_ID`）；生产未配置 `SmsSender` 时 `/auth/sms/send` 返回 503。
  - 验证码以 HMAC-SHA256（pepper `SMS_CODE_HMAC_SECRET` 或 `JWT_SECRET`）哈希存储；5 次错码原子失效、单手机号 60s 1 条/24h 10 条、单 IP 1 分钟 5 条限流；`ConsoleSmsSender` 日志只打 `codeMasked`。
- [ ] **[开发配置]** **反向代理与真实客户端 IP（企业线索/短信限流）**：若生产在 Nginx/网关后需按真实 IP 限流，设置 `TRUST_PROXY=true`（`index.ts` 注入 `trustProxy`）；默认 `false` 不信任伪造 XFF。
- [ ] **[开发配置]** **支付告警通知**：配置 `PAYMENT_ALERT_WEBHOOK_URL`（企微机器人 markdown URL），用于支付验签失败、金额不一致或发货异常实时告警；配置 `WECOM_WEBHOOK_URL` 用于企业咨询线索推送。未配 `WECOM_WEBHOOK_URL` 时线索不会标已投递，而是保持待投递并记录 `last_error = 'WECOM_WEBHOOK_URL 未配置'` 每 5 分钟重查（不耗 4 次尝试额度），补配后自动恢复投递。
- [ ] **[测试验收]** **真实网关与回调路由核验**：
  - 生产配置下 `GET /healthz` 返回 ok；未挂载/未配齐密钥的公开支付回调路由返回 404（安全关闭）。
  - `POST /api/v1/sandbox/mark-paid` 与沙箱回调返回 404（沙箱已关闭）。
  - 沙箱联调环境验证通过的防掉单补偿（`/sync`、`GET /me/entitlement` 触发 PAYING 查单、每日对账定时器）在真实商户小额真单（0.01 元测试单若商户支持或真实套餐后退款）上复核一次：微信/支付宝支付 → 回调发货幂等 → App 重进「我的」权益到账 → 重复回调不重复加天数。
- [ ] **[人工资质]** **人工售后退款流程核对**：App「我的 → 我的订单」`PAID/FULFILLED` 订单展示「申请售后」（复制订单号、客服说明、配置邮箱后 `mailto:`）；运营在商户平台原路退款后调用后端 `OrderService.processManualRefund(outTradeNo, reason?)`：扣减口径为 `valid_until - durationDays` 天，扣后不足立即回落 `FREE/null`，已 `REFUNDED` 幂等不二次扣减，每次打 `manual_refund_processed_reconcile_required` WARN 日志供财务对账。
- [ ] **[测试验收]** **企业留资人机验证**：若开启 `ENTERPRISE_CAPTCHA_ENABLED=true`，同 IP 24h 第 4 次提交未带验证码返回 400 `captchaRequired: true`，App 自动拉 `GET /api/v1/enterprise/captcha` 算术题展示并保留表单，答对重交成功展示回执卡替换表单。

## 4. 隐私合规与文案占位清理

- [x] **[开发配置]** **隐私政策与反馈联系方式参数化（上线构建必须传入真实邮箱）**：`PrivacyPolicyContent` 已移除 `support@example.com` 占位邮箱，改由 `PrivacyPolicyContent.fullText(BuildConfig.SUPPORT_EMAIL)` 读取配置。上线打包务必通过 `-PsupportEmail=...` 或环境变量 `SUPPORT_EMAIL` 传入真实客服邮箱：售后对话框、「我的 → 意见反馈」（含版本号、`mailto:`/复制邮箱）与首启隐私弹窗全文、隐私政策页都会展示该邮箱；留空时仅提示通过「意见反馈」联系，绝不出现示例邮箱。
- [ ] **[测试验收]** **首启隐私门控**：
  - 清除应用数据首次启动：弹出不可返回/不可点外部关闭的「隐私政策与用户协议」弹窗，同意前不初始化微信/支付宝等第三方 SDK、不进入主界面内容；「不同意」二次确认后退出应用。
  - 「查看全文」可展开完整收集范围、SDK 清单、权限清单、注销说明；「同意并继续」后关闭弹窗且杀进程重启不再弹出。
- [ ] **[测试验收]** **最小权限核对**：合并后 manifest 仅申请网络、震动、通知（未引入通讯录、定位、电话权限）；如需通知权限在安卓 13+ 运行时按需申请。
- [ ] **[测试验收]** **账号注销闭环**：登录并产生训练记录与订单后，「我的 → 账号注销」勾选确认 → 接口成功 → 原 Token 再请求 401、云端 `workout_records` 清空、手机号/openid 解绑清空、权益回 FREE、未完结订单 CLOSED、该手机号历史 `sms_codes` 删除、精确匹配该手机号的 `enterprise_leads.contact_info` 改为 `已注销脱敏`、本地 Token 与本地缓存清除并 Toast「账号已注销」回首页；同手机号可重新注册为全新 Free 账号。
- [ ] **[测试验收]** **设置/关于/缓存项核对**：隐私政策页（`privacy_policy` 路由）可查看；「清除缓存」Toast「缓存已清理」；「关于与备案号」显示版本名与真实备案号并正确跳转工信部网站。

## 5. 应用商店提审与首发渠道（第 10 节第 3 项）

- [ ] **[人工资质]** **首发渠道登记**（普通非联运，自接微信/支付宝，商店分成 0%）：
  - 首选：**已完成 ICP 备案的官网直接下载 APK** + **华为应用市场（非联运普通上架）** + **OPPO 软件商店**（小米次之，注意小米对运动权限白名单的额外要求）。
  - 暂缓/确认后再上：vivo（明文不收录「运动计步类」，上架前工单确认类目口径）、应用宝（自接三方支付条款解释需工单确认）。
- [ ] **[人工资质]** **提审材料如实填写**：勾选「应用内付费」，附可登录的**测试账号/验证码获取说明**（如为审核开白名单手机号或专用审核通道，切勿提交生产可用的万能验证码）与会员权益说明截图。
- [ ] **[人工资质]** **支付合规红线承诺核验**：严禁隐藏支付过审后热更新偷开支付；严禁引导用户加微信/支付宝个人转账开通会员；不得售卖自动续费（当前产品为固定时长单次购买，符合 ADR-0001）。

## 6. 性能与包体最终验收（规格 8.3、11.3）

- [ ] **[测试验收]** **正式签名包体积与 ABI 复查**：换入正式签名/修改 versionName 后重打 `./gradlew :app:assembleRelease`，用 `unzip -l` 确认：
  - 仅含 `lib/arm64-v8a/*.so`（含 `libfitness_engine_rust.so`、`libjnidispatch.so`，无其他 ABI）；
  - APK 文件大小 **< 25 MB**（本次本地 debug 测试签名实测 3.583 MB / 3.417 MiB，见 `docs/perf-report.md`）。
- [ ] **[测试验收]** **真机 Macrobenchmark 验收**：在实体手机上按 `docs/perf-report.md` 第 6 节命令跑 `StartupBenchmark`（`Partial()` 与 `None()`）与 `ScrollBenchmark`：
  - 冷启动 TTID `Partial()` 中位数 < 500ms（分别记录 `Partial()` 与 `None()` 数据；当前模拟器实测 Partial 952.1ms / None 1676.8ms 仅为模拟器参考，不抵真机验收）；
  - 滚动帧率 `FrameTimingMetric` 正常采集并满足 60Hz 无 jank / 120Hz >110fps 目标（模拟器因 SurfaceFlinger trace 缺失未产出帧样本，必须真机复测）。
- [ ] **[测试验收]** **自适应引擎档位复核**：当前按 T07 基准默认启用 Kotlin 引擎（Rust `.so` 随包内置），确认 `AdaptiveEngineDefaults` 配置与线上预期一致（ADR-0002）。
- [ ] **[人工资质]** **支付宝 30 天提额收口**：上架完成后立即在支付宝商家/开放平台后台提交提额申请并确认通过（对齐规格 12 第 4–5 周排期节点）。

## 7. CI 自动化验收说明

- `.github/workflows/ci.yml`：
  - 后端 job：PostgreSQL 16 service 映射宿主机 `55432` 且 `POSTGRES_HOST_AUTH_METHOD: trust`，**不设 `TEST_DATABASE_URL`**，直接裸跑 `npm ci && npm run typecheck && npm test`（与本地裸跑同一端口/独立测试库约定一致）。
  - Android job：Temurin JDK 17 + `sdkmanager` 安装 `platforms;android-35` / `build-tools;35.0.0` / `ndk;26.3.11579264` + `dtolnay/rust-toolchain@stable`（target `aarch64-linux-android`），运行 `./gradlew :app:assembleDebug testDebugUnitTest :core:engine:test :app:assembleRelease`（Linux NDK `linux-x86_64` prebuilt clang 交叉编译 `libfitness_engine_rust.so`）。
