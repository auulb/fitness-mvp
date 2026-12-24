# 训记官方计划、个人计划与「个人计划(AI)」规则解剖及对 Max 自适应引擎的启示

- 票据：《【Research】训记官方计划与个人计划（AI/编排）规则解剖及对自适应引擎的启示》
- 参考对象：训记 `com.trainnote.rn` v7.0.336（APK SHA-256 `6107e664…a57518ad6`），Metro 明文 bundle 预切分模块 `modules/<moduleId>.js`
- 目标基线：韧核健身 `94a95b8`、ADR-0002、`docs/specs/fitness-mvp-spec.md`、`GLOSSARY.md`
- 研究方法：纯静态分析。未 attach Frida、未改动模拟器或 APK；使用 `rg`、脚本抽取局部方法、Node `vm` 只读求值纯数据模块做聚合统计，并用 ASC 核查 Java/DEX 层与原生 `.so` 清单。
- 证据分级：【代码实证】= bundle 内可直接读到的执行逻辑/结构；【接口下发证据】= 客户端请求/响应消费代码证明数据来自服务端或 CDN；【合理推断】= 基于代码的设计归纳或对 Max 的建议，不冒充训记原实现。
- 合规口径说明：票据提到的 spec 10.5 在当前基线 `94a95b8` 的 `fitness-mvp-spec.md` 中尚无同名小节（第 10 节为支付、资质与上架），但 `GLOSSARY.md:19-21` 已明确「自适应计划」`_Avoid_: 聊天式 AI 计划、固定模板计划`。本报告严格遵守「不为确定性规则引擎宣传虚假生成式 AI」的底线。

---
## 0. 结论速览

1. **「个人计划(AI)」是三层混合产物，既不是纯本地确定性算法，也不是服务端直接下发完整计划**【代码实证】：
   - 底部第三个 Tab 的语言键叫 `PersonalWorkouts = "个人计划(AI)"`（模块 430），但该 Tab 实际渲染的是**个人周期计划列表**（模块 2542 → 子组件 5802，`fetchPersonalWorkouts` → `POST_GZIP /personalworkout/fetch/v3`），列表里才有「AI定制计划」入口（模块 5802 → 路由 `WorkoutPlanAI`，主模块 6640）。
   - 进入 AI 向导后：本地先做伤痛过滤、场景预设包/自定义预设包、用户参数收集和 Prompt 拼装（模块 6643/6654/6652/6655）；客户端从训记服务端 `/ai/api_key/v2` 领取临时 `apiKey` 与 `endpoint`，**直接 `fetch(endpoint)` 调用远端 `qwen-turbo`** 生成 7 天动作 ID 排布；随后由本地代码**硬编码覆盖**组数/次数/休息、本地挑选热身、按历史记录估算推荐重量，最后建文件夹、建模板并调 `/personalworkout/create/v3` 保存（模块 6640）。
2. **LLM 不决定组次/重量/休息**【代码实证】：Prompt 输出 JSON 仅含 `plan_name / plan_description / plan_days[7]{day,title,moves:[动作ID]}`。客户端解析后按 Biomechanics `type` 统一写死：Compound `4组×8次/休120s`，Isolation `3组×12次/休60s`，缺数据兜底 `3/12/60`（模块 6640、6652、5326）。
3. **存在多套本地历史递进/减载与日程顺延逻辑，但规则分散且彼此独立**【代码实证】：
   - 个人模板「双重递增」（模块 5612）；
   - UniversalPlan 下周期 `increment` 加重与 `deload` 失败减载（模块 5065，减载阈值常为连续 3 次不达标 → 重量×0.9、次数=8）；
   - PlatformPlan 基于用户自评 `easy/normal/hard` 的重量增减（模块 6731/4289，默认 +2.5/0/-2.5kg）；
   - 个人计划定时自动减载 runtime overlay（模块 5249，默认每 4 个正常周期减载 1 周期、强度系数 0.6）；
   - 未练自动顺延与周期重置（模块 6720、5745、5279）。上述调整均不读取组内 `rpe` 字段。
4. **两个命名陷阱**【代码实证】：`PeriodicAutomaticScheduling`（简中「开启自动安排」）属于**碳循环饮食模块**（模块 6555 邻近 `CarbUserGuide`/`/updateCarbCycleFator`），不是训练自动排程；`trainingPlanDev`（「训练计划（开发）」）只作为语言资源键存在于模块 429/430/431，未找到同名静态代码引用。
5. **Java / 原生层不承担计划算法**【代码实证】：ASC `findrefs` 对 `personalworkout`、`/ai/api_key` 在 DEX 无业务命中；`com.trainnote.rn` 原生类集中在手表互联、桌面小组件、倒计时悬浮窗、OpenCV/GIF 等；`lib/arm64-v8a` 也无计划规则库。计划算法主体在 JS bundle，远端大模型调用从客户端直连。

---
## 1. 三个 Tab 的真实指向与官方计划入口

模块 5692 的 TabView 定义三个路由：`first=OfficialPlan`、`second=PersonalPlan`、`third=PersonalWorkouts`。父组件模块 2542 传入三个 child（静态引用链 2542 → 5692）：

| Tab | 语言键与简中文案（模块 430） | 实际 child 模块 | 实际内容 |
|---|---|---|---|
| 官方计划 | `OfficialPlan = "官方计划"` | 5624 | 官方计划目录/分类卡片与计划入口（含 `UniversalPlan`、`PlatformPlan`、5x5、PPL、居家等专用路由） |
| 个人模版 | `PersonalPlan = "个人模版"`（英文 `Template`） | 5494 | 用户模板/文件夹列表（`templateList`），支持模板递增规则与分享 |
| 个人计划(AI) | `PersonalWorkouts = "个人计划(AI)"` | 5802 | 个人周期计划列表：启动/编辑/排序/终止，含「AI定制计划」(`aiPlanCard`) 与「添加计划」(`addPlan`) |

【代码实证】模块 5624 的分类键（`currentActiveTab`）与票据键名映射：

- `buildmuscle` → `MuscleBuildingMen`（增肌·男）；`buildmuscle_girl` → `MuscleBuildingWomen`（增肌·女）；
- `fatlose` → `FatLossToning`（减脂塑形）；`bodyparts` → `TargetedAreaTraining`（部位专攻）；
- `powerlifting` → `PowerliftingProgram`（力量举）；`fatlose_old` → `LegacyTrainingPlan`（旧计划，UI 明示「旧计划不再进行维护」）；
- 另有 `functionaltraining`、`dev` 分区。模块 5624 内嵌大量静态卡片配置（封面图 URL、`planid`、说明文案、跳转路由），不是运行时按算法生成；计划内容进入详情后再按 ID 从本地缓存、内置模块或 CDN 拉取。

---
## 2. ① 官方计划与个人计划的内部 Schema

### 2.1 计划模板与实例双层结构

