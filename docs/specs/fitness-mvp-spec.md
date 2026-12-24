# 国内安卓健身 App MVP 规格说明书

版本：v1.0（Wayfinder 地图决议汇总定稿）  
日期：2026-12-24  
仓库：`auulb/fitness-mvp`（GitHub Issues #1–#11 决议归档）  
状态：可直接交付开发实施

---

## 1. 产品定位与范围

一款面向国内 C 端个人健身用户的安卓原生训练 App。核心价值不是「卖视频大课」，而是**结构化训练计划 + 动作示范 + 跟练计时工具 + 个性化自适应计划**。通过三档订阅（Free / Pro / Max）变现个人用户，通过「企业咨询」入口承接企业团体健身采购线索。

### 1.1 范围内（In Scope）
- 安卓原生 App（仅 `arm64-v8a` 正式包）。
- 80 个内置标准动作 + 16 套预制训练计划模板 + Max 自适应计划引擎。
- Free / Pro / Max 三档订阅，付费档单次购买固定时长（月卡/年卡），微信 App 支付 + 支付宝 App 支付。
- 微信授权登录（主）+ 手机号短信验证码登录（兜底）。
- 企业咨询独立页面 + 定价页横幅入口 + 线索落库 + 企业微信群机器人 Webhook 通知。

### 1.2 范围外（Out of Scope，本期坚决不做）
- iOS、微信小程序、Web/H5 客户端。
- 自动续费 / 连续包月（周期扣款）、升级补差价计算。
- 线下门店会籍/收银/门禁管理、健身房老板 SaaS、健身房经营咨询。
- 企业合同在线签署、企业自助后台、App 内企业兑换码或团体席位开通、线索管理后台。
- UGC 社区、社交关注与排行榜、饮食拍照热量识别、影视级长视频自制课程。
- 独立的规划期 throwaway Rust 原型（性能验证合并到开发验收测试，见第 11 节）。

---

## 2. 领域模型与术语

统一使用根目录 `GLOSSARY.md`：个人订阅用户（Subscriber）、订阅套餐（Subscription Plan：Free/Pro/Max）、训练计划（Training Plan）、自适应计划（Adaptive Plan）、跟练（Guided Session）、订单（Order）、企业咨询（Enterprise Inquiry）、销售线索（Lead）。

核心关系：
- 一个 `User`（用户）拥有至多一条当前 `Entitlement`（权益状态：`tier` + `valid_until`）。
- 一个 `User` 可有多条 `Order`（订单），只有 `FULFILLED` 状态的订单驱动 `Entitlement` 变更。
- 一次 `跟练` 产生一条 `WorkoutRecord`（训练记录），归属本地用户，登录后可上传同步。
- 一次 `企业咨询` 表单提交产生一条 `Lead`（销售线索）。

---

## 3. 三档订阅套餐与定价

### 3.1 档位与价格表

| 档位 | 价格 | 定位与一句话价值主张 | 有效期规则 |
|---|---|---|---|
| **Free** | ¥0（永久免费） | 「随时开练：基础计划与跟练工具免费用」 | 永久有效，不限跟练次数 |
| **Pro** | **¥25 / 月卡（30 天）**<br>**¥158 / 年卡（365 天）** | 「全场任选：全部计划动作解锁，自由定制与复盘」 | 单次购买固定时长，顺延叠加 |
| **Max** | **¥49 / 月卡（30 天）**<br>**¥298 / 年卡（365 天）** | 「专属私教脑：按你的身体与反馈自动定制、动态调训」 | 单次购买固定时长，顺延叠加 |

- 定价页默认选中 **Pro 档位 + 年卡（¥158）**，年卡标注「立省约 47%」（相对 12×¥25=¥300）。Max 年卡原价锚点 ¥588（12×¥49），折后 ¥298。
- 不做连续包月价、不做自动续费，也不设置首月自动扣费诱导。

### 3.2 权益矩阵

| 权益项 | Free | Pro | Max |
|---|---|---|---|
| 预制训练计划 | 4 套入门计划（增肌/减脂/塑形拉伸各基础款） | 全部 16 套计划 | 全部 16 套计划 |
| 动作库 | 40 个基础动作详情完整看 | 全部 80 个动作完整看（未解锁动作可看名称/肌群，详情锁） | 全部 80 个动作 |
| 跟练计时、组数勾选、休息倒计时 | ✅ | ✅ | ✅ |
| 跟练中自定义组次/休息时长、替换动作 | ❌（锁定提示升级 Pro） | ✅ | ✅ |
| 计划离线缓存（去广告/弱网离线包） | 仅预置首包 | ✅ 支持自选下载计划离线包 | ✅ |
| 历史打卡日历与基础统计 | 近 7 天记录与累计次数 | 完整历史记录与月度训练统计图表（时长、部位分布） | 完整历史与月度训练统计图表 |
| 自定义参数与手动微调周期计划 | ❌ | ✅ | ✅ |
| 自适应计划（输入目标/器械/天数自动生成周期计划） | ❌ | ❌ | ✅ |
| 周度自适应调训（根据上周完成率/主观强度自动加减容量与重量建议） | ❌ | ❌ | ✅（仅 Max 有效期内可用） |
| 深度数据报告（月度部位均衡度、力量容量趋势、计划达成率） | ❌ | ❌ | ✅（到期后历史报告不可新看，保留基础统计） |

