# 训记跟练数据模型与训练生命周期状态机解剖（净室研究）
- **对应票据**：【Research】训记跟练数据模型与训练生命周期状态机解剖（Issue #23），服务于【Wayfinder 地图】（Issue #22）。
- **样本与来源**：训记 `com.trainnote.rn` v7.0.336（versionCode 1036）明文 Metro bundle 预切分模块（6739 个）。本报告全部结论来自静态只读分析，未运行 Frida、未修改 App 或模拟器。
- **本机证据目录**：模块原文 `work/xunji/modules/<moduleId>.js`；词条 `work/xunji/zh-CN.json`；格式化/反查脚本与逐字核验脚本位于 `work/xunji/workout-model/`（`fmt.py`、`fmt/<id>.js`、`verify_evidence.py`，其中 51 条关键代码片段已对原始模块逐字断言通过）。
- **引用约定**：`M<id>` 指 Metro `moduleId`。原始 JS 单行压缩且中文写作 `\uXXXX` 转义；下文摘录为便于阅读将 `\uXXXX` 解码为中文，其余符号保持原文。结论标注【实证】（直接代码/表结构证据）或【推断】（基于证据的合理外推）。净室红线：仅提取逻辑、状态机与字段语义，韧核健身实现须全部自研，不复用中文 setType 值或专有文案。

## 1. 持久化全景：数据写在哪里
### 1.1 主存储：SQLite 库 `Xunji.db`（M4121）【实证】
M4121 是 `react-native-sqlite-storage` 封装类（`T="Xunji.db"`，`p.default.DEBUG(!1)`）。与单次训练直接相关的表：

```sql
CREATE TABLE IF NOT EXISTS localtrains( id INTEGER PRIMARY KEY NOT NULL, openid VARCHAR(64), datestr VARCHAR(16), end VARCHAR(64), start VARCHAR(64), movement TEXT, title VARCHAR(64),templateid INTEGER,note TEXT )
ALTER TABLE localtrains ADD watch INTEGER;
ALTER TABLE localtrains ADD version INTEGER;
ALTER TABLE localtrains ADD delflag INTEGER DEFAULT 0;
ALTER TABLE localtrains ADD sync_type VARCHAR(32) DEFAULT 'not_sync';
```
- `movement` 列存整个动作数组的 **JSON 字符串**（M4121 `insertTrain`：`JSON.stringify(y).replace(/\'/g,".")`；读取在 `getQueryLocal` 内 `JSON.parse(v.movement)`，同时把 `title/note` 的 `"null"` 归一成 `""`）。注意其单引号替换为句点的防注入土法：净室严禁照搬，必须走参数绑定（M4121 `updateTrain` 本身已用 `?` 参数数组，但 `movement` 仍预先替换了单引号）。
- `updateTrain`（M4121）写 `start, end, movement, title, templateid, note, watch`，并执行 `version = version + 1, sync_type='not_sync'`，若 `rowsAffected<=0` 抛错 `updateTrain affected 0 rows for id ...`，末尾触发 `this.insertBundlePR({movement:v,datestr:s})`。
- **没有 `status`/`is_done` 训练状态列**。完成与否只看 `start`/`end` 时间戳和组级 `done`；删除用软删 `delflag=1`（M4121 `deleteTrain`：`UPDATE localtrains SET delflag = 1, sync_type='not_sync', version = version + 1 where id=...`）；查询列表 `queryLocalTrains` 仅过滤 `` `delflag` = 0 ``，不检查 `start>0`。
- 关联本地表（同库 M4121 `CREATE TABLE` 实证）：
  - `histindex(datestr, key, move)`：按日期+动作 key 存历史动作 JSON（供「复制上次」，`fetchHistIndexMove` 取 `< datestr` 最近 1 条，`LIMIT 2` 内跳过同日项）。
  - `prtables(datestr, key, value, type, setidx, issuperset)`：PR 记录，`type` 取 `"MaxOneRM"` / `"MaxWeight"`。
  - `templates(id, name, movement TEXT, rules, belongto, color, local_order, version)`、`folders(...)`：个人模板同样以 JSON `movement` 存动作数组，与训练记录共用组/动作 JSON 结构。
  - `movements(...)`：自定义动作库（含 `exetype, unit, type, section, comment, MuscleData` 等）；`systemcomments(movekey, comment, version)`：动作全局置顶技巧说明。
  - `stretchmap(planid, stretchid, templateid)`、`autowarnup(planid, movekey, templateid)`、`equipment(planid, equiptype, unit, value)`：计划关联的拉伸指南映射、自动热身组映射与器械配置。

### 1.2 内存镜像：Dva/Redux `namespace:"train"`（M5247）【实证】
M5247 是 Dva model（`namespace:"train"`，`state:{train_list:[], setSelectDay:{}, todayTrainMap:{}}`），UI 经 `connect` 读 `t.train.train_list`（如 M2542 `mapStateToProps`）。

- 新建行 id 为毫秒时间戳：M5247 内部函数 `u=(null==t?void 0:t.id)||Date.now()`，调 `b.insertTrain({...t, openid, id:u})` 后追加进 `train_list`。
- `updateTrain` effect：先在 `train_list` 内按 `id` 就地改 `movement,datestr,start,end,title,note,watch,templateid`，再 `await b.updateTrain(...)`，最后 `put({type:"mutateTrainData"})` 并调 `callback`（UI 靠该 callback 刷新恢复缓存）。
- `delTrain` effect：从 `train_list` 过滤掉该 id，写库软删；若 `note` 含计划元数据（`personalplanid` / `normalWorkoutId`）还 dispatch `rollbackNormalWorkoutAfterDelete` 回滚计划周期进度（M5247 引用 M5249）。

### 1.3 AsyncStorage 与崩溃恢复缓存（M435、M5482、M4220）【实证】
M435 默认导出 `@react-native-async-storage/async-storage`（原生类 `com.reactnativecommunity.asyncstorage.AsyncStorageModule`，Android 端由框架存于应用私有 SQLite `RKStorage`——文件名属框架惯例【推断】）。业务用途分两类：

1. **崩溃/杀进程恢复缓存**（M5482，唯一专门存储跟练草稿快照的键族）：
   - 单值索引键：`"@xunji/train/recovery-cache/active/v1"` 存当前活动缓存的完整 key。
   - 快照键：`"@xunji/train/recovery-cache/v1/" + id`。值 JSON 字段在 `saveTrainRecoveryCache` 中固定写入 `{...payload, id, version:1, updatedAt, expiresAt: updatedAt + 864e5}`（TTL 24 小时）。
   - 写入方 M4220 `buildTrainRecoveryPayload` 字段：`id, movement, start, end, watchId, timerState, title, templateid, planid, plandayid, note, date, samsungWatchTrainingStarted, samsungWatchSessionRevision, samsungWatchHeartRateCompressed`。
2. **用户设置与 UI 偏好键**：`default_timer`（`"true"`=正计时显示，见 M4221 `reverseTimer`）、`auto-timer`（自动开休息倒计时，默认开）、`default_check_icon`、`defalut_copyComment`（复制历史时是否带组备注，默认 true）、`defalut_copys`（`direct`/`ask`/`never` 控制复制历史重量）、`autotimer_<moveKey>` 与 `autotimer_warnup_<moveKey>`（按动作 key 记忆正式/热身组休息秒数，M4221 `setCountDownTime`）、`count_down_minimal` 与 `drop_place_x`/`drop_place_y`（休息倒计时小窗最小化状态与坐标，M4318）、`universal_plan_<planid>`（计划模板 JSON）。

### 1.4 其他本地数据源（M4221）【实证】
跟练屏内还有少量直接 REST 调用：`GET /trainV2/<YYYY-MM-DD>` 拉云端某日训练（无 `fetchHook` 时回退用）；本地个人模板规则、计划动作列表存于 AsyncStorage `universal_plan_*` 与 SQLite `templates`/`platformPlans`（`workout` 列）。

## 2. 核心数据结构：训练 → 动作 → 组
### 2.1 训练记录（Session / `localtrains` 行）字段【实证】
| 字段 | 类型/取值 | 证据与含义 |
| --- | --- | --- |
| `id` | number（毫秒整数） | 主键；新建默认 `Date.now()`（M5247），可在创建前由外部传入（手表会话等） |
| `openid` | string | 本地用户/账号标识（`g.openid()`） |
| `datestr` | string `"YYYY-MM-DD"` | 归属训练日；决定「完成训练」确认弹窗是否弹出（M4221 比对当天） |
| `start` / `end` | number（epoch ms）或 0 | `start` 为当前计时段起算锚点；`end=0` 表示计时进行中。`goBack` 落库时若 `end` 为 0 则用 `Date.now()` 补齐（M4220 `_update`） |
| `movement` | array（DB 内 JSON 字符串） | 动作数组，数组下标即动作顺序（无单独排序字段） |
| `title` | string | 训练标题；`onSetTitle` 截断到 20 字符（M4220 `t.length>20?t.substring(0,20):t`） |
| `templateid` | number/string（默认 `-1`） | 来源模板/计划日 id；自由训练默认 `-1` |
| `note` | string（常为 JSON 字符串） | 训练心得 + 元数据混合体（见 2.2） |
| `watch` | number（`-1` 未绑定） | 手表会话标识（`parseInt(watchId)`） |
| `delflag` / `version` / `sync_type` | int / int / string | 软删墓碑、乐观锁版本、云同步状态（`'not_sync'` 等） |

