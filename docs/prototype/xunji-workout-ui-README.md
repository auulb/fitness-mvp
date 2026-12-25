# PROTOTYPE：增强跟练页交互原型说明（Wayfinder 地图 #22 / 原型票 #32）

> **一次性原型代码，非生产实现。** 全部代码位于 `app/src/main/java/com/fitness/app/prototype/`，宿主为独立 `PrototypeWorkoutActivity`，不触碰主线 `WorkoutSessionScreen`、不读写 Room、不依赖登录/后端。对应原型问题：「增强后的跟练页看起来、用起来是什么手感？」

## 一键运行

构建（使用 JDK 17）：

```bash
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home ./gradlew :app:assembleDebug
```

安装并打开（模拟器或真机；debug 包名为 `com.fitness.mvp.debug`，不会覆盖正式包 `com.fitness.mvp`）：

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb root   # 模拟器已 root；非导出 Activity 需要 root 权限通过 adb 拉起
# 变体 A（默认）
adb shell am start -n com.fitness.mvp.debug/com.fitness.app.prototype.PrototypeWorkoutActivity --es variant A
# 变体 B / C 直接指定；也支持 mode=minimized 或 mode=plates 直接进入特定状态截图
adb shell am start -n com.fitness.mvp.debug/com.fitness.app.prototype.PrototypeWorkoutActivity --es variant B
adb shell am start -n com.fitness.mvp.debug/com.fitness.app.prototype.PrototypeWorkoutActivity --es variant C
```

- 屏幕最下方**黄黑胶囊**为原型专用切换条：`◀` / `▶`（或点中间文字）循环切换 A/B/C，物理/外接键盘左右方向键也可切换。
- 三个变体**共享同一份内存训练状态**：在 A 里把第 3 组改成 85kg 或勾掉一组，切到 B/C 立刻看到同一份结果，方便对比不同布局看同一状态的手感。

## 三个结构变体

| 变体 | 核心结构 | 适合人群 / 手感假设 |
|---|---|---|
| **A · 手账表格流** | 紧凑示范缩略条 + 全组行内表格（类型/重量×次数/RPE/备注同行编辑）+ 底部常驻工具坞与「完成本组」主按钮 | 一眼看全所有组、改数不用进弹窗；信息密度最高 |
| **B · 当前组舞台** | 大 Lottie 示范（角标叠容量与 1RM）+ 已完成组时间线胶囊 + 当前组聚焦大卡（三段类型开关、54dp 大圆钮步进、RPE 色阶横排） | 手汗/大字号/单手操作；示范动作视觉权重最大，当前组最聚焦 |
| **C · 数据驾驶舱** | 顶部 3 仪表卡（实时容量 / 当前 1RM / 可点击切换正倒的计时表盘）+ 全训练动作卡堆叠与两列组块网格 + 选中组底部常驻编辑坞 + 右侧竖排「杠铃片抽屉」拉手 | 全局掌控感最强；所有动作一屏纵览；非当前动作 Lottie 冻结不耗帧（性能约束示范） |

## 共同验证的组件与规则（对齐 #30 权益与 #31 模型口径）

1. **组类型**：`热身 / 正式 / 递减`；A 点类型胶囊循环切换，B 用三段分段开关直选，C 在底部编辑坞切换；递减组展开递减子段编辑（0/1 子段增删与加减重）。
2. **组备注**：A 行内展开输入框，B 折叠展开输入区，C 在底部编辑坞常驻输入框。
3. **实时容量 / 1RM**：容量只算 `done && 非热身组`（含递减段，实时变化）；1RM 统一 Brzycki 口径。
4. **杠铃片计算抽屉**：`ModalBottomSheet`，支持杆重档位（20/15/10/7.5kg）、目标重量步进与快选、按奥林匹克色标绘制的单侧挂片示意图、无法精确凑整提示，及「回填当前组重量」。底层为自研 0/1 子集和 DP（同重量最少片数）。
5. **正/倒双计时**：倒计时（自动休息联动、+15s/重置/暂停/跳过）与正计时（到提醒线后继续计时并提示「已超目标·继续计时」，回应训记「提醒后继续计时」诉求）可切换。
6. **最小化悬浮与后台通知形态**：点顶部「最小化」或返回键 → 进入模拟首页/后台示意视图：① 顶部 App 内计时胶囊（点击恢复跟练）；② 常驻通知栏卡片示意（对应 `setUsesChronometer` 免每秒唤醒刷新方案）；③ 可选系统级悬浮球示意（Pro 开关）。
7. **Free / Pro 视角切换（#30 跟练中不弹付费窗红线）**：顶部右侧 `Pro 视角 / Free 视角` 胶囊可切。在 Free 视角下点击 RPE 或递减组或系统悬浮球，只会出现顶部轻提示条，绝不弹付费窗打断训练。
8. **Compose 性能约束**：最小化时 Lottie `isPlaying=false`；变体 C 中非当前动作的 Lottie 冻结；组列表全部惰性/轻量渲染，未展开抽屉不渲染。

## 拍板后的归宿（Wayfinder prototype 规则）

- 用户在 #32 选定主变体（或跨变体拼合元素，例如「用 B 的聚焦大卡 + A 的底部常驻工具坞」）后，主会话把决议与原型分支链接写回 #32 并关闭。
- 后续正式 Compose 页面在 `feat/xunji-*` 实施分支按生产标准重写（Room Flow、ViewModel、`elapsedRealtime` 锚点计时、单测），原型分支仅作为设计一手来源保留，不直接合入主干。