### 3.3 付费墙与权益回落规则
- **触发付费墙的场景**：
  1. 点击 Pro/Max 专属计划模板并点「开始训练」或「收藏/使用计划」；
  2. 动作库中点击 Pro/Max 专属动作的完整要领与变式详情（列表可浏览基础信息）；
  3. 跟练中点击「自定义组次/休息」或「替换动作」（仅 Pro/Max 开放时；Max 自然包含）；
  4. 点击「生成我的自适应计划」、调整自适应强度、查看深度报告或月度统计图表（Free 点月度图表弹 Pro/Max 定价页）。
- **跟练中途不弹窗打断训练**，付费墙只在动作开始前的入口触发。
- **付费到期回落**：Max 到期后权益回落为 Free（若其间未购 Pro），自适应计划已生成的最近一份可保留只读查看，但「重新生成 / 下周自动调整 / 替换生成」锁定；深度报告入口锁定并显示升级引导。

---

## 4. 核心用户流程与页面规格

### 4.1 首次使用与登录规则
- **游客免登录**：首次启动展示「隐私政策与用户协议」弹窗（同意前不初始化任何第三方统计/支付/推送 SDK）。同意后进入首页，可浏览全部公开计划列表与动作列表、可免费跟练 Free 计划。
- **登录触发时机**（三选一弹统一登录弹层）：
  1. 保存跟练打卡记录到云端 / 多设备同步时（未登录本地先存 Room，登录后自动合并上传）；
  2. 点击购买 Pro / Max（发起订单前必须登录）；
  3. 进入「我的 → 账号与安全/云端同步」。
- 登录方式：**微信授权登录为主按钮**（未安装微信时隐藏），**手机号 + 短信验证码兜底**。短信验证码 6 位，有效期 5 分钟，单手机号 1 分钟限发 1 条、单日上限 10 条。

### 4.2 页面清单（8 个核心页面 + 1 个弹层 + 1 个独立 H5/原生页）

| # | 页面 | 核心内容与交互 | 空态 / 异常 / 付费态 |
|---|---|---|---|
| 1 | **首页**（`Home`） | 顶部当前档位胶囊标签（Free/Pro/Max 及到期天数）；「今日训练」卡片（继续上次计划或推荐计划）+ 本周打卡 7 格圆点；下方「为你推荐」计划横滑卡片与「按目标练」入口。 | 新用户无记录时今日卡片显示「选一个目标，今天开始第一练」并跳计划库；Max 用户若已生成自适应计划则置顶「本周自适应计划」。 |
| 2 | **计划库**（`PlanLibrary`） | 顶部筛选 chips：目标（增肌/减脂/塑形/拉伸）× 场地（全部/居家无器械/居家哑铃/健身房）× 难度（新手/进阶）；双列卡片流展示 16 套模板，非 Free 计划右上角带 Pro 或 Max 小皇冠标。 | 筛选无结果给「清除筛选」按钮；计划详情/封面图本地内置 Lottie 或缩略图，弱网秒开。 |
| 3 | **计划详情页**（`PlanDetail`） | 计划封面、周期长度（如 4 周）、每周频率、单次预计时长、适合人群；训练日列表（Day1 推、Day2 拉…）可展开看动作编排；底部主 CTA「开始 Day 1 跟练」（按档位判断锁）。 | 若计划属于高档且当前为 Free：主 CTA 文案「升级 Pro 解锁完整计划」，点击弹定价弹层；提供「先试练体验日」按钮（每套付费计划仅第一个训练日可让 Free 体验跟练，跟练完再次使用时上锁，拉转化）。 |
| 4 | **动作库列表**（`ExerciseLibrary`） | 搜索框 + 肌群筛选（胸/背/肩/腿臀/手臂/核心）+ 器械筛选；列表项含 Lottie 缩略动画（懒加载/首帧静态图滚动时暂停播放）、动作名、目标肌群标签。 | 80 个动作本地数据库查询 <16ms；高档专属动作右上角显示小锁图标。 |
| 5 | **动作详情**（`ExerciseDetail`） | 大号 Lottie 循环示范（带暂停/倍速 0.5x/1x）+ 目标肌群与协同肌群、分步要领（3-5 条）、常见错误（2-3 条）、呼吸提示、推荐组次。 | Free 查看 Pro 专属动作时仅展示前 2 条要领，下方毛玻璃遮罩「升级 Pro 解锁全部 80 个动作详解」。 |
| 6 | **跟练页**（`WorkoutSession`） | 横屏不强制、保持竖屏高对比深色主题。顶部进度（动作 3/8，剩余组数）+ 总计时；中部当前动作 Lottie 示范 + 本组目标（如 12 次）；组数圆点勾选列表；底部「完成本组」主按钮 + 休息倒计时条（默认 60s，可 +15s/跳过）；「换动作」与「自定义本动作组次/休息」次按钮。 | 保持屏幕常亮；切后台计时用系统时钟差值校准，不靠 Handler 累加；中途退出弹「保存进度稍后继续 / 放弃本次 / 继续练」；Pro 以下点换动作/自定义弹定价页。 |
| 7 | **打卡完成与数据统计页**（`Stats`） | 完成页展示本次时长、完成组数、总容量（kg，若填写重量）、消耗估算可选不做（MVP 不展示不准的卡路里数字，展示时长/组数/容量更专业）；「打卡成功」动画与连续打卡天数。下方 Tab 切「统计」：周/月训练次数、部位分布条形图（Max 另有容量趋势线与深度报告入口）。 | Free 统计仅显示近 7 天与累计次数，月度图表区为锁定卡片（点击看 Pro）；未登录本地记录照常统计，顶部给轻量提示「登录可云端备份」。 |
| 8 | **我的**（`Profile`） | 头像/昵称（未登录显示「点击登录」）；会员卡片区（当前档位、到期日期或剩余天数、「续费/升级」按钮）；功能列表：我的订单、离线缓存管理、企业团体采购入口、意见反馈、设置（隐私协议/账号注销/清除缓存/关于与备案号）。 | 进入本页且已登录时触发后端「未完结订单补偿检查」（见第 5 节），有补发成功则 Toast「会员权益已到账」。 |
| 弹层 | **三档定价弹层**（`PaywallSheet`） | 见第 6 节与随附 `pricing-preview.html`。 | 未勾选「已阅读并同意会员服务协议及虚拟商品购买规则」时点击支付给轻提示并抖动勾选框。 |
| 独立页 | **企业咨询页**（`EnterpriseInquiry`） | 见第 6 节与 `pricing-preview.html`（App 内原生 Compose 实现，字段与校验一致）。 | 提交失败保留表单内容并提供「重试」；成功后清空表单展示成功回执。 |

