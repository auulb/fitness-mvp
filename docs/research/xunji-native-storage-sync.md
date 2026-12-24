# 训记 NativeModules 桥、本地存储介质、云同步协议与动态观测基线

- 研究对象：训记 `com.trainnote.rn` v7.0.336（versionCode 1036），APK `/Users/jwj/Downloads/训记.apk`（全程只读，SHA-256 `6107e66495a011fb0a2122769e114584a6151c58c3aa24996510705a57518ad6`）。
- 目标设备：模拟器 `emulator-5554`（Android 13 / API 33，`sdk_gphone64_arm64`，userdebug），App 运行 pid 5137，root `frida-server` 17.32.3。
- 证据口径：**【实证】** 指由 ASC 反编译 Java 类、DEX 字符串池/引用、Manifest/资源表、JS 切分模块原文或 Frida 实测直接证实；**【推断】** 指基于 AOSP/RN 规则的推理或尚未单点动态验证的结论。
- 合规与脱敏：未请求任何训记线上接口，未导出模拟器 token 或用户数据，未 hook 支付/登录/发单，未修改内存或 App 数据。文中 token 一律示意脱敏（`Bearer <REDACTED>`）。原始产物保存在本机 `work/xunji/native-storage-sync/`（不入 git）。

## 结论速览

1. **存储双轨且底座都是 SQLite**：业务训练主库为 `Xunji.db`（`org.pgsqlite.SQLitePlugin`，`getName()="SQLite"`），AsyncStorage（`getName()="RNC_AsyncSQLiteDBStorage"`）底层也是 SQLite 库 `RKStorage`（表 `catalystLocalStorage`）。**未使用 MMKV、未使用 Room、未发现 SQLCipher**；桌面小组件另有 `SharedPreferences("DATA")` 的 `appData` JSON 键。
2. **桥接面很广，但部分 `NativeModules.X` 为 iOS-only 或名称错位**：Android 在 `MainApplication$1.getPackages()` 注册 78 个 ReactPackage 外加 Expo/Unimodules `ModuleRegistryAdapter`。自研悬浮窗、VIP 权益校验、小组件 SharedStorage、诊断等桥均已在 Java 层核实；而 `WorkoutManager`、`RNInAppPurchaseModule`、`RNLockTimeWidgetModule`、`RNCountDownLiveActivitesModule`、`RNPathTracker` 等 25 个 JS 引用名在 DEX 字符串池中不存在（iOS-only 或动态名）。
3. **网络节点切换只切主站与饮食域名，不切训练同步专用域名**：`networkNode` 设置（页面路由 `NetworkSetting`）落盘 key `@network_mode_preference`，国内主站 `https://api.xunjiapp.cn`、海外主站 `https://global.xunjiglobal.top`；而训练版本游标同步固定打 `https://trains.xunjiapp.cn/train_sync/*`。
4. **训练同步是“单调 `version` + 游标 `lastSyncVersion` + 软删除 `delflag`/`deltrains`”的 LWW 模型**：本地 `version` 大者胜出（非 `updatedAt` 时间戳比较），批量 10 条上行，服务端返回压缩字段键传输训练 JSON。
5. **无 OkHttp 证书 pinning，也未配 `networkSecurityConfig`**：Manifest `usesCleartextTraffic="true"`、targetSdk 34，默认不信用户 CA 但允许明文 HTTP（饮食默认域名 `http://eatings.xunjiapp.cn` 即明文）。`libconscrypt_jni.so` 来自打包的 `org.conscrypt`（已在运行进程加载）。`TMX` 实为 **LexisNexis ThreatMetrix**（非腾讯天御），由 **Airwallex 支付 3DS** 的 `AirwallexSecurityConnector` 按需初始化，冒烟时其 `.so` 未常驻加载。
6. **Frida 17.32.3 attach 只读冒烟成功**：attach pid 5137 后枚举到 331 个 native 模块（含 `libsqlite.so`、`libconscrypt_jni.so`、`libjsc.so`），立即 detach 并释放锁，App pid 不变；该会话内 `Java.available` 为 `false`（需后续排查 Java bridge 加载）。

## ① NativeModules 业务桥接清单与 Java 实现类映射

### 注册与解析机制（实证）

- `MainApplication.getReactNativeHost()` 返回匿名内部类 `com.trainnote.rn.MainApplication$1`（继承 `ReactNativeHost`）。其 `getPackages()` 显式 `new` 了 78 个 `ReactPackage`（下标 0–77），包含 `MainReactPackage`、`AsyncStoragePackage`（索引 29）、`SQLitePluginPackage`（索引 25）、`TextToSpeechPackage`（50）、`RNFetchBlobPackage`（55）、`VIPAuthPackage`（73）、`CountdownOverlayPackage`（68）、`AirwallexPackage`（74）、`XJDiagnosticsPackage`（75）、`ZhuoYiTongEnvironmentPackage`（76）、`ProcessPhoenixPackage`（77）等；索引 45 为 Expo/Unimodules 的 `ModuleRegistryAdapter`（由 `BasePackageList().getPackageList()` 提供包列表）。
- `MainApplication.onCreate()` 只执行 `CompatDebugLogger.installCrashHandler` / `logStartup` 和 `SoLoader.init`，未初始化网络拦截器、TMX 或 Room。
- JS 侧对模块名的访问以 `NativeModules.X`（bundle 去重 90 个）为主，少量经 `TurboModuleRegistry.get(...)` 与 `NativeModules` 回退链（如模块 `424.js`：`PlatformLocalStorage || RNC_AsyncSQLiteDBStorage || RNCAsyncStorage`）。交叉核对 `classes_all.txt`（ASC `listclass`，38,253 类）与 `dex_strings.txt`（ASC `liststring`，518,026 条字符串池值）：90 个 JS 引用名中有 **65 个字符串在 DEX 字符串池出现、25 个完全缺席**。

### 自研与核心业务桥映射表（`getName()` 与签名均经 ASC `getclass` 核验）

