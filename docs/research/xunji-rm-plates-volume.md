# 训记 RM/1RM 多公式、杠铃片计算与训练容量/PR 口径还原

- 票据：`【Research】训记 RM/1RM 多公式、杠铃片计算与训练容量口径还原`（#25），地图 #22。
- 分析对象：训记 Android `com.trainnote.rn` v7.0.336（明文 Metro JS Bundle 切分模块，纯静态只读研究；未 attach Frida、未改动模拟器或 APK）。
- 关键模块索引（下文所有 `moduleId` 均对应 `work/xunji/modules/<id>.js`）：
  - RM 工具：`6551`（页面壳，标题 `rmCalculator`）、`6552`（8 公式表、主预测加权、23 档百分比表、输入门控与提示）；路由注册 `2388`（`OneRmCaculatorPage`），工具入口 `5914`。
  - 语言包：`430`（简中，代码内为 `\uXXXX` 转义，本报告已解码）、`431`（繁中）、`429`（英文）。
  - 杠铃片/哑铃片：`4255`（组菜单「杠铃片设置/哑铃片设置」入口）、`4221`（`caculateBarbell`、`onSetBarWeight`、`onSwitchUnit` 等状态逻辑）、`5034`（配重弹窗 UI 与状态组装）、`5037`（`calculatePlateSetup` 等纯计算）、`5035`（`createSubsets` 子集和 DP、默认片库、`MakeAry`/`removeAllWeightToHalf`、存储键选择）、`5038`（片库管理弹窗，新增规格按对 `[n,n]` 添加）、`5036`（`FiveFiveLocalKey` 存储键常量）；规则页静态配重图 `5053` 与平台计划配重图 `6453`（其器材默认表在 `6731`）。
  - 容量与 1RM 辅助：`4106`（`Calulator`、`CaculateOneMoveVolume`、`CaculateVolume`、`oneRM`）、`4107`/`2545`（`GetMoveInfo` 与 `MovementType` 枚举）、`4221`（实时训练页头部容量显示、组类型标记 `setInfo`/`setDrop`/`delDropset`/`addDropset`）、`4091`（实时/分享卡片容量与 PR 徽标）。
  - PR/极限记录持久化与查询：`4121`（SQLite `prtables` 表、`insertBundlePR`/`insetPR`/`fetchPR`/`removePR`/`removeBundlePR`），触发于各训练保存/更新方法；历史回填 `5247`；删除清理调用 `4221`、`5247`。
  - 其他统计口径（辅助对照）：`6161`（「最大重量与PR」汇总卡）、`5825`（动作历史趋势最大重量/1RM/容量曲线）、`5828`（单次训练历史详情容量/最大重量/1RM 块）、`5263`/`6235`/`6731`（计划预设中基于 `oneRM` 的配重生成）。
- 净室验证方法与结果：
  1. 离线 Node 沙箱加载上述原始 Metro 纯函数模块（`5035`、`5037`、`4106`、`6552` 公式对象、`4121` PR 方法配内存 SQL 桩），全程不接触 App 进程。
  2. 自研纯 Python 净室参考实现与原 JS 做差分测试：**RM 公式/4106 `oneRM` 848 例、杠铃片 421 例、容量 `Calulator`/单动作/整课 915 例（合计 2184 例）+ 60 组跨多天重复保存/平纪录/破纪录/热身/递减/磅单位/超级组混合 PR 场景，全部 0 不一致**。
  3. 同目录附带纯标准库、零依赖的自研验证脚本 [`xunji-rm-plates-volume.verify.py`](./xunji-rm-plates-volume.verify.py)，内含上述关键期望向量的 `unittest` 断言，运行 `python3 docs/research/xunji-rm-plates-volume.verify.py` 可直接复验通过。

---

## 0. 给 #31 领域模型决策的核心结论（先看这里）

1. **RM 计算器不是单一 Epley**：页面主结果是 **NSCA_Baechle 与 8 公式均值按 `0.7 : 0.3` 加权后再乘 `0.99`** 的混合值（NSCA 被计两次，等效权重 `0.7375`），向下以输入重量 `w` 兜底，保留 **2 位小数**。代码对 reps **没有上限/区间硬校验**，只校验 `w` 和 `n` 的 JS 真值（非 `0`、非 `NaN`）；`decimal-pad` 允许小数次数。高次数下 Brzycki（`n=37` 极点）、Lander（`n≈37.9226` 极点）会产生极大值或 `"Infinity"` 并污染混合结果。
2. **不同模块的“1RM”公式并不统一**（务必在领域层显式命名，禁止共用一个模糊 `oneRM()`）：
   - 工具页 8 公式 + 混合预测（`6552`，2 位小数）；
   - 历史/计划辅助 Epley `w*(1+0.0333*n).toFixed(1)`，**`n=1` 也得 `1.0333w`**（`4106.oneRM`、`5825` 局部函数）；
   - PR 表专用 `R`（`4121`）：`parseInt(reps)===1` 时返回原始重量浮点，否则 Epley `.toFixed(1)`，再经 `Math.max` 数值化。
3. **杠铃片分解不是贪心，是“每侧可用片”上的 0/1 多重集子集和 DP**（`5035.createSubsets`）：在总重不超每侧目标 `T` 的前提下最大化可达重量，同重量取**片数最少**方案；允许「次大可达重量」而非向下贪心，但**永不超目标**。`5035` 里的 `removeAllWeightToHalf`（把库存数量折半）是旧图表/旧规则页口径；当前弹窗走 `createUsablePlatesForEquipment`（杠铃除以 `2`、哑铃除以 `4` 向下取整）。
4. **磅/公斤换算在训记内部存在三套参数，净室实现必须分场景显式指定，不可混用**：
   - 容量 `Calulator` / 杠铃弹窗换算 `convertBarWeightToUnit` / PR `MaxWeight` 入库：系数 **`0.4532`**（容量和弹窗不取整）；
   - 动作「切换单位」`onSwitchUnit`（菜单文案键 `toggleUnit`）：组重量/单侧重量/递减重量用 **`0.45` 且 `parseInt` 截断**，杆重用 **`0.4532` 且 `parseInt` 截断**，并优先读缓存值保证来回切换幂等；
   - 「最大重量与PR」汇总卡 `6161` 排序比较用 **`.45`**，但最终输出的 `max` 是原始重量字符串与原始单位。
5. **容量口径**：
   - 只按 `setType === "热"` 排除热身组；**`setType === "递"` 不被排除**；递减子段挂在 `set.dropset[]` 数组里，**父组 `weight×reps` 与每个子段 `weight×reps` 全部相加**。
   - 舍入粒度细：每个递减子段先各自四舍五入到 **1 位小数**，父组基础项也先舍到 **1 位小数**，相加后再舍到 **1 位小数**；单动作总量与整课总容量最后再各舍一次 **1 位小数**（二进制 `double` + `Math.round(10x)/10` + `toFixed(1)`）。外层整课展示主数字时再用 `.toFixed(0)` 取整显示。
   - 是否计入未完成组取决于入口：`CaculateOneMoveVolume` 恒要求 `done=true`；`CaculateVolume(movement, s)` 在 `s=true` 时把**未完成非热身组**也计入体积（仅排除热身）。实时训练页头部正是「主数字用已完成（`doneVolume` 口径合计后取整）、斜杠后提示数用含未完成口径」。
   - RPE **完全不参与**容量或 PR 计算（`rpe` 只存储展示）。
6. **PR 口径（与容量显著不同，#31 决策重点）**：
   - PR 不是读取历史时纯算，而是训练**写入/更新数据库时增量写入 `prtables`**（`MaxWeight` 与 `MaxOneRM` 两类，`VARCHAR` 字符串存 `value`）。
   - 原实现 `insertBundlePR` **只过滤 `done`，没有排除 `setType=="热"` 的热身组**（普通组），也不看 `dropset` 子段、不看 RPE；`MaxWeight` 先把磅按 `.4532` 折公斤再 **`parseInt` 截断小数**。
   - 「重量.PR」徽标用 `pr.value + "" == set.weight + ""` 字符串相等比对（`4091`/`5526`），因此**小数重量（如 `102.5` 被截成 `"102"`）或 lbs 组（库值是折公斤整数、组上是磅原值）即使创纪录也常匹配不上徽标**。
   - PR 表插入去重逻辑（`insetPR`）按「同 key、同 type、同 value 字符串是否曾出现在任意日期」判断，有则执行按 `(datestr,key,type,issuperset)` 的 `UPDATE`，否则 `INSERT`；删除清理 `removePR` 又用未折公斤、未截断的原始 `set.weight` 去删，存在历史脏行残留。
   - **净室建议（供 #31 决议）**：在 Room 之上以纯函数 + 明确查询口径实现「个人纪录」；默认正式口径建议排除热身组、只计 `done` 组、统一 `Double`/`BigDecimal` 公斤值不截断、按 `(exerciseKey, metricType)` 比较全历史最大值（可选「严格大于历史」或「大于等于且当天首次达成」语义），并将原训记上述怪异行为列为兼容对照测试而非生产默认。

---

## 1. RM / 1RM 极限预测（`6552`，辅助见 `4106`/`4121`/`5825`）

### 1.1 输入、门控与提示文案（`6552`、`430`）

- 输入状态：`weight`（字符串，初值 `""`）、`rep`（字符串，初值 `""`）；两个输入框均为 `keyboardType: "decimal-pad"`，支持小数；无负数键盘键，但纯函数层未拦截负字符串。
- 点击「开始计算」（`rm_start`）执行 `caculateOneRM`：
  ```text
  c = parseFloat(weight); s = parseFloat(rep)
  if (c && s) { ... }   // JS 真值门控：排除 0、-0、NaN；Infinity 为真值会通过
  ```
  若门控不通过（如重量 `0`、次数 `0`、空串、非数字），**不更新状态**：初次进入时 `state.oneRM` 仍为 `""`，结果区继续显示提示语 `rm_calu_hints`（模块 `430` 解码）：
  > 「通过计算得出你做某个RM时所用的重量，但是每个人的情况不同，请根据自己的实际情况调整使用。」

  注意：该文案**不是 reps 超限警告**，而是通用的个体差异免责声明。
- **`rm_limit`（语言包值为「预测极限」）在当前 `6552` 渲染代码中未被直接引用**；页标题用的是 `rmCalculator`（`6551`），结果区上方也没有单独的 `rm_limit` 大标题。
- **reps 上限与适用区间**：代码没有任何 `reps <= X` 校验或「建议不超过 10 次」提示。唯一的区间分支是 `NSCA_Baechle` 内部公式分段点 `n <= 10` 与 `n > 10`。由于不做上限保护，`n` 接近或超过公式极点时会产生发散值或 `"Infinity"`（见下表）。
- 结果展示细节：`state.oneRM` 存 2 位小数字符串，**不直接单独渲染成大数字**；页面左侧 12 行（1RM–12RM）与右侧 11 行（13RM–30RM，两列标题文案都写成了 `"RM次数 / 百分比"`）展示 23 档百分比表，其中 `100% / reps=1` 行高亮显示（数值为 1 位小数）；下方 `rm_other_formula`（「其他极限预测公式」）逐行展示 8 个公式的名称与各自原始返回值（`toFixed(2)` 字符串；若返回 `null` 则 React 不渲染数值内容）。

### 1.2 八个预测公式（净室数学规格，`moduleId=6552`）

统一定义：`w = parseFloat(weight)`，`n = parseFloat(reps)`；返回类型为字符串（除 `null` 分支）。JS `toFixed(2)` 采用 IEEE-754 二进制浮点精确值上的十进制四舍五入（exact binary -> half-up 在正数域等价），`Math.max(a, b)` 在任一参数为 `NaN` 时返回 `NaN`。