---

## 5. 订单状态机、有效期与防掉单

### 5.1 订单状态机

后端订单表 `orders` 内部状态：

```
CREATED（已创建未拉起） ──拉起支付──▶ PAYING（支付中）
PAYING ──服务端验签确认收款──▶ PAID（已付款） ──事务内发放权益──▶ FULFILLED（已生效）
PAYING ──超时(2小时未付)主动查单确认NOTPAY后关单──▶ CLOSED（已关闭）
PAID / FULFILLED ──发起退款──▶ REFUNDING（退款中） ──退款成功回调/查询确认──▶ REFUNDED（已退款）
```

**关键红线**：
1. 客户端 SDK 回调 `errCode = 0` 只表示客户端调起流程返回成功，**绝不作为发货依据**。发货依据只有：① 服务端收到并验签通过 + 解密校验金额/商户号/AppID 一致的支付异步通知；② 服务端调用官方「查询订单 API」确认支付成功（`trade_state == SUCCESS` / `trade_status` 为 `TRADE_SUCCESS` 或 `TRADE_FINISHED`）。
2. 微信回调需在 5 秒内应答成功（处理逻辑异步化/快速事务提交）；未配置 APIv3 密钥不会收到回调，上线前必须配置。
3. 发货幂等键：`out_trade_no`（商户订单号）+ 状态迁移条件更新（`UPDATE orders SET status='FULFILLED' ... WHERE out_trade_no=? AND status IN ('CREATED','PAYING','PAID')`），配合 PostgreSQL 事务保证同一订单权益只发一次。
4. `NOTPAY` 不是失败终态；同一用户重复点击购买时，若存在同商品 30 分钟内未支付订单可直接复用或先查单再关旧单建新单，禁止产生大量悬挂单。

### 5.2 有效期与跨档购买规则

用户权益表 `user_entitlements` 记录当前 `tier`（`FREE`/`PRO`/`MAX`）与 `valid_until`（timestamp，Free 为 null）：

- **月卡 = 30 天，年卡 = 365 天**（不按自然月，避免 2 月天数歧义）。
- 同档续费：`new_valid_until = max(now(), current_valid_until) + 购买天数`。
- **Pro 升级 Max**：立即生效为 Max；`new_valid_until = max(now(), current_valid_until) + 购买天数`（Pro 剩余未用天数不折算金额、直接保留并入到期时间，即用户只赚不亏）。
- **Max 在有效期时购买 Pro**：App 购买页禁用 Pro 购买按钮并提示「您已是 Max 会员，Max 到期后可开通 Pro」（后端下单接口也强校验返回 409 拒绝，防客户端绕过）。Max 到期未续则回落 Free。
- **Free 永不购买**：Free 只通过默认状态或付费到期回落产生。

