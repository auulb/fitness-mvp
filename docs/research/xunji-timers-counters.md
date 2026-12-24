# 训记组间休息、正倒计时、最小化悬浮与语音播报实现解剖
> 票据：《【Research】训记组间休息、正倒计时、最小化悬浮与语音播报实现解剖》（#24）
> 样本：训记 Android `com.trainnote.rn` v7.0.336（versionCode 1036，targetSdk 34，minSdk 26），纯静态研究。
> 净室声明：下文只提取功能逻辑、状态机、时序与参数公式；Kotlin/Compose 代码、文案与 UI 均须自研，不搬运训记代码/素材/文案。
> 证据标注：**【实证】**=JS 模块或 ASC DEX 反编译直接可见；**【推断】**=结合 Android 平台语义作出的合理推断。中间产物目录：`work/xunji/timers-counters/`（本机保留、不入 git）。

## 0. 结论速览
1. **计时器实为三套独立实现**，不是同一个状态机换皮肤：休息倒计时组件（模块 `4318`）、`clockwise*` 正计时器弹窗（模块 `4339`）、点组计时图标打开的组计时器（模块 `5362`+状态机 `5363`+工具 `5364`）。顶层训练总时长另有 `FullTimer`。
2. **`clockwise` 即“正计时”（顺时针累加）**，由设置 `default_timer`（“休息计时器类型”：倒计时 `false` / 正计时 `true`，默认 `false`）驱动；提醒只发一次通知/提示音，计时本体继续累加，不停表。
3. **时间校准双轨制且混用 `Date.now()` 墙钟**：
   - `4318` 前台靠 `setInterval(1000)` 累减，退后台冻结 UI 更新并记录 `tobackground=Date.now()`，回前台用“后台剩余 − 后台墙钟秒差”一次性校准；若已在后台超时，置 `finishedInBackground` 抑制二次响铃。
   - `4339` 与 `5363` 直接用 `Date.now() - 锚点` 计算秒数，本身不依赖累加；但 `Date.now()` 会被用户改时间/NTP 跳变干扰，不符合韧核 `SystemClock.elapsedRealtime()` 不漂移红线。
4. **Android“最小化悬浮”有三种不同载体**，必须区分：
   - **RN 内浮层**（`4318`、`4339`、`5362` 各自的 `minimal`/`minimized`）：只在 App 内可见，其中 `4339` 正计时器的最小化就是 App 内底部胶囊，`clockwiseAndroidPending` 文案已明言 Android 后台增强未做。
   - **WindowManager 系统悬浮窗**（原生 `CountdownOverlayModule`，`TYPE_APPLICATION_OVERLAY=2038`）：仅用于**休息倒计时切后台**（`!isTimer`），App 内反而隐藏；原生 `CountDownTimer` 自行每秒刷 TextView，不走 RN bridge。
   - **前台 Service + 常驻通知**（`react-native-background-actions` 的 `RNBackgroundActionsTask`）：由 `4318` 在 Android 启动 HeadlessJS 循环 `veryIntensiveTask` 兜底计时与到点响铃/振动，常驻通知 `id=92901` 显示 `倒计时:{seconds}`。
5. **语音播报分两条线，普通力量组间休息不用 TTS**：
   - **普通组间休息/到点提醒**：用预录音效（`react-native-sound` 加载 `alert.mp3`、`alarm2_enhance.wav`、`alarm3.wav`、`click.mp3`）+ 最后 5 秒 `clickSound` + 定时推送自定义铃声；TTS 完全不参与。
   - **`VoiceSpeech` 语音播报模式**：走**系统 TTS**（`react-native-tts` → `net.no_mad.tts.TextToSpeechModule` → `android.speech.tts.TextToSpeech`），且官方弹窗明确“只适合自重动作使用”。触发靠**预排好的 Promise 队列 + 固定 `setTimeout(1000/2000/2500ms)` 等待**，不是 TTS `onDone` 回调驱动。
6. **权限/保活偏弱且存在合规隐患**：`POST_NOTIFICATIONS` 在常规休息链路未见运行时申请（推送库 Android 配置 `requestPermissions:false`，原生 `requestPermissions()` 只拉 FCM token）；悬浮窗权限有专门设置页与 `ACTION_MANAGE_OVERLAY_PERMISSION` 跳转；**未申请电池优化白名单**（Manifest 与业务 DEX 均无 `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`），只在 UI 弹橙色提示气泡并打开公众号长文教程；精确闹钟声明了 `USE_EXACT_ALARM` + `SCHEDULE_EXACT_ALARM(maxSdkVersion=32)`。

---

## 1. 模块与 Java 类映射（交叉验证索引）
| 角色 | JS 模块 / 文件 | 原生类 / 库 | 关键证据 |
| --- | --- | --- | --- |
| 词包词条 | `zh-CN.json`、`429/430/431.js` | — | `clockwiseTimerTitle`（正计时器）、`clockwiseAlertAt`、`clockwiseAlertKeepsRunningSuffix`、`clockwiseLiveStatus`、`clockwiseAndroidPending`、`clockwiseAutoTimer`、`manuallyStartRestTimer`、`VoiceSpeech`、`countdown_*` |
| 训练主页面容器 | `4221.js` | — | 持有 `countdown`（模块 `4318`）、`I.default`（模块 `4339`）、`voiceSystemSetting`（模块 `5290`）、`Speakers`（模块 `5291`）引用；`onTimer`、`onTimerFinish`、`onDone`、`onManullyRestTimer` |
| 休息倒计时器（默认） | `4318.js` | — | 倒计时/动作正计时弹窗、拖拽最小化、`bk()`、`veryIntensiveTask()`、`stateChange()`、`perform()`、`reset()`、`caculateTime()` |
| `clockwise*` 正计时器 | `4339.js` | — | `getElapsedSeconds`、`scheduleAlert`、`onMinimal`、`clockwise*` 文案渲染 |
| 组计时器（点组计时图标） | `5362.js`、`5363.js`、`5364.js` | — | 监听 `Timer_SetClock_open`；`TimerStateManager`；`getTimerConfig`；`countUpAlertSeconds` |
| 手动开始休息入口 | `4255.js` | — | 长按/菜单项 `manuallyStartRestTimer` → `props.onManullyRestTimer(t)` |
| 正计时/倒计时总开关设置 | `6725.js`（settings schema） | — | `default_timer`、`default_auto_timer`、`default_android_countdown_overlay` 等默认值 |
| 安卓悬浮窗设置页 | `6414.js`、`5914.js` | — | 路由 `AndroidCountdownOverlayPage`，权限检查/跳转、样式与渲染档位切换 |
| 悬浮窗桥接层 | `4335.js` | `NativeModules.CountdownOverlayModule` | `showCountdown`、`hideCountdown`、`checkPermission`、`openPermissionSettings`、`resetPosition` |
| 悬浮窗原生实现 | — | `com.trainnote.rn.CountdownOverlayModule`（含 `$1`、`$2` 内部类） | `WindowManager`、`CountDownTimer`、`Settings.canDrawOverlays`、`SharedPreferences("countdown_overlay_prefs")` |
| 前台 Service 桥接 | `4327.js`、`4328.js` | `com.asterinet.react.bgactions.BackgroundActionsModule`、`RNBackgroundActionsTask` | `RNBackgroundActions.start/stop/updateNotification` |
| 后台原生超时器 | `4334.js` | `com.ocetnik.timer.BackgroundTimerModule` | `4318` 中 `J(ms)` sleep 助手底层用它而非纯 JS `setTimeout` |
| 本地定时通知 | `4336.js`（JS API）、`4330.js`（频道常量） | `com.dieam.reactnativepushnotification.*`（`RNPushNotification`、`RNPushNotificationHelper`） | `localNotificationSchedule` → `AlarmManager`；频道 `android-xunji-chanel` |
| TTS 桥与原生模块 | `5021.js` | `net.no_mad.tts.TextToSpeechModule`（`TextToSpeechPackage`） | `TextToSpeech`、`speak(text, QUEUE_FLUSH, params, id)`、`AudioManager` |
| 预录音效与播放 | `0.js`（全局 `g.playDouble`）、`414.js`（App 初始化 `audio()`） | `react-native-sound`（`Sound` + `MAIN_BUNDLE`） | `setCategory("Playback", true)`、`new Sound(...)`、`playDouble` |
| 语音设置弹窗 / 语音训练编排 | `5290.js` / `5291.js`、跟练子流程 `5282.js`、HIIT `5020.js`、`6151.js` | — | 自重循环播报脚本与里程碑提示词 |

---

## 2. `clockwise*` 自动/手动休息、倒计时与正计时（提醒后继续计时）
### 2.1 入口与触发条件【实证】
- **打勾自动弹出休息计时**：`6725.js` 中 `default_auto_timer`（以及同义 `auto_timer`）`default: true`（“打勾时是否弹出计时器”）。
  - `4221.js` `onDone` 完成分支末尾：`d && this.props.default_auto_timer && this.onTimer({moveidx:e, setidx:t, superIdx:void 0, cor:{...u, from:"agent"}})`（`d` 为本组打勾置 `done=true`，前置分支中另有 `rest_seconds` 判断逻辑）。
  - `onTimer` 当 `cor.from === "agent"` 时不走 `Timer_SetClock_open` 事件，而是直接调用 `n.countdown.perform({options:{moveidx, setidx, title: 动作名+(setidx+1), isTimer:v, key, superIdx, pageX, pageY, isWarnUp:S, exetype, hasAcc}, time:m})`：
    - `isWarnUp`：组类型 `"热"` 或超级组热身映射时取 `warn_restTime`，否则取 `restTime`；缺省回退 `60`（`getRestTimeV2` 中 `parseInt(s||60)`）。`4318` 中另有历史遗留 AsyncStorage `autotimer_<key>` 缺失时写 `90` 的逻辑，但随后又被 `k.restTime >= 0 ? parseInt(k.restTime)||60` 覆盖。
    - `options.isTimer`（变量 `v`）在本组件中代表**动作正计时模式**（`isTimer` 类动作或 `cardio`/`record`/`stretch` 且未开 `timerIsCountDown`），**不是** `clockwise` 休息正计时模式。
    - 已连接手表时（`watchId`/`isAndroidWatchOn`）且 `v` 为真会弹“请在手表上完成本组倒计时/记录训练时间”提示，不在手机弹窗计时。