| 键名（即公式显示名称） | 数学表达式 \(l(w,n)\)（未截断前） | 前置特判与下限 | `isNaN(l)` 处理 | 最终返回格式 |
|---|---|---|---|---|
| `NSCA_Baechle` | 当 \(n \le 10\)：\(w(1+0.0333n)\)；当 \(n>10\)：\(\frac{100w}{48.8+53.8e^{-0.075n}}\) | **仅此处特判 \(n=1\)**：直接返回 `w.toFixed(2)`（不做 `max(w,·)`，若 `w` 为负也不兜底）；其余 \(n\) 返回 `Math.max(w, l).toFixed(2)` | 未单独判 NaN，`Math.max` 得 NaN -> `"NaN"` | 2 位小数字符串 |
| `Brzycki` | \(w\cdot\frac{36}{37-n}\) | \(\max(w,l)\)（`n>37` 时 \(l\) 为负，被兜回 \(w\)；`n=37` 时 \(l=+\infty\)） | 是 -> 返回 `null` | `toFixed(2)` 或 `null` |
| `Epley` | \(w(1+0.0333n)\) | \(\max(w,l)\)（\(n=1\) 时 \(l=1.0333w\)，不特判） | 是 -> `null` | `toFixed(2)` 或 `null` |
| `Lander` | \(\frac{100w}{101.3-2.67123n}\) | \(\max(w,l)\)。极点 \(n_0 = 101.3/2.67123 \approx 37.9226049422925\) | 是 -> `null` | `toFixed(2)` 或 `null` |
| `Lombardi` | \(w\cdot n^{0.1}\) | \(\max(w,l)\)。负数 \(n\) 时 JS `Math.pow(负, 0.1)` 为 `NaN` | 是 -> `null` | `toFixed(2)` 或 `null` |
| `Mayhew` | \(\frac{100w}{52.2+41.9e^{-0.055n}}\) | \(\max(w,l)\)。注意常数项导致 **\(n=1\) 时 \(l\approx1.08857w\)**（\(n=1, w=100\) 输出 `108.86`） | 是 -> `null` | `toFixed(2)` 或 `null` |
| `O'Conner` | \(w(1+0.025n)\) | \(\max(w,l)\) | 是 -> `null` | `toFixed(2)` 或 `null` |
| `Wathan` | \(\frac{100w}{48.8+53.8e^{-0.075n}}\) | \(\max(w,l)\)。**与 `NSCA_Baechle` 的 \(n>10\) 分支完全相同** | 是 -> `null` | `toFixed(2)` 或 `null` |

> 证据摘录（`6552`，仅关键片段）：`NSCA_Baechle` 内 `1===n?t.toFixed(2):... Math.max(t,l).toFixed(2)`；`Brzycki` 内 `t*(36/(37-n))`；`Lander` 内 `100*t/(101.3-2.67123*n)`；`Mayhew`/`Wathan` 内分母分别为 `52.2+41.9*Math.exp(-.055*n)` 与 `48.8+53.8*Math.exp(-.075*n)`；统一包装 `isNaN(l)?null:Math.max(t,l).toFixed(2)`。

### 1.3 主预测值（混合公式）与百分比表（`6552`）

主预测 `oneRM` 的计算（净室伪代码）：

```text
u = toNumber(NSCA_Baechle(w, n))                      // 已 toFixed(2) 后再 parseFloat
list = []
for f in 8 个公式(按 FORMULA_NAMES 顺序):              // 包含 NSCA_Baechle 本身，共 8 项
    v = parseFloat(f(w, n))                           // f 返回 null 时 JS parseFloat(null)=NaN
    if not isNaN(v): list.push(v)                     // 只过滤 NaN，不过滤 Infinity！
mean = sum(list) / len(list)                          // list 为空时 JS 0/0 = NaN
h = 0.99 * (0.7 * u + 0.3 * mean)
oneRM = Math.max(w, h).toFixed(2)                     // 以输入重量 w 兜底，2 位小数
```

要点：
- 8 个公式的 `Object.keys(E)` 顺序即上表顺序；`NSCA_Baechle` 既占 70% 主权重，又作为 8 公式之一进入 30% 均值（有效权重 \(0.7 + 0.3/8 = 0.7375\)，整体再乘 `0.99`）。
- `Math.max(w, h)` 在 `h` 为 `NaN` 时返回 `NaN`，`oneRM` 变成 `"NaN"`；在任一公式产生 `"Infinity"`（如 `n=37` 的 Brzycki，或极点处 Lander）时，`list` 含 `Infinity` -> `mean = Infinity` -> `h = Infinity` -> `oneRM = "Infinity"`。随后 `calculatePercentages("Infinity")` 把 23 行重量全算成 `"Infinity"`，界面照常渲染字符串 `Infinity`。
- 百分比表（`calculatePercentages`）：输入 `t` 非空才计算，`base = parseFloat(oneRM)`，每行重量 `weight = (base * p / 100).toFixed(1)`（基于已保留 2 位小数的 `oneRM` 字符串再算，1 位小数）。23 档 `(percentage p, reps r)` 完整序列如下：

| 档位序号 | 百分比 p (%) | 对应次数 reps |
|---|---|---|
| 1 | 100 | 1 |
| 2 | 95 | 2 |
| 3 | 93 | 3 |
| 4 | 90 | 4 |
| 5 | 87 | 5 |
| 6 | 85 | 6 |
| 7 | 83 | 7 |
| 8 | 80 | 8 |
| 9 | 77 | 9 |
| 10 | 75 | 10 |
| 11 | 73 | 11 |
| 12 | 70 | 12 |
| 13 | 68 | 13 |
| 14 | 65 | 14 |
| 15 | 63 | 15 |
| 16 | 60 | 16 |
| 17 | 58 | 17 |
| 18 | 55 | 18 |
| 19 | 53 | 19 |
| 20 | 50 | 20 |
| 21 | 48 | 22 |
| 22 | 45 | 25 |
| 23 | 42 | 30 |

UI 切片：`slice(0,12)` 为前 12 项（`100%..70%`，对应 1–12 次），`slice(12)` 为后 11 项（`68%..42%`，对应 13–30 次）。

### 1.4 已核实的 RM 输出测试向量（`w=100`，除特殊注明外）

| 输入 `(w, n)` | 主混合 `oneRM` | NSCA | Brzycki | Epley | Lander | Lombardi | Mayhew | O'Conner | Wathan |
|---|---|---|---|---|---|---|---|---|---|
| `(100, 1)` | `100.00` | 100.00 | 100.00 | 103.33 | 101.39 | 100.00 | 108.86 | 102.50 | 101.30 |
| `(100, 2)` | `105.44` | 106.66 | 102.86 | 106.66 | 104.21 | 107.18 | 111.44 | 105.00 | 105.15 |
| `(100, 5)` | `115.18` | 116.65 | 112.50 | 116.65 | 113.71 | 117.46 | 119.01 | 112.50 | 116.58 |
| `(100, 8)` | `124.87` | 126.64 | 124.14 | 126.64 | 125.11 | 123.11 | 126.29 | 120.00 | 127.67 |
| `(100, 10)` | `131.38` | 133.30 | 133.33 | 133.30 | 134.07 | 125.89 | 130.93 | 125.00 | 134.75 |
| `(100, 11)` | `135.78` | 138.17 | 138.46 | 136.63 | 139.05 | 127.10 | 133.19 | 127.50 | 138.17 |
| `(100, 12)` | `139.08` | 141.50 | 144.00 | 139.96 | 144.41 | 128.21 | 135.40 | 130.00 | 141.50 |
| `(100, 20)` | `164.17` | 164.46 | **211.76** | 166.60 | 208.88 | 134.93 | 151.18 | 150.00 | 164.46 |
| `(100, 30)` | `202.79` | 183.59 | **514.29** | 199.90 | 472.52 | 140.51 | 165.98 | 175.00 | 183.59 |
| `(100, 37)` | **`"Infinity"`** | 191.74 | **`"Infinity"`** | 223.21 | 4057.63 | 143.49 | 173.38 | 192.50 | 191.74 |
| `(100, 40)` | `184.45` | 194.26 | 100.00（兜底） | 233.20 | 100.00（兜底） | 144.61 | 175.92 | 200.00 | 194.26 |
| `(100, 37.9226049422925)`（Lander 极点） | **`"Infinity"`** | 192.57 | 100.00 | 226.28 | **`"Infinity"`** | 143.84 | 174.20 | 194.81 | 192.57 |
| `(1.2345, 3.7)` | `1.37` | 1.39 | 1.33 | 1.39 | 1.35 | 1.41 | 1.43 | 1.35 | 1.38 |

> 上表全部数值均已通过 JS 原公式对象计算 + Python 参考实现断言逐一核对一致（`toFixed(2)` 原样字符串）。

`(100, 5)` 的 23 档重量已核实输出依次为：
`115.2, 109.4, 107.1, 103.7, 100.2, 97.9, 95.6, 92.1, 88.7, 86.4, 84.1, 80.6, 78.3, 74.9, 72.6, 69.1, 66.8, 63.3, 61.0, 57.6, 55.3, 51.8, 48.4`。

### 1.5 其他模块中的 1RM 函数（不要与 `6552` 混用）

| 位置 | 函数/表达式 | 舍入与边界 | 用途 |
|---|---|---|---|
| `4106` `exports.oneRM(t, o)` | `w*(1 + 0.0333*reps)` | `v` 为 JS 真值（非 0 非 NaN）时返回 `v.toFixed(1)` 字符串，否则返回**数字 `0`**；**无 `reps==1` 特判**，`n=1` 得 `1.0333w`；无 `max(w,·)` 下限（负 reps 可小于 `w`） | 历史「最大重量与PR」估算、计划相对重量与热身组生成（`5065`、`5263`、`6235`、`6731`、`6161`） |
| `4121` 局部 `R(t, n)` | `parseInt(n)===1` 时返回 `parseFloat(t)`（原浮点数，不 `toFixed`）；否则 `w*(1+0.0333*n)` 非 0/NaN 时 `toFixed(1)`，否则数字 `0` | 外层调用后用 `Math.max(..., maxSoFar)` 会把字符串结果转成 `Number`，最终拼 `f+""` 入库 | `prtables` 的 `MaxOneRM` 计算 |
| `5825` 局部 `O(t, n)` | `parseFloat(w)*(1+0.0333*parseFloat(n))` | 与 `4106.oneRM` 相同（`toFixed(1)`，falsy 返回 `0`），无下限 | 动作历史趋势曲线 `rms` 序列 |

---

## 2. 杠铃片 / 哑铃片计算

### 2.1 功能入口、`CaculatePlates` 与 `toggleUnit` 的真实指向

- **语言键 `CaculatePlates`（`430` 值为「杠铃片计算」）在 v7.0.336 非语言包模块中没有被直接调用**（全局扫描仅命中 `429/430/431` 三个语言包模块）。实际线上生效的杠铃片计算有两类 UI：
  1. **训练中配重弹窗**（主力、支持自定义片库与补片建议）：
     - 普通组长按/菜单（`4255`）文案 `"杠铃片设置"` 或 `"哑铃片设置"`，触发 `onCaculateBarbell` / `props.caculateBarbell(R, G)`；
     - `4221.caculateBarbell(moveIdx, setIdx, equipmentType?)` 打开 `barweightsetting` ref 对应弹窗（`4221` 头部 `re=(c(t(s[55])),c(t(s[56])))` -> `s[56]=5034`，即 **`5034` 组件**）。
     - 动作级杆重按钮 `4221.onSetBarWeight(moveIdx)` 也打开同一 `5034` 弹窗（初值取动作 `barWeight`/`barUnit`，目标重量取**第一个非热身组** `setType !== "热"` 的重量）。
  2. **计划规则页静态配重示意图**（只画片图，不改杆重之外的库存建议）：`5053.loadPlates`（`5x5` 类规则页）与 `6453`（平台计划动作卡内配重条）。二者差异见 §2.8。
- **`toggleUnit` 键**（`430` 值「切换单位」）：在 `4226` 动作操作菜单里渲染，`onPress` 绑定 `4221.onSwitchUnit(moveIdx)`，作用是**切换整个动作组记录的重量单位 kg/lbs（或距离 km/m）**，不是杠铃弹窗内部的单位键。杠铃弹窗 `5034` 内部另有「杆重单位」分段按钮 `["kg","lbs"]`（只切 `barUnit`）和按目标单位 `unit` 读取对应片库的逻辑。

### 2.2 杆重（barWeight）预设/默认值、自定义与持久化