上限约束：M5357 `MAX_MOVEMENT_COUNT=40`；M4221 `_sync` 判断 `movement.length>=MAX_MOVEMENT_COUNT` 时拒绝调用 `syncHook` 并 toast「超40个动作无法同步保存」（即实际允许同步保存的最大动作数为 39）。

### 2.2 `note` 字段的 JSON 元数据重载（M4131、M4220、M5249、M4121）【实证】
- M4131 `parseTrainNoteMetadata` / `serializeTrainNoteMetadata`：若 `note` 可解析为对象则沿用对象，否则包装成 `{text: 原始字符串}`，保证 `text` 必为字符串；固定字段 `STUDENT_SIGNATURE_FIELD="studentSignature"`（教练记手写签名 `{version:2, width:320, height:180, strokes:[压缩坐标串]}`）。
- 训练完成/保存退出时 M4220 `getNoteWithCalorie` 往该 JSON 合并：`calorie`（整数千卡，Android 调 `GetCaloireBurnAndroid` 估算）、`heartRate`（三星手表压缩心率串）。
- Apple Health 来源训练在 M4121 `insertTrain` 中还会把 `trainColor` 写进 `note` JSON。
- 个人自适应/周期计划元数据（M5249 `parsePersonalWorkoutNoteMeta`）：`note` 顶层可含 `personalplanid`、`personalworkout_id` 与嵌套对象 `personalworkout_runtime`（内含 `normalWorkoutId`、减载周期进度等）。**这正是「把计划状态机塞进心得字符串」的典型反面案例，#31 设计时应拆列/拆表。**
- 心得编辑入口 M5286 是纯文本多行弹窗（仅有返回按钮与 `training_notes_hints_1/2` 提示文案，无图片字段）。「写心得」按钮调用 M4221 `onDaynotes` → `onNote` → M4220 `onNote` 合并 JSON 后落库。

### 2.3 动作项（`movement[i]`）字段【实证】
综合 M4221、M4222、M4255、M4106、M4121 出现字段：

| 类别 | 字段 |
| --- | --- |
| 标识与展示 | `key`（动作 id，如 `benchpress`）、`label`（动作名快照）、`exetype`（记录类型，见下）、`type`（部位或分类，含特殊值 `"自重"`）、`cate`（可选分类）、`open`（UI 展开态，会随 JSON 一起落库） |
| 常规组数组 | `sets: SetItem[]`（非超级组时存在） |
| 超级组 | `moves: SubMove[][]`（二维数组，详见 3.2），配 `doneMap`、`SuperSetWarmUpMap`、`timermap`、`timerLabelmap`、`commentMap`（均以轮次下标 `roundIdx` 为键的对象） |
| 休息配置 | `restTime`（正式组间休息秒）、`warn_restTime`（热身组间休息秒）、`timerIsCountDown`、`isTimer`、`timerLabel` |
| 单侧与杆重 | `singleSide`（左右分别录重量，布尔）、`oneSide`（旧版/超级组内项单边标记，容量乘 2）、`currentWeight`（体重快照 kg）、`barWeight`（空杆重）、`barUnit`（杆重单位）、`barWeight` 相关缓存 `kgBarWeight`/`lbsBarWeight` |
| 派生/状态 | `doneVolume`（实时算出的动作容量缓存）、`hiit`（HIIT 子项数组，可选）、`hiitDone`、`cardio`（布尔，标记有氧记录形态） |
| 组间有氧 | `cardioAcc: {name: string, time: number}`（可选，见 3.5） |
| 备选动作 | `moveOptions: Movement[]`（最多 4 个）、`optionMain: true | Movement`（见 3.6） |
| 备注 | `note`（本次训练内该动作备注字符串） |
| 记录预设（有氧/混合） | `recordPresetKey`、`recordPresetLabel`、`recordFieldKeys: string[]`、`recordValues`（组级也有同名字段，见 M4121 `C/O/q` 函数） |

**`exetype` 完整枚举（M2545 `MovementType` 与动作库数据实证）**：共 8 种——
`weight`（力量训练，kg/lbs 重量+次数，不在 `MovementType` 自定义说明列表但存在于动作库/类型映射）、`plus_weight`（「自身加重」：自重动作，可不加重量只填次数；负重时重量栏为附加负重）、`help`（「自重辅助」：如辅助引体，重量栏填辅助重量，需配合 `currentWeight` 体重换算有效负重）、`times`（仅填次数，不填重量）、`cardio`（有氧训练，配合 record 字段预设）、`record`（仅记录时间）、`stretch`（拉伸，无需记录数据）、`tabata`（组内带 `circle, prepareTime, performTime, restTime`，M4221 `onTabataSetting`）。

因此**不存在独立的「自重动作组类型」**：自重通过动作级 `exetype`（`plus_weight`/`help`/`times`）与分类 `type==="自重"`、`section.key==="selfweight"` 共同表达（M2545 动作表、M4255 重量输入框前缀逻辑）。

### 2.4 组对象（`sets[j]`）字段【实证】
来自 M4221 `onChange`/`onDone`/`onCopy`/`setInfo` 与 M4255 渲染代码：

- 核心数值：`weight`（字符串或数字，未填常 `""`）、`reps`、`unit`（`"kg"` 或 `"lbs"`）、`left_weight`（`singleSide` 时的左/另一侧重量）。
- 类型与递减：`setType`（`"热"`、`"递"` 或缺省）、`dropset`（递减子段数组 `[{reps, weight, left_weight?}]`，仅递减组使用）。
- 完成与脏标记：`done`（布尔，打勾完成）、`user_weight`、`user_rep`（布尔，用户是否手改过值；M4221 `onChange` 在输入 weight/rep 时分别置 true，打勾时强制都置 true）。UI 用 `user_cardioTime` 区分有氧时间是否用户改过（M4255）。
- RPE 与备注：`rpe`（字符串 `"6"`–`"10"` 或空/undefined）、`comment`（组备注；历史遗留可能是数组，M4221 `onComment` 兼容 `a instanceof Array && (a=a[0])`）、`repRange: {min, max}`（次数范围，M4552；超级组不支持设次数范围）。
- 时间/有氧字段：`time`（秒，正计时记录值或休息相关值）、`timeLabel`（格式化 `"mm:ss"`）、`trained_seconds`（手动/手表记录的组用时）、`rest_seconds`、`cardioTime`（有氧组时长秒）。
- 单位换算缓存：`kgWeight`、`lbsWeight`、`left_kgWeight`、`left_lbsWeight`（切换单位后保留原值换算结果，一旦再改重量/左重即清空缓存，M4221 `onChange`）。

## 3. 组类型、RPE、备注、换算与动作编排细节
### 3.1 组类型枚举与切换状态（M4221、M4255、M4552）【实证】
| 组类型 | 持久化表示 | 入口代码（M4221） |
| --- | --- | --- |
| 正式组（普通组） | `setType` 为 `undefined`（JSON 中该键被省略）；`dropset` 亦置 `undefined` | `setClear`：`e[t].sets[a].setType=void 0, e[t].sets[a].dropset=void 0` |
| 热身组 | `setType: "热"` | `setWarnup` → `setInfo(o, e, "热")`；内部执行 `sets[a].setType = "热"` |
| 递减组 | `setType: "递"` **且** `dropset` 非空数组 | `setDrop` → `setInfo(o, e, "递", t)`；若尚无 `dropset` 则初始化 `dropset=[{reps:null, weight:null}]` |

- 递减子段增删改（M4221）：`addDropset` 复制指定子段（含 `left_weight`）追加；`onDropsetChange` 更新 `dropset[s]` 的 `reps`/`weight`/`left-weight`；`delDropset` 过滤子段，**当子段数组删到长度为 0 时才同时把 `setType` 与 `dropset` 置回 `undefined`**。
- 类型切换原子性：M4552 自定义键盘处理互斥——从递减切热身时先 `setClear(s)` 再 `setTimeout(...,200)` 延迟调 `setWarnup`；重复点击当前类型则 `setClear` 取消该类型。`setTimeout` 跨异步边界存在竞态脆弱点（净室应一次不可变更新完成）。
- **力竭组**：全模块检索 `setType` 赋值仅有 `"热"`、`"递"` 与清空（`void 0`/`""`/`null`；另有一处表单组件无关字符串 `"volume"`）。**训记没有独立的力竭组 `setType`**，「力竭」由 RPE 10 语义表达。
- **超级组不是 `setType` 取值**：见下节二维结构。超级组整轮也可标热身，存在 `SuperSetWarmUpMap[roundIdx]`，而非写 `setType`。