- **手动开始休息计时**：`4255.js` 菜单项 `label: manuallyStartRestTimer` → `props.onManullyRestTimer(t)`；`4221.js` `onManullyRestTimer` 同样转发到 `n.onTimer({..., cor:{from:"agent"}})`。因此手动路径与打勾自动路径共用 `countdown.perform`，区别是**手动不受 `default_auto_timer` 开关拦截**，并会先 `g.vb()` 触觉反馈、`onTimerShouldDone` 时把该组标为 `done=true`。
- **组计时图标点击**：`onTimer` 中 `cor.from !== "agent"` 时改为发送事件 `Timer_SetClock_open` → 由模块 `5362` 的 `open` 监听并打开 `5363` `TimerStateManager` 计时器。它的模式由 `getTimerConfig` 的 `isCountDown = (movement.timerIsCountDown === true)` 决定，并支持 `countUpAlertSeconds`（依次读 `count_up_alert_seconds`、`countUpAlertSeconds`、`timer_alert_seconds`、`timerAlertSeconds`、`alert_seconds`、`alertSeconds` 或动作同名键，正计时且未配置时回落 AsyncStorage `alert` 默认 `60`）。

### 2.2 `default_timer` 与 `clockwise` 正计时器（模块 `4339`）【实证】
- `4221` 初始 `reverseTimer: false`；`initTimer` 从 AsyncStorage `default_timer` 读取 `"true"===e` 写入 `reverseTimer`。渲染 `a.countdown` 时：`reverseTimer` 为真且无手表时渲染 `I.default`（模块 `4339`，正计时器），否则渲染 `M.default`（模块 `4318`）。另有 `onSwitchBackToCountDown` 可在计时中途把 `reverseTimer` 切回 `false` 并重新 `perform({time:a, options:{...t, isTimer:false}})`。
- **状态与计时公式**（`4339`）：
  - `state = {time, label, start, startTime, endTime, visible, autoTimer, pageType(timer=0/setting=1), currentAlert, minimal, scale, title, isTimer}`。
  - `perform({time:t, options})`：若 `state.minimal === true` 直接 `return`（**最小化状态下调用 `perform` 不会重新打开/重置弹窗**，手动点休息也会无效）；若已在计时 `state.start` 则停止计时并回调 `onFinish({options, time:state.time})`；否则设 `startTime = Date.now() - 1000*f`（`f` 为传入初始秒数，默认 0）、`isTimer = options.isTimer`。
  - `getElapsedSeconds() = max(0, floor((Date.now() - state.startTime)/1000))`；前台 `setInterval(1000)` 每跳直接把 `time` 设为该差值，所以**天然按时间戳差值计时**。
  - 显示格式 `R(t)`：`MM:SS`（超过 1 小时为 `H:MM:SS`）。标题默认 `clockwiseTimerTitle`（正计时器）或传入的 `options.title`。
- **提醒后继续计时**：
  - `getAlertSeconds() = max(0, parseInt(currentAlert) || 60)`（注意 `B(t,60)` 只对 NaN 用默认值 `60`，`0` 会被保留为 `0` 表示关闭提醒，对应 `clockwiseAlertOff` 未设置提醒）。
  - `scheduleAlert(elapsed)`：先 `cancelLocalNotification({id:"123"})`，若提醒秒数 `o > 当前已过秒数 t`，排一条 `localNotificationSchedule`，`date = Date.now() + 1000*(o - t)`，`id:"123"`，文案为 `clockwiseTimerNotification`（“您的{title}计时时间到了…”）或 `clockwiseRestNotification`（休息提醒）。**注意 `4339` 此处未传 `channelId` 与 `soundName`**（依赖系统默认渠道回退）。
  - 计时循环从不因提醒停止，也没有在提醒后清零；`clockwiseAlertKeepsRunningSuffix` / `clockwiseKeepsRunning`（“提醒后计时会继续运行”）只是提示文案，与行为一致。
  - 设置页可修改 `currentAlert`（`onChangeAlert`/`clockwiseAlertPlaceholder`/`clockwiseRestAlertSetting`/`clockwiseTimerAlertSetting`），`onFinishSetting` 把 `alert` 写入 AsyncStorage 并重排通知、更新 iOS Live Activity。
  - **`clockwiseAutoTimer` 复选行**：在设置页底部显示（`state.isTimer` 为真时不显示该行），切换 `autoTimer` 并把 `"auto-timer"` 写入 AsyncStorage（`getAutoTimer` 中 `null` 默认 `true`）。但**在当前 `4339` 与 `4318` 代码里，`state.autoTimer` 均未被用于控制开始/完成逻辑**（`4318` 真正读取的是 Redux `props.default_auto_timer`）——属于历史遗留 UI/存储状态，净室实现不应再保留两套同名开关。
- **`clockwiseLiveStatus`（“后台计时已开启”）与 `clockwiseAndroidPending` 的真实含义**：
  - `clockwiseLiveStatus` 只是弹窗内固定渲染的绿色小圆点状态胶囊文本，**不是**根据 Service/后台任务运行状态动态计算的状态。
  - `clockwiseAndroidPending` 文案为“当前保持前台和悬浮最小化计时，安卓后台增强后续支持。”——实证吻合：Android 下 `4339` 只跑前台 `setInterval` + 到点系统通知，后台没有为它启动 `RNBackgroundActions` 前台服务（`bk` 仅存在于 `4318`）。
  - `clockwiseIosSupport`（锁屏、灵动岛、小组件、Apple Watch）对应 `4339` 中显式 `if (Platform.OS === "ios")` 包裹的 `LiveAct` / `syncLockTimeWidgetState` / `EndAct` 调用（`4333.js` 也再次硬编码 iOS 检查）。

### 2.3 组计时器 `5362/5363` 的正倒计时与到秒提醒【实证】
- `TimerStateManager` 用三个锚点字段驱动 `prepare`（默认 `prepare_times=5`）→ `clock`（默认 `clock_times=60`）→ 可选 `rest`（默认 `rest_times=30`）阶段流转：
  - 倒计时：`remaining = max(0, original - floor((now - anchor)/1000))`；`remaining <= 5 && > 0`（`shouldPlaySound`）每秒播 `g.clickSound`（`click.mp3`）；到 `0` 时由 `hasPlayedClockEndSound` 布尔锁保证只播一次 `g.playDouble()`。
  - 正计时：`elapsed = floor((now - anchor)/1000)`；`countUpAlertSeconds > 0 && !hasTriggeredCountUpAlert && prevClockTimes < alertSec && nowSec >= alertSec` 触发一次 `shouldAlert`（跨界比较防止单秒跳动漏报），UI 层 `handleCountUpAlert` 执行 `g.playDouble()` + `g.vb_light()` 轻振，随后计时继续。
  - 到点/结束事件 `TimerSetClock_done_or_skip` 回传 `trained_seconds`、`rest_seconds`（`getSkipData` 跳过时正计时传已累计 `clockTimes`）。
  - `scheduleCountUpAlert` 本地通知文案为“训练计时提醒 / 正计时已到 MM:SS，计时会继续运行。”（`id:"timer-set-clock-count-up-alert"`，`playSound:true, soundName:"default"`），但**开头硬编码 `if (Platform.OS === "ios")`**，Android 只依赖前台轮询到点发声。最小化是 RN 内 `panResponder` 拖拽胶囊（`minimized` 布尔切换）。

---

## 3. 切后台时间校准方式（时间戳差值 vs 累加）【实证】
| 实现 | 前台循环 | 后台期间 | 回前台校准 | 风险点 |
| --- | --- | --- | --- | --- |
| `4318` 休息倒计时 | `setInterval(1000)` 内 `setTime(state.time - 1)`；`cardioAccTime > 0` 时先减组间有氧 `cardioAccTime - 1`；`setTime` 首行检查 `o.isAppActive && o.mount && o.state.start`，非前台直接丢弃更新 | `AppState` 非 `active` 时记录 `tobackground = Date.now()`、`isAppActive=false`，调 `syncOverlayCountdown(t)`；JS interval 未显式清除 | `stateChange("active")`：先隐藏系统悬浮窗、重查悬浮窗权限；普通倒计时 `h = state.time - floor((Date.now()-tobackground)/1000)`；组间有氧 `c = cardioAccTime - 后台秒差`，若 `c<=0` 溢出到休息段 `l = state.time + c` | 前台 JS 卡顿期间按次数递减会少计时；回前台补偿一次性跳变；全用 `Date.now()` 非单调时钟；`tobackground` 多次后台/前台切换依赖 `n < startTime` 防御 |
| `4318` 后台超时分支 | — | 若后台已走完：前台循环在后台不写状态 | `h <= 0` → 置 `finishedInBackground=true`、结束 Live Activity、`bkStop()`、`removeAllDeliveredNotifications()`，再调 `setTime(h)` 走 `s<=0` 收尾并 `perform({cancelNotification:false,...})` 关表回调 `onFinish` | `finishedInBackground=true` 使 `setTime` 里 `o.finishedInBackground || g.playDouble(...)` 跳过前台二次响铃；但 `stateChange` 末尾同步把 `finishedInBackground` 置回 `false` 而 `setTime` 在 `setState` 回调中执行，存在状态复位时序竞争（实证代码如此）；`removeAllDeliveredNotifications()` 会清掉用户全部已展示通知 |
| `4339` 正计时器 | `setInterval(1000)` → `setTime(getElapsedSeconds())` | JS interval 在后台可能被节流或冻结，但公式只看 `Date.now()-startTime` | `stateChange("active")` 重新取 `getElapsedSeconds()` 并更新 iOS Live Activity | `startTime` 是墙钟时间戳；用户手动改系统时间或 NTP 跳变会直接改变显示值 |
| `5363` 组计时状态机 | `setInterval(1000)` 调 `updateTime()`，内部 `getElapsedSeconds(anchor, Date.now())` | 不主动更新 state，但 `5362.stateChange("active")` 立即 `updateTime()` | 同公式 `floor((now-anchor)/1000)`；锚点 `anchor` 为 `prepareStartTime + 1000*prepareTimes` 或 `startTime` | 同样基于 `Date.now()`；后台到点是否响铃取决于轮询是否执行或通知是否调度（Android 未排正计时提醒通知） |
| 前台 Service 兜底 `4318 veryIntensiveTask` | — | 进入循环时计算目标墙钟 `u = Date.now() + 1000*l`（`l` 为初始剩余秒），每次迭代 `w = ceil((u - Date.now())/1000)` | 前台 `4318` 自己再算一遍 | 服务循环自身也是墙钟差值，抗节流但不抗系统时间修改 |