- **没有固定下拉档位表**（如 10/15/20kg 枚举列表并不存在）：杆重是**自由数值输入框**（`TextInput`，`keyboardType:"numeric"`，`placeholder:"0"`），计算时 `parseFloat`（非有限值回退 `0`，负值未在纯函数中钳制）。可切换杆重单位 `barUnit ∈ {"kg","lbs"}`。
- 各入口默认值（证据 `4221`）：
  - `caculateBarbell`（组菜单）传入：
    - `barWeight = a.barWeight ? String(a.barWeight) : (equipmentType==="dumbbell" ? "0" : (a.unit==="lbs" ? "44" : "20"))`。
      注意 `"0"` 是非空字符串，JS 真值为 `true`；一旦某组存了 `"0"`，后续沿用 `"0"`。新组未设杆重时默认建议 **杠铃 20（kg）或 44（lbs）**、**哑铃 0**。
    - `unit = a.unit`（目标重量单位），`barUnit = a.unit`（打开时强制令杆单位等于目标单位）。
    - 保存回调：弹窗 resolve `[barweight字符串, barUnit]`；`4221` 把该动作 **`sets` 里所有组**都写入 `set.barWeight = barweight`、`set.unit = barUnit`（**会把所有组的 `unit` 覆写为杆单位**；如果用户在弹窗内把 `barUnit` 从 kg 切到 lbs 再点完成，组单位也会跟着变成 lbs）。保存后下次打开又传 `barUnit: a.unit`，即把存的 `barWeight` 当作组单位数值使用。
  - `onSetBarWeight`（动作级按钮）：初始 `barWeight` 用 `movement.barWeight`（传给弹窗前做 `n+""`，`"undefined"` 字符串在 `5034.open` 中被特判归 `0`），`barUnit` 取 `movement.barUnit || "kg"`；保存只写 **`movement.barWeight` 和 `movement.barUnit`**，不改各组 `barWeight`。
  - `5053` 静态配重图：默认 `barWeight = sets[0].barWeight || (isLbs ? "45" : "20")`（这里 lbs 默认是 **45**，与组菜单默认 **44** 不同），其杆重编辑把输入 `parseInt` 后写到所有组 `barWeight`。

### 2.3 器械类型、片重面额表与库存模型（`5037`、`5035`、`5036`、`5038`）

1. **器械类型判定**（`4221.getPlateEquipmentType`）：读取 `keyToItem[move.key]`（或 move 自身）的 `section.key`，等于 `SectionContants.dumbell.key` 则为 `"dumbbell"`，否则 `"barbell"`。`5037.normalizePlateEquipmentType` 把 `"dumbell"`（拼写少 b）也归一为 `"dumbbell"`，其余一律 `"barbell"`。
2. **每侧套筒数 `sleeveCount`**（`5037`）：`barbell -> 2`，`dumbbell -> 4`。
   - 文案上下文（`5037.getPlateCalculationContext`）：哑铃时 `perSideLabel="每支单边"`、`actualWeightLabel="每只实际配重"`、`plateLabel="哑铃片"`、`handleWeightLabel="哑铃杆重量"`；杠铃对应 `"单边"`、`"实际配重"`、`"杠铃片"`、`"杆子重量"`。
3. **默认原始库存（物理片总数计数，`5035` 内默认数组 `p`）**：
   - **kg**：`0.5×2`、`1.25×4`、`2.5×4`、`5×4`、`10×4`、`20×8`（共 26 片）。注意默认库存**没有 15kg、25kg、1kg**（尽管视觉尺寸表和建议标准面额表含部分这些规格）。
   - **lbs**：`2.5×4`、`5×4`、`10×4`、`25×4`、`35×4`、`45×8`（共 30 片）。
   - 本地存储键（`5036` `FiveFiveLocalKey`）：杠铃为 `localPlate_kg` / `localPlate_lbs`；哑铃为 `localDumbbellPlate_kg` / `localDumbbellPlate_lbs`（按 `(unit, equipmentType)` 选择）。若读哑铃键无值，会尝试读取杠铃同单位键并迁移写入哑铃键；都没有才写入默认数组。
   - 自定义添加（`5038`）：输入 `n = parseFloat(text)`，仅接受 `!isNaN(n) && n > 0`（`numeric` 键盘），每次向库存数组追加 **`[n, n]` 两片**。删除/编辑库存亦按库存数组元素计数。
4. **从原始库存换算「单侧可用片多重集」**（`5037.createUsablePlatesForEquipment`）：
   - 过滤非有限或 `<=0` 的项；统计每面额在原始库存中的出现次数 `cnt[w]`；
   - 该面额可用的**单侧片数**为 \(\lfloor cnt(w) / \text{sleeveCount} \rfloor\)，展开成多重集后按重量**降序**排列。
   - 默认 kg 库存对杠铃（除以 2）得到每侧可用多重集：
     `[20×4, 10×2, 5×2, 2.5×2, 1.25×2, 0.5×1]`（即降序序列 `[20,20,20,20,10,10,5,5,2.5,2.5,1.25,1.25,0.5]`）。
   - **哑铃注意**：因为除以 `4`，若只按一对 `[n,n]` 添加某规格，则 `floor(2/4)=0`，该规格在哑铃弹窗每侧可用列表里为 0 片；且下方 §2.5 的 `T` 与 `actualWeight` 对哑铃也硬编码除以/乘以 `2`。净室建模时需把「原始库存/套筒数/单侧目标」三者单位关系统一写进注释和测试。
5. **建议补片用的标准面额表**（`5037` 内 `l`、`u`，与库存默认表不同）：
   - kg：`[0.5, 1, 1.25, 2.5, 5, 10, 15, 20, 25]`（升序）；
   - lbs：`[2.5, 5, 10, 25, 35, 45]`（升序；与默认 lbs 库存面额一致，均不含 15lb；但视觉高度表 `PlateHeightLbs` 里有 1lb 的绘制样式）。
   - 片视觉高度/颜色映射 `PlateHeight` / `PlateHeightLbs`（`5035`）只影响绘制尺寸（非标准面额线性插值高度并夹在 `[40,130]`），不参与配重计算。

### 2.4 kg/lbs 换算精度（杠铃弹窗内 vs 全局切换）

- 弹窗内杆重换算 `convertBarWeightToUnit`（`5037`）：
  ```text
  o = parseFloat(barWeight)
  if (!Number.isFinite(o)) return 0
  unit == "kg"  && barUnit == "lbs"  -> 0.4532 * o      // 不取整、不 toFixed
  unit == "lbs" && barUnit == "kg"   -> o / 0.4532      // 不取整、不 toFixed
  其他情况                           -> o
  ```
  片重库存本身**从不跨单位换算**：`unit="kg"` 只读 kg 库存、`unit="lbs"` 只读 lbs 库存；目标重量 `moveWeight` 始终按 `unit` 原值解释。
- 组记录单位切换 `onSwitchUnit`（`4221`，由 `toggleUnit` 菜单触发）详见 §2.7（用的是 `.45` 与 `parseInt`，与弹窗不同）。

### 2.5 目标重量分解算法 `calculatePlateSetup`（`5037` + `5035.createSubsets`）

#### 输入
- `moveWeight`（目标总重 \(W\)，弹窗来自 `a.weight || 0`）、`barWeight`（**已转换到目标单位 `unit`** 的杆重 \(B\)）、`plates`（原始库存数组）、`unit`、`equipmentType`。

#### 步骤（净室规格）
1. 数值清洗：`h = isFinite(parseFloat(moveWeight)) ? parseFloat(moveWeight) : 0`；`P = isFinite(parseFloat(barWeight)) ? parseFloat(barWeight) : 0`。
2. **每侧目标片重**：
   \[
   T = \max\left(0, \frac{h - P}{2}\right)
   \]
   （哑铃分支同样除以 2，没有特殊分支。）
3. 生成单侧可用片多重集 `E`（见 §2.3，杠铃 `sleeveCount=2`、哑铃 `4`）。
4. 调 **`createSubsets(E, T)`** 求单侧选片列表 `plateAry`（算法见 §2.6）。`plateAry` 为降序排列的每侧片重列表。
5. 单侧实际选出重量之和 \(M = \sum_{x \in plateAry} x\)；整体（或单只哑铃两侧）实际配重：
   \[
   actualWeight = 2M + P
   \]
6. 精确凑重失败判定（容差 `0.01`，严格大于）：
   \[
   cannotMakeWeight = \bigl(|M - T| > 0.01\bigr)
   \]
   即每侧差值绝对值超过 `0.01` 单位（双侧合计差 `0.02` 单位）。受二进制浮点影响，理论差恰为 `0.01` 时可能出现 `0.010000000000001563 > 0.01` 判为 `true`（已在差分测试中复现，见测试表）。
7. `suggestedPlates`：当且仅当 `cannotMakeWeight == true` 时调用补片建议函数（§2.6 后），否则为 `[]`。
8. 弹窗额外计算 `barExceedsWeight`（在 `5034.buildPlateState`）：
   \[
   barExceedsWeight = \bigl(\text{convertBarWeightToUnit}(rawBarWeight, barUnit, unit) > \text{parseFloat}(moveWeight)\bigr)
   \]
   严格 `>`；若 `moveWeight` 非数字（`NaN`）则恒 `false`；若两者相等（`B == moveWeight`）则 `barExceedsWeight = false` 且 `T = 0, plateAry = [], cannotMakeWeight = false`。

#### UI 提示与舍入显示（`5034.renderBarGraphic`）
- 顶部大数字重量：`l = (parseFloat(moveWeight) + 0).toFixed(1)`（**始终显示目标重量**，不是实际可达重量）。
- 右侧每侧标签：`"单边: " + parseFloat(Math.max(0, (parseFloat(moveWeight) - o)/2)).toFixed(2) + " " + unit`（`o` 为换算后杆重，保留 2 位小数）。
- 当 `cannotMakeWeight == true`：大数字下方红色小字显示 `"{actualWeightLabel}: { (2*sum(plateAry)+o).toFixed(1) } {unit}"`（实际配重保留 1 位小数）。
- 当 `cannotMakeWeight && !barExceedsWeight`：黄色警告条，文案为：
  `当前{片名}库存不足，无法精确凑出目标重量。建议补充：` + （`suggestedPlates` 非空时拼接 `"${weight}${unit}x${count}"` 以 `", "` 连接；为空时显示 `"更多" + plateLabel`）。
- 当 `barExceedsWeight`：红色警告条提示杆重（原输入 `barweight` + `barUnit`）已超过目标重量（`moveWeight`），建议换固定重量器械或调低杆重。此时 `cannotMakeWeight` 因 `T=0` 通常为 `false`，所以黄色补片条不显示。

### 2.6 `createSubsets`（0/1 子集和 DP）与补片建议精确算法（`5035`、`5037`）

#### `createSubsets(plates, target)` 净室规格
- 它**不是贪心**（贪心先拿大片可能漏掉更优组合，例如可用片 `[10,6,6]` 凑每侧 `12`：贪心拿 `10` 后无法再加只得 `10`，DP 选 `[6,6]` 得 `12`），而是**带库存个数上限的 0/1 背包子集和**：
1. 输入片数组转 `parseFloat`，过滤 `isFinite(v) && v > 0 && v <= target`，按 `v` 从大到小排序得列表 `u`。若 `target` 非有限数、`target <= 0` 或 `u` 为空，返回 `[]`。
2. 小数位数：对 `x` 取 JS 字符串 `String(x)`，含 `.` 时取小数点后长度，否则 0（科学计数法字符串无 `.` 则按 0 算）。令 `c = max(decimals(target), max(decimals(u)))`，缩放因子 \(f = 10^{\min(c,3)}\)（**最多 3 位小数精度**，超过 3 位的尾数按 `Math.round` 四舍五入到整数刻度）。
3. 目标整数刻度 `S = Math.round(target * f)`；每个候选片刻度 `s_i = Math.round(v_i * f)`，`orig = v_i`。
4. 维护映射 `best: Map<scaledSum, listOfOriginalWeights>`，初值 `{0: []}`。对每个候选片 `item`（按降序遍历）：
   - 复制当前 `best` 快照为 `next`；
   - 遍历旧 `best` 的每个 `(sum, list)`：若 `sum + item.scaled <= S`，候选列表 `cand = [...list, item.orig]`；若 `next` 尚无该和，或 `cand.length < existing.length`（**严格更少片数**），写入 `next[sum + item.scaled] = cand`；
   - 相同和且相同片数时**保留先写入者**（结合 `Map` 插入顺序和降序处理，优先保留较早组合/大片在前的组合）。
   结束后令 `best` 指向 `next`。
