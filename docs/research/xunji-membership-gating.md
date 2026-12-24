# 训记会员档位（免费 / VIP / PRO / 永久会员）门控规则与权益状态流

- 研究对象：`com.trainnote.rn` v7.0.336（versionCode 1036），APK `/Users/jwj/Downloads/训记.apk`（只读）。
- 研究方式：仅做本地静态只读分析（切分后的 Metro JS 模块 6739 个、`zh-CN.json` 语言包、ASC 反编译 Java 类名与方法逻辑）。未 hook、未下单、未改包、未绕过会员。
- 标注约定：**【实证】** = 在 JS 模块或 Java 类中有直接代码/常量证据；**【推断】** = 基于多处证据的合理推论。文中 `m<ID>` 指本地切分模块 `<ID>.js`（原始产物存于本机 `work/xunji/modules/`，不上传 GitHub）。
- 目标对照系：韧核健身 `Free / Pro / Max`（¥0 / ¥25 月卡 / ¥49 月卡，单次购买固定时长、不自动续费，服务端 `Entitlement{tier, valid_until}` 权威，跟练中途不弹窗打断）。

---

## 1. 核心结论（TL;DR）

1. **「VIP」与「PRO」在训记客户端代码里基本是同一档权益**（`isVIP` 为真即解锁），不是高低两档：UI 语言包把付费会员称为「训记PRO」（`userpadPro`），而挑战、提示框等旧文案仍写「VIP」（`xunji_vip`）。真正的代码级分层是 **`isVIP`（普通/时长会员） vs `isPermanentVIP`（永久会员）**，外加一个独立的 `isAdmin`（内部管理员）。
2. **永久会员靠「剩余天数数值区间」而非独立枚举字段区分**：原生校验模块解密出 `vipds` 后判定 `isVIP = vipds > 0`、`isPermanentVIP = vipds > 1000`（`com.trainnote.rn.VIPAuthModule`）。此外 JS 侧用 AsyncStorage 键 `isPermanent` 做离线永久会员缓存（阈值 `vipDay > 5000`，与原生 `>1000` 不一致）。
3. **永久会员多出的硬核权益**（协议与服务端双重实证）：① 额外包含《训记增肌计划设计指南》全部章节及「一键复制计划」；② 部分离线场景（如手表「在表练」无网启动、本地永久标记兜底）可用；服务期制 PRO 到期即回落免费。
4. **免费用户核心限制是「量额 + 增值工具 + 统计/详情/计划深度」**：基础训练记录、杠铃片计算、组间计时、动作列表与基础图表入口不被锁死；锁住的是备忘录 >50 条、同时进行挑战 >1 个（VIP 10 个）、自建训练计划 >1 套、好友 >8 人（会员上限 50 人）、超 7 天的健康数据手动同步与自动同步、临时超级组、多数内置智能计划及其动作组次/推荐重量详情、动作学习页深度内容、统计图表明细/部位容量、分享图高级样式、悬浮球倒计时皮肤、手表「在表练」、视频工具与 AI/数据接口配额等。
5. **权益刷新链路过重且依赖原生加密校验**：主链路是 `NativeModules.VIPAuthModule.verifyAndGetUserInfo` 请求 `POST /whole_user_info_checks_3`（RSA 验签 + AES 解密 + `expiry` 校验）；客户端 60 秒内最多触发 5 次 `CheckVip`，普通用户 App 切回前台**不会**自动重拉会员状态；但部分页面（部位容量、电子书）和关键配额接口会直接实时调服务端 `/vipcheck` 或业务接口判断，不完全信本地缓存。

---

## 2. 档位区分、字段与状态模型

### 2.1 本地全局状态字段【实证】

- 全局 Context/Store（`RE_ctx` / `RE_Store` / `RE_put`，模块 `m681`）初始字段：
  - `vipDay: 0`（剩余会员天数，透传服务端 `vipds`）
  - `isVIP: false`（VIP/PRO 统一布尔标志）
  - `isPermanentVIP: false`（永久会员布尔标志）
  - `isAdmin: false`、`userInfoLoading: Loading | Done | Fail`
  - `m681` 导出 `IsVipComponent`（订阅 `store.isVIP` 的响应式选择器）；付费墙组件 `m3892` 从 Context 取 `isPermanentVIP` 传作内部 `isVip` 属性（永久会员打开付费墙显示「您已解锁」而非购买按钮）。
- 另一套 dva/Redux model `namespace: "appstate"`（`m6722`）也有 `state: { isVIP: "init", isPermanentVIP: "init", vipDay: 0, ... }` 与 `mutateVIP` reducer，但主站组件普遍通过 `RE_ctx` 注入 `isVip` / `isVIP`（注意命名混用：`2542/3723/4632` 等组件内部 props 叫 `isVip`，其值来自 `RE_ctx` 的 `n.isVIP`；如 `m2542` 末尾 `connect` 映射 `{isVip: n.isVIP, isPerVip: n.isPermanentVIP, vipDay: n.vipDay}`）。
- `isAdmin` 计算：`initVIP` 写入时取 `!!AsyncStorage["fake_token"] || 服务端isAdmin`（`m2542`）。它与普通会员权益判定互不替代，属于内部调试/运营标志。

### 2.2 VIP / PRO / 永久会员的区分逻辑【实证】

| 层级 | 代码判定条件 | 显示与差异 | 证据位置 |
| --- | --- | --- | --- |
| 免费用户 | `isVIP === false`（即服务端 `vipds <= 0`） | 「我的」页 `vipDay <= 0` 时展示 PRO 转化横幅 `XunJiProAdv`，点击进付费墙 | `m5914`、`m5918` |
| VIP / PRO（月/季/年等时长会员） | 原生：`vipds > 0` -> `isVIP = true`；网页/在线接口：`GET /vipcheck` 返回剩余天数 `> 0` | 「我的」页头像旁徽章写「训记PRO」，下方显示 `{vipDay}天`（`userpadPro` + `userpadVipDays`） | `VIPAuthModule`、`m5918`、`m3892` |
| 永久会员（永久PRO / 永久VIP） | 原生：`vipds > 1000` -> `isPermanentVIP = true`；JS 本地缓存：`vipDay > 5000` 写入 `AsyncStorage["isPermanent"]="true"`；在线 `/vipcheck`：`返回值 > 1000` | 「我的」页徽章写「永久会员」（橙色 `#FF9500`），不显示剩余天数；付费墙内隐藏购买按钮显示「您已解锁」 | `VIPAuthModule`、`m4120`、`m5918`、`m5905/5907` |
| 体验/试用会员 | 走与正式会员相同的 `vipds` / `vipDay` 通道（无独立 `trial` 布尔字段参与门控） | 付费墙试用卡显示「试用Pro剩余X天」（读 `/try_vip_get` 的 `vipDay`） | `m3892`（`/try_vip_get`、`/add_try_vips`） |