### 3.2 超级组数据结构（M4219/M4220 依赖链、M4221、M4222）【实证】
- 判别条件：`Array.isArray(movement.moves)`（代码惯用 `if (i.moves)` 分支，M4221 `onCopy`/`getMoveVolume`/`onDeleteSet` 一致）。`movement.key` 为超级组组合 key；查动作说明时用 `{isSuper: true, key: movement.key}`（M4221 `getComment`）。
- 形状：`moves[roundIdx]` 是**一整轮超级组**，类型为元素数组，每项形如 `{label, key, exetype, sets:{weight, reps, unit, time?}, oneSide?, cate?, dropset?}`。M4222 `renderSuperSet`：`FlatList data={l.moves}` 渲染轮次行，行号文本为 `SuperSetWarmUpMap[l] ? (l+1)+"热" : (l+1)`，每行内 `o.map(...)` 渲染该轮里各动作的 reps/weight 输入框（`setIndex:l, superItemIdx:s`）。
- 完成粒度：**按整轮打勾**，`onDone` 切换 `doneMap[roundIdx]`（M4221），而不是每个子动作单独 `done`；删除组删的是整轮（`onDeleteSet` 对 `moves` 做 filter）；复制超级组（`onCopy` 的 `moves` 分支或 `onCopySuperItem`）在 `moves` 中复制整轮数组。
- 超级组的「递减」表示不同（M4221 `setInfo` 的 `s`（`moves`）分支 + M4222 渲染）：`setDrop` 在超级组上走 `moves` 分支，复制内层第 `i` 个动作并加 `{dropset: true}` 插入到该轮内层列表；M4222 标题行显示 `o.dropset ? "(递)" : ""`，并在下方用 `{...}` 参数调 `onCopySuperItem` 风格的局部控件（不是 `sets[].dropset` 子数组）。
- 同步清洗（M4221 `getCleanedMovement`）：持久化前仅处理一种脏字段——若某项同时有 `moves` 和 `sets`，浅拷贝并 `delete t.sets`，防止超级组残留旧的普通组数组。其他 UI 字段（如 `open`）并未剥离。

### 3.3 RPE（M4552、M4553、M4221）【实证】
- 存储字段：`sets[i].rpe`，由 M4221 `onRPE` 原样写入：`n[e].sets[t].rpe = a`。
- 取值面板（M4553）：按钮数组 `f=["6","6.5","7","7.5","8","8.5","9","9.5","10"]`（**字符串**），另有 `CLEAR` 按钮（点击清空）与返回。面板标题为「选择 RPE (保留次数)」，并附一行固定说明「10 代表力竭，数字越小代表保留次数越多」。
- 强度/保留次数映射文案（M4553 字典 `u`）：`6` = 剩余 4+ 次（难以准确估计），`6.5` = 3–4 次，`7` = 3 次，`7.5` = 2–3 次，`8` = 2 次，`8.5` = 1–2 次，`9` = 1 次，`9.5` = 可能剩余 1 次，`10` = 力竭（0 次剩余）。
- 再点已选中的同一值：M4552 `onSelectRPE` 判断相等后调 `onRPE(s, void 0)`，即**清成 `undefined`**；`CLEAR` 按钮传 `""` 清成空串。`CleanSet` 从模板/历史生成新训练组时强制 `rpe: void 0`（M2543）——RPE 只反映当次实测，不从历史继承。

### 3.4 三层备注的精确边界【实证】
1. **组备注**：普通动作存 `sets[i].comment`（字符串），入口 M4255 菜单 `inputSetNotes` → `onComment`（M4221）。超级组无单组 `comment`，存 `movement.commentMap[roundIdx]`。历史/模板带入新训练时是否保留由 AsyncStorage `defalut_copyComment` 决定（M2543 `CleanSet`：`comment: o ? t.comment : void 0`，默认保留；但 `onCopy` 手动复制当前组会清空 `comment`）。
2. **动作备注（当次）**：存 `movement[i].note`（M4221 `EditComment`：`e[t].note = i`，走 `notemodal` 弹窗）。与「全局动作技巧/置顶说明」严格分离：后者存 SQLite `systemcomments` 表，经 Redux `editMovementComment` / `fetchCommentFromDatabase` 读写，键为动作 `key`（超级组用 `{isSuper:true,key}`），跨训练共享，不写进当次组数据。自定义动作库表 `movements` 另有自身 `comment` 列。
3. **训练心得**：存 `localtrains.note`（见 2.2 JSON 结构）。另外 `note` 字段历史上纯文本与 JSON 混存，读取端普遍做了 `try JSON.parse catch {text:str}` 兜底。

### 3.5 重量单位、换算与容量口径（M4221、M4106、M4121）【实证】
- 组单位字段 `sets[i].unit`：标准值为 `"kg"` 或 `"lbs"`（M4221 `onSwitchUnit` 的 `case "kg"` / `case "lbs"`；M4255 兼容检查 `"lb"` 展示但写入是 `"lbs"`）。辅助动作显示标签出现 `"体重(kg)"` 字样（M4221 下组文案判断 `"体重(kg)"!==m`）。
- **容量与 PR 的权威换算系数**：`1 lb = 0.4532 kg`（M4106 `k = "kg"===f ? 1 : .4532`，M4121 `lbs===t.unit ? .4532 : 1`）。
- **UI 切换单位换算（M4221 `onSwitchUnit`）**：与容量口径不一致，走整数截断近似——`kg→lbs` 用 `parseInt(weight / .45)`，`lbs→kg` 用 `parseInt(.45 * weight)`，杆重则用 `parseInt(barWeight/.4532)` 与 `parseInt(.4532*lbs)`；切换时若有缓存 `kgWeight`/`lbsWeight` 直接取回缓存。另支持一键全量同步未打勾组重量（`onOneKeySet`：热身组只同步其他未打勾热身组，正式组只同步其他未打勾非热身组）和模板特例（指定 templateid 下非热身组联动改重）。
- 容量公式（M4106 `Calulator` / `CaculateOneMoveVolume`）：
  - 常规组只累计 `done === true && setType !== "热"` 的组（`CaculateVolume` 传 `s=true` 参数时可统计未打勾计划容量）。
  - 有效重量 = `set.weight`；当 `exetype === "help"` 时传给 `Calulator` 的 `weight` 实参改为 `currentWeight - set.weight`（M4106 中当 `unit==="lbs"` 时先把 `currentWeight` 除以 `.4532`，随后 `Calulator` 内部又按 `k=.4532` 乘回，代码存在重复换算怪癖，净室应统一以 kg 基准计算一次即可）。
  - `plus_weight`（自重负重）：有效负重基数 = `currentWeight + set.weight`（`currentWeight` 为 `SetBody` 弹窗录入的体重，单位随组单位处理）。
  - 系数 `k`：`type==="自重"` 或 `exetype==="times"` 时强制 `k=1`（重量不计入总重，容量退化为次数累计）；动作类型为 `"有氧"` 时 `k=0`。其余 `k = unit==="kg" ? 1 : 0.4532`。
  - 单边：`singleSide===true` 时有效负重取 `set.weight + set.left_weight`（即左右两侧相加）；外层/超级组旧字段 `oneSide` 为真时对结果 `×2`（注意 M4552 提示弹窗文字写「乘2」，与 `singleSide` 代码实际「左右相加」口径不同，自研应以明确的左右求和语义实现）。
  - 递减子段：对 `dropset` 每项按同一规则计算 `reps × 有效子重 × k` 累加进本组容量。所有中间值保留 1 位小数（`Math.round(10*x)/10` 再 `toFixed(1)`）。

### 3.6 组间有氧 `setInterSetCardio`（M4226、M4221、M4318）【实证】
- 菜单项 `setInterSetCardio`（M4226）触发 `onCardioAccPress`（M4221，prop 名为 `onSetCardioAcc`）：弹出有氧类型名与秒数设置窗，确认后写入 **动作级** `movement.cardioAcc = {name, time}`（`time` 空则写 0，`name` 非空才覆盖），点删除置 `movement.cardioAcc = undefined`。
- 作用位置：附着在**该动作的每次组间休息计时**上，作为额外有氧倒计时阶段（M4318 `state.cardioAccTime`、M4221 `onTimerFinish` 的 `setAccTime` 与 `hasAcc: !!move.cardioAcc`）。剩余总时长计算为 `restOrCountdownRemaining + cardioAccTime`（M4318 `getOverlayRemainingSeconds`；M4221 三星手表快照字段 `remainingSec = rest + cardio` 亦印证）。
- 与动作自身有氧区分：动作本身有氧是 `exetype === "cardio"` 或 `move.cardio === true`，其组内记录用 `cardioTime` 或新版 `recordValues` 字段集（M4125 定义 `CARDIO_RECORD_FIELDS`：`distance/kcal/bpm/count/steps/floors/laps/poolLength/rounds/workSeconds/restSeconds/cadence/strokeRate/avgSpeed/pace...`，组上存 `recordPresetKey`/`recordFieldKeys`/`recordValues`，M4121 `O()` 负责跨动作切换记录类型时映射 `recordValues` 并清掉旧字段键）。