5. 取 `best` 中最大的键 `vMax`（不超过 `S` 的最大可达刻度），返回 `best[vMax]`（其元素顺序自然按处理顺序降序）。

伪代码：

```text
function createSubsets(plates, target):
    u = sortDesc(filter(plates, v -> isFinite(v) and v > 0 and v <= target))
    if !isFinite(target) or target <= 0 or u.isEmpty: return []
    d = min(3, max(decimalPlaces(target), max(decimalPlaces(v) for v in u)))
    scale = 10^d
    S = jsRound(target * scale)
    map = { 0: [] }
    for v in u:
        next = shallowCopy(map)          // 每个片实例最多用一次（0/1，不可重复用同一片）
        for (sum, arr) in map:           // 只遍历旧 map，不遍历新写入项
            s2 = sum + jsRound(v*scale)
            cand = arr + [v]
            if s2 <= S and (s2 not in next or len(cand) < len(next[s2])):
                next[s2] = cand
        map = next
    return map[maxKey(map)]
```

#### `calculateSuggestedPlates`（补片建议）净室规格
- 输入每侧目标 `targetWeight`（即 `T`）、原始库存 `plates`、单位 `unit`、器械类型。若 `targetWeight` 非有限或 `<=0`，返回 `[]`。
- 构造「无限面额候选池」`pool`：遍历标准面额表（§2.3，升序）中所有 `den <= targetWeight` 的面额，每个推入 `min(20, ceil(targetWeight / den))` 个副本。
- 在 `pool` 上跑同一个 `createSubsets(pool, targetWeight)` 得到「假设片库齐全时最省片的理想单侧方案」`P`；统计 `P` 的片数直方图 `needCnt[w]`。
- 每个所需面额的总套筒需求为 `needCnt[w] * sleeveCount`；与**原始库存总片数** `ownedRawCnt[w]` 比较（这里不再除 `sleeveCount`，因为 `needCnt` 已乘回 `sleeveCount`），缺口 `missing = max(0, needCnt[w]*sleeveCount - ownedRawCnt[w])`；取 `missing > 0` 项，按 **`weight` 升序** 排序，**截断前 3 项**。
- 若上面缺口列表为空（兜底分支）：按标准面额升序、只考虑 `den <= targetWeight`，用 `missing = max(0, sleeveCount - ownedRawCnt[den])`（此分支原始库存计数未乘也未按比例换算）取前 3 项非零。
- 返回元素形如 `{ weight: number, count: number }`（`count` 是要补的**物理总片数**，UI 直接拼成 `"重量单位x数量"`，例如 `1kgx2` 表示再买 2 片 1kg）。

### 2.7 动作单位切换 `onSwitchUnit`（`toggleUnit` 菜单，`4221`）与 `5053/6453` 差异

`onSwitchUnit(moveIdx)`（`movement.type === "自重"` 时直接 `return` 不切换）：

| 字段 | kg -> lbs | lbs -> kg | 缓存与持久化细节 |
|---|---|---|---|
| `set.unit` | 改为 `"lbs"` | 改为 `"kg"` | 对所有组循环处理 |
| `set.weight`（非空真值才处理） | 无 `lbsWeight` 缓存时：`lbsWeight = parseInt(weight / 0.45)`；有缓存则直接取缓存 | 无 `kgWeight` 缓存时：`kgWeight = parseInt(0.45 * weight)`；有缓存则取缓存 | 首次切换写入 `kgWeight`/`lbsWeight` 缓存；来回切换优先用缓存恢复原值，不累积舍入误差 |
| 动作杆重 `movement.barWeight`（仅 `o === 0` 首组且 `barWeight` 真值时触发） | `parseInt(barWeight / 0.4532)`，`barUnit="lbs"` | `parseInt(0.4532 * barWeight)`，`barUnit="kg"` | 同样有 `lbsBarWeight`/`kgBarWeight` 缓存；写回 `movement.barWeight`/`barUnit` |
| `set.left_weight`（仅 `singleSide === true` 且值真值） | `parseInt(w / 0.45)` | `parseInt(0.45 * w)` | 有 `left_lbsWeight`/`left_kgWeight` 缓存则优先读缓存 |
| `set.dropset[k].weight`（真值项） | `parseInt(w / 0.45)` | `parseInt(0.45 * w)` | 同样写 `lbsWeight`/`kgWeight` 缓存 |
| 距离单位 `unit` | `case "km": unit = "m"` | `case "m": unit = "km"` | 只对 `"km"`/`"m"` 生效 |

- 所有数值转换用 `parseInt`（对正数即向下截断小数，负数向零截断）。例如 `100 kg` 首次切 lbs 得 `parseInt(100/0.45) = 222` lbs（不是 `220.46`，也不是 `220`），再切回 kg 因有 `kgWeight=100` 缓存恢复原值 `"100"`；未缓存的新值若 lbs 110 切 kg 得 `parseInt(49.5) = 49`。
- 每轮循环末尾更新 `doneVolume = getMoveVolume(...)`，随后 `sync()` 并同步手表。超级组（无 `sets`、有 `moves`）走 `setTimeout(...,400)` 打开 `unitmodal` 单独处理，不执行上面逐组循环。

`5053` 与 `6453` 静态配重图差异（供完整性参考，非配重弹窗）：
- `5053.loadPlates`：用 `removeAllWeightToHalf`（统计每面额出现次数 `cnt`，只取 `ceil(cnt/2)` 个? 精确循环为 `for(u=cnt/2, o=0; o<u; o++) push` -> `o` 整数递增到 `<cnt/2`，即 **`ceil(cnt/2)` 个**副本，再排序前未排序由后续 `createSubsets` 排序），对 `(weight - barWeight)/2` 调 `createSubsets`；特殊动作键 `"tbar_row_close"` 用 **`weight - barWeight`（不除 2）** 并把标签切为单边的重量说明（`singleSideMovement`）。`barWeight` 修改时对所有组 `parseInt(value)`。
- `6453`：片列表来自平台计划器材表 `barbell`（SQLite `equipment` 表，`6731` 初始化默认：kg 面额计数 `[1.25,1.25,2.5,2.5,5,5,10,10,20,20,20,20]`，lbs `[2.5,2.5,5,5,15,15,25,25,35,35,45,45,45,45]`），先按 `unit` 过滤再 `parseFloat` 并 `bubbleSort` 降序，再经 `removeHalfDuplicates`（取每种数量的一半向上取整个数），目标每侧量为 `(targetWeight - barbellWeight[unit]) / 2 * (special=="t-bar" ? 2 : 1)`（t-bar 抵消了除 2），调 `createSubsets`。`barbellWeight` 默认 `{kg, lbs}` 对象来自父级传入。

### 2.8 已核实杠铃片测试向量（`moduleId=5035/5037/5034`）

记号：`默认kg库存` = `[0.5×2,1.25×4,2.5×4,5×4,10×4,20×8]`；`默认lbs库存` = `[2.5×4,5×4,10×4,25×4,35×4,45×8]`。表内 `barWeight` 列已注明换算后的值（`B`）。

| 场景 | `moveWeight` | `barWeight`（目标单位内） | `unit` | 器械 / 原始库存 | `targetWeight T` | `plateAry`（每侧） | `actualWeight` | `cannotMakeWeight` | `suggestedPlates` | `barExceedsWeight` |
|---|---|---|---|---|---|---|---|---|---|---|
| 标准整片可凑 | 100 | 20 | kg | barbell / 默认kg | 40 | `[20, 20]` | 100 | false | `[]` | false |
| 0.5 片不足凑小数目标 | 63.3 | 20 | kg | barbell / 默认kg | 21.65 | `[20, 1.25]` | 62.5 | true | `[{weight:1, count:2}]` | false |
| 片库只有小片凑大重量 | 60 | 20 | kg | barbell / `[1.25×2,2.5×2,5×2]` | 20 | `[5, 2.5, 1.25]` | 37.5 | true | `[{weight:20, count:2}]` | false |
| 空片库 | 50 | 20 | kg | barbell / `[]` | 15 | `[]` | 20 | true | `[{weight:15, count:2}]` | false |
| 杆重超目标总重 | 10 | 20 | kg | barbell / 默认kg | 0 | `[]` | 20 | false | `[]` | **true** |
| 目标恰等于杆重 | 20 | 20 | kg | barbell / 默认kg | 0 | `[]` | 20 | false | `[]` | false |
| lbs 单位默认 45 杆 | 220 | 45 | lbs | barbell / 默认lbs | 87.5 | `[35, 25, 25, 2.5]` | 220 | false | `[]` | false |
| 跨单位杆重换算（20kg 杆用于 lbs 目标） | 200 | `20/0.4532 = 44.131729...` | lbs | barbell / 默认lbs | `77.93468667255075` | `[35, 35, 5, 2.5]` | `199.1306266548985`（UI 显 `199.1`） | true | `[{weight:25, count:2}]` | false |
| 哑铃模式（`sleeveCount=4`） | 30 | 5 | kg | dumbbell / `2.5×8 + 5×8` | 12.5 | `[5, 5, 2.5]` | 30 | false | `[]` | false |

补充容差与片数最少策略单测点（已核实）：
- 重量最大化优先于片数：`createSubsets([10, 6, 6], 12)` 原 JS 实测返回 **`[6, 6]`**（总重 12 优于贪心先拿 `10` 得到的 10，尽管片数多 1 片）。
- 同重量下片数最少优先：`createSubsets([15, 10, 10, 5], 15)` 原 JS 实测返回 **`[15]`**（1 片优于 `[10,5]` 的 2 片）。
- 已核实精确和示例：`createSubsets([20,10,5,2.5], 37.5)` 返回 `[20,10,5,2.5]`（片本身均 <= target 时不会过度过滤；若片重大于目标则先被 `v <= target` 过滤，例如 `[20,10,10]` 凑 `19.5` 时 20 被过滤）。
- 容差边界（`barWeight=0`，`rawPlates=[20,20,10,10,1,1,0.5,0.5]`，目标使 `M=20.5`）：
  - `T = 20.509`（`moveWeight = 41.018`）：`M - T` 绝对值 `≈0.009000000000000341 <= 0.01` -> `cannotMakeWeight=false`；
  - `T = 20.51`（`moveWeight = 41.02`）：二进制差 `0.010000000000001563 > 0.01` -> `cannotMakeWeight=true`（`plateAry=[20,0.5]`，`actualWeight=61`）。

---

## 3. 训练容量（`TrainVolume`）统计口径

### 3.1 数据模型与组类型字段（`2545`、`4221`、`4106`、`4255`）

- 组类型存在 **`set.setType`** 字符串字段（不是 `warmUpSet`/`descendingSet` 布尔字段；那两个是语言包文案键，UI 菜单键在 `4255`）：
  - 热身组：`setType = "热"`（`setWarnup` -> `n.setInfo(o, e, "热")`）。菜单标签来自 `warmUpSet`（「热身组」）。
  - 递减组：`setType = "递"`（`setDrop` -> `n.setInfo(o, e, "递", ...)`）。同时 `setInfo` 会保证该组有 `dropset` 数组：若没有则初始化 `dropset = [{reps: null, weight: null}]`。菜单标签来自 `descendingSet`（「递减组」）。英文里 `oneDrop` 显示 `"D"`，中文标签 `"热"`/`"递"`（`4255` 中 `Z = {"热": "#fa8c16", "递": THEME_COLOR}`）。
  - 正式组/普通组：`setType` 为 `undefined`/`null`/其他非 `"热"` 值。