> 历史 SKU 类型名：Android 当前购买接口 `POST /appOrder/v7` 的 `types` 取值仅见 **`"new_month"`**（¥28/月）与 **`"permanent"`**（¥88 永久）两档【实证 `m3892`】。iOS IAP 代码中出现 `"per"` 类型（恢复购买 `onbuy("per")`）。订单状态页 `m4202` 展示文案含「月会员 / 季会员 / 年会员 / 永久会员」四种历史订单类型，但当前 Android 购买页不售卖季/年档。

### 2.3 有效期、本地缓存与到期回落逻辑【实证】

- **有效期权威在服务端**：客户端不保存「到期时间戳」字段做本地倒计时，而是用服务端算好的剩余天数 `vipds` / `vipDay` 判断 `>0`；永久也是用超大剩余天数（`>1000` 或 `>5000`）近似表达。
- **离线永久兜底**：`m4120` 提供 `SetPermanent(vipDay)`（仅当 `>5000` 时写 `"isPermanent"="true"`，**没有反向删除逻辑**）、`IsPermanent()`（读该键是否为 `"true"`）、`RemovePermanent()`。
  - `m2542` 中当内存 `isVip === false` 时会调 `IsPermanent()`，若为 `true` 则 `RE_put` 把内存改回 `isPermanentVIP=true, isVIP=true`（即「永久会员离线/接口失败兜底」）。
  - `m4107`（清理平台计划备份时）会调用 `RemovePermanent()`；`m5914` 退出登录：非匿名账号走 `AsyncStorage.clear()`（连带清掉 `isPermanent`），匿名账号仅 remove 指定 token/openid 键，**不清 `isPermanent`**（换号残留的设计瑕疵，因在线接口成功后会用服务端结果覆盖内存）。
- **普通时长会员到期回落**：下次 `initVIP` 成功拉到 `vipds <= 0` -> `isVIP=false`、`vipDay<=0` -> 所有依赖 `isVip/isVIP` 的功能入口自动恢复锁定，「我的」页重新出现 `XunJiProAdv` 转化横幅。
  - 部分设置项在失效后做**优雅回落而非保留假开关**：如安卓倒计时悬浮窗样式 `K(style, isVip)`：若当前样式属于 `X = Set("card","ball")` 且 `isVip !== true`，自动回落到默认 `"basic"`（`m4318`）；分享图非会员强制使用默认模板 `ie.normal` 与系统字体 `System/MiSans`（`m5382`）。
- **原生防篡改时效校验**（`com.trainnote.rn.VIPAuthModule`）【实证】：
  - 内层解密 JSON 含 `expiry`（毫秒时间戳）：`expiry == 0` 或 `System.currentTimeMillis() >= expiry` 时，原生弹不可取消 Alert（「数据异常 / 数据过期」）并 `restartApp()` 杀进程重启。
  - 验签（内置 RSA-2048 公钥 `SHA256withRSA`）失败弹「安全警告：检测到数据被篡改，应用将重新启动」并重启；`jwt-error` 弹「登录过期」并重启。

---

## 3. 会员状态获取、云端校验与刷新时机（权益状态流）

### 3.1 主链路：`initVIP` 与 `VIPAuthModule`【实证】

1. JS 入口在首页主容器 `m2542`：`initVIP(cb)` 先置 `userInfoLoading = Loading`，取 `g.openid()` 与 `AsyncStorage.getItem("token")`（失败回退全局 token `g.token`），调用：
   `NativeModules.VIPAuthModule.verifyAndGetUserInfo(openid, MAIN_SERVER || "https://api.xunjiapp.cn", token)`。
2. Java 类 `com.trainnote.rn.VIPAuthModule`（由 `com.trainnote.rn.VIPAuthPackage` 注册，RN 模块名 `"VIPAuthModule"`）在新线程执行：
   - 用 `key = SHA256(openid)`、`iv = MD5(openid)` 做 AES/CBC/PKCS5Padding 加密当前 Unix 秒时间戳（Base64），得到 `checksum`；
   - `POST {baseUrl}/whole_user_info_checks_3`，JSON Body `{checksum}`，Header `Authorization: Bearer {token}`；
   - 响应 `res.en_data`、`res.sign`、`res._userid`：先 RSA 验签 `en_data`，再用 `key = SHA256(_userid)`、`iv = MD5(_userid)` 做 AES 解密得到明文 JSON（含 `vipds, expiry, name, avatar, id, gender, email, emailpsw, is_email_acc, isApple, bindwechat, isAdmin`）；
   - 校验 `expiry` 有效后 resolve 给 JS：`{success:true, vipDay:vipds, isVIP:vipds>0, isPermanentVIP:vipds>1000, name, avatar, userId, ...}`。
3. JS 收到结果后：`SetPermanent(vipDay)`，再批量 `RE_put` 更新 `name, avatar, userId, vipDay, isPermanentVIP, isVIP, isAdmin` 等，`userInfoLoading = Done`，执行回调 `cb()`（如刷新小组件）。
4. 异常回落：reject code 为 `NETWORK_ERROR` / `SERVER_ERROR` 时仅把 `userInfoLoading=Fail`（前者额外改 `name="服务器飞走了～"`、`userId="无法获取到ID"`），**不清除已有 `isVIP/vipDay` 内存值**；冷启动场景内存初始为 `false`。`MAC_CODE_EXPIRED`、业务错误同样 reject 交 JS catch 记录「VIP验证失败:」。
   - UI 细节：`m5914` 在 `userInfoLoading` 为 `Fail` 或 `Loading` 时**不渲染**免费用户的 `XunJiProAdv` 广告横幅，避免网络抖动把会员误导成非会员（可借鉴点）。

### 3.2 刷新触发时机与节流【实证】