### 3.7 备选动作 `setAlternativeAction` 与替换、排序（M4226、M4221）【实证】
- **备选动作设置**（M4226 `setAlternativeAction` → `onOptionsMove`）：从动作选择弹窗多选候选，清洗掉候选对象上的 `moveOptions`/`optionMain` 后并入现有候选 `Map`（按 `key` 去重），**截断到前 4 个**，超出 toast「备选动作最多4个」。写入 `movement.moveOptions` 数组；`movement.optionMain` 记录主项身份（`true` 表示当前显示的就是主项，或存主项快照对象）。
- **备选切换**（M4221 `onSwitchOptions`）：先从 `moveOptions` 移除与当前 `key` 相同的项并补入当前项的纯净快照（保持候选池不丢主项），再把选中的 `t` 放到 `movement` 当前位置，`a[e].optionMain` 指向原主项快照；切回主项时 `optionMain === true`。**各备选切换时保留各自的 `sets` 数据**（因为快照存的是完整动作对象），`open` 展开状态沿用原值。`optionDel` 删候选后若 `moveOptions` 为空则连同 `optionMain` 一起置 `undefined`。
- **直接替换动作**（M4226 `replaceMovement` → `onReplaceWith` → 智能替换弹窗 → `onSubs` → `onReplaceExe`，M4221）：在原下标原位替换，新对象取旧对象拷贝后改 `key=e, label=新动作名`；`sets` 保留组数与每组 `reps` 等字段，但把所有组的 `weight` 和 `left_weight` 清空为 `""`；保留 `cardioAcc`；`moves` 置 `undefined`；若新动作在杠铃/器械分类表中 `section.key === dumbell` 则自动设 `singleSide=true`（哑铃默认左右手重量相同，可开单侧分别记）。不支持替换成自定义动作（toast 提示后返回）。另会弹一次「替换后的重量」提示建议按原次数选力竭重量，并调用 `smartReplaceWeight` 工具（按新旧动作与历史数据折算重量）。自适应计划内另有 `replacerMove`（走 CDN `replacer` 规则表 + `replaceAryHistory` 记忆权重系数）属于计划引擎专属替换路径。
- **动作排序**（M4221 `onDragEnd`/`onSortDone`）：拖拽结束直接把新数组写入 `state.movement` 并 `sync()`，顺序完全由数组下标表达；`onSortDone(a>=0)` 重排的是某个动作内部的 `hiit` 子数组。

### 3.8 练前热身 / 练后放松标记（M4358、M4360、M4121）【实证】
- M4358 入口按钮同时显示「练前热身」与「练后放松」（或短文案 `warmup`/`relax`）。可见条件：模板 id 命中内置 `OldPlanStrechMap[templateid]`，或 SQLite `stretchmap` 表查出 `isPlatformplan` 为真（M4358 `check()` 调 M4121 `isPlatformplan({templateid})`）。
- 点击后 M4360 `StretchView.open(templateid)`：先查 `OldPlanStrechMap`，否则 `getStretchIdFor({templateid})` 取正则串，匹配内置图文指导数组（项结构 `{id, title, desc, movement:[{label, source(图片资源), reps_desc}]}`，如内置 `lower_stretch`/`upper_stretch` 泡沫轴放松与热身组动作列表），以横向 Tab + 图文列表展示。
- **关键结论**：练前热身/练后放松是**计划模板级关联的只读图文指导**，既不写入本次 `movement` 数组，也没有「已完成练前热身/放松」的布尔字段落库。持久化库里只有映射关系 `stretchmap` 与自动热身配置 `autowarnup`（M4121 `insertAutoWarnupMap`/`getAutowarnupMovement`）。跟练真正落在数据里的热身标记只有组级 `setType:"热"` 与 `exetype:"stretch"` 拉伸动作。

### 3.9 复制组 `on-copy-set`（M4221 `onCopy`）【实证】
`onCopy(moveidx, setidx)` 在普通动作 `sets` 原位置后立即插入一个副本：

- 浅拷贝当前组 `r` 后：若存在 `trained_seconds` 则置 `undefined`，若存在 `rest_seconds` 则置 `undefined`，`"comment" in r` 则把 `comment` 置 `undefined`（**组备注不随手动复制组带走**）。
- 再合并固定覆盖 `{time:0, done:false, user_rep:false, user_weight:false}`。
- **保留** `weight`、`left_weight`、`reps`、`unit`、`rpe`、`setType`（热身仍是热身）、`dropset`（含递减子段）。
- 完成后触发防抖 `sync()`、重算休息倒计时下一组显示 `countdown.onChangeNextSet()`；向手表发指令 `SendMsgToWatch("on-copy-set", {moveidx, setidx})`（字符串 `on-copy-set` 即此处的跨设备消息类型，非内部事件名）。`isTrainer` 或第 4 参可跳过手表刷新。

## 4. 跟练生命周期状态机与恢复机制
### 4.1 名词澄清：`NewTraining` / `TodayTrain` / `Training` 不是状态枚举【实证】
- `NewTraining`（新建训练）、`TodayTrain`（今日训练）、`Training`（训练）均为语言包 key（M429/430/431；`zh-CN.json` 实证）。`NewTraining` 在 M4625 作为悬浮展开按钮文案；`TodayTrain` 在 M5753 作为今日训练卡片标题。代码中无 `case "NewTraining"` 之类状态分支（全库检索 `"NewTraining"` 带引号字符串在非语言包模块为 0 命中）。
- **真实入口全部汇聚到同一个 Overlay 启动器**：M4219 默认导出组件 `K`（下文称 `TrainOverlay`），M2542 挂载首页时赋给全局 `g.StartTrainBtn = TrainOverlay`。各入口（今日训练列表点击、计划详情开练、模板开练、自由训练、历史补录 `editHistoy:true` 于 M5511、甚至手表/排程）统一调用 `TrainOverlay.StartTrain({pastProps, maximalCurrent?})`。
- `pastProps` 常见字段（M4220 构造与读取处）：`id, movement, title, note, templateid, planid, plandayid, datestr, start, end, startTimer, editHistoy, watchId, recoveredFromCrash, recoveryTimerState` 等。

### 4.2 状态机主链路（M4219、M4220、M4221、M4345、M5247、M4121）【实证】
```text
[Idle 无活动跟练]
  │ TrainOverlay.StartTrain({pastProps})  （检查模块级变量 G 单例锁）
  ▼
[Launching / 挂载 xzroot Overlay]  id 未定时 G="__start_train_pending__"
  │ 若 pastProps.id 已存在（如模板预创建/恢复/编辑历史）→ 直接复用
  │ 否则 M4220 _fetchHook dispatch "createTrain" → 立即 INSERT 一行 localtrains
  │     （id=Date.now()，start=0，end=0，movement 初始列表）并 setState({id})
  ▼
[InSession 跟练会话存活于内存 Overlay + Redux train_list + SQLite]
  ├─ 会话计时启动（自动或首次打勾自动 TimerStart / 手动点计时）
  │    FullTimer.perform → startLocalTimer → onTimeStart(w)
  │    写组件 state {start: w(ms), end: 0, timerState: true} 并 sync()
  ├─ 会话计时暂停（点计时器确认停止）FullTimer.perform
  │    → onTimeEnd(now) 写 {end: now, timerState: false}（start 保持锚点，累计时长=(end-start)）
  │    再次开始：startLocalTimer 以 startTime = now - 1000*已累计秒数 重新起算
  │    → 即 start 被平移（end - start 恒等于累计计时时长），而非保留最初开练时刻
  ├─ 最小化 onMinimal ⇄ 恢复 maximal（见 4.3，Overlay 不卸载）
  ├─ 切后台 background ⇄ 回前台 active（见 4.4，计时墙钟差值校准）
  ├─ 路径 A：返回/保存关闭 onBack → goBack → _update → clearTrainRecoveryCache → onClose
  │        落 SQLite end（end 原值或 Date.now()），销毁 Overlay，G 释放 → [Closed 已落库未显式标记完成]
  ├─ 路径 B：完成训练 onWatchDone → 确认弹窗 → 手表/健康同步 + notifyParentTrainFinished
  │        → gobackCheck({syncTrainData:true}) → 同 goBack 落库 + 清缓存 + 关 Overlay
  │        + 触发 TrainDataSync()（30s 节流）与日历/统计刷新 → [Completed 完成]
  └─ 路径 C：放弃删除 onNewCancelTrain → 确认「删除本次训练」
             → 先 props.onWatchDone()（触发 goBack 保存关闭）→ 350ms 后 dispatch delTrain(id)
             → SQLite delflag=1 软删 + Redux 移除 → [Deleted 软删墓碑]
```
关键证据细节：