### 5.3 防掉单补偿机制
- 客户端拉起支付返回后，若未立即查到 `FULFILLED`，提示「支付结果确认中」并在后台每 2 秒轮询一次订单状态（最多 5 次）+ 主动触发服务端查单接口 `/api/v1/orders/{out_trade_no}/sync`。
- `/orders/{out_trade_no}/sync` 后端逻辑：若本地非终态，调用微信/支付宝官方查单 API；查到已支付则走同一幂等发放函数。
- App 每次冷启动进入首页（已登录且本地缓存权益非最新）及进入「我的」页面时调用 `/api/v1/me/entitlement`（该接口内部顺带扫描该用户 48 小时内 `PAYING` 订单做一次后台查单兜底）。
- 服务端每日凌晨定时任务扫描 2–48 小时前仍为 `PAYING` 的订单主动查单并对账（MVP 用 Postgres 存储 cron 标记或简单定时器即可，不引 Redis）。

### 5.4 退款规则
- 购买弹层勾选文案明确提示：「虚拟会员权益一经开通即时生效，非因服务不可用不支持无理由退款；支付即表示同意《会员服务协议》」。同时 App 内「我的 → 我的订单 → 申请售后」提供客服联系入口满足平台审核与用户诉求。
- 人工后台退款成功后，按剩余天数扣减（月卡退按比例、年卡按剩余整月或比例由运营确认），扣减后 `valid_until` 减至早于当前时间则立即回落 Free；已离线缓存的付费计划包在下次校验权益时清理。
- 成本提示：支付宝 App 支付退款服务费不退回，微信按退款比例退还手续费（运营定价毛利已覆盖 0.6% 通道费）。

---

## 6. 企业咨询（B2B 线索入口）

### 6.1 入口与页面
- **入口**：定价弹层底部固定横幅「企业团体采购 / 员工健身福利？获取企业定制方案 →」+「我的」页面功能列表入口「企业合作」。免费用户浏览计划库时不强制弹，避免干扰 C 端。
- **落地页内容结构**（移动端竖屏一屏半内看完，详见 `pricing-preview.html`）：
  1. 标题区：「让企业一起动起来」——企业团体健身定制方案（面向 HR / 行政 / 工会）。
  2. 三个价值点卡片：① 按企业预算与员工画像定制训练计划；② 团队挑战赛与打卡活动支持（线下运营方案咨询，非 App 内自动功能）；③ 阶梯团体报价与专属顾问对接。
  3. 合作流程 3 步：提交需求 → 顾问 1 个工作日内联系 → 出定制方案与报价。
  4. 留资表单 + 提交成功回执。

### 6.2 表单字段、校验与后端处理
| 字段 | 字段名 | 必填 | 校验规则 |
|---|---|---|---|
| 公司名 | `company_name` | 是 | 2–60 字，去首尾空格 |
| 联系人 | `contact_name` | 是 | 1–30 字 |
| 电话/微信 | `contact_info` | 是 | 5–40 字；若以纯数字 11 位开头须符合大陆手机号正则 `^1[3-9]\d{9}$` |
| 预计人数 | `headcount_range` | 是 | 枚举：`20-50`、`50-200`、`200-500`、`500+` |
| 需求备注 | `notes` | 否 | ≤500 字 |

- **防刷**：后端校验单次提交间隔（同一 IP 60 秒内最多 1 次，同一 `contact_info` 24 小时内重复提交若内容完全一致则返回已有提交成功但不重复推群）；简单滑块/图形验证码在单日单 IP 提交 >3 次后再触发，平时零打扰。
- **处理链路**：`POST /api/v1/enterprise/leads` → PostgreSQL 事务写入 `enterprise_leads`（状态 `NEW`）→ 立即返回 `201 { lead_id, message }`（**接口响应不阻塞企微推送**）→ 后台异步任务推送**企业微信群机器人 Webhook**。
- **企微推送消息模板**（Markdown 类型）：
  ```
  **新企业咨询线索（MVP）**
  公司：<font color="comment">{company_name}</font>
  联系人：{contact_name}（{contact_info}）
  预计人数：{headcount_range} 人
  需求：{notes 或「未填写」}
  提交时间：{created_at}
  ```
  推送失败（网络超时或非 errcode=0）在 `webhook_deliveries` 记录失败并按 1m/5m/15m 重试 3 次；因线索已落库，永不丢单，销售也可从数据库导出 CSV。

---

## 7. 动作库与训练计划内容方案

### 7.1 规模与分布
- **80 个标准动作**分布建议：
  - 胸部（12）、背部（14）、肩部（10）、腿部/臀部（18）、手臂（10）、核心/拉伸（16）。
  - 按器械覆盖：徒手/居家无器械约 35 个，哑铃约 20 个，杠铃/健身房固定器械约 25 个。
  - 前 40 个标记 `free=true`（Free 可看完整详情），其余 40 个为 Pro/Max 专属（含更高阶变式与器械动作）。
