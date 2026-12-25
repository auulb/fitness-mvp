# 训记净室逆向增量：领域模型、Room 存储、同步与自适应引擎输入契约设计草案（地图 #22 / 决策票 #31）

> 状态：已由用户在 Wayfinder 票据 #31 拍板确认（2026-12-25）。
> 本文件为独立增量设计草案，基于 `integration/mvp`（`a00cda6`）切出，未改动主工作区未提交文件；`GLOSSARY.md` 新增 4 个术语也在本分支提交。
> 约束红线：Kotlin + Compose + Hilt + Room；Room 为唯一本地数据库所有者；Rust 只承接 `AdaptiveEngine` 粗粒度纯函数（ADR-0002）；净室自研，不照搬训记表结构缺陷。

## 1. 术语边界（已写入本分支 GLOSSARY.md）

| 术语 | 英文 | 核心边界 |
|---|---|---|
| 训练记录 | WorkoutRecord | 一次训练的事实数据（进行中/已完成），区别于「训练计划」和动作「打卡」 |
| 训练模板 | Workout Template | 单次训练动作与组次的快照，可一键发起跟练；区别于多周期 `Training Plan`（16 套官方预制计划） |
| 组类型 | Set Type | `WARM_UP` / `WORKING` / `DROP_SET` 三值；力竭用 RPE 表达 |
| 身体指标 | Body Metric | 指标类型 + 数值 + 可选左右侧，按日期记录 |

## 2. 生命周期与软删除状态机（根治训记 `start=0` 空行与延迟软删）

- `WorkoutStatus` 仅两态：`IN_PROGRESS`（进行中）、`COMPLETED`（已完成）。
- **唯一进行中约束**：Room 部分唯一索引 `CREATE UNIQUE INDEX idx_workout_single_active ON workout_records(status) WHERE status = 'IN_PROGRESS' AND deletedAt IS NULL`，保证全库未删除的进行中训练至多一条；切后台、最小化、杀进程恢复全部续在同一条记录上。
- 退出三选一（严格对齐 spec 4.2 弹窗）：
  - 「保存进度稍后继续」→ 维持 `IN_PROGRESS`，`endedAt` 为空；
  - 「放弃本次」→ 同事务写 `deletedAt` 并丢弃计时锚点状态，进入回收站（不留半截未删脏行）；
  - 已完成的训练被删除 → 写 `deletedAt` 墓碑进回收站。
- 回收站：本地默认保留 **30 天**（后台惰性清理过期墓碑），支持手动「恢复」「彻底删除」「清空回收站」。本地与云端共用同一 `deletedAt` 墓碑语义。
- 统计、PR、Max 自适应引擎输入统一过滤：`status = 'COMPLETED' AND deletedAt IS NULL`。
- 三层备注各自独立字段：`workout_sets.setComment`（组备注）、`workout_exercises.movementNote`（本次动作备注）、`workout_records.sessionNote`（训练心得）；不存误差大的卡路里估算列。

## 3. Room 表结构与索引（实绩关系化，统计纯 SQL）

### `workout_records`
- 字段：`id` (PK auto)、`clientUuid` (String, 全局唯一幂等键)、`status`、`startedAt` (epoch ms)、`endedAt` (epoch ms?)、`sessionNote` (String?)、`sourcePlanId` (String? 关联预制计划或自适应计划)、`sourceTemplateId` (String?)、`serverSeq` (Long? 服务端同步序号)、`deletedAt` (Long?)、`updatedAt` (Long，设备本地修改时间仅作参考)。
- 索引：`clientUuid` UNIQUE；部分唯一索引 `status WHERE status='IN_PROGRESS' AND deletedAt IS NULL`；普通复合索引 `(status, deletedAt, startedAt)`。

### `workout_exercises`（一次训练内的动作实例）
- 字段：`id` (PK)、`workoutId` (FK → `workout_records.id` ON DELETE CASCADE，建索引)、`exerciseId` (String，关联 80 动作库)、`orderIndex` (Int)、`movementNote` (String?)、`supersetGroupId` (String? 平铺超级组关联，替代训记二维数组)、`loadMode` (`EXTERNAL_WEIGHT` 外加负重 / `BODYWEIGHT` 纯自重 / `BODYWEIGHT_PLUS` 自重附重 / `ASSISTED` 辅助减重)。
- 索引：`(exerciseId, workoutId)` 支撑同动作历史毫秒级查询。

