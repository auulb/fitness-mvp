package com.fitness.feature.workout.ui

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitness.core.database.entitlement.Tier
import com.fitness.core.database.entity.ExerciseEntity
import com.fitness.feature.workout.ui.components.ExerciseLottie
import com.fitness.feature.workout.ui.library.ExerciseConfigInput
import com.fitness.feature.workout.ui.library.ExerciseEditDialog
import com.fitness.feature.workout.ui.library.ExerciseLibraryTab
import com.fitness.feature.workout.ui.library.ExerciseListRow
import com.fitness.feature.workout.ui.library.configSummaryText
import com.fitness.feature.workout.ui.superset.SupersetEditorDialog
import com.fitness.feature.workout.ui.superset.SupersetGroupWithItems
import com.fitness.feature.workout.ui.superset.SupersetTabContent
import com.fitness.feature.workout.ui.superset.SupersetUiState
import com.fitness.feature.workout.ui.superset.SupersetViewModel

/** 动作库列表页入口（置顶→高频→部位、双轴筛选、无图高密度模式、自定义动作生命周期与固定超级组）。 */
@Composable
fun ExerciseLibraryScreen(
    onExerciseClick: (Int) -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    viewModel: ExerciseLibraryViewModel = hiltViewModel(),
    supersetViewModel: SupersetViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val supersetState by supersetViewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.feedbackMessage) {
        val msg = uiState.feedbackMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearFeedback()
    }
    LaunchedEffect(supersetState.feedbackMessage) {
        val msg = supersetState.feedbackMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        supersetViewModel.clearFeedback()
    }

    ExerciseLibraryContent(
        uiState = uiState,
        supersetState = supersetState,
        snackbarHostState = snackbarHostState,
        onExerciseClick = onExerciseClick,
        onSelectTab = viewModel::selectTab,
        onSearchQueryChange = viewModel::onSearchQueryChange,
        onBodyPartSelected = viewModel::onBodyPartSelected,
        onEquipmentSelected = viewModel::onEquipmentSelected,
        onShowArchivedToggle = viewModel::setShowArchivedOnly,
        onClearFilters = viewModel::clearFilters,
        onTogglePin = viewModel::togglePin,
        onSaveExercise = viewModel::saveExerciseConfig,
        onSetArchived = viewModel::setArchived,
        onSaveSuperset = supersetViewModel::saveSuperset,
        onDeleteSuperset = supersetViewModel::deleteSuperset,
        onBack = onBack,
        modifier = modifier,
    )
}