- **16 套预制训练计划**分布建议：
  - 4 套 Free（新手全身燃脂 4 周、新手徒手增肌入门 4 周、办公室肩颈拉伸 2 周、居家核心唤醒 2 周）。
  - 8 套 Pro（三分化推拉腿、五分化增肌、哑铃全身循环、减脂 HIIT 低冲击版、体态改善圆肩驼背专项、翘臀腿精雕、器械入门全身计划、进阶上肢力量突破）。
  - 4 套专项进阶模板（力量突破 / 体态精雕等）：Pro 与 Max 均可练。**统一规则：16 套预制计划全部由 Pro 解锁；Max 独占「自适应计划生成、周度调训与深度报告」**，不靠多几套模板硬凑档位差。

### 7.2 媒体与数据结构（Lottie 矢量骨骼动画）
- 每个动作配一个 Lottie JSON 骨骼示意动画：时长 2–3 秒无缝循环，分辨率无关，单文件目标 **20–60KB**（关键帧精简，不带嵌入位图）。附一张首帧 WebP 静态缩略图（宽 240px，<8KB）用于列表未播放占位与减少动画解码开销。
- **全部 80 个 Lottie + 首帧图随 App 内置**（总体积预算 80 × 70KB ≈ **5.6MB**），计划模板 JSON 内置，保证**离线 100% 可用**、无 CDN 加载白屏与流量延迟。
- 动作 JSON/表结构：`id, slug, name_zh, body_part, equipment, difficulty(1-3), is_free, default_sets, default_reps, rest_seconds, steps_json, mistakes_json, breathing_tip, lottie_asset, thumbnail_asset, substitution_ids_json`（每个动作预置 1–3 个同肌群替代动作 ID，供 Pro 跟练换动作直接读取）。

---

## 8. 客户端技术架构与性能方案

### 8.1 技术栈锁定
- **语言与 UI**：Kotlin 2.x + Jetpack Compose（Material 3，深色高对比运动主题为主，跟练页强制深色防刺眼）+ Navigation Compose。
- **依赖注入**：Hilt（编译期生成，无运行时反射开销）。
- **架构模式**：轻量 UDF（单向数据流：ViewModel 暴露 `StateFlow<UiState>`，UI 发 `Event`），不引入重型 MVI 框架。
- **本地存储**：Room（Kotlin 直接使用，唯一数据库与 Migration 所有者）。游客训练记录先写 Room，登录后按 `client_uuid` 去重上传合并。
- **网络与图片**：Retrofit + OkHttp（`kotlinx.serialization` 解析 JSON）+ Coil（Compose 集成）+ Lottie Compose（开启 composition 缓存，列表滑动时非可视项不渲染动画帧）。
- **异步**：Kotlin Coroutines + Flow。跟练计时以 `SystemClock.elapsedRealtime()` 差值驱动 UI 倒计时，杜绝协程循环漂移。

### 8.2 模块结构建议
```
:app
:core:ui            # 主题、通用组件、Lottie 播放器封装
:core:database      # Room entities / DAO / Migration / 预置内容导入
:core:network       # Retrofit API、Token 拦截器、支付 SDK 桥（微信 WXPayEntryActivity）
:core:engine        # AdaptiveEngine 接口 + Kotlin 参考实现 + Rust(UniFFI) 实现切换
:feature:home       # 首页、计划库、计划详情
:feature:workout    # 动作库、动作详情、跟练页、打卡统计
:feature:billing    # 定价弹层、我的、订单、权益同步
:feature:enterprise # 企业咨询页
:engine:rust        # Rust crate（自适应计划引擎 + UniFFI 定义）及 cargo-ndk 构建脚本
```

### 8.3 性能预算（写入验收标准）
| 指标 | 目标值 | 验证方式 |
|---|---|---|
| 冷启动 TTID（Time to initial display）中位数 | **< 500ms**（有 Baseline Profile） | Macrobenchmark 1.5.0，报 `Partial()` 与 `None()` 两组 |
| 跟练页滚动与勾选动画帧率 | 60Hz 设备无 jank；120Hz 设备目标 >110fps | Macrobenchmark FrameTiming / 真机 GPU 渲染分析 |
| 动作库本地查询 80 条耗时 | < 16ms | 真机微基准（预热 50 次后测均值） |
| Max 自适应计划单次生成（Rust） | **< 50ms**（且比优化后 Kotlin 实现快 1.5–2x 才启用） | 开发验收微基准（固定随机种子，A/B 交替防热节流） |
| Release 首包下载体积（arm64-v8a APK） | **< 25 MB**（Rust 增量预算 ≤ 1.5–2 MB） | 构建产物实测 |