| JS 调用名（`getName()`） | Java 全类名 | 已核验核心方法签名（省略 `Promise` 为返回回调者） | JS 证据 / 说明 |
| --- | --- | --- | --- |
| `VIPAuthModule` | `com.trainnote.rn.VIPAuthModule` | `void verifyAndGetUserInfo(String openid, String serverBase, String token, Promise)` | `2542.js`；原生 OkHttp 校验会员权益并 RSA 验签 + AES 解密，详见下文 |
| `CountdownOverlayModule` | `com.trainnote.rn.CountdownOverlayModule` | `checkPermission(Promise)`、`openPermissionSettings(Promise)`、`showCountdown(ReadableMap, Promise)`、`hideCountdown(Promise)`、`resetPosition(Promise)` | `4335.js`；Android 悬浮窗休息计时，权限检查调 `Settings.canDrawOverlays` |
| `SharedStorage` | `com.trainnote.rn.SharedStorage` | `void set(String json)` | `5694.js`、`5952.js`；写 SharedPreferences `DATA` 的 `appData` 键并广播刷新 `ChallengeWidget`、`ChallengeMediumWidget` |
| `MessageModule` | `com.trainnote.rn.RNWatchMessageModule` | `sendMessage(String, Promise)` 及 `CheckInstall`、`OPPOSdkInit`、`DataInsertOPPO` 等手表/健康方法 | `2542.js`；`getName()` 返回 `"MessageModule"`，而 JS 事件订阅却写 `NativeModules.RNWatchMessageModule`（同 2542 内同时存在两种写法，调用前需判空） |
| `XJDiagnosticsModule` | `com.trainnote.rn.diagnostics.XJDiagnosticsModule` | `startSession(ReadableMap, Promise)`、`stopSession(Promise)`、`getStatus(Promise)`、`exportSession(Promise)`、`mark(String, ReadableMap, Promise)` | `6412.js`；读取 `/proc` stat 做主线程卡顿与帧率诊断、导出诊断日志 |
| `ZhuoYiTongEnvironment` | `com.trainnote.rn.ZhuoYiTongEnvironmentModule` | `getEnvironment(Promise)`、`isLikelyZhuoYiTong(Promise)`、`isZhuoYiTong(Promise)` | `427.js`；识别卓易通模拟/兼容环境 |
| `MediaPermissionModule` | `com.trainnote.rn.MediaPermissionModule` | `void saveToGallery(String, String, Promise)` | `4973.js` 引用名；内部走 `SaveToGalleryTask`（AsyncTask）保存图片/视频到相册 |
| `BugLog` | `com.trainnote.rn.BugLogModule` | `void BugLogInit()` | 随 `MainApplication` 包列表注册（`BugLogPackage`） |
| 其它自研手表/设备包（已列入 78 包） | `com.trainnote.rn.*`：`GarminModule`、`CorosBleModule`、`OpenCVModule`、`XJVideoCompressionModule`、`GifCompressorModule`、`AirwallexModule`、`ProcessPhoenixModule`、`RNRootViewBackgroundModule`、`RNXJImagePickerModule` | 均继承 `ReactContextBaseJavaModule`（已核 extends） | 对应 `RNOPPORTOSWatchModule`、`RNXiaomiConnectModule`、`RNvivoWatchModule`、`RNHUAWEIWatchModule`、`RNRONGYAOWatchModule`、`XiaomiIslandModule`、`WearOSConnectivityModule` 等同目录类 |

### 第三方与系统常用桥映射（分类归纳）

| 分类 | JS 桥名（Android `getName`） | Android Java 全类名 | 已核验方法签名 / 备注（JS moduleId） |
| --- | --- | --- | --- |
| 存储 | `RNC_AsyncSQLiteDBStorage`（JS 回退链亦查 `RNCAsyncStorage`/`AsyncLocalStorage`/`AsyncSQLiteDBStorage`） | `com.reactnativecommunity.asyncstorage.AsyncStorageModule`（社区版）与 `com.facebook.react.modules.storage.AsyncStorageModule`（RN 旧版 `getName()="AsyncSQLiteDBStorage"`） | 两者 `ReactDatabaseSupplier` 均为 SQLite 库 `RKStorage`、表 `catalystLocalStorage`（模块 `421–426`、`435–438`、`354–355`） |
| 存储/业务库 | `SQLite`（注意：JS 不通过 `NativeModules.SQLite` 直调，而由 `4123.js` 内部 `p.SQLite[t]` 包装） | `org.pgsqlite.SQLitePlugin`（`SQLitePluginPackage` 注册） | `openDatabase`、`executeSql` 等经插件 Action 分发（模块 `4122`、`4123`、`4121`） |
| 网络/文件/媒体下载 | `RNFetchBlob` | `com.RNFetchBlob.RNFetchBlob` | `fetchBlob(ReadableMap, String, String, String, ReadableMap, String, Callback)` 等；`4536.js`、`5003.js` 用于带 `Bearer` 的 gzip 响应 base64 解码下载 |
| 计时/后台任务/振动 | `RNBackgroundTimer` / `RNBackgroundActions` | `com.ocetnik.timer.BackgroundTimerModule` / `com.asterinet.react.bgactions.BackgroundActionsModule` | 前者 `setTimeout(int,double)`、`start(int)`、`stop()`；后者 `start(ReadableMap,Promise)`、`stop(Promise)`、`updateNotification(...)`（Manifest 注册前台服务 `RNBackgroundActionsTask`，`dataSync` 类型） |
| 通知/推送 | `ReactNativePushNotification` | `com.dieam.reactnativepushnotification.modules.RNPushNotification` | `scheduleLocalNotification(ReadableMap)`、`createChannel(ReadableMap,Callback)` 等本地通知方法（可用于训练提醒；纯本地通道调度） |
| TTS / 音效 | `TextToSpeech` / `RNSound` | `net.no_mad.tts.TextToSpeechModule` / `com.zmxv.RNSound.RNSoundModule` | TTS：`speak(String,ReadableMap,Promise)`、`stop`、`setDefaultRate(Float,Boolean,Promise)`、`setDefaultPitch(Float,Promise)`、`setDefaultLanguage`、`engines`、`voices`；Sound：`prepare(String,Double,ReadableMap,Callback)`、`play(Double,Callback)`、`setVolume`、`setCurrentTime`（`0.js` 中组间提示音 `sound/alarm2/alarm3` 与 `g.playDouble` 音量 0.45/1 逻辑） |
| 截图/分享/相册 | `RNViewShot` / `RNCCameraRoll` / `RNAliyunOSS` | `fr.greweb.reactnativeviewshot.RNViewShotModule` / `com.reactnativecommunity.cameraroll.CameraRoll` 所在包 / `com.reactlibrary.RNAliyunOssModule` | `RNViewShotModule`：`captureRef(int,ReadableMap,Promise)`、`captureScreen(ReadableMap,Promise)`、`releaseCapture(String)`；OSS 桥类名已核存在于包列表 |
| 设备/权限/跳转/网络状态 | `RNDeviceInfo` / `RNPermissions` / `RNCNetInfo` / `RNLocalize` / `RNExitApp` / `ProcessPhoenix` / `Orientation` | 分别对应包 `com.learnium.RNDeviceInfo.RNDeviceInfo`、`com.zoontek.rnpermissions`、`com.reactnativecommunity.netinfo`、`com.zoontek.rnlocalize`（`RNLocalize` 供 `417.js` 读取国家/时区）、`com.github.wumke.RNExitApp` 等 | 由 `MainApplication$1.getPackages()` 包名实证注册；用于机型判定、国家/时区选路与重启 App |
| 支付/微信（严禁动态触碰） | `StripeSdk` / `AirwallexModule` / `RCTWeChat` | `com.reactnativestripesdk.StripeSdkModule`（`StripeSdkPackage`）/ `com.trainnote.rn.AirwallexModule` / `com.theweflex.react.WeChatModule` | `WeChatModule.getName()` 实测返回 `"RCTWeChat"`（不是 `"WeChat"`；`MainApplication` 启动时用 `registerApp(appId, "https://api.xunjiapp.cn/")` 注册微信 SDK）；Manifest 含 `wxapi.WXEntryActivity` 与 `WXPayEntryActivity` |

### iOS-only / Android 未实装的 `NativeModules` 名单（实证 + 有限推断）