@Composable
private fun ExerciseLibraryContent(
    uiState: ExerciseLibraryUiState,
    supersetState: SupersetUiState,
    snackbarHostState: SnackbarHostState,
    onExerciseClick: (Int) -> Unit,
    onSelectTab: (ExerciseLibraryTab) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onBodyPartSelected: (String?) -> Unit,
    onEquipmentSelected: (String?) -> Unit,
    onShowArchivedToggle: (Boolean) -> Unit,
    onClearFilters: () -> Unit,
    onTogglePin: (ExerciseEntity) -> Unit,
    onSaveExercise: (ExerciseConfigInput) -> Unit,
    onSetArchived: (Int, Boolean) -> Unit,
    onSaveSuperset: (Long?, String?, String, String, Int, List<com.fitness.feature.workout.ui.superset.SupersetItemInput>) -> Boolean,
    onDeleteSuperset: (Long) -> Unit,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    var editingExerciseInput by remember { mutableStateOf<Pair<ExerciseConfigInput, Boolean>?>(null) }
    var showSupersetDialog by remember { mutableStateOf(false) }
    var editingSuperset by remember { mutableStateOf<SupersetGroupWithItems?>(null) }

    if (editingExerciseInput != null) {
        val (input, isArchived) = editingExerciseInput!!
        ExerciseEditDialog(
            initial = input,
            isArchived = isArchived,
            onDismiss = { editingExerciseInput = null },
            onSave = onSaveExercise,
            onToggleArchive = input.id?.let { id -> { archived -> onSetArchived(id, archived) } },
        )
    }

    if (showSupersetDialog) {
        SupersetEditorDialog(
            editing = editingSuperset,
            activeExercises = supersetState.activeExercises,
            onDismiss = {
                showSupersetDialog = false
                editingSuperset = null
            },
            onSave = onSaveSuperset,
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
        ) {
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onBack != null) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "动作库",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = if (uiState.selectedTab == ExerciseLibraryTab.EXERCISES) {
                            "${uiState.items.size} 个动作 · 置顶→高频→部位"
                        } else {
                            "${supersetState.groups.size} 个固定超级组 · 2–3 动作组合"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(
                    onClick = {
                        if (uiState.selectedTab == ExerciseLibraryTab.EXERCISES) {
                            editingExerciseInput = ExerciseConfigInput(id = null, isCustom = true) to false
                        } else {
                            editingSuperset = null
                            showSupersetDialog = true
                        }
                    },
                    modifier = Modifier.testTag("library_create_button"),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(if (uiState.selectedTab == ExerciseLibraryTab.EXERCISES) "新建动作" else "新建超级组")
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            TabRow(
                selectedTabIndex = uiState.selectedTab.ordinal,
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.primary,
            ) {
                ExerciseLibraryTab.entries.forEach { tab ->
                    Tab(
                        selected = uiState.selectedTab == tab,
                        onClick = { onSelectTab(tab) },
                        text = { Text(tab.label, fontWeight = if (uiState.selectedTab == tab) FontWeight.Bold else FontWeight.Normal) },
                        modifier = Modifier.testTag("library_tab_${tab.name}"),
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            when (uiState.selectedTab) {
                ExerciseLibraryTab.EXERCISES -> {
                    ExerciseListSection(
                        uiState = uiState,
                        onExerciseClick = onExerciseClick,
                        onSearchQueryChange = onSearchQueryChange,
                        onBodyPartSelected = onBodyPartSelected,
                        onEquipmentSelected = onEquipmentSelected,
                        onShowArchivedToggle = onShowArchivedToggle,
                        onClearFilters = onClearFilters,
                        onTogglePin = onTogglePin,
                        onEditExercise = { ex -> editingExerciseInput = ExerciseConfigInput.fromEntity(ex) to ex.isArchived },
                        onRestoreExercise = { id -> onSetArchived(id, false) },
                        modifier = Modifier.weight(1f),
                    )
                }
                ExerciseLibraryTab.SUPERSETS -> {
                    SupersetTabContent(
                        uiState = supersetState,
                        onCreateClick = {
                            editingSuperset = null
                            showSupersetDialog = true
                        },
                        onEditGroup = { group ->
                            editingSuperset = group
                            showSupersetDialog = true
                        },
                        onDeleteGroup = onDeleteSuperset,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 16.dp),
        )
    }
}

@Composable
private fun ExerciseListSection(
    uiState: ExerciseLibraryUiState,
    onExerciseClick: (Int) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onBodyPartSelected: (String?) -> Unit,
    onEquipmentSelected: (String?) -> Unit,
    onShowArchivedToggle: (Boolean) -> Unit,
    onClearFilters: () -> Unit,
    onTogglePin: (ExerciseEntity) -> Unit,
    onEditExercise: (ExerciseEntity) -> Unit,
    onRestoreExercise: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val visibleRange by remember {
        derivedStateOf {
            val visible = listState.layoutInfo.visibleItemsInfo
            val first = visible.firstOrNull()?.index ?: -1
            val last = visible.lastOrNull()?.index ?: -1
            if (first >= 0 && last >= first) first..last else IntRange.EMPTY
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = uiState.query,
            onValueChange = onSearchQueryChange,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("exercise_search"),
            placeholder = { Text("搜索动作名称，如：深蹲、卧推") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = "搜索") },
            trailingIcon = {
                if (uiState.query.isNotEmpty()) {
                    IconButton(onClick = { onSearchQueryChange("") }) {
                        Icon(Icons.Filled.Clear, contentDescription = "清空搜索")
                    }
                }
            },
            singleLine = true,
        )

        Spacer(modifier = Modifier.height(6.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                FilterChip(
                    selected = uiState.selectedBodyPart == null && !uiState.showArchivedOnly,
                    onClick = {
                        onShowArchivedToggle(false)
                        onBodyPartSelected(null)
                    },
                    label = { Text("全部部位") },
                )
            }
            items(EXERCISE_BODY_PART_FILTERS) { part ->
                FilterChip(
                    selected = uiState.selectedBodyPart == part,
                    onClick = { onBodyPartSelected(if (uiState.selectedBodyPart == part) null else part) },
                    label = { Text(part) },
                    modifier = Modifier.testTag("chip_part_$part"),
                )
            }
            if (uiState.archivedCount > 0 || uiState.showArchivedOnly) {
                item {
                    FilterChip(
                        selected = uiState.showArchivedOnly,
                        onClick = { onShowArchivedToggle(!uiState.showArchivedOnly) },
                        label = { Text("已归档 (${uiState.archivedCount})") },
                        modifier = Modifier.testTag("chip_archived"),
                    )
                }
            }
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                FilterChip(
                    selected = uiState.selectedEquipment == null,
                    onClick = { onEquipmentSelected(null) },
                    label = { Text("全部器械") },
                )
            }
            items(EXERCISE_EQUIPMENT_FILTERS) { equipment ->
                FilterChip(
                    selected = uiState.selectedEquipment == equipment,
                    onClick = { onEquipmentSelected(if (uiState.selectedEquipment == equipment) null else equipment) },
                    label = { Text(equipment) },
                    modifier = Modifier.testTag("chip_equipment_$equipment"),
                )
            }
        }

        if (uiState.tier == Tier.FREE) {
            Text(
                text = "Free 档可完整学习 40 个基础动作，带锁动作可预览前 2 条要领",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 2.dp),
            )
        }

        Box(modifier = Modifier.weight(1f)) {
            if (uiState.items.isEmpty() && !uiState.isLoading) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = if (uiState.showArchivedOnly) "暂无已归档动作" else "没有找到匹配的动作",
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Button(onClick = onClearFilters) {
                        Text("清除筛选")
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(top = 6.dp, bottom = 84.dp),
                    verticalArrangement = Arrangement.spacedBy(if (uiState.textOnlyMode) 6.dp else 10.dp),
                ) {
                    itemsIndexed(
                        items = uiState.items,
                        key = { _, row -> row.exercise.id },
                    ) { index, row ->
                        val isVisibleItem = index in visibleRange
                        ExerciseListItem(
                            row = row,
                            isLocked = !row.exercise.isFree && uiState.tier == Tier.FREE,
                            isPlaying = isVisibleItem && !listState.isScrollInProgress && !uiState.hideAnimations,
                            textOnlyMode = uiState.textOnlyMode,
                            onClick = { onExerciseClick(row.exercise.id) },
                            onTogglePin = { onTogglePin(row.exercise) },
                            onEdit = { onEditExercise(row.exercise) },
                            onRestore = { onRestoreExercise(row.exercise.id) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ExerciseListItem(
    row: ExerciseListRow,
    isLocked: Boolean,
    isPlaying: Boolean,
    textOnlyMode: Boolean,
    onClick: () -> Unit,
    onTogglePin: () -> Unit,
    onEdit: () -> Unit,
    onRestore: () -> Unit,
) {
    val exercise = row.exercise
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("exercise_item_${exercise.id}")
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(if (textOnlyMode) 12.dp else 16.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = if (textOnlyMode) 8.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!textOnlyMode) {
                ExerciseLottie(
                    lottieAsset = exercise.lottieAsset,
                    thumbnailAsset = exercise.thumbnailAsset,
                    isPlaying = isPlaying,
                    contentDescription = exercise.nameZh,
                    modifier = Modifier
                        .size(72.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp)),
                )
                Spacer(modifier = Modifier.width(12.dp))
            }

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = exercise.nameZh,
                        style = if (textOnlyMode) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (exercise.isCustom) {
                        TagText(text = "自定义", highlight = false)
                    }
                    if (exercise.isArchived) {
                        TagText(text = "已归档", highlight = false)
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TagText(text = exercise.bodyPart, highlight = true)
                    TagText(text = exercise.equipment, highlight = false)
                    if (row.completionCount > 0) {
                        TagText(text = "已完成 ${row.completionCount} 次", highlight = true)
                    }
                    if (isLocked) {
                        Icon(
                            imageVector = Icons.Filled.Lock,
                            contentDescription = "Pro专属动作锁",
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier
                                .size(15.dp)
                                .align(Alignment.CenterVertically)
                                .testTag("exercise_lock_${exercise.id}"),
                        )
                    }
                }
                if (exercise.pinnedNote.isNotBlank()) {
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = "备注：${exercise.pinnedNote}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                } else if (!textOnlyMode) {
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = exercise.configSummaryText(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (exercise.isArchived) {
                IconButton(onClick = onRestore) {
                    Icon(
                        imageVector = Icons.Filled.RestoreFromTrash,
                        contentDescription = "恢复动作",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            } else {
                IconButton(onClick = onTogglePin) {
                    Icon(
                        imageVector = if (exercise.isPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                        contentDescription = if (exercise.isPinned) "取消置顶" else "置顶动作",
                        tint = if (exercise.isPinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            IconButton(onClick = onEdit) {
                Icon(
                    imageVector = Icons.Filled.Edit,
                    contentDescription = "配置动作",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
internal fun TagText(text: String, highlight: Boolean = false) {
    Surface(
        color = if (highlight) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(6.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = if (highlight) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

internal fun difficultyLabel(difficulty: Int): String = when (difficulty) {
    1 -> "新手"
    2 -> "进阶"
    else -> "高阶"
}
