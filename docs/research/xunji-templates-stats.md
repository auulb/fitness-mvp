# 训记个人模板、动作历史、训练统计与回收站机制解剖

> 对应票据：[《【Research】训记个人模板、动作历史、训练统计与回收站机制解剖》](https://github.com/auulb/fitness-mvp/issues/26)（属于父地图[研究地图票据](https://github.com/auulb/fitness-mvp/issues/22)，下游阻塞[跟练记录相关子票据](https://github.com/auulb/fitness-mvp/issues/30)与[计划体系相关子票据](https://github.com/auulb/fitness-mvp/issues/31)）。
> 研究对象：训记 Android v7.0.336（`com.trainnote.rn`）React Native Metro bundle 的纯静态预切分模块；未使用 Frida、未改动模拟器与原 APK。
> 本机原始资料：`/Users/jwj/dev/Work Buddy/逆向大法/work/xunji/modules/<moduleId>.js`（索引 `module_index.json`），中间产物在 `work/xunji/templates-stats/`（不入库、不上传）。下文 moduleId 均指该目录文件号。
> 标注约定：**【实证】** = 直接读到 SQL/JS 分支或网络载荷；**【推断】** = 由客户端代码推出的服务端行为或架构推论。摘录仅保留短句以佐证逻辑，面向净室重写。

## 1. 个人模板全生命周期

### 1.1 数据模型、存储与云同步

- **SQLite 表结构【实证】**（模块 `4121` `createTemplateTable`，文件夹 `folders` 同文件）：
  ```sql
  CREATE TABLE IF NOT EXISTS templates(
    id INTEGER PRIMARY KEY NOT NULL, name VARCHAR(128), movement TEXT, rules TEXT,
    belongto VARCHAR(128), color VARCHAR(32), local_order INTEGER, version INTEGER );
  -- folders: id, name, uniqueid, local_order, version
  ```
  - `movement` 是动作数组 JSON（动作顺序即数组顺序；超组含子动作 `moves`，组含 `sets`、`setType`、`weight`、`reps`、`left_weight`、`dropset`、`done`、`comment` 等）；`rules` 为按动作 key 索引的规则对象 JSON。
  - `belongto` 存所属文件夹 `uniqueid`；空串 `""` 是默认虚拟集「我的模版集」（不是数据库里的一行文件夹）。
  - **关键事实：`templates` 表没有 `delflag` 列**，模板删除是物理删除，不进回收站；`folders` 同样没有 `delflag`。
- **Redux / Saga 与本地双写【实证】**：命名空间 `template`（`6723`），本地 SQLite 写入后同步一份到 AsyncStorage（键 `<openid>template_key<id>`、`<openid>folder_key<uniqueId>`），变更通过 `POST("/convertLocalToV3", {folders:[], list:[...version...]})` 上传；`updateTemplate` 每次本地 `version = version + 1`，除非显式 `updateToNet:false`。
- **云同步协议【实证】**（`5611`）：先 `POST_GZIP("/TemplateV3CompareLocalAndNet", {version: {id或localid: version}})`，用版本图 `CompareTwoObject` 得出四类差集：`addLocalMap`（`/fetch_template_v3_with_localid` 拉回后本地插入）、`addNetworkMap`（`/convertLocalToV3` 上传）、`delLocalMap`（**本地物理删除** `delTemplate`）、`updateLocalMap`（拉云端覆盖本地）。无服务端 `localid` 映射的孤儿模板若所属文件夹不存在，会先把版本置 `-1` 走 `/del_template_v3_batch` 再上传。整体是「整数版本号 + 无墓碑物理删除」模型，多端并发删除依赖版本对比而非软删除墓碑。
- **官方预制计划独立建表【实证】**（`4121`）：
  ```sql
  CREATE TABLE IF NOT EXISTS platformPlans(
    id INTEGER PRIMARY KEY NOT NULL, templateid VARCHAR(64), planid VARCHAR(64),
    datestr VARCHAR(64), dayType VARCHAR(64), color VARCHAR(64), workout TEXT);
  -- 另有 platformplanrules(id, templateid, movekey, planid, rules)
  ```
  `isPlatformplan({templateid})` 查 `platformPlans`（`4121`），命中即为官方计划实例。官方计划训练记录**不能复制、不能移动**：`5511` 直接弹「官方计划无法进行复制」「官方计划无法被移动，只能删除」。模块 `5899`（路由 `Template`）实际是官方计划导入选择页（`GET /newplan`，标题「选择要导入的模版」），不是个人模板主页；个人模板管理主组件是 `5494`。

### 1.2 新建、另存、编辑、复制与分组排序

- **新建空白模板【实证】**（`6723` `createTemplate`）：`id = Date.now()`，`name` 默认 `"未命名模版"`，`belongto` 默认 `""`，`rules` 默认 `{}`，`version:1`，`order` 取当前数组长度；写库后异步上云。动作数上限 `MAX_MOVEMENT_COUNT = 40`（`5357` 定义，在 `5511` 另存时检查）。
- **训练另存为模板【实证】**（`5511` `onSaveToTemplate`）：先校验动作数 `<= 40`，再弹出文件夹选择列表（首项 `{uniqueId:"", name:"我的模版集"}`），dispatch `createTemplate` 传 `{belongto: 文件夹uniqueId, movement: t.movement, name: t.title || (t.datestr + "训练")}`。注意这里**直接保留训练里的原 `movement`**（含已完成 `done` 标记），不做 `CleanSet`；等到以后「开始模板」或「套用日历」时才统一清洗。不传 `rules`（新模板规则为空对象）。
- **复制模板【实证】**（`5494` `onCopyTemplate`）：调 `createTemplate({belongto, movement: t.movement, name: t.name + "[复制]"})`——**不复制 `rules` 与 `color`**（仅字段缺省回退）。
- **编辑模板【实证】**（`5506` `EditTemplate` 浮层 + 编辑器 `4221`）：编辑态保存 `{id, movement, name, volume, currentcolor, rules}`；底栏提供配色、开始训练、添加动作、统一休息、实时模板容量（`CaculateVolume(movement, true)`，第二参数 `true` 忽略 `done` 计算名义容量）。`onSave`（含返回手势/返回键触发）会 `flushSync()` 取编辑器最新动作列表，dispatch `updateTemplate({templateid:id, name, movement, color, rules})`，并清理已移除动作 key 对应的 `rules` 项。从历史训练导入到编辑器（`makeData`）时会置 `done=false`、`doneVolume=0`、删 `sets[].comment`。
- **排序与文件夹【实证】**（`5494`、`6723`）：
  - 拖拽排序 `reorder` 把新下标写回 `order`/`local_order`，逐条本地更新（`updateToNet:false`）后批量上云；文件夹展开状态存 AsyncStorage `openFolder`。
  - `moveToFolder` 改模板 `belongto` 为目标 `uniqueId` 并 `updateTemplate`；「移动」菜单缺省目标可回到 `""`。
  - 删除有两套逻辑：文件夹菜单的 `delFolderWidthTemplate`（UI 警告「操作不可逆」）连文件夹内模板一起物理删除并调 `/del_folder_v3`；saga 里另有 `delFolder` 保留模板、把其 `belongto` 重置为 `""`（主 UI 未暴露该入口）。默认集「我的模版集」（`uniqueId:""`）不允许删除。

### 1.3 应用到今天 / 某天、开始训练与默认重量次数保留

「套用模板」在训记分两条不同链路，净室设计时应明确区分「立即开练」与「排期到日历」：

1. **立即开始训练（写入今天并进入训练页）【实证】**（`5494` `onStartTemp`、`2542` `onStartTemplate`/`onAgain`）：
   - `2542` 支持第二参数强度系数 `n`（`parseFloat(n)` 有效且 `!==1` 时把非 0 组 `weight` 乘系数，`Math.round(x.toFixed(1))` 保留 1 位小数），并把 `left_weight` 同步为 `weight`。
   - 最终载荷 `{movement: CleanSet结果, datestr: 今天YYYY-MM-DD, start:0, end:0, types:[], title: 模板名, templateid: 模板id, color: 模板color||""}`，dispatch `createTrain` 后 `StartTrain` 进入训练。
2. **套用/排期到日历任意一天（不立即进入训练）【实证】**（菜单 `template_input_calendar` -> `CopyToHist` `5509` + 历史日历 `5510`）：
   - `5509` 内嵌 `5510`，底部横向色块可切换同 `belongto` 下的其他模板（`currentTemplateId`）。`onInsertToHistDayPress(date)` 调 `5510.onInsertToHist(t, currentTemplateId)`：
     - 伪代码（`5510`）：`CleanSet(o.movement)` -> `dispatch({type:"createTrain", payload:{body:{movement:n, datestr:t, start:0, end:0, types:[], title:o.name, templateid:o.id, color:o.color||""}}})`。
     - **不做同日冲突合并/覆盖询问**，同一天可以并存多条 `localtrains` 记录（每条有独立自增 `id`）。
   - 页面提示「点击上面任意一天将模版安排上去，长按可清除」。**长按清除有实证怪癖**：`5510` 发 `cleanOneDayTrain({datestr:n, templateid})`，但 saga `5247` 只按 `t.datestr === f` 过滤当天**全部**训练调 `deleteTrain`（软删 `delflag=1`）并逐个 `POST /local_delLocalTrain_v2`，`templateid` 参数实际未参与过滤。
3. **从已有训练复制/移动到今天或某天【实证】**（`5511`、`5510`）：
   - `copy2Today`（`5511`）：非官方计划才可用，`CleanSet` 后 `createTrain` 到 `datestr = 今天`，保留 `templateid` 与 `title`；`note` 重新序列化时**只保留 `trainColor`，丢弃心得文字**。
   - `5510` 日期选择器回调区分 `putType`：`"move"` 改 `datestr` 后 dispatch `updateTrainWithDatestr`；`"copy"` 同样 `CleanSet` 后 `createTrain` 到新日期。若目标日期是今天，延迟自动 `navigate("Home")`。
4. **模板改动同步到未来训练【实证】**（`6723` `updateTemplateAndDayAfter` / 辅助函数 `F`，由 `2542` 按 `templateSyncMode === "template_only"` 分流）：
   - 条件 `moment().diff(t.datestr, "day") < 0 && t.templateid?.toString() === templateId`：**只更新严格晚于今天（明天起，不含今天）且 `templateid` 相同的训练**，把整场 `movement` 替换为 `CleanSet(新模板movement)` 后 `updateTrain`；`template_only` 模式只改模板本身。

**默认重量与次数的保留/清洗规则（`CleanSet`，模块 `2543`）【实证】**：
- 保留：`sets[].weight`、`reps`（转字符串）、`left_weight`、`dropset` 等计划量，动作顺序与结构。
- 清洗：`done:false`、`time:0`、`doneVolume:0`、`doneMap:{}`、`rpe:undefined`、`difficulty:undefined`；tabata/stretch/record 类另清 `reps` 或时间字段。
- 组备注 `sets[].comment` 由 AsyncStorage `defalut_copyComment` 控制，**默认保留**（`null` 视为 `"true"`）。因为重量次数原样留在模板 `movement` 里，模板本身就是「计划重量次数模板」，历史表现回填另由递增规则和历史索引负责（见下）。

### 1.4 两套并存的递增机制（默认重量次数之外的自动推进）

- **机制 A：双重递增规则（Double Progression，默认关闭）【实证】**（开关 `5609` 读 AsyncStorage `use_rules_switch_templates`「使用递增规则开始训练」，**默认 `false`**；算法 `5612` `applyProgressionRules`；UI `5596`；一键智能推荐 `5597`）：
  - `rules[moveKey]` 字段：`{startReps, repsIncrement, targetReps, weightIncrement, resetReps}`。
  - 开启开关且存在同 `templateid` 上次训练（`queryLastLocalTrainsWithTemplateid`，SQL `where templateid=... and delflag=0 order by datestr DESC, id DESC limit 1`）时逐动作计算：
    - 取上次非热身组列表，若为空或存在未完成组（`done !== true`），**不改动**模板原重量次数。
    - 若所有非热身组上次 `reps >= targetReps`：普通动作每组 `weight += weightIncrement`、`reps = resetReps`；名称含「辅助」/`Assisted` 的辅助动作反向 `weight -= weightIncrement`（下限 0）。
    - 若未全部达标：`weight` 不变，`reps = min(上次reps + repsIncrement, targetReps)`（次数封顶 `targetReps`）。
  - `5597` 一键按动作元数据（`pattern/type/equipment_std/unilateral` 等）生成参数：如 Compound 6–10、Isolation 10–15、杠铃复合步长 5kg、哑铃 2.5kg、单侧减半到 1.25kg。
- **机制 B：成长值/升级规则（模板卡片确认流，与开关无关）【实证】**（`5494` `onStartTemp` + `5498` 确认弹窗 + `4288` `loadExpForCustom`）：
  - 点开始模板先查上次同模板「universal plan」记录，统计满足 `standardWeight`（辅助 `help` 动作重量条件反向 `<=`）且 `done` 的非热身组数是否达到 `overSets`（`currentProgress >= 1`）。
  - 达到条件则弹 `rulecheckermodal` 让用户选：选 `"newNext"` 把非热身组 `weight` 改为 `standardWeight + rules.weight`（增量）、`reps` 改为 `overReps`，并写回 `rules[key].standardWeight` 保存模板；选 `"origin"` 或取消用原模板。
  - 两套机制串行叠加：先跑机制 B 弹窗更新模板基准，再 `CleanSet`，再按开关跑机制 A。
- **周期安排（`template_arrange` 安排到周期）【实证】**（弹窗 `5602`，保存 saga `6727` `orderSchedule`）：支持按星期（`weekday` 数组）或自定义 `{start, repeat}`（每隔 `repeat` 天循环，配日历预览）以及提醒时间/通知开关；保存时只写 Redux `schedule` 与 AsyncStorage `<openid>_Schedule_key`，**未在该 effect 中批量插入 `localtrains` 行**。【推断】周期表主要用于日历排期展示与提醒，真正落训练记录仍走开始训练或手动排期。

### 1.5 删除与分享导入

- **删除模板【实证】**：`6723` `delTemplate` 默认二次确认（`needCheck:false` 跳过），本地 `T.delTemplate(id)` 执行 `delete from templates where id=...`（物理删），再 `POST("/del_template_v3", {id})`（批量版 `/del_template_v3_batch`）。**不进回收站，不可在 App 内恢复**。
- **App 内分享码/二维码（`5678` `TemplateShareChecker`）【实证】**：
  - 编码内容：`base64(userId + "$xz$" + templateId或folder.uniqueId)`（分隔符固定 `$xz$`）。
  - 二维码文本：`JSON.stringify({说明:"请下载训记app，点击「训记-训练-顶部-扫码」", code: base64串, type: "item" | "folder"})`，用前端 QRCode 组件渲染 200px 二维码；支持分享/复制。
  - 文本码/剪贴板兼容：解析剪贴板时含 `¢` 取 `split("¢")[1].split("¢")[0]` 走模板 `parser`，含 `★` 走文件夹 `parserFolder`；若 JSON 含 `trainid` 则走另一条「训练记录分享」链路（`/get_train_by_id`）。
  - 拉取预览：单模板 `POST("/local_getusertep_v3", {userid, templateid})` 返回 `{template, name:分享者昵称}`；文件夹 `POST("/local_getuserfolders_v3", {userid, uniqueid: uniqueId === "" ? "empty" : uniqueId})` 返回 `{folder, templates}`。
  - 导入流程：预览动作与说明 -> 选目标文件夹（无自定义文件夹时直接存 `belongto:""`）-> `CreateMovementBeforeCopy`（`5680`）把不在本地动作库的自定义动作 key 调 `/fetchMovementv3`（带原作者 `userOpenid`）拉取并 `/copy_movement_videos` 复制视频资源、本地建动作 -> `createTemplate` 生成本地新 `Date.now()` id 入库。
  - **两个实证缺陷/细节**：① 单模板导入 `onCopyToLocal` 只传 `{belongto, movement, name}`，**丢了 `rules`**；文件夹导入 `recusiveCreateTemp` 传了 `rules`，且新建文件夹改名为 `"☁️" + folder.name`。② 分享码引用的是原作者云端的活模板 id，原作者删改后扫码方会看到「此模版码已失效，模版可能已经被原UP主删除或修改」——不是不可变快照。
- **海报分享（`5902` `ShareTemplate`）【实证】**：`POST("/get_miniapp_qrcode", {templateid})` 取微信小程序码，`GET("/get_userinfo")` 取作者昵称头像，ViewShot 截屏生成「模板名 + 动作名与各组次数（海报只画 reps 未画重量）+ 小程序码（长按扫码使用本模版）」PNG，分享微信会话（scene 0）/朋友圈（scene 1）/保存相册；小程序参数回流走训练分享接口而非直接落模板表。

## 2. `movementHistory`（动作历史）与统计页（`History`/`Satistic`）

### 2.1 动作历史入口、列表与曲线（模块 `4391` `MovementModal`）

- **入口【实证】**：训练中动作卡片三按钮之一「历史」（`4222`）-> `4221` 的 `onCheckHist`/`preview` -> `MovementModal.onCheck({previewType, info})`；`previewType === "hist"` 时默认页签切到 `"Hist"`。
- **页签结构【实证】**：枚举 `{Desc, Hist, Chart, Notes, Edit, Record}`，普通用户显示说明（Desc）、历史（Hist）、曲线（Chart）、动作备注（Notes）、编辑（Edit）。
- **Hist 列表口径【实证】**：
  - 数据源是 Redux `train.train_list`（SQL 查询已带 `delflag = 0`），**纯内存遍历，不单独发网络请求**。匹配顶层动作 `key`，也匹配超组 `moves` 内子动作（循环条件含 `T < n.moves.length && !(T > 1)` 只查前两个元素的代码怪癖）。
  - 每条 `{move, datestr, day:训练对象}` 按 `datestr` 降序、同日按训练 `id` 数值降序排列；每项展示标题（默认「未命名训练」）、日期+星期、每组 `weight/reps` 与预测 1RM，带「热」「N递」标签；空态「这个动作目前没有数据」。支持跳 `MergeData`（`5901`）/`MergeMoveData`（`6635`）合并两个动作的历史数据。
- **Chart 曲线口径【实证】**（`4391` `renderChart` + 容量库 `4106`）：
  - **逐训练场次为横轴点**（横坐标是 `datestr`，不在前端按周/月再聚合）；**默认只显示今年**，顶部可按年切换「今年 / 上一年 / 下一年 / 全部」（`moment(datestr).isSame(filterTime, "year")`）。
  - 普通力量动作只统计 `done === true && setType !== "热"` 的正式完成组；该场没有任何正式完成组则整场跳过。
  - 四类折线指标（另有 `onlyTimes`/`plus_weight` 时的「总次数」）：容量（`VolumeAry`）、组数（`setArray`，非热身 done 组数，超组按 `doneMap` 轮数）、最大重量（`MaxWeightAry`）、1RM 预测（`MaxOneRMAry`）。
  - **核心公式（`4106`）**：`oneRM(w, reps) = (w * (1 + 0.0333 * reps)).toFixed(1)`；单组容量 `E = round1(reps * (weight + (singleSide ? left_weight : 0)) * k)`，`k` 在 `kg` 为 1、`lbs` 为 `0.4532`（`自weight`/`times` 强制 `k=1`，`有氧` 为 0），递减组 `dropset` 各段累加，`plus_weight` 另加自重基数 `currentWeight`；动作总量 `oneSide` 最后乘 2。`help` 辅助动作净负重用 `currentWeight - weight`。
  - 有氧/记录类（`exetype` 为 `cardio`/`record`）：时间取 `parseInt(t.time) > 0 ? parseInt(t.time) : (parseInt(t.trained_seconds)||0)`，距离取 `reps`（`unit==="km"` 时乘 1000 转米），配速序列存 `距离/时间`；展示「距离」「配速」「累计时间」。Tabata 不画力量曲线。
- **历史索引回填 `histindex`【实证】**（`4121`）：表结构 `(id, datestr VARCHAR(16), key VARCHAR(128), move TEXT)`；`fetchHistIndexMove` 查 `datestr < "当天 00:00:00" AND key=... ORDER BY datestr DESC LIMIT 2`，跳过当天已有记录找最近一场同动作数据，`isClear`（默认 true）把返回 `sets` 的 `done` 清 false、`doneMap={}`、`doneVolume=0`，用于训练中「沿用上次重量次数」。
- **PR 记录表 `prtables`【实证】**（`4121`）：字段 `(id, type["MaxWeight"|"MaxOneRM"], datestr, key, value, issuperset, setidx)`；完成训练 `insertBundlePR` 写入最大重量（lbs 乘 `0.4532` 后 `parseInt` 截断）与最大 `oneRM`。`insetPR` 先查 `WHERE value=? AND key=? AND type=?`：该数值未出现过才 `INSERT` 新行，出现过则按 `datestr+key+type` 执行 `UPDATE`（同动作多次突破同值历史会互相覆盖日期，逻辑较粗糙）。当日 PR 角标由 `fetchPR` 比对「返回记录 `datestr` 等于当前日期」得出。

### 2.2 历史与统计双页签容器（`6160`）与旧/新统计

- 容器 `6160` 两页签：`历史`（`hist_hist`）渲染日历组件 `5510`（月切换、自定义周起始日 `calandar_first_day` 存 AsyncStorage、月报/年报入口 `MonthStatementRemake`/`YearStatement2025` 等，红点「月报已出」）；`统计`（`hist_Statics`）按设置项 `default_useOldSta` 选择旧统计 `6054`（基于 `6055`）或新统计 `6161`。
- `default_useOldSta` 默认值 `false`（`6725` 第 88–91 行 `default: !1, current: !1`），即默认使用新统计 `6161`。
- 历史日详情（`5511`）：底部菜单含编辑、复制到今天、复制到某天、移动到某天、另存为模板、写/改训练心得（`edit-notes`）、全选完成（`all-check`）、分享记录（`on-share`）与删除（`delTrain` 进软删除）。顶部设置菜单另有「管理历史记录」跳 `TrainDataPage`（`6433`）做批量管理。

### 2.3 新统计页 `6161` 六大卡片：维度、筛选、分桶与聚合

全部基于内存 `props.trainList`（已过滤 `delflag=0`）在 JS 聚合，无统计专用后端接口。

- **时间筛选【实证】**：顶部三段选择 `["周","月","年"]`（`timeFilter` 0/1/2，初始 0）+「自定义时间」（路由 `CustomTimeRange` = `6575`，起止日期选择，结束可设 `"now"` 显示「至今」，校验开始不晚于结束/今天，最近自定义区间缓存于 `6576` 可复用/长按删）+「设置」排序卡片。
  - `selector()` 单区间过滤：本周（硬编码**周一**为一周开始，周日特殊处理 `getDay()===0` 回推 6 天）00:00 至周日、本月 1 日至月末、今年 1/1 至 12/31、或自定义 `[range.start, range.end]`（`"now"` 解析为今天），条件 `moment(datestr) >= firstDay && <= lastDay`。
- **分桶器 `filterSetting`（`6161` 内部函数）【实证】**：
  - `week`：近 20 周桶（每桶周一到周日）；`month`：近 20 个月桶（月初到月末）；`year`：按 10 年跨度生成半年桶（`1/1–6/30`、`7/1–12/31`，参数 `u=2`），最后 `bubbleSort` 按 `firstDay` 升序。
  - 自定义区间（`timeFilter=-1`）按区间天数 `c` 自适应粒度：`c < 140` 按周分桶（桶数 `max(4, round(c/7))`）；`140 <= c < 600` 按月分桶（`round(c/30)`）；`c >= 600` 按年/半年粒度分桶（`round(c/180)`）。标签文字 `TimeTextFormate` 对应 `<140` 显示「周」、`<600` 显示「月」、`>=600` 显示「年」。
- **六大卡片默认顺序与名称【实证】**（`6166`）：`["TrainDayInfo","BodypartGraphic","TimeCompare","BodyPartVolume","BodyPartSets","PRandMaxout"]` = 训练概况、部位概览、运动时间、部位容量、组数对比|容量对比、最大重量与PR。用户自定义顺序存 AsyncStorage `StatisticsOrderStoreKEY`。
- **逐卡片聚合口径【实证】**：

  | 卡片 | 输入数据 | 核心计算与注意点 |
  |---|---|---|
  | 训练概况 `TrainDayInfo` | `selector()` 过滤后的 `n` | 按 `datestr` 去重统计力量/有氧训练天数（排除 `IsRestDayConstant` 休息日）；「统计有氧动作」开关 `includeCardio` 默认 `true`，开启后力量训练里的 `cardio/record/tabata/stretch/times` 动作也算有氧日；柱状对比硬编码最近 5 个桶（不随自定义 range 变）。 |
  | 部位概览 `BodypartGraphic` | `selector()` 结果 + 动作库 `MuscleData`（自定义动作查 `allCustomMove`） | `6165` `MuscleDataFilter` 产出 `{肌群: "hard"|"light"}`：非热身且 done 组映射重点/辅助肌群（stretch/cardio/record 的 `time` 非空也计入，超组按 `doneMap` 轮次），同肌群 `"light"` 可被 `"hard"` 升级。**是「重点 vs 辅助」二值刺激热力图（男女正背面 SVG），不是容量占比**；图例深色=重点，0.45 透明度=辅助。 |
  | 运动时间 `TimeCompare`（含平均力量/有氧时长） | **全量 `props.trainList` 按 `filterSetting()` 分桶**，不经 `selector()` | 单场时长 `(end - start)/3600000` 小时（需 `end-start > 0`）；有氧时长额外累加力量训练内有氧组 `trained_seconds`；均值 = 正数之和 / 桶数 `l.length`（空桶计入分母），`toFixed(1)`。 |
  | 部位容量 `BodyPartVolume` | 全量分桶；单选部位 `category`（默认「胸」，选择弹窗 `6164`） | 匹配动作类别 `movementMap[key]`（剔除组合/有氧/计时/Tabata/拉伸/热身等标签）且 `CaculateOneMoveVolume > 0` 累加；超组子动作简化为 `weight*reps*(lbs?0.45:1)`；桶均值 `parseInt(总和/桶数)` kg。 |
  | 组数/容量对比 `BodyPartSets` | 全量分桶 `filterSetting(20,20,10,1)` 后**只取前 7 个桶**；部位列表来自 AsyncStorage `STA_bodypart_storekey`（默认 11 个部位 + 自定义部位） | `setAndVolume` 0/1 切换组数或容量；每部位每桶汇总非热身 done 组数（或 `CaculateOneMoveVolume`），超组按轮次计；每桶统计 `{max, total, avg:parseInt(total/桶数)}`；管理部位跳 `BodypartSelect`（`6579`），点部位卡片跳 `PartsChecker` 看明细。 |
  | 最大重量与PR `PRandMaxout` | **`selector()` 过滤后的 `n`**（受周/月/年/自定义范围影响） | 动作列表存 AsyncStorage `STA_Moves_storekey`，默认 `["benchpress","squat","upperdumbellpress"]`（杠铃卧推/深蹲/哑铃推举），管理页 `6578`；只取 `setType!=="热" && done===true` 的组，按换算后重量排序（`bubbleSort` 比较器 `a<b` 即交换 -> 降序，`c[0]` 为最大，lbs 按 `0.45` 比）显示最大重量与原 `unit`，按 `oneRM` 排序显示 1RM 预测。细节缺陷：显示 1RM 时直接 `oneRM(p[0].weight, p[0].reps)`，未把 lbs 的 `p[0].weight` 先折成 kg。 |

  - **全局重要不一致【实证】**：时间范围选择器（`selector()`）只真正作用于「训练概况、部位概览、最大重量与PR」三张卡；「运动时间、部位容量、组数对比」直接遍历全量历史按 `filterSetting()` 分桶。因此用户切「周/月/年」时后三类看的是近 20 周/20 月趋势桶，而不是当前这一周/月总量。
  - **环比组件 `te`【实证】**：比较最后一个桶合计 `l` 与倒数第二桶合计 `u`：百分比 `((l-u)/u)*100` 取整（`u === 0` 时分母取 1），绝对差 `parseFloat(l-u).toFixed(1)`；相等显示「持平 ⚖️」，正数红色 + 👍，负数绿色 + 🤔。

## 3. 身体数据（`bodyData`）

### 3.1 字段模型、左右侧与单位

- **存储位置【实证】**：身体数据主存储在**服务端**（接口读写），`Body` 页面组件 `5843` 拉取后放组件 state / Redux；SQLite 封装模块 `4121` 中没有与 `localtrains` 对等的身体数据主表（离线弱网主要依赖服务端返回）。路由另有体重体脂专页 `WeightAndBodyfat`（`6406`）。
- **11 个基础 `type` 字符串与中文名【实证】**（`5843` `this.Size` + 简中 locale `430`）：

  | type 键名 | 中文含义 | 原生单位 | 备注 |
  |---|---|---|---|
  | `weight` | 体重 | kg（UI 可切斤） | 服务端统一存 kg |
  | `bodyfat` | 体脂 | % | 不做重量换算 |
  | `neck` | 脖围（颈围） | cm | 单值 |
  | `arm` | 臂围 | cm | 支持左右侧 |
  | `bot` | 臀围 | cm | 键名是 `bot` 不是 hip |
  | `cav` | 小腿 | cm | 键名 `cav`，支持左右侧 |
  | `shoulder` | 肩宽 | cm | 配置里 `right:true` 只是布局右栏标记，**不是右侧字段** |
  | `chest` | 胸围 | cm | 单值 |
  | `weist` | 腰围 | cm | 代码拼写为 `weist`（非 waist） |
  | `leg` | 腿围 | cm | 支持左右侧 |
  | `forearm` | 小臂 | cm | 支持左右侧 |

- **左右侧区分【实证】**：`le = { leg:true, cav:true, arm:true, forearm:true }`，仅这 4 项在录入弹窗传 `double:true`（分别填左/右值），网络请求拆成两个 `type`：`${type}_left` 与 `${type}_right`；其余 7 项不带后缀。
- **单位换算【实证】**：体重展示单位 `unit` 支持 `"kg"` 与 `"斤"`；`"斤"` 下用户输入值在提交时除以 2 存 kg（`"kg" === unit ? l : l/2`），展示时反向换算；`bodyfat` 及其他 cm 字段不换算。训练容量的磅换算用 `0.4532`（统计页部分代码用 `0.45`），与体重的「斤=kg×2」是独立体系。

### 3.2 记录、查询、删除、目标体重与曲线

- **接口清单【实证】**（`5843`、`5844`）：
  - 录入/更新：`POST("/log_bodydata", {value, type, datestr})`（`value` 为换算后数值，`type` 可带 `_left`/`_right`，`datestr` 为日期；同日多条按返回记录 `id` 区分）。
  - 删除：`POST("/del_bodydata", {id})`（`5844`，按服务端记录 `id` 删除）。
  - 当前最新值：`GET("/get_bodyall_current")`（`fetchBody`）。
  - 最近 N 条列表：`POST_GZIP("/get_bodyall_limit_gzip", {type, limit:30})`；日历视图 `fetchCalendarData` 用 `limit:800`；双侧项目分别发 `_left`、`_right` 两次请求。
  - 聚合曲线：`POST("/get_bodyall_limit_withtype", {type, timetype})`（双侧同样拼后缀）。
  - 目标体重：`POST("/log_target_weight", ...)` 设置（`setTargetWeight`），`GET("/fetch_target_weight")` 获取，UI 展示目标体重参考线/文案。
- **曲线展示【实证】**（`5843`）：页面分「数据 / 图表 / 日历」三段。图表区顶部 pill 切时间粒度 `timetype`：**日、周、月、年**，另有统计口径枚举 `q.AVG`（平均）、`q.MAX`（最大）——聚合发生在服务端（按 `timetype` 返回序列），客户端只画曲线。图表组件高度 218，分单值序列分支与双侧（左/右两条线）展示分支，下方有 `summaryColumn` 摘要列。身体页还支持 Apple Health / 华为健康的体重、体脂读取开关（`default_read_from_health`、`default_read_bodyfat_from_health`）与进入页自动同步华为身体数据。

## 4. 回收站与备忘录 / 训练心得 / 动作备注关联

### 4.1 回收站（软删除、15 天时限、恢复与彻底删除）

- **本地软删除标记【实证】**（`4121`）：
  - `localtrains` 通过 `ALTER TABLE localtrains ADD delflag INTEGER DEFAULT 0` 加列并建 `delflag_index`；常规查询统一带 `where delflag = 0`。
  - 普通删除 `deleteTrain` SQL：`UPDATE localtrains SET delflag = 1, sync_type='not_sync', version = version + 1 where id=...`（标脏等待同步）。
  - 另一条路径 `deleteTrainWithDone`：`SET delflag=1, sync_type='done'`（不 `version+1`，用于已同步完成的删除状态）；恢复对应 `unDeleteTrainWithDone`：`SET delflag=0, sync_type='done'`。
  - 本地**真硬删除**方法也存在：`deleteTrainWithoutRefresh` 执行 `DELETE FROM localtrains where id=...`，以及按模板删的 `deleteTrainByTemplateKey`。
- **回收站页 `6550`（入口在设置页 `5914`）【实证】**：
  - 列表来自**服务端接口** `GET("/fetch_recycle_bin")`（不是直接 `SELECT ... WHERE delflag=1`），返回数组渲染；前端过滤掉 `IsAppleHealthTrain` 与 `IsRestDayConstant` 项。每项显示标题（有氧显示「有氧」）与 `datestr`。
  - 15 天倒计时文案：`15 - moment().diff(moment(l.updated_at), "day")` + `recycleBin_delete`（「天后自动删除」），以 `updated_at` 为起算点。UI 只展示倒计时，到期清理由服务端执行。
  - **恢复流程 `onRestore(item)`**：先请求 `/restore_train`（载荷 `{localid: item.localid}`），返回 `success === true` 后本地执行 `unDeleteTrainWithDone(item.localid)`，再跑 `TrainDataSync()` 并重新拉 `/fetch_recycle_bin`，成功 toast「恢复成功」，否则「恢复失败」。
  - **「彻底删除」入口核查【实证】**：`6550` 页面只有「恢复数据」按钮与倒计时，**没有用户手动「立即彻底删除」按钮或对应前端接口调用**；彻底删除由服务端在超过保留期后执行（或单条删除在服务端完成同步清理）。【推断】服务端以软删记录 `updated_at` 起算 15 天 TTL 定期清理。

### 4.2 备忘录 `notetable` 与另外三层「备注/心得」的边界

训记里「备注/心得」实际是四个互不等同的存储层，**没有外键把它们和回收站或模板串成一体**：

| 层次 | 存储位置与字段【实证】 | 生命周期与同步【实证】 | 与其他层关系 |
|---|---|---|---|
| 独立备忘录（路由 `Note` `5831` / `NoteDetail` `6503`） | SQLite `notetable`：`id, belongto, title, picture, version, updatetime, created_at, updated_at, content`（`4121` `createNoteTable`） | 新增/更新 `version+1`；删除 `deleteNote` 是 `DELETE FROM notetable` **物理删除**（确认文案「将永久删除」），云端调 `POST("/delete_note_with_local", {id})`（`6721`） | `note` model（`6721`）写死 `belongto: ""`——表设计了 `belongto` 归属列，但备忘录 UI/model 实际未用它关联模板或训练。支持 Markdown 文本与图片（`picture` JSON 数组）、自动链接；非会员上限 50 条（`memo_vip_hints`），不进回收站 |
| 备忘录云同步 | `5837`：`/compare_note_version`（传 `{versionmap: {id: version}}`）-> `CompareTwoObject` 五类差集；`/fetch_note_with_local` 拉回后 `insertNoteFromNet/updateNoteWithNet`（用服务端 `localid` 作本地 `id` 并带版本时间），`/update_note_with_local` 推本地改动 | `delLocalMap` 在本地同样物理 `deleteNote`；同步互斥标志 `v` 防重入，完成后发 `Reload_note_page` 事件 | 和模板同一套「版本图比对 + 无墓碑物理删除」同步范式 |
| 训练场次心得（`localtrains.note`） | 存在训练行 `note` 字段里的 **JSON 字符串**：`{text: 心得正文, heartRate: [], trainColor: 颜色}`（`5511` 解析失败回退 `{text: 原字符串, heartRate:[]}`） | 跟 `localtrains` 行走：`delflag=0` 查询自动带出；训练进回收站再恢复，心得随行走 | 复制到今天/某天（`5511`/`5510`）只把 `trainColor` 写进新 `note`，**不复制 `text` 与 `heartRate`**；开始模板 `CleanSet` 生成的新训练不带原场次心得 |
| 动作实例备注 + 动作固定心得 | 单场动作对象 `movement[i].note`（该场该动作的备注）；动作级固定心得存 `systemcomments` 表：`CREATE TABLE IF NOT EXISTS systemcomments( id INTEGER PRIMARY KEY NOT NULL, movekey VARCHAR(256), comment TEXT, version INTEGER)`（`4121`） | 训练中备注弹窗（`4221` `EditComment`/`notemodal`）编辑 `movement[i].note`，同时可通过 `editMovementComment` 更新该 `movekey` 的固定置顶心得（跨场次复用） | `4221` 的 `Notes` 能力对应动作历史弹窗 `4391` 的 `Notes` 页签（可跨场次查看备注，并提供 `onCopyCommentToNow` 把历史动作备注复制回当前场次 `movement[idx].note`） |
| 组备注 `sets[i].comment` | 嵌在 `movement` JSON 的每一组 `sets` 元素上 | 随 `movement` 整体存取；`CleanSet` 默认保留（`defalut_copyComment`），模板编辑器手动导入历史训练（`5506` `makeData`）主动清除 | 属于最细粒度备注；模板另存时若直接搬 `t.movement` 也会把已完成组的 `comment` 一起带进模板 |

## 5. 面向「韧核健身」的净室融合建议

背景对齐（只读核对仓库 `GLOSSARY.md` 与 `docs/specs/fitness-mvp-spec.md`）：Kotlin + Jetpack Compose + Hilt + **Room 唯一本地数据库** + Retrofit；Rust 仅承载 `AdaptiveEngine`；内置 **80 个标准动作 + 16 套预制训练计划**（16 套全部由 Pro 解锁、JSON 内置离线可用，另有 Max 独占「自适应计划」）；跟练记录同步接口 `POST /workout-records/sync` 已按 **`clientUuid` 唯一约束幂等去重**。GLOSSARY 已定义「训练计划 (Training Plan)」与「自适应计划 (Adaptive Plan)」，个人模板建议命名为「个人模板 (Workout Template)」以免与订阅/训练计划混淆。

### 5.1 双轨模型：16 套官方预制计划只读引用 + 用户个人模板可变

1. **轨道 A：官方预制计划（不可变内容包）**
   - 以 App 内置 JSON / 只读元数据表承载：`presetPlanId`（稳定字符串码）、`version`、`name`、`goal`（增肌/减脂/塑形/拉伸）、`venue`、`tierRequired`、动作编排引用 80 个内置动作的**稳定 `exerciseCode`**（不用中文名做 key，避免改名断裂）。
   - Room 不复制一份可改的「官方模板行」；用户的收藏/排期只存引用 `(presetPlanId, planVersion)`。借鉴训记 `platformPlans` 把官方实例与用户模板分离、以及 `isPlatformplan` 禁止移动/复制官方记录的思路，但做得更干净：**官方计划本身只读，用户「使用计划」时要么直接按引用生成一次跟练快照，要么显式「另存为我的模板」生成轨道 B 的可变副本**（副本记 `sourcePresetPlanId` 仅作溯源，之后不联动官方更新）。
   - 订阅权益（Free 4 套 / Pro 16 套 / Max 自适应）在计划详情与开练入口校验 entitlement，不改变 Room 里内容本身。
2. **轨道 B：用户个人模板（Room 可变实体）**
   - `workout_templates`：`id`（本地自增 Long）、`clientUuid`（UUID，全局唯一索引，云同步主键）、`name`、`folderClientUuid`（可空，替代 `belongto` 裸字符串）、`color`、`sortOrder`、`rulesJson`、`version`（整数递增）、`deletedAt`（可空时间戳）、`updatedAt`、`syncState`。
   - 模板动作建议拆子表 `workout_template_items`（`templateClientUuid` 外键、`sortIndex`、`exerciseCode`、`isCustomExercise`、组计划 JSON/子表、`restSeconds`、超组 `groupId`）——比训记整坨 `movement` JSON 更易做 Room 查询与单动作统计，但跨设备上传时可序列化为 DTO。
   - 文件夹表 `template_folders`（`clientUuid`、`name`、`sortOrder`、`version`、`deletedAt`）。删除文件夹提供两个明确选项：「仅删除文件夹（模板移回默认集）」或「连同模板移入回收站」，消灭训记 `delFolder` 隐藏分支与「操作不可逆」硬删。
3. **计划/模板 -> 跟练记录的快照隔离**
   - `workout_sessions` 表保留 `templateClientUuid`（可空）与 `presetPlanId + presetPlanVersion`（可空）双引用溯源，但场次动作与组必须存**当场快照**。模板后续修改绝不自动改写已完成或进行中的历史场次。
   - 若提供「把模板改动同步到未来排期」，做成用户显式选项，范围限定 `scheduledDate > today && startedAt IS NULL`（修正训记用字符串 `datestr` + `moment().diff` 比较、且 `CleanSet` 整场覆盖可能抹掉未来场已微调重量的副作用）。

### 5.2 模板生命周期、递增与分享的净室取舍

- **开始模板与套用日历分离 API**：
  - `startTemplateNow(templateId)`：实例化快照（清洗 `done/doneVolume/time/rpe`，保留 `weight/reps` 计划值）并直接创建/进入当天 `in_progress` 场次。
  - `scheduleTemplate(templateId, date)`：插入 `scheduled` 状态场次；同日重复套用给出「该日已有 N 场训练：追加 / 替换同模板排期 / 取消」选项（修正训记静默重复插入 + 长按误删当天全部训练的缺陷）。
- **重量次数保留与递增**：保留两套规则的合理内核，但在 UI 与代码上归一为清晰的优先级链（不串行隐式叠加）：① 用户手动改的模板计划值优先；② 若开启「按上次表现递增」开关（默认关或默认开需产品拍板，建议默认关并提供引导），执行纯 Kotlin 函数 `DoubleProgression.apply(plannedSets, lastSessionSets, rule)`，辅助动作/助力带类重量方向用显式的 `exercise.loadDirection = INCREASE_RESISTANCE | DECREASE_ASSIST` 元数据字段，**不要靠动作名称包含「辅助」字符串判断**；③ 成长值确认弹窗适合作为 Pro/Max「渐进负荷建议」卡片，建议直接复用 Rust `AdaptiveEngine` 的输入输出契约（Kotlin 侧调用，统计公式不放进 Rust）。
- **模板删除与分享**：
  - 模板也支持软删除（或二次确认后 tombstone 同步），删除进回收站与训练记录统一。
  - 分享采用**不可变快照**：用户点分享时服务端生成 `shareSnapshotId`（存储当时序列化 JSON + 动作码表快照，或本地生成自包含 JSON 导出码）。二维码载荷 `{v:1, kind:"workout_template", snapshotId 或 payloadBase64}`，使用标准 Base64URL 与自有 schema 版本号，**不沿用 `$xz$` 活引用**——原作者后续改模板/删模板不影响已发出的分享码。
  - 分享包内 `rules`（递增规则）明确包含并做版本迁移（修正训记单模板分享丢 `rules`、复制模板丢 `rules`/`color` 的遗漏）；自定义动作引用以「内置 `exerciseCode` 优先，自定义动作内嵌精简定义（名称/部位/器械/动作类型，不含原平台视频版权资源）」打包，净室版不复制他人动作视频资源。

### 5.3 回收站与云同步软删除统一（核心改造）

训记是「本地 `delflag` + 服务端回收站列表 + 版本图硬删传播」三套并行，导致离线看不了回收站、模板/备忘录不进回收站、恢复依赖 `localid`。净室统一方案：

1. **所有用户可恢复实体统一三列**：`clientUuid`（UUID 主键幂等键）、`deletedAt: Instant?`（软删除时间，null 为未删）、`version: Long`（每次本地变更单调递增）+ `updatedAt` + `dirty` 标记。适用范围：`workout_sessions`、用户模板、备忘录、身体数据记录。
2. **单一数据源是 Room 回收站，不是服务端接口**：
   - 删除事务：Room 内 `UPDATE ... SET deletedAt = :now, updatedAt = :now, version = version + 1, dirty = 1 WHERE clientUuid = :id`，UI 立即从正常列表消失、立即出现在回收站（**离线可用**）。
   - 回收站查询 `WHERE deletedAt IS NOT NULL AND deletedAt > :nowMinusRetention`，保留期固定 **15 天**，到期时间 `expiresAt = deletedAt + 15 days`（**不要用 `updatedAt` 起算**——训记用 `updated_at` 会让任何后续字段更新推迟自动清理时间）。
   - 恢复事务：本地 `deletedAt = null, version+1, dirty=1`，同时 Retrofit 调用恢复或走批量同步（幂等按 `clientUuid`）；不依赖训记 `/restore_train` 成功后再改本地两条路径（避免服务端成功本地失败的不一致）。
3. **同步协议与彻底删除闭环**：
   - 上行：`POST /sync/batch`（或扩展既有 `/workout-records/sync` 为通用变更集 `{upserts:[...], tombstones:[{clientUuid, deletedAt, version}]}`），服务端按 `(userId, clientUuid)` 唯一约束幂等；收到 tombstone 时服务端记录置 `deletedAt` 而非立即物理删。
   - 下行：服务端返回 `updatedAt > lastSyncCursor` 的所有变更（**包含墓碑 `deletedAt` 非空项**），其他设备收到墓碑后在本地 Room 标记同样 `deletedAt`——替代训记靠版本号猜删除的做法，解决多端删除收敛问题。
   - **彻底删除**：保留两条路径——① 到期自动彻底删除：本地 WorkManager 每日清理 `deletedAt + 15d < now` 且已同步确认的墓碑（未确认的先补传 tombstone 再清本地行），服务端同样按 `deletedAt` 到期硬删；② 回收站手动「永久删除」（补全训记缺失的能力）：弹明确确认后本地立刻删行并记录一条 `pendingHardDeletes`（只存 `clientUuid`）同步服务端硬删，防止下次全量同步把云端旧行拉回来。这样「墓碑已物理删但云端还在」的经典坑被彻底规避。

### 5.4 动作历史与训练统计的净室实现

- **本地 SQL 预聚合取代全表内存遍历**：在 Room 建索引 `(exerciseCode, sessionDate)`、`sessionDate`、`deletedAt`，历史与统计用 DAO `GROUP BY date` / `GROUP BY bucketStart` 聚合，避免 `6161` 每次切筛选都把全量 `trainList` 在 JS/Kotlin 内存反复扁平遍历。
- **统一筛选契约**：定义 `StatsQuery(range: TimeRange, bucket: BucketSpec, includeCardioInStrength: Boolean)` 并**传给全部六张卡片**，消除训记只有 3 张卡吃 `selector()`、另 3 张卡吃全量分桶的口径分裂。默认周起始日可配置（周一/周日，训记 `5510` 已有周起始设置但统计页 `6161` 写死周一，净室应统一读同一设置）。
- **分桶与均值规则明确化**：周/月/年快捷视图同时提供「本周期总量视图」与「近期趋势桶视图」（如近 8 周/12 月/10 年）两个 Tab，不混用。桶均值明确标注「活跃桶均值」（只除有训练桶）或「日历桶均值」（除全部桶）；环比上期桶为 0 时显示「新增」或「—」，不做 `除以 1` 的伪百分比。
- **动作历史指标口径**（纯 Kotlin domain 层实现，不进 Rust）：
  - 正式组口径统一 `done == true && setType != WARMUP`（枚举 `WARMUP/WORKING/DROPSET/AMRAP` 替代中文字符串 `"热"`），整场无正式组时曲线自动跳过该日期点。
  - 1RM 用可配置公式（默认 Epley 变体 `w * (1 + 0.0333 * reps)` 保留 1 位小数），显示与排序都用同一单位值（kg），修掉训记 PR 卡 lbs 直接代入 1RM 公式的 bug。
  - **单位集中换算**：全局只用一个换算常量 `1 lb = 0.45359237 kg`（训记代码里 `0.4532` 与 `0.45` 混用，容量累计会有系统偏差），持久化一律存 kg（体重）或标准单位（cm、%），展示层按用户偏好格式化 kg / 斤 / lb。
  - **PR 派生化**：PR（最大重量、最佳 1RM、最大组容量）直接从有效训练组实时查询/物化视图计算，不维护独立易脏的 `prtables`（训记 `insetPR` 同值 UPDATE 覆盖日期会导致 PR 日期错乱）。这样训练进回收站（`deletedAt` 非空）PR 自动回退、恢复后自动回来，无需手工清理 PR 表。
  - **部位概览双指标**：80 个内置动作的元数据里标注 `primaryMuscles` / `secondaryMuscles`，统计时同时产出「有效刺激组数/容量占比」（用于饼图/柱图）与「重点/辅助刺激覆盖」（用于人体热力图），并在图例写清楚语义，避免用户把热力图当容量分布。部位与容量匹配直接挂动作元数据的 `bodyPart` 字段，不靠字符串 `contains`。

### 5.5 身体数据与备忘录/心得的净室模型

- **身体数据 Room 表 `body_metric_records`**：
  - 字段：`clientUuid`（唯一）、`metricType`（Kotlin 枚举 `WEIGHT, BODY_FAT, NECK, ARM, HIP, CALF, SHOULDER_WIDTH, CHEST, WAIST, THIGH, FOREARM`——避免 `bot/cav/weist` 这类拼写遗留）、`side`（枚举 `NONE / LEFT / RIGHT` 独立列，替代 `_left/_right` 字符串拼接，仅 `ARM/CALF/THIGH/FOREARM` 允许 `LEFT/RIGHT`）、`value`（Double，体重恒存 kg、围度恒存 cm、体脂恒存 %）、`recordedDate: LocalDate`（需要一天多次时加 `recordedAt` 时间戳）、`note`、`deletedAt`、`version`、`dirty`。
  - 云同步复用 `clientUuid` 幂等批量同步接口（登录后按用户隔离），不再像训记主要依赖在线接口。录入弹窗在 `unit == JIN`（斤）时显示值 = `kg * 2`，提交统一转 kg 入库。
  - 曲线聚合（日/周/月 + 平均/最大）用 Room SQL 按 `substr(date,1,7)` 或周起始分组直接算 `AVG(value)`/`MAX(value)`；双侧项目在 Kotlin 一次性查 `metricType = :type` 后按 `side` 分两条序列画在同一张图上（左/右图例可切换显隐），目标体重存用户偏好表并在体重图上画水平参考线。
- **备注/心得四层清晰建模，不混用 JSON 字符串字段**：
  - `memo_notes`（独立备忘录）：`clientUuid`、`title`、`contentMarkdown`、图片表 `memo_note_images`（本地持久化 URI + 云存储 URL 双字段）、可选可空 `linkedTemplateClientUuid`（真正把「关联哪个模板」用起来，而不是训记空置的 `belongto`），带 `deletedAt` 支持回收站与同步。免费条数上限若产品需要，走权益接口判断但本地仍可见已存数据。
  - `workout_sessions` 场次心得独立列 `sessionNote: String?` 与 `sessionColor: String?`（不要再把 `trainColor` 塞进 `note` JSON 导致复制训练时丢文字）；复制场次提供勾选「包含心得文字」（默认含）。
  - 动作实例备注 `session_exercise_items.note` 与动作通用心得 `exercise_notes`（`exerciseCode` 唯一、`clientUuid`、`text`、`version`、`deletedAt`）分表存储；UI 在动作详情 `Notes` 页签聚合展示该 `exerciseCode` 的历史实例备注流与通用心得，一键「带入本场」。
  - 组备注 `setRecords.comment` 独立列，`CleanSet` 等价快照函数用显式参数 `copyPolicy`（`commentPolicy: KEEP | DROP`）替代 AsyncStorage 全局字符串 `"true"`/`"false"`。

## 附：关键模块速查（本机 `work/xunji/modules/`）

| 主题 | 模块 ID | 说明 |
|---|---|---|
| SQLite 封装 | `4121` | `templates`（无 `delflag`）、`localtrains`、`folders`、`platformPlans`、`platformplanrules`、`notetable`、`systemcomments`、`histindex`、`prtables` |
| 模板 Redux / 云同步 / 分享 | `6723`（template saga）、`5611`（版本对比）、`5357`（40 动作上限）、`2543`（`CleanSet`）、`6727`（周期排期表）、`5602`（周期弹窗） | 模板生命周期与同步 |
| 模板 UI 与套用 | `5494`（列表/菜单）、`5506`（编辑浮层）、`4221`（动作编辑器）、`5511`（历史日详情/另存/复制到今天）、`5509`+`5510`（导入日历/套用某天/移动复制）、`5247`（`createTrain`/`cleanOneDayTrain` saga）、`5510`/`5899`（日历 / 官方计划选择） | 排期与套用链路 |
| 递增规则 | `5609`（开关）、`5612`（双重递增算法）、`5596`/`5597`（UI 与智能推荐）、`4288`（成长值查询）、`5498`（升重确认弹窗） | 双递增体系 |
| 分享导入 | `5678`（二维码/`$xz$` 码/导入预览）、`5680`（自定义动作拉取与视频复制）、`5902`（小程序码海报） | 分享与导入 |
| 历史与统计 | `4391`（动作历史弹窗 Hist/Chart）、`4106`（容量与 1RM 公式）、`6160`（历史/统计容器）、`6161`（新统计六卡片）、`6166`（卡片顺序 key）、`6165`（肌群热力映射）、`6164`/`6575`/`6576`/`6578`/`6579`（部位/自定义时间/排序弹窗）、`6054`（旧统计）、`6725`（`default_useOldSta` 默认 false） | 统计口径 |
| 身体数据 | `5843`（Body 页与 11 字段定义）、`5844`（`/del_bodydata` 等）、`6406`（体重体脂页） | 服务端模型与图表 |
| 回收站与备忘录 | `6550`（回收站页）、`5914`（设置入口）、`5831`/`6503`（备忘录列表/编辑删除）、`6721`（note model）、`5837`（备忘录版本同步） | 软删除与备注边界 |
