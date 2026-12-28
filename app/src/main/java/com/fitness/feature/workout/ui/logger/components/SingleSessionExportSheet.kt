package com.fitness.feature.workout.ui.logger.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fitness.feature.workout.ui.logger.ExerciseVolumeSummary
import com.fitness.feature.workout.ui.logger.WeightUnitConverter

/**
 * 完训后单场导出底栏（支持一键 SAF 导出 UTF-8 BOM CSV 或 Markdown 纯文本摘要）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SingleSessionExportSheet(
    sessionTitle: String,
    durationSec: Int,
    volumeSummary: ExerciseVolumeSummary,
    onExportCsv: () -> Unit,
    onExportMarkdown: () -> Unit,
    onDone: () -> Unit,
    onSaveAsTemplate: (() -> Unit)? = null,
) {
    val mins = (durationSec / 60).coerceAtLeast(0)
    val secs = (durationSec % 60).coerceAtLeast(0)

    ModalBottomSheet(
        onDismissRequest = onDone,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("训练完成 🎉", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(sessionTitle, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)

            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("时长：${mins} 分 ${secs} 秒", fontWeight = FontWeight.SemiBold)
                    Text("完成组数：${volumeSummary.completedSetCount} 组", fontWeight = FontWeight.SemiBold)
                    if (volumeSummary.hasUnavailableBodyweightVolume && volumeSummary.totalVolumeKg <= 0.0) {
                        Text(
                            "容量：不可计算（${volumeSummary.unavailableHint}）",
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                    } else {
                        Text(
                            "有效总容量：${WeightUnitConverter.formatValue(volumeSummary.totalVolumeKg)} kg",
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            Button(
                onClick = onExportCsv,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("一键导出本场 CSV（UTF-8 BOM）", fontWeight = FontWeight.Bold)
            }

            OutlinedButton(
                onClick = onExportMarkdown,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("一键导出 Markdown 纯文本摘要")
            }

            if (onSaveAsTemplate != null) {
                OutlinedButton(
                    onClick = onSaveAsTemplate,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("存为个人模板（保留动作与组数）")
                }
            }

            TextButton(
                onClick = onDone,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("完成并返回")
            }
        }
    }
}
