// PROTOTYPE (throwaway): 原型共享组件，非生产代码。
package com.fitness.app.prototype

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitness.core.ui.theme.FitnessAccent
import com.fitness.core.ui.theme.FitnessDanger
import com.fitness.core.ui.theme.FitnessMaxAccent
import com.fitness.core.ui.theme.FitnessOnAccent
import com.fitness.core.ui.theme.FitnessTextMuted
import kotlinx.coroutines.delay

fun fmtSec(sec: Int): String {
    val s = sec.coerceAtLeast(0)
    return String.format(java.util.Locale.US, "%02d:%02d", s / 60, s % 60)
}

fun fmtKg(kg: Double): String =
    if (kg == kg.toLong().toDouble()) "${kg.toLong()}" else String.format(java.util.Locale.US, "%.1f", kg)

fun rpeColor(rpe: Float?): Color = when {
    rpe == null -> Color(0xFF2A3342)
    rpe >= 9.5f -> Color(0xFFE85D5D)
    rpe >= 8.5f -> Color(0xFFFF9F43)
    else -> Color(0xFF7BC950)
}

@Composable
fun ProtoTopBar(
    state: ProtoSessionState,
    title: String = "推日力量 · 杠铃卧推",
) {
    LaunchedEffect(state.timerRunning, state.timerMode, state.restRemainingSec, state.stopwatchSec) {
        while (state.timerRunning) {
            delay(1000L)
            if (state.timerMode == ProtoTimerMode.COUNTDOWN) {
                if (state.restRemainingSec > 0) state.restRemainingSec -= 1
                else state.timerRunning = false
            } else {
                state.stopwatchSec += 1
            }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = { state.inlineNotice = "原型模式：返回即最小化到悬浮胶囊（点右上角「最小化」试试）"; state.minimized = true }) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = MaterialTheme.colorScheme.onBackground)
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(
                "已练 24:18 · 完成 ${state.totalDoneSets()}/${state.totalSets()} 组",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // Pro 视角开关（验证跟练中 Free 点 Pro 项只轻提示不弹窗）
        Surface(
            color = if (state.previewProUnlocked) FitnessMaxAccent.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier
                .clickable {
                    state.previewProUnlocked = !state.previewProUnlocked
                    state.inlineNotice = if (state.previewProUnlocked) "已切换为 Pro 视角：RPE、递减组均可直接体验" else "已切换为 Free 视角：点 RPE 或递减组只会出现轻提示、绝不弹付费窗打断跟练"
                }
                .padding(horizontal = 8.dp, vertical = 6.dp),
        ) {
            Text(
                if (state.previewProUnlocked) "Pro 视角" else "Free 视角",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = if (state.previewProUnlocked) FitnessMaxAccent else MaterialTheme.colorScheme.onSurface,
            )
        }
        Spacer(modifier = Modifier.width(4.dp))
        TextButton(onClick = { state.minimized = true }) {
            Text("最小化", fontSize = 12.sp, color = FitnessAccent)
        }
    }
}