补充两个容易漏掉的实证细节：

- `4318` 的 `delAlarm = function(){}` 与 `setAlarm = function(t,n,o){}` 均为**空函数占位**（可能曾有原生闹钟模块后被剥离）。真正调度系统闹钟的只有 `Y.localNotificationSchedule(...)`。
- `4318` 排通知时间为 `new Date(Date.now() + 1000*(E || this.state.currentAlert))`：因为 `E`（休息秒数，可能已加 `cardioAcc.time`）非零，实际几乎总是**休息结束那一刻**触发通知，而不是 `currentAlert` 提醒秒数。`currentAlert`（AsyncStorage `alert` 键）在 `4318` 里仅作兜底与设置页展示。这一点与 `4339` 明确按 `o - t`（提醒秒数）调度不同，净室设计时应把“休息结束提醒”与“正计时里程碑提醒”显式建模为两个概念。

---

## 4. 训练最小化悬浮在 Android 端的载体（JS + Java 双重验证）
### 4.1 载体总表
| 载体 | 是否存在 | 触发条件 | 可见范围 | 生命周期/数据来源 |
| --- | --- | --- | --- | --- |
| **A. RN 内浮层**（JS View/Animated，无 WindowManager） | 存在（三处各自实现） | 用户点最小化按钮或读 AsyncStorage `count_down_minimal` | 仅 App 前台 Activity 内；退后台随 Activity 不可见 | 复用 JS 计时 state；进程被杀即消失 |
| **B. WindowManager 系统悬浮窗**（`CountdownOverlayModule`） | 存在 | `default_android_countdown_overlay=true`（默认 `false`）+ `canDrawOverlays` + App 非 `active` + `state.start && !state.isTimer` + 剩余秒 > 0 | 覆盖在其他 App 之上（锁屏 keyguard 之下） | 原生 `CountDownTimer` 自走；回前台、结束、卸载 RN 组件时 `hideCountdown` 移除 |
| **C. 前台 Service + 常驻通知**（`RNBackgroundActionsTask`） | 存在（仅 `4318` 倒计时链路） | `bk()` 仅 Android 执行（`"ios"!==Platform.OS` 时进入），要求 `state.start`、`cardioAccTime<=0`、`time>0`、`isRunning()==false` | 通知栏常驻通知 `id=92901` + 后台进程存活 | `startService` 启动，`HeadlessJsTaskService` 承载 `veryIntensiveTask` |

> 关键纠偏：`clockwise` 正计时器（`4339`）和 `4318` 的 `isTimer` 正计时模式都**不会**弹出系统悬浮窗（`syncOverlayCountdown` 明确 `if (o.state.start && !o.state.isTimer)` 才显示悬浮窗，否则 `hideOverlayCountdown`），`4339` 也没有前台 Service。正计时的“后台”只靠预排通知 + 回前台差值校准。

### 4.2 RN 内浮层细节【实证】
- `4318`：展开为居中 `280×400` 卡片（`position/scale` Animated spring），`onMinimal` 用 `Animated.parallel` 将位置移到 `dropX/dropY`（默认 `WIDTH-64, HEIGHT-140`，可从拖拽记录恢复）并把 `scale` 缩到 `0.1`，结束后写 AsyncStorage `count_down_minimal="true"` 并 `setState({minimal:true})`。拖拽位置存 `drop_place_x/drop_place_y`。点最小化图标播震动 `g.vb()`，恢复/关闭播 `g.successvb()`。
- `4339`：`onMinimal` 先把 `scale` 177ms 缩到 0 再置 `minimal:true`；最小化视图是底部 `TouchableOpacity`（`top = max(64, HEIGHT - (IsIphoneX?92:68) - 44)`），显示 `title：MM:SS`，右侧小蓝圆按钮可直接停止计时。当键盘显示（本地事件 `XunjiKeyboard_Visibility_Changed` 或全局 `g.Keyboard.state.show`）时，`pointerEvents="none"` 且 `zIndex:0/elevation:0` 避免挡输入框。

### 4.3 `CountdownOverlayModule` 系统悬浮窗原生解剖【实证】
ASC `getclass` 反编译类（完整输出在本机 `work/xunji/timers-counters/CountdownOverlayModule.java`）：

- **Manifest 权限**：声明了 `android.permission.SYSTEM_ALERT_WINDOW`、`SYSTEM_ALERT_WINDOW` 对应运行时检查 `Settings.canDrawOverlays(reactContext)`（`hasPermission()`）。
- **窗口参数**（`getOverlayWindowType`、`addOverlayToWindow`）：
  - `type = 2038` = `WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY`（API 26+ 专用类型，与本 App minSdk 26 一致）。
  - 尺寸 `width=-2, height=-2`（`WRAP_CONTENT`），`gravity = 8388659`（`0x00800033` = `START | TOP`）。
  - flags：高画质（`quality`，默认）为 `264` = `FLAG_NOT_FOCUSABLE (8) | FLAG_LAYOUT_IN_SCREEN (256)`，像素格式 `-3`（`PixelFormat.TRANSLUCENT`），保留半透明、圆角与阴影（代码里 `quality` 卡片圆角/描边、`ball` 圆环进度 `CountdownRingView`）。性能版（`performance`）flags 仅 `8`（`FLAG_NOT_FOCUSABLE`）、像素格式 `-1`（`OPAQUE`）、背景纯色 `#15181D` 且去掉阴影内边距，对应设置项 `default_android_countdown_overlay_render_mode`（默认 `"quality"`，文案提示“如果出现卡顿或发热，请切换性能版”）。
  - `LayoutParams` 的 `alpha` 默认未改，窗口本身未加 `FLAG_KEEP_SCREEN_ON` 或 `FLAG_NOT_TOUCH_MODAL`（靠 `FLAG_NOT_FOCUSABLE` 保证外部触摸落到下层 App）。
- **权限跳转与错误码**：
  - `openPermissionSettings` 在 UI 线程执行 `Intent("android.settings.action.MANAGE_OVERLAY_PERMISSION", Uri.parse("package:" + packageName))`（注意 ASC 字符串中 `action` 后段是大写 `MANAGE_OVERLAY_PERMISSION`，与 `Settings.ACTION_MANAGE_OVERLAY_PERMISSION` 常量一致），加 `FLAG_ACTIVITY_NEW_TASK (268435456)`，异常 reject `E_OVERLAY_OPEN_SETTINGS_FAILED`。
  - `showCountdown` 校验参数（缺 `seconds` 报 `E_OVERLAY_INVALID_ARGUMENTS`；`seconds<=0` 报“seconds 必须大于 0”）；无权限 reject `E_OVERLAY_PERMISSION_MISSING`；其它异常清理后 reject `E_OVERLAY_SHOW_FAILED`。
  - 设置页（`6414.js`）打开 `default_android_countdown_overlay` 开关本身不强制先拿权限，只把开关写 Redux `changeSetting`；用户可点按钮跳系统悬浮窗权限页。`4318` 每次回前台 `refreshOverlayPermission` 重新拉 `checkPermission()`。
- **样式与商业门槛**：
  - `4318.getEffectiveOverlayStyle()`：`card`、`ball` 只有在 `isVip === true` 时生效，否则强制 `"basic"`（`K(style, isVip)`）；`6725.js` 设置默认值为 `"basic"`（文案：“免费用户可使用基础样式，PRO 会员可解锁卡片和悬浮球样式”）。
  - `basic`（约 104×34dp 极简框）/`card`（186dp 宽卡片，含标题、下一组提示、进度信息）/`ball`（94dp 圆形 + 环形进度）三种尺寸档；`positionKeyForStyle` 用 SharedPreferences 键 `overlay_<style>_x`、`overlay_<style>_y`（文件 `countdown_overlay_prefs`）按样式独立记忆位置，`resetPosition` 清除三套键并回到 `defaultX/defaultY`。
- **触摸交互**（`CountdownOverlayModule$1` `OnTouchListener`）：
  - `ACTION_DOWN` 记录 `initialX/Y` 与 `rawX/Y`，`dragging=false`。
  - `ACTION_MOVE` 位移超过 `ViewConfiguration.getScaledTouchSlop()` 后置 `dragging=true`，用 `clamp` 限制在 `[minOverlayX=0, maxOverlayX=屏宽-View宽]` 与 `[minOverlayY=状态栏+8dp, maxOverlayY=屏高-底部系统inset-View高]` 内 `updateViewLayout`（通过 `safeUpdateOverlayLayout` 包裹 try/catch）。
  - `ACTION_UP` / `ACTION_CANCEL`：若未拖动（点击）调 `access$900` → `launchMainActivity()`：`new Intent(reactContext, MainActivity.class)` 加 flags `872415232`（`0x34000000` = `NEW_TASK | CLEAR_TOP | SINGLE_TOP`）启动主界面；若拖动过则调 `adjustOverlayPosition` 并 `persistOverlayPosition` 落盘。无论点击还是拖放都返回 `true` 消费事件。