### `workout_sets`（组与递减子段统一平铺）
- 字段：`id` (PK)、`workoutExerciseId` (FK → `workout_exercises.id` ON DELETE CASCADE，建索引)、`setIndex` (Int)、`setType` (`WARM_UP` / `WORKING` / `DROP_SET`)、`parentSetId` (Long?，递减子段指向所属递减主组，主组与独立组为 null)、`weightKg` (Double)、`reps` (Int)、`rpe` (Float? 6.0–10.0 步长 0.5)、`restSeconds` (Int)、`done` (Boolean)、`setComment` (String?)、`userEditedWeight` (Boolean)、`userEditedReps` (Boolean，区分预填值与用户实测修改，供引擎判读)。
- 递减组不用 JSON 数组：主段一行 `DROP_SET` + 子段多行 `parentSetId = 主段 id`（或 `DROP_SET` 子行），容量聚合直接 `SUM(weightKg * reps)`。
- 索引：`(workoutExerciseId, setIndex)`。

### `workout_templates`（训练模板）
- 字段：`id` (PK)、`clientUuid` UNIQUE、`name`、`note`、`rulesJson`（可选递增规则参数）、`snapshotJson`（模板内动作与组次快照——体量小且不做跨表统计，可用受控 JSON 列存 `exerciseId/orderIndex/loadMode/targetSets[setType,reps,weightKg,restSeconds]`）、`lockedByTier` (Boolean 非持久化派生：Free 超额时 UI 只读标记)、`createdAt`、`updatedAt`、`deletedAt`、`serverSeq`。
- 双轨原则：16 套官方预制 `Training Plan` 为只读内置种子，按内容版本号增量 upsert；用户「训练模板」独立建表、可增删改。
- 模板应用与修改边界：套用模板一键发起新 `WorkoutRecord`；编辑模板**默认不改写已有训练记录**，提供显式「应用到未来未开始训练」二次确认操作。模板分享导入为**独立快照副本**（不复用活引用码），导入即脱离原作者改动。

### `body_metrics`（身体指标）
- 字段：`id` (PK)、`clientUuid` UNIQUE、`date` (LocalDate 字符串 ISO `yyyy-MM-dd`)、`metricType` 规范枚举（`WEIGHT` / `BODY_FAT` / `NECK` / `SHOULDER` / `CHEST` / `WAIST` / `HIP` / `ARM` / `THIGH` / `CALF`，杜绝 `weist` 拼写错误）、`side` (`NONE` / `LEFT` / `RIGHT`，仅四肢类允许 `LEFT/RIGHT`)、`value` (Double，体重 kg、围度 cm、体脂 %)、`note` (String?)、`deletedAt`、`updatedAt`、`serverSeq`。
- 唯一约束：`(date, metricType, side, deletedAt)` 业务层去重（同日同项同侧重写更新）。

### 重量单位铁律与迁移红线
- 数据库**永远只存 kg（Double）**；kg / lb 切换只改 UI 格式化，绝不改写库内数值。全局唯一换算常量 `KG_PER_LB = 0.45359237`（显示磅 = kg / 0.45359237）。
- 所有 schema 变更写显式 Room `Migration` 并配 `MigrationTestHelper` 测试；**严禁 `fallbackToDestructiveMigration`**，保护预置 80 动作/16 计划与用户数据。

## 4. 统一容量、1RM 与 PR 口径（全 App 唯一纯函数入口）

### 容量（Capacity）
- 唯一口径：仅统计 `done = true` 且 `setType != WARM_UP` 的组；递减主段与所有递减子段按各自 `weightKg * reps` 全额计入。
- `loadMode` 处理：`EXTERNAL_WEIGHT` 与 `BODYWEIGHT_PLUS` 计入 `weightKg`；`BODYWEIGHT`（纯自重）与 `ASSISTED`（辅助自重）**不虚算 kg 容量**，单独统计「完成组数 / 总次数」指标；实时当次容量角标与历史月度图表调用同一函数、同一过滤条件（修正训记实时/全量两套过滤与部分卡片忽略时间筛选的缺陷）。
- 部位容量占比：按动作库主肌群归属聚合真实容量，多肌群协同动作若分摊需明示固定权重规则，不做「二值刺激热力」冒充容量占比。