- 在 DEX 字符串池完全找不到桥名常量的 25 个名称（**【实证】** 字符串缺席；结合无对应 Java 类可判定 Android 未注册这些模块名，个别可能为动态拼接名属小概率 **【推断】**）：
  `AppleHealthKit`、`AsyncLocalStorage`、`COROSBle`、`CorosBleModule`、`DeviceTypeModule`、`PlatformLocalStorage`、`RNAppleAuthModule`、`RNAppleAuthModuleAndroid`、`RNBluetoothHeadsetDetect`、`RNCAsyncStorage`、`RNCPushNotificationIOS`、`RNCameraManager`、`RNCorosBle`、`RNCountDownLiveActivitesModule`、`RNInAppPurchaseModule`、`RNLockTimeWidgetModule`、`RNPathTracker`、`RNSiriShortcuts`、`RNSyanImagePicker`、`RNWatch`、`RNWorkoutSw`、`VideoManager`、`WeChat`、`Widgetkit`、`WorkoutManager`。
- 典型证据：`RNLockTimeWidgetModule` 与 `RNCountDownLiveActivitesModule` 在 `4332.js`、`4333.js`、`5362.js` 出现（iOS 灵动岛/锁屏小组件语义）；`WorkoutManager`/`RNWorkoutSw` 在 `4551.js` 明确被 `if ("ios" === Platform.OS)` 包裹调用；`RNInAppPurchaseModule` 在 `2542.js` 作为 iOS 内购分支变量。
- 易踩坑点：若后续在 Android 上用 Frida hook 这些名字的 Java 类，会全部扑空；Android 计时悬浮窗应找 `CountdownOverlayModule`，而不是 `RNCountDownLiveActivitesModule`。

### `VIPAuthModule` 原生权益校验协议（仅做架构事实测绘，不涉及绕过）

- JS 入口（`2542.js` `initVIP`）：先 `g.openid()`（读 AsyncStorage `____openid_____` 或 `GET /get_userinfo` 取 `openid`），取 `serverBase = g.MAIN_SERVER || "https://api.xunjiapp.cn"` 与 AsyncStorage `token`，调用 `u.verifyAndGetUserInfo(openid, serverBase, token)`。
- 原生实现（`VIPAuthModule` 私有 lambda 体，经 ASC 反编译）：
  - HTTP 客户端：`new OkHttpClient.Builder().build()`（裸默认客户端，无自定义拦截器或证书 pin），后台 `new Thread` 执行。
  - 请求体：`{"checksum": Base64(AES/CBC/PKCS5Padding(nowSecStr, key=SHA256(openid), iv=MD5(openid)))}`（AES-256，密钥 32B、IV 16B）。
  - 请求：`POST <serverBase>/whole_user_info_checks_3`，Header `Content-Type: application/json` 与 `Authorization: Bearer <token>`。
  - 响应校验：外层 `{success, msg, res}`；`res` 含 `en_data`、`sign`、`_userid`。先用类内硬编码 RSA-2048 公钥做 `SHA256withRSA` 验签（兼容 Base64 或 HEX 签名串），再用 `key=SHA256(_userid)`、`iv=MD5(_userid)` 做 AES-CBC 解密得到 JSON。
  - 明文 JSON 字段：`expiry`（毫秒时间戳，与 `System.currentTimeMillis()` 比较）、`vipds`（`>0` 判 `isVIP=true`，`>1000` 判 `isPermanentVIP=true`）、`name`、`avatar`、`id`、`gender`、`email`、`emailpsw`、`is_email_acc`、`isApple`、`bindwechat`、`isAdmin`。返回给 JS 的 Map 含 `success/isVIP/isPermanentVIP/vipDay` 等。
  - 失败分支：`jwt-error` 弹“登录过期”、验签失败弹“数据被篡改”、解密/过期弹“数据异常/过期”，随后原生弹 AlertDialog 并重启 App（`restartApp`）；`mac_code_expired` 单独 reject `MAC_CODE_EXPIRED`。错误码含 `NETWORK_ERROR`（非 2xx）、`SERVER_ERROR`、`INVALID_RESPONSE`。
  - 安全含义 **【推断】**：TLS 抓包即使打通，此接口 body 仍是 AES+RSA 保护的应用层信封；同时响应明文里回传了 `password/emailpsw` 字段，不符合净室最小化原则。

## ② 本地持久化介质与核心 key / 表前缀

### 介质盘点（全部为实证）

| 介质 | 是否使用 | 底层载体 / 类证据 | 主要用途 |
| --- | --- | --- | --- |
| MMKV | **否** | `classes_all.txt` 无 `mmkv` 类；APK `lib/arm64-v8a` 38 个 `.so` 无 `libmmkv.so`；JS 模块无 `react-native-mmkv` 调用 | 无 |
| Room / SQLiteOpenHelper 业务自研 ORM | **Room 否；自研裸 SQL 是** | `classes_all.txt` 含 `androidx/room` 计数为 0；业务用 `org.pgsqlite.SQLitePlugin`（Android 原生 `SQLiteDatabase`） | 训练记录、模板、动作、PR、笔记等核心结构化数据 |
| AsyncStorage | **是（重度）** | 社区 `AsyncStorageModule.getName()="RNC_AsyncSQLiteDBStorage"` 与旧版 `AsyncStorageModule.getName()="AsyncSQLiteDBStorage"` 的 `ReactDatabaseSupplier` 常量均为 `DATABASE_NAME = "RKStorage"`，建表 `CREATE TABLE catalystLocalStorage (key TEXT PRIMARY KEY, value TEXT NOT NULL)`，version 1，默认 `AsyncStorage_db_size` 限额 MB | 鉴权 token、openid、同步游标、偏好设置、计划/模板缓存键、PR 展示缓存 |
| SharedPreferences（业务自写） | **是** | `com.trainnote.rn.SharedStorage.set(String)` 调 `context.getSharedPreferences("DATA", 0)` 写字符串键 `appData`（JSON 合并写入） | Android 桌面小组件（挑战打卡 `ChallengeWidget` / `ChallengeMediumWidget`）跨进程共享展示数据；另有 RN 自带 `DevMenu`/`rn_dev_preferences` 等框架偏好 |
| 文件系统 | **是** | `RNFetchBlob`、Aliyun OSS SDK（`com.alibaba.sdk.android.oss`）、`ImageResizer`、`RNViewShot` | 分享图临时文件、下载 gzip 数据、动作演示/头像图片缓存、诊断日志导出（FileProvider `${applicationId}.provider`） |

### 业务 SQLite 库 `Xunji.db`

- 打开方式（模块 `4121.js`）：`p.default.enablePromise(true)`，`openDatabase("Xunji.db", "1.0", "SQLite Xunji Database", 2e5)`，即设备上 `/data/data/com.trainnote.rn/databases/Xunji.db`（**【推断】** 默认 `dblocation` 为 app 私有 databases 目录）。
- 建表 DDL 共 21 条（`4121.js` 内 `CREATE TABLE IF NOT EXISTS` 全量提取），以及多次运行时 `ALTER TABLE` 迁移：

