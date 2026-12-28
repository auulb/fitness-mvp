package com.fitness.feature.workout.ui.logger.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitness.app.backup.RestTimerMode
import com.fitness.feature.workout.timer.ActiveWorkoutState
import com.fitness.feature.workout.timer.ActiveWorkoutTracker
import com.fitness.feature.workout.timer.RestTimerController
import kotlinx.coroutines.delay

/**
 * 原生 App 内紧凑「进行中训练」状态条（零悬浮窗权限，不申请 SYSTEM_ALERT_WINDOW）：
 * - 用户切到其他 Tab 时常驻在 BottomNavigation 上方；
 * - 实时展示 `继续训练 MM:SS` 与当前训练标题（若正在休息同时显示紧凑休息时间）；
 * - 点击主体一键回到训练页，点击右侧关闭图标弹确认框后放弃草稿。
 */
@Composable
fun ActiveWorkoutBar(
    activeState: ActiveWorkoutState,
    tracker: ActiveWorkoutTracker,
    onResume: () -> Unit,
    onConfirmDiscard: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!activeState.isActive) return

    var elapsedSeconds by remember(activeState.sessionUuid) {
        mutableIntStateOf(tracker.elapsedSecondsNow())
    }
    var showDiscardDialog by remember { mutableStateOf(false) }

    LaunchedEffect(activeState.isActive, activeState.sessionUuid) {
        while (activeState.isActive) {
            elapsedSeconds = tracker.elapsedSecondsNow()
            delay(1000L)
        }
    }

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text("放弃当前训练草稿？", fontWeight = FontWeight.Bold) },
            text = { Text("放弃后「${activeState.title.ifBlank { "当前训练" }}」的未完成草稿将被移除，无法恢复。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDiscardDialog = false
                        onConfirmDiscard()
                    },
                ) {
                    Text("放弃草稿", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) {
                    Text("继续训练")
                }
            },
        )
    }

    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        shadowElevation = 4.dp,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onResume)
            .testTag("active_workout_bar"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.PlayArrow,
                    contentDescription = "继续训练",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(18.dp),
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "继续训练 ${RestTimerController.formatSeconds(elapsedSeconds)}",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    val rest = activeState.restSnapshot
                    if (rest != null && rest.isRunning) {
                        val prefix = if (rest.mode == RestTimerMode.COUNTDOWN) "休" else "正"
                        Surface(
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(6.dp),
                        ) {
                            Text(
                                text = "$prefix ${RestTimerController.formatSeconds(rest.displaySeconds)}",
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                if (activeState.title.isNotBlank()) {
                    Text(
                        text = activeState.title,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(modifier = Modifier.width(2.dp))
            IconButton(
                onClick = { showDiscardDialog = true },
                modifier = Modifier
                    .size(30.dp)
                    .testTag("active_workout_discard_button"),
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "放弃训练草稿",
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