- **原生计时与阶段切换**（`startTimer`、`CountdownOverlayModule$2`）：
  - 每次 `showCountdown` 先 `hideOverlayInternal()`（`cancelTimer()` + `removeViewImmediate` 防重复 attach）→ 重新 `createOverlayView()` + `addOverlayToWindow()` → `startTimer(seconds)`。
  - `android.os.CountDownTimer(millis, 1000)` 每秒回调 `onTick` 直接改原生 `TextView` 和圆环进度，**不经 React Native bridge**。`【推断】`框架 `CountDownTimer` 内部用 `SystemClock.elapsedRealtime()` 计算剩余毫秒，因此不受 JS 线程卡顿与系统墙钟改时影响。
  - **组间有氧 → 休息两阶段显示在原生层完成**：`getOverlayDisplayInfo` 把 `remainingSeconds = restTime + cardioAccTime` 作为总 `seconds` 传给原生，同时传 `cardioRemainingSeconds` 和 `restRemainingSeconds`；原生 `resolveStageState(p12)` 比较 `ceil` 剩余秒 `v2 = max(0, p12/1000)`：若 `overlayCardioRemainingSeconds > 0 && v2 > overlayRestRemainingSeconds`，显示 `cardio` 阶段，显示秒数 = `(v2 - overlayRestRemainingSeconds)*1000`；否则显示 `rest` 阶段（`p12` 毫秒）。净室实现这种“总时长打包 + 原生按阈值切阶段”很取巧，但也很脆弱（修改有氧/休息比例或暂停单段时容易错位），更推荐显式阶段数组。
  - 结束 `onFinish`：先把文本刷为 `0`，默认 `autoHideOnFinish=true`（除非 JS 传 `autoHideOnFinish:false`；`4318` 未传）在 300ms 后执行 `hideOverlayInternal()` 自动移除窗口。**悬浮窗本身不播放任何声音、不弹通知**，声音与震动完全交给前台 Service 与推送通知。
  - `hideCountdown` 与 `invalidate` 都在 UI 线程 `removeViewImmediate` 并置空引用，泄漏防护较完整。

### 4.4 前台 Service + 常驻通知原生链路【实证】
- Manifest 中：`service com.asterinet.react.bgactions.RNBackgroundActionsTask`，`foregroundServiceType="dataSync"`；权限含 `FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_DATA_SYNC`、`WAKE_LOCK`。
- `BackgroundActionsModule.start`：若已有 `currentServiceIntent` 先 `stopService` 再 `new Intent(reactContext, RNBackgroundActionsTask.class)` 带 extras，调 `reactContext.startService(intent)`（注意：**不是** `ContextCompat.startForegroundService`）。因为 `4318.bk()` 在 `perform`（用户前台交互触发）里调用，所以不会立即触发 Android 12+ 后台启动 FGS 限制；若将来改成后台恢复启动需特别小心。
- `RNBackgroundActionsTask`：
  - `onStartCommand` 建通知渠道 `RN_BACKGROUND_ACTIONS_CHANNEL`（`importance = 2` 即 `IMPORTANCE_LOW`，默认无声）后调 2 参数 `startForeground(92901, buildNotification(...))`（前台服务类型由 Manifest `dataSync` 兜底），异常时 `stopSelf` 并返回 `START_NOT_STICKY(2)`；正常走 `super.onStartCommand` 返回 `START_REDELIVER_INTENT(3)`（在 `HeadlessJsTaskService` 中 `3` 为 redeliver）。
  - 通知 `NotificationCompat.Builder`：`setOngoing(true)`、`setPriority(-2)`（`PRIORITY_LOW`）、`setSmallIcon`（vivo 机型在 `bk()` 里专门选 `ic_launcher_white` 否则 `ic_launcher`）、可选 `progressBar(max, value, indeterminate)`；`PendingIntent` 优先解析 `linkingURI`（`4318` 传 `"xunjiapp://fz/xunji"`）用 `Intent(VIEW, uri)`，否则回退 `MAIN + LAUNCHER`，flags 为 `201326592`（`FLAG_UPDATE_CURRENT | FLAG_IMMUTABLE`，SDK 34 分支同值）。
  - `updateNotification` 直接 `NotificationManager.notify(92901, ...)` 更新标题与进度。
  - `HeadlessJsTaskService`（`Lcom/facebook/react/HeadlessJsTaskService;`）：`startTask` 调 `acquireWakeLockNow` 获取 `newWakeLock(1, canonicalName)`（`PARTIAL_WAKE_LOCK`、非引用计数、**无 acquire 超时**），直到 `onHeadlessJsTaskFinish` 使 `mActiveTasks` 清空后 `stopSelf()` 并在 `onDestroy()` 释放。`RNBackgroundActionsTask.getTaskConfig` 构造 `HeadlessJsTaskConfig(taskName, data, 0, true)`（`timeout=0`、`allowedInForeground=true`）。
  - JS 侧（`4327.js`）：`start` 在 Android 调 `AppRegistry.registerHeadlessTask(taskName, () => u)` 后调原生 `start` 并置 `_isRunning=true`。
- **`4318.bk()` 与 `veryIntensiveTask` 行为**【实证】：
  - `bk()` 在 Android 检查 `state.start && cardioAccTime<=0 && state.time>0`（**有组间有氧时直接不启动前台服务**），`parameters = {delay:1000*state.time, volume:props.volume, alarmSetting:props.alarmSetting}`。
  - 任务内部用 `runId`（`backgroundTaskRunId` 自增取消令牌）防旧任务复活；目标 `u = Date.now() + 1000*l`。
  - 每秒循环：仅当 `AppState.currentState !== "active"` 且满足（`lastNotify<=0` 或距上次通知 ≥1000ms 或 `w<=1`）时 `updateNotification({taskDesc:"倒计时:"+w, progressBar:{max:countDownTime||l, value:w}})`；随后 `await J(1000)`，`J` 底层是模块 `4334` 的 **`RNBackgroundTimer`（原生后台定时器）**，而非纯 JS `setTimeout`（`BackgroundTimerModule` 构造器内也持有 WakeLock，ASC `findrefs newWakeLock` 可证）。
  - **异常唤醒看门狗**：每次记录本轮与上轮实际间隔 `b-f`，若 `<250ms` 则连续计数 `p+=1`（否则清零），连续 `p>=3` 次过快唤醒就判为“后台计时器唤醒异常过快”主动 `bkStop()` 退出（防时间跳变/唤醒风暴空转耗电）。
  - 循环自然结束且 `runId` 未变且仍处于非前台时，执行 `g.playDouble(volume, alarmSetting)` + `Vibration.vibrate(1000)`；若已回前台则静默退出。回到前台由 `stateChange` / `onFinish` / `componentWillUnmount` 调 `bkStop()`（递增 `runId` 并 `BackgroundActions.stop()`）。
  - 净室视角：`4318` 同时存在“JS 前台 interval + 原生前台 Service 循环 + AlarmManager 推送通知 + 原生悬浮窗 CountDownTimer”四套计时源，回前台/到点时靠 `isAppActive`、`finishedInBackground`、`cancelNotification` 手动对齐，这就是它偶发不响、漏清通知或状态竞争的根因。

---

## 5. 语音播报机制（系统 TTS 还是预录音效、触发文案与时机）
### 5.1 预录音效部分（普通力量训练的休息倒计时主力）【实证】
- **资源加载**：`414.js` App 根组件 `audio()` 用 `react-native-sound`（`MAIN_BUNDLE`）预加载并挂到全局 `g`：
  - `g.sound` ← `alert.mp3`（闹铃1）、`g.alarm2` ← `alarm2_enhance.wav`（闹铃2）、`g.alarm3` ← `alarm3.wav`（闹铃3）、`g.clickSound` ← `click.mp3`，另有 `bo_sound.mp3`、`typing.wav`。
  - 调用 `setCategory("Playback", true)`（iOS Playback 分类可绕静音键，`true` 为 mixWithOthers）与 `setActive(true)`。
  - 用 `aapt2 dump resources` 核实 `resources.arsc` 内存在 `raw/alert`、`raw/alarm2_enhance`、`raw/alarm3`、`raw/bo_sound`、`raw/click`（文件路径被 AndResGuard 混淆成 `res/0J.mp3` 等短名，但资源 entry 名未变，`Sound`/`getIdentifier` 仍按 entry 名加载）。
- **`g.playDouble(volume, alarmSetting)` 播放算法**（`0.js`）：
  - 每 3 秒缓存一次 AsyncStorage `defalut_alarm`（注意原拼写就是 `defalut_alarm`）和 `default_countdownvolume`，减少每次读盘。
  - 音量倍率映射 `E = {mute:0, light:0.45, big:1}`（对应设置 `default_countdownvolume`：静音/中等/大声），`alarmSetting` 通过集合 `U = {"sound","alarm2","alarm3"}` 选 `g.sound/g.alarm2/g.alarm3`（不在集合内回落 `g.sound`）。设置项 `6725` 说明文案区分三闹铃特性（闹铃1单声尖响、闹铃2柔和三响、闹铃3很长——只是资源文件本身区别，播放代码相同）。
  - 播放方式：`k.setVolume(P)` → `k.setCurrentTime(0)` → `k.play(cb)`，音量夹紧在 `[0,1]`（`E` 映射后乘结果；`E` 中非 `mute/light` 的键回退 `E.big=1`）。若音量或倍率为 0 直接 return。
- **音效触发时机**：
  - 倒计时最后 5 秒（`<=5 && >0`）：`clickSound` 滴答声（`5363/5364`；模块 `5360/5367` 中亦有同样 `E<=5 && E>0` 逻辑）。
  - 倒计时到 0：在 `4318` 前台 `setTime(s<=0)` 里播 `g.playDouble(volume, alarmSetting)`（若非后台已完成标记），并配合 `props.vibrate` 在最后 10 秒触发 `g.successvb()` 震动（AsyncStorage `timer_vibrate` 默认开启，`4318` 中最后 10 秒每秒触发 success 震动！这是偏重的触觉反馈，净室建议改为最后 3 秒轻振或到点一次重振）。
  - 组间有氧切休息段：`4318.setTime` 中当 `cardioAccTime` 到 0 且总 `time>1` 时调一次 `g.playDouble` 提示进入下一阶段（不停止总计时）。