- **单例锁与启动锁**（M4219）：模块级变量 `G` 存当前会话 id（未拿到 id 前为常量 `"__start_train_pending__"`）和全局组件引用 `q`。`StartTrain` 在 `G===undefined` 时通过 `g.xzroot.addRoot(...)` 挂到根节点；若 `G` 已有值且 `maximalCurrent` 为真，则当 `pastProps.id` 与现有 id 相同就调 `maximal()` 重新展开，否则 toast「每次只能启动一个训练」并忽略（`canStart` 同样只提示不启动）。`onClose` 关闭动画结束后 `remove()` 根节点并回调 `oncloseCB`。
- **Android 硬件返回键**（M4219）：`BackHandler` 监听返回 `backAction = function(){ return !s.state.minimal && (s.onMinimal(), !0) }`——非最小化时**拦截返回事件并最小化跟练**，不会直接退出或删除。
- **底部/顶部按钮文案差异**（M4220 底部栏、M4344 顶部右按钮）：
  - 底部栏「最小化」按钮（`minimal` 文案）：Android 调 `props.minimal()`（M4219 传入的 `onMinimal`）；iOS 底部左键也是最小化，右下「更多」打开菜单。
  - 顶部右侧主按钮（M4344）：`isToday` 时文字为 `TrainFinish`（「完成」），点击 `onWorkoutFinish`（即 `onWatchDone`）；非今日（如补录历史）显示「返回」，但回调相同（`onWorkoutFinish`），仅靠 M4221 `date===今天` 条件跳过确认弹窗。

### 4.3 最小化 `minimal` 与恢复（M4219）【实证】
- `onMinimal` 用 `measure` 测得底部区域坐标后 `setState({minimal:true, minimalX, minimalY})` 并动画 `minimalState`；全尺寸面板透明度随宽度插值降为 0，悬浮球 `floatTrain`（M4219 `Z` 组件）显示：圆角描边卡片，第一行文案 `LocalStrings.getLang().train_is_running`（「训练进行中」），第二行大号等宽数字 `Fsec(time, "d", {timer:true})`（跟练累计秒数），支持 PanResponder 拖动并限制屏幕边界，点击调用 `props.maximal`。
- 恢复 `maximal`：`setState({minimal:false})` 触发 `minimalState` 反向 spring 动画；因为 Overlay 始终挂在 `xzroot` 未卸载，`movement`、输入框实例、`countdown` 计时器与滚动位置全部原样保留。
- **注意区分另一层同名 `minimal`**：M4318 休息倒计时卡片自身有 `state.minimal`，用于把倒计时大圆盘缩成小圆点，并把 `"count_down_minimal"="true"` 和落点 `drop_place_x/y` 持久化到 AsyncStorage；这与整场跟练的最小化是两套独立状态，但名字相同，净室建模应避免重名混淆。

### 4.4 切后台与恢复：进程存活 vs 进程被杀
#### A. 进程存活（最小化切后台 / 用户切到其他 App）【实证】
- **会话总计时**（M4345 `FullTimer`）：前台每秒 `setInterval` 不是盲目累加，而是 `getElapsedFromStartTime(startTime) = Math.floor((Date.now()-startTime)/1000)`；监听 `AppState` 回到 `"active"` 时立即重算一次（`stateChange`）。即**按墙钟差值校准，后台挂起不掉秒**。
- **组间倒计时/正计时**（M4318 `stateChange`）：切后台记 `tobackground=Date.now()`；回 `"active"` 时计算后台经过秒数 `dt=(Date.now()-tobackground)/1000`：
  - 正计时（`isTimer`）：`setTime(parseInt((Date.now()-startTime)/1000))`。
  - 倒计时有氧补偿段 `cardioAccTime>0`：先扣有氧段剩余，若扣穿则把溢出负数结转到主段 `time` 上（`l = time + c`），若 `l<=0` 标记 `finishedInBackground=true`。
  - 普通倒计时：`h = time - dt`，若 `h<=0` 标记 `finishedInBackground=true`、调 `EndAct()`、停止后台任务 `bkStop()` 并 `removeAllDeliveredNotifications()`；回前台不补播到时铃声（`onFinish` 把 `finishedInBackground` 透传给外层回调）。
- **后台计时保活三件套**（M4318，仅倒计时剩余 `time>0` 且 `cardioAccTime<=0` 时启动后台任务）：
  1. **前台服务常驻通知**：`D.default.start(this.veryIntensiveTask, options)`，其中 `D` 为 `react-native-background-actions`（APK 内 ASC 类实证：`Lcom/asterinet/react/bgactions/BackgroundActionsModule;`、`RNBackgroundActionsTask`、`BackgroundTaskOptions`）。`options` 含 `taskName/taskTitle` 取自 `countdown_background_running`（「训练计时中」）、`linkingURI:"xunjiapp://fz/xunji"`（点通知深链回 App）、`parameters:{delay: time*1000, volume, alarmSetting}`。`veryIntensiveTask` 循环 `while (Date.now() < u)`，App 非 active 时每约 1 秒调 `updateNotification({taskDesc: "倒计时:{seconds}", progressBar:{max, value:剩余秒数}})`，到点若 App 仍在后台则 `playDouble` 播提示音 + 震动 1000ms。带防自旋保护（循环间隔连续 3 次 <250ms 自动 `bkStop()`，异常退出前台服务）。同时有 `D.default.stop()` 停止任务（`bkStop`）。
  2. **本地通知兜底**：M4318 中 `Y`（M4336 通知封装）管理固定 id `"123"` 的本地通知，组件卸载或跳过倒计时时 `cancelLocalNotification({id:"123"})`。
  3. **Android 悬浮窗倒计时**（M4335 + M4318）：原生模块 `CountdownOverlayModule`（ASC 类实证 `Lcom/trainnote/rn/CountdownOverlayModule;`）。受设置 `default_android_countdown_overlay` 与 VIP（`isVipEnabled`）门控，需 `checkPermission()` 悬浮窗权限；进后台 `syncOverlayCountdown` 显示，回前台 `hideOverlayCountdown()` 隐藏。净室产品若做类似能力须注意：地图范围说明与 spec 均未将跨应用悬浮窗列为必要能力，建议只做前台服务通知即可。

#### B. 进程被杀 / 冷启动崩溃恢复（M5482、M4220、M2542、M4219）【实证】
- 快照写入时机（M4220）：
  - `componentDidMount` 调 `startTrainRecoveryCacheTask`：先调度一次 `schedulePersistTrainRecoveryCache`，再 `setInterval(..., 15e3)` **每 15 秒**尝试持久化。
  - `schedulePersistTrainRecoveryCache` 在 `trainRecoveryPersisting` 进行中时只置队列标记，否则用 `InteractionManager.runAfterInteractions` 空闲执行写 AsyncStorage（避免阻塞交互/动画）。
  - 每次 `updateTrain` SQLite 成功回调、`onSetTitle`、`onNote` 后也调 `schedulePersistTrainRecoveryCache()`。正常 `goBack` 与组件卸载（`clearTrainRecoveryCacheSafe`）会清除恢复缓存并置 `trainRecoveryCleaned=true`。
- 冷启动恢复入口（M2542）：首页挂载逻辑中执行 `setTimeout(function(){t.tryRestoreTrainFromCrash()},800)`（延迟 800ms，等首页初始化）。函数 `tryRestoreTrainFromCrash` 逻辑：
  1. `trainRecoveryRestored` 守卫（只尝试一次），且 `TrainOverlay.startProps() === undefined`（当前无活动 Overlay）。
  2. `readTrainRecoveryCache()`（M5482）：先 `pruneExpiredTrainRecoveryCaches` 清掉过期快照（`expiresAt<=now`，无 `expiresAt` 则看 `updatedAt+24h`）；优先读 active 指针指向的快照，若失效则扫描全部 `@xunji/train/recovery-cache/v1/*` 取 `updatedAt` 最大且未过期的快照并修复 active 指针。
  3. `buildNormalizedTrainPastPropsFromRecoveryCache`：`pastProps` 带 `recoveredFromCrash:true, recoveryTimerState:Boolean(timerState)`；若 `recoveryTimerState===true && start>0`，则置 `startTimer:true` 且把 `end` 设为当前时间 `Date.now()`。
  4. 若带手表 id 则先 `dispatch({type:"setWatchId"})` 再回调 `StartTrain({pastProps})`，否则直接 `StartTrain({pastProps})`。
