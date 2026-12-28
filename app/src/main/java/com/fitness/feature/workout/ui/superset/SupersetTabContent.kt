package com.fitness.feature.workout.ui.superset

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fitness.core.database.entity.ExerciseEntity

@Composable
fun SupersetTabContent(
    uiState: SupersetUiState,
    onCreateClick: () -> Unit,
    onEditGroup: (SupersetGroupWithItems) -> Unit,
    onDeleteGroup: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    var pendingDeleteGroup by remember { mutableStateOf<SupersetGroupWithItems?>(null) }

    if (pendingDeleteGroup != null) {
        val target = pendingDeleteGroup!!
        AlertDialog(
            onDismissRequest = { pendingDeleteGroup = null },
            title = { Text("删除固定超级组？") },
            text = { Text("将删除「${target.group.name}」及其动作组合配置，不影响已有历史训练记录。") },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteGroup(target.group.id)
                        pendingDeleteGroup = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) { Text("确认删除") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteGroup = null }) { Text("取消") }
            },
        )
    }

    Box(modifier = modifier.fillMaxSize()) {
        if (uiState.groups.isEmpty() && !uiState.isLoading) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    imageVector = Icons.Filled.Layers,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(44.dp),
                )
                Text(
                    text = "还没有保存固定超级组",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = "将 2–3 个常用搭配（如二头 + 三头）保存为固定超级组，后续备份与跟练均可一键复用。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    onClick = onCreateClick,
                    modifier = Modifier.testTag("superset_empty_create"),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("新建固定超级组")
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(top = 8.dp, bottom = 88.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(items = uiState.groups, key = { it.group.id }) { entry ->
                    SupersetGroupCard(
                        entry = entry,
                        onEdit = { onEditGroup(entry) },
                        onDelete = { pendingDeleteGroup = entry },
                    )
                }
            }
        }
    }
}

