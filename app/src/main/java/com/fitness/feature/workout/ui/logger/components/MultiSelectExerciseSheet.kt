package com.fitness.feature.workout.ui.logger.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitness.core.database.entity.ExerciseEntity

/**
 * 训练中多选「加动作」抽屉（Ticket 04 / Story 10）：
 * - 支持关键词搜索与部位快速筛选；
 * - 行内直看个人 `置顶备注` / 呼吸要点；
 * - 一键批量加入，或当选中 2–3 个动作时一键编为临时超级组（`superset_group`）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MultiSelectExerciseSheet(
    exercises: List<ExerciseEntity>,
    onAddSelected: (selected: List<ExerciseEntity>, groupAsSuperset: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var selectedBodyPart by remember { mutableStateOf<String?>(null) }
    val selectedIds = remember { mutableStateListOf<Int>() }

    val bodyParts = remember(exercises) {
        exercises.map { it.bodyPart }.filter { it.isNotBlank() }.distinct().sorted()
    }

    val filtered = remember(exercises, query, selectedBodyPart) {
        val q = query.trim().lowercase()
        exercises.filter { ex ->
            val partOk = selectedBodyPart == null || ex.bodyPart == selectedBodyPart
            val queryOk = q.isEmpty() ||
                ex.nameZh.lowercase().contains(q) ||
                ex.equipment.lowercase().contains(q) ||
                ex.bodyPart.lowercase().contains(q) ||
                ex.pinnedNote.lowercase().contains(q)
            partOk && queryOk
        }
    }

    val selectedEntities = selectedIds.mapNotNull { id -> exercises.firstOrNull { it.id == id } }
    val canGroupSuperset = selectedEntities.size in 2..3

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.85f)
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("加动作（支持多选 & 临时超级组）", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                placeholder = { Text("搜索动作名、器械或置顶备注") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FilterChip(
                    selected = selectedBodyPart == null,
                    onClick = { selectedBodyPart = null },
                    label = { Text("全部", fontSize = 12.sp) },
                )
                bodyParts.forEach { part ->
                    FilterChip(
                        selected = selectedBodyPart == part,
                        onClick = { selectedBodyPart = if (selectedBodyPart == part) null else part },
                        label = { Text(part, fontSize = 12.sp) },
                    )
                }
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(filtered, key = { it.id }) { ex ->
                    val checked = ex.id in selectedIds
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = if (checked) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (checked) selectedIds.remove(ex.id) else selectedIds.add(ex.id)
                            }
                            .testTag("multi_select_exercise_${ex.id}"),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { isChecked ->
                                    if (isChecked) {
                                        if (ex.id !in selectedIds) selectedIds.add(ex.id)
                                    } else {
                                        selectedIds.remove(ex.id)
                                    }
                                },
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(ex.nameZh, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text(
                                    "${ex.bodyPart} · ${ex.equipment} · 默认休 ${ex.restSeconds}s",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                // 行内直看个人置顶备注，无置顶备注时展示简短呼吸要点
                                val cueText = when {
                                    ex.pinnedNote.isNotBlank() -> "📌 ${ex.pinnedNote}"
                                    ex.breathingTip.isNotBlank() -> "要点：${ex.breathingTip}"
                                    else -> ""
                                }
                                if (cueText.isNotBlank()) {
                                    Text(
                                        text = cueText,
                                        fontSize = 11.sp,
                                        color = if (ex.pinnedNote.isNotBlank()) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    enabled = canGroupSuperset,
                    onClick = {
                        onAddSelected(selectedEntities, true)
                        onDismiss()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("multi_select_superset_button"),
                ) {
                    Text(
                        text = if (canGroupSuperset) "编为超级组(${selectedEntities.size})" else "超级组(选2-3)",
                        fontSize = 12.sp,
                    )
                }
                Button(
                    enabled = selectedEntities.isNotEmpty(),
                    onClick = {
                        onAddSelected(selectedEntities, false)
                        onDismiss()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("multi_select_add_button"),
                ) {
                    Text("批量加入 (${selectedEntities.size})", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}