| 表名 | 关键列（实证 DDL） | 增量 `ALTER TABLE` 与同步字段 |
| --- | --- | --- |
| `localtrains`（核心训练记录） | `id INTEGER PRIMARY KEY`、`openid`、`datestr VARCHAR(16)`、`start`、`end`、`movement TEXT`（动作/组 JSON 数组）、`title`、`templateid INTEGER`、`note` | 后续 ALTER 增加 `watch INTEGER`、`sync_type VARCHAR(32)`（脏标记，`'done'` 为已同步，`queryTrainsFromNotSync` 查 ``sync_type != 'done'``）、`version INTEGER`（默认 1）、`delflag INTEGER DEFAULT 0`（软删除标记） |
| `histindex`（历史索引） | `id`、`datestr`、`key VARCHAR(128)`、`move TEXT` | 训练历史快速索引，存 `move` 摘要 JSON |
| `templates`（个人/系统模板） | `id`、`name`、`movement TEXT`、`rules TEXT`、`belongto`、`color`、`local_order INTEGER`、`version INTEGER` | 与 `SyncTemplate` 的 `version` 映射直接联动；`localid` 在同步层与 `id` 互转 |
| `folders` | `id`、`name`、`uniqueid`、`local_order INTEGER`、`version INTEGER` | 模板分组/文件夹 |
| `movements`（自定义动作） | `id`、`openid`、`unit`、`type`、`name`、`uri`、`url`、`exetype`、`section`、`comment`、`superSetType`、`MuscleData TEXT`、`version` | 支持自定义动作与 `version` |
| `prtables`（PR 记录） | `id`、`type`、`datestr`、`key`、`value`、`issuperset INTEGER`、`setidx INTEGER` | 后加 `issuperset` 列（超级组 PR 区分） |
| `targets` | `id`、`type`、`key` | 目标/指标记录 |
| `notetable`（笔记） | `id`、`belongto`、`title`、`picture`、`version`、`updatetime`、`created_at`、`updated_at`、`content` | 有 `version` 与 `updated_at`，存在时间戳与版本混用 |
| 计划与周计划类（8 张） | `UserTrainingPlan(planKey,data)`、`UniversalPlans(planid,storekey,data)`、`platformPlans(templateid,planid,datestr,dayType,color,workout)`、`platformplanrules(templateid,movekey,planid,rules)`、`platformrelative`、`planversions(planid,version)`、`systemcomments`、`autowarnup`、`stretchmap`、`equipment` | 大量列把整块 JSON 塞进 `data`/`workout`/`rules`/`relative` TEXT 字段 |
| 教练/其它（地图 Out of scope） | `students`、`studenttrains`、`fivefive` | `studenttrains` 含 `localid`/`version` 无关核心，本期净室不纳入 |

- 数据格式细节（实证）：
  - `movement` 为 JSON 序列化字符串，经 `insertTrain_FAST` 等写入 SQLite；同步下行时模块 `5484.js` 的 `O()` 函数将压缩键展开后入库。
  - 训练顶层压缩映射：`lid`→`localid`（入库为行 `id`）、`tit`→`title`、`ds`→`datestr`、`st`→`start`、`ed`→`end`、`v`→`version`、`nt`→`note`、`tid`→`templateid`（转成 `templateid`，删除 `tid`）。
  - 动作/组压缩映射：动作级 `ss`→`singleSide`、`dv`→`doneVolume`、`lb`→`label`、`tlm`→`timerLabelmap`、`tm`→`timermap`；组级 `un`→`unit`、`rs`→`reps`、`w`→`weight`、`dn`（`1`）→`done`（布尔）、`u_r`→`user_rep`、`u_w`→`user_weight`、`tl`→`timeLabel`、`t`→`time`、`b_u`→`barUnit`、`b_w`→`barWeight`、`l_w`→`left_weight`（非空才写）。
- SQL 工程观察（实证）：`4121.js` 大量 DAO 方法直接字符串拼接 SQL（如 ``UPDATE localtrains SET `delflag` = 1,`sync_type`='done' where id="+t+";``），而非全部使用参数化占位符；同时存在 JSON blob 大列与关系列混用，跨表一致性无 Room 事务保护。

### AsyncStorage 核心 key 与前缀（实证 key 字面量与上下文）

| Key / 前缀 | 读写位置或值形态（脱敏示意） | 用途 |
| --- | --- | --- |
| `token` / `fake_token` | 字符串（`"<JWT_REDACTED>"`）；启动 `getItem("token")` 赋给 `g.token` | 登录凭证与兼容备用凭证；`jwt-error` 时二者均被 `removeItem` |
| `isQrcodeLogin_v2` | `"true"` 或值串 | 扫码登录标记；`g.removeScanCode()` 用它判断并调 `/scan_code_logout` 后删除 |
| `____openid_____` / `XUNJI_OPENID` | 用户 openid 字符串 | 用户标识缓存（`g.openid()` 内存缓存 `j` 失效时读取） |
| `last_sync_version` | `String(Number(t))`，模块 `5484.js` | 新版 `train_sync` 增量拉取游标（对应本地 `_` 参数 `lastSyncVersion`） |
| `isPermanent` | `"true"`（当 `vipDay > 5000` 时 `setItem("isPermanent","true")`） | JS 层永久会员本地布尔缓存（与原生 `isPermanentVIP` 的 `vipds>1000` 阈值并存，口径不完全一致） |
| `@network_mode_preference` | `"auto"` / `"mainland"` / `"overseas"`（缺省 `"mainland"`） | 网络节点模式持久化（`417.js`） |
| `@template_sync_timestamp` | 毫秒时间戳字符串 | 模板同步节流（120 秒内禁止重复手动同步，`5610.js`） |
| `PRTracker_cache` | `JSON.stringify(observer)` | PR 跟踪页观测数据缓存（本地 JSON 缓存） |
| `nickname` / `avatar` | 字符串 | 启动加载到 `g.name` / `g.avatar` 的展示缓存 |
| `MOVEMENT_KEY`、`WeightIncreasement_KEY`、`DeadliftIncreasement_KEY`、`ExtraMoveKey_` | 自定义动作/递增设置 JSON | 动作与计划设置缓存前缀 |
| `universal_plan_<id>`（由 `"universal_plan_"+n` 拼接） | 含 `seq`（含 `dayType === "train"`）的计划 JSON | 周期计划进度本地缓存（`0.js` `CheckIsFinishedCurrentCircle`） |
| `PlanAndTemplate_default`、`NewHistAndData_default`、`AssembleTrainIndexing` | 配置/索引 JSON | 模板与首页历史索引开关与缓存 |
| `widget_small_challenge_id`、`widget_medium_challenge_ids`、`CHALLENGE_LAST_SYNC`、`CHALLENGE_DATA` | 字符串/JSON | 小组件与挑战赛同步状态键 |
| `bodydata_start` / `bodydata_end` / `bodydata_<cacheTime>` | `YYYY-MM-DD` 日期串或显示开关 | 身体数据查询区间 UI 缓存（非身体数据主库） |
| 计划特定前缀 | `Candito_*`、`fivefive_*`、`55_*`、`HIIT_*`、`Dumbbell_*` | 预制计划/5x5/HIIT/哑铃训练的本地状态与配置 |
| 训练草稿 | 未发现字面 `draft*` 业务 key（bundle 搜到的 `Draft*` 均为图标库命名） | **【推断】** 进行中未结束训练主要靠 `localtrains` 行（`end`/`timerState` 及 `movement` 内 `done` 组标记）与内存 Redux/State 维护，而非独立 draft KV 键；若需精确草稿恢复字段，后续可单独立项核对训练页 reducer |

## ③ 云同步 API、鉴权头、冲突合并、TLS/网络安全配置与 TMX

### API 域名与 `networkNode` 节点切换（实证）