@Composable
private fun SupersetGroupCard(
    entry: SupersetGroupWithItems,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("superset_card_${entry.group.id}"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.group.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${entry.items.size} 个动作 · 轮间休息 ${entry.group.restSec}s",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onEdit) {
                    Icon(
                        imageVector = Icons.Filled.Edit,
                        contentDescription = "编辑超级组",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = "删除超级组",
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }

            if (entry.group.note.isNotBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(8.dp),
                ) {
                    Text(
                        text = entry.group.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }

            entry.items.forEachIndexed { index, display ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "${index + 1}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                    Text(
                        text = display.exercise?.nameZh ?: "未知动作",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (display.exercise?.isArchived == true) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(6.dp),
                        ) {
                            Text(
                                text = "已归档",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Text(
                        text = "${display.item.defaultSets}×${display.item.defaultReps}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

@Composable
fun SupersetEditorDialog(
    editing: SupersetGroupWithItems?,
    activeExercises: List<ExerciseEntity>,
    onDismiss: () -> Unit,
    onSave: (
        editingGroupId: Long?,
        existingUuid: String?,
        name: String,
        note: String,
        restSec: Int,
        items: List<SupersetItemInput>,
    ) -> Boolean,
) {
    var name by remember(editing) { mutableStateOf(editing?.group?.name.orEmpty()) }
    var note by remember(editing) { mutableStateOf(editing?.group?.note.orEmpty()) }
    var restSecText by remember(editing) { mutableStateOf((editing?.group?.restSec ?: 90).toString()) }
    var pickerQuery by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }

    val selectedItems = remember(editing) {
        mutableStateListOf<SupersetItemInput>().apply {
            editing?.items?.forEach { display ->
                add(
                    SupersetItemInput(
                        exerciseUuid = display.item.exerciseUuid,
                        defaultSets = display.item.defaultSets,
                        defaultReps = display.item.defaultReps,
                        restSec = display.item.restSec,
                    ),
                )
            }
        }
    }

    val exerciseByUuid = remember(activeExercises, editing) {
        buildMap {
            editing?.items?.forEach { d -> d.exercise?.let { put(it.uuid, it) } }
            activeExercises.forEach { put(it.uuid, it) }
        }
    }

    val selectedUuids = selectedItems.map { it.exerciseUuid }.toSet()
    val candidateExercises = remember(activeExercises, pickerQuery, selectedUuids) {
        val q = pickerQuery.trim()
        activeExercises.filter { ex ->
            ex.uuid !in selectedUuids && (q.isEmpty() || ex.nameZh.contains(q, ignoreCase = true) || ex.bodyPart.contains(q))
        }.take(20)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (editing == null) "新建固定超级组" else "编辑固定超级组",
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 500.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        errorText = null
                    },
                    label = { Text("超级组名称") },
                    placeholder = { Text("如：二三头拮抗超级组") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("superset_name_input"),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = restSecText,
                        onValueChange = {
                            restSecText = it
                            errorText = null
                        },
                        label = { Text("轮间休息 (秒)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("备注（选填）") },
                        singleLine = true,
                        modifier = Modifier.weight(1.4f),
                    )
                }

                Text(
                    text = "已选动作（${selectedItems.size}/$MAX_SUPERSET_SIZE，需 $MIN_SUPERSET_SIZE–$MAX_SUPERSET_SIZE 个）",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                selectedItems.forEachIndexed { index, item ->
                    val exName = exerciseByUuid[item.exerciseUuid]?.nameZh ?: "已移除动作"
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = "${index + 1}. $exName",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                IconButton(
                                    onClick = {
                                        if (index > 0) {
                                            val moved = selectedItems.removeAt(index)
                                            selectedItems.add(index - 1, moved)
                                        }
                                    },
                                    enabled = index > 0,
                                    modifier = Modifier.size(30.dp),
                                ) {
                                    Icon(Icons.Filled.ArrowUpward, contentDescription = "上移", modifier = Modifier.size(16.dp))
                                }
                                IconButton(
                                    onClick = {
                                        if (index < selectedItems.lastIndex) {
                                            val moved = selectedItems.removeAt(index)
                                            selectedItems.add(index + 1, moved)
                                        }
                                    },
                                    enabled = index < selectedItems.lastIndex,
                                    modifier = Modifier.size(30.dp),
                                ) {
                                    Icon(Icons.Filled.ArrowDownward, contentDescription = "下移", modifier = Modifier.size(16.dp))
                                }
                                IconButton(
                                    onClick = { selectedItems.removeAt(index) },
                                    modifier = Modifier.size(30.dp),
                                ) {
                                    Icon(Icons.Filled.Close, contentDescription = "移除", modifier = Modifier.size(16.dp))
                                }
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("默认组数", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                TextButton(
                                    onClick = {
                                        selectedItems[index] = item.copy(defaultSets = (item.defaultSets - 1).coerceAtLeast(1))
                                    },
                                ) { Text("-") }
                                Text("${item.defaultSets}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                                TextButton(
                                    onClick = {
                                        selectedItems[index] = item.copy(defaultSets = (item.defaultSets + 1).coerceAtMost(20))
                                    },
                                ) { Text("+") }

                                Spacer(modifier = Modifier.width(6.dp))
                                Text("次数", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                TextButton(
                                    onClick = {
                                        selectedItems[index] = item.copy(defaultReps = (item.defaultReps - 1).coerceAtLeast(1))
                                    },
                                ) { Text("-") }
                                Text("${item.defaultReps}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                                TextButton(
                                    onClick = {
                                        selectedItems[index] = item.copy(defaultReps = (item.defaultReps + 1).coerceAtMost(100))
                                    },
                                ) { Text("+") }
                            }
                        }
                    }
                }

                if (selectedItems.size < MAX_SUPERSET_SIZE) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    OutlinedTextField(
                        value = pickerQuery,
                        onValueChange = { pickerQuery = it },
                        placeholder = { Text("搜索并添加动作") },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        candidateExercises.forEach { ex ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (selectedItems.size < MAX_SUPERSET_SIZE) {
                                            selectedItems.add(
                                                SupersetItemInput(
                                                    exerciseUuid = ex.uuid,
                                                    defaultSets = ex.defaultSets,
                                                    defaultReps = ex.defaultReps,
                                                ),
                                            )
                                            errorText = null
                                        }
                                    }
                                    .padding(vertical = 6.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = ex.nameZh,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = "${ex.bodyPart} · ${ex.equipment}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Icon(
                                    imageVector = Icons.Filled.Add,
                                    contentDescription = "添加",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }

                if (errorText != null) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = errorText!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val restSec = restSecText.trim().ifEmpty { "0" }.toIntOrNull()
                    if (restSec == null) {
                        errorText = "请输入合法的轮间休息秒数"
                        return@Button
                    }
                    val validation = validateSupersetDraft(
                        name = name,
                        exerciseUuids = selectedItems.map { it.exerciseUuid },
                        restSec = restSec,
                    )
                    if (validation != null) {
                        errorText = validation
                        return@Button
                    }
                    val saved = onSave(
                        editing?.group?.id,
                        editing?.group?.uuid,
                        name,
                        note,
                        restSec,
                        selectedItems.toList(),
                    )
                    if (saved) onDismiss()
                },
                modifier = Modifier.testTag("superset_save_button"),
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}
