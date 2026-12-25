// PROTOTYPE (throwaway): 三个结构不同的跟练页变体（A 手账表格 / B 当前组舞台 / C 数据驾驶舱）。
package com.fitness.app.prototype

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitness.core.ui.theme.FitnessAccent
import com.fitness.core.ui.theme.FitnessMaxAccent
import com.fitness.core.ui.theme.FitnessOnAccent
import com.fitness.feature.workout.ui.components.ExerciseLottie

@Composable
private fun MetricPill(text: String, accent: Boolean = false) {
    Surface(
        color = if (accent) FitnessAccent.copy(alpha = 0.15f) else MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(6.dp),
    ) {
        Text(
            text,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (accent) FitnessAccent else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun DropEditor(s: ProtoSet, updateDrops: (List<ProtoDropSegment>) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(8.dp))
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("递减段（不计热身，容量全额累加）", fontSize = 11.sp, color = FitnessMaxAccent)
        s.drops.forEachIndexed { di, d ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("第${di + 1}减", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = {
                    updateDrops(s.drops.mapIndexed { i, item -> if (i == di) item.copy(weightKg = (item.weightKg - 5.0).coerceAtLeast(5.0)) else item })
                }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) { Text("−5") }
                Text("${fmtKg(d.weightKg)}kg × ${d.reps}", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                OutlinedButton(onClick = {
                    updateDrops(s.drops.mapIndexed { i, item -> if (i == di) item.copy(weightKg = item.weightKg + 5.0) else item })
                }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) { Text("+5") }
                TextButton(onClick = {
                    updateDrops(s.drops.filterIndexed { idx, _ -> idx != di })
                }) { Text("删", color = MaterialTheme.colorScheme.error, fontSize = 11.sp) }
            }
        }
        TextButton(onClick = {
            updateDrops(s.drops + ProtoDropSegment((s.weightKg * 0.7).coerceAtLeast(5.0), 10))
        }) { Text("+ 加一段递减", fontSize = 12.sp, color = FitnessAccent) }
    }
}

// ======================== Variant A：手账表格流 ========================
@Composable
fun VariantA(state: ProtoSessionState) {
    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        ProtoTopBar(state)
        NoticeStrip(state.inlineNotice)

        // 紧凑示范与指标速览条
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
                .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp))
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ExerciseLottie(
                lottieAsset = state.currentExercise.lottieAsset,
                thumbnailAsset = state.currentExercise.thumbnailAsset,
                isPlaying = !state.minimized,
                modifier = Modifier.size(72.dp).clip(RoundedCornerShape(8.dp)),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(state.currentExercise.name, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text(state.currentExercise.targetLabel, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MetricPill("实时容量 ${state.liveVolumeKg()} kg", accent = true)
                    MetricPill("1RM ${fmtKg(state.brzycki1rm(state.currentSet.weightKg, state.currentSet.reps))}kg")
                }
            }
        }

        // 动作切换胶囊
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            state.exercises.forEachIndexed { idx, ex ->
                val sel = idx == state.currentExerciseIndex
                Surface(
                    color = if (sel) FitnessAccent else MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.clickable { state.selectSet(idx, ex.sets.indexOfFirst { !it.done }.coerceAtLeast(0)) },
                ) {
                    Text(
                        "${idx + 1}. ${ex.name} (${ex.sets.count { it.done }}/${ex.sets.size})",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (sel) FitnessOnAccent else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }

        // 手账表格（可滚动）
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("勾", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(28.dp))
                Text("类型", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(42.dp))
                Text("重量×次数", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                Text("RPE", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(48.dp))
                Text("备注", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(36.dp))
            }
            state.currentExercise.sets.forEachIndexed { sIdx, s ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (sIdx == state.selectedSetIndex) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface
                    ),
                    modifier = Modifier.fillMaxWidth().border(
                        width = if (sIdx == state.selectedSetIndex) 1.5.dp else 0.dp,
                        color = if (sIdx == state.selectedSetIndex) FitnessAccent else Color.Transparent,
                        shape = RoundedCornerShape(12.dp),
                    ).clickable { state.selectedSetIndex = sIdx },
                ) {
                    Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            // 勾选框
                            Box(
                                modifier = Modifier.size(26.dp).background(
                                    if (s.done) FitnessAccent else Color.Transparent, RoundedCornerShape(6.dp)
                                ).border(1.5.dp, if (s.done) FitnessAccent else MaterialTheme.colorScheme.outline, RoundedCornerShape(6.dp))
                                    .clickable { state.updateSet(state.currentExerciseIndex, sIdx) { it.copy(done = !it.done) } },
                                contentAlignment = Alignment.Center,
                            ) { if (s.done) Text("✓", color = FitnessOnAccent, fontWeight = FontWeight.Bold, fontSize = 14.sp) }
                            Spacer(modifier = Modifier.width(8.dp))
                            SetTypeTag(s.type, onClick = {
                                state.selectedSetIndex = sIdx
                                state.cycleSetType(s)
                            }, compact = true)
                            Spacer(modifier = Modifier.width(8.dp))
                            Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("−", fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable {
                                    state.selectedSetIndex = sIdx
                                    state.updateCurrentSet { it.copy(weightKg = (it.weightKg - 2.5).coerceAtLeast(0.0)) }
                                }.padding(4.dp))
                                Text("${fmtKg(s.weightKg)}×${s.reps}", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                Text("+", fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable {
                                    state.selectedSetIndex = sIdx
                                    state.updateCurrentSet { it.copy(weightKg = it.weightKg + 2.5) }
                                }.padding(4.dp))
                            }
                            Text(
                                if (s.rpe != null) "${s.rpe}" else "—",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (s.rpe != null) FitnessMaxAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.width(44.dp).clickable {
                                    state.selectedSetIndex = sIdx
                                    state.updateCurrentSet { it.copy(rpe = state.cycleRpe(it.rpe)) }
                                }.padding(vertical = 6.dp),
                            )
                            Text(
                                if (s.comment.isNotBlank()) "✎●" else "✎",
                                fontSize = 13.sp,
                                color = if (s.comment.isNotBlank()) FitnessAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.width(32.dp).clickable {
                                    state.selectedSetIndex = sIdx
                                    state.updateCurrentSet { it.copy(showCommentInput = !it.showCommentInput) }
                                }.padding(vertical = 6.dp),
                            )
                        }
                        if (s.showCommentInput) {
                            OutlinedTextField(
                                value = s.comment,
                                onValueChange = { v -> state.updateSet(state.currentExerciseIndex, sIdx) { it.copy(comment = v) } },
                                placeholder = { Text("写组备注（如：底端停顿1秒）", fontSize = 12.sp) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else if (s.comment.isNotBlank()) {
                            Text(s.comment, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (s.type == ProtoSetType.DROP_SET) {
                            DropEditor(s) { next ->
                                state.updateSet(state.currentExerciseIndex, sIdx) { it.copy(drops = next) }
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }

        // 底部常驻工具坞
        Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 8.dp) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (state.timerMode == ProtoTimerMode.COUNTDOWN) "休 ${fmtSec(state.restRemainingSec)}" else "正 ${fmtSec(state.stopwatchSec)}",
                        fontWeight = FontWeight.Bold, color = FitnessAccent, fontSize = 15.sp,
                    )
                    TextButton(onClick = { state.timerMode = if (state.timerMode == ProtoTimerMode.COUNTDOWN) ProtoTimerMode.STOPWATCH else ProtoTimerMode.COUNTDOWN }) { Text("正/倒切换", fontSize = 11.sp) }
                    TextButton(onClick = { state.restRemainingSec += 15 }) { Text("+15s", fontSize = 11.sp) }
                    Spacer(modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = { state.showPlateSheet = true }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) { Text("杠铃片", fontSize = 12.sp) }
                }
                Button(
                    onClick = { state.completeSelectedSet() },
                    colors = ButtonDefaults.buttonColors(containerColor = FitnessAccent, contentColor = FitnessOnAccent),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("完成本组（选中第 ${state.currentSet.index + 1} 组 · ${fmtKg(state.currentSet.weightKg)}kg×${state.currentSet.reps}）", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

// ======================== Variant B：当前组舞台 ========================
@Composable
fun VariantB(state: ProtoSessionState) {
    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        ProtoTopBar(state)
        NoticeStrip(state.inlineNotice)

        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 大示范舞台（非可视/最小化时冻结 Lottie）
            Box(modifier = Modifier.fillMaxWidth().height(185.dp).clip(RoundedCornerShape(16.dp))) {
                ExerciseLottie(
                    lottieAsset = state.currentExercise.lottieAsset,
                    thumbnailAsset = state.currentExercise.thumbnailAsset,
                    isPlaying = !state.minimized,
                    modifier = Modifier.fillMaxSize(),
                )
                Surface(color = Color(0xCC0D0F12), shape = RoundedCornerShape(8.dp), modifier = Modifier.align(Alignment.TopStart).padding(10.dp)) {
                    Text("${state.currentExercise.name} · 第 ${state.currentSet.index + 1} 组", fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
                }
                Surface(color = Color(0xCC0D0F12), shape = RoundedCornerShape(8.dp), modifier = Modifier.align(Alignment.TopEnd).padding(10.dp)) {
                    Text("1RM ≈ ${fmtKg(state.brzycki1rm(state.currentSet.weightKg, state.currentSet.reps))}kg", fontSize = 12.sp, color = FitnessAccent, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
                }
                Surface(color = Color(0xCC0D0F12), shape = RoundedCornerShape(8.dp), modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp)) {
                    Text("本练容量 ${state.liveVolumeKg()} kg", fontSize = 12.sp, color = FitnessAccent, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
                }
            }

            // 已完成组时间线胶囊（点击切换舞台当前组）
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                state.currentExercise.sets.forEachIndexed { idx, s ->
                    val sel = idx == state.selectedSetIndex
                    Surface(
                        color = if (sel) FitnessAccent else MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier.clickable { state.selectedSetIndex = idx },
                    ) {
                        Text(
                            "${if (s.done) "✓" else ""}组${s.index + 1}·${s.type.short} ${fmtKg(s.weightKg)}×${s.reps}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (sel) FitnessOnAccent else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
            }

            // 当前组聚焦大卡
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    // 组类型三段分段开关
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ProtoSetType.values().forEach { t ->
                            val s = state.currentSet
                            val selected = s.type == t
                            Surface(
                                color = if (selected) (if (t == ProtoSetType.DROP_SET) FitnessMaxAccent else FitnessAccent) else MaterialTheme.colorScheme.surface,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f).clickable {
                                    if (t == s.type) return@clickable
                                    // 直接切到目标类型（复用类型循环直到命中，但这里直接设置并校验 Free）
                                    if (t == ProtoSetType.DROP_SET && !state.previewProUnlocked) {
                                        state.inlineNotice = "Pro 预览提示：递减组需 Pro 权益；正式版在动作开始前编排开启，跟练中绝不弹付费窗打断（当前 Free 预览限制，可切顶部 Pro 视角）"
                                    } else {
                                        state.updateCurrentSet { cur ->
                                            cur.copy(
                                                type = t,
                                                drops = if (t == ProtoSetType.DROP_SET && cur.drops.isEmpty()) listOf(ProtoDropSegment(cur.weightKg * 0.75, maxOf(6, cur.reps - 2))) else cur.drops,
                                            )
                                        }
                                    }
                                }.height(46.dp),
                            ) {
                                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Text(t.label, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = if (selected) FitnessOnAccent else MaterialTheme.colorScheme.onSurface)
                                }
                            }
                        }
                    }

                    // 大字号重量与次数步进
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround, verticalAlignment = Alignment.CenterVertically) {
                        StepperControl(
                            label = "重量 (kg)",
                            valueText = fmtKg(state.currentSet.weightKg),
                            onMinus = { state.updateCurrentSet { it.copy(weightKg = (it.weightKg - 2.5).coerceAtLeast(0.0)) } },
                            onPlus = { state.updateCurrentSet { it.copy(weightKg = it.weightKg + 2.5) } },
                            large = true,
                        )
                        StepperControl(
                            label = "次数",
                            valueText = "${state.currentSet.reps}",
                            onMinus = { state.updateCurrentSet { it.copy(reps = (it.reps - 1).coerceAtLeast(1)) } },
                            onPlus = { state.updateCurrentSet { it.copy(reps = (it.reps + 1).coerceAtMost(50)) } },
                            large = true,
                        )
                    }

                    // RPE 色阶横排
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("RPE 强度", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                            if (!state.previewProUnlocked) Text("Pro", fontSize = 11.sp, color = FitnessMaxAccent, fontWeight = FontWeight.Bold)
                        }
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ProtoSessionState.RPE_PRESETS.forEach { r ->
                                val selected = state.currentSet.rpe == r
                                Surface(
                                    color = if (selected) rpeColor(r) else MaterialTheme.colorScheme.surface,
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.clickable { state.setRpeValue(if (selected) null else r) },
                                ) {
                                    Text(
                                        if (r == r.toLong().toFloat()) "${r.toInt()}" else "$r",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (selected) FitnessOnAccent else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    )
                                }
                            }
                        }
                    }

                    if (state.currentSet.type == ProtoSetType.DROP_SET) {
                        DropEditor(state.currentSet) { next ->
                            state.updateCurrentSet { it.copy(drops = next) }
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { state.updateCurrentSet { it.copy(showCommentInput = !it.showCommentInput) } }) {
                            Text(if (state.currentSet.showCommentInput) "收起组备注" else if (state.currentSet.comment.isBlank()) "+ 添加组备注" else "组备注：${state.currentSet.comment}", fontSize = 12.sp)
                        }
                    }
                    if (state.currentSet.showCommentInput) {
                        OutlinedTextField(
                            value = state.currentSet.comment,
                            onValueChange = { v -> state.updateCurrentSet { it.copy(comment = v) } },
                            placeholder = { Text("记录这一组的感受或动作要点") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    Button(
                        onClick = { state.completeSelectedSet() },
                        colors = ButtonDefaults.buttonColors(containerColor = FitnessAccent, contentColor = FitnessOnAccent),
                        modifier = Modifier.fillMaxWidth().height(54.dp),
                    ) {
                        Text(
                            if (state.currentSet.done) "取消第 ${state.currentSet.index + 1} 组勾选" else "完成第 ${state.currentSet.index + 1} 组 · ${fmtKg(state.currentSet.weightKg)}kg×${state.currentSet.reps}",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            // 紧凑计时与工具行
            TimerControlCard(state, compact = true)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = { state.showPlateSheet = true }, modifier = Modifier.weight(1f)) { Text("杠铃片计算") }
                OutlinedButton(onClick = { state.minimized = true }, modifier = Modifier.weight(1f)) { Text("最小化悬浮") }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

// ======================== Variant C：数据驾驶舱 ========================
@Composable
fun VariantC(state: ProtoSessionState) {
    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(modifier = Modifier.fillMaxSize()) {
            ProtoTopBar(state)
            NoticeStrip(state.inlineNotice)

            // 顶部仪表带：容量 / 1RM / 双计时
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.weight(1f)) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text("实时容量", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("${state.liveVolumeKg()}", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = FitnessAccent)
                        Text("kg · 不含热身", fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.weight(1f)) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text("当前 1RM", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(fmtKg(state.brzycki1rm(state.currentSet.weightKg, state.currentSet.reps)), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Text("kg · Brzycki", fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.weight(1.35f).clickable {
                        state.timerMode = if (state.timerMode == ProtoTimerMode.COUNTDOWN) ProtoTimerMode.STOPWATCH else ProtoTimerMode.COUNTDOWN
                    },
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(if (state.timerMode == ProtoTimerMode.COUNTDOWN) "倒计时（点切正计时）" else "正计时（点切倒计时）", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            if (state.timerMode == ProtoTimerMode.COUNTDOWN) fmtSec(state.restRemainingSec) else fmtSec(state.stopwatchSec),
                            fontSize = 20.sp, fontWeight = FontWeight.Bold, color = FitnessAccent,
                        )
                        Text(if (state.timerRunning) "运行中 · 通知栏同步" else "已暂停", fontSize = 9.sp, color = FitnessMaxAccent)
                    }
                }
            }

            // 全训练动作卡堆叠
            Column(
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                state.exercises.forEachIndexed { exIdx, ex ->
                    val isCurrent = exIdx == state.currentExerciseIndex
                    Card(
                        colors = CardDefaults.cardColors(containerColor = if (isCurrent) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth().clickable { if (!isCurrent) state.selectSet(exIdx, ex.sets.indexOfFirst { !it.done }.coerceAtLeast(0)) },
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                ExerciseLottie(
                                    lottieAsset = ex.lottieAsset,
                                    thumbnailAsset = ex.thumbnailAsset,
                                    isPlaying = isCurrent && !state.minimized, // 非当前动作冻结动画（性能约束）
                                    modifier = Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(ex.name, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                    Text("${ex.targetLabel} · 已完成 ${ex.sets.count { it.done }}/${ex.sets.size}", fontSize = 11.sp, color = if (isCurrent) FitnessAccent else MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            // 组块网格（两列平铺，点击选中组进入底部编辑坞）
                            ex.sets.chunked(2).forEach { pair ->
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    pair.forEach { s ->
                                        val sIdx = ex.sets.indexOf(s)
                                        val selected = isCurrent && sIdx == state.selectedSetIndex
                                        Surface(
                                            color = if (selected) FitnessAccent.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surface,
                                            shape = RoundedCornerShape(10.dp),
                                            border = androidx.compose.foundation.BorderStroke(
                                                if (selected) 1.5.dp else 1.dp,
                                                if (selected) FitnessAccent else MaterialTheme.colorScheme.outline,
                                            ),
                                            modifier = Modifier.weight(1f).clickable { state.selectSet(exIdx, sIdx) },
                                        ) {
                                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                                    Text("组 ${s.index + 1} · ${s.type.label}", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (s.done) FitnessAccent else MaterialTheme.colorScheme.onSurface)
                                                    Text(if (s.done) "✓" else "○", fontSize = 12.sp, color = if (s.done) FitnessAccent else MaterialTheme.colorScheme.onSurfaceVariant)
                                                }
                                                Text("${fmtKg(s.weightKg)} kg × ${s.reps}", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                                Text("RPE ${s.rpe?.toString() ?: "—"}${if (s.comment.isNotBlank()) " · 有备注" else ""}", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                    }
                                    if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(110.dp))
            }

            // 选中组常驻底部编辑坞（不弹窗、不打断浏览）
            Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 12.dp) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("正在编辑：${state.currentExercise.name} · 第 ${state.currentSet.index + 1} 组", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = FitnessAccent, modifier = Modifier.weight(1f))
                        ProtoSessionTypePills(state)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("−", fontSize = 20.sp, modifier = Modifier.clickable { state.updateCurrentSet { it.copy(weightKg = (it.weightKg - 2.5).coerceAtLeast(0.0)) } }.padding(6.dp))
                        Text("${fmtKg(state.currentSet.weightKg)}kg", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Text("+", fontSize = 20.sp, modifier = Modifier.clickable { state.updateCurrentSet { it.copy(weightKg = it.weightKg + 2.5) } }.padding(6.dp))
                        Text("−", fontSize = 20.sp, modifier = Modifier.clickable { state.updateCurrentSet { it.copy(reps = (it.reps - 1).coerceAtLeast(1)) } }.padding(6.dp))
                        Text("${state.currentSet.reps}次", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Text("+", fontSize = 20.sp, modifier = Modifier.clickable { state.updateCurrentSet { it.copy(reps = it.reps + 1) } }.padding(6.dp))
                        Text(
                            "RPE ${state.currentSet.rpe ?: "—"}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = FitnessMaxAccent,
                            modifier = Modifier.clickable { state.updateCurrentSet { it.copy(rpe = state.cycleRpe(it.rpe)) } }.padding(6.dp),
                        )
                        Spacer(modifier = Modifier.weight(1f))
                        Button(
                            onClick = { state.completeSelectedSet() },
                            colors = ButtonDefaults.buttonColors(containerColor = FitnessAccent, contentColor = FitnessOnAccent),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        ) { Text(if (state.currentSet.done) "取消完成" else "完成本组", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = state.currentSet.comment,
                            onValueChange = { v -> state.updateCurrentSet { it.copy(comment = v) } },
                            placeholder = { Text("组备注（直接输入）", fontSize = 11.sp) },
                            singleLine = true,
                            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp),
                            modifier = Modifier.weight(1f).height(48.dp),
                        )
                    }
                }
            }
        }

        // 右侧杠铃片抽屉拉手
        Surface(
            color = FitnessMaxAccent,
            shape = RoundedCornerShape(topStart = 14.dp, bottomStart = 14.dp),
            shadowElevation = 8.dp,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .clickable { state.showPlateSheet = true },
        ) {
            Text(
                "杠\n铃\n片\n抽\n屉",
                fontSize = 12.sp,
                lineHeight = 15.sp,
                fontWeight = FontWeight.Bold,
                color = FitnessOnAccent,
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 14.dp),
            )
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.ProtoSessionTypePills(state: ProtoSessionState) {
    ProtoSetType.values().forEach { t ->
        val sel = state.currentSet.type == t
        Box(
            modifier = Modifier
                .background(if (sel) FitnessAccent else MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(6.dp))
                .clickable {
                    if (t == state.currentSet.type) return@clickable
                    if (t == ProtoSetType.DROP_SET && !state.previewProUnlocked) {
                        state.inlineNotice = "Pro 预览提示：递减组需 Pro 权益（切顶部 Pro 视角即可试填）"
                    } else {
                        state.updateCurrentSet { cur ->
                            cur.copy(
                                type = t,
                                drops = if (t == ProtoSetType.DROP_SET && cur.drops.isEmpty()) listOf(ProtoDropSegment(cur.weightKg * 0.75, maxOf(6, cur.reps - 2))) else cur.drops,
                            )
                        }
                    }
                }
                .padding(horizontal = 7.dp, vertical = 4.dp),
        ) {
            Text(t.short, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (sel) FitnessOnAccent else MaterialTheme.colorScheme.onSurface)
        }
        Spacer(modifier = Modifier.width(4.dp))
    }
}