| 触发时机 | 行为 | 证据 |
| --- | --- | --- |
| 首页挂载 / 首次加载完成 | `s.CheckVip(function(){ s.WidgetTap() })`，随后同步训练数据 | `m2542` |
| `AppState` 切回 `active`（前后台切换） | `stateChange` 里仅 `s.props.isAdmin && s.CheckVip()`；普通用户**不**在此重拉会员状态（主要同步训练、好友请求数、手表等） | `m2542` |
| 节流阀 | `CheckVip` 用时间戳数组 `wt` 限制 **60 秒（`6e4`ms）内最多 5 次**，超过直接丢弃 | `m2542` |
| 手动 / 支付成功回调 | 全局暴露 `g.fetchVIP = this.CheckVip`；`showVip(cb)` 支持传入购买/关闭后回调（如 `m5506` `showVip(function(){ g.fetchVIP() })`）；购买页内部成功后 `GET /vipcheck` 返回 `>0` 即关闭弹层并触发 `vipClose` | `m2542`、`m5506`、`m5987`、`m3892` |
| 手动点「刷新会员」 | 弹窗「✓ 我已完成付款，点击刷新会员」、支付轮询弹窗（`m4201/m4203/m3892`） | `m3892`、`m4203` |
| 特定页面实时自查（绕开内存缓存） | `m5871`（部位图表）挂载时 `GET /vipcheck` 判 `>0`；`m5905/m5907`（电子书）挂载时 `GET /vipcheck` 判 `>1000`；`m6532` 好友接口返回 `reachLimit/isVip`；`m6659` Open API Key 明确文案「会员校验使用 train 服务器实时状态，不依赖本地缓存」 | 见对应模块 |

- 辅助/旧链路：`m5985`、`m6418` 仍有 `POST /whole_user_info_checks_2`（CryptoJS AES(unix秒, openid)）调用，主要用于资料/同步流程校验（**【推断】** 为旧版会员校验接口的残留使用）。

### 3.3 支付链路与 Java 桥接类（只读静态定位，不 hook）【实证】

| 环节 | 原生类 / RN 模块名 | JS 桥接与接口 | 证据 |
| --- | --- | --- | --- |
| 会员状态与资料校验 | `com.trainnote.rn.VIPAuthModule`（`VIPAuthPackage`） | `NativeModules.VIPAuthModule.verifyAndGetUserInfo` -> `POST /whole_user_info_checks_3` | `m2542`、`VIPAuthModule.java` |
| 微信支付下单与调起 | `com.theweflex.react.WeChatModule`（RN 名 `WeChat`）；回调页 `com.trainnote.rn.wxapi.WXPayEntryActivity`（`onCreate` 调 `WeChatModule.handleIntent(intent)` 后 `finish()`） | JS `m415`（封装 `registerApp/pay`）-> `NativeModules.WeChat`；`m3892` `GenOrder`：`POST /appOrder/v7`（Google 渠道 `/appOrder/google`），入参 `{types, dev}`，返回 `prepayId/timeStamp/package/paySign/nonceStr` 调 `pay` | `m415`、`m3892`、`WXPayEntryActivity` |
| 微信 appId 与商户 | 支付调起 `registerApp("wx76cf7b9f52784ca9")`（Google 为 `"wxb3b4a78d1c089862"`），支付结束/异常后重新注册回 `"wx6ed7c78ac364b62c"`（Google `"wxc01fec078de71170"`）【推断：切回微信登录所用 appId】；`partnerId` `1727752910`（Google `1608421658`） | 支付成功 `GET /vipcheck`；用户取消错误码 `-2` / `WechatError` | `m3892` |
| Airwallex 支付（支付宝/微信/卡） | `com.trainnote.rn.AirwallexModule`（`AirwallexPackage`，方法 `initialize(String)`、`pay(ReadableMap, Promise)`） | `m4162` `POST /payment-airwallex/intent`、轮询 `/payment-airwallex/check-status`；支付配置开关 `airwallex.enabled=true`、`stripe.enabled=false` | `m4162`、`m3892`、`AirwallexModule` |
| 海外/香港聚合收银台 | WebView 加载收银台 URL，监听 DeepLink `xunjiapp://` 回跳 | `m4165` `POST /payment-hk/checkout`（`{type, channel:"alipay"}`），查单 `/payment-hk/check-status`、`m4202` | `m4165`、`m4202` |
| 支付宝状态轮询 | 无独立原生类（H5/扫码/第三方支付方式弹窗） | `m3892` `handlePaymentMethodSelect("alipay")` 打开 `paymentVerificationModal`，最多 5 次轮询 `POST /check-stripe-payment-status`（路径名为历史命名混用【实证】） | `m3892` |
| iOS IAP（仅 iOS 分支运行） | Android APK 内无 `RNInAppPurchaseModule` 类（仅 iOS 原生提供）；`D = NativeModules.RNInAppPurchaseModule` 均在 `"ios"===Platform.OS` 分支访问 | `POST /app_vip_buy_v2` `{receipt, type, transactionId}`；掉单监听 `addTransactionObserverWithCallback` 补发；`m2542` 启动处理 `iapUnverifyOrdersArray` 补单 | `m3892`、`m2542` |

---

## 4. 训记门控项对照表（免费限制 vs VIP/PRO vs 永久会员、触发时机与实现位置）

### 4.1 额度与数量限制类

