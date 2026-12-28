package com.fitness.feature.tools.memo

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitness.core.database.dao.ToolDao
import com.fitness.core.database.entity.TrainingMemoEntity
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class MemoUiState(
    val allMemos: List<TrainingMemoEntity> = emptyList(),
    val visibleMemos: List<TrainingMemoEntity> = emptyList(),
    val searchQuery: String = "",
    val message: String? = null,
    val isBusy: Boolean = false,
)

private data class MemoLocalState(
    val searchQuery: String = "",
    val message: String? = null,
    val isBusy: Boolean = false,
)

@HiltViewModel
class MemoViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val toolDao: ToolDao,
) : ViewModel() {

    private val localState = MutableStateFlow(MemoLocalState())

    val uiState: StateFlow<MemoUiState> = combine(
        toolDao.observeMemos().onStart { emit(emptyList()) },
        localState,
    ) { memos, local ->
        MemoUiState(
            allMemos = memos,
            visibleMemos = MemoFormatter.filterAndSort(memos, local.searchQuery),
            searchQuery = local.searchQuery,
            message = local.message,
            isBusy = local.isBusy,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = MemoUiState(),
    )

    fun updateSearchQuery(query: String) {
        localState.value = localState.value.copy(searchQuery = query)
    }

    fun clearMessage() {
        localState.value = localState.value.copy(message = null)
    }

    fun saveMemo(
        existing: TrainingMemoEntity?,
        titleInput: String,
        contentInput: String,
        tagsInput: String,
        isPinned: Boolean,
        nowEpochMs: Long = System.currentTimeMillis(),
    ) {
        val title = titleInput.trim()
        val content = contentInput.trim()
        if (title.isEmpty() && content.isEmpty()) {
            localState.value = localState.value.copy(message = "请至少填写标题或正文")
            return
        }
        val entity = if (existing != null) {
            existing.copy(
                title = title.ifBlank { "未命名备忘" },
                content = content,
                tags = tagsInput.trim(),
                isPinned = isPinned,
                updatedAtEpochMs = nowEpochMs,
            )
        } else {
            TrainingMemoEntity(
                uuid = UUID.randomUUID().toString(),
                title = title.ifBlank { "未命名备忘" },
                content = content,
                tags = tagsInput.trim(),
                isPinned = isPinned,
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs,
            )
        }
        viewModelScope.launch {
            toolDao.upsertMemo(entity)
            localState.value = localState.value.copy(
                message = if (existing != null) "已更新备忘录" else "已新增备忘录",
            )
        }
    }

    fun togglePin(memo: TrainingMemoEntity, nowEpochMs: Long = System.currentTimeMillis()) {
        viewModelScope.launch {
            toolDao.upsertMemo(
                memo.copy(
                    isPinned = !memo.isPinned,
                    updatedAtEpochMs = nowEpochMs,
                ),
            )
        }
    }

    fun deleteMemo(memo: TrainingMemoEntity) {
        viewModelScope.launch {
            toolDao.deleteMemoById(memo.id)
            localState.value = localState.value.copy(message = "已删除备忘录「${memo.title}」")
        }
    }

    suspend fun buildExportContent(
        singleMemo: TrainingMemoEntity?,
        format: MemoExportFormat,
    ): String {
        return if (singleMemo != null) {
            when (format) {
                MemoExportFormat.MARKDOWN -> MemoFormatter.formatSingleMarkdown(singleMemo)
                MemoExportFormat.PLAIN_TEXT -> MemoFormatter.formatSinglePlainText(singleMemo)
            }
        } else {
            val all = toolDao.getAllMemos()
            when (format) {
                MemoExportFormat.MARKDOWN -> MemoFormatter.formatAllMarkdown(all)
                MemoExportFormat.PLAIN_TEXT -> MemoFormatter.formatAllPlainText(all)
            }
        }
    }

    fun exportToUri(
        uri: Uri,
        singleMemo: TrainingMemoEntity?,
        format: MemoExportFormat,
    ) {
        viewModelScope.launch {
            localState.value = localState.value.copy(isBusy = true, message = null)
            val result = runCatching {
                val text = buildExportContent(singleMemo, format)
                withContext(Dispatchers.IO) {
                    appContext.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(text.toByteArray(Charsets.UTF_8))
                    } ?: error("无法写入目标文件")
                }
            }
            localState.value = localState.value.copy(
                isBusy = false,
                message = result.fold(
                    onSuccess = { "已导出 ${format.label}" },
                    onFailure = { "导出失败：${it.message}" },
                ),
            )
        }
    }
}