### 5.2 系统 TTS 原生实现与参数【实证】
- 原生类 `net.no_mad.tts.TextToSpeechModule`（模块名 `"TextToSpeech"`，封装 `android.speech.tts.TextToSpeech`）：
  - Manifest `<queries>` 声明 `<action android:name="android.intent.action.TTS_SERVICE"/>`（Android 11+ 包可见性查询系统 TTS 引擎所必需）。
  - 构造器直接 `new TextToSpeech(reactContext, OnInitListener)`，未指定 engine 包名 → 使用系统默认 TTS 引擎；`ready` 前调用 `getInitStatus` 的 Promise 存入队列等回调统一 resolve，JS `getInitStatus()` 在 `ready=true` 时 resolve `"success"`。
  - `speak(text, options, promise)`：
    - `ducking` 默认 `false`；若 `setDucking(true)` 则先 `audioManager.requestAudioFocus(afChangeListener, 3, 3)`（`streamType=3 MUSIC`，`durationHint=3 AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`），失败 reject。注意反编译中 `afChangeListener` 字段未见实例化（为空传入），且未见 `abandonAudioFocus` 释放调用。
    - 内部 `this.tts.speak(text, 1, bundle, utteranceId)`：`queueMode=1` 即 `QUEUE_FLUSH`（新播报会立即打断上一条）；`utteranceId = String(text.hashCode())`（同文案 utteranceId 相同）。
    - `Bundle` 参数支持 `KEY_PARAM_STREAM`（`STREAM_VOICE_CALL`/`STREAM_RING`/`STREAM_SYSTEM`/`STREAM_MUSIC`/`STREAM_ALARM`/`STREAM_NOTIFICATION`/`STREAM_DTMF` 字符串映射到 Android 标准 stream 常量；ASC 对其中 `case 1` 分支有常量赋值丢失，净室建议直接用 `AudioAttributes` 而非旧 streamType）、`KEY_PARAM_VOLUME`（默认 `1.0f`）、`KEY_PARAM_PAN`；未指定 stream 时放入 `streamType = Integer.MIN_VALUE` 哨兵。另有 `setPitch`、`setSpeechRate`、`setLanguage(Locale)`。
  - 全工程 JS 检索 `.setDefaultLanguage(` / `.setDefaultRate(` / `.setDucking(` 均**只命中封装定义 `5021.js`**，没有业务调用点 → 语言、语速、音调全部依赖**系统 TTS 默认设置**（中文文案交给默认引擎按内容朗读，系统语言非中文的设备上存在读不准风险）。

### 5.3 `VoiceSpeech` 触发入口、文案与时机【实证】
- **入口链路**：训练页更多菜单按钮 `label: LocalStrings.getLang().VoiceSpeech`（模块 `5040`，“语音播报”，麦克风图标）→ `props.onVoiceSetting` → `4221.onVoiceSystemSetting`（若连接手表弹窗拦截“在表上训练时，不能使用语音播报”，否则 `voiceSystemSetting.open()`）→ 设置弹窗模块 `5290`。
- **5290 弹窗内容要点**：顶部红字免责声明明确写“播报功能只适合自重动作使用，其他训练形式的力量训练（包括训记本身的官方计划）不适合”，且超级组不支持、HIIT 类（`exetype` 为 cardio/record/tabata/stretch 之外的 `hiit` 或 `moves` 分支）提示不支持或单独配置：
  - 普通自重项可配：`rep_interval`（“动作次数间隔(秒)”默认 1）、`restTime`（“组间休息时间(秒)”默认 60）、`to_next`（“与下个动作的间隔(秒)”默认 60）。
  - 计时类（cardio/record/tabata/stretch）可配：`timer_restTime`（“组间休息时间(秒)”默认 60）、`restTime`（此处 label 显示为训练时间秒，代码传值 `u=o.restTime||60`）。
  - 点击“开始播报” → `4221.onStartSpeak`：Android 先 `Tts.getInitStatus()`，非 `"success"` 弹“引擎未启动”，`catch` 中按 `err.code === "no_engine"` 等分别弹“引擎未下载/引擎未知错误”；若顶部训练总计时 `FullTimer` 正在跑先暂停，然后关弹窗并在 `500ms` 后调用 `this.Speakers.assemble()`（`Speakers` 组件 `ref` 指向模块 `5291`）。入口还有一个 `onMoveTTS`（`4221`）用模块 `5282` 打开带单动作 `ttsconfig`（默认 `{trainTime:10, restTime:10, speed:1, useReadingRep:false}`）的跟练。
- **5291 播报脚本编排（自重/计时循环主流程）**：
  - 它把整场训练编译成一个**顺序数组 `o.total`**，元素是立即执行的状态返回函数或 `P(文本, 等待毫秒)` Promise：
    - `P(text, waitMs=2500)`：先 `Tts.stop()` 再 `Tts.speak(text)`，然后**纯 `setTimeout` 等待固定毫秒**后 resolve（`L(text)` 固定等 `1000ms`）。完全不监听 TTS 的 `tts-finish`/utteranceId 完成事件。
    - 典型文案序列（此处仅作机制证据引用，净室必须自写文案）：
      - 开场 `P("准备开始训练")`；组开始 `P("第"+(u+1)+"组",1200)` → 若计时动作且有重量 `P(weight+unit,1500)` / `P(reps+"下",2000)` 或 `P(秒数+"秒",2000)` → `P("准备",1200)` → `readyTime` 倒计时 → `P("开始",1200)`。
      - 训练计时进行中发出 `timer-count-down` 事件，UI 层监听并在 `currentCount===15 && totalCount>20` 播“剩余15秒”、`30 && totalCount>45` 播“剩余30秒”、`45 && totalCount>60` 播“剩余45秒”。
      - 动作/组结束进入休息：推入 `resting` 状态，并 `P("本组结束，休息"+n+"秒",2500)`；当前动作最后一组进入跨动作间隔 `to_next` 时 `P("动作结束，休息"+n+"秒",2500)` 后接 `P("下一个动作:"+下一动作label,2500)`。
      - 休息进行中（`currentRestCount` 为剩余秒，由 `restTotal - t` 生成）在 `currentRestCount===15 && restTotal>20` 时播“剩余15秒”。
      - 组间有氧 `cardioAcc`：`P("组间有氧",2000)`、`P(cardioAcc.name,2500)`、`P(cardioAcc.time+"秒",2000)`，阶段结束 `rest-done` / `acc-end`。
      - 全部结束：`P("训练结束")()` 后关闭并回调 `onSpeakerStop`（停止顶部计时）。
  - **时机结论**：普通力量训练勾选组完成、倒计时结束**不调用 TTS**（只响预录铃声和通知铃声）；TTS 只在“语音播报（自重/循环模式）”、模块 `5282` 自定义循环跟练、以及 HIIT 模块（`5020`/`6151`）里主动触发。
  - 其他 TTS 补充触发点：
    - `5282`（动作循环跟练）：暂停/继续播“训练暂停/训练继续”；开始休息播“休息{t}秒，{下一动作/备注}”；休息剩余 `<4`（即 `t-o-1` 为 `3,2,1,0`）每秒 `stop()+speak`；次数计数每秒递增后播当前次数；一轮结束播“轮回结束”；单组预设播动作名+次数/秒数；全部完成播“训练结束”。
    - `5020`（HIIT）：动作开始播动作名，自动计次到目标或时间结束播“本次训练结束”，`30` 秒播“还有30秒”，`currentTime<=10 && >=0` 每秒 `stop()+speak(当前秒数)`，休息开始播“休息X秒”。
    - `6151`（另一 HIIT 页）：阶段切换播动作名、`countDown(l)` 在 `l` 为 1..3 时播数字、休息时播“休息X秒”+“下个动作，X”、结束播“训练结束”。
  - **净室警示**：`stop()+speak` + 固定 sleep 的方案在国产低端机/首次 TTS 引擎冷启动（首句合成常需 800~2000ms）下会吞字或叠音；并且依赖 JS 线程存活，一旦切后台 JS 定时器被节流，整个语音训练脚本就会卡死。

### 5.4 本地推送通知铃声与渠道的坑【实证】
- `4318` 的 `q()` 根据 AsyncStorage `defalut_alarm` 返回 `soundName`：`null` 或 `"sound"` → `"alert.mp3"`；`"alarm2"` → `"alarm2_enhance.wav"`；`"alarm3"` → `"alarm3.wav"`。传给 `localNotificationSchedule({channelId:"android-xunji-chanel", id:"123", ...})`。
- `RNPushNotificationHelper.getSoundUri` 先按原名查 `res/raw`，查不到再截掉 `.` 后扩展名查 `raw/<name>`，拼成 `android.resource://<pkg>/<id>`；若名称为空或 `"default"` 则用 `RingtoneManager.getDefaultUri(2)`（默认通知音）。
- **频道静音冲突风险**：`2542.js` `createPushChanel()` 创建 `android-xunji-chanel`（“训记提醒推送”）时传了 `importance: HIGH (4)`、`vibrate: true`、但 **`playSound: false`**。在 `RNPushNotificationHelper.createChannel` 中 `playSound=false` 使 `soundUri = null`，`checkOrCreateChannel` 对 null 执行 `NotificationChannel.setSound(null, null)` → **该渠道被建成无声渠道**。而 `checkOrCreateChannel` 在已存在渠道且 name/description 未变时直接 return，后续也不更新渠道声音。Android 8.0+ 系统以后台渠道声音为准，通知 builder 上的 `setSound` 无法覆盖已存在渠道的声音——这就是为什么训记必须靠前台 Service 内 `playDouble` 兜底发声，净室绝不能照抄“无声 channelId + 每次动态换 soundName”的做法。