### 8.4 Rust 边界细则（对应 ADR-0002）
- UniFFI 版本 `0.33.0`（默认 Kotlin JNA 后端，记得 `jna` 依赖使用 `@aar` 分类器打包 Android so）。
- 接口设计原则：**粗粒度、纯函数、少往返**。一次传入完整用户参数与历史摘要，一次返回完整计划草稿，禁止「逐动作逐个 FFI 调 Rust」造成 N 次跨边界拷贝。
- 核心接口（UDL 概念示意）：
  - `generate_plan(request: AdaptivePlanRequest, seed: u64) -> Result<AdaptivePlan, EngineError>`（输入目标、经验等级、器械列表、每周天数、单次时长、动作库摘要，输出分周分训练日的动作/组次/强度 RPE 计划）。
  - `adjust_next_week(request: AdaptivePlanRequest, last_week: WeekCompletionSummary, current_plan: AdaptivePlan, seed: u64) -> Result<AdaptivePlan, EngineError>`（根据上周完成率与主观强度 RPE 反馈调整下周组数/次数/建议负重比例）。
- Rust 内部 catch panic 边界转为 `EngineError`，不抛跨 FFI panic；`panic="unwind"`（不用 `abort`，保证 `catch_unwind` 兜底有效）。
- `build.rs` 生成 Kotlin 绑定输出到 `build/generated/uniffi`，通过 `cargo-ndk -t arm64-v8a build --release` 编译 `.so`；仅在首次进入「生成自适应计划」或后台闲时通过单例初始化加载库。

---

## 9. 后端技术架构与数据模型

### 9.1 技术栈
- **运行时/框架**：Node.js 22 LTS（或 Bun，生产推荐 Node 22 稳定）+ **TypeScript + Hono**（轻量、启动快）。
- **数据库**：**PostgreSQL 16**（自带事务、行锁与唯一约束解决全部幂等问题，**MVP 不引入 Redis**）。
- **ORM/SQL**：Drizzle ORM 或 `postgres.js` 原生 SQL（推荐 `postgres.js` + 手写 SQL migration，简单透明无魔法）。
- **部署**：国内云 ECS / 轻量应用服务器（2C4G 起步）+ Docker Compose（app + postgres）+ Nginx/Caddy 反向代理自动 HTTPS。域名须完成 ICP 备案。
- **日志与告警**：Pino 结构化日志，支付验签失败/企微 webhook 连续失败打 ERROR 并可通过企微机器人另发一条「系统告警」。

### 9.2 核心数据表草案（PostgreSQL）
```sql
-- 用户
CREATE TABLE users (
  id BIGSERIAL PRIMARY KEY,
  wechat_openid TEXT UNIQUE,          -- 安卓 App 微信授权 openid（unionid 可另加列）
  phone TEXT UNIQUE,                  -- E.164 或 11 位大陆手机号
  nickname TEXT NOT NULL DEFAULT '健身用户',
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- 当前权益（一行一用户，事务更新）
CREATE TABLE user_entitlements (
  user_id BIGINT PRIMARY KEY REFERENCES users(id),
  tier TEXT NOT NULL DEFAULT 'FREE' CHECK (tier IN ('FREE','PRO','MAX')),
  valid_until TIMESTAMPTZ,            -- FREE 为 NULL
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- 订单（单次购买固定时长）
CREATE TABLE orders (
  id BIGSERIAL PRIMARY KEY,
  out_trade_no TEXT NOT NULL UNIQUE,  -- 商户订单号，全局唯一
  user_id BIGINT NOT NULL REFERENCES users(id),
  plan_tier TEXT NOT NULL CHECK (plan_tier IN ('PRO','MAX')),
  duration_days INT NOT NULL CHECK (duration_days IN (30, 365)), -- 月卡30/年卡365
  amount_fen INT NOT NULL,            -- 金额以分为单位：2500/15800/4900/29800
  channel TEXT NOT NULL CHECK (channel IN ('WECHAT','ALIPAY')),
  status TEXT NOT NULL DEFAULT 'CREATED'
    CHECK (status IN ('CREATED','PAYING','PAID','FULFILLED','CLOSED','REFUNDING','REFUNDED')),
  transaction_id TEXT,                -- 微信 transaction_id 或支付宝 trade_no
  paid_at TIMESTAMPTZ,
  fulfilled_at TIMESTAMPTZ,
  closed_at TIMESTAMPTZ,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_orders_user_status ON orders(user_id, status);

-- 企业咨询线索
CREATE TABLE enterprise_leads (
  id BIGSERIAL PRIMARY KEY,
  company_name TEXT NOT NULL,
  contact_name TEXT NOT NULL,
  contact_info TEXT NOT NULL,
  headcount_range TEXT NOT NULL CHECK (headcount_range IN ('20-50','50-200','200-500','500+')),
  notes TEXT,
  status TEXT NOT NULL DEFAULT 'NEW' CHECK (status IN ('NEW','CONTACTED','WON','INVALID')),
  client_ip TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- 企微 Webhook 投递记录（异步重试与审计）
CREATE TABLE webhook_deliveries (
  id BIGSERIAL PRIMARY KEY,
  lead_id BIGINT NOT NULL REFERENCES enterprise_leads(id),
  attempt_count INT NOT NULL DEFAULT 0,
  next_retry_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  last_error TEXT,
  delivered_at TIMESTAMPTZ
);
```

