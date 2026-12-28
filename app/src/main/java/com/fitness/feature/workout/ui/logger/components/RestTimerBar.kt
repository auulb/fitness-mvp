package com.fitness.feature.workout.ui.logger.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitness.app.backup.RestTimerMode
import com.fitness.app.backup.RestVolumeLevel
import com.fitness.feature.workout.timer.RestTimerController
import com.fitness.feature.workout.ui.logger.LoggerUiState

/**
 * 前台非遮挡紧凑组间计时条（边缘进度条 + 迷你圆环）：
 * - 固定在底部操作条/键盘上方，绝不遮挡左侧重量/次数输入框；
 * - 支持倒计时 / 正计时双模式切换、`±15s` 微调、打勾自动计时开关、
 *   `±15s` 是否回写默认休息开关、震动开关与 3 档提示音（静音 / 适中 / 响亮）。
 */
@Composable
fun RestTimerBar(
    state: LoggerUiState,
    onStartRest: () -> Unit,
    onSubtract15: () -> Unit,
    onAdd15: () -> Unit,
    onSkip: () -> Unit,
    onSelectMode: (RestTimerMode) -> Unit,
    onToggleAutoStart: () -> Unit,
    onToggleAdjustUpdatesDefault: () -> Unit,
    onToggleVibrate: () -> Unit,
    onSelectVolume: (RestVolumeLevel) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }

    val primaryColor = MaterialTheme.colorScheme.primary
    val trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    val progress = if (state.isResting) state.restProgress.coerceIn(0f, 1f) else 0f

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier
            .fillMaxWidth()
            .testTag("rest_timer_bar"),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // 顶部极细边缘进度条（零遮挡，一眼看清剩余比例）
            LinearProgressIndicator(
                progress = { progress },
                color = primaryColor,
                trackColor = trackColor,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp),
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // 迷你圆环指示器
                Box(
                    modifier = Modifier.size(26.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(modifier = Modifier.size(24.dp)) {
                        val strokePx = 3.dp.toPx()
                        val inset = strokePx / 2f
                        val arcSize = Size(size.width - strokePx, size.height - strokePx)
                        drawArc(
                            color = trackColor,
                            startAngle = -90f,
                            sweepAngle = 360f,
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = arcSize,
                            style = Stroke(width = strokePx, cap = StrokeCap.Round),
                        )
                        if (progress > 0f) {
                            drawArc(
                                color = primaryColor,
                                startAngle = -90f,
                                sweepAngle = 360f * progress,
                                useCenter = false,
                                topLeft = Offset(inset, inset),
                                size = arcSize,
                                style = Stroke(width = strokePx, cap = StrokeCap.Round),
                            )
                        }
                    }
                    Text(
                        text = if (state.restTimerMode == RestTimerMode.COUNTDOWN) "倒" else "正",
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (state.isResting) primaryColor else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // 时间与模式提示
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable {
                            val next = if (state.restTimerMode == RestTimerMode.COUNTDOWN) {
                                RestTimerMode.STOPWATCH
                            } else {
                                RestTimerMode.COUNTDOWN
                            }
                            onSelectMode(next)
                        },
                ) {
                    Text(
                        text = if (state.isResting) {
                            RestTimerController.formatSeconds(state.restDisplaySeconds)
                        } else {
                            "休 ${RestTimerController.formatSeconds(state.currentExercise?.restSeconds ?: state.restTotalSeconds)}"
                        },
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        color = if (state.isResting) primaryColor else MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = buildString {
                            append(state.restTimerMode.displayName)
                            append(" · ")
                            append(if (state.restAdjustUpdatesDefault) "±改默认" else "仅本次")
                        },
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                TextButton(
                    onClick = onSubtract15,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                    modifier = Modifier
                        .height(26.dp)
                        .testTag("rest_minus_15"),
                ) { Text("-15s", fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }

                TextButton(
                    onClick = onAdd15,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                    modifier = Modifier
                        .height(26.dp)
                        .testTag("rest_plus_15"),
                ) { Text("+15s", fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }

                if (state.isResting) {
                    TextButton(
                        onClick = onSkip,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        modifier = Modifier
                            .height(26.dp)
                            .testTag("rest_skip"),
                    ) { Text("跳过", fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
                } else {
                    TextButton(
                        onClick = onStartRest,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        modifier = Modifier
                            .height(26.dp)
                            .testTag("rest_start"),
                    ) { Text("开始", fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
                }

                IconButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier
                        .size(26.dp)
                        .testTag("rest_prefs_toggle"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Tune,
                        contentDescription = "计时偏好设置",
                        tint = if (expanded) primaryColor else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            // 展开式计时偏好快控条（模式 / 自动开始 / ±回写默认 / 震动 / 3 档提示音）
            AnimatedVisibility(visible = expanded) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(start = 10.dp, end = 10.dp, bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RestTimerMode.entries.forEach { mode ->
                        CompactOptionChip(
                            label = mode.displayName,
                            selected = state.restTimerMode == mode,
                            onClick = { onSelectMode(mode) },
                        )
                    }
                    CompactOptionChip(
                        label = if (state.restAutoStart) "自动计时:开" else "自动计时:关",
                        selected = state.restAutoStart,
                        onClick = onToggleAutoStart,
                    )
                    CompactOptionChip(
                        label = if (state.restAdjustUpdatesDefault) "±改默认:开" else "±改默认:关",
                        selected = state.restAdjustUpdatesDefault,
                        onClick = onToggleAdjustUpdatesDefault,
                    )
                    CompactOptionChip(
                        label = if (state.vibrateOnButton) "震动:开" else "震动:关",
                        selected = state.vibrateOnButton,
                        onClick = onToggleVibrate,
                    )
                    RestVolumeLevel.entries.forEach { level ->
                        CompactOptionChip(
                            label = "音:${level.displayName}",
                            selected = state.restVolumeLevel == level,
                            onClick = { onSelectVolume(level) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactOptionChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
    ) {
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}