- **恢复后计时连续的原理**：`pastProps.start/end` 传入 `FullTimer` 后，`componentDidUpdate` 见 `startTime` 与 `end` 非空算出 `time=(end-start)/1000`；`startTimer:true` 触发 `TimerStartWithouAsk` → `FullTimer.perform` → 以 `startTime = Date.now() - 1000*time` 启动，因此**被杀死前的累计时长被完整接上并继续走动**。
- **手表恢复锁**（M5483）：若恢复时关联 `watchId`，M5483 会向 Apple Watch 发 `{type:"status"}` 探测（默认超时 1800ms），根据返回 `status` 为 `"working"` / `"non-working"` 决定锁状态，避免手表端仍在练而手机端状态冲突。

### 4.5 中途退出保存、放弃与 `Finish_Training` 完成保存的精确差异【实证】
- **完成入口确认（M4221 `onWatchDone`）**：
  - `movement.length === 0`：弹「取消训练 / 您还未添加任何动作」，按钮「取消本次训练」和「返回」——但点「取消本次训练」**调用的仍是完成函数 `e()`**（即保存空 movement 会话并退出，**不是删除**）。
  - `movement.length > 0` 且 `props.date === 今天 YYYY-MM-DD`：弹 `Finish_Training`（标题）/ `Finish_Training_hints`（「是否已经完成训练」），三个按钮：`done_with_share`（「完成并生成分享图」，执行 `e()` 后 800ms 调 `onShare`）、`Finish_Training`（直接 `e()`）、`cancel`（无操作）。教练记（`isTrainer`）会过滤掉分享按钮。非今日日期不弹确认直接 `e()`。
- **完成函数 `e()` 的副作用链**（M4221）：置 `watchTimerSyncClosed=true`、停手表计时、`SendMsgToWatch("workout-done")`、给各品牌手表发 `on-train-finished-phone`、三星手表发完成通知与 revision；非教练记时写华为健康（`addHuaweiHealth`）与 iOS 健康（`SaveiOSWorkout` 仅当间隔 3–300 分钟），最后调 `notifyParentTrainFinished()` → `props.onWatchDone({syncTrainData:true})`（M4220 即 `gobackCheck({syncTrainData:true})`）。
- **落库写入（M4220 `goBack` / `_update`）**：两条路径最终都走 `goBack` → `_update`：
  - 组装 `{id, movement, start, end: editor.state.end || Date.now(), types:[], datestr, title, note: getNoteWithCalorie(...), watch, templateid}`，若 `editor.state.end` 已有值则保留原 `end`（用于手动编辑结束时间场景）。
  - 只有 `editor.state.end` 非空或 `start>0` 才 dispatch `updateTrain`；若从未开始计时（`start==0`），`_update` 直接返回 `false` 不写库——但 `_fetchHook` 开场已 `createTrain` 插入过 `id` 空行，于是 SQLite 会残留一条 `start=0, end=0` 的记录，而 `queryLocalTrains` 只滤 `delflag=0` 把它也查出来。这是训记的一个边界脏数据缺陷【实证+推断】，净室务必避免。
  - 随后 `clearTrainRecoveryCacheNow()`、清手表会话锁与快照状态、调 `props.onClose()` 移除 Overlay。`gobackCheck` 末尾按参数决定是否触发 `TrainDataSync`（有 `syncTrainData:true` 且距上次 >30s 节流窗口才执行），并延迟 500ms/1s 刷新容量柱状图、训练完成状态、日历与计划列表缓存。
- **结论（重要）**：在训记本地 DB 中，「中途退出保存」与「完成训练」**写的是同一个 `localtrains` 行、同一组字段**，区别仅是触发确认弹窗与否、`note` 内卡路里计算、外部云同步触发及 UI 回调参数；DB 层没有区分草稿/已完成的字段。这也意味着**单靠训记 `localtrains` 无法区分「练了一半保存」和「练完打卡」**，统计完成率全靠组级 `done` 或外部计划完成标记（如 M5247 `updateTrainAllDone`、M4221 页面传出的 `donePercent`）。净室自研**必须显式建会话状态列**。

### 4.6 组级完成状态与自动休息联动（M4221 `onDone` / `onTimer`）【实证】
- 打勾 `onDone`：普通组翻转 `sets[i].done` 并强制 `user_rep=true, user_weight=true`；超级组翻转 `doneMap[roundIdx]`。若动作开了 `isClock`（打勾前先计时）且当前未打勾，则先弹计时器 `SetClock_open` 而不立即打勾。第一次打勾且会话计时未启动时自动 `TimerStart()`；取消打勾不会停会话计时。
- 自动休息：参数 `from:"agent"`（自动链路）或手动点计时图标，若打勾新增完成且 `props.default_auto_timer`（或特定路径 `a===true`）为真则调 `onTimer({cor:{from:"agent"}})` 开始倒计时；非最后一组时才在后续分支自动起计时（M4221 有对最后一组 `setidx === sets.length-1` 提前 return 的逻辑）。热身组休息时长取 `warn_restTime`（并向计时器传 `isWarnUp:true` 使用 `autotimer_warnup_*` 独立配置），正式组取 `restTime`。
- 定时到点或跳过回调 `onTimerFinish`：正计时 `handsetTimer` 场景写入 `trained_seconds` 和 `time`，当 `markDone` 为真时顺带置 `done=true, user_rep=true, user_weight=true` 并重算 `doneVolume`（计时即完成闭环）。

## 5. 映射到韧核健身 Room 的建议清单（供 #31 领域模型决策）
遵循约束：术语用 `训练计划 (Training Plan)`、`自适应计划 (Adaptive Plan)`、`跟练 (Guided Session)`、`WorkoutRecord`（`GLOSSARY.md` 与 `fitness-mvp-spec.md` 1.4 规定「一次跟练产生一条 WorkoutRecord」）；页面名 `WorkoutSession`；Room 为唯一数据库所有者（ADR-0002），`client_uuid` 幂等同步（spec 210/334），切换后台计时按系统时钟差值校准（spec 101/212），中途退出交互为「保存进度稍后继续 / 放弃本次 / 继续练」（spec 101），替换动作/自定义组次休息为 Pro/Max 权益且付费墙只在动作开始前触发（spec 63/75/77）。

### 5.1 核心原则：跟练会话表即草稿表，状态列显式建模（纠正训记三类缺陷）
1. **不要学训记「返回即关 Overlay 且无状态列」**：推荐只用一张主表 `workout_records` 贯穿「进行中 → 已完成 / 已放弃」，落库创建时机与 `status` 字段解耦草稿和正式统计。
2. **不要把草稿快照放 AsyncStorage / DataStore 拼 JSON**：直接用 Room 事务增量写会话/动作/组行，天然具备崩溃恢复与跨表一致性，进程重启后 `Flow` 自动恢复 UI，省去 15s 轮询快照和双数据源对账。
3. **不要用数组下标当排序、不要存中文枚举值、不要把元数据塞进 `note` JSON**：枚举用 Kotlin `enum class` + Room `TypeConverter`（存稳定英文常量名），关联用外键 + `position` 整数列。

### 5.2 推荐 Room 表与字段映射清单
**表 1：`workout_records`（训练记录主表，同时承载进行中 `Guided Session`）**