- 模块 `417.js`（大小 2,582B）完整实现节点配置：
  - 常量：`c="https://api.xunjiapp.cn"`（国内主站）、`p="https://global.xunjiglobal.top"`（海外主站）、`l="http://eatings.xunjiapp.cn"`（国内饮食，**HTTP 明文**）、`f="https://global.xunjiglobal.top/eatings"`（海外饮食，HTTPS）。
  - `NETWORK_MODES = {AUTO:"auto", MAINLAND:"mainland", OVERSEAS:"overseas"}`；`getNetworkMode()` 读 AsyncStorage `@network_mode_preference`，异常或未设置默认 `mainland`。
  - 选路函数 `b()`：`OVERSEAS`→海外；`MAINLAND`→国内；`AUTO`→用 `RNLocalize.getCountry()` 与 `getTimeZone()` 判断，`country !== "CN"` 或时区不在 `["Asia/Shanghai","Asia/Beijing","Asia/Chongqing","Asia/Harbin","Asia/Urumqi","Asia/Kashgar"]` 列表内则判为海外。
  - `initializeServerConfig()` 写入导出 `Smart_URL` 与 `Smart_Food_URL`；App 初始化 `initServerConfig`（bundle 偏移约 `754196`）赋全局 `g.URL_XUNJI = getSmartURL()`、`g.URL_XUNJI_FOOD = getSmartFoodURL()`。
- 设置页链路：设置页组件调用 `o.naviTo("NetworkSetting")`，标题取语言包 `networkNode`（“网络节点 / 切换训记服务器节点”），路由注册 `name:"NetworkSetting"` 指向节点切换 Screen。
- **训练专用域名不随 Smart_URL 切换（实证）**：`https://trains.xunjiapp.cn` 在以下位置硬编码拼接路径：`0.js` 的 `g.POST_Train` 与顶部辅助函数、模块 `5454.js`（供 `5484.js` `/train_sync/pull`、`/train_sync/upsert_batch` 使用，带 `Accept-Encoding: gzip`）、模块 `5484.js` 自带 `Train_POST`（12–60s 超时 `Promise.race`）。另外模块 `2542.js` 的 VIP 原生校验 `serverBase` 取的是 `g.MAIN_SERVER || "https://api.xunjiapp.cn"`（bundle 未搜到 `g.MAIN_SERVER=` 字面赋值，**【推断】** 默认为 `undefined` 从而回退主站域名）。
- 其它域名（实证字面量）：图片/CDN `g.CDN_BASE="https://tupian.xunjiapp.cn"`、旧图 OSS `https://trainnote.oss-cn-shanghai.aliyuncs.com`、图片 CDN `https://tupian.gxzckj.com`、食物/外链 `s.boohee.cn`、华为健康云 `https://health-api.cloud.huawei.com/healthkit/v2/...`（独立华为 `Authorization: Bearer` 健康 token，与训记 token 不同）。

### 请求库、Header 构造与鉴权生命周期（实证）

- 主请求库是 **`fetch`** 封装在模块 `0.js` 的全局函数，**未见 axios 实例或 axios 请求拦截器作为主链路**（未见 `axios.create` 匹配；只有原生 `fetch` 与 `RNFetchBlob`）：
  - `g.POST(path, body, timeoutSec=15, cb, log)`：`fetch(g.URL_XUNJI + path, {method:"POST", headers:{"Content-Type":"application/json", Authorization:"Bearer "+g.token}, body: JSON.stringify(body)})`（部分包装再加 `"Accept-Encoding":"gzip"` 或超时 `Promise.race`）。
  - `g.POST_GZIP`（名字带 GZIP 但**请求体并未 gzip 压缩**，仍明文 `JSON.stringify`，只是 Header 带 `Accept-Encoding: gzip` 协商响应压缩）。
  - `g.GET` / `g.Food_GET` / `g.Food_POST`：同样 `Authorization: Bearer <token>` 打到 `g.URL_XUNJI` 或 `g.URL_XUNJI_FOOD`。
  - 训练同步 `5454.js` 与 `5484.js`：`fetch("https://trains.xunjiapp.cn" + path, {method:"POST", headers:{"Content-Type":"application/json" (,"Accept-Encoding":"gzip"), Authorization:"Bearer "+g.token}, body: JSON.stringify(body)})`。
  - 无统一 `OkHttp` 拦截器注入鉴权头（JS 层手工拼 header），也没有 HMAC/时间戳签名头；签名与加密只出现在 `VIPAuthModule` 的 `/whole_user_info_checks_3` 私有协议里。
  - OpenAPI 文档字符串（模块 `6660.js`）说明对外 LLM API 还支持 `x-api-key` 或 `x-agent-key`（`/api_trains_for_llm_v2`、`/api_upsert_trains_for_llm_v2`、`/open_agent/food/search_gzip`），属于开放 API 兼容头，不是 App 内训练同步的主鉴权形式。
- 响应信封与 JWT 失效处理：JSON 形如 `{success: boolean, msg: string, res: ...}`。当 `success` 为 false 且 `msg === "jwt-error"`（或 `g.POST` 中的 `"mac_code_expired"`）时：`O()` 弹窗提示“登录信息发生变化，请重新登录”→ `g.removeScanCode()`（如扫码登录则先 `POST /scan_code_logout` 并删 `isQrcodeLogin_v2`）→ 删 AsyncStorage `token`、`fake_token` → `RNRestart.Restart()` 重启 App。即失效策略是“清会话+重启重登”，并非透明 refresh-token 重试。

### 训练数据同步/合并接口路径与冲突字段（实证）

新版游标同步完整实现于 **模块 `5484.js`**（导出 `TrainDataSync`、`getLastSyncVersion`、`setLastSyncVersion`、`updateLastSyncVersion`），请求由模块 `5454.js` 发出：

1. 并发互斥：模块级布尔 `k` 防止重入；重入时返回 `{success:false, skipped:true, error:"train_sync_in_progress"}`（或抛 `train_sync_in_progress`）。
2. 下行拉取：`POST https://trains.xunjiapp.cn/train_sync/pull`，请求 JSON `{lastSyncVersion: <number>}`（来自 AsyncStorage `last_sync_version`）。
   - 返回 `res` 字段：`currentSyncVersion`（数值/可转数值游标，非法则中止返回 `invalid_sync_version`）、`allTrains`（变更训练数组，压缩键传输）、`deltrains`（服务端删除的训练 id 数组）。
3. 本地合并规则（精确证据）：
   - `lastSyncVersion === 0`（首次全量）：对 `O(allTrains)` 逐项调 `insertTrain_FAST({...t, id:t.localid, sync_type:"done"})` 直接插入。
   - `lastSyncVersion !== 0`（增量）：调 `upsertTrainWithVersion({...t, id:t.localid, sync_type:"done"})`。该 DAO 方法逻辑：本地按 `id` 查无记录则 `insertTrain_FAST`；有记录则 **仅当远端 `Number(version) > Number(本地.version)` 时** 调 `updateTrainWithVersion` 覆盖（默认 `version=1`）。
   - 因此冲突决胜字段是**单调递增整数 `version`**，**不使用 `updatedAt` 比较**（`localtrains` 表甚至没有 `updated_at` 列）；相等版本不做合并直接丢弃。