### 9.3 API 契约清单（前缀 `/api/v1`）

| 方法 | 路径 | 鉴权 | 说明 |
|---|---|---|---|
| `POST` | `/auth/wechat` | 无 | 入参 `{ code }`，后端向微信换 openid 建/查用户，返回 `{ accessToken, refreshToken, user, entitlement }` |
| `POST` | `/auth/sms/send` | 无 | 入参 `{ phone }`，发验证码（限流） |
| `POST` | `/auth/sms/login` | 无 | 入参 `{ phone, code }`，返回同上 token 结构 |
| `GET` | `/me/entitlement` | Token | 返回 `{ tier, validUntil }`；顺带触发 48h 内 PAYING 订单异步查单补偿 |
| `GET` | `/billing/products` | Token/无 | 返回服务端定价配置（`PRO_MONTH` 2500 分、`PRO_YEAR` 15800 分、`MAX_MONTH` 4900 分、`MAX_YEAR` 29800 分）——**价格必须以后端为准，客户端写死价只做兜底展示，防改包** |
| `POST` | `/orders` | Token | 入参 `{ productCode, channel }`。Max 有效时买 PRO 返回 409；生成 `out_trade_no`（如 `FM20261224...`）与金额入库，调微信/支付宝下单返回客户端拉起参数（微信返回二次签名后的 `appId, partnerId, prepayId, packageValue, nonceStr, timeStamp, sign`；支付宝返回签名后 `orderString`） |
| `GET` | `/orders/{outTradeNo}` | Token | 查询本用户订单状态 |
| `POST` | `/orders/{outTradeNo}/sync` | Token | 主动查单补偿：非终态则调查单 API，已支付则幂等发放权益 |
| `POST` | `/callbacks/wechat-pay` | 无（平台验签） | 校验 `Wechatpay-Signature` 头（平台证书/微信支付公钥），APIv3 密钥 AES-GCM 解密 resource，核对 `out_trade_no/amount/appid/mchid`，幂等发放，5 秒内返回 `{ "code": "SUCCESS" }` |
| `POST` | `/callbacks/alipay` | 无（公钥验签） | RSA2 验签 + 核对 `out_trade_no/total_amount/app_id/seller_id`，仅 `TRADE_SUCCESS` 或 `TRADE_FINISHED` 发货（`TRADE_FINISHED` 不可再退款），成功响应纯文本 `success` |
| `POST` | `/workout-records/sync` | Token | 批量上传本地跟练记录 `{ records: [...] }`，按 `clientUuid` 唯一约束幂等去重，返回服务端最新记录 |
| `POST` | `/enterprise/leads` | 无（限流） | 企业咨询表单提交，见第 6 节 |

---

## 10. 支付、资质与上架落地路径

