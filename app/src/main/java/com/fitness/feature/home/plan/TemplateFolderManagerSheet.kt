package com.fitness.feature.home.plan

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fitness.core.database.entity.TemplateFolderEntity

/**
 * 个人模板文件夹管理底栏（新建 / 重命名 / 换色 / 删除）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TemplateFolderManagerSheet(
    folders: List<TemplateFolderEntity>,
    onCreateFolder: (name: String, colorHex: String) -> Unit,
    onRenameFolder: (folderId: Long, newName: String, newColorHex: String) -> Unit,
    onDeleteFolder: (folderId: Long) -> Unit,
    onDismiss: () -> Unit,
) {
    var newName by remember { mutableStateOf("") }
    var newColorHex by remember { mutableStateOf(TemplateColors.DEFAULT_HEX) }
    var editingFolder by remember { mutableStateOf<TemplateFolderEntity?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "管理模板文件夹",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )

            // 新建文件夹区
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                shape = RoundedCornerShape(14.dp),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text("新建文件夹名称（如 PPL / 增肌期）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TemplateColorPickerRow(
                        selectedHex = newColorHex,
                        onSelectHex = { newColorHex = it },
                    )
                    Button(
                        onClick = {
                            if (newName.isNotBlank()) {
                                onCreateFolder(newName.trim(), newColorHex)
                                newName = ""
                            }
                        },
                        enabled = newName.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("创建文件夹")
                    }
                }
            }

            if (folders.isEmpty()) {
                Text(
                    text = "暂无自定义文件夹，创建一个来分类管理你的个人模板。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                folders.forEach { folder ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        shape = RoundedCornerShape(12.dp),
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
                                    .size(14.dp)
                                    .clip(CircleShape)
                                    .background(
                                        TemplateColors.parseOrFallback(
                                            folder.colorHex,
                                            MaterialTheme.colorScheme.primary,
                                        ),
                                    ),
                            )
                            Text(
                                text = folder.name,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = { editingFolder = folder }) {
                                Icon(Icons.Filled.Edit, contentDescription = "编辑文件夹")
                            }
                            IconButton(onClick = { onDeleteFolder(folder.id) }) {
                                Icon(
                                    Icons.Filled.Delete,
                                    contentDescription = "删除文件夹",
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))
        }
    }

    editingFolder?.let { target ->
        var editName by remember(target.id) { mutableStateOf(target.name) }
        var editColor by remember(target.id) { mutableStateOf(target.colorHex.ifBlank { TemplateColors.DEFAULT_HEX }) }
        AlertDialog(
            onDismissRequest = { editingFolder = null },
            title = { Text("编辑文件夹", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = editName,
                        onValueChange = { editName = it },
                        label = { Text("文件夹名称") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TemplateColorPickerRow(
                        selectedHex = editColor,
                        onSelectHex = { editColor = it },
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRenameFolder(target.id, editName.trim(), editColor)
                        editingFolder = null
                    },
                    enabled = editName.isNotBlank(),
                ) {
                    Text("保存")
                }
            },
            dismissButton = {
                TextButton(onClick = { editingFolder = null }) {
                    Text("取消")
                }
            },
        )
    }
}
