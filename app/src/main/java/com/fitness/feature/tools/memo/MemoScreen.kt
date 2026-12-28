package com.fitness.feature.tools.memo

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitness.core.database.entity.TrainingMemoEntity

private data class PendingMemoExport(
    val singleMemo: TrainingMemoEntity?,
    val format: MemoExportFormat,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MemoScreen(
    onBack: () -> Unit,
    viewModel: MemoViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val colors = MaterialTheme.colorScheme

    var editingTarget by remember { mutableStateOf<TrainingMemoEntity?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<TrainingMemoEntity?>(null) }
    var showExportAllMenu by remember { mutableStateOf(false) }
    var pendingExport by remember { mutableStateOf<PendingMemoExport?>(null) }

    val exportMarkdownLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/markdown"),
    ) { uri ->
        val req = pendingExport
        pendingExport = null
        if (uri != null && req != null) {
            viewModel.exportToUri(uri, req.singleMemo, req.format)
        }
    }

    val exportPlainTextLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        val req = pendingExport
        pendingExport = null
        if (uri != null && req != null) {
            viewModel.exportToUri(uri, req.singleMemo, req.format)
        }
    }

    val launchExport: (TrainingMemoEntity?, MemoExportFormat) -> Unit = { memo, format ->
        pendingExport = PendingMemoExport(memo, format)
        val fileName = MemoFormatter.buildExportFileName(memo, format)
        when (format) {
            MemoExportFormat.MARKDOWN -> exportMarkdownLauncher.launch(fileName)
            MemoExportFormat.PLAIN_TEXT -> exportPlainTextLauncher.launch(fileName)
        }
    }

    LaunchedEffect(state.message) {
        val msg = state.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearMessage()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("训练备忘录", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(
                        onClick = { showExportAllMenu = true },
                        enabled = state.allMemos.isNotEmpty(),
                    ) {
                        Icon(Icons.Filled.FileDownload, contentDescription = "导出全部备忘")
                    }
                    DropdownMenu(
                        expanded = showExportAllMenu,
                        onDismissRequest = { showExportAllMenu = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("导出全部为 Markdown (.md)") },
                            onClick = {
                                showExportAllMenu = false
                                launchExport(null, MemoExportFormat.MARKDOWN)
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("导出全部为纯文本 (.txt)") },
                            onClick = {
                                showExportAllMenu = false
                                launchExport(null, MemoExportFormat.PLAIN_TEXT)
                            },
                        )
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    editingTarget = null
                    showEditor = true
                },
                containerColor = colors.primary,
                contentColor = colors.onPrimary,
            ) {
                Icon(Icons.Filled.Add, contentDescription = "新增备忘")
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
        ) {
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = viewModel::updateSearchQuery,
                placeholder = { Text("搜索标题、正文或标签") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
            )

            if (state.visibleMemos.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 48.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = if (state.searchQuery.isBlank()) "还没有训练备忘" else "未找到匹配的备忘",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.onSurfaceVariant,
                    )
                    Text(
                        text = "点击右下角「+」记录中周期复盘、器械座椅号或动作感悟。",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(top = 4.dp, bottom = 88.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(state.visibleMemos, key = { it.id }) { memo ->
                        MemoCard(
                            memo = memo,
                            onTogglePin = { viewModel.togglePin(memo) },
                            onEdit = {
                                editingTarget = memo
                                showEditor = true
                            },
                            onExport = { format -> launchExport(memo, format) },
                            onDelete = { pendingDelete = memo },
                        )
                    }
                }
            }
        }
    }

    if (showEditor) {
        MemoEditorDialog(
            existing = editingTarget,
            onDismiss = { showEditor = false },
            onSave = { title, content, tags, pinned ->
                viewModel.saveMemo(editingTarget, title, content, tags, pinned)
                showEditor = false
            },
        )
    }

    pendingDelete?.let { memo ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除备忘") },
            text = { Text("确认删除「${memo.title}」吗？") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteMemo(memo)
                        pendingDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.error,
                        contentColor = colors.onError,
                    ),
                ) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun MemoCard(
    memo: TrainingMemoEntity,
    onTogglePin: () -> Unit,
    onEdit: () -> Unit,
    onExport: (MemoExportFormat) -> Unit,
    onDelete: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var showExportMenu by remember { mutableStateOf(false) }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (memo.isPinned) colors.primaryContainer else colors.surfaceContainerLow,
        ),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (memo.isPinned) {
                        Surface(
                            color = colors.primary,
                            shape = RoundedCornerShape(6.dp),
                        ) {
                            Text(
                                "置顶",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onPrimary,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Text(
                        text = memo.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (memo.isPinned) colors.onPrimaryContainer else colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = onTogglePin, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = if (memo.isPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                        contentDescription = if (memo.isPinned) "取消置顶" else "置顶",
                        tint = if (memo.isPinned) colors.primary else colors.onSurfaceVariant,
                    )
                }
            }

            if (memo.content.isNotBlank()) {
                Text(
                    text = memo.content,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (memo.isPinned) colors.onPrimaryContainer.copy(alpha = 0.9f) else colors.onSurface,
                    maxLines = 5,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (memo.tags.isNotBlank()) {
                Text(
                    text = "标签：${memo.tags}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (memo.isPinned) colors.onPrimaryContainer.copy(alpha = 0.8f) else colors.primary,
                )
            }

            Spacer(modifier = Modifier.height(2.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "更新于 ${MemoFormatter.formatTime(memo.updatedAtEpochMs)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (memo.isPinned) colors.onPrimaryContainer.copy(alpha = 0.7f) else colors.onSurfaceVariant,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onEdit, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Filled.Edit, contentDescription = "编辑", modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = { showExportMenu = true }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Filled.FileDownload, contentDescription = "导出单条", modifier = Modifier.size(18.dp))
                    }
                    DropdownMenu(
                        expanded = showExportMenu,
                        onDismissRequest = { showExportMenu = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("导出 Markdown (.md)") },
                            onClick = {
                                showExportMenu = false
                                onExport(MemoExportFormat.MARKDOWN)
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("导出纯文本 (.txt)") },
                            onClick = {
                                showExportMenu = false
                                onExport(MemoExportFormat.PLAIN_TEXT)
                            },
                        )
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Filled.Delete, contentDescription = "删除", modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun MemoEditorDialog(
    existing: TrainingMemoEntity?,
    onDismiss: () -> Unit,
    onSave: (title: String, content: String, tags: String, isPinned: Boolean) -> Unit,
) {
    var title by remember(existing) { mutableStateOf(existing?.title.orEmpty()) }
    var content by remember(existing) { mutableStateOf(existing?.content.orEmpty()) }
    var tags by remember(existing) { mutableStateOf(existing?.tags.orEmpty()) }
    var pinned by remember(existing) { mutableStateOf(existing?.isPinned ?: false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "新增训练备忘" else "编辑训练备忘") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("标题") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it },
                    label = { Text("内容") },
                    minLines = 3,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = tags,
                    onValueChange = { tags = it },
                    label = { Text("标签（逗号分隔，选填）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("置顶显示", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = pinned, onCheckedChange = { pinned = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(title, content, tags, pinned) },
                enabled = title.isNotBlank() || content.isNotBlank(),
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}