| 门控项 | Free 免费额度/限制 | VIP / PRO 权益 | 永久会员差异 | 触发时机与交互 | 实现位置与证据等级 |
| --- | --- | --- | --- | --- | --- |
| 备忘录（训练笔记便签） | **50 条**；`notedata.length >= 50` 时禁止新建 | 不限（走 `isVIP` 分支直接打开编辑弹窗） | 同 VIP | 点「添加备忘录」时弹系统 Alert：标题「训记会员」，正文「非会员目前只支持50条备忘录」，按钮 **「冲他一个！」**（延迟 388ms 弹付费墙）/ 返回 | `m5831`；语言包键 `memo_vip_hints`、`xunji_vip`、`xunji_buyone`（`m430`）【实证】 |
| 同时进行的挑战数 | **1 个**（`j = 1`） | **10 个**（`H = 10`）；达 10 个只提示上限不弹付费墙 | 同 VIP | 点新建挑战 `canCreateChallenge()` 失败时弹自定义 Alert：免费用户提示「免费用户只能同时进行 1 个挑战，升级VIP可同时进行 10 个挑战！」，按钮「取消」/「升级VIP」（延迟 388ms 弹付费墙） | `m5992`（常量 `H=10, j=1`）、键 `Challenge_limit_*`【实证】 |
| 自建个人训练计划 | **1 套**：`/personalworkout/workoutnum` 返回整数 `>=1` 时拦截新建 | 点击「添加计划」传 `goEditor(isVIP)`，`isVIP` 为真直接进 `WorkoutEditor` 不限数量 | 同 VIP | 服务端计数 + 客户端判断，弹「更多计划 / 更多计划需要升级训记PRO哦」，按钮「升级」直接 `showVip` | `m5802`（`goEditor` regenerator 分支：`!isVIP` 跳到 `workoutnum` 查询，非 VIP 已有 ≥1 个计划才拦截）【实证】 |
| 好友数量 | **8 人**（服务端 `reachLimit` 判定文案「非会员用户暂只支持8位好友，开启训记PRO支持多达50名好友」） | 最多 **50 名**（`m6532` 服务端返回文案） | 同 VIP | 添加好友或接受好友请求返回 `reachLimit:true` 时弹「到达限制」Alert，带「开启训记PRO.」按钮（延迟 400ms 弹付费墙）；列表页非会员达一定数量时显示渐变升级横幅 | `m6532`（服务端 `reachLimit` + `isVip`）；`m6467`（客户端另有 `length>=8` 提示与 `>=30`「目前会员用户最多支持30名好友」分支，文案 30/50 存在历史不一致）【实证】 |
| 动作自定义视频数量 | 非会员不能上传/查看（见下表） | 每个动作最多 **5 个**视频（`videoList.length >= 5` 提示「最多支持5个视频」） | 同 VIP | 上传第 6 个视频时纯提示 Alert「到达上限」 | `m4538`【实证】 |
| AI 智能计划生成配额（公测） | 默认 `normal: 3 天 1 次`（服务端 `limitConfig.normal` 可配） | `userType:"pro"`，默认 `pro: 1 天 5 次`（服务端 `limitConfig.pro` 与 `remaining` 下发） | 未单独区分 | 计划生成向导顶部横幅展示「X天X次(普通) / Y天Y次(PRO) · 您剩余 N 次」；用完显示服务端 `message` | `m6640`（`WorkoutPlanAI` 路由组件，`m2388` 注册）【实证：默认回退值；具体线上值由服务端下发】 |
| LLM Open API Key | 非会员不可签发；签发按钮点击弹付费墙（`initIndex:8`） | 会员可签发 1 个有效 Key，重新签发轮换旧 Key | 同 VIP | 进入 `OpenApiKeyPage` 读取会员状态，签发走服务端接口 | `m6659`、`m6660`（文案明确「使用 train 服务器实时状态，不依赖本地缓存」「仅VIP可用」）【实证】 |

### 4.2 训练核心、计划体系与工具链限制