---

## 6. Android 通知权限、精确闹钟、悬浮窗与国产 ROM 保活
### 6.1 权限与系统设置跳转实证汇总
| 权限/能力 | Manifest 声明 | 运行时申请/检查代码证据 | 结论 |
| --- | --- | --- | --- |
| `POST_NOTIFICATIONS`（通知） | 已声明 | 推送库 `configure`（模块 `0.js`）传 `requestPermissions: "ios"===Platform.OS`，Android 为 `false`；`RNPushNotification.requestPermissions()` Java 体只取 FCM token；`4318`/`4339` 开始计时无权限申请。唯一明确申请在 `5914.ensureAndroidNotificationPermission`：`SDK>=33` 时 `PermissionsAndroid.check` → `PermissionsAndroid.request("android.permission.POST_NOTIFICATIONS")`，被用于 `testAndroidLiveUpdate` 测试流程 | 常规休息链路未主动弹通知权限申请；通知被拒时本地提醒静默失效 |
| 推送库 `requestPermissions()` 桥 | — | `4336.js` `_requestPermissions` 在 `requestPermissions !== false` 时 Android 会调原生 `requestPermissions`，但 `0.js` 显式关掉了 | 初始化不触发通知授权 |
| `canScheduleExactAlarms` / 精确闹钟 | `SCHEDULE_EXACT_ALARM`（`maxSdkVersion=32`）+ **`USE_EXACT_ALARM`**（targetSdk 34 下默认授予） | `RNPushNotificationHelper.sendNotificationScheduledCore`：`SDK>=31` 且 `canScheduleExactAlarms()` 为假时**直接 `startActivity(Intent("android.settings.REQUEST_SCHEDULE_EXACT_ALARM"))` 并 return，不调度该条闹钟**；可调度时 `4318` 未传 `allowWhileIdle`（默认 false）→ `AlarmManager.setExact(0 /*RTC_WAKEUP*/, fireDate, pi)`；若传 `allowWhileIdle:true` 则 `setExactAndAllowWhileIdle`。JS 通知还持久化到 `scheduledNotificationsPersistence`（SharedPreferences） | 未授权精确闹钟时用户会被突然拉起系统设置页且本次提醒丢失；`USE_EXACT_ALARM` 对非闹钟/日历类应用有 Google Play 政策审核风险 |
| 通知展示状态检查 | — | `RNPushNotification.checkPermissions` 用 `NotificationManagerCompat.areNotificationsEnabled()` | 仅暴露查询接口，业务休息链路未见主动调用 |
| `SYSTEM_ALERT_WINDOW` | 已声明 | `CountdownOverlayModule.checkPermission` 用 `Settings.canDrawOverlays`；`openPermissionSettings` 跳 `MANAGE_OVERLAY_PERMISSION` | 有完整权限检测、设置页引导、位置重置 |
| 电池优化白名单 `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | **未声明** | ASC `findrefs string REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` 无结果；`isIgnoringBatteryOptimizations` 全 DEX 仅华为 HMS SDK `PowerUtils.isWhilteList` 命中 | **App 自身不做电池白名单弹窗/查询** |
| 国产 ROM 自启动/保活引导 | — | `4318.renderAndroidHint`：Android 且无组间有氧、非动作正计时、非记录类型时右上角显示橙色提示卡“开启自启动、电池无限制等权限，防止 APP 被杀死或者收不到倒计时提醒。”（折叠状态存 `countdown_android_hint_collapsed_v1`）。点击回调 `4221.onAndroidHint` → 打开内嵌 Web 弹窗 `webmodal.open("https://mp.weixin.qq.com/s?...")` 公众号文章。ASC `liststring -f autostart` 无业务跳转命中 | 只靠文字引导用户手动去系统设置开自启动/电池无限制，无原生 `ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS` 或厂商自启动 Activity 跳转 |
| 开机自启恢复 | `RECEIVE_BOOT_COMPLETED` | Manifest 声明 `RNPushNotificationBootEventReceiver`（`exported=false`），intent-filter 见 `QUICKBOOT_POWERON`、`com.htc.intent.action.QUICKBOOT_POWERON` | 依赖推送库开机重排机制，无自研重启恢复 Service |
| 其他相关权限 | `WAKE_LOCK`、`VIBRATE`、`MODIFY_AUDIO_SETTINGS`、`WRITE_SETTINGS`、`GET_TASKS` 等 | `WRITE_SETTINGS`/`GET_TASKS` 非计时核心，不要求净室继承 | 最小化权限面时应剔除无关权限 |

### 6.2 保活失效的典型场景（实证推导）【推断】
1. **未开悬浮窗 + 未开通知权限 + 无电池无限制**：Android 12+ 或国产 ROM 在切后台后几秒内冻结 JS/限制网络与广播，进程若被 LMK 杀掉，`4318` 的 `veryIntensiveTask` 停止，只剩预排好的 `AlarmManager.setExact` 通知能触发；若精确闹钟权限缺失或通知被禁用，休息结束完全无感。
2. **前台 Service 启动方式与类型过时**：`BackgroundActionsModule` 用 `startService` 而非 `startForegroundService`，一旦未来改为后台启动会抛 `IllegalStateException`；`dataSync` 类型在 Android 14/15 上面临 6 小时/24 小时配额与 Google Play 用途审查，用于运动计时语义并不贴切。
3. **静音渠道 + 多路提醒竞争**：渠道无声导致推送通知本身可能不响；同时前台 Service 内又自己 `playDouble`，若 App 回前台时机刚好跨 0 点，`4318` 虽有 `finishedInBackground` 抑制逻辑但存在异步复位竞争，可能出现漏响或双响。
4. **`PARTIAL_WAKE_LOCK` 无超时持有**：`HeadlessJsTaskService` 的 `PARTIAL_WAKE_LOCK` 到任务结束才释放；`veryIntensiveTask` 在 App 回前台后退出依赖循环判断（每次 sleep 1 秒）及 `runId` 取消，若 Promise/JS 引擎挂死，锁只能等 `onDestroy` 释放。

---

## 7. 净室落地建议（Kotlin + Jetpack Compose + Hilt + Room + `SystemClock.elapsedRealtime()`）
遵循既有规格与 ADR：Room 为唯一本地数据库所有者；跟练计时用 `SystemClock.elapsedRealtime()` 差值驱动 UI，杜绝协程循环累加漂移（`fitness-mvp-spec.md` 第 101、216 行）；Rust 只承接 `AdaptiveEngine`，本模块纯 Kotlin 实现；付费墙只在动作开始前判断，不在组间/计时途中弹窗打断（悬浮窗样式可以像训记一样只在前台设置页或动作开始前展示 Pro 权益，不在休息途中弹付费窗）。

### 7.1 单一状态机替代三套计时器
建议把 `4318`（倒计时）、`4339`（正计时）、`5363`（组计时 prepare/clock/rest）抽象成同一个领域模型，UI 只订阅一个 `StateFlow<RestTimerUiState>`，杜绝三套 `setInterval` 互相覆盖：

```kotlin
enum class TimerMode { COUNTDOWN, COUNT_UP }
enum class RestPhase { PREPARE, INTER_SET_CARDIO, REST }

data class TimerAnchor(
    val anchorElapsedMs: Long,   // SystemClock.elapsedRealtime() 锚点（开机内单调）
    val anchorEpochMs: Long,     // 墙钟镜像，仅用于进程重启/关机恢复兜底
    val durationMs: Long,        // 当前阶段目标时长（COUNT_UP 时可忽略）
    val alertOffsetMs: Long?,    // 里程碑提醒偏移（正计时到 N 秒提醒后继续走）
    val phaseIndex: Int = 0,
)