### 1RM
- 趋势曲线、统计与 PR 判定统一用 **Brzycki 口径**：`reps == 1` 取 `weightKg` 原值（不四舍五入失真）；`2 <= reps <= 15` 取 `weightKg * 36 / (37 - reps)`；`reps > 15` 给出「次数偏高仅供参考」标记但仍可展示；统一保留 1 位小数用于曲线平滑。
- Free 的 RM 计算器小工具内额外提供 8 公式（Epley、Brzycki、Lander、Lombardi、Mayhew、O'Conner、Wathan、NSCA）对比卡片（公式规格与差分验证见票据 #25 分支）。

### PR（个人纪录）
- 双轨：`MaxWorkWeight`（最大工作重量 kg）与 `MaxEstimated1RM`（最高估算 1RM，Brzycki 口径）。
- 硬过滤：只统计 `done=true`、`setType != WARM_UP`、所属训练 `status=COMPLETED AND deletedAt IS NULL` 的正式/递减组（严禁训记把热身组算进 PR 的错误）。
- 可回滚重算：在新增、编辑、删除（含软删/恢复/彻底删除）训练记录的**同一 Room 事务**内重算受影响 `exerciseId` 的 PR 投影表/缓存，确保删除破纪录训练后 PR 正确回落、当天破纪录徽标不残留。

## 5. 云同步冲突语义（Room 为唯一本地真相源）

- 上传：`clientUuid` 幂等 upsert 批量同步（含 `deletedAt` 墓碑与业务字段）；服务端为每条记录/变更分配**数据库单调递增 `serverSeq`**，**绝不拿客户端墙钟时间戳当权威版本号**（防用户改系统时间导致错序覆盖）。
- 拉取：客户端保存 `lastServerSeq` 游标做增量拉取；同一 `clientUuid` 冲突时以服务端已提交的最新 `serverSeq` 为准做 LWW 合并，合并结果原子写回 Room，UI 通过 Room Flow 自动刷新。
- 登录合并：未登录期间本地记录带 `clientUuid` 与墓碑正常落库，首次登录后全量幂等上行再拉取服务端全集合并，不丢本地历史。

## 6. Max `AdaptiveEngine` 输入与规则契约（遵守 ADR-0002）

- 边界：Kotlin 从 Room 查询并**预聚合最近 4–8 周已完成训练的瘦摘要**，一次跨 FFI 传给 `generate_plan` / `adjust_next_week`；Rust 绝不直连数据库。
- 建议新增可选字段（向后兼容 UDL 现有接口）：
  - `EquipmentStepTable`：器械可用重量步进表（如杠铃片最小步进 2.5kg、哑铃 1–2kg、固定器械配重档位表）；
  - 动作级历史摘要 `ExerciseHistorySummary`：`lastWorkingWeightKg`、`recentTargetRepsHitRate`、`recentCompletedSetsRatio`、`avgRpe: Option<f32>`、`consecutiveMissCount`、`targetRepRange: (u32, u32)`；
  - 调整参数：`deloadMissThreshold`（默认 3）、`deloadFactor`（默认 0.9）、`incrementKg`。
- 确定性调整规则（全部纯规则、非生成式 AI）：
  1. 双进阶：区间内次数未达上限前优先加次数，达到目标次数上限且达成率达标后再按步进加重；
  2. 连续未达标减载：连续 `consecutiveMissCount >= deloadMissThreshold`（默认 3）次未达目标下限，建议重量 × `deloadFactor`（默认 0.9）并按器械步进取整、次数回落基准值；
  3. 器械重量步进靠拢：计算后的目标重量就近取整到该器械可用配重档位；
  4. 可解释输出：每次调整附带 `adjustmentNotes: Vec<String>`（如「深蹲连续 3 次未达下限，降重 10% 至 62.5kg」），供 Max 周度调参详情页展示。
- 性能门禁：维持 ADR-0002——Kotlin 参考实现先行，Rust UniFFI 实测 <50ms 且比优化后 Kotlin 快 1.5–2 倍才默认启用 Rust，否则回退 Kotlin 引擎（两者输出需通过同一组黄金测试向量比对）。