| 建议字段 | Kotlin/Room 类型 | 训记对应 / 来源 | 设计说明 |
| --- | --- | --- | --- |
| `id` | `Long` PK autoGenerate | 对应 `id`（改用自增） | 本地主键，勿用 `Date.now()` 防碰撞 |
| `clientUuid` | `String`（unique index） | 无（训记靠 id+openid） | spec 要求的幂等同步键，创建即生成 UUID |
| `status` | `SessionStatus` 枚举 | **净室新增**（训记缺失） | `IN_PROGRESS`（进行中/草稿）/ `COMPLETED`（已完成）/ `ABANDONED`（已放弃）；放弃可直接删 `IN_PROGRESS` 行或置 `ABANDONED` 留痕，二选一定死 |
| `planId` / `planDayId` | `String?` / `Long?`（索引） | `templateid` 与 `note.personalplanid` | 关联训练计划/自适应计划；自由训练为 null，不再混用 `-1` 或塞进 `note` |
| `originTemplateId` | `Long?` | `templateid`（个人模板） | 若个人模板复用 `Training Plan` 实体则可合并为 `planId`（供 #31 定夺） |
| `dateLocal` | `LocalDate`（epochDay 存 Long） | `datestr` | 归属训练日；跟练归属日默认开练日 |
| `startedAtEpochMs` | `Long`（默认 0） | 近似 `start`（但训记会平移） | **首次开练墙钟时刻**，永不因暂停改变；未开表为 0/null |
| `lastResumedAtEpochMs` | `Long?` | 训记平移后的 `start` | 当前计时段的墙钟锚点，专供进程重启后恢复墙钟累计 |
| `elapsedActiveMs` | `Long`（默认 0） | 训记 `end-start` 隐含时长 | 已累计有效计时时长（暂停时结算累加），UI 显示 `elapsedActiveMs + (timerRunning ? nowElapsed() : 0)` |
| `endedAtEpochMs` | `Long?` | `end` | 完成为实际完成时刻；手动编辑起止时间同步更新 |
| `timerRunning` | `Boolean` | `timerState` / `end==0` | 会话总计时开关（与 `status` 正交：最小化仍 true，暂停则 false） |
| `title` | `String` | `title` | 自研标题，建议长度上限与规格一致（训记为 20 字） |
| `notesText` | `String`（默认 `""`） | `note.text` | **纯文本心得**，绝不混入计划状态/心率/卡路里 |
| `estimatedKcal` / `heartRateSummary` | `Int?` / `String?`（或 BLOB 心率摘要） | `note.calorie` / `note.heartRate` | 拆独立可空列，方便统计查询与 SQL 聚合 |
| `defaultRestSeconds` | `Int?` | 动作 `restTime` 之外的统一覆盖场景 | 可选：统一休息设置时的会话级默认；非必要可只放动作表 |
| `createdAtEpochMs` / `updatedAtEpochMs` | `Long` | `version` 辅助信息 | 本地审计与增量同步游标 |
| `syncState` / `isDeleted` | 枚举 `SyncState` / `Boolean` | `sync_type` / `delflag` | `syncState`：`LOCAL_ONLY`/`PENDING`/`SYNCED`；`isDeleted` 仅对已同步完成记录软删，`IN_PROGRESS` 放弃可直接物理删除 |

- 唯一性约束：`clientUuid` UNIQUE；部分唯一索引（SQLite partial unique index `CREATE UNIQUE INDEX ... ON workout_records((1)) WHERE status='IN_PROGRESS'` 或 DAO 事务检查）保证**同一时间最多一个 `IN_PROGRESS` 会话**，替代训记模块级内存变量 `G`（重启即丢）。DAO 提供 `observeActiveSession(): Flow<WorkoutRecordWithDetails?>` 驱动全局悬浮「训练进行中」入口。
- **所有历史列表、PR、容量统计、日历打卡查询必须带 `WHERE status = 'COMPLETED' AND isDeleted = 0`**（根治训记 `queryLocalTrains` 混入 `start=0` 半成品的问题）。

**表 2：`workout_exercises`（跟练动作实例表）**

| 建议字段 | 类型 | 训记对应 / 说明 |
| --- | --- | --- |
| `id` / `workoutRecordId` | `Long` PK / FK（`ON DELETE CASCADE`） | 外键索引必加（Room 外键性能与一致性） |
| `position` | `Int` | 替代数组下标排序（训记无此列靠 JSON 数组序） |
| `exerciseId` / `exerciseSlug` | `String` | 对应 `key`，关联预置动作库 `slug`（spec line 200）；自定义动作同样用稳定 ID |
| `nameSnapshot` | `String` | 对应 `label`，防动作库改名后历史失真 |
| `trackingType` | `ExerciseTrackingType` 枚举 | 净室映射 `exetype`：`WEIGHT_REPS`(`weight`)、`BODYWEIGHT_REPS`(`times` 纯自重次数)、`ADDED_WEIGHT`(`plus_weight` 自重+附加负重)、`ASSISTED_BODYWEIGHT`(`help` 辅助重量)、`DURATION`(`record`)、`CARDIO`(`cardio`)、`STRETCH`(`stretch`)、`TABATA`(`tabata`)。比训记 `type` 与 `exetype` 双重口径清晰 |
| `restSeconds` / `warmupRestSeconds` | `Int` | 对应 `restTime` / `warn_restTime` |
| `isSingleSide` | `Boolean` | 对应 `singleSide`（左右重量分别记录） |
| `barWeightKg` | `Double?` | 对应 `barWeight`（净室内部统一折算存 kg，显示层按偏好转 lbs） |
| `bodyweightKg` | `Double?` | 对应 `currentWeight`（`plus_weight`/`help` 容量计算所需体重快照）；也可上提到会话表做默认 |
| `interSetCardioName` / `interSetCardioSeconds` | `String?` / `Int` | 对应 `cardioAcc.name` / `cardioAcc.time`（`cardioAcc` 整个对象删除即字段置 null/0，等价于训记置 `undefined`） |
| `notesText` | `String` | 对应 `movement.note`（当次动作备注）；全局动作技巧仍存动作库表，不写进跟练表 |
| `supersetGroupId` / `supersetPosition` | `String?` / `Int?`（可空） | **超级组净室推荐方案**：同级关联多个 `workout_exercises` 行共享一个 `supersetGroupId`（或用独立 `superset_groups` 小表存名称与轮数）；优于训记嵌套二维 `moves[][]`（无法按子动作独立查历史 PR、替换与排序易乱） |
| `recordPresetKey` / `recordFieldsJson` | `String?` | 有氧自定义记录字段预设（可选，对应 `recordPresetKey`/`recordFieldKeys`） |

**表 3：`workout_sets`（组次表）**

| 建议字段 | 类型 | 训记对应 / 说明 |
| --- | --- | --- |
| `id` / `workoutExerciseId` | `Long` PK / FK（`CASCADE`） | 稳定主键替代 `setidx` 下标（训记删组/复制组按数组下标增删导致手表 `setidx` 同步极易错位，PR 也只记 `setidx`） |
| `setIndex` | `Int` | 同动作内组序号（展示用） |
| `setType` | `SetType` 枚举 | `WARM_UP`（对应 `"热"`）、`WORKING`（正式组，对应 `setType` 缺省）、`DROP_SET`（递减组，对应 `"递"`）。不采用中文字符串 |
| `weightKg` | `Double?` | 统一存 kg（右/双侧标准重量；纯次数/时间组可为 null）。显示偏好 lbs 只在 UI 格式化层转换，消除 `kgWeight`/`lbsWeight` 缓存不同步问题 |
| `reps` | `Int?` | 次数；`repsMin`/`repsMax`（`Int?`）承接 `repRange`（如决定支持次数范围） |
| `leftWeightKg` | `Double?` | 对应 `left_weight`（`isSingleSide` 时使用） |
| `rpe` | `Float?` | 对应 `rpe`；范围校验 6.0–10.0、步进 0.5（9 档可做成枚举或密封值类，计算与喂给自适应引擎时就是 Float，无需字符串解析）；`rpe >= 10f` 即表达力竭，**不增设独立 `FAILURE` 组类型** |
| `isDone` | `Boolean` | 对应 `done`（超级组建议下沉到每个子动作各自的组上打勾，`isDone` 独立记录；整轮完成度派生计算，避免训记 `doneMap` 整轮一刀切） |
| `userEditedWeight` / `userEditedReps` | `Boolean` | 对应 `user_weight` / `user_rep`。**给下游自适应引擎的关键输入**：区分「按预填计划值直接打勾」与「用户临场加重/减次后完成」，判强度增量应更信任显式用户调整或实测 RPE |
| `notesText` | `String?` | 对应 `sets[i].comment`（组备注）；超级组内每组同样有自己的备注而无需 `commentMap` |
| `durationSeconds` / `trainedSeconds` | `Int?` | 对应 `time` / `trained_seconds` 与 `cardioTime`（时间型/有氧组实测秒数；净室字段命名二选一统一，不要像训记 `time` 与 `cardioTime` 混用） |
| `tabataRounds` / `workSec` / `restSec` / `prepareSec` | `Int?` | 若纳入 Tabata 则平铺列（对应 `circle/prepareTime/performTime/restTime`），不纳入可不做（建议 #31 明确 MVP 边界，spec 未要求 Tabata） |

**表 4：递减子段 `workout_drop_segments`**（也可并入 `workout_sets` 用自引用 `parentSetId`）

- 字段：`id`、`parentSetId`（FK → `workout_sets.id`，`CASCADE`）、`segmentIndex`、`weightKg`、`leftWeightKg`、`reps`。
- 主段重量/次数直接存主 `workout_sets` 行的 `weightKg`/`reps`，子表只存第 2、3…次减重组（对应训记 `dropset` 数组；若净室把主组首段也归入子表统一存取亦可，只需保证 `setType=DROP_SET` 与子段表强一致，由事务同时写入，杜绝训记 `setType` 与 `dropset` 数组分离清理的脏状态）。