训记把「动作组合模板」和「周期日程实例」分开：

1. **动作模板 `template`**（本地模板库 / 服务端模板 / AI 保存时创建）：
   `{ id / templateid, name, movement: Move[], rules: { [moveKey]: Rule }, color }`
2. **周期日程项 `seq` 项**：`{ datestr: "YYYY-MM-DD", dayType: "train"|"rest"|"rest-by-user"|"trained", workout 或 template: { templateid, name, movement }, color }`。

### 2.2 官方计划（UniversalPlan / PlatformPlan）Schema

【接口下发证据】计划 JSON 有三个来源：
- 内置本地包：模块 5069 聚合 167 个纯 JSON 计划模块（如模块 5070 起）；模块 6731 对 `planid` 155/156 直接走本地映射（`q={155:!0,156:!0}`）。
- CDN：模块 5065 `GETCDN("/universalplan/"+id)`（`Se` 函数；少数内置计划直接命中本地 map）。
- 业务服务端：`POST /fetch_universal_plan_id { id }`（模块 6731），以及今日计划查询 `POST /have_universal_plan_v2 { datestr, cache }`（模块 5731）。

【代码实证】对模块 5069 全部 167 个内置计划的只读聚合统计（只统计字段与数值分布，不复制专有动作编排）：

- 顶层键：`id, planTitle, planDesc, originTemplates, replacer, relativeArticle, relativeMove, planType, titleUrl, needWeight, hasComunity, useTotalCalorie, newRules, seqRules, newPlan, belongto, weeknumber, block, created_at, updated_at`。
- `weeknumber`：25 个计划为 `1`，142 个为 `-1`（UniversalPlan 的 `genWorkout` 只遍历一轮 `originTemplates` 生成循环微周期；PlatformPlan 的 `RawTemplateToWorkout` 才用 `weeknumber` 展开多周）。
- `originTemplates` 长度范围 2–42；每项 `{ desc, limit, datestr, dayType, template, backgroundurl, block?, stretch_id?, color? }`；`dayType` 合计 `train:1209`、`rest:328`。
- `template`：`{ name, templateid, movement }`；每个模板动作数 min 0 / max 12 / 均值 6.59（训练日通常非空）。
- 原始动作项 `movement[]` 键：`key`（动作 ID）、`percent`（相对基准重量系数，0.05–1 的小数）、`relative`（对应 `relativeMove` 基准动作槽位）、`warnup`（是否插入自动热身组）、`resttime`、`warn_resttime`、`cardioAcc`（有氧附加配置）、`amap`（「尽可能多做，做到力竭为止」布尔标记，模块 4222）、`rules`。
- `rules.increment` 字段：`{ has, unit, weight, overReps, overSets, frequency }`。内置数据中 `overSets` 以 3/4/5/2 为主，`overReps` 以 12/10/15/5/20/8 为主，`increment.weight` 主要为 `2.5`（4368 处）与 `5`（3535 处）。
- `rules.deload` 字段：`{ has, percent, frequency, incrementReps }`；内置数据中 `percent` 全部为 `0.9`，`frequency` 为 `3`（7392 处）或 `2`（572 处），`incrementReps` 全部为 `8`。
- `block`：对象映射 `{ "<blockId>": "<每周重复次数>" }`，如含 `"-1"` 键时对应减载区块（模块 6731 在 `needDeload` 为真时纳入 `block == -1` 的 `originTemplates`；`6454` 中 `hasDeload = Boolean(block && block[-1])`）。`seqRules` 在 UniversalPlan 中主要映射饮食营养比例索引（`{fat,carb,protein}`），不是训练动作规则。

【代码实证】`RawTemplateToWorkout`（模块 6731）生成 PlatformPlan 日程：`for F < weeknumber` → 遍历 `block` 分组键 → 每组重复 `parseInt(block[key])` 次 → 展开组内 `originTemplates` → 逐日 `datestr = start + addIdx`；随后用 `IsUnlockWorkout` 把锁定模板的 `movement` 置空（权益锁定在实例层裁剪）。

### 2.3 生成后的动作实例、组次、重量、RPE 与休息

【代码实证】实例动作结构（模块 6731 `M`、5065 `genWorkout`、6652 `convertAIPlanToTemplate`）：

- `{ key, label, exetype, sets: Set[], restTime, warn_restTime?, singleSide?, cardioAcc?, rules?, difficulty? }`；
- 常规正式组 `Set`：`{ weight, reps, unit, done: false, setType: "" }`，单侧动作带 `left_weight`；热身组 `setType: "热"`；组内记录阶段另有 `rpe`（模块 4221 `setState movement[i].sets[j].rpe`、模块 5526 显示 `RPE-...`）。
- 计时/有氧组：`{ clock_times: 1200, ... }`（AI 计划保存时模块 6652）或 Tabata `{restTime:10, prepareTime:5, performTime:20, circle:8}`（模块 5065/6731）。
- **初始推荐重量**：不是固定写死重量，而是用相对基准动作的历史/输入重量计算。`oneRM(w, r) = +(w*(1+0.0333*r)).toFixed(1)`（模块 4106），计划里用 `oneRM(基准重量, 5) * percent`，再按可用杠铃片/哑铃重量表靠拢（模块 6731 `M`、5065 `genWorkout`、5327 `FormatWeightUseCorrectEquip`）。用户可在 `EquipmentPage` 维护可用杠铃/哑铃重量清单（默认杠铃片含 1.25/2.5/5/10/20kg 等成对配置，模块 6731 `O`）。
- **自动热身组**（模块 5237 `genWarnupSet`，当 `warnup=true` 时前置；杠铃 ≤20kg 时该函数返回空数组）：
  - 哑铃：40%×10、65%×8、80%×5（靠拢可用哑铃重量）；
  - 杠铃：≤20kg 不加；20–30kg 三组 20kg×3；30–40kg 三组 20kg×8（肩推特例 20kg×5）；≥40kg 时 40%×10（下限20kg）、65%×8、80%×5。
- **组间休息**：`resttime || 60` 秒，热身休息 `warn_resttime || 30` 秒（模块 5065）。内置计划中显式 `resttime` 常见值为 15、30、60、20、120、90 秒，未填写占 2937 处（走默认 60）。
- **RPE 定位**：官方/个人计划的模板目标主要用「组数 + 次数 + 重量/百分比 + 自评简单/正常/困难 + 休息秒数」，**模板生成阶段不产 RPE 目标**；`rpe` 是用户跟练记录字段，未参与下文任何调整公式。

### 2.4 个人计划 `PersonalWorkouts` 与个人模板 `Template` Schema

【代码实证】模块 6588（编辑器 `WorkoutEditor`）、6719（Redux model `personalworkouts`）、6720（日程更新）、5249（减载）：

