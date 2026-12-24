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
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitness.core.database.entity.ExerciseEntity
import com.fitness.core.database.entitlement.Tier
import com.fitness.feature.workout.ui.components.ExerciseLottie

/** 动作库列表页入口（搜索 + 肌群/器械筛选 + Pro 小锁标 + 点击进详情）。 */
@Composable
fun ExerciseLibraryScreen(
    onExerciseClick: (Int) -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    viewModel: ExerciseLibraryViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    ExerciseLibraryContent(
        uiState = uiState,
        onExerciseClick = onExerciseClick,
        onSearchQueryChange = viewModel::onSearchQueryChange,
        onBodyPartSelected = viewModel::onBodyPartSelected,
        onEquipmentSelected = viewModel::onEquipmentSelected,
        onClearFilters = viewModel::clearFilters,
        onCyclePreviewTier = viewModel::cyclePreviewTier,
        onBack = onBack,
        modifier = modifier,
    )
}

@Composable
private fun ExerciseLibraryContent(
    uiState: ExerciseLibraryUiState,
    onExerciseClick: (Int) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onBodyPartSelected: (String?) -> Unit,
    onEquipmentSelected: (String?) -> Unit,
    onClearFilters: () -> Unit,
    onCyclePreviewTier: () -> Unit,
    onBack: (() -> Unit)?,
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

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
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
                    text = "80 个专业动作 · 本地离线查询",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.clickable(onClick = onCyclePreviewTier),
            ) {
                Text(
                    text = "预览档位：${uiState.tier.displayName}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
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

        Spacer(modifier = Modifier.height(8.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                FilterChip(
                    selected = uiState.selectedBodyPart == null,
                    onClick = { onBodyPartSelected(null) },
                    label = { Text("全部肌群") },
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
                modifier = Modifier.padding(vertical = 4.dp),
            )
        }

        Box(modifier = Modifier.weight(1f)) {
            if (uiState.exercises.isEmpty() && !uiState.isLoading) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("没有找到匹配的动作", color = MaterialTheme.colorScheme.onSurface)
                    Button(onClick = onClearFilters) {
                        Text("清除筛选")
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    itemsIndexed(
                        items = uiState.exercises,
                        key = { _, item -> item.id },
                    ) { index, exercise ->
                        // 仅可视且非滚动中的列表项播放 Lottie，其余保持首帧/当前帧静止
                        val isVisibleItem = index in visibleRange
                        ExerciseListItem(
                            exercise = exercise,
                            isLocked = !exercise.isFree && uiState.tier == Tier.FREE,
                            isPlaying = isVisibleItem && !listState.isScrollInProgress,
                            onClick = { onExerciseClick(exercise.id) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ExerciseListItem(
    exercise: ExerciseEntity,
    isLocked: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("exercise_item_${exercise.id}")
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExerciseLottie(
                lottieAsset = exercise.lottieAsset,
                thumbnailAsset = exercise.thumbnailAsset,
                isPlaying = isPlaying,
                contentDescription = exercise.nameZh,
                modifier = Modifier
                    .size(88.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp)),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = exercise.nameZh,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TagText(text = exercise.bodyPart, highlight = true)
                    TagText(text = exercise.equipment, highlight = false)
                    TagText(text = difficultyLabel(exercise.difficulty), highlight = false)
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "${exercise.defaultSets} 组 × ${exercise.defaultReps} 次 · 休息 ${exercise.restSeconds}s",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (isLocked) {
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    imageVector = Icons.Filled.Lock,
                    contentDescription = "Pro专属动作锁",
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier
                        .size(20.dp)
                        .testTag("exercise_lock_${exercise.id}"),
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
            color = if (highlight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

internal fun difficultyLabel(difficulty: Int): String = when (difficulty) {
    1 -> "新手"
    2 -> "进阶"
    else -> "高阶"
}