### 5.3 超级组 / 组间有氧 / 练前热身取舍建议（供 #31 拍板）
- **超级组范围确认**：地图 Notes 范围基线明确列了「热身组/递减组/正式组」，未把超级组列入核心组，但用户票据要求查明「是否存在超级组」。本报告已证实训记存在超级组（`moves` 二维数组 + `doneMap` 等）。若 #31 决定本期 MVP 支持超级组，采用上述 `supersetGroupId` 平铺关联模型（组各自打勾），不要照搬二维 `moves`；若本期不支持，领域模型预留 `supersetGroupId` 可空列即可零迁移成本后加。
- **组间有氧**：结构简单（动作级 `{name, time}` 秒数 + 组间休息后追加倒计时阶段），适合并入 `workout_exercises.interSetCardio*` 两列与休息计时状态机的一个子阶段 `RestPhase -> InterSetCardioPhase -> NextSet`。注意它不属于某一条 `workout_sets` 行自身的完成状态。
- **练前热身 / 练后放松**：训记只是计划绑定的只读图文清单（`stretchmap`），无完成勾选。净室若要支持「练前热身/练后放松打卡标记」，建议挂在跟练会话表 `warmupDoneAtEpochMs` / `cooldownDoneAtEpochMs`（可空时间戳，默认 null）+ 计划模板上的热身/放松流程引用，而不是塞进某一条正式组里伪造 `WARM_UP` 组。

### 5.4 生命周期计时与持久化的净室实现要点（对照 spec 与 ADR）
1. **计时源双轨**：spec 要求用 `SystemClock.elapsedRealtime()` 差值驱动 UI（防 Handler/协程累加漂移），训记用 `Date.now()`。两者要同时满足——内存中持 `SystemClock.elapsedRealtime()` 基准做丝滑刷新；数据库持久化墙钟 `lastResumedAtEpochMs` + `elapsedActiveMs`（因为 `elapsedRealtime` 开机累计值在手机重启后失效）。冷启动恢复时若 `timerRunning` 为真，用 `nowEpochMs - lastResumedAtEpochMs` 补回关机期间流逝的时间（或按产品规则：杀进程超 N 小时自动暂停，避免隔夜误计时——训记无上限直接累加墙钟差值，可能把关机一夜算进训练时长【推断风险】）。
2. **落库节奏**：`IN_PROGRESS` 会话在 `create` 时即落 Room 行；组打勾、改重量/RPE/备注、排序在事务内立即（或 ≤300ms 合并防抖）写 Room 并更新 `updatedAtEpochMs`，不再维护第二份 AsyncStorage JSON 快照。前台服务与 Room 写库都在 Kotlin 层，Rust 不参与（ADR-0002）。
3. **退出与完成状态迁移（对齐 spec 101 三选弹窗）**：
   - 「继续练」：留在 `IN_PROGRESS`，关闭弹窗。
   - 「保存进度稍后继续」：保持 `status = IN_PROGRESS`（或转为最小化悬浮态），写 `elapsedActiveMs` 后离开 `WorkoutSession` 页，首页/全局悬浮胶囊提供恢复入口（比训记返回即关闭 Overlay 再靠 `start/end` 猜状态更明确）。
   - 「放弃本次」：明确二次确认后删除该 `IN_PROGRESS` 会话及其 `CASCADE` 组数据（或置 `ABANDONED` 但不计入任何统计/PR/计划完成度）；**不要先保存再延迟 350ms 软删**（训记这种写法在 350ms 内进程崩溃会留下未删记录）。
   - 「完成训练」：置 `status = COMPLETED`、`endedAtEpochMs = now`、结算 `elapsedActiveMs` 与 `estimatedKcal`，同一 Room 事务更新计划执行进度；只有 `COMPLETED` 触发云同步 `/workout-records/sync` 与统计刷新。跟练中途**绝不弹付费墙打断**（spec 77）。
4. **PR 与动作历史（衔接增值组票据）**：训记在每次 `updateTrain` 都跑 `insertBundlePR` 往 `histindex`/`prtables` 写 `MaxWeight` 和 `MaxOneRM`（Epley 变体 `weight*(1+0.0333*reps)`，`reps==1` 直接取原重，lbs 乘 `0.4532`，M4121/M4106），且删组时 `removePR` 只按重量值匹配删除，PR 表只记 `setidx` 不记组主键——极易留下失效 PR 或误删并列 PR。净室应以 `workout_sets`（`isDone=1`、排除 `WARM_UP`）JOIN `workout_records(status='COMPLETED')` 为唯一事实源，用 SQL `MAX` 聚合或基于 `setId` 外键增量维护 PR 表，天然随删改一致。公式系数选型留给对应 RM/容量票据细化。
5. **与 `AdaptiveEngine`（Max Rust UniFFI 纯函数）的边界**：
   - 跟练过程与记录读写全在 Kotlin + Room；`AdaptiveEngine` 只做纯计算。
   - 输入摘要 `WeekCompletionSummary`（spec line 242）由 Kotlin 在后台线程从 Room DAO 一次性聚合：每周每个动作的目标组数 vs `isDone` 且非 `WARM_UP` 的实际完成组数、平均/末组有效重量与次数、RPE 分布（尤其 `rpe >= 9` 或 `rpe = 10` 力竭次数）、是否未完成即放弃（`ABANDONED` 不喂入或按完成 0 处理，需 #31 决策）、计划调整 `planId`。
   - 输出调整后的 `Adaptive Plan` 版本与下一周建议组次/RPE 由 Kotlin 写回 Room（计划表/计划日表），下一轮 `Guided Session` 开练时从该 `Adaptive Plan` 快照生成初始 `workout_exercises`/`workout_sets`（预填重量次数，`isDone=false, rpe=null`），快照与模板彻底解耦，之后用户在跟练中的改动不回写污染原模板（训记部分快捷模板路径会在 `updateTrain` 时回写 `universal_plan_*` 动作重量，M5247 `M(v.templateid)&&_(v.templateid,v.movement)`，净室需决定是否默认回写模板——建议**默认不回写计划模板**，回写需用户显式「另存为模板/更新模板」动作，并受模板权益门控）。
6. **权益门控位置**：按地图范围与 spec 63/75，跟练中的「替换动作」「自定义组次/休息时长」属于 Pro/Max 能力；替换入口进入前判断 `Entitlement`，Free 用户展示升级引导但不打断已经开始的计时器，且已进行的跟练绝不因中途登录态/权益刷新弹付费墙（spec 77、地图红线）。备选动作预置数据源可直接复用动作库 `substitution_ids_json`（spec line 200），跟练中临时添加的备选列表如需持久化再加 `workout_exercise_alternatives(workout_exercise_id, exercise_id, position)` 关联表（建议默认不持久化临时备选池，跟练页「换动作」直接读 `substitution_ids` + 动作库搜索即可满足核心诉求，减少表数量——供 #31 权衡）。

## 6. 一页速查：训记字段 → 概念对照表
- 训练行：`localtrains` = 一次跟练/一条 `WorkoutRecord`（含未完成态）；`movement` = 动作实例 JSON 数组。
- 正式组：`setType` 缺省 + `done` 布尔；热身组：`setType === "热"`；递减组：`setType === "递"` + `dropset[]`。
- 力竭：无独立组类型，由 `rpe === "10"`（或字符串 `"10"`）表达；RPE 取值 6–10 步长 0.5。
- 超级组：`movement.moves[roundIdx][subIdx]` 二维数组 + `doneMap[roundIdx]` + `SuperSetWarmUpMap[roundIdx]` + `commentMap[roundIdx]`。
- 单位：`unit` ∈ `"kg"`/`"lbs"`；容量/PR 精确系数 `0.4532`，UI 切换单位有 `0.45` 整数截断近似。
- 备注：组 `sets[i].comment`（超级组 `commentMap[i]`）；动作当次 `movement.note`；动作全局技巧 `systemcomments.comment`；训练心得 `localtrains.note`（JSON 字符串 `{text, calorie, heartRate, ...}`，混有 `personalplanid` 等计划元数据）。
- 组间有氧：`movement.cardioAcc = {name, time}`（动作级）；备选动作：`movement.moveOptions`（≤4）+ `optionMain`；复制组：`onCopy` 保留重量次数类型与 RPE、清备注与时间并置 `done=false`，同时广播手表消息 `"on-copy-set"`。
- 生命周期：`TrainOverlay`（M4219）根节点 Overlay 单例（全局变量 `G` + 哨兵 `"__start_train_pending__"`）→ 创建即写 SQLite 行 → 最小化不卸载 Overlay、悬浮球显示 `train_is_running` → Android 硬返回拦截为最小化 → 返回保存/完成保存都走 `goBack` 更新 `end` 并删 AsyncStorage 恢复缓存 → 放弃走 `onNewCancelTrain` 先存后 `delTrain` 软删 `delflag=1` → 杀进程靠 AsyncStorage `@xunji/train/recovery-cache/...`（15s 周期快照、24h TTL）在首页延迟 800ms 自动 `StartTrain` 恢复。