依据调研票据 [《调研：国内安卓虚拟订阅支付合规与上架资质》](https://github.com/auulb/fitness-mvp/issues/2)（详细来源见分支 `research/cn-payment-compliance` 报告）：

1. **主体与收款顺序（推荐低成本快速闭环）**：
   - 先向省通管局与目标商店工单确认「自营固定时长健身会员是否需 ICP 许可证」（确认不需要则注册**个体工商户**最省；若需要则注册公司且注册资本 ≥100 万）。
   - 支付：**支付宝 App 支付先行签约 + 微信「新商户号入驻时同步申请 APP 支付」并行**。
     - 微信：千万不要先开商户号留空再后补（后补强制要主流商店上架链接且需手动绑定 AppID）。新商户号同步申请 APP 支付时上架链接选填。
     - 支付宝：未上架可凭「首页/商品服务页/支付流程页」三截图 + 拟定名称签约，但有 **30 天提额窗口**（30 天内须上架并提额）；开放平台自研应用必须走通「应用上线」审核。
   - 微信开放平台移动应用审核（拿 AppID）：未上架时勾选未上架，提交**已 ICP 备案官网 + 完整交互流程图**（不要只填一个 APK 直链）。官网域名与 App 备案主体保持一致，四方名称统一。
2. **备案与软著**：
   - 网站 ICP 备案（管局法定 20 个工作日）→ 工信部 App 备案（法定 20 个工作日，App 内「设置/关于」页展示服务备案号并链接 `beian.miit.gov.cn`）。
   - 软著自办官费 0 元（受理后 60 日）；若急需上要求软著的商店，可先用 200–800 元的 APP 电子版权证书加速。
   - 微信开放平台开发者认证 300 元。
3. **首发渠道（普通非联运，自接微信/支付宝，商店分成 0%）**：
   - 首选：**备案官网直接下载 APK** + **华为应用市场（非联运普通上架）** + **OPPO 软件商店**（小米次之，注意小米运动权限白名单要求）。
   - 暂不首选：vivo（官方明文不收录「运动计步类」，上架前需再确认类目口径）；应用宝（支付条款对自接三方支付有解释不确定性，首发后段再工单确认）。
   - 提审如实勾选「应用内付费」，附测试账号与审核说明；**严禁隐藏支付过审后热更新偷开支付，严禁引导加微信转账开会员**。
4. **隐私与合规底线**：
   - 首启弹窗「同意」前不初始化任何第三方 SDK（微信/支付宝 SDK 在用户同意隐私政策后或首次触发支付时再按需初始化/调用）。
   - 最小权限：健身跟练工具默认只申请网络、震动（休息倒计时提醒）、前台服务/保持屏幕常亮相关；不强制要通讯录、定位、电话权限（如需本地离线通知提醒用 `AlarmManager`/WorkManager 精确闹钟权限在安卓 14+ 注意默认拒绝，优先用应用内提醒与通知权限 `POST_NOTIFICATIONS` 运行时申请）。
   - 设置页必须提供「账号注销」（后端提供注销接口或工单注销入口并在规定时限内删除个人数据）。

---

## 11. 验收测试清单（交付开发自测用）

### 11.1 订阅与支付用例
- [ ] 游客免费跟练 Free 计划全流程可走完并保存本地打卡，全程不强制登录。
- [ ] Free 点 Pro 计划/Pro 动作详情/替换动作/月度图表正确弹出定价弹层；点击「体验日」可跟练第 1 个训练日，练完再次进入被正确锁定。
- [ ] Pro 购买月卡成功后立即变 Pro，`valid_until = now + 30天`；Pro 剩 10 天时再买 Pro 年卡，`valid_until` 变为 30+355 相对基准的正确顺延值（总 375 天自当前时刻算）。
- [ ] Pro 剩 20 天时升级买 Max 月卡：立即变 Max，且到期时间为 `原 Pro 到期时间 + 30天`（剩余天数并入）。
- [ ] Max 有效期内前端 Pro 按钮禁用、后端直接下单 PRO 返回 409。
- [ ] 模拟客户端支付成功回调但杀掉 App（服务端回调延迟 10 秒）：用户重开 App 进入「我的」，触发 sync 后权益到账且不重复发单。
- [ ] 重复收到同一笔微信/支付宝回调：只发一次权益，`orders` 状态稳定为 `FULFILLED`。
- [ ] 篡改客户端金额（如改包传 1 分钱）：后端始终用服务端 `productCode` 对应金额下单与核对回调金额，验签失败/金额不符拒绝发货并告警。
- [ ] Max 到期（测试环境改库缩短到期时间）后回落 Free：自适应计划重新生成锁定、已生成计划只读可见。

### 11.2 企业咨询用例
- [ ] 定价页底部横幅与「我的」入口均能进入企业咨询页。
- [ ] 公司名/联系人/电话微信/预计人数为空或格式非法时前端拦截并提示；合法提交返回 201 且数据库落行。
- [ ] 模拟企微 Webhook 地址不可达：表单提交接口仍在 300ms 内正常返回成功，后台按 1/5/15 分钟重试记录，数据不丢。
- [ ] 同一表单 60 秒内重复提交被限流，页面友好提示「已收到提交，请勿重复操作」。

### 11.3 性能验收
- [ ] Macrobenchmark 跑通冷启动 TTID 中位数 <500ms（分别输出 Baseline Profile `Partial()` 与 `None()` 数据）。
- [ ] 对比 Kotlin 版与 Rust 版自适应引擎：相同 seed 输出结构一致（动作数/总组数约束满足），统计 Rust 端到端耗时是否 <50ms 且达到 Kotlin 的 1.5–2x 速度；不达标则切换配置到 Kotlin 实现上线（`AdaptiveEngine` 接口不变）。
- [ ] 80 个动作滚动列表开启 Profile 后无掉帧，非可视卡片 Lottie 不播放。

---

## 12. 建议开发排期顺序（实施交接）

1. **第 0 周（立即并行启动人工资质）**：主体注册与通管局确认 → 域名/云购买与官网备案 → 软著/电子版权证书 → 微信开放平台认证与移动应用提审（走未上架官网方案）→ 微信新商户号同步申请 APP 支付 + 支付宝 App 支付签约。
2. **第 1–2 周（后端与内容底座）**：Hono + PostgreSQL 表与鉴权 API、微信/支付宝沙箱/小额真单回调联调、Max 自适应引擎规则算法（先写 Kotlin 版跑通）+ 80 个动作与 16 套计划 JSON 内容整理与 Lottie 资产制作。
3. **第 2–4 周（安卓核心开发）**：Room 预置内容、首页/计划/动作库/跟练/统计 8 页开发，Lottie 骨骼动作与离线跟练打磨，性能优化与 Baseline Profile。
4. **第 4–5 周（商业化与收口）**：定价弹层与支付全链路、企业咨询页与企微 Webhook、Rust 引擎接入基准对比与切换、隐私合规自测、打包上架与备案号展示、支付宝 30 天提额收口。