- 顶层计划：`{ id, workoutname, isStart, workouts: DayItem[], females: DayItem[7], autoExtend: boolean, deloadConfig, deloadState }`。
- `DayItem`：`{ id, trained: boolean, templates: [{ id }] , executeDate: "YYYY-MM-DD" }`；`templates` 为空数组即休息日（5734 `isRestWorkout`）。编辑器最多 30 天（6588 `planMax30` 文案与 `workouts.length>=30` 判断）。
- `females` 固定 7 个槽位，是经期/周期模式独立日程，不直接改动正常周期计数；`MakeFemaleBlank` 初始化 7 个空 `templates`（6640、6588）。
- 提交接口：`POST_GZIP /personalworkout/create/v3` 与 `/personalworkout/update/v3`，字段即上述 `workouts, workoutname, isStart?, females, autoExtend, deloadConfig, deloadState`；批量修正走 `/personalworkout/batch_update_v3 { plans }`（6719）。
- 拉取接口：`POST_GZIP /personalworkout/fetch/v3 { datestr: 当月日期 }`，返回 `{ a: plans, p: 含 datestr 的生理期日期项列表 }`（6719）。
- 模板递进规则 `template.rules[moveKey]`（模块 5612/5596）：`{ startReps, repsIncrement, resetReps, targetReps, weightIncrement }`。

---
## 3. ② 「个人计划(AI)」生成真相与完整调用链

### 3.1 五步向导输入与本地前置规则

【代码实证】模块 6640（`WorkoutPlanAI` 容器）+ 6643（常量）：

- 5 步 `STEPS`：`pain`（伤痛）→ `scene`（场景）→ `preset`（预设包）→ `moves`（动作编辑，上限 35 个，模块 6648）→ `settings`（目标/每周天数/重点部位）。
- `formData` 初始值：`{ goal: "muscle", trainingDays: 3, selectedBodyParts: [], experience: "" }`；`GOAL_OPTIONS` 为 `muscle`（增肌）/`fat_loss`（减脂）；`TRAINING_DAYS` 为 `[3,4,5,6,7]`；`EXPERIENCE_OPTIONS` 为 `beginner / intermediate / advanced`；`SCENES` 为 `gym / home / bodyweight / band`。
- 预设包 `PRESET_PACKAGES`（6643）是本地内置动作 ID 列表，另有服务端自定义预设接口：`GET/POST /workout_preset/custom_presets`、`save_custom_preset`、`update_custom_preset`、`delete_custom_preset`（模块 6652/6640）。
- 伤痛智能预设（模块 6654）：按 `shoulder / lower_back / knees` 及多选生成 `isSmartPreset: true` 的候选预设。过滤规则为读取模块 5326 的 `joint_stress` 数组并剔除与伤痛重叠的动作，再追加少量硬编码核心/下肢/拉伸动作；`isMoveSafeForPain` 用同一规则单动作过滤。这是**纯本地规则**，与 LLM 无关。
- 模块 5326 共 804 个动作生物力学元数据：`type` 分布 `Isolation:464, Compound:340`，另有 `pattern`（Push 232、Pull 227、Isometric 150、Hinge 105、Squat 79、Isolation 10 等）、`plane`、`joint_stress`、`attributes`（单侧、支撑、稳定性等）、`equipment_std`。

### 3.2 远端大模型调用（决定性代码证据）

【代码实证】模块 6640 `generatePlan`（及模块 6655 `promptMaker`、6656 JSON 示例生成器）：

1. 前置额度查询：`POST_Train("/ai/daily_limit/v2", {})` → 消费 `res.canRequest, remaining, limit, resetTime, periodDays, userType, limitConfig`。UI 兜底显示普通用户默认 `{periodDays:3, limit:1}`、Pro 默认 `{periodDays:1, limit:5}`（6640 render 中默认值）。
2. 本地构造请求参数 `u = generatePlanData(state)` 并生成 `{ prompt, idMapping }`：
   - `6655` 把动作库候选映射为短数字 ID（`idMapping: 数字 → moveId`），减少 Token 并限制模型只能从列表选动作；
   - 按训练天数硬编码分化提示：3 天 Full Body×3 + 4 休；4 天 `[Upper, Lower, Rest, Upper, Lower, Rest, Rest]`；5 天 `[Upper, Lower, Push, Pull, Legs, Rest, Rest]`；6 天 PPL×2 + 1 休；7 天 PPL + Active Recovery + PPL（仅安排腹肌/拉伸/有氧）。
   - 文案原则要求每天 6–8 个动作、每部位 2–3 个动作；减脂目标且用户动作池含 `exetype=="cardio"` 动作时，追加「每个训练日最后 1 个有氧、1 组、20min」提示。
3. 请求体 `P`：
   `{ model: "qwen-turbo", messages: [{role:"system",content:"你是一个有用的健身AI助手。"},{role:"user",content:prompt}], max_tokens: 8000, temperature: 0, enable_thinking: false }`。
4. 鉴权与直连：`POST_Train("/ai/api_key/v2", {})` 返回 `{ apiKey, endpoint, remaining, used, limit, ... }`；客户端执行原生 `fetch(k, { method:"POST", headers:{ Authorization:"Bearer "+w, "Content-Type":"application/json" }, body: JSON.stringify(P) })`。
   - 即：训记后端只做配额/发放调用凭证与 endpoint，**计划 JSON 不在训记业务接口中生成返回**；大模型请求由客户端直接发往模型服务 `endpoint`。

### 3.3 客户端后处理：确定性覆盖 LLM 细节

【代码实证】模块 6640 解析响应与模块 6652 `convertAIPlanToTemplate` / `addWarmupMovesToPlan`：

