package com.fitness.feature.home.plan

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitness.core.database.entity.TrainingPlanEntity
import com.fitness.core.database.plan.PlanFilter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlanLibraryScreen(
    onPlanClick: (Int) -> Unit,
    modifier: Modifier = Modifier,
    initialGoal: String? = null,
    viewModel: PlanLibraryViewModel = hiltViewModel(),
    templateViewModel: TemplateOrganizationViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val templateState by templateViewModel.uiState.collectAsStateWithLifecycle()

    var selectedTab by remember { mutableIntStateOf(0) } // 0=内置计划(16), 1=个人模板, 2=本地智能生成
    var selectedFolderId by remember { mutableStateOf<Long?>(null) }
    var showFolderManager by remember { mutableStateOf(false) }
    var editingPlan by remember { mutableStateOf<TrainingPlanEntity?>(null) }

    LaunchedEffect(initialGoal) {
        if (initialGoal != null && PlanFilter.GOALS.contains(initialGoal)) {
            viewModel.setGoal(initialGoal)
        }
    }

    val builtinFiltered = remember(state.plans) {
        PlanFilter.filter(state.plans, null, null, null, source = PlanFilter.SOURCE_BUILTIN)
    }
    val personalTemplates = remember(templateState.plans, selectedFolderId) {
        PlanFilter.filter(
            templateState.plans,
            goal = null,
            location = null,
            difficulty = null,
            source = PlanFilter.SOURCE_TEMPLATE,
            folderId = selectedFolderId,
        )
    }
    val generatedPlans = remember(templateState.plans) {
        PlanFilter.filter(templateState.plans, null, null, null, source = PlanFilter.SOURCE_GENERATED)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Spacer(modifier = Modifier.padding(top = 6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("训练计划库", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            TextButton(onClick = { showFolderManager = true }) {
                Icon(Icons.Filled.Folder, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.size(4.dp))
                Text("文件夹")
            }
        }

        // 三分栏：内置计划 (16) / 个人模板 / 本地智能生成
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                FilterChip(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    label = { Text("内置计划 (16)") },
                )
            }
            item {
                FilterChip(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    label = { Text("个人模板 (${personalTemplates.size})") },
                )
            }
            item {
                FilterChip(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    label = { Text("本地智能生成 (${generatedPlans.size})") },
                )
            }
        }

        when (selectedTab) {
            0 -> {
                PlanGuideCard()

                // 精简三轴筛选：目标 × 难度 × 器械
                FilterChipRow(
                    label = "目标",
                    options = listOf(null to "全部") + PlanFilter.GOALS.map { it to it },
                    selected = state.goal,
                    onSelect = viewModel::setGoal,
                )
                FilterChipRow(
                    label = "难度",
                    options = listOf(null to "全部") + PlanFilter.DIFFICULTIES.map { it to it },
                    selected = state.difficulty,
                    onSelect = viewModel::setDifficulty,
                )
                FilterChipRow(
                    label = "器械",
                    options = listOf(null to "全部") + PlanFilter.EQUIPMENT_FILTER_OPTIONS,
                    selected = state.location,
                    onSelect = viewModel::setLocation,
                )

                if (builtinFiltered.isEmpty() && !state.isLoading) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("当前筛选条件下暂无内置计划", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Button(onClick = viewModel::clearFilters) { Text("清除筛选") }
                        }
                    }
                } else {
                    PlanGrid(
                        plans = builtinFiltered,
                        onPlanClick = onPlanClick,
                        onEditOrg = { editingPlan = it },
                    )
                }
            }
            1 -> {
                // 文件夹筛选条
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        FilterChip(
                            selected = selectedFolderId == null,
                            onClick = { selectedFolderId = null },
                            label = { Text("全部") },
                        )
                    }
                    items(templateState.folders, key = { it.id }) { folder ->
                        FilterChip(
                            selected = selectedFolderId == folder.id,
                            onClick = {
                                selectedFolderId = if (selectedFolderId == folder.id) null else folder.id
                            },
                            label = { Text(folder.name) },
                        )
                    }
                }
                if (personalTemplates.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            "暂无个人模板。可在完训页或历史单日详情点击「存为模板」。",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    PlanGrid(
                        plans = personalTemplates,
                        onPlanClick = onPlanClick,
                        onEditOrg = { editingPlan = it },
                    )
                }
            }
            else -> {
                if (generatedPlans.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            "暂无本地智能生成的计划，请在首页点击「本地智能生成」5 步向导创建。",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    PlanGrid(
                        plans = generatedPlans,
                        onPlanClick = onPlanClick,
                        onEditOrg = { editingPlan = it },
                    )
                }
            }
        }
    }

    if (showFolderManager) {
        TemplateFolderManagerSheet(
            folders = templateState.folders,
            onCreateFolder = templateViewModel::createFolder,
            onRenameFolder = templateViewModel::renameFolder,
            onDeleteFolder = templateViewModel::deleteFolder,
            onDismiss = { showFolderManager = false },
        )
    }

    editingPlan?.let { target ->
        SaveSessionAsTemplateDialog(
            title = "设置分组与颜色标签",
            defaultName = target.name,
            folders = templateState.folders,
            initialFolderId = target.folderId,
            initialColorHex = target.colorHex.ifBlank { TemplateColors.DEFAULT_HEX },
            confirmLabel = "保存",
            onDismiss = { editingPlan = null },
            onConfirm = { _, folderId, colorHex ->
                templateViewModel.assignPlanOrganization(target.id, folderId, colorHex)
                editingPlan = null
            },
        )
    }
}

@Composable
private fun PlanGrid(
    plans: List<TrainingPlanEntity>,
    onPlanClick: (Int) -> Unit,
    onEditOrg: (TrainingPlanEntity) -> Unit,
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        contentPadding = PaddingValues(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(plans, key = { it.id }) { plan ->
            PlanGridCard(
                plan = plan,
                onClick = { onPlanClick(plan.id) },
                onEditOrg = { onEditOrg(plan) },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilterChipRow(
    label: String,
    options: List<Pair<String?, String>>,
    selected: String?,
    onSelect: (String?) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 2.dp),
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(options, key = { it.second }) { (value, text) ->
                FilterChip(
                    selected = selected == value,
                    onClick = { onSelect(if (selected == value && value != null) null else value) },
                    label = { Text(text) },
                )
            }
        }
    }
}

@Composable
private fun PlanGridCard(
    plan: TrainingPlanEntity,
    onClick: () -> Unit,
    onEditOrg: () -> Unit,
) {
    val dotColor = if (plan.colorHex.isNotBlank()) {
        TemplateColors.parseOrFallback(plan.colorHex, MaterialTheme.colorScheme.primary)
    } else {
        null
    }
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    if (dotColor != null) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(dotColor),
                        )
                    }
                    Surface(color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.small) {
                        Text(
                            plan.goal,
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
                IconButton(
                    onClick = onEditOrg,
                    modifier = Modifier.size(24.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Palette,
                        contentDescription = "颜色与分组",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Text(plan.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, minLines = 2)
            Text(
                PlanFilter.equipmentLabelForLocation(plan.location).second,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "${plan.durationWeeks}周 · ${plan.difficulty}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
