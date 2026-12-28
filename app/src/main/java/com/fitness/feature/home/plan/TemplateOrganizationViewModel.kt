package com.fitness.feature.home.plan

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitness.core.database.entity.TemplateFolderEntity
import com.fitness.core.database.entity.TrainingPlanEntity
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class TemplateOrganizationUiState(
    val folders: List<TemplateFolderEntity> = emptyList(),
    val plans: List<TrainingPlanEntity> = emptyList(),
    val feedbackMessage: String? = null,
)

@HiltViewModel
class TemplateOrganizationViewModel @Inject constructor(
    private val repository: PersonalTemplateRepository,
) : ViewModel() {

    private val feedback = MutableStateFlow<String?>(null)

    val uiState: StateFlow<TemplateOrganizationUiState> = combine(
        repository.observeFolders(),
        repository.observePlans(),
        feedback,
    ) { folders, plans, msg ->
        TemplateOrganizationUiState(
            folders = folders,
            plans = plans,
            feedbackMessage = msg,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = TemplateOrganizationUiState(),
    )

    fun createFolder(name: String, colorHex: String) {
        viewModelScope.launch {
            val created = repository.createFolder(name, colorHex)
            feedback.value = if (created != null) "已新建文件夹「${created.name}」" else "请输入文件夹名称"
        }
    }

    fun renameFolder(folderId: Long, newName: String, newColorHex: String) {
        viewModelScope.launch {
            val ok = repository.renameFolder(folderId, newName, newColorHex)
            feedback.value = if (ok) "已更新文件夹「${newName.trim()}」" else "更新失败"
        }
    }

    fun deleteFolder(folderId: Long) {
        viewModelScope.launch {
            repository.deleteFolder(folderId)
            feedback.value = "已删除文件夹（内含模板已移至未分组）"
        }
    }

    fun assignPlanOrganization(planId: Int, folderId: Long?, colorHex: String) {
        viewModelScope.launch {
            repository.assignPlanOrganization(planId, folderId, colorHex)
            feedback.value = "已更新模板分组与颜色标记"
        }
    }

    fun deleteCustomPlan(planId: Int) {
        viewModelScope.launch {
            repository.deleteCustomPlan(planId)
            feedback.value = "已删除个人模板"
        }
    }

    fun saveSessionAsTemplate(
        sessionUuid: String,
        templateName: String,
        folderId: Long?,
        colorHex: String,
        onSaved: ((TrainingPlanEntity) -> Unit)? = null,
    ) {
        viewModelScope.launch {
            val saved = repository.saveSessionAsTemplate(
                sessionUuid = sessionUuid,
                templateName = templateName,
                folderId = folderId,
                colorHex = colorHex,
            )
            if (saved != null) {
                feedback.value = "已存为个人模板「${saved.name}」"
                onSaved?.invoke(saved)
            } else {
                feedback.value = "保存失败：未找到该场训练记录"
            }
        }
    }

    fun clearFeedback() {
        feedback.value = null
    }
}