4. 服务端删除处理：`V.deltrains` 中每个 id 调 `deleteTrainWithDone(t)` 执行 `UPDATE localtrains SET delflag = 1, sync_type='done' where id=<id>`（本地软删除且不再标脏）。
5. 推进拉取游标：`setLastSyncVersion(V.currentSyncVersion)` 把 `last_sync_version` 写入 AsyncStorage，**在本地批量上行之前已先保存拉取游标**。
6. 上行脏数据：`queryTrainsFromNotSync()` 查 ``select * from localtrains where `sync_type` != 'done';``，按 **每批 10 条**（`H=10`）切片调用 `POST https://trains.xunjiapp.cn/train_sync/upsert_batch`，body `{trains: <slice>}`。
   - 返回 `K.success` 为真时，对批内每行调 `updateTrainOnlySyncStatus({id, status:"done"})` 标已同步，并 `setLastSyncVersion(K.currentSyncVersion)` 更新游标；某批失败则置 `success=false`、`error=K.msg || "train_upload_failed"` 并中止后续批次。
   - 结束后汇总 `{success, uploadedCount, downloadedCount, deletedCount}`，通过事件总线 emit `HUAWEI_Service_connected` 刷新 UI。
7. 相关辅助接口（均为静态提取，未访问）：
   - 旧格式转换工具：`GET https://trains.xunjiapp.cn/train_sync/convert_old/metal_gear2/<数字id>`（模块 `6097.js`、`6608.js` 内部测试/转换页；这两个调用点**未带 `Authorization` 头**，仅作静态观察）。
   - 旧版/备用训练同步（模块 `5748.js`）：`g.POST_GZIP` 调 `/check_train_version_GZIP`（失败回退 `/check_train_version`）拿远端版本表，与本地 `queryTrainVersionAndId()` 比对后，差集分批（**每批 3 条、批间 sleep 500ms**）`g.POST("/sync_train_with_version_v2", {list: batch})` 上传到 `g.URL_XUNJI`；另有 `POST /local_delLocalTrain_v2`（`4121.js` 删除时通知旧接口）。
   - 模板 diff 同步（模块 `5611.js` `SyncTemplate`）：取本地 `templates` 的 `id`/`localid -> version` 映射（`queryTemplatesVersionAndId()`），`g.POST_GZIP("/TemplateV3CompareLocalAndNet", {version: map})`；服务端返回与本地 map 经 `CompareTwoObject` 计算出差集 5 类键：`addLocalMap`（本地有服务端无→需上传）、`addNetworkMap`（服务端有本地无→`POST /fetch_template_v3_with_localid {localids}` 拉取并 `insertTemplateWithVersion` 落库）、`updateNetworkMap`、`delLocalMap`（本地 `delTemplate` 删除）、`updateLocalMap`；上传相关函数走 `POST /convertLocalToV3 {list, folders}` 与删除 `POST /del_template_v3_batch {ids}`（folder 不存在时把 `version` 置 `-1` 触发远端清理语义）。
   - 其它字面接口计数：`/log_bodydata`（8）、`/log_bodydata_batch`（2）、`/del_bodydata`、`/challenge_syncs`、`/local_parts_sync`、`/local_schedule_sync`、`/syncNoteBefore` 等（仅统计字符串字面量出现次数，具体调用链路未逐一展开）。
   - 防误读说明：bundle 中出现的 `/train/session/open`、`/train/session/patch`、`/train/session/rest-start`、`/train/session/finish` 等路径属于 **Wear OS 手表消息通道**（模块 `5340.js` 调 `sendMessageToWearApp("/train/session/open", ...)` 经 Google Wearable `MessageClient` 发送给 `com.trainnote.rn` 手表端），**不是云端 HTTP 接口**。

### `network_security_config`、证书 pinning 与 `libconscrypt_jni.so`（实证 + AOSP 规则推断）

- Manifest（ASC `getmanifest` 与 `aapt2 dump resources` 实证）：
  - `<application android:name="com.trainnote.rn.MainApplication" android:allowBackup="true" android:extractNativeLibs="false" android:usesCleartextTraffic="true" ...>`，`android:targetSdkVersion="34"`、`android:minSdkVersion="26"`。
  - **没有 `android:networkSecurityConfig` 属性**；资源表 `type xml`（id 14）共 14 项：`challenge_widget_info`、`challenge_widget_medium_info`、`file_provider_paths`、`file_system_provider_paths`、`image_share_filepaths`、`new_app_widget_info`、`provider_paths`、`ps_file_paths`、`rn_dev_preferences`、`standalone_badge`（及 4 个 badge 衍生项），**没有任何 `network_security_config` 资源**（`res/xx.xml` 文件名虽被资源混淆压缩，但资源名表已证明不存在该资源类型项）。
  - `android:debuggable` 未设置（release 包默认 false）。
- 默认安全策略（基于 AOSP Network Security Config 规则的 **【推断】**）：targetSdk 34 且无自定义 NSC 时，默认 `base-config` 信任系统 CA、**不信任用户手动安装的 CA**，但 `usesCleartextTraffic="true"` 覆盖默认使全局允许明文流量（因此 `http://eatings.xunjiapp.cn` 可直连）。
- 证书 pinning 检查（实证）：
  - DEX 有 `okhttp3/CertificatePinner` 类，但 ASC `findrefs string "sha256/"` 与 `"sha1/"` 全部命中都仅落在 `okhttp3/CertificatePinner` 自身（`pin()` 构造校验和报错文案），**没有任何业务类或配置引用 pin 哈希字符串**，也无 XML `pin-set`。结论：**未发现应用层 OkHttp 证书固定（Certificate Pinning）**。
  - `lib/arm64-v8a/libconscrypt_jni.so` 打包在 APK 内，加载代码位于 `org.conscrypt.NativeCryptoJni.init`（`findrefs` 命中），说明应用打包了 Conscrypt Android TLS Provider 依赖；Frida 冒烟证实它已在运行进程中加载。它使用系统/Provider 默认信任锚，**不是自定义 pinning，也不会因此信任用户 CA**。
  - 抓包影响总结：直接把代理 CA 证书安装到 Android“用户凭据”在 targetSdk 34 下不会被 `fetch`/OkHttp 信任；需把 CA 写入系统证书目录（userdebug 模拟器可 `adb root` 后 remount 或用 tmpfs 覆盖 `/system/etc/security/cacerts`）或在原生 SSL 校验层做受控绕过。打通 TLS 后 JS `train_sync` JSON 可读，而 `VIPAuthModule` 的 `en_data` 因应用层 AES/RSA 仍是密文。

### TMX 真身（ThreatMetrix，非腾讯天御）与初始化位置（实证）

- 腾讯 SDK 核查：`com.tencent` 前缀类只有 `com.tencent.mm.opensdk`（微信 OpenSDK，93 类）与 `com.tencent.bugly.*`（Bugly 崩溃上报，`libBugly_Native.so`），**未发现腾讯天御（T-Sec / tsec / tms 风控）SDK 类**。
- `TMX` 属于 **LexisNexis ThreatMetrix（威胁矩阵设备指纹）**：DEX 有 `com.lexisnexisrisk.threatmetrix.*` 共 272 个类（混淆类名如 `hhppphp`、`TMXProfiling`、`TMXConfig`、`TMXProfilingConnections`），APK 带 `lib/arm64-v8a/libTMXProfiling-7.0-59-jni.so`，字符串池含默认后端主机 `h-sdk.online-metrix.net`。
- 初始化位置与时机（`com.airwallex.android.threedsecurity.AirwallexSecurityConnector` 反编译实证）：
  - 入口方法 `public void retrieveSecurityToken(String paymentIntentId, android.content.Context context, com.airwallex.android.core.SecurityTokenListener listener)`（日志 TAG `"TrustDefender"`）。
  - 配置：`new TMXProfilingConnections().setConnectionTimeout(20, TimeUnit.SECONDS).setRetryTimes(3)`；`new TMXConfig().setOrgId(BuildConfigHelper.getDeviceFingerprintOrgId()).setContext(applicationContext).setProfilingConnections(...)`；然后 `TMXProfiling.getInstance().init(config)`。
  - 采样：`doProfile` 生成 sessionId = `"airwallex_cybs" + paymentIntentId + System.currentTimeMillis()`，调 `TMXProfiling.getInstance().profile(TMXProfilingOptions().setSessionID(sessionId), callback)` 并把 sessionId 作为 security token 回调给 Airwallex。
  - 触发链路：由 `AirwallexPackage` 注册的 `AirwallexModule`（支付 SDK）在 Airwallex 支付意图/3DS 安全令牌获取阶段调用。**不在 `MainApplication.onCreate` 启动**。