| 门控项 | Free 免费限制 | VIP / PRO 权益 | 永久会员差异 | 触发时机与交互 | 实现位置与证据等级 |
| --- | --- | --- | --- | --- | --- |
| 基础自由训练记录、组数勾选、基础组间计时、杠铃片计算 | **未见 VIP 门控**（核心记录闭环免费） | 可用 | 可用 | 正常训练流程不弹付费墙 | `m4220`（训练编辑器）全文 `isVip` 仅用于透传 AI 入口与展示，不拦截开始训练【实证：未发现门控】 |
| 临时超级组（训练中临时组合动作） | 需 PRO；点击临时合并超级组弹系统 Alert「方便快捷的临时超级组需要训记PRO 的支持」 | 可用 | 同 VIP | 在训练编辑器选择动作点临时超级组时拦截，按钮「马上开通」-> 关闭当前面板后 `showVip(cb, {initIndex:3})`（付费墙定位到「超级组」卖点页） | `m4556`（`onTempMergeSuper(n.isVIP)`）【实证】 |
| 安卓倒计时悬浮窗样式（跟练工具增值皮肤） | 仅 `basic`（基础样式）免费；`card`（卡片）、`ball`（悬浮球）标记 `pro:true` | 3 种样式全可用 | 同 VIP | 设置页点击 PRO 样式时 `handleStylePress` 弹 `showVip`；实际渲染 `getEffectiveOverlayStyle` 用 `K(style, isVip)` 二次过滤，非会员强制回落 `basic` | `m6414`（设置项，`isVipEnabled()` 要求 `isVip === true`）、`m4318`（`X = Set("card","ball")`、`G = "basic"`）【实证】 |
| 内置智能/预制训练计划（PPL、5x5、Candito、居家、减脂快捷计划、女性健身房计划等） | 大部分计划详情/开始被锁：<br>① `SmartFiveFive`（6331）非 VIP 点 `startWorkout` 直接弹 `showVip`；5x5 极速计划生成与开始（`m6060`）、减脂快捷计划生成（`m6083`）非 VIP 直接弹付费墙（`initIndex: 9(iOS)/8(Android)`）；<br>② Candito 计划（`m6132`）**前 5 天免费**，第 6 天起右上角「PRO」角标，点击 `s>5` 弹付费墙；<br>③ PPL 页（`m6118`）除特定模板 `id==="88600886011"` 外，非 VIP 底部「开始训练」按钮被替换为渐变金色「开通训记PRO.获取完整计划」按钮；<br>④ 居家训练日 `AtHomeWorkoutDay`（`m6194`）、PPL 杠铃日（`m6176`）、快捷计划（`m6213`）非 VIP 点击即弹 `showVip` | 全部解锁可用 | 同 VIP | 计划详情/日历入口点击时拦截；部分计划详情不隐藏列表但锁开始按钮，部分直接替换按钮文案 | `m6331`、`m6060`、`m6083`、`m6132`、`m6118`、`m6194`、`m6176`、`m6213`【实证】 |
| 计划日历日详情（`PlanPage` / `TemplatePage`） | 非 VIP：<br>① `PlanPage`（`m6450`）组次列表位置只显示灰字「解锁训记Pro查看训练」，点击动作/设置/底部「开始训练 / 补练 / 提前解锁」均弹 `showVip`；<br>② `TemplatePage`（`m6342`）动作组数、次数与推荐重量处覆盖锁定提示「成为训记 Pro，解锁动作次数、组数与推荐重量」，开始按钮 `startWorkout(n.props.isVip)` 非 VIP 弹 `showVip` | 查看完整组次/推荐重量、编辑、开始训练 | 同 VIP | 用户点开计划某日详情或点击开始训练时拦截 | `m6450`（路由 `PlanPage`，由 `m6439` 跳入）、`m6342`（路由 `TemplatePage`，由 `m5065` 等跳入）【实证】 |
| 分享/他人计划一键复制 | 只能查看：`m5987` 非 VIP 点复制弹「请升级『训记PRO』，非 PRO 用户只能查看」，不能 `copyToSelf` | 可复制为自己模板与文件夹 | 同 VIP | 弹 Alert 带「马上升级」（关闭弹窗后 `showVip` 并刷新会员） | `m5987`【实证】 |
| 健康平台（Apple Health / 华为 / OPPO 等）历史同步与自动同步 | ① 手动同步仅限**最近 7 天**：`start` 早于 `now - 7day` 的记录按钮显示「解锁后同步」，点击弹「非会员只能手动同步最近7天的训练，请升级到训记PRO以同步更久之前的训练记录！」；② 「自动同步」「一键同步」开关非 VIP 开启时弹「请升级到训记PRO以自动同步训练记录！」；③ 模板/文件夹云同步仅在 `isVip` 时自动执行 | 全部同步能力开放 | 同 VIP | 手动点超 7 天记录或拨动自动同步 Switch 时弹 Alert（「马上开启」延迟 400ms `showVip`；部分旧入口跳 `VipPage` 路由名，当前注册栈中未找到同名 Screen，属遗留跳转） | `m6529`、`m6416`、`m6417`（7 天阈值与文案）、`m6530`（自动同步开关）、`m2542`（`isVip && syncTemplateAndFolder`）【实证】 |
| 手表「在表练」（华为/OPPO 等手表独立跟练） | 在线需 `isVip`，非会员弹「『训记PRO. 用户』可以将任意的训练放置到手表上运行使用，不受限制」->「成为PRO」弹付费墙；另有 `m5439` 弹窗提示「可享受3天免费体验时间」（体验资格与付费墙入口绑定） | 在线可用 | **离线也能用**：无网络（`IsNetworkConnect()` false）时仅检查本地 `IsPermanent()`，永久缓存为真才放行，否则提示「在网络通畅的情况下，购买永久会员之后，方可使用『在表练』功能」 | 点击「在表练」启动流程 `startWatchLaunchFlow` 时检查 | `m4221`（网络与 `IsPermanent()` 分支）、`m5439`【实证】 |
| 视频类工具（杠铃跟踪 `BarbellTracker`、视频轨迹/合并保存） | ① 杠铃跟踪 `m6543`：非会员选视频时弹「成为训记PRO，解锁杠铃跟踪功能」->「成为PRO」弹 `showVip`；② 轨迹/视频工具 `m6329`：非会员点「保存视频到本地」弹「目前只有 训记PRO 才能保存视频到本地」（「前往开通」延迟 388ms 弹付费墙）；注：`BarPathTracker` 入口在工具页仅 iOS 列表挂载 | 可用并保存 | 同 VIP | 选视频/导出保存视频时弹 Alert | `m6543`、`m6329`、`m6408`（工具列表组装）【实证】 |
| 杠铃片/重量 RM 计算与动作进阶公式 | `1RM` 公式与推算（如 `m4391` 内 `oneRM(weight,reps)`、`m6139/m6174` 说明文案）未见 `isVip` 判断，**基础计算免费** | 可用；但与动作绑定的高级历史趋势图表受统计门控限制（见 4.3） | 同 VIP | — | `m4391`、`m6139`、`m6174`【实证：未检出 VIP 门控】 |

### 4.3 动作详情、统计图表、分享与外观限制