1. 剥离 ````json` 代码围栏 → `JSON.parse(h.choices[0].message.content)`。未做 JSON Schema 严格校验（结构异常会进 catch 弹「训练计划生成失败」）。
2. 还原动作 ID：`parseInt` 后优先查 `idMapping[n]`，查 `keyToItem` 得名称。
3. **忽略模型/文案中的组次差异，统一按动作类型硬编码赋值**：Compound → `sets=4, reps="8", restTime=120`；Isolation → `3, "12", 60`；缺 Biomechanics 数据 → `3, 12, 60`。
4. 本地追加热身（`addWarmupMovesToPlan`）：每个非空训练日根据首动作 `MuscleData` 映射候选肌群（如 Quadriceps 同时映射 `quads, glutes`），给候选热身动作打分（目标肌群出现在热身动作 `primary` 记 +3、`secondary` 记 +1），取 `score >= max(1, 0.6*最高分)` 的高分池洗牌抽取；首动作涉及股四/臀/腘绳时选 3 个，否则选 2 个。名义对象写 `sets:2, reps:"15", restTime:30`，但随后 `convertAIPlanToTemplate` **重新按 Biomechanics 类型生成 sets 与 restTime**（热身也会被写成 4×8/120s 或 3×12/60s，属实现缺陷）。
5. 有氧处理：若动作 `exetype` 为 `cardio` 或 `record`，保存时生成 1 组 `{ clock_times:1200, done:false, setType:"" }`，并把 `restTime` 置为 0（模块 6652）。
6. 推荐重量 `smartReplaceWeight`（模块 5327，纯本地 SQLite 历史查询 + 规则表，非模型推理），按 5 级优先级降级，返回 `{ weight, unit, source, confidence, tier }`：
   - tier 1：该动作最近历史非热身完成组中的最大重量 `q`，取 `Math.round(0.98*q)` 后按器械靠拢；自重动作直接返回 `weight:0`。
   - tier 2：存在同 `strength_ratio.baseline_used` 的基准动作历史重量 `Z`，按 `Z * strength_ratio.value * 0.98` 推算。
   - tier 3：若被替换旧动作或同部位前 5 个动作有历史重量 `ae`，用「器械转换系数矩阵 `b[E][C]`（如杠铃→哑铃 0.45、哑铃→杠铃 2.2 等）× 折扣 `re`（历史 0.98 / 同部位参考 0.95 或 `f[C]`）」换算。
   - tier 4：同 `pattern`（Push/Pull/Squat/Hinge/Core 等）前 10 个动作历史平均重量 × `0.85`。
   - tier 5：保守起始默认值 `{barbell:20, dumbell:5, machine:15, hammer:15, smithmachine:20, cable:10, kettlebell:8, other:10}` kg。
   - 重量靠拢函数 `h`（5327）：哑铃/壶铃走可用哑铃重量表，杠铃/史密斯走可用杠铃配置表，其余重量 ≤20 四舍五入到 1，≤50 步进 2.5，≤100 步进 5，>100 步进 10。
7. 保存落库（6640 `handleSavePlan`）：
   - 派发 `updateFolder` 创建名称前缀为 🤖 的文件夹；
   - 逐训练日派发 `createTemplate` 创建普通动作模板（`movement` 数组，`rules:{}`）；
   - 组装 7 个 `DayItem`（训练日 `templates:[{id}]`、休息日空数组），调 `POST_GZIP("/personalworkout/create/v3", { workouts, workoutname, females: MakeFemaleBlank() })`，然后 `fetchPersonalWorkouts` 刷新。

**定性结论**：`PersonalWorkouts` Tab 文案把「普通个人周期计划」和「AI 生成入口」放在同一标签下；其中 AI 向导 = **本地伤痛/预设池 + 远端 `qwen-turbo` 排动作 + 本地确定性组次/热身/重量补全 + 服务端个人计划持久化**。生成耗时以秒计（6640 专门记录 `计划生成耗时` 秒数），与 Max 要求的本地 <50ms 完全不在一个量级。

### 3.4 容易混淆的另一处 AI 代码（不属于本链路）

【代码实证】模块 5481 `planSingleMoveLoad`（依赖它的模块 5455 属训练编辑器 AI Agent 工具执行层，5478/5479/5480 提供编辑器上下文与字段批量修改）支持用 `mode/profile/strategy` 字符串匹配 `deload|减载`、`lighter|easy`、`heavier|hard`、`strength`、`hypertrophy`、`double_progression` 等关键词后改当前编辑器内动作的组数/次数/重量（如 `deload` 重量×0.88、`sets` 在 min/max 范围内 ±1）。它是**单次训练进行中的指令修改工具**，不在 `PersonalWorkouts` 创建链路（6640 未引用 5481）中。

---
## 4. ③ 根据历史表现自动安排下一次训练的本地逻辑与阈值

### 4.1 先排除伪命题：`PeriodicAutomaticScheduling` 是饮食碳循环

【代码实证】模块 6555 邻近代码为 `/updateCarbCycleFator {pro,carb,fat,highFator,midFator,lowFator}`、`CarbUserGuide`、`carbCycleSchedule.open()`；「开启自动安排」按钮旁就是碳循环使用指南按钮，`onCheck` 实际执行 `guideModal.open()`。因此不能把这个语言键当成训练计划自适应证据。训练侧真实的「自动安排」由以下两类机制承担：**日程顺延/循环重置**与**动作负荷递进/减载**。

### 4.2 日程顺延与自动进入下一循环（本地规则）

【代码实证】

1. **个人计划 `autoExtend`**（模块 6720 `updatePersonalWorkoutTrainingSchedule` / `setFuturePersonalWorkoutUndone`，在 6719 `fetchPersonalWorkouts` / `updateLocalWorkouts` 时执行，修改结果批量 POST `/personalworkout/batch_update_v3`）：
   - 先把未来日期但误标 `trained:true` 的项重置为 `trained:false`；`removeWrongPersonalWorkoutPlans` 清理无效项。
   - 若所有正常训练项已 `trained` 且休息日不早于今天（或已全部过去）：把整轮日程从今天起重新排布、清空 `trained`（自动进入下一循环）。
   - 若 `autoExtend === false` 且最后日期已早于今天，或部分项过期：整轮从今天重排。
   - 若 `autoExtend === true`：找到第一个「未 trained 且有模板」的训练日索引 `O`，若其 `executeDate` 早于今天，差值 `x = today.diff(date, 'day')`，把索引 `>= O` 的所有未训练项 `executeDate` 顺延 `x` 天。
2. **PlatformPlan 自动延期**（模块 5745 `autoExtendPlatformPlanSeq`，开关存 AsyncStorage `platform_plan_auto_delay_<planid>`，设置页 6458 文案「过期未完成的训练会排到今天，后续安排一起后移」）：
   - 查询本地 SQLite 判断某日训练是否已完成（`queryLocalTrainsWidthDateAndTemplateid`）；取第一个早于今天且未完成的训练项索引 `D`。
   - **保护条件**：若 `D` 之后已有更晚的训练日被完成，则不整体顺延（返回 `skippedReason:"later-trained-day"`），避免打乱用户跳练/补练顺序。
   - 否则把 `index >= D` 的日程整体后移 `today - datestr` 天；受 `IsUnlockWorkout` 锁定模板仍会清空 `movement`（`applyPlatformPlanLocks`）。
   - UniversalPlan 另有同思路纯函数 `autoExtendUniversalPlanSeq`（模块 5279，跳过 `dayType=="rest"` 与 `"rest-by-user"`，找第一个未训练非休息日顺延，支持 `rest-by-user` 用户手动休息日）。

### 4.3 个人模板「双重递增」（PersonalWorkouts / 模板库，模块 5612、5734、5609）

【代码实证】触发时机是在计划页点击开始训练时（5734 `onStartTemp`），且全局开关 AsyncStorage `use_rules_switch_templates` 必须为 `"true"`（模块 5609 `getTemplateUseRules`，默认 `false`）。流程取 `queryLastLocalTrainsWithTemplateid(template.id)` 最近一次模板训练记录，对 `template.rules[move.key]` 逐动作计算，并在开始弹窗展示变更预览（`calculateProgressionDetail`）：

- 门槛：上次记录的非热身组存在，且**所有非热身组 `done === true`**，否则不改动。
- 若上次所有非热身组 `reps >= targetReps`（缺省 targetReps 计算为 `s.targetReps||15`）：**加重量并降回次数**——新重量 = `旧重量 + weightIncrement`（辅助类动作名称含「辅助」或 `Assisted` 时改为 `旧重量 - weightIncrement`，下限 0），新次数 = `resetReps || startReps || 12`。
- 若未达到 `targetReps`：保持重量不变，逐组次数增加 `repsIncrement`（基于上次各组实际 reps），单次不超过 `targetReps`（`min(reps+repsIncrement, targetReps)`）。注意模块 5612 条件判断 `z=(M+F)>O` 用严格大于导致恰好等于 O 时走未封顶分支，但最终值仍等于 O，效果等价封顶。
- 编辑器展示/预览默认值（5596）：`startReps` 取当前组次数或 8，`targetReps` 默认 12，`repsIncrement` 默认 1，`weightIncrement` 默认 2.5，`resetReps` 默认 `startReps`（与 5612 执行器内部部分 fallback 12 的写法存在默认值不一致）。

### 4.4 UniversalPlan 下周期 `increment` 加重与 `deload` 减载（模块 5065）

【代码实证】生成下周期训练由用户在界面点击「生成下个周期」或「以过往记录生成」触发（5065、6439 周期结束按钮），调用 `genNextCircleWorkout` → `changeByNewRules`（计划 `newRules:true`，全 bundle 内置 167 套中 7 套）或旧版 `changeByRules`：

- 先按模板 ID 查最近一次可复用训练（`queryLastReusableUniversalPlanTrain`：最近一条 `movement.length>0` 的记录，模块 5278；`onlyWhenTrained` 可选要求已训练）。
- **新规则 `changeByNewRules`** 逐动作读 `rules.increment`：
  - 参数：`has`(启用)、`overReps`(目标次数 `i`)、`overSets`(要求达标的正式组数 `u`，字段名虽叫 overSets 实际是每组次数达标的最少组数)、`weight`(每次加重 `c`)、`standardWeight`(基准重量 `f`)。
  - 达标判定：查找最近 **1 次**（代码硬编码 `e=1`）包含该动作的历史，过滤不早于 `incrementDate` 的记录；每组非热身、`done` 且 `reps>=overReps`，非助力动作还要求 `weight>=standardWeight`（助力动作 `exetype=="help"` 则判 `standardWeight>=weight`，即辅助越少越好）；达标组数 `>=overSets` 记 1 次成功。
  - 全部满足且启用时：助力动作重量 `-c`，普通动作重量 `+c`；哑铃类若结果不在可用哑铃重量表内，取 `filter(>=新重量)` 的第一个值（**代码有 `d.sort(function(e,t){return e>t})` 排序比较器写错的瑕疵**，正确比较器应返回数值差）。随后把正式组次数重置为 `overReps`、写入新重量与 `incrementDate=目标日期` 防重复加点。
  - 未全部满足但 `increment.has` 开启时：正式组次数重置为 `overReps`、重量重置回 `standardWeight`。
- **旧规则 `changeByRules`** 差异：
  - `increment` 的连续达标窗口次数由 `increment.frequency` 指定（而非固定 1 次），要求最近 `frequency` 次相关训练全部达标且 `h>=frequency`；未达标时不把重量拉回 `standardWeight`（旧数据本无该字段），只把次数设为 `overReps`。
  - **性能触发的自动减载 `rules.deload`**：读取 `deload.frequency`（窗口次数）、`deload.percent`（内置数据恒为 0.9）、`deload.incrementReps`（内置恒为 8）、`deload.has`。统计最近 `frequency` 次出现该动作的记录中，**只要单次里有任意一个非热身完成组 `reps < overReps` 就把该次记为失败**；若失败次数 `p >= frequency` 且等于收集到的窗口长度（全部失败），则把非热身组重量乘以 `percent`（0.9，即减重 10%）并靠拢可用哑铃/杠铃片重量，次数设为 `incrementReps`（8）。否则若启用 deload，仅把次数恢复为 `overReps`。
  - 执行顺序：先跑 increment，再跑 deload；因此若某动作刚触发 deload，其结果基于 increment 后的重量再乘 0.9。

### 4.5 PlatformPlan 基于主观「简单/正常/困难」反馈的调节（模块 6731、4289、4221）

【代码实证】

- 用户在动作卡片上点选 `difficulty`：`"easy"`（简单）、`"normal"`（正常）、`"hard"`（困难），组件 4289 三个按钮写入 `moveData.difficulty`（模块 4221 `onChangeDifficulty` 同步到训练状态，手表指令 `set-difficulty` 也可写入，模块 4220）。这不是 6–10 数值 RPE，而是三档枚举。
- 每动作规则存 SQLite `platformplan_rules`：`{ overSets, overReps, easy, normal, hard }`（模块 6731）。缺省初始化（当该动作无自定义规则时）：`overReps = 首个正式组 reps`、`overSets = 正式组数`、`normal = 0`、`easy = 2.5`、`hard = -2.5`。计划模板也可自带 `rules.increment.overSets/overReps` 与 `hard/easy/normal`（6731 `M`），用户可通过 `updatePlatformRules` 自定义（6731、4289）。
- 触发时机：点击「直接生成新周期 / 生成下个周期」调用 Redux effect `genNextCircle`（模块 6439/6458 → 6731），按模板取过往训练记录后执行内部函数 `I`：
  - 按 `c.difficulty` 分支把对应规则增量 `normal / easy / hard` **加到该动作每个非热身组的当前重量上**（包括 `left_weight`），并把组内 `reps` 改为 `f.overReps`；
  - 随后过滤掉所有 `setType=="热"` 的热身组，取最后一个正式组作为样本，复制成 `parseInt(f.overSets)` 组；
  - 日期重排：`currentDay:true` 时按原相对偏移从今天起重排，否则整体平移到上个周期末尾之后；`dayType=="trained"` 重置为 `"train"`，清空旧 `movement` 受锁定模板；不删除历史训练记录（6458 文案明确）。

### 4.6 个人计划「自动减载」runtime overlay（模块 5249、6588、6719）

【代码实证】这是与个人模板双重递增并行的第二套机制，只看「完成了几个周期」，不看重量表现或 RPE：

- `deloadConfig` 归一化默认值：
  `{ enabled:false, triggerType:"fixed_interval", cycleInterval:4, durationType:"one_cycle", intensityScale:0.6, effectiveStartDate:"" }`
  - `cycleInterval`：正整数，默认 4；`durationType`：`one_cycle` 或 `two_cycles`（持续 1 或 2 个周期）；`intensityScale` 被夹在 `[0.4, 1.0]`；`effectiveStartDate` 为 `YYYY-MM-DD`，之前完成的周期不计入触发计数。
- `deloadState`：`{ normalCycleCompletedCount, activeRemainingCycles }`（默认均 0）。
- 触发推进（`advancePersonalWorkoutDeloadState`，由 6719 `completeNormalWorkoutAfterFinish` 在该计划所有非休息日 `trained===true` 即 `isNormalPersonalWorkoutCycleCompleted` 为真时调用）：
  - 处于减载期则 `activeRemainingCycles - 1`；否则 `normalCycleCompletedCount + 1`；当计数 `>0` 且 `% cycleInterval === 0` 时进入减载期并设 `activeRemainingCycles = durationType==="two_cycles" ? 2 : 1`。
- 作用方式（`applyPersonalWorkoutDeloadOverlay`，模块 5249 与 5734 `onStartTemp`）：只在生成当次训练实例时临时缩放，**不改原周期模板**。跳过 `setType=="热"` 热身组：有正重量则优先减重 `max(0.5, round_to_0.5(weight*scale))`（0.5kg 步进）；无重量有次数则减次数 `max(1, round(reps*scale))`；计时组时间乘 `scale`（下限 10s），`cardioAcc.time` 也同比例缩减（下限 10s）。训练标题追加「·减载」标识。

### 4.7 局部专项规则：5x5 辅助动作（模块 6072 `genIceWorkoutMove`、4250 `Rules`）

【代码实证】针对非主项辅助动作（非 `isFiveFiveElementalMove`），统计上次该动作所有完成非热身组的平均次数 `avg = sumReps/doneCount` 与最大重量 `b`，对照动作阈值表 `Rules[key] = { minReps, maxReps, maxSets, selfWeight? }`（如多关节辅助 8–12、单关节 12–20）：

- `avg >= maxReps`：保留上次各组重量，把目标次数降到 `minReps`，并写入 `recommandChangeWeight` 字段；UI（模块 4222/6060）显示「上次完成 Xkg…本次推荐提升重量、每组完成 minReps 次」——**只提示推荐，不静默加重**，由用户确认。
- `minReps <= avg < maxReps`：重量保持上次最大值，目标次数变为 `parseInt(avg)+1`。
- `avg < minReps`：目标次数保持模板默认、重量沿用上次记录重量。未打勾完成组被忽略。

### 4.8 小结：RPE 与自动调整的关系

【代码实证】全局检索与上述模块精读均未发现把 `sets[].rpe` 读入递进/减载公式的分支。训记的「反馈」主要是三档主观标签 `easy/normal/hard`（仅 PlatformPlan）或组次数是否达标（UniversalPlan、模板双重递增、辅助 Ice），再叠加按周期计数减载和按日历顺延。

---
## 5. ④ 对韧核健身 Max `AdaptiveEngine` 的启示

基线契约（ADR-0002 与 spec §8.3–8.4）：Rust 仅承接 `AdaptiveEngine`（`generate_plan(request, seed)`、`adjust_next_week(request, last_week, current_plan, seed)`），UniFFI 粗粒度纯函数，Room 是 Kotlin 侧唯一数据库所有者；Kotlin 参考实现先行；Rust 须 <50ms 且比优化后 Kotlin 快 1.5–2x 才启用，否则回退 Kotlin。

### 5.1 值得吸收的参数化规则 → 接口字段建议

以下【合理推断/设计建议】均可用自研代码实现，不需要复制训记代码或文案。

#### A. `AdaptivePlanRequest` 建议补充的粗粒度输入（一次 FFI 传入）

| 建议字段 | 依据（来源性质） | 作用 |
|---|---|---|
| `equipment_step_policy`（可用杠铃片/哑铃档位或 `weight_step_kg`、`rounding_mode`） | 训记 5327/6731 按器械可用重量靠拢（代码实证） | 输出建议负重直接落在用户能装出的档位，避免算出的重量无法执行 |
| `movement_meta_summary` 扩展：`movement_type(Compound/Isolation)`、`movement_pattern`、`primary_muscles/secondary_muscles`、`equipment_kind`、`is_unilateral`、`is_assistable`、`joint_stress_tags` | 训记 5326/5597 按类型/模式/器械/单侧/稳定性参数化（代码实证） | 让初始组次与增量因动作而异，替代一刀切；肌肉标签用结构化 ID 而非名称模糊匹配 |
| `exercise_prescription_ranges`：每个动作/动作类别的 `start_reps, target_reps, reset_reps, min_sets, max_sets, weight_increment_kg, reps_increment` | 训记 5596/5597 双重递增参数与自动推荐（代码实证）；Max 自行定义区间（建议规则） | 支持双进阶（先加次数后加重）与定次加重两种策略可配置 |
| `anchor_strength` / `baseline_weights`（基准动作重量或 5RM/e1RM 摘要 + 动作相对系数表） | 训记 `oneRM(w,5)*percent` 与基准动作比例推算（代码实证） | 新动作或新周期有可解释的初始负重，缺历史时有保守冷启动默认值 |
| `schedule_policy`：`weekly_days`、`preferred_weekdays` 或 `cycle_day_offsets`、`missed_day_policy = ShiftFollowingUntrained \| RestartCycleOnToday \| SkipMissed`、最大顺延天数上限 | 训记 6720/5745 顺延与重置、5745 防后序已完成日冲突（代码实证） | 把「未练自动顺延」做成显式策略枚举，而不是隐式改日期 |
| `deload_policy`：`enabled, interval_cycles, duration_weeks(1..2), weight_scale(建议 0.7 起步，可调范围如 0.5–0.9), rep_scale?` | 训记 5249 周期计数减载 overlay（代码实证，其默认 0.6、区间 0.4–1.0） | 计划内置减载周，且只在输出草稿上作用、不改基准模板（函数纯性天然满足） |
| `injury_avoidance_tags` / `excluded_joint_stress` | 训记 6654 用 `joint_stress` 标签排除动作（代码实证） | 冷启动过滤禁忌动作；UI 需明确为一般健身风险提示而非医疗诊断 |
| `warmup_policy`：是否生成热身组、热身递增比例（可参考 40%/65%/80% 思路但自研简化） | 训记 5237 热身金字塔（代码实证） | 把正式组与热身组明确区分（`SetType.Warmup`），后续调整只作用于正式组 |

#### B. `WeekCompletionSummary` 建议补充的细粒度摘要

训记反复证明「整体完成率」太粗——它的有效规则几乎都看**动作/组级达标**。建议 `WeekCompletionSummary` 在保留整体 `completion_rate` 的同时包含（一次传入，避免逐动作跨 FFI）：

- `per_exercise: List<ExerciseWeekStat>`：`exercise_id, planned_sets, done_sets, all_formal_sets_done, avg_achieved_reps, min_achieved_reps, last_session_sets:[{reps, weight_kg, rpe?}], target_reps_hit_all`；
- 主观强度聚合：`mean_rpe` 之外增加 `high_rpe_set_ratio`（如 RPE≥9 的正式组占比）、`session_rpe_delta` 或用户三档反馈 `effort_feedback = Easy | Normal | Hard`（兼容轻量交互，对应训记 `difficulty`）；
- `missed_planned_sessions: u32`、`completed_planned_sessions: u32`、`completed_cycles: u32`（支撑周期减载计数与顺延策略）、`skipped_dates`（区分主动休息与用户漏练）。

#### C. `AdaptivePlan` 输出结构建议

- 分周分日：`WeekPlan { week_index, is_deload, deload_reason, days: DayPlan[] }`；`DayPlan { day_index, weekday_hint / date_offset_days, session_label, is_rest, exercises: PlannedExercise[] }`；
- `PlannedExercise`：`exercise_id, target_rpe, rest_seconds, warmup_sets:[SetSpec], working_sets:[SetSpec]`（`SetSpec { reps, weight_kg, unit, set_type }`），把热身与正式组分开，避免训记后处理把热身改成 4×8 的问题；
- `progression_state`（每个动作的可序列化快照，供下次纯函数输入/持久化到 Room）：`{ current_target_reps, next_weight_kg, consecutive_success_count, consecutive_fail_count, last_adjusted_week_index }`——替代训记藏在组对象上的 `incrementDate` 副作用字段；
- `adjustment_notes: List<AdjustmentReason>`（结构化规则码 + 数值前后对比，如 `exercise_id, rule_code, old_weight, new_weight, old_sets, new_sets`），供 Compose 生成「为什么这样调」的用户可读解释，规则透明且可测试。

### 5.2 `adjust_next_week` 规则吸收与组合（Max 差异化规则，【合理推断/建议】）

训记最有价值的确定性骨架是：**达标组全满足才加重 + 未达标先加次数（双进阶）+ 连续不达标触发降重减载 + 周期疲劳减载**。Max 应在此基础上叠加自身规格承诺的 **RPE/主观强度**维度（这是训记没有做的）：

1. **双门控成功判定**：某动作上周所有应完成的正式组完成，且实际次数 ≥ 目标次数（或落入目标区间上限），再检查主观强度门控（如平均 RPE 未超过用户目标上限 / 高 RPE 组占比低）才允许加重 `weight_increment_kg`；加重后次数回落到 `reset_reps`。
2. **未达目标但未崩盘的过渡档**：若完成率处于中间区间或仅部分组差 1–2 次，且 RPE 不高，则保持重量、次数 `+reps_increment`（封顶 `target_reps`）——吸收 5612 的温和推进，而非「不加重就降回起点」。
3. **连续失败与过量疲劳降载**：参考 UniversalPlan 旧规则 `frequency` 连续窗口（5065）和 0.9 减幅（建议做成参数而非硬编码）：
   - 单周重度失误（如完成率 < 下限或主观强度极高）：下周目标负重按比例下调（如 5%–10%，按器械步进取整）或减少 1 组（不低于 `min_sets`）；
   - 连续 N 周（建议可配 N=2）不达标：触发更明确降重/降容量并给出 `adjustment_notes`。
4. **周期减载与表现减载统一建模**：同时支持「固定周期触发的预防性减载」（5249 思路）与「连续疲劳/高 RPE 触发的表现性减载」；输出周标记 `is_deload`，作用规则优先级明确（例如固定周期减载优先于加重规则，避免像训记旧代码那样先加后减相互抵消）。
5. **RPE 调整容量与重量联动**：RPE 持续偏低且次数达标 → 优先加重量、保持组数；RPE 偏高但完成率尚可 → 优先减 1 组或小幅降重（容量与强度分开调）；RPE 与完成率同时恶化 → 降重并减组/进入减载周。
6. **日程顺延有界且可解释**：吸收 6720/5745 的「顺延未练日、不顺延已完成日、若后续日已练则不整体重排」，但设置最大顺延窗口，防止积压训练无限滚动；Rust 只输出新的日程/周计划草稿，落库与重排持久化由 Kotlin/Room 执行。

### 5.3 不应照搬的设计与工程教训

【合理推断/批判性评估，事实依据见前文】

1. **不要把 LLM 直连架构搬进 Max**：
   - 训记模式依赖网络、`/ai/api_key/v2` 发凭证、第三方模型配额与秒级延迟，失败率高且输出不可完全预测（6640 需要 try/catch 弹「生成失败」）；
   - `temperature:0` 也不保证严格确定性和约束遵守；客户端拿到 `moves` 后大量硬编码覆盖，使「AI 调组次/容量」名不副实；
   - Max 用本地确定性规则引擎即可 <50ms、离线可用、同 `seed` 输出一致，并在 Kotlin/Rust 双实现间做确定性等价测试（spec §11.3）。
2. **不宣传虚假生成式 AI（合规红线）**：
   - 产品文案统一用「自适应计划」「自适应训练引擎」「根据目标、器械与上周完成情况调整的规则驱动计划」；
   - 遵守 `GLOSSARY.md:21` `_Avoid_: 聊天式 AI 计划`，不使用「接入大模型」「AI 私教深度学习你的每一次训练」等与实际确定性算法不符的表述；Max 的付费价值锚定在离线即时生成、周度自适应调容量/重量、周期化约束与可解释调训理由。
3. **不照搬被硬编码覆盖或自相矛盾的参数逻辑**：
   - 训记 Prompt 要求按经验/目标调组次、腿部库存不足时加到 5–6 组，结果客户端一律覆盖成 4×8 或 3×12（6640），经验与时长几乎不影响最终组数；Max 应让经验、单次时长预算真正约束每次动作数和总组数。
   - 热身组名义 2×15 却被二次转换覆盖（6652）；Max 在数据结构上把 `warmup_sets` 与 `working_sets` 分离。
   - 双重递增模块 5612 默认 `targetReps=15` 与编辑器预览默认 12 不一致；Max 的 Kotlin/Rust 默认值必须收敛到单一常量表。
4. **不照搬脆弱的启发式实现细节**：
   - 用动作中文名包含「辅助」「俯卧撑/引体」判断是否自重/助力（5612、5597）易误判；Max 用结构化 `equipment_kind / is_bodyweight / is_assisted`。
   - `d.sort((a,b)=>a>b)` 布尔比较器不能正确排序哑铃重量（5065）；Max 用数值比较 `(a-b)` 并明确「向上取整到可用档位」还是「就近取整」。
   - 全部组 `done` 且全组达标才推进对新手偏苛刻（漏打一次勾就卡住）；Max 可把「完成率 + RPE + 中位/最低完成次数」组合使用，并对漏记组提供容错。
5. **不把会员权益锁定或云端同步塞进 Rust 纯函数**：
   - 训记在 `RawTemplateToWorkout` / `genNextCircle` 内嵌 `IsUnlockWorkout` 清空动作（6731）属于历史实现耦合；韧核健身按自身 ADR/规格在 Kotlin 权益层处理（付费墙只在动作开始前触发、跟练中不弹窗），Rust 只接收已授权可用的动作库摘要。
   - Rust 不直接读 SQLite（Room 单一所有者），所有历史摘要通过 `WeekCompletionSummary` 传入；输出草稿由 Kotlin 落 Room。
6. **严格遵守性能与回退验收**：
   - 纯函数内部禁止网络与随机源隐式依赖，仅使用传入 `seed`；对固定 seed 做 Kotlin vs Rust 输出一致性断言（动作数/总组数约束及相同输入下的确定性）；
   - UniFFI 粗粒度一次性传入/返回 `Vec` 结构，避免逐动作调用；预分配容器、避免大字符串拷贝以控制 JNA 序列化开销；
   - 微基准用固定 seed、A/B 交替防热节流，验证单次 <50ms 且比优化后 Kotlin 快 1.5–2x；不达标默认启用 Kotlin 实现且保持 `AdaptiveEngine` 对外接口不变；release 库首帧后懒加载。

---
## 6. 关键证据索引（便于复核）

| 模块 ID | 角色 / 关键摘录定位 |
|---|---|
| 430 / 429 / 431 | 语言包：`PersonalPlan:"个人模版"`、`PersonalWorkouts:"个人计划(AI)"`、`PeriodicAutomaticScheduling:"开启自动安排"`、`trainingPlanDev:"训练计划（开发）"` |
| 2542 / 5692 | 三 Tab 容器与三个 child 装配：`renderOfficial`(5624)、`renderTemplates`(5494)、`at.default`(5802) |
| 5624 | 官方目录分类键（`buildmuscle`、`buildmuscle_girl`、`fatlose`、`bodyparts`、`powerlifting`、`fatlose_old`）及静态卡片、`UniversalPlan`/`PlatformPlan` 路由 |
| 6640 | `WorkoutPlanAI`：`generatePlan`（`/ai/daily_limit/v2`、`/ai/api_key/v2`、直连 `fetch(endpoint)`、`qwen-turbo`、`temperature:0`、Compound 4×8/120 与 Isolation 3×12/60 覆盖）、`handleSavePlan`（`smartReplaceWeight`、`createTemplate`、`/personalworkout/create/v3`） |
| 6655 / 6656 | `promptMaker`：按天数固定分化提示、动作短 ID 列表与 `idMapping`、输出 JSON 仅 `moves` 数组（`generateJsonExample`） |
| 6652 / 6657 | `generatePlanData`、`convertAIPlanToTemplate`（按 `type` 生成 sets，cardio `clock_times:1200`）、`addWarmupMovesToPlan`（肌群得分 + `0.6` 阈值随机选）；6657 `getRestTimeRule` 定义了但未在 `promptMaker` 中被调用 |
| 6654 / 6643 / 5326 | 伤痛 `joint_stress` 过滤与智能预设；场景/预设/目标/经验常量；804 项 Biomechanics 元数据（Compound 340 / Isolation 464） |
| 5327 | `smartReplaceWeight` 五级重量推荐、`0.98` 折扣、器械转换矩阵、pattern 均值 `0.85`、tier 5 器械起始重量表 |
| 5481 / 5455 | 训练编辑器 AI Agent 的 `planSingleMoveLoad` 指令调负荷工具（非个人计划生成链路） |
| 5069 / 5070… | 167 个内置 UniversalPlan JSON 的聚合索引与各计划纯数据模块 |
| 6731 | PlatformPlan model：`getPlatformPlan`（`/compare_plan`）、`RawTemplateToWorkout`（`weeknumber`/`block`/`needDeload`/初始重量 `oneRM*percent`）、`I` 难度调节函数、`genNextCircle`、`updatePlatformRules`、默认递增规则 `easy:2.5, normal:0, hard:-2.5` |
| 6454 / 6439 / 6458 / 5745 | 官方计划初始设置与 `needDeload`、周期结束「生成下个周期」、设置页「直接生成新周期」与自动延期开关、PlatformPlan 顺延算法与备份字段 |
| 5065 / 5278 / 5279 | UniversalPlan `genWorkout`（CDN `/universalplan/`、`oneRM*percent`、热身组与 `restTime` 默认值）、`genNextCircleWorkout`、`changeByNewRules`（连续窗口硬编码 1、含 `standardWeight` 门控）、旧 `changeByRules`（`frequency` 加重 + `deload` 连续失败×`percent`）、可复用记录与顺延 |
| 5237 / 4106 | `genWarnupSet`（40/65/80% 热身组规则）、杠铃片靠拢 `useCorrectBarbellFindCloseNum`、`oneRM(w,r)=w*(1+0.0333r)` |
| 6588 / 6719 / 6720 / 6720 引用的 5735 | 个人计划编辑器字段与 30 天上限、`/personalworkout/{create,update}/v3`、自动减载状态推进与回滚、`updatePersonalWorkoutTrainingSchedule` 顺延/重排 |
| 5249 | 个人计划 `deloadConfig/deloadState` 默认值、`cycleInterval` 取模触发、`applyPersonalWorkoutDeloadOverlay`（weight/reps/time 缩放、跳过热身） |
| 5612 / 5596 / 5597 / 5598 / 5609 | 模板双重递增执行器（`applyProgressionRules`/`calculateProgressionDetail`）、编辑器默认值、按 Biomechanics 自动推荐双重递增参数、递增开关默认 false |
| 5734 / 5494 | 个人计划启动时应用 `template.rules`（`queryLastLocalTrainsWithTemplateid`）与减载 overlay；模板列表组件 |
| 4221 / 4289 / 4220 / 6731(`I`) / 4291 | 组内 `rpe` 记录（不参与自动调整）、三档 `difficulty`（easy/normal/hard）录入、手表 `set-difficulty`、难度到重量的映射 |
| 6072 / 4250 | 5x5 辅助动作（Ice）按平均次数与 `Rules.minReps/maxReps` 递增进次数或给 `recommandChangeWeight` 提示 |
| 6555 | `PeriodicAutomaticScheduling` 实际属于碳循环模块 |
## 7. 本机原始资料与中间产物（不上传 Git）

- APK（只读）：`/Users/jwj/Downloads/训记.apk`
- 切分模块：`/Users/jwj/dev/Work Buddy/逆向大法/work/xunji/modules/<moduleId>.js`
- 索引与语言包：`work/xunji/module_index.json`、`work/xunji/zh-CN.json`
- ASC 工具：`releases/rust_ASC/rust_ASC-macos-aarch64`（本次用 `liststring`、`listclass --prefix com.trainnote.rn`、`findrefs string`）
- 本研究中间产物（格式化片段、方法抽取、ASC 类名/字符串清单，均在本机）：`/Users/jwj/dev/Work Buddy/逆向大法/work/xunji/plan-engine-rules/`