- 对抓包与动态分析的影响：
  - 【实证】本次启动态 Frida 冒烟中，已加载 native 模块列表**不包含** `libTMXProfiling-7.0-59-jni.so`（仅见 `libconscrypt_jni.so` 等），与“支付流程外不常驻加载”的静态判断一致。
  - 【推断】正常训练同步/本地功能分析不会触发 ThreatMetrix 采样；但若有人做全局 Java/Native 插桩或进入支付链路做抓包，ThreatMetrix native 探针具备采集 Root/Hook/代理环境特征的能力（ThreatMetrix 通用风控特性，未在本 App 内逐条逆向验证），且 `libBugly_Native.so` 可能捕获插桩导致的 native crash。应严格避开支付与 3DS 流程。

## ④ Frida 17.32.3 客户端↔服务端冒烟实测结果与安全 hook 注意事项

### 环境准备经验（实证）

- 本机无全局 Python `frida`，按要求用 `uv run --with "frida==17.32.3"` 隔离运行。
- 默认 PyPI 走 Clash 代理拉取 46.73 MiB 的 `frida` wheel 极慢（约 2.5 分钟仅下载 ~1.4 MB）；改用清华镜像并临时去掉代理环境变量后 **9 秒完成安装**（`frida==17.32.3` 客户端导入打印版本 `17.32.3` 成功）。推荐命令前缀：
  `UV_HTTP_TIMEOUT=60 UV_INDEX_URL=https://pypi.tuna.tsinghua.edu.cn/simple uv run --with "frida==17.32.3" python frida_smoke.py`（本机 wheel 入 uv 缓存后重跑同样秒开）。

### 冒烟执行结果（实证，单次短时 attach，只读无 hook）

- 可复用脚本：
  - 原始位置：`/Users/jwj/dev/Work Buddy/逆向大法/work/xunji/native-storage-sync/frida_smoke.py`
  - 随报告脱敏精简版：`docs/research/xunji-native-storage-sync.frida_smoke.py`
- 脚本行为：先 `mkdir /tmp/xunji-frida.lock`（占用则每 0.5s 重试，最多等 30s，超时放弃本轮不硬闯）；`device.attach(pid 5137)` 后仅注入一段纯只读 JS（`Process.enumerateModules()` 计数与过滤库名、`Java.available` 探测，无 `Interceptor.attach`、无内存写、无 token/数据库读取），取结果后立即 `unload` + `session.detach()`，外层 `finally` 执行 `os.rmdir` 释放锁目录。
- 实测输出摘要（原 JSON 已存本机 `frida_smoke_output.json`）：

```json
{
  "lock_acquired": true,
  "ok": true,
  "device": { "id": "emulator-5554", "name": "Android Emulator 5554", "type": "usb" },
  "targetPid": 5137,
  "probe": {
    "arch": "arm64",
    "platform": "linux",
    "pointerSize": 8,
    "moduleCount": 331,
    "interestingNativeModules": [
      "libsqlite.so", "libjscexecutor.so", "libreactnativejni.so",
      "libjsc.so", "libconscrypt_jni.so", "libreactnativeblob.so"
    ],
    "javaAvailable": false,
    "matchedLoadedClasses": {}
  },
  "fridaVersion": "17.32.3",
  "detached": true,
  "lockReleased": true
}
```

- 退出后外部核验（`adb` + `test -d`）：
  - `test -d /tmp/xunji-frida.lock` → `LOCK_FREE`（锁已释放）。
  - `adb -s emulator-5554 shell pidof com.trainnote.rn` → `5137`（App 未重启、未崩溃、未退出）。
- 实测事实的两个额外结论：
  - Android 运行时是 **JavaScriptCore**（`libjsc.so` + `libjscexecutor.so` 已加载，Hermes 的 `.so` 未出现在加载列表），与 bundle 为未编译 Hermes 字节码的明文 Metro JS 包一致。
  - `libsqlite.so` 与 `libconscrypt_jni.so` 均已常驻加载；`libTMXProfiling-7.0-59-jni.so` 与 `libmmkv`（APK 也未打包）未加载。
  - **`Java.available === false`**（同一 attach 会话内测得）：因此本次未在进程内跑 `Java.enumerateLoadedClassesSync()`（`packageName` 字段因跳过 Java 分支而为缺省，目标包名通过 pidof 与 attach 对象确认）。后续若需要 Java 方法 hook，须先解决 Java bridge 就绪问题。

### 后续安全 hook 与动态观测注意事项

1. **Frida Java bridge 前置排障**：本次 Frida 17.32.3 在 Android 13 API 33 userdebug 模拟器 attach 已运行进程时 `Java.available` 为 `false`。【推断】可能原因包括 Frida 17 Java bridge 在该会话初始化未完成/加载异常或与当前模拟器 ART 组合兼容问题；在未复测 `Java.available === true` 前，不要假定 `Java.use("...")` 可用，也不要为了“让它可用”反复 attach/detach。建议后续只读基线增加一项短探测（`Java.available` + `Process.getModuleByName`），若持续 false 优先考虑 Frida 服务端/客户端组合诊断或改用 Native 层（`libart` / syscall 只读观测）与静态分析路线。
2. **严守互斥锁与单次 attach**：任何 Frida 脚本都必须 `mkdir /tmp/xunji-frida.lock`（带超时放弃分支），并在 `try/finally` 中同时 `detach()` 与 `rmdir`。不要并发 attach，不要 `kill` 或 `spawn` 挂起主进程（App 持有 `token` 内存态与 SQLite 连接，强杀或打断训练页可能造成未落盘状态）。
3. **绝对禁碰的业务面**：严禁 hook `VIPAuthModule.verifyAndGetUserInfo` 及其内部 RSA/AES/OkHttp 调用、严禁 hook `AirwallexModule`/Stripe/微信支付/`AirwallexSecurityConnector`（TMX 会采样环境），严禁 hook 发单/购买/登录接口。修改 `VIPAuthModule` 返回值既违反地图红线，也会破坏其原生重启保护逻辑。
4. **避免触发服务端副作用**：训练同步接口是真实写云端数据的（`/train_sync/upsert_batch` 等），**禁止 replay、禁止重放构造请求、禁止主动调用线上同步或退出登录接口**（`jwt-error` 会触发 App 清 token 重启，影响用户会话）。观测请求优先用被动只读日志/既有本地 SQLite 只读快照，不主动触发业务函数。
5. **性能与崩溃防护**：不要在 JS 线程或主线程 hook 内做同步网络、大段 JSON.stringify 全量 `localtrains` 或 `send()` 大批量 blob（容易卡帧甚至触发 ANR/Bugly native 崩溃上报）；只回传计数、键名、长度等元数据，业务数据与用户 token 一律脱敏。