- **递减子段数据结构**：递减段放在父组的 `set.dropset` 数组中，每项 `{ reps, weight, left_weight? }`。`addDropset` 追加一条并复制上一条递减段的 reps/weight；`delDropset` 删除指定递减段，当数组变空时**同时把 `setType` 置回 `undefined`、`dropset` 置回 `undefined`**。`setClear` 对非超级组同样清空 `setType` 和 `dropset`。
- 其他参与计算的字段：
  - 组级：`done`（布尔）、`reps`、`weight`、`unit`（`"kg"`/`"lbs"`/距离单位等）、`left_weight`、`rpe`。
  - 动作级（`move`）：`type`（业务大类字符串，代码显式比较 `"自重"` 和 `"有氧"`；分组展示也用它做 `partSplit` 键）、`exetype`（`GetMoveInfo(move.key, move).exetype`；`2545.MovementType` 键有 `weight`、`cardio`、`times`、`record`、`plus_weight`、`help`、`stretch`、`tabata`）、`currentWeight`（自重/辅助动作当前体重或负重基数）、`barUnit`（注意代码写了 `0 * ("lbs"===barUnit ? .4532 : 1)`，**恒等于 0**）、`oneSide`（左右/单组计数翻倍开关）、`singleSide`（是否把 `left_weight` 加到负重里）、`cardio`（卡片有氧标记）、`cate`、`moves`/`doneMap`/`SuperSetWarmUpMap`（超级组分支）。

### 3.2 单组容量 `Calulator`（`4106`）精确规格

辅助函数：
- `nn(x)`（代码内 `s(t)`）：`v = parseFloat(x)`；若 `Number.isFinite(v)` 且 `v >= 0` 返回 `v`，否则返回 `0`（**NaN、`Infinity`、负数和无法解析字符串全部归零**）。
- `R1(x)`（代码内 `p(t)`）：先 `a = Math.round(10 * parseFloat(x)) / 10`（JS `Math.round` 对正数等价 `floor(x+0.5)`，负数向 `+∞` 半进），再 `parseFloat(a.toFixed(1))`，返回数值型保留 1 位小数的结果（如 `1100`、不是字符串）。

输入对象字段：`reps, weight, unit, type, move, dropset, exetype, left_weight`（`selfWeight` 在源码里被 `(t.selfWeight, t.exetype)` 逗号表达式丢弃，**不参与判断**）。

伪代码：

```text
if move != null and move.cardio: return 0            // 卡片有氧标记直接归零
k = 1.0 if unit == "kg" else 0.4532                  // 注意非 kg 一律用 0.4532
if type == "自重" or exetype == "times": k = 1.0     // 自重或纯次数型强制系数 1（重量仍取 nn(weight)）
if type == "有氧": k = 0.0                           // 有氧类型容量归零（除非后续自重分支改 k? 递减段只在 type==自重 时改 k=1）

r = nn(reps)
base_w = nn(weight) + (nn(left_weight) if (move and move.singleSide == True) else 0)
if exetype == "plus_weight":                         // 负重自重类：用 currentWeight + 附加 weight，覆盖上式
    // 若 move 为 null，JS 访问 c.currentWeight 直接抛 TypeError（调用方均传了 move）
    base_w = nn(move.currentWeight) + nn(weight)
w_eff = nn(base_w)

E = R1(r * w_eff * k)                                // 父组基础项先独立舍入到 1 位小数
for child in (dropset or []):                        // 递减子段逐个累加，不因 setType 排除
    cr = nn(child.reps)
    cw = nn(child.weight) + (nn(child.left_weight) if (move and move.singleSide == True) else 0)
    kc = k
    if type == "自重":                               // 纯自重递减段：重量强制按 1 计（不是体重），系数 1
        cw = 1.0
        kc = 1.0
    cu = R1(cr * nn(cw) * kc)
    if cu != 0 and not isNaN(cu): E += cu            // JS `u && (E += u)` 真值判断（0 不加）
return R1(E if E != 0 else 0)
```

结论对照票据提问：
- **是否排除 `warmUpSet`**：`Calulator` 本身不看 `setType`，由上层过滤（见 §3.3/§3.4，上层统一只排除 `setType === "热"`）。
- **递减组如何计**：`setType="递"` 不扣减、不排除；递减子段 `set.dropset` **全额计入容量**，与父组 `weight×reps` 相加（不是只算最后一段，也不是递减段替代父组）。若用户只标了 `"递"` 但没填递减子段数值，`dropset` 里的 `null` 项经 `nn(null)=0` 贡献 0，父组照常计入。若删除最后一个递减子段，`delDropset` 会把 `setType` 清掉，该组回归普通组。
- **自重 / 无重量动作**：
  - `type == "自重"`：单位系数强制 `1`（不受 `lbs` 的 `0.4532` 影响），父组负重仍用 `nn(weight)`；`exetype == "plus_weight"` 时则取 `currentWeight + weight`（把体重基数 `currentWeight` 算进容量）；递减子段在 `type=="自重"` 时重量强制按 `1` 计（所以自重递减段容量约等于 `次数×1` 的数值，不是 `次数×体重`）。
  - `exetype == "times"`（「仅需要填写次数」）：系数 `k=1`，但重量仍乘 `nn(weight)`，若 `weight` 为 0（纯自重次数动作常填 0）则容量为 **0**；次数本身不会单独变成容量。
  - `type == "有氧"` 或 `move.cardio == true`：容量为 **0**。
  - `exetype == "help"`（自重辅助）：上层把传入 `weight` 换成 `currentWeight - set.weight`（见 §3.3，lbs 单位下有换算次序怪癖）。
  - `exetype == "record"` / `stretch` / `tabata`：在 `Calulator` 里没有专门系数分支（除非 `type` 或 `move.cardio` 触发归零），正常按 `reps×weight` 算；上层通常因 `weight/reps` 空而自然得 0。
- **RPE**：`Calulator`、`CaculateOneMoveVolume`、`CaculateVolume` 完全不读取 `rpe`。

### 3.3 单动作容量 `CaculateOneMoveVolume` 与 `4221.getMoveVolume`（`4106`、`4221`）

两者口径一致（普通组路径）：
- 非超级组（`!move.moves`）：遍历 `move.sets`，**仅当 `setType !== "热"` 且 `set.done` 为真**时计入：
  - `curW`：若 `set.unit === "lbs"` 则 `parseFloat(move.currentWeight) / 0.4532`，否则原 `move.currentWeight`。
  - `wArg`：若 `exetype === "help"`，传 `parseFloat(curW) - parseFloat(set.weight)`，否则传 `set.weight`。
  - 调 `Calulator({reps, weight: 0 + parseFloat(wArg), unit: set.unit, type: move.type, dropset: set.dropset, exetype, move, left_weight: set.left_weight})` 累加。
  - 全部加完后若 `move.oneSide` 为真则 `u *= 2`；最终返回 `R1(u)`。
- 超级组（`move.moves`）：只遍历 `doneMap[idx]` 为真且 `SuperSetWarmUpMap[idx] !== true` 的组；内层每个子项 `item` 调 `Calulator` 时**只传 `{reps: ss.reps, weight: parseFloat(ss.weight), unit: ss.unit, type: item.cate || movementMap[item.key]}`**（不传 `dropset`、`move`、`exetype`），乘以 `item.oneSide ? 2 : 1` 累加，返回 `R1(u || 0)`。

### 3.4 整课容量 `CaculateVolume(movements, s, filterKey, allMove)`（`4106`）与 UI 展示口径

参数语义：
- `movements`：动作数组；`s`（第二参）：**「是否包含未完成组」开关**（为真时普通组不要求 `done`）；`filterKey`（第三参 `f`）：非空时只统计 `f+"" == move.key+""` 的动作；`allMove`（第四参）：用于 `partSplit`/`partSetsSplit` 类型映射的附加表（可省）。
- 普通组循环内判定：
  ```text
  if (s || set.done) and set.setType != "热":
      计算该组 S（与 CaculateOneMoveVolume 相同的 weight/help/unit 规则，传 move）
      partSplit[typeKey] = (partSplit[typeKey] 为真值 ? 旧值 + S : S)
      totalV += (move.oneSide ? 2*S : S)
      if set.done: doneSetCount M += 1
  ```
  注意：即使 `s=true` 把未完成组计入了体积，`M`（完成组计数）仍只在 `set.done` 时加 1。对于 `cardio` 或 `record` 类型且 `set.time > 0` 的组，`M` 还会在 `(s||done)` 判断之外额外加一次（代码里时间组完成计数在前后两处各有一次逻辑，极端情况可使 `M` 超过总组数 `y`，实测有氧示例 `donePercent` 出现 `200`）。`y` 累加所有普通组 `sets.length`（含热身组），最终 `donePercent = M / y * 100`（不四舍五入，`y=0` 时为 `NaN`）。
- 超级组分支：`y += moves.length`；`doneMap[idx]` 为真则 `M += 1`；跳过 `SuperSetWarmUpMap[idx] === true`；内层遍历子项时，若 `!s` 则要求 `doneMap[idx]` 为真，否则也计入；内层调 `Calulator` 只传 `{reps, weight: 0+parseFloat(ss.weight), unit}`（不带 `move`/`type`/`dropset`），乘以 `item.oneSide ? 2 : 1` 累加到总体积。
- 返回值统一为 `{ volume: R1(totalV), partSplit, donePercent: M/y*100, partSetsSplit }`。`partSplit` 的键来自 `type` 解析（`move.type` 优先，其次默认 `movementMap[key]` 或动作映射表），无类型时 JS 对象键会变成字符串 `"undefined"`。

**UI 实际使用口径对照（`4221`、`4091` 等）**：

| 使用位置 | 调用方式 | 主展示数值口径 |
|---|---|---|
| 实时训练页顶部（`4221.render`） | `c += CaculateOneMoveVolume(move)` 逐动作累加，显示 `parseFloat(c||0).toFixed(0)`；旁边 `hints` 显示 `"/" + CaculateVolume(movement, true).volume + TrainVolume` | **大数字 `c` 只算已完成非热身组**（`done=true`，保留 1 位小数累加后再取整成整数字符串 `.toFixed(0)`）；**斜杠后提示 `n` 却传了 `s=true`**（含未完成非热身组的计划总容量，1 位小数） |
| 实时/分享卡片列表（`4091.caculate`） | `CaculateVolume(movement, false, null, allMove)` | `s=false` -> 只计已完成非热身组，`volume` 为 1 位小数值 |
| 历史/图表统计多数调用（`2542`、`5810`、`5828`、`5978`、`6461`） | `CaculateVolume(x)`（省略 `s`，falsy） | 只计已完成非热身组 |
| 计划预览容量（`5506`） | `CaculateVolume(o, true).volume` | 包含未完成组（计划预估总量） |

### 3.5 已核实容量测试向量

以下每行均经 `4106` 原 JS 函数与 Python 参考双向核对一致（`oneMoveVol` = `CaculateOneMoveVolume(move)`，`CV(false)` / `CV(true)` = `CaculateVolume([move], s).volume`）：

| 用例 | 关键输入 | `oneMoveVol` | `CV(false)` | `CV(true)` | 说明 |
|---|---|---|---|---|---|
| 热身+递减+递减类型混合 | 组1 `setType="热", done=true, 60kg×12, rpe=6`；组2 正式 `done=true, 100kg×8, rpe=9, dropset=[{80kg×6},{70kg×5}]`；组3 `setType="递", done=true, 80kg×6` | **2110** | **2110** | **2110** | 热身 720 排除；组2 = 800+480+350=1630；组3 `"递"` 不排除 = 480；合计 2110；RPE 无效 |
| 未完成组口径差异 | `done=false 120kg×5` + `done=true 100kg×5` | 500 | 500 | **1100** | `oneMoveVol` 与 `CV(false)` 忽略未完成组；`CV(true)` 计入 600 |
| `singleSide` + `left_weight` | `singleSide=true`，`20 + left 15 lbs × 10 reps`（kg 换算因子 `.4532`） | **158.6** | 158.6 | 158.6 | `10 × (20+15) × 0.4532 = 158.62` -> `158.6`；不额外乘 2（因 `oneSide` 未设） |
| `oneSide` 整体翻倍 | `oneSide=true`，`10kg × 12` | **240** | 240 | 240 | `10×12×2=240` |
| 自重加挂 `plus_weight` | `exetype="plus_weight", type="自重", currentWeight=70`，`weight=10kg, reps=8` | **640** | 640 | 640 | `(70+10)×8×1 = 640` |
| 辅助 `help`（lbs 组） | `exetype="help", currentWeight=154.324`，`weight=50, reps=10, unit="lbs"` | **1316.6** | 1316.6 | 1316.6 | `curW` 先 `/0.4532`，再减去 `50`，最后 `Calulator` 又乘 `.4532`：结果 = `10×((154.324/0.4532 - 50)×0.4532) = 1316.6`（净重约 `(154.324 - 50×0.4532)` 的等价变换），复刻时必须注意这一双重换算次序 |
| 纯次数 `times` 且重量 0 | `exetype="times", type="自重", weight=0, reps=30` | **0** | 0 | 0 | `k=1` 但 `weight=0`，容量为 0 |
| 有氧类型 | `exetype="cardio", type="有氧", move.cardio=true, 100×10, time=600` | **0** | **0** | **0** | `move.cardio` 直接返回 0 |
| 负重量与非法子段 | `weight="-20", reps=10, dropset=[{weight:"abc", reps:5}]` | **0** | 0 | 0 | 负数与 `"abc"` 经 `nn()` 全部归零 |
| 四舍五入粒度 | `reps=7.7, weight=33.33, unit="lbs", dropset=[{reps:3.3,weight:20.1},{reps:2.2,weight:15.15}]` | **161.5** | — | — | 子段先各自 `R1` 再相加（`Calulator` 单组口径已核实为 161.5），不能合并成一次四舍五入 |