| 门控项 | Free 免费限制 | VIP / PRO 权益 | 永久会员差异 | 触发时机与交互 | 实现位置与证据等级 |
| --- | --- | --- | --- | --- | --- |
| 动作详情「动作学习」页（`ProComponent`） | 纯锁定预览页：开放前 **3 条**动作讲解、前 **2 个**角度真人示范预览，肌肉激活分布图保持模糊朦胧（「细节区域保持朦胧，解锁后可查看完整激活分布」），完整视频讲解/剩余要点/肌肉图/多角度示范需解锁 | 完整解锁（在动作弹层 `m4391` 中结合 `isVip`、服务端/动作数据 `notPro` 标志与 `isCustom` 自定义动作标志切换内容组件 `h` / `y`） | 同 VIP | 浏览动作详情即内嵌可见部分免费内容（软预览转化），点击「立即开启训记 PRO / 点这里解锁 / 继续点这里」触发 `notProShow` -> `showVip(cb, {initIndex:2})` | `m3908`（导出 `ProComponent`）、`m4391`（`renderProDesc` / `notProShow`）【实证】 |
| 动作自定义视频查看 | 非会员点击已上传视频弹纯提示 Alert「开启训记PRO，可查看自定义视频」（**无购买跳转按钮**） | 可播放查看 | 同 VIP | 点击自定义视频条目时拦截 | `m4538`【实证】 |
| 统计 Tab（`Statistics` 路由）与 PRO 版统计 | 免费用户进入 `m3723` 基础统计页（周/月/年切换、基础汇总、部位入口），但：① 点击统计列表项进入 `DataDetail` 时非会员直接 `showVip()`；② 右下角常驻渐变「PRO版统计」悬浮胶囊按钮，点击 `showVip({initIndex:4})`；③ 部位图表页 `BodypartData`（`m5871`）挂载实时查 `/vipcheck`，非会员展示「加入训记PRO 同时享受以下智能分析」+ 部位容量统计预览锁图 + 底部「加入训记PRO」大按钮 | 走 `m6054` 专业统计组件，可进 `DataDetail` 单动作容量/重量/次数/1RM/有氧历史曲线（`m5825` `renderData` 仅在 `isVip` 时拉取计算）、查看部位容量趋势 | 同 VIP | `Statistics` 路由层直接按 `isVIP` 分流组件（`m2388`）；明细项点击时弹付费墙 | `m2388`、`m3723`、`m6054`、`m5825`、`m5871`【实证】 |
| 训练分享图样式与字体/二维码 | 非会员强制使用普通模板 `ie.normal`、系统字体（`System`/`MiSans-Normal`）；字体选择、模板切换、去二维码（`hide_qr_code`）、PRO 渐变背景色均锁定；非会员打开模板背景色时回退默认样式 | 可用 PRO 渐变分享背景、「猛男猛女」专属字体、自定义模板配色、隐藏二维码 | 同 VIP | 点击样式/字体/背景色时弹 `showVip`（`initIndex:6`，付费墙定位「尊贵的PRO分享」）；iOS 上先关闭当前编辑弹窗并延迟 388ms 弹窗避免层级遮挡 | `m4967`、`m5382`【实证】 |
| 训练标题/模板配色 | 默认第 0 个颜色免费（`n < 1` 直接放行），其余颜色非会员锁定；计划模板配色、颜色编辑弹窗入口传 `isVip` 控制 | 解锁全部颜色 | 同 VIP | 选择非第 0 色时延迟 400ms 弹 Alert「成为训记PRO，解锁更多颜色」->「升级PRO」走 `gotoVip` -> `showVip({initIndex:7})`（定位「多彩的模版配色」） | `m5507`、`m5511`、`m5506`（`gotoVip`）【实证】 |
| 训练课程/文章库链接（`m5268`） | `link.notpro` 为真的文章免费打开；其余链接点击弹付费墙，条目右侧显示「解锁 Pro 学习」 | 全部课程链接可读 | 同 VIP | 点击课程条目时判断 | `m5268`【实证】 |
| 饮食记录/智能食谱（本期范围外，仅备注） | 非会员点击记饮食弹「当前饮食记录是训记PRO功能，是否升级?」或延迟 288ms 直接 `showVip`；饮食计划目标调整 `m5065` 需 `isVip` | 开放 | 同 VIP | 首页饮食卡片/深链 `toDiet` 入口拦截 | `m2542`、`m4632`、`m4639`、`m5065`【实证】 |
| 教练记（帮Ta记，本期迷雾区） | ① 文案 `m6047/m6048` 写「公测完全免费阶段（后续一定收费），训记PRO 自动包含教练PRO」与「上传自定义二维码为 PRO 功能」；② 但较新学员管理页（`m6372/m6376`）已做 **5 名学员上限**（`H=5`，横幅「突破5人限制，解锁无限学员名额」） | 学员数上限放开（文案「解锁无限学员名额」） | 同 VIP | 非会员添加第 6 名学员（`students.length >= H`）时 `showVip` | `m6372`、`m6376`、`m6047`、`m6048`【实证：新旧代码存在「公测免费」文案与「5人限制」并存的过渡期状态】 |

### 4.4 永久会员独占项汇总（区别于普通时长 PRO）

| 永久专属项 | 判定方式 | 证据 |
| --- | --- | --- |
| 《训记增肌计划设计指南》全文阅读 | 在线 `GET /vipcheck` 返回值 **`> 1000`** 才置 `isPerVip=true`；非永久用户 `goNext` 以「当前索引 `state.index >= 2`」拦截继续后翻（`w` 目录为 `["1.序章","2.什么是最好的计划","3.增肌的基本原理",...]`，即可从 0 翻到 index 2 后停止，最多浏览前 3 个条目），弹提示「后续章节请先购买『训记永久VIP』」（目录菜单点击处误写成判断当前 `t.state.index>=2` 而非目标索引 `o`） | `m5905`【实证】 |
| 增肌指南配套「一键复制完整计划」 | `isPerVip === true`（即 `/vipcheck > 1000`）才允许 `GET /getPlanCopy` 拉取模板与文件夹并 `dispatch("onekeyadd")`；否则弹「请先购买『训记永久VIP』」 | `m5907`【实证】 |
| 工具页 `bulk101`（计划设计指南入口）直达 | `isPermanentVIP === true` 时直接 `navigate("Article", {index:0})`；非永久跳转 `NormalPeoplePlan`（`m4137` 营销介绍页，内嵌「购买训记永久VIP (88元)」CTA） | `m6408`、`m4137`、`m2388`【实证】 |
| 协议明示的权益边界 | 《训记会员服务协议》「服务内容」明文：「1. 『永久PRO』额外增加一项《训记增肌计划设计指南》」「2. 其他付费制度包含了除《训记增肌计划设计指南》外的一切收费内容；在服务期间内的升级以及后续付费内容都将免费为 PRO 用户所提供。」 | `m5976`【实证：这是「普通 PRO = 服务期内全部功能但不含指南 / 永久 PRO = 额外含指南」的直接条款证据】 |

---

## 5. 付费墙交互、转化文案与购买摩擦设计

### 5.1 全局付费墙机制与卖点分页定位【实证】

- 统一入口：`m3892` 导出默认对象上的 `showVip(cb, params)`，通过全局根节点 `g.xzroot.addRoot(...)` 以原生根级浮层挂载（不走 React Navigation 路由），`initIndex = params.initIndex || 0`，`cb` 在关闭/购买成功后回调；返回键监听 `BackHandler` 走关闭逻辑。
- 卖点轮播组件：`m4148`（横向 ViewPager），iOS 10 页数组顺序为：
  - `0` 解锁训记 PRO（「开启一种全新的训练方式」）
  - `1` 训记 Apple Watch（Android 构建时用 `.filter` 过滤掉标题含 `Apple Watch` 的此页，因此 Android 后续页索引整体前移 1 位）
  - `2` 丰富的动作库（3D 模型视频/高清 GIF/创始人图文解说）
  - `3` 超级组
  - `4` 更为专业的对比报表（部位频率热力、周/月/年组数与时间对比）
  - `5` 清晰的图表
  - `6` 尊贵的PRO分享（渐变色彩、猛男猛女字体、去二维码）
  - `7` 多彩的模版配色
  - `8`（iOS）/ `7`（Android）增肌计划电子书
  - `9`（iOS）/ `8`（Android）训记智能计划（「设计计划是最难的一步，但训记简化了这个步骤…智能计划的总类与数量会与日俱增」）