## 对韧核健身（Room + Retrofit/OkHttp + 服务端 Entitlement 权威）的净室对照启示

以下仅提取协议与架构经验，不复制训记代码、SQL 字符串或素材，术语对齐 `GLOSSARY.md` 与地图 ADR：

1. **用 Room 规范化表结构替代“SQLite 大 JSON 列 + 字符串拼 SQL”**：
   - 训记的 `localtrains` 把整套动作/组塞进 `movement TEXT` JSON，组级压缩字段在同步时才展开（`rs`→`reps`、`w`→`weight`、`dn`→`done`），且手写 SQL 多处拼接 `id`。
   - 韧核建议 Room 关系型实体：`WorkoutSessionEntity`（会话 `id`、`dateStr`、`startedAt`、`endedAt`、`note`）、`ExerciseLogEntity`（动作、`exerciseKey`、`orderIndex`）、`SetLogEntity`（`setIndex`、`weight`、`reps`、`done`、`setType`（正式/热身/递减）、`rpe`、`comment`），配合 `@Transaction` 聚合读写与显式 Room Migration。既避免同步时做两轮有损键名压缩/展开，也支撑组类型与 RPE 净室需求。
   - 草稿/进行中训练用 Room 状态字段（如 `sessionStatus = ACTIVE | FINISHED`）持久化而非独立 KV；桌面小组件数据可学习其“单源派生 JSON 快照给小组件”的思路，但在 Android 原生用 Glance/RemoteViews 直接读 Room/DataStore 快照，避免 SharedPreferences JSON 手工合并。
2. **同步协议：借鉴“游标拉取 + 脏队列上行 + 软删 tombstone”，改掉其缺陷**：
   - 可借鉴：先按 `lastSyncVersion` 增量拉变更集与删除集合（`allTrains` / `deltrains` 对应 `upsertedSessions` / `deletedSessionIds` tombstone），落地后分批推本地 dirty 队列（对应 `sync_type != 'done'`），成功后把行标记为 clean 并保存新游标。
   - 必须改进的缺陷（实证对照）：
     - 训记客户端只凭 `Number(远端.version) > Number(本地.version)` 做 LWW（相等即丢弃），容易在多设备同版本自增碰撞时丢更新；韧核应以**服务端单调 `syncVersion` / `serverRevision`** 为拉取游标与冲突基准，客户端只上报基于 `baseRevision` 的变更或 `clientMutationId` 幂等键（其开放 API 文档中已有 `client_request_id` 幂等概念可借鉴）。
     - 训记在本地脏数据上传前就先持久化 `last_sync_version`，且多批上行逐批推进游标、部分失败即中断，存在“拉游标已前进但本地合并/上传中途异常”的边界复杂度；韧核应在 Room `@Transaction` 内原子落库变更+更新 sync metadata，上行采用 WorkManager 受限网络重试与指数退避，不阻塞训练前台交互。
     - 冲突字段统一用 `deletedAt`（或 `isDeleted` tombstone）+ `updatedAt`（仅作辅助展示，不作唯一并发裁决）+ 服务端版本号，不用 `delflag` 与 `sync_type` 两个容易组合出矛盾状态的列混表。
3. **网络层：Retrofit/OkHttp + 显式拦截器，不做全局可变 `g.URL_XUNJI` 拼字符串**：
   - 用 Retrofit 接口声明同步端点，OkHttp `Interceptor` 统一注入 `Authorization: Bearer <token>` 与请求 ID，避免各业务模块手写 `Bearer ` 拼接。
   - Token 失效（对应其 `jwt-error`）映射为 HTTP 401 或明确错误码，通过 `AuthSessionRepository` 发出一次性登出事件并清理 DataStore/EncryptedSharedPreferences 中的凭证；不要在网络工具函数里直接弹窗 + `Restart` 整个 App（打断正在进行的跟练/计时，违反“跟练中途不打断”红线）。
   - 若未来有多地域节点需求，用 Hilt 管理的动态 BaseUrl 工厂（单一不可变配置持有者）替代散落的 `api.xunjiapp.cn` / `trains.xunjiapp.cn` 双轨硬编码；不要在默认配置中开启 `usesCleartextTraffic="true"` 或配置明文 `http://` 域名。
   - 证书安全：若后端支持证书轮换可靠运营，可在 OkHttp `CertificatePinner` 配置**主 pin + 备份 pin** 并预留轮换期；否则坚持系统 CA 并拒绝用户 CA（生产默认即如此），不依赖“无 pinning + 用户可装 CA”的脆弱平衡。
4. **权益（Entitlement）：服务端权威 + 短期离线凭证，拒绝本地明文布尔缓存**：
   - 训记同时存在 JS 层 AsyncStorage `isPermanent`（`vipDay>5000` 写入）与原生层 `vipds>1000` 两套阈值，还在权益响应 JSON 里回传密码字段，且用硬编码 RSA/AES 在客户端自检、失败强制重启 App。
   - 韧核严格遵循服务端 `Entitlement` 权威：服务端返回标准签名的 Entitlement 声明（`plan`、`expiresAt`、`features`、`tokenExp`），本地只缓存带服务端签名的最小字段与 `exp`，用 `EncryptedSharedPreferences` 或 Room/DataStore 加密存储保护静态隐私，绝不存密码字段、不做客户端阈值自判永久会员。离线宽限（grace period）内跟练可用，到期仅在**下一次动作开始前**检查付费墙，跟练途中绝不弹窗或重启。
5. **跟练计时/悬浮窗/TTS 原生设计对照**：
   - 悬浮窗 `CountdownOverlayModule` 参数表清晰（`seconds`、`totalSeconds`、`title`、`subtitle`、`style`、`renderMode`、`autoHideOnFinish` 及 JS 层 `4335.js` 的 `phase`、`phaseLabel`、`cardioRemainingSeconds`、`restRemainingSeconds` 等），说明训记把组间有氧/休息阶段做成可配置浮层；权限走 `Settings.canDrawOverlays` 并拒绝则静默回退（`v("checkPermission", false)` 兜底默认 false）。
   - 韧核净室自研建议：核心计时状态机放在 Kotlin 纯逻辑层（用 `SystemClock.elapsedRealtime()` 单调时钟计算剩余时间，避免息屏 `currentTimeMillis` 漂移），前台服务（`foregroundServiceType` 按实际场景声明）保活；悬浮窗作为可选增强（未授权 `SYSTEM_ALERT_WINDOW` 时降级为高优先级通知/通知栏计时），TTS 封装为独立接口并支持引擎/语速/音高配置与停止幂等。所有计时与悬浮窗性能用启动耗时与 Macrobenchmark 帧指标验证（贴合地图“性能最大化”原则）。

---

附：本地原始中间产物目录 `/Users/jwj/dev/Work Buddy/逆向大法/work/xunji/native-storage-sync/`（`AndroidManifest.xml`、`resources_dump.txt`、`classes_all.txt`、`dex_strings.txt`、`classes_trainnote.txt`、`react_modules_extends.txt`、`decompiled/*.java`、`frida_smoke.py`、`frida_smoke_output.json`），均只保留本机不上传 GitHub。