---

## 4. PR / 个人纪录判定逻辑

训记里有 **两套不同口径**同时存在：
1. **持久化 PR 表 `prtables`（驱动训练中/历史详情里的「重量.PR」「1RM」徽标）** —— 增量写入、字符串值、按日查询。
2. **派生统计视图（`6161`「最大重量与PR」汇总卡、`5825` 历史曲线、`5828` 单次详情块）** —— 从 `train_list` 扫描计算，部分口径与 `prtables` 不一致（甚至不排除热身或不做单位统一）。

### 4.1 `prtables` 持久化 PR（`4121`）

#### 表结构与写入时机
- 表结构（`4121.createPRTable`）：`prtables(id INTEGER PK, type VARCHAR(16), datestr VARCHAR(16), key VARCHAR(128), value VARCHAR(32), issuperset INTEGER, setidx INTEGER)`，索引在 `key/datestr/value/setidx/type`。
- 两种 `type`：`"MaxWeight"`（最大重量）与 `"MaxOneRM"`（预测 1RM 纪录）。
- 写入入口：`insertTrain`、`insertTrainWithVersion`、`updateTrainWithDate`、`updateTrainWithVersion`、`updateTrain` 等保存/更新训练的方法在 SQL 落库后调用 `this.insertBundlePR({movement, datestr})`（`4121` 内共 6 处触发点，含 `insertTrain`）。历史数据一次性回填：`5247` 用 `AsyncStorage` 标记 `"AssembleTrainIndexing"` 遍历 `train_list` 逐条调 `insertBundlePR`。
- 注意实时训练过程中 `4221` 并不在勾选某组 `onDone` 的瞬间直接写 `prtables`，而是随 `sync()`/保存链路落库后插入；`4091.fetchPR` 在容量重算时查询 `prtables` 中已持久化的记录。

#### 候选值计算 `insertBundlePR`（精确净室规格）
设某动作 `m`：
- **普通组 `m.sets`**：初始化 `maxW = 0`、`wIdx = 0`、`maxRM = 0`；遍历每组 `s`（索引 `idx`），**条件只有 `if (s.done)`**（**不排除 `setType==="热"`**，也不看 `dropset` 子段）：
  - 单位系数 `q = (s.unit === "lbs" ? 0.4532 : 1)`；
  - 折公斤浮点 `wKg = parseFloat(s.weight) * q`；
  - `newMaxW = Math.max(maxW, parseInt(wKg))`（`parseInt` 截断小数；`Math.max` 遇 `NaN` 返回 `NaN`）；若 `newMaxW !== maxW`（注意 `NaN !== 任何数` 为 `true`）则更新 `wIdx = idx`；令 `maxW = newMaxW`；
  - `maxRM = Math.max(prR(wKg, s.reps), maxRM)`，其中：
    \[
    prR(x, r) = \begin{cases} x \quad (\text{float，不取整}) & \text{if } \text{parseInt}(r) = 1 \\ \text{round1Str}(x \cdot (1+0.0333\cdot\text{parseFloat}(r))) & \text{else（结果 0/NaN 时返回数字 }0\text{）} \end{cases}
    \]
    外层 `Math.max` 会把 `toFixed(1)` 字符串转成 `Number`（所以 `"110.0"` 变成数字 `110`，最终字符串为 `"110"` 而非 `"110.0"`）。
  - 循环结束后：若 `maxRM != 0`（JS 严格 `0===f` 判断，**`NaN !== 0` 成立，故 `NaN` 也会入库为 `"NaN"`**）插入 `type="MaxOneRM", value = ("" + maxRM), key = m.key, setidx = wIdx, issuperset = 0`；若 `maxW != 0` 同理插入 `type="MaxWeight", value = ("" + maxW), setidx = wIdx`。
  - **关键怪癖**：`MaxOneRM` 和 `MaxWeight` 共用的是「最大重量所在组的索引 `wIdx`」，**`MaxOneRM` 并没有记录最大 1RM 那一组的 `setidx`**（代码里只有一个 `o` 变量）。
- **超级组 `m.moves`**：对 `v`（外层下标）和 `E`（内层子动作下标）双层循环，**完全不检查 `done` 也不检查 `setType`**；令 `A = parseFloat(S.sets.weight)`、`T = unit==="lbs" ? .4532 : 1`、`b = parseInt(S.sets.reps)`（reps 先取整），每个子动作独立算 `y = max(0, parseInt(A*T))` 与 `w = max(prR(A*T, b), 0)`；若 `w !== 0` 插入 `MaxOneRM`、若 `y !== 0` 插入 `MaxWeight`，两者的 `setidx` 都写外层索引 `v`（当 `y>0` 时，否则 `0`），`issuperset = 1`，`key` 用子动作 `S.key`。

#### 写入去重 `insetPR`（`4121`）
收到 `(datestr, key, value字符串, type, setidx, issuperset默认0)`：
1. 执行 `SELECT id FROM prtables WHERE value = "${value}" AND key="${key}" AND type="${type}"`（**不限日期、不限 issuperset**）。
2. 若查询结果行数为 **0**：`INSERT INTO prtables (datestr,key,value,type,setidx,issuperset) VALUES (...)`。
3. 若已存在同值行：**不 INSERT**，而是执行
   `UPDATE prtables SET value="${value}", setidx=${setidx} WHERE datestr="${datestr}" AND key="${key}" AND type="${type}" AND issuperset=${issuperset}`。
   这意味着：
   - 一个历史最大重量数值（如 `"100"`）**第一次出现时插入一条**；以后别的日期再次举起 `"100"` 时不会新增当天行，只会尝试更新当天 `(datestr,key,type,issuperset)` 的行（当天没有行则 UPDATE 0 行）——正因为此，PR 表本质是「历史出现过的数值里程碑稀疏表」，而不是每次训练每组成绩明细。
   - 同一天先插了一个较大值后又改小保存，新值若从未出现过会再 INSERT 一行（同一天同 type 可能留下多行不同 value）。

#### 徽标查询 `fetchPR({movement, datestr: o, type: s="MaxWeight"})` 与 UI 匹配条件
- SQL：对每个动作的 `key`（超级组只查 `t.moves[0]` 内子动作 key）查 `SELECT ... WHERE key="..." AND type="..." ORDER BY datestr ASC`，无日期下界过滤。
- 对每个 key 的结果集按 `datestr` 升序遍历，维护 `runningMax = 0`；源码循环体为短路表达式：
  `s === (s = Math.max(s, parseFloat(c.value))) || (c.datestr === o && (E[c.key] = {...}))`
  等价净室语义：
  - 只有当当前行 `value` **严格推高**截至该行的 runningMax 时（左半 `===` 为 false），才检查 `c.datestr === 当前查询日期 o`；相等则把 `E[key]` 写为 `{ key: c.datestr（注意属性名叫 key 但存的是日期字符串！）, value: 当前 runningMax, setidx: c.setidx, isSuperSet: c.issuperset === 1 }`。
  - **业务含义**：`E` 给出的是「**在日期 `o` 这一天刷新了此前所有日期最高纪录的那次纪录**」（当天若多次创新高，后一次覆盖前一次，保留当天最高那次的新高值）。后来日期再破纪录**不会**抹掉 `o` 当天曾经破纪录的徽标；在 `o` 当天只是平纪录（未严格超过此前 runningMax）则 `E` 无该项，不打徽标。
- UI 单组徽标匹配条件（`4091` 实时卡片组件 `B`、`5526` 历史详情组件 `W`）：
  - **普通组「重量.PR」**：`pr` 存在，且 `pr.value + "" == set.weight + ""`，且 `pr.setidx` 等于当前组索引（`5526` 用严格数值 `o===u.setidx`），且 `!pr.isSuperSet`（`4091` 额外比 `B === M.key` 即组上 `datestr`）。
  - **普通组「1RM」**：`4091` 只比日期和 `setidx`；`5526` 判断 `c.value && c.setidx+""==o+"" && !u.isSuperSet`（**笔误：检查的是重量 PR 对象 `u` 的 `isSuperSet` 而非 1RM 对象 `c`**）。
  - **超级组内子动作**（`5526`）：`weight.PR` 要求 `u.value+"" == n.sets.weight+"" && 外层组索引o === u.setidx && !!u.isSuperSet`；`1RM` 要求 `c.value && c.setidx 对应`（源码在 `n.map` 里写 `c.value && c.setidx+""==o+""` 或外层下标逻辑，且 `!!c.isSuperSet`）。
- 由此产生的确定性后果（净室需注意）：
  - `MaxWeight` 库存的是 `parseInt(折公斤重量)`，而 UI 拿它和**组上原始 `set.weight` 字符串**做相等比较：
    - 组重为 `102.5kg` 创纪录时，库存 `"102"`，`"102" != "102.5"`，**该组自己都不显示「重量.PR」徽标**；
    - `220lbs` 组折公斤 `99` 入库，组上 `weight` 是 `"220"`，`"99" != "220"`，**lbs 组永远不显示「重量.PR」**（除非碰巧数字字符串相同，如 1lb 杠重存 0 不入库）；
    - 普通组非整数 reps 与 1RM 值未存精确组索引导致「1RM」徽标位置可能落在最大重量组而非最大 1RM 组上。

#### PR 清理缺陷（`removePR`/`removeOneRM`/`removeBundlePR`，`4121`）
- 删除动作/训练（`4221.onCellDelete`、`5247`）调用 `removeBundlePR`：对每个组按**原始 `set.weight`**（未乘 `.4532`、未 `parseInt`）拼 `value` 调 `removePR` 删 `MaxWeight` 行（所以折公斤或截断后的值删不掉对应行），并在 `removePR` 里顺带执行 `DELETE FROM histindex WHERE datestr=... AND key=...`（可能误删该日该动作的历史索引）；`removeOneRM` 则直接 `DELETE FROM prtables WHERE datestr=... AND key=... AND type="MaxOneRM"`（删掉当天该 key 所有 `MaxOneRM` 行，不论 `setidx`）。

### 4.2 派生统计视图中的「最大重量 / 1RM 纪录」（`6161`、`5825`、`5828`）

这些视图不走 `prtables`，各自从训练历史数组计算，口径如下：

1. **「最大重量与PR」汇总卡（`6161`，标题含「最大重量与PR」，展示每动作最大重量和 `rm`）**：
   - 先按动作分组 `l[t]`；候选数组 `f` 只 push **`setType !== "热" && done === true`** 的组（这里排除了热身，与 `insertBundlePR` 不同！）。
   - 单位归一变量 `s`：只要某组 `unit==="lbs"`，`s` 就被永久设为 `"lbs"`（循环内不再复位为 `"kg"`），随后换算值 `l_kg = ("lbs"===s ? 0.45*parseFloat(weight) : parseFloat(weight))`（**用 `.45`**）。变量 `n` 里算过 `max(n, l_kg)` 和 `max(n, oneRM(l_kg, reps))`，但**后面根本没使用 `n`**（死计算）。
   - `max` 列表：`f` 用比较器 `w(a) < w(b)`（其中 `w = lbs ? .45*weight : weight`）调 `bubbleSort`（`5351` 的 `bubbleSort` 在比较器为真时交换 -> 按比较器真方向把大的冒泡到前面，即**降序**），取 `c[0]`，输出 `{ max: c[0].weight（原始重量字符串）, unit: c[0].unit }`。
   - `rm` 列表：按 `parseFloat(oneRM4106(w_kg_est, parseInt(reps)))` 降序排序 `f` 得 `p`，输出 `{ rm: oneRM4106(p[0].weight（未折公斤的原始 weight）, p[0].reps（原始 reps 不 parseInt）), unit: p[0].unit }`。其中 `oneRM4106` 是 `4106.oneRM`（Epley `.0333`、`.toFixed(1)`、`n=1` 得 `1.0333w`、无下限）。混合 lbs/kg 历史时这里 `p[0].weight` 用原始磅数算 Epley，存在单位口径怪癖。