- **场景化 `initIndex` 深链（可借鉴亮点）**：调用方按当前被锁功能传入对应卖点页索引——超级组传 `3`（`m4556`）、动作图表传 `2`（`m4391`）、统计报表传 `4`（`m3723`）、分享样式传 `6`（`m4967/m5382`）、模板配色传 `7`（`m5506`）、智能计划/5x5 传 `BranchPlatform({ios:9, android:8})`（`m6060/m6083/m6118/m6331`）。部分调用方（如 `m6659` Open API、`m2388` 计划页）直接写死 `initIndex:8`，在 Android 正好落到「训记智能计划」。
- 底部转化按钮：非会员固定悬浮/置底「解锁 Pro」（`m3892` 头部文案「解锁训记」+ 右上角金标「Pro」，「开启一种全新的训练方式」；永久会员进入显示「您已解锁」）。顶部支持滑动浏览卖点图与说明，底部有「恢复购买 / 其他购买」入口（「如果购买失败，请点击上面的 恢复购买」）。

### 5.2 价格档位、试用与合规确认【实证】

- **Android 主购买页 SKU（`m3892`）**：
  - 月会员：`type = "new_month"`，价格 **¥28.00/月**，文案「按月付费，好用再买」（单次购买，不自动续费）。
  - 永久会员：`type = "permanent"`，价格 **¥88.00**，文案「一次付费，终身使用」、副标「永久Pro」，旧版卡片另有「永久! 终身锻炼，永不言弃!!」「支持方正和训记继续走下去」。
  - 订单/购买弹窗支持微信、Airwallex 支付宝等渠道（`showPaymentMethodModal`），价格直接由客户端常量传入展示（`amount: "new_month"===type ? 28 : 88`），但权益发货由服务端接口确认。
- **3 天免费试用（服务端灰度/资格控制）**：挂载时 `GET /try_vip_get` 返回 `{hasTry, vipDay, showVipTry}`，仅 `showVipTry` 为真时显示「3天免费 / 试用3天，好用再买」卡片；点击调 `POST /add_try_vips` 后关闭付费墙（`m3892`）。试用剩余天数在卡片上显示「试用Pro剩余X天」。
  - 另存在按训记 ID 定向开启/回收试用的运营页面（路由 `VipTrail` -> `m6585`，接口 `/create_2025_trail_vip`、`/degrade_2025_trail_vip`），仅作后台工具记录。
- **游客购买拦截与平台限制**：`m3892` `onbuy` 开头检查 `AsyncStorage.getItem("anonymous") === "true"` 时弹「感谢(游客账户不推荐买VIP) / 请不要使用游客账号购买，请重新登录再购买，否则VIP极其容易丢失」，提供「重新登录」（高亮 destructive 样式，点击后退出当前游客态）与「继续购买」两个按钮；iPad 设备拦截「请在手机上购买训记」。
- **购买前强制勾选与防误购**：购买确认弹窗要求勾选协议/购买确认/不退费确认（`androidRestoreAgreementChecked`、`agreedToPolicy`、`agreedToPurchaseConfirm`、`agreedToNoRefund` 等），未勾选时点击支付仅做复选框抖动动画 `shakeAnimation()` 不发起支付；文案明示「勾选即代表已了解会员类型及购买后不退费规则」「请确认训记是您需要的软件…如有不清楚的地方，请前往『训记-我的-反馈中心』联系客服咨询」（`m3892`、`m4162`、`m4165`）。会员协议入口 `Agreement` 路由（`m5976`）含《训记会员服务协议》与《自动续费服务协议》（后者保留苹果 IAP 自动续费条款文本，以及协议里残留「知乎」字样的模板复制痕迹——反面教材）。
- **情绪化/个人 IP 文案清单（净室只借鉴策略，不搬运原句）**：
  - 短促口语化 CTA：「冲他一个！」（备忘录满 50 条弹窗按钮，`xunji_buyone`）。
  - 努力叙事：「成为训记 PRO.」「让你的努力有迹可循」「开启一种全新的训练方式」。
  - 低决策门槛：「按月购买，用完再买」「试用3天，好用再买」「一次付费，终身使用」。
  - 创始人 IP 背书与情感绑定：「支持方正和训记继续走下去」「联系创始人微信：fz255236」（付费墙底部与支付失败提示均露出创始人微信）。
  - 身份感/尊贵感：「尊贵的PRO分享」「猛男猛女」字体。

---

## 6. 对韧核健身 Free / Pro / Max 的对照分析（可借鉴 vs 应避免）

结合韧核健身既有约束（ADR-0001：单次购买固定时长、不自动续费；`Entitlement{tier, valid_until}` 服务端权威；Free ¥0 / Pro ¥25 月 / ¥49 月；16 套预制计划 + Max 自适应引擎；付费墙只在动作开始前/入口触发，跟练中途不弹窗打断）：

### 6.1 可直接借鉴的设计【基于实证归纳的建议】

1. **「免费基础记录 + 付费增值体验」边界清晰，绝不在训练中硬插付费弹窗**：训记的基础自由训练记录、计时、RM 计算免费，付费点集中在统计图表、分享外观、进阶计划内容和学习资料。韧核健身可延续 Free 不限基础跟练次数（规格 3.1），Pro 解锁全部 16 套计划动作编排/自定义与月度复盘，Max 专属自适应计划引擎。
2. **付费墙卖点页「场景化定位」（`initIndex` 思路）**：不要所有入口都打开同一个从第一屏滑起的通用定价页。点击「月度统计图表」直接定位到「复盘/深度统计权益」说明卡，点击「自适应计划」直接定位到「Max 自适应引擎权益」说明卡，减少用户理解成本。同时建议改为**应用内导航内的 BottomSheet / Modal 路由或受控组件**，避免 `xzroot.addRoot` 根节点脱离页面栈带来的返回栈与生命周期管理复杂度。
3. **到期回落时「保留只读成果 + 锁定重新生成」与样式自动回退**：
   - 训记让过期用户在设置里自动回落 `basic` 悬浮窗样式、分享图回落默认模板，体验不脏。
   - 对应韧核健身规格 3.3：Max 到期回落 Free 后，最近一份自适应计划**保留只读可继续跟练**，仅锁「重新生成/下周自动调整」；已解锁下载到本地的基础记录永不丢失。