@Composable
fun NoticeStrip(text: String?) {
    if (text.isNullOrBlank()) return
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 3.dp)
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp)),
    ) {
        Text(
            text,
            fontSize = 11.sp,
            color = FitnessAccent,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}

@Composable
fun SetTypeTag(
    type: ProtoSetType,
    onClick: () -> Unit,
    compact: Boolean = false,
) {
    val bg = when (type) {
        ProtoSetType.WARM_UP -> Color(0xFF264653)
        ProtoSetType.WORKING -> FitnessAccent
        ProtoSetType.DROP_SET -> FitnessMaxAccent
    }
    val fg = if (type == ProtoSetType.WARM_UP) Color(0xFFE8F7F9) else FitnessOnAccent
    Box(
        modifier = Modifier
            .background(bg, RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = if (compact) 7.dp else 10.dp, vertical = if (compact) 4.dp else 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (compact) type.short else type.label,
            fontSize = if (compact) 11.sp else 13.sp,
            fontWeight = FontWeight.Bold,
            color = fg,
        )
    }
}

@Composable
fun StepperControl(
    label: String,
    valueText: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    minusLabel: String = "-2.5",
    plusLabel: String = "+2.5",
    large: Boolean = false,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, fontSize = if (large) 13.sp else 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (large) 10.dp else 4.dp)) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .size(if (large) 54.dp else 32.dp)
                    .clickable(onClick = onMinus),
            ) {
                Box(contentAlignment = Alignment.Center) { Text("−", fontSize = if (large) 24.sp else 16.sp, fontWeight = FontWeight.Bold) }
            }
            Text(valueText, fontSize = if (large) 34.sp else 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 2.dp))
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .size(if (large) 54.dp else 32.dp)
                    .clickable(onClick = onPlus),
            ) {
                Box(contentAlignment = Alignment.Center) { Text("+", fontSize = if (large) 24.sp else 16.sp, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

@Composable
fun TimerControlCard(state: ProtoSessionState, compact: Boolean = false) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(if (compact) 10.dp else 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier
                        .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp))
                        .padding(3.dp)
                ) {
                    ProtoTimerMode.values().forEach { mode ->
                        val selected = state.timerMode == mode
                        Box(
                            modifier = Modifier
                                .background(if (selected) FitnessAccent else Color.Transparent, RoundedCornerShape(6.dp))
                                .clickable {
                                    state.timerMode = mode
                                    state.timerRunning = true
                                    if (mode == ProtoTimerMode.COUNTDOWN) state.restRemainingSec = state.restTotalSec
                                }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            Text(
                                if (mode == ProtoTimerMode.COUNTDOWN) "倒计时" else "正计时",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (selected) FitnessOnAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.weight(1f))
                if (state.timerMode == ProtoTimerMode.COUNTDOWN) {
                    Text(
                        fmtSec(state.restRemainingSec),
                        fontSize = if (compact) 20.sp else 26.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (state.restRemainingSec <= 10) FitnessDanger else FitnessAccent,
                    )
                } else {
                    Column(horizontalAlignment = Alignment.End) {
                        Text(fmtSec(state.stopwatchSec), fontSize = if (compact) 20.sp else 26.sp, fontWeight = FontWeight.Bold, color = FitnessAccent)
                        if (state.stopwatchSec >= state.stopwatchAlertSec) {
                            Text("已超目标 · 继续计时", fontSize = 10.sp, color = FitnessMaxAccent)
                        }
                    }
                }
            }
            if (state.timerMode == ProtoTimerMode.COUNTDOWN) {
                LinearProgressIndicator(
                    progress = { (state.restRemainingSec.toFloat() / state.restTotalSec.coerceAtLeast(1)).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = {
                    if (state.timerMode == ProtoTimerMode.COUNTDOWN) {
                        state.restRemainingSec = (state.restRemainingSec + 15).coerceAtMost(599)
                    } else state.stopwatchSec = 0
                }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                    Text(if (state.timerMode == ProtoTimerMode.COUNTDOWN) "+15s" else "归零", fontSize = 12.sp)
                }
                OutlinedButton(onClick = {
                    if (state.timerMode == ProtoTimerMode.COUNTDOWN) {
                        state.restRemainingSec = state.restTotalSec
                    } else state.stopwatchAlertSec = if (state.stopwatchAlertSec == 90) 60 else 90
                }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                    Text(if (state.timerMode == ProtoTimerMode.COUNTDOWN) "重置" else "提醒线 ${state.stopwatchAlertSec}s", fontSize = 12.sp)
                }
                OutlinedButton(onClick = { state.timerRunning = !state.timerRunning }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                    Text(if (state.timerRunning) "暂停" else "继续", fontSize = 12.sp)
                }
                Spacer(modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    state.restRemainingSec = 0
                    state.inlineNotice = "已跳过休息，回到当前组"
                }) { Text("跳过", fontSize = 12.sp) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlateCalculatorSheet(state: ProtoSessionState) {
    if (!state.showPlateSheet) return
    ModalBottomSheet(
        onDismissRequest = { state.showPlateSheet = false },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("杠铃片计算（免费工具）", fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = { state.showPlateSheet = false }) { Text("收起") }
            }
            Text("左右对称装片 · 0/1 子集和 DP 求同重量最少片数", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

            // 杆重档位
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(20.0 to "标准杆 20kg", 15.0 to "女杆 15kg", 10.0 to "短杆 10kg", 7.5 to "空杆/迷你 7.5kg").forEach { (kg, label) ->
                    val selected = state.barWeightKg == kg
                    Surface(
                        color = if (selected) FitnessAccent else MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.clickable { state.barWeightKg = kg },
                    ) {
                        Text(
                            label,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (selected) FitnessOnAccent else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                        )
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Text("目标总重", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    OutlinedButton(onClick = { state.plateTargetKg = (state.plateTargetKg - 2.5).coerceAtLeast(0.0) }) { Text("−2.5") }
                    Text("${fmtKg(state.plateTargetKg)} kg", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = FitnessAccent)
                    OutlinedButton(onClick = { state.plateTargetKg += 2.5 }) { Text("+2.5") }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(60.0, 80.0, 100.0, 120.0).forEach { quick ->
                    TextButton(onClick = { state.plateTargetKg = quick }) { Text("${quick.toInt()}kg") }
                }
            }

            val (plates, achieved) = ProtoSessionState.solvePlatesPerSide(state.plateTargetKg, state.barWeightKg)
            val exact = kotlin.math.abs(achieved - state.plateTargetKg) <= 0.01

            Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(12.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("单侧挂片（从左到右靠杆套→外侧）", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth().height(64.dp)) {
                        Box(modifier = Modifier.width(44.dp).height(10.dp).background(Color(0xFF98A3B3)))
                        if (plates.isEmpty()) {
                            Text("空杆即可", fontSize = 12.sp, color = FitnessAccent, modifier = Modifier.padding(start = 8.dp))
                        }
                        plates.forEach { p ->
                            val color = when (p) {
                                25.0 -> Color(0xFFD94343)
                                20.0 -> Color(0xFF2E6FDB)
                                15.0 -> Color(0xFFE8C832)
                                10.0 -> Color(0xFF3AA856)
                                5.0 -> Color(0xFFE8ECF2)
                                else -> Color(0xFF8C96A6)
                            }
                            val h = (24 + p * 1.5).coerceAtMost(60.0).dp
                            Box(
                                modifier = Modifier
                                    .width((9 + p / 5).dp)
                                    .height(h)
                                    .background(color, RoundedCornerShape(3.dp)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(fmtKg(p), fontSize = 10.sp, maxLines = 1, softWrap = false, color = Color(0xFF111111), fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    Text(
                        "每边：${if (plates.isEmpty()) "不加片" else plates.joinToString(" + ") { "${fmtKg(it)}kg" }}",
                        fontWeight = FontWeight.Bold,
                    )
                    if (!exact) {
                        Text("⚠ 无法精确凑到目标重量，最接近组合为 ${fmtKg(achieved)} kg（差 ${fmtKg(state.plateTargetKg - achieved)} kg）", color = FitnessMaxAccent, fontSize = 12.sp)
                    }
                }
            }

            OutlinedButton(
                onClick = {
                    state.updateCurrentSet { s -> s.copy(weightKg = achieved) }
                    state.showPlateSheet = false
                    state.inlineNotice = "已把当前组重量回填为 ${fmtKg(achieved)} kg"
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("回填 ${fmtKg(achieved)} kg 到当前选中组") }
        }
    }
}

/** 最小化后的模拟桌面（展示 App 内悬浮胶囊 + 系统悬浮球 + 后台常驻通知形态示意）。 */
@Composable
fun MinimizedSimulationView(state: ProtoSessionState, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(Color(0xFF101318)),
    ) {
        Column(modifier = Modifier.padding(20.dp).padding(top = 40.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("韧核健身 · 首页（模拟切出跟练页）", fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Text("跟练页已最小化，示范动画停止渲染（Compose 不消耗帧），计时在后台继续走。", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(14.dp)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("今日推荐计划", color = FitnessAccent, fontWeight = FontWeight.Bold)
                    Text("胸 + 三头 · 自由力量推日", fontWeight = FontWeight.SemiBold)
                    Text("下方的胶囊和通知卡片都是原型演示的三种最小化形态：", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            // 后台常驻通知形态示意（对应 setUsesChronometer 免每秒刷新方案）
            Surface(color = Color(0xFF1E242F), shape = RoundedCornerShape(12.dp), border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("后台常驻通知形态示意（锁屏/通知栏可见）", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Column {
                            Text("正在训练 · ${state.currentExercise.name}", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            Text(
                                if (state.timerMode == ProtoTimerMode.COUNTDOWN) "组间休息 · 系统 Chronometer 免唤醒走表" else "正计时进行中",
                                fontSize = 11.sp,
                                color = FitnessAccent,
                            )
                        }
                        Text(
                            if (state.timerMode == ProtoTimerMode.COUNTDOWN) fmtSec(state.restRemainingSec) else fmtSec(state.stopwatchSec),
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                            color = FitnessAccent,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text("+15s", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("完成本组", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("返回跟练", fontSize = 12.sp, color = FitnessAccent)
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable {
                if (!state.previewProUnlocked) {
                    state.inlineNotice = "Pro 预览提示：系统级全局悬浮球为 Pro 权益（切到 Pro 视角可预览悬浮球形态）"
                } else state.showFloatingBallPreview = !state.showFloatingBallPreview
            }) {
                Surface(color = if (state.showFloatingBallPreview) FitnessMaxAccent else MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(6.dp)) {
                    Text(
                        if (state.showFloatingBallPreview) "✓ 系统悬浮球示意已开（Pro）" else "开启系统级悬浮球示意（Pro）",
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        color = if (state.showFloatingBallPreview) FitnessOnAccent else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }

        // App 内悬浮胶囊（默认开，Free）
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(30.dp),
            border = androidx.compose.foundation.BorderStroke(2.dp, FitnessAccent),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 8.dp)
                .clickable { state.minimized = false },
        ) {
            Row(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("训练中", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = FitnessAccent)
                Text(
                    if (state.timerMode == ProtoTimerMode.COUNTDOWN) "休息 ${fmtSec(state.restRemainingSec)}" else "计时 ${fmtSec(state.stopwatchSec)}",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text("点我回到跟练 ›", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        if (state.showFloatingBallPreview) {
            Surface(
                color = FitnessMaxAccent,
                shape = CircleShape,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 16.dp)
                    .size(66.dp)
                    .clickable { state.minimized = false },
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Text(fmtSec(state.restRemainingSec), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = FitnessOnAccent)
                    Text("悬浮", fontSize = 10.sp, color = FitnessOnAccent)
                }
            }
        }
    }
}

/** 底部浮动变体切换条（明显区别于产品 UI，仅原型用）。 */
@Composable
fun FloatingVariantSwitcher(current: String, onSwitch: (String) -> Unit) {
    val order = listOf("A", "B", "C")
    val names = mapOf("A" to "A · 手账表格流", "B" to "B · 当前组舞台", "C" to "C · 数据驾驶舱")
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(bottom = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            color = Color(0xFFFFD400),
            shape = RoundedCornerShape(28.dp),
            shadowElevation = 10.dp,
            modifier = Modifier.border(2.dp, Color(0xFF111111), RoundedCornerShape(28.dp)),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)) {
                Text(
                    "◀",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF111111),
                    modifier = Modifier
                        .clickable {
                            val next = order[(order.indexOf(current) + order.size - 1) % order.size]
                            onSwitch(next)
                        }
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                )
                Text(
                    "原型切换  ${names[current] ?: current}",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF111111),
                    modifier = Modifier
                        .clickable { onSwitch(order[(order.indexOf(current) + 1) % order.size]) }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                )
                Text(
                    "▶",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF111111),
                    modifier = Modifier
                        .clickable { onSwitch(order[(order.indexOf(current) + 1) % order.size]) }
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                )
            }
        }
    }
}