2. **动作历史趋势图（`5825.createSimulationData`）**：
   - 动作 `s.sets` 里只要 **`t.done` 为真**即计入（**不排除 `setType==="热"`**）；递减子段 `t.dropset` 子项也遍历累加进当日容量 `I`。其局部函数 `R(unit, reps, weight, selfWeight, exetype)` 的精确规则为：令乘子 `u = (selfWeight || exetype==="times") ? 1 : weight`，返回 `("kg"===unit ? 1 : .4532) * parseFloat(reps) * parseFloat(u) || 0`（注意：`selfWeight` 或 `times` 时乘的是 `1` 而不是传入的 `weight`；结果经 `parseInt` 后累加，`oneSide` 时乘 `2`）。
   - 趋势图 `rms`（预测 1RM 最大值 `G`）用局部 `O(w_eff, reps)`（Epley `.0333` 保留 1 位小数字符串），`G` 按当天最大值保留（`kg` 用原值，`lbs` 时 `G = max(0.4532*G, 0.4532*n)` 再 `.toFixed(1)`，重量最大值 `j` 在 lbs 组也折成 `.4532`），但返回给图表的 `maxWeights` 数组元素是 `j.toFixed(1)`（kg 口径，UI 提示单位另处理）。`maxWeightsRep` 取达到 `j` 那一组的 `parseInt(reps)`。
3. **单次训练详情顶部小卡（`5828`）**：
   - 遍历传入动作 `p` 的所有 `sets`，`maxWeight` 取 `max(w, "help"===exetype ? currentWeight - l.weight : l.weight)`（**不检查 `done`、不排除热身 `setType`**）；`1RM` 对同样全部组算 `parseInt(Math.max(w, f(w_eff, reps)))`（`f` 为 Epley `.0333` `.toFixed(1)`，最后 `parseInt` 取整），`volume` 则调 `CaculateVolume(p)`（默认 `s` 缺省为 false -> 只计已完成非热身组）。

---

## 5. Kotlin / Rust 纯函数接口签名建议（面向 #31 与 Room 单一数据源架构）

架构约束（地图 #22 Notes 与 `ADR-0002`）：
- **Room 是本地数据唯一所有者**：`prtables` 若保留，应由 Room `@Entity` / `@Dao` 管理，**不要**再建一套原生 SQLite/Rust SQL 连接。
- **默认落 Kotlin 纯函数（domain 层）**：RM、片库配重、容量、PR 候选值都属于轻量纯计算，放 Kotlin 便于 Compose 实时调用与 Room 事务联动；Rust 仅作可选同接口参考/基准实现，除非未来决定并入 `AdaptiveEngine`（UniFFI 粗粒度调用、`<50ms` 且比 Kotlin 快 1.5–2 倍才启用）。若用 Rust 承接，只传纯数据结构参数、返回结果值对象，严禁在 Rust 内直接读写数据库。

### 5.1 建议 Kotlin 签名（`kotlin` 伪声明，全部纯函数无 Android 依赖）

```kotlin
// ---------- RM ----------
enum class RmFormulaId { NSCA_BAECHLE, BRZYCKI, EPLEY, LANDER, LOMBARDI, MAYHEW, O_CONNER, WATHAN }

data class RmFormulaEstimate(val formula: RmFormulaId, val displayName: String, val value: Double?, val formatted: String?)
data class PercentageLoad(val percentage: Int, val reps: Int, val weightKg: Double, val formatted: String)
data class OneRmPrediction(
    val blendedOneRm: Double?,        // 正常有限值时为有限 Double；公式极点可显式给出 Error 状态
    val blendedFormatted: String,     // 保留两位小数（或兼容模式的 "Infinity"）
    val estimates: List<RmFormulaEstimate>,
    val percentageTable: List<PercentageLoad>,
)
object RmCalculator {
    fun estimateFormula(formula: RmFormulaId, weight: Double, reps: Double): Double? // null 表示 NaN 分支
    // strictDomain=true（净室推荐）时限制 weight>0、reps>=1 且避开 Brzycki/Lander 极点；
    // compatibilityJs=true 时复刻 0.99 混合、max(w,·) 兜底与 JS toFixed 行为。
    fun predictXunjiBlend(weightInput: String, repsInput: String, compatibilityJs: Boolean = true): OneRmPrediction?
    fun epleyOneRm(weight: Double, reps: Double, decimals: Int = 1, oneRepIsWeight: Boolean = false): Double
}

// ---------- 杠铃片 ----------
enum class WeightUnit { KG, LBS }
enum class PlateEquipment { BARBELL, DUMBBELL }

data class PlateSuggestion(val weight: Double, val count: Int)
data class PlateSetupResult(
    val targetPerSideWeight: Double,
    val perSidePlates: List<Double>,     // 降序；每侧列表，左右对称各放一份
    val actualTotalWeight: Double,
    val targetTotalWeight: Double,
    val cannotMakeWeight: Boolean,
    val barExceedsWeight: Boolean,
    val suggestedPlates: List<PlateSuggestion>,
)
object PlateCalculator {
    const val KG_PER_LB: Double = 0.4532
    fun defaultRawInventory(unit: WeightUnit): List<Double>
    fun convertBarWeightToUnit(barWeight: String, barUnit: WeightUnit, targetUnit: WeightUnit): Double
    fun usablePerSidePlates(rawInventory: List<Double>, equipment: PlateEquipment, sleeveCountOverride: Int? = null): List<Double>
    fun createSubsets(availablePerSide: List<Double>, perSideTarget: Double): List<Double>
    fun calculateSetup(
        moveWeight: String, barWeightInput: String, barUnit: WeightUnit, targetUnit: WeightUnit,
        rawInventory: List<Double>, equipment: PlateEquipment,
        perSideTargetDivisor: Double = 2.0, // 兼容原实现恒为 2；净室杠铃=2、哑铃若按单只总重建模可显式决议
    ): PlateSetupResult

    // 组单位切换（toggleUnit）如需复刻原 .45/parseInt + 缓存口径：
    data class UnitSwitchResult(val weight: Double, val updatedCacheKg: Double?, val updatedCacheLbs: Double?)
    fun switchWeightUnit(value: Double, targetUnit: WeightUnit, cachedTargetValue: Double?): Double
}

// ---------- 容量 ----------
enum class SetKind(val code: String?) { FORMAL(null), WARMUP("热"), DROP("递") }
data class DropSegment(val reps: String?, val weight: String?, val leftWeight: String? = null)
data class SetLoadInput(
    val kind: SetKind, val done: Boolean, val reps: String?, val weight: String?,
    val unit: WeightUnit, val leftWeight: String? = null, val rpe: Double? = null, // rpe 不参与
    val dropset: List<DropSegment>? = null,
)
data class MoveVolumeInput(
    val key: String, val typeTag: String?, val exetype: String,
    val currentWeight: Double?, val singleSide: Boolean = false, val oneSide: Boolean = false,
    val cardioFlag: Boolean = false, val sets: List<SetLoadInput>,
)
data class VolumeSummary(val totalVolumeKg: Double, val perCategoryKg: Map<String, Double>, val donePercent: Double)

object VolumeCalculator {
    fun setVolumeKg(set: SetLoadInput, ctx: MoveVolumeInput, compatibilityJs: Boolean = true): Double
    fun moveCompletedVolumeKg(move: MoveVolumeInput): Double          // 对应 CaculateOneMoveVolume（仅 done 非热）
    fun workoutVolume(movements: List<MoveVolumeInput>, includeUnfinished: Boolean): VolumeSummary
    // 推荐 UI 直接消费的实时容量：已完成总容量 + 计划总容量分开命名，避免原界面 c 与 n 混淆
    data class LiveHeaderVolume(val completedDisplayKg: Int, val plannedTotalKg: Double)
    fun liveHeaderVolume(movements: List<MoveVolumeInput>): LiveHeaderVolume
}

// ---------- PR（推荐净室语义 + 可选原行为对照） ----------
enum class PrMetric { MAX_WEIGHT_KG, MAX_ONE_RM_KG }
data class PrRecordCandidate(
    val exerciseKey: String, val metric: PrMetric, val valueKg: Double,
    val achievedSetIndex: Int, val workoutDate: String, val isSuperSet: Boolean,
)
data class PrPolicy(
    val excludeWarmup: Boolean = true,          // 净室推荐 true；复刻原 insertBundlePR 时传 false
    val requireDone: Boolean = true,            // 净室推荐 true；复刻超级组原行为时需另行开关
    val lbsToKgFactor: Double = 0.4532,
    val truncateMaxWeightToInt: Boolean = false, // 净室推荐 false；复刻原表传 true
    val oneRmFormula: String = "EPLEY_0333_SPECIAL_1REP", // 对应 4121 R；另可选 4106 或工具页混合公式
)
object PrCalculator {
    fun extractWorkoutPrCandidates(movements: List<PrWorkoutMoveInput>, date: String, policy: PrPolicy = PrPolicy()): List<PrRecordCandidate>
    // 给定历史已确认纪录（不含当天或含当天但按 date 升序处理），判定当天哪些候选刷新历史最高，用于写入 Room PR 表或即时徽标
    fun findNewPrsOnDate(
        historyBeforeOrOnDate: List<PrRecordCandidate>, todayCandidates: List<PrRecordCandidate>, date: String,
    ): List<PrRecordCandidate>
}
```

### 5.2 可选 Rust 纯函数签名（若需要与 Kotlin 做基准/差分对照）

```rust
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum RmFormula { NscaBaechle, Brzycki, Epley, Lander, Lombardi, Mayhew, OConner, Wathan }

#[derive(Debug, Clone)]
pub struct RmPrediction {
    pub blended: Option<f64>,
    pub formulas: Vec<(RmFormula, Option<f64>)>, // None 表示 JS null/NaN 分支
    pub percentages: Vec<(u32, u32, f64)>,        // (pct, reps, weight)
}

pub fn calc_rm_formula(formula: RmFormula, w: f64, n: f64) -> Option<f64>;
pub fn predict_blend_one_rm(weight: &str, reps: &str) -> Option<RmPrediction>;
pub fn epley_one_rm(weight: f64, reps: f64, decimals: u32) -> f64;

#[derive(Debug, Clone)]
pub struct PlateSetupInput {
    pub move_weight: f64,
    pub bar_weight_in_unit: f64,
    pub raw_inventory: Vec<f64>,
    pub is_lbs: bool,
    pub is_dumbbell: bool,
}
#[derive(Debug, Clone)]
pub struct PlateSetupOut {
    pub target_per_side: f64,
    pub per_side_plates: Vec<f64>,
    pub actual_weight: f64,
    pub cannot_make_weight: bool,
    pub bar_exceeds_weight: bool,
    pub suggested: Vec<(f64, u32)>,
}
pub fn calculate_plate_setup(input: &PlateSetupInput) -> PlateSetupOut;
pub fn create_subsets(plates: &[f64], target: f64) -> Vec<f64>;

pub fn set_volume_kg(reps: f64, weight: f64, is_lbs: bool, kind_flags: u32, current_weight: f64, left_weight: f64, dropset: &[(f64, f64)]) -> f64;

#[derive(Debug, Clone)]
pub struct PrCandidateOut { pub exercise_key: String, pub is_max_1rm: bool, pub value_kg: f64, pub set_idx: usize, pub is_super_set: bool }
pub fn extract_pr_candidates(movement_sets: &[PrSetInput], policy: PrPolicyInput) -> Vec<PrCandidateOut>;
```

