package com.fitness.feature.workout.ui.logger.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fitness.feature.workout.ui.logger.SessionTimeEditor
import com.fitness.feature.workout.ui.logger.ValidatedSessionTimeRange
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/**
 * 调整开始/结束时间弹窗：强制锁定原所属日历日期，严禁跨日/跨月修改。
 */
@Composable
fun SessionTimeEditDialog(
    startedAtEpochMs: Long,
    finishedAtEpochMs: Long?,
    zoneId: ZoneId = ZoneId.systemDefault(),
    onConfirm: (startHour: Int, startMinute: Int, endHour: Int, endMinute: Int) -> Result<ValidatedSessionTimeRange>,
    onDismiss: () -> Unit,
) {
    val startZdt = remember(startedAtEpochMs) { Instant.ofEpochMilli(startedAtEpochMs).atZone(zoneId) }
    val endZdt = remember(finishedAtEpochMs, startedAtEpochMs) {
        Instant.ofEpochMilli(finishedAtEpochMs ?: startedAtEpochMs).atZone(zoneId)
    }
    val lockedDate = remember(startZdt) { startZdt.toLocalDate() }

    var startHour by remember { mutableIntStateOf(startZdt.hour) }
    var startMinute by remember { mutableIntStateOf(startZdt.minute) }
    var endHour by remember { mutableIntStateOf(endZdt.hour) }
    var endMinute by remember { mutableIntStateOf(endZdt.minute) }
    var errorText by remember { mutableStateOf<String?>(null) }

    val preview = SessionTimeEditor.validateDateLockedTimeRange(
        originalDate = lockedDate,
        newStartHour = startHour,
        newStartMinute = startMinute,
        newEndHour = endHour,
        newEndMinute = endMinute,
        zoneId = zoneId,
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("调整开始/结束时间", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "已锁定日期：$lockedDate（不可跨日或跨月移动）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                TimeStepperRow(
                    label = "开始时间",
                    hour = startHour,
                    minute = startMinute,
                    onHourChange = { startHour = (it + 24) % 24; errorText = null },
                    onMinuteChange = { startMinute = (it + 60) % 60; errorText = null },
                )
                TimeStepperRow(
                    label = "结束时间",
                    hour = endHour,
                    minute = endMinute,
                    onHourChange = { endHour = (it + 24) % 24; errorText = null },
                    onMinuteChange = { endMinute = (it + 60) % 60; errorText = null },
                )
                val activeError = errorText ?: preview.exceptionOrNull()?.message
                if (activeError != null) {
                    Text(
                        activeError,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                } else {
                    val mins = (preview.getOrNull()?.durationSec ?: 0) / 60
                    Text(
                        "调整后时长：约 $mins 分钟",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val res = onConfirm(startHour, startMinute, endHour, endMinute)
                    res.onFailure { errorText = it.message ?: "时间无效" }
                },
            ) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
private fun TimeStepperRow(
    label: String,
    hour: Int,
    minute: Int,
    onHourChange: (Int) -> Unit,
    onMinuteChange: (Int) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, fontWeight = FontWeight.SemiBold)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            OutlinedButton(onClick = { onHourChange(hour - 1) }) { Text("−时") }
            Text(
                String.format(Locale.US, "%02d:%02d", hour, minute),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            OutlinedButton(onClick = { onHourChange(hour + 1) }) { Text("+时") }
            OutlinedButton(onClick = { onMinuteChange(minute + 5) }) { Text("+5分") }
        }
    }
}