sealed interface RestTimerState {
    data object Idle : RestTimerState
    data class Running(
        val sessionId: String,
        val moveId: Long,
        val setIndex: Int,
        val mode: TimerMode,
        val phase: RestPhase,
        val anchor: TimerAnchor,
        val alertFired: Boolean = false,
        val soundPlayed: Boolean = false, // 到点铃声幂等键
        val minimizedInApp: Boolean = false,
        val nextSetLabel: String? = null,
    ) : RestTimerState
}
```

核心纯函数（便于单测覆盖差值校准、跨界提醒、超时回前台）：

- `elapsedMs(anchor, nowElapsed) = (nowElapsed - anchor.anchorElapsedMs).coerceAtLeast(0)`。
- 正计时：`displayMs = elapsedMs(...)`；提醒触发条件用**区间跨越判断**而非 `==`：`!alertFired && alertOffsetMs != null && prevDisplayMs < alertOffsetMs && nowDisplayMs >= alertOffsetMs`，触发一次后将 `alertFired` 原子置 `true` 并持久化，计时继续（满足“提醒后计时继续运行”且不重复响）。
- 倒计时：`remainingMs = (anchor.durationMs - elapsedMs(...)).coerceAtLeast(0)`。切后台无需任何补偿累加——回前台直接读 `SystemClock.elapsedRealtime()` 算出的 `remainingMs` 就是真值（`elapsedRealtime` 在深度睡眠期间仍走动，天然覆盖锁屏/Doze）。`【实证对比】`训记用 `Date.now()` 且分前台累减/后台差值两套逻辑，我们统一为单调差值可彻底消除两类误差。
- 重启兜底（`【推断】`设计补充）：`elapsedRealtime` 在设备重启后归零，Room 恢复时若 `nowElapsed < anchor.anchorElapsedMs`（说明跨开机周期），回退用 `(System.currentTimeMillis() - anchor.anchorEpochMs)` 计算该次偏移并重建单调锚点；正常情况严禁用墙钟差值驱动 UI。
- 多阶段（组间有氧→休息、准备→动作）：建模为有序 `List<PhaseSpec(durationMs, phaseType)>`，以 `sessionStartElapsedMs + prefixDurations[i]` 为各阶段锚点计算当前阶段与阶段内剩余时间，一次公式同时解决前台、后台、悬浮窗三处显示一致。

### 7.2 Room 持久化与跟练数据联动
- 新表建议（净室命名）：`rest_timer_state`（单行或按 `workoutSessionId` 一行：`workoutSessionId` PK、`mode`、`phaseIndex`、`anchorElapsedMs`、`anchorEpochMs`、`phaseDurationsMsJson` 或拆列 `durationMs`、`alertOffsetMs`、`alertFired`、`soundPlayed`、`isAutoRest`、`minimizedInApp`、`updatedAtEpochMs`），并把用户偏好放入既有 DataStore/设置表：`defaultTimerMode`、`defaultAutoRestPopup`（对应 `default_auto_timer`）、`restAlertSeconds`（默认 60）、`restSoundId`、`restVolumeLevel`、`restVibrateEnabled`、`systemOverlayEnabled`（默认 false）、`systemOverlayStyle`、`systemOverlayRenderMode`。
- **写库频率红线**：只在开始、调整（+10s/+15s/跳过）、切换阶段、里程碑提醒触发、完成/取消、最小化状态变更时写 Room（走 `@Transaction` 与组 `done` 勾选同库事务）；**每秒 tick 绝不写 Room**，由内存 `StateFlow` 驱动 Compose 重组。
- 自动休息触发（对齐训记交互，文案自研）：
  - 勾选完成组时事务内标记 set done → 若用户开启 `defaultAutoRestPopup` 且该动作不是纯正计时训练模式，则开启 `COUNTDOWN(restDurationMs)`（热身组用 `warmRestMs` 回退 `restMs` 再回退 60s）。
  - 长按组/组菜单提供“手动开始休息计时”（对应 `manuallyStartRestTimer` 功能，命名自研），不受自动弹出开关限制；若当前正在计时，净室建议弹明确动作或执行“跳过当前休息并重新开始”策略，不要像训记 `perform` 那样静默把已开始的计时直接关掉。最小化在 App 内胶囊时若收到开始新休息命令，应**先恢复展示新休息状态而不是像训记 `if (minimal) return` 直接丢弃**。
- 回调数据落库：组计时结束写回 `trainedSeconds`/`restSeconds` 应与勾选完成解耦（训记把组计时 `time` 与休息时长混写在 `sets[u].time`，后续维护成本高），净室明确区分 `workSeconds`（动作做功时长）与 `restSeconds`（实际休息时长）。

### 7.3 Compose 与前台 Service 的时间驱动
- **App 内 UI tick**：在计时作用域（Service 与 ViewModel 共享的 `RestTimerEngine` 单例，由 Hilt 提供）里跑一个协程：
  - 计算 `delayMs = nextBoundaryDelay(nowElapsed)`，对齐下一秒边界（或正计时最后 5 秒对齐 100ms 精度用于进度环平滑显示），`delay(delayMs)` 后基于 `SystemClock.elapsedRealtime()` 重算 state 发 `StateFlow`。
  - **绝不 `remaining--`**，也无需 `AppState` 补偿修正；退后台可暂停 Compose 屏幕刷新订阅（`LifecycleResumeEffect` / `collectAsStateWithLifecycle` 自动做到），引擎状态不变。
- **通知栏倒计时不耗电技巧（性能最大化重点）**：常驻通知用 `NotificationCompat.Builder` 的 `setUsesChronometer(true)` + `setChronometerCountDown(true)` + `setWhen(System.currentTimeMillis() + remainingMs)`，由 **SystemUI 原生每秒渲染倒计时**，App 进程在屏幕熄灭/通知栏收起时**完全不需要每秒醒来 `notify()`**。训记每秒调 `NotificationManager.notify(92901, ...)` 会造成每秒一次 Binder 调用与状态栏重排，是明显的电耗/功耗劣化点。
- 前台 Service 类型：目标 API 34+ 用 `foregroundServiceType="specialUse"`（并在 manifest 声明 `PROPERTY_SPECIAL_USE_FGS_SUBTYPE` 说明“组间休息倒计时在后台提醒用户继续训练”）配合 `ServiceCompat.startForeground(..., ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)`；不要用训记的 `dataSync`（语义不符且有 6h 配额）。若接入 `mediaPlayback` 需持续后台播放音频并不适用于纯静音倒计时，不推荐。
- 启动方式：只在用户前台交互（勾选完成本组/点开始）时 `ContextCompat.startForegroundService(context, intent)`，Service `onCreate`/`onStartCommand` 前 5 秒内立即调 `startForeground`。同时配置 `START_NOT_STICKY` 并通过 `AlarmManager` 兜底（见下），防止被系统回收后无意义重启。

### 7.4 到点提醒双保险（进程内即时 + AlarmManager 兜底）与去重
- **主路径**：前台 Service 内基于 `SystemClock.elapsedRealtime()` 的协程到点（同一次引擎状态迁移完成）→ 触发音效/振动/TTS（若开启）→ 通知栏状态更新。
- **兜底路径**：开始/调整休息时在 `AlarmManager` 用 `setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtEpochMs, pendingIntentBroadcast)` 注册一个轻量 `BroadcastReceiver`（或后台启动受限下的 FGS 启动兼容），覆盖进程被 LMK 杀掉的极端场景：
  - Receiver `onReceive` 用 `goAsync()` 在协程里只读一次 Room 该 `sessionId` 的最新状态；若当前 `now` 未到 `end`（用户已 `+15s` 修改过）则重新 set 一次新 Alarm 并立即退出；若确实已到点且 `soundPlayed == false`，把 `soundPlayed=true` 以 CAS/`UPDATE ... WHERE sound_played=0` 原子写回 Room，**只有更新成功的那一方（Service 协程或 Receiver）真正发声/震动/发结束通知**，从根上消除双响与漏响。
  - 回前台且发现早已超时（`remainingMs==0`）时：清理系统通知（只 `notificationManager.cancel(NOTIFICATION_ID)` 指定 ID，**绝不像训记 `removeAllDeliveredNotifications()` 清空全部通知**）、取消兜底 Alarm、将状态归 `Idle` 或标记已完成休息并写回 `restSeconds`；若后台声音已播则不重播。判断“后台是否已响过”以 Room 的 `soundPlayed` 字段为准，不依赖内存易失布尔值。
- **闹钟权限选择**：避免声明 `USE_EXACT_ALARM`（Google Play 仅允许闹钟/日历核心功能应用使用，健身 App 有被拒审风险）。声明普通 `SCHEDULE_EXACT_ALARM`，运行时检查 `Build.VERSION.SDK_INT < 31 || alarmManager.canScheduleExactAlarms()`：
  - 已授权：`setExactAndAllowWhileIdle`。
  - 未授权：用户可点“开启准时提醒”跳 `Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM`（带 `package:` Uri）返回后再调度；未跳转前降级用 `AlarmManager.setAndAllowWhileIdle`（允许分钟级 Doze 延迟）保证至少能收到，而不是像训记那样直接甩设置页且漏排本次通知。时间基准调度用 `System.currentTimeMillis() + remainingMs` 仅作系统 RTC 唤醒触发时刻，内部计时仍全用 `elapsedRealtime`。

### 7.5 悬浮最小化的净室分层方案
- **App 内最小化（默认、零权限）**：在跟练页 `Box` 根布局用 Compose 自研一个底部/可拖拽悬浮胶囊（`pointerInput(Unit) { detectDragGestures(...) }`），位置存 DataStore 并按屏幕尺寸 `InWindowInsets` 夹紧；键盘弹出时（`WindowInsets.ime.getBottom(density) > 0`）自动隐藏或上移到键盘上方（比训记直接把点击禁掉更友好）。显示动作简称与 `MM:SS` 倒计时/正计时，点击展开回底部休息条，关闭按钮明确停止当前休息。
- **系统悬浮窗（可选增强，默认关闭）**：若后续确认纳入 MVP（范围中“最小化后台计时”已属核心组②），建议用前台 Service 内的原生 `WindowManager` 承载：
  - 类型 `TYPE_APPLICATION_OVERLAY`，flags 只用 `FLAG_NOT_FOCUSABLE`（必要时加 `FLAG_LAYOUT_IN_SCREEN`），避免半透明阴影导致的离屏渲染开销；渲染可用轻量自定义 `View` 绘制圆环+文本（比 `ComposeView` 挂到 WindowManager 省去额外 `LifecycleOwner`/`SavedStateRegistryOwner` 配置开销，若用 `ComposeView` 则必须补齐 `ViewTreeLifecycleOwner`、`ViewTreeViewModelStoreOwner`、`ViewTreeSavedStateRegistryOwner` 并在移除时 dispose composition）。
  - 直接在同一 Service 协程内订阅 `StateFlow` 更新文本（每秒 1 次、对齐秒边界），**没有 RN bridge 通信成本**。监听 `ACTION_SCREEN_OFF` 暂停不可见刷新，亮屏立即按 `elapsedRealtime` 刷新一次。
  - 点击与拖拽：区分 `touchSlop`，拖拽用 `updateViewLayout`（拖动过程最多每帧一次），松手再落盘位置；用 `View.getRootWindowInsets()` 处理刘海/状态栏/手势导航条安全区，折叠屏/分屏尺寸变化时重新 `clamp` 并 `updateViewLayout`。
  - 只在 App 退后台且用户已开启该能力且 `Settings.canDrawOverlays` 为真时添加；回前台立即移除；权限被用户中途撤销时捕获 `WindowManager.BadTokenException`/`SecurityException` 降级为前台 Service 常驻通知而不崩溃。点击悬浮窗用显式 `PendingIntent.getActivity`（`FLAG_UPDATE_CURRENT | FLAG_IMMUTABLE`）拉起主界面。

### 7.6 声音、振动与 TTS 工程化建议
- **普通休息提示音（非语音播报时默认）**：用 `SoundPool`（最大流数设 2~4，`AudioAttributes` 用 `USAGE_ASSISTANCE_SONIFICATION` 或 `USAGE_ALARM`）预载短促自研音效；长闹铃用 `MediaPlayer`（同样设置 `USAGE_ALARM` AudioAttributes）。`OnLoadCompleteListener` 就绪后再允许首次依赖播放，未就绪时静默降级到通知渠道默认提示音。音量只调 `play(streamId, leftVol, rightVol, ...)` 参数，**绝不调用 `AudioManager.adjustStreamVolume` 改用户媒体音量**。
- **通知渠道**：每个铃声资源建一个固定 channelId（如 `rest_timer_bell_1_v1`、`rest_timer_bell_2_v1`），channel `importance = IMPORTANCE_HIGH`，创建时通过 `AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT).build()` 绑定对应 `Uri` 铃声；静音提醒单独建 `rest_timer_silent_v1`（`IMPORTANCE_LOW`）。切忌复用一个 `playSound:false` 的渠道再传 `soundName`。Android 8+ 一旦建渠道，声音由渠道决定，后续切换铃声应切换目标 channelId。
- **音频焦点/耳机**：响铃前用 `AudioManager.requestAudioFocus(AudioFocusRequest.Builder(AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)...)` 短暂压低背景音乐会更好，响完立刻 `abandonAudioFocusRequest`；若检测到蓝牙耳机/有线耳机（`AudioManager.getDevices(GET_DEVICES_OUTPUTS)` 或系统音频路由回调）仍按媒体路由正常播放，不另开危险外放逻辑。
- **振动**：用 `VibratorManager.defaultVibrator`（API 31+）/ `VibratorCompat` + `VibrationEffect.createWaveform(longArrayOf(0, 80, 120, 80), -1)`，受用户“休息振动”开关与系统触感设置双重约束，禁止训记那种“最后 10 秒每秒一次通知成功震动”的过度反馈。
- **防节流/防双响**：所有音效与振动绑定 `(sessionId, phaseIndex, eventType)` 唯一事件键并记录已消费集合（落 Room），前台、通知回调、悬浮窗点击共享该幂等键。
- **若实现 TTS（可选跟练增强）**：
  - 直接封装 `android.speech.tts.TextToSpeech`（不引第三方 RN 桥），初始化时 `setLanguage(Locale.SIMPLIFIED_CHINESE)` 并检查 `isLanguageAvailable`；无引擎时提供 `Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)` 跳转且允许无语音继续计时，不阻塞训练。
  - 语速（如 1.1f）、音调、音频属性显式设 `Bundle` 参数（`AudioAttributes` `USAGE_ASSISTANT` 或 `USAGE_MEDIA`，通过 `KEY_PARAM_AUDIO_ATTRIBUTES` 传入以避开旧 `streamType` 常量混乱）。
  - 串行播报队列：每条语料生成唯一 `utteranceId`（UUID，不用 `text.hashCode()` 防同文案撞 id），用 `CompletableDeferred` 桥接 `UtteranceProgressListener.onDone/onError`，配合**超时保护（如 4 秒兜底）**驱动下一句，替代训记固定 `setTimeout(2500)`——既防止冷启动慢吞字，也防止语速调快后空等浪费节奏。
  - 语音文案全部自研、短句化；开启 TTS 时优先 `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK` 压低音乐并在整段播报结束后释放焦点；只在用户显式开启“语音提醒”时触发，默认普通力量休息仍走音效+振动，避免打扰健身房他人。

### 7.7 权限引导与国产 ROM 保活产品化建议
- 在“设置 → 训练与计时提醒”做一张 Compose 状态卡，集中展示四项真实状态（均可用公开 API 实时读）并在进入页面 `ON_RESUME` 时节流刷新（如 500ms 节流，避免频繁 IPC 卡顿）：
  1. 通知权限：`NotificationManagerCompat.areNotificationsEnabled()` + Android 13+ `rememberLauncherForActivityResult(RequestPermission())` 正式申请 `POST_NOTIFICATIONS`。建议在用户首次开启“休息结束提醒”或第一次开始休息时请求，而非启动 App 直接弹。
  2. 精确闹钟（API 31+）：`canScheduleExactAlarms()` + `ACTION_REQUEST_SCHEDULE_EXACT_ALARM` 设置跳转，附说明与降级模式开关。
  3. 悬浮窗（可选能力）：`canDrawOverlays()` + `Settings.ACTION_MANAGE_OVERLAY_PERMISSION`（`Uri.parse("package:$packageName")`）。
  4. 电池优化与自启动：默认**不弹** `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` 直申请窗（Google Play 对此权限审批严格且多数跟练休息已被精确闹钟覆盖）；改为跳转 `Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS`（系统电池优化列表，无政策风险）和应用详情页 `Settings.ACTION_APPLICATION_DETAILS_SETTINGS`，让用户选择“无限制”；针对小米/华为/OPPO/vivo/荣耀的自启动管理页可用 `packageManager.resolveActivity` 探测后 `try/catch ActivityNotFoundException` 提供一键直达，失败一律回退应用详情页，替代训记单纯打开公众号网页的做法。
- 跟练页引导提示：只在计时实际可能受影响且未开启对应权限时出现可关闭的内联横幅（非阻断弹窗），关闭状态记忆 7 天而不是永久不再提醒；付费墙与权限弹窗都不得打断正在进行的本组动作或组间休息。

### 7.8 测试与性能验收建议（供下游派生实施票据）
- **纯逻辑单测**：注入 `elapsedRealtimeProvider: () -> Long`，模拟快进、JS/协程卡顿 3 秒、后台跨越提醒秒（如从 61 秒直接跳到 55 秒）、多次 `+15s` 调整、进程重启后锚点回退、正计时提醒后继续走到 9999 秒不溢出。
- **并发/幂等单测**：模拟 Service 协程与 `BroadcastReceiver` 同时到点触发，断言 `soundPlayed` 条件更新只成功一次，音效/通知仅触发一次；手动提前跳过时 Alarm 被取消。
- **性能基准（Macrobenchmark / JankStats）**：App 内休息条更新期间帧率与启动开销；系统悬浮窗质量档 vs 性能档的帧耗时与内存；后台熄屏 10 分钟实测前台 Service 电量消耗（验证 `setUsesChronometer` 方案相较每秒 `notify` 的收益）；校验无任何每秒一次的 Room 写盘。
- **真机矩阵重点**：Android 13/14/15 模拟器 + 至少一台小米/红米（MIUI/HyperOS 自启动与后台限制）+ 华为/荣耀或 OPPO/vivo 真机，验证锁屏/切其他 App/清最近任务卡片后休息是否准时响、悬浮窗是否正常出现与点击回主界面。

---

## 8. 给下游交互原型与实现的接口输入清单
- **交互原型（#32）可直接采用的机制要点**（视觉与文案全部重新设计）：
  - 休息形态两选：倒计时（默认，可 ±调整与跳过）/ 正计时（持续累加，配“N 秒提醒”档位，到点提醒一次后继续走）。
  - 手动休息与自动休息入口区分：勾选完成组按全局“自动弹出休息”偏好触发；组菜单始终保留“手动开始休息”，并覆盖最小化状态直接展示。
  - 三层最小化体验清晰命名：App 内悬浮胶囊（默认、无权限）↔ 系统全局悬浮窗（切后台且已授权时显示、回前台自动收起）↔ 通知栏常驻倒计时卡（前台服务兜底）。
  - 系统悬浮窗若实现：区分免费基础样式与会员进阶样式的能力建议在**设置页与动作开始前**呈现权益标识，休息过程中不弹付费墙。
  - 语音与音效区分：普通力量组间默认“提示音效 + 振动”（可选静音/柔和/响亮三档音效、倒计时末段滴答可选）；系统 TTS 语音提醒作为独立可开关项，避免把“自重循环动作编排播报”与“组间休息提示”混为一个开关（训记 `VoiceSpeech` 实际偏向自重循环编排，普通休息并不用它）。
- **净室实现红线提醒**：上述 `alert.mp3`/`alarm2_enhance.wav`/`alarm3.wav`/`click.mp3` 音频文件及训记 UI 配色、圆环图、文案原文均**不可复制进仓库**；只复用本报告提炼的时间锚点公式、状态机与权限策略。

## 附：关键本机证据位置（只读留存）
- JS 模块原文：`work/xunji/modules/{0,414,4255,4221,4318,4327,4333,4334,4335,4336,4339,5290,5291,5282,5020,5021,6151,5360,5362,5363,5364,5367,5914,6414,6725,2542}.js`
- 词条映射：`work/xunji/zh-CN.json`（`clockwise*`、`countdown_*`、`manuallyStartRestTimer`、`VoiceSpeech`、`minimal`）
- Java 反编译与解码产物（本机 `work/xunji/timers-counters/`）：
  - `AndroidManifest.xml`（权限、`queries TTS_SERVICE`、`RNBackgroundActionsTask` `dataSync`、推送 receiver）
  - `CountdownOverlayModule.java`、`CountdownOverlayModule$2.java`（窗口 `2038`、flags、`canDrawOverlays`、拖动/点击回调、`CountDownTimer` 与 `resolveStageState`）
  - `BackgroundActionsModule.java`、`RNBackgroundActionsTask.java`（`startForeground(92901)`、通知构建、`startService`）
  - `TextToSpeechModule.java`（`TextToSpeech.speak(QUEUE_FLUSH)`、`KEY_PARAM_*`、音频焦点分支）
  - `RNPushNotificationHelper.java`（`canScheduleExactAlarms`、`setExact`/`setExactAndAllowWhileIdle`、`REQUEST_SCHEDULE_EXACT_ALARM`、`createChannel`/`getSoundUri`）
  - `RNPushNotification.java`（`checkPermissions` 与 `requestPermissions` 只取 FCM token）
- 便于检索的解码/断行副本：`work/xunji/timers-counters/js/{4318.cn.js,4339.js,5290.pretty.cn.js,6414.pretty.cn.js,5362.pretty.cn.js,5363.pretty.cn.js,4327.cn.js}`（均为机器断行/解码，仅本机辅助阅读）。