> 建议 #31 落地时：**Rust 不进入片重/RM/单组容量的同步热路径**（跨 FFI 开销不划算，且 ADR-0002 已限定 Rust 只服务 `AdaptiveEngine`）。若后续 `AdaptiveEngine` 内部要复用 `epley_one_rm` 做强度调整，可直接在 Rust crate 内调上面的纯函数，无额外 UniFFI 往返。

---

## 6. 单元测试用例表（含边界值，可直接移植 Kotlin/Rust）

下列期望值均已通过「原 JS 离线模块 vs 自研参考实现」差分核对（容差为 `0` 对字符串结果，浮点求和容差 `1e-9` 内）。Kotlin 测试注意：JS `toFixed` 用精确二进制浮点半进位（如 `20.51 - 20.5` 的浮点尾差），不要直接用十进制 BigDecimal 四舍五入去断言原兼容模式的 `0.01` 边界布尔值（净室模式若改用 BigDecimal 应显式固定十进制规则并改写该边界预期）。

### 6.1 RM 测试表

| ID | 输入 `(weight, reps)` | 期望结果（兼容原 `6552` 模式） | 覆盖点 |
|---|---|---|---|
| RM-01 | `("100", "5")` | `blended="115.18"`；8 公式依次为 `116.65, 112.50, 116.65, 113.71, 117.46, 119.01, 112.50, 116.58`；23 档中 1RM 行为 `115.2`、5RM（第 5 档 p=87）为 `100.2` | 混合加权、NSCA 双权重、23 档舍入 |
| RM-02 | `(100, 1)` | `blended="100.00"`；NSCA=`100.00`（唯一 n=1 特判）、Brzycki=`100.00`、Mayhew=`108.86` | 1 次力竭时 `0.99` 因子使加权和 <100 后被 `max(w,·)` 兜底 |
| RM-03 | `(100, 10)` 与 `(100, 11)` | `n=10` 时 NSCA=`133.30`；`n=11` 时 NSCA=`138.17`（切指数分支）；`n=10` 时混合=`131.38` | NSCA `n<=10` / `n>10` 分段边界 |
| RM-04 | `(100, 37)` | Brzycki 返回 `"Infinity"`；`blended="Infinity"` | Brzycki `37-n` 除零与 Infinity 进入混合均值不被过滤 |
| RM-05 | `(100, 40)` | Brzycki=`"100.00"`（负值被 `max(w,·)` 兜回）；混合=`184.45` | 越过极点后的负值兜底 |
| RM-06 | `(100, 101.3/2.67123)`（`n≈37.9226049422925`） | Lander 返回 `"Infinity"`；混合=`"Infinity"` | Lander 分母 `101.3-2.67123n` 极点 |
| RM-07 | `(100, 30)` | Brzycki=`"514.29"`，但混合=`"202.79"` | 高 reps 无上限保护导致单公式畸高（供产品决定是否加软提示） |
| RM-08 | `(0, 5)`、`(100, 0)`、`("abc", 5)`、`("", 5)` | `predict` 返回 `null`（原页面不更新 `state.oneRM`，继续显示 `rm_calu_hints`） | JS 真值门控 `c && s` |
| RM-09 | `("1.2345", "3.7")` | 各公式 `1.39,1.33,1.39,1.35,1.41,1.43,1.35,1.38`；混合 `"1.37"` | 小数次数与小数重量精度 |
| RM-10 | `4106.oneRM(100, 1)` 与 `4121` PR 的 `R(100, 1)` | `4106` 返回字符串 `"103.3"`；`4121 R` 返回数字 `100`（拼串后为 `"100"`） | 同名不同口径的 1 次差异 |

### 6.2 杠铃片测试表

（表内数值除注明外均为目标单位原值，`suggestedPlates` 元素为 `(weight, count)`。）

| ID | 输入摘要 | `T` | `plateAry` | `actualWeight` | `cannot` | `barExceeds` | `suggested` |
|---|---|---|---|---|---|---|---|
| PL-01 | `W=100, bar=20kg, unit=kg, barbell, 默认kg库存` | 40.0 | `[20, 20]` | 100 | false | false | `[]` |
| PL-02 | `W=63.3, bar=20kg, 默认kg库存` | 21.65 | `[20, 1.25]` | 62.5 | true | false | `[(1, 2)]`（补 2 片 1kg） |
| PL-03 | `W=60, bar=20kg, 库存=[1.25×2,2.5×2,5×2]` | 20.0 | `[5, 2.5, 1.25]`（每侧和 8.75） | 37.5 | true | false | `[(20, 2)]`（理想标准单侧方案含 1 片 20kg，需物理总数 `1×2=2` 片而库存 20kg 为 0，故建议补 `20×2`） |
| PL-04 | `W=50, bar=20kg, 空库存` | 15.0 | `[]` | 20 | true | false | `[(15, 2)]` |
| PL-05 | `W=10, bar=20kg`（杆超重） | 0 | `[]` | 20 | **false**（注意不因杆超重置 cannot） | **true** | `[]` |
| PL-06 | `W=20, bar=20kg`（恰等杆重） | 0 | `[]` | 20 | false | **false**（严格 `>`） | `[]` |
| PL-07 | `W=220, bar=45lbs, unit=lbs, 默认lbs库存` | 87.5 | `[35, 25, 25, 2.5]` | 220 | false | false | `[]` |
| PL-08 | `W=200, bar=20kg`（`barUnit=kg` 转 `unit=lbs`） | `77.93468667255075` | `[35, 35, 5, 2.5]` | `199.1306266548985`（显示 `199.1`） | true | false | `[(25, 2)]` |
| PL-09 | `W=30, bar=5, dumbbell, 原始库存=[2.5×8, 5×8]`（除以 sleeveCount=4） | 12.5 | `[5, 5, 2.5]` | 30 | false | false | `[]` |
| PL-10 | 每侧目标 `T=20.509` vs `T=20.51`，可用片能凑 `M=20.5` | `20.509` / `20.51` | 凑到 `20.5` 的组合 | — | `false` / `true`（二进制差 `0.01000000000000156`） | false | 按 `cannot` 决定 |
| PL-11 | DP 非贪心与最少片数：`createSubsets([10,6,6],12)`；`createSubsets([15,10,10,5],15)` | — | 分别返回 `[6,6]`（重 12 优先）与 `[15]`（同重 15 时 1 片最少） | — | — | — | — |
| PL-12 | 单位切换缓存：`100kg` 首次切 lbs -> 再切回 kg | — | lbs 值 `parseInt(100/0.45)=222`（带缓存）；切回 kg 恢复原值 `100` | — | — | — | — |

### 6.3 容量与 PR 测试表

**容量**（见 §3.5 全量 10 组已核实数值；Kotlin 断言建议 `abs(got - exp) < 1e-9`）：
- 核心必测断言：热身组 `setType="热"` 排除；`setType="递"` 与 `dropset[]` 都计入；`oneSide` 乘 2 与 `singleSide` 加 `left_weight` 区别；`rpe` 从 `6` 改到 `10` 容量完全不变；`s=true` 时 `CV` 计未完成组而 `oneMoveVol` 恒不计；小数舍入按「子段先舍 -> 父项舍 -> 累加后再舍 -> 单动作/整课末舍」链条核对（可用 `reps=7.7, weight=33.33 lbs` 用例防「合并一次四舍五入」的错误实现）。

**PR（模块 `4121` 原行为复刻测试）**：

| ID | 场景与输入 | 期望 `prtables` 行（`type, value字符串, setidx, issuperset`） | 期望徽标 Map（`fetchPR`） | 覆盖点 |
|---|---|---|---|---|
| PR-01 | 仅一条非热身组 `220 lbs × 1 rep, done=true`（索引 0） | `MaxOneRM, "99.704", setidx=0, 0`；`MaxWeight, "99", setidx=0, 0` | 当天 `MaxWeight` 徽标 `{value:99, setidx:0}`；`MaxOneRM` 徽标 `{value:99.704}` | lbs 折 `.4532` 后 `parseInt` 截断为 99；`reps=1` 时 `R` 返回未截断浮点 `99.704`；**UI 层用 `99` 比对组上 `"220"` 故重量.PR 徽标不显示** |
| PR-02 | 组0 热身 `setType="热", 150kg×5, done=true`；组1 正式 `120kg×5, done=true` | `MaxOneRM, "175", setidx=0`；`MaxWeight, "150", setidx=0` | 当天两徽标值分别为 175、150 | 原 `insertBundlePR` **把 done 的热身组算进 PR**，并压过正式组；`150*1.1665` 经 `toFixed(1)`+`Math.max` 变整数串 `"175"` |
| PR-03 | D1(12-20) `100kg×3`；D2(12-22) 同样 `100kg×3`；D3(12-24) `105kg×3`（均已 `done=true`） | 表内仅 4 行：D1 `("MaxOneRM","110",0)`、`("MaxWeight","100",0)`；D3 `("MaxOneRM","115.5",0)`、`("MaxWeight","105",0)`；**D2 无新插入行** | 查询 D1：weight=`100`、1RM=`110` 徽标在；查询 D2：`{}` 两徽标皆无；查询 D3：weight=`105`、1RM=`115.5` 徽标在；再回查 D1：D1 的旧徽标仍在 | 稀疏里程碑表（同值不重复 INSERT）；徽标是「当天创下的新高」，平纪录当天无徽标，后来被破不抹历史当天徽标 |
| PR-04 | 同 PR-03 基础上，在 D3 之后 D4 又保存一条 `value` 曾与历史某行相同的重量但改动了当天 `setidx` | 触发 `insetPR` 的 UPDATE 分支（按 `datestr+key+type+issuperset` 更新当天行） | 当天 `E[key]` 的 `setidx` 可能随 UPDATE 改变 | 验证 `insetPR` 不是普通 `INSERT OR REPLACE` |
| PR-05 | 超级组 `moves[v][E]` 内子动作 `weight=100, reps=5`，其中某子动作未 `done`（`sets` 为对象非数组） | 即使未 `done` 也按 `v` 为 `setidx` 写 `issuperset=1` 的行 | 只有 `fetchPR` 查询 `t.moves[0]` 覆盖到的子动作 key 进入徽标 Map | 超级组 PR 不查 `done` 且 `setidx` 用外层 `v` |

净室推荐口径（`PrPolicy` 默认）的独立验收用例（与上面复刻模式分开建测试类，避免混测）：
- 同一正式组数据下，`excludeWarmup=true` 时 PR-02 的 `MaxWeight` 应为正式组 `120`、索引 `1`（不受热身 150 影响），`MaxOneRM` 也应来自正式组。
- `truncateMaxWeightToInt=false` 时 `102.5kg` 创纪录存 `102.5` 而非 `"102"`，UI 徽标判定直接用 `setIndex == record.achievedSetIndex && record.workoutDate == date` 关联候选（不要拿数值转字符串与重量文本比对），lbs 组按统一 kg 比较即可正确亮徽标。

---

## 7. 复现与原始资料位置

- 原始切分模块（只读）：`/Users/jwj/dev/Work Buddy/逆向大法/work/xunji/modules/<moduleId>.js`（本报告引用：`6551, 6552, 2388, 5914, 430, 431, 429, 4255, 4221, 4226, 5034, 5035, 5036, 5037, 5038, 5053, 5059, 5060, 6453, 6731, 4106, 4107, 2545, 4091, 4121, 5247, 6161, 5825, 5828, 5351, 5506, 5263, 6235, 6731`）。
- 本机差分验证中间产物（不入 git、不上传）：`/Users/jwj/dev/Work Buddy/逆向大法/work/xunji/rm-plates-volume/`
  - `node_oracle.js`：离线 Metro 模块加载器 + 内存 SQL 桩；
  - `clean_ref.py`：净室 Python 参考实现（即提交到本分支 `.verify.py` 的主体）；
  - `verify_against_oracle.py`（2184 个非 PR 差分用例）与 `verify_pr_oracle.py`（60 组多日 PR 场景）：本机实测均 `0 mismatches`。
- 自包含验证脚本：[`docs/research/xunji-rm-plates-volume.verify.py`](./xunji-rm-plates-volume.verify.py)，仅依赖 Python 3 标准库，直接运行即可执行全部内置单测。