4. **网络/加载态不误伤会员 UI**：训记 `m5914` 在会员状态 `Loading/Fail` 时不显示「非会员升级横幅」；加上 `m3892` 的游客购买强提醒，对韧核健身「未登录可本地免费跟练、发起订单前必须登录」是天然契合——建议未登录点购买直接引导登录（而非训记允许「继续购买」的折中），登录态网络异常时沿用最近一次有效 `Entitlement` 并给轻量「状态刷新中」提示，不突然把付费用户 UI 切回免费。
5. **服务端权威校验与幂等发货 + 客户端补单**：训记把高价值配额（好友上限、Open API Key、自建计划数）放到服务端校验，支付掉单靠补发接口兜底；韧核健身 `Order` 状态机（`PAID -> FULFILLED`）+ `user_entitlements` 已比训记更规范（训记靠 `vipds>1000` 魔法数表达永久会员，韧核用明确 `tier` + `valid_until` 时间戳更干净）。
6. **情绪价值文案的「调性」可借鉴、措辞须自研**：可用「让进步有迹可循」「按月安心练」这类强调训练记录价值的文案（措辞自研），以及 Pro 分享图专属主题色/字体等低成本高感知权益；但价格、天数、协议文案必须与 ADR-0001 完全一致（月卡 30 天单次购买，绝不出现「自动续费/苹果 24 小时扣款」字样）。

### 6.2 应避免的反模式（训记代码中实证存在）

1. **避免「同档多个名字 + 魔法数字代表永久」**：训记 `VIP` 与 `PRO` 混称，`isPermanentVIP` 用 `vipds>1000`（原生）与 `>5000`（JS 缓存）两个不同阈值判断，导致缓存与在线逻辑不一致。韧核必须统一使用服务端枚举 `tier: FREE | PRO | MAX` 与 `valid_until`（`MAX` 不被 `PRO` 权益包含；购买 Pro 升级 Max 按规格 5 节处理，Max 有效期内前端禁购并后端 409 拦截 Pro 下单）。
2. **避免客户端本地持久化「永久会员」布尔缓存做越权兜底**：训记 `AsyncStorage["isPermanent"]` 与匿名退出残留会造成权益误判与账号串号风险。韧核健身 Room 缓存的 `Entitlement` 只能作为离线只读展示与离线跟练判断的副本，且按 `valid_until` 校验，写权益只能由服务端响应触发。
3. **避免纯客户端硬编码价格与门控**：训记付费墙展示金额写死在 JS（`28`/`88`），而创建订单的 `types` 字符串直接由前端传给 `/appOrder/v7`。韧核下单必须由后端按 SKU 定价并生成商户订单，前端只传 `skuId` 与幂等键，验签回调后才改 `Entitlement`（符合「后端防改包」红线）。
4. **避免粗糙的「假锁定/纯提示不带出口」或硬广悬浮按钮过度侵入**：训记「动作自定义视频」被锁时只弹一句提示没有升级按钮（用户想买买不到），而统计页右下角又常驻「PRO版统计」胶囊硬广。韧核应保持统一规范：所有锁定入口给出一致的升级说明与「查看方案」出口，但主训练页、跟练进行中**不常驻浮动硬广、不主动弹窗**（严格遵守「跟练中途不弹窗」；跟练页内点 Pro 专属操作若需引导，仅在用户主动点击且不打断计时器时展示内联升级提示或训练结束后再引导，具体交互由后续原型票据敲定）。
5. **避免协议与 SKU 不同步的历史包袱**：训记卖单次月卡却挂苹果自动续费协议、条款里残留别家产品名。韧核健身《会员服务协议》与定价页必须严格对齐「单次购买 30 天/365 天、到期不自动扣款、不支持无理由退款提示与明确客服渠道」，上线前逐字审核。
6. **避免新功能上线期「免费公测文案」与「付费限制代码」并存**：训记教练记同时存在「完全免费公测」和「5 人上限弹升级」，容易招致老用户投诉。韧核 Free/Pro/Max 权益映射一旦发布，免费试用/公测活动应以服务端配置显式控制并写明截止时间。

---

## 7. 附：核心证据索引速查

- JS 核心模块：
  - 全局权益 Store 与 Selector：`681`（`isVIP/isPermanentVIP/vipDay` 初值）、`6722`（dva `appstate.mutateVIP`）
  - 会员初始化/刷新/节流/支付后回调：`2542`（`initVIP`、`CheckVip`、`g.fetchVIP`）
  - 永久本地缓存：`4120`（`SetPermanent >5000` / `IsPermanent` / `RemovePermanent`）
  - 付费墙容器与 SKU/支付：`3892`、`4148`（卖点轮播页）、`4162`/`4165`/`4201`/`4202`/`4203`（支付渠道与轮询确认）、`5976`（协议）
  - 语言包：`429`（en）、`430`（zh-CN，源文件为 `\uXXXX` 转义）、`431`（zh-TW），提取键位于本机 `work/xunji/zh-CN.json`
  - 典型门控点：`5831`（备忘录 50）、`5992`（挑战 1/10）、`5802`（自建计划 1 套）、`6532`/`6467`（好友 8/50）、`4556`（临时超级组）、`6414`/`4318`（悬浮窗皮肤）、`3723`/`5825`/`5871`/`2388`/`6054`（统计图表）、`3908`/`4391`（动作学习页）、`6132`/`6118`/`6331`/`6450`/`6342`（计划详情与天数锁）、`4221`/`5439`（手表在表练）、`5905`/`5907`/`6408`/`4137`（永久专属电子书/指南）、`6530`/`6529`/`6416`（健康同步 7 天/自动）、`6659`/`6660`/`6640`（API Key 与 AI 配额）
- Java 类（ASC 静态反编译，产物存本机 `work/xunji/membership-gating/`）：
  - `com.trainnote.rn.VIPAuthModule` / `VIPAuthPackage`（`/whole_user_info_checks_3`、RSA 验签 + AES 解密、`vipds` 阈值、原生重启风控）
  - `com.theweflex.react.WeChatModule`（RN 名 `WeChat`）、`com.trainnote.rn.wxapi.WXPayEntryActivity`
  - `com.trainnote.rn.AirwallexModule` / `AirwallexPackage`
- 中间分析产物目录（不入 git）：`/Users/jwj/dev/Work Buddy/逆向大法/work/xunji/membership-gating/`（含 unicode 解码模块副本、`VIPAuthModule.java` 反编译输出、`all-classes.txt`、门控上下文检索汇总）。
