package com.fitness.feature.workout.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitness.feature.workout.ui.components.ExerciseLottie
import com.fitness.feature.workout.ui.detail.ExerciseChartRange
import com.fitness.feature.workout.ui.detail.ExerciseChartsTab
import com.fitness.feature.workout.ui.detail.ExerciseDetailTab
import com.fitness.feature.workout.ui.detail.ExerciseHistoryTab
import com.fitness.feature.workout.ui.library.ExerciseConfigInput
import com.fitness.feature.workout.ui.library.ExerciseEditDialog
import com.fitness.feature.workout.ui.library.configSummaryText

/**
 * 动作详情页：内联「要点 / 历史 / 图表」三合一页签。
 * - 「要点」页将个人「置顶备注」永远置于官方示范动画与官方分步要领（均默认折叠）之上；
 * - 「历史」页展示历次明细并基于预计算 PR 快照高亮里程碑（尊重 showPrBadges 开关）；
 * - 「图表」页展示 3 项 PR 纪录 KPI 卡 + 4 张纯 Compose Canvas 趋势图。
 */
@Composable
fun ExerciseDetailScreen(
    onBack: () -> Unit,
    onUpgradeClick: () -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: ExerciseDetailViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.feedbackMessage) {
        val msg = uiState.feedbackMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearFeedback()
    }

    ExerciseDetailContent(
        uiState = uiState,
        snackbarHostState = snackbarHostState,
        onBack = onBack,
        onUpgradeClick = onUpgradeClick,
        onSelectTab = viewModel::selectTab,
        onSelectChartRange = viewModel::selectChartRange,
        onToggleOfficialDemo = viewModel::toggleOfficialDemo,
        onToggleOfficialCues = viewModel::toggleOfficialCues,
        onTogglePin = viewModel::togglePin,
        onSaveConfig = viewModel::saveConfig,
        onSetArchived = viewModel::setArchived,
        modifier = modifier,
    )
}

@Composable
private fun ExerciseDetailContent(
    uiState: ExerciseDetailUiState,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onUpgradeClick: () -> Unit,
    onSelectTab: (ExerciseDetailTab) -> Unit,
    onSelectChartRange: (ExerciseChartRange) -> Unit,
    onToggleOfficialDemo: () -> Unit,
    onToggleOfficialCues: () -> Unit,
    onTogglePin: () -> Unit,
    onSaveConfig: (ExerciseConfigInput) -> Unit,
    onSetArchived: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showEditDialog by remember { mutableStateOf(false) }
    val exercise = uiState.exercise

    if (showEditDialog && exercise != null) {
        ExerciseEditDialog(
            initial = ExerciseConfigInput.fromEntity(exercise),
            isArchived = exercise.isArchived,
            onDismiss = { showEditDialog = false },
            onSave = onSaveConfig,
            onToggleArchive = onSetArchived,
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                }
                Text(
                    text = exercise?.nameZh ?: if (uiState.isNotFound) "未找到动作" else "动作详情",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.weight(1f),
                )
                if (exercise != null) {
                    IconButton(onClick = onTogglePin) {
                        Icon(
                            imageVector = if (exercise.isPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                            contentDescription = if (exercise.isPinned) "取消置顶" else "置顶动作",
                            tint = if (exercise.isPinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(
                        onClick = { showEditDialog = true },
                        modifier = Modifier.testTag("detail_edit_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = "编辑动作配置",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            when {
                uiState.isLoading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("动作加载中…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                exercise == null -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("该动作不存在或已下架", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                else -> {
                    TabRow(
                        selectedTabIndex = uiState.selectedTab.ordinal,
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.primary,
                    ) {
                        ExerciseDetailTab.entries.forEach { tab ->
                            Tab(
                                selected = uiState.selectedTab == tab,
                                onClick = { onSelectTab(tab) },
                                text = {
                                    Text(
                                        text = tab.label,
                                        fontWeight = if (uiState.selectedTab == tab) FontWeight.Bold else FontWeight.Normal,
                                    )
                                },
                                modifier = Modifier.testTag("detail_tab_${tab.name}"),
                            )
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                            .padding(bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        when (uiState.selectedTab) {
                            ExerciseDetailTab.CUES -> {
                                CuesTabContent(
                                    uiState = uiState,
                                    onEditPinnedNote = { showEditDialog = true },
                                    onToggleOfficialDemo = onToggleOfficialDemo,
                                    onToggleOfficialCues = onToggleOfficialCues,
                                    onRestoreArchived = { onSetArchived(false) },
                                    onUpgradeClick = onUpgradeClick,
                                )
                            }
                            ExerciseDetailTab.HISTORY -> {
                                ExerciseHistoryTab(
                                    exerciseName = exercise.nameZh,
                                    entries = uiState.historyEntries,
                                    showPrBadges = uiState.showPrBadges,
                                )
                            }
                            ExerciseDetailTab.CHARTS -> {
                                ExerciseChartsTab(
                                    snapshot = uiState.prSnapshot,
                                    chartsData = uiState.chartsData,
                                    selectedRange = uiState.selectedChartRange,
                                    onSelectRange = onSelectChartRange,
                                )
                            }
                        }
                    }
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CuesTabContent(
    uiState: ExerciseDetailUiState,
    onEditPinnedNote: () -> Unit,
    onToggleOfficialDemo: () -> Unit,
    onToggleOfficialCues: () -> Unit,
    onRestoreArchived: () -> Unit,
    onUpgradeClick: () -> Unit,
) {
    val exercise = uiState.exercise ?: return
    var isPlaying by rememberSaveable { mutableStateOf(true) }
    var speed by rememberSaveable { mutableFloatStateOf(1f) }

    // 1. 个人「置顶备注」永远排在最上方（高于可折叠官方示范动画与官方要点）
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("detail_pinned_note_card"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "我的置顶备注",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                IconButton(onClick = onEditPinnedNote, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = Icons.Filled.Edit,
                        contentDescription = "编辑置顶备注",
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Text(
                text = exercise.pinnedNote.ifBlank { "暂未填写个人备注。点击右上角编辑可记录座椅档位、握距、凳角或发力提示，下次记录自动带出。" },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Text(
                text = "当前配置：${exercise.configSummaryText()}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }

    if (exercise.isArchived) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "该动作已归档（历史记录仍完整保留）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(onClick = onRestoreArchived) {
                    Text("恢复")
                }
            }
        }
    }

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        TagText(text = "目标：${exercise.bodyPart}", highlight = true)
        TagText(text = "器械：${exercise.equipment}")
        TagText(text = exercise.measurementTypeEnum.displayName)
        TagText(text = difficultyLabel(exercise.difficulty))
        if (uiState.isLocked) TagText(text = "Pro 专属")
    }

    // 2. 官方示范动画（默认折叠，且尊重 hideImages / hideAnimations 偏好）
    CollapsibleSectionCard(
        title = "官方示范动画",
        subtitle = when {
            uiState.hideImages -> "无图模式已开启"
            uiState.hideAnimations -> "动画已关闭，展开显示静态缩略图"
            uiState.officialDemoExpanded -> "点击收起示范"
            else -> "默认折叠，点击展开示范"
        },
        expanded = uiState.officialDemoExpanded,
        onToggle = onToggleOfficialDemo,
        testTag = "detail_official_demo_toggle",
    ) {
        if (uiState.hideImages) {
            Text(
                text = "当前处于纯文本无图模式，已隐藏动作示范图片与动画。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else if (exercise.lottieAsset.isBlank() && exercise.thumbnailAsset.isBlank()) {
            Text(
                text = "自定义动作暂无官方示范动画。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            val allowPlay = !uiState.hideAnimations && isPlaying
            ExerciseLottie(
                lottieAsset = exercise.lottieAsset,
                thumbnailAsset = exercise.thumbnailAsset,
                isPlaying = allowPlay,
                speed = speed,
                contentDescription = "${exercise.nameZh}动作示范",
                modifier = Modifier
                    .fillMaxWidth()
                    .height(240.dp)
                    .testTag("exercise_detail_lottie"),
            )
            if (!uiState.hideAnimations) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Card(
                        shape = CircleShape,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary),
                        onClick = { isPlaying = !isPlaying },
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (isPlaying) "暂停示范" else "播放示范",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier
                                .padding(10.dp)
                                .size(22.dp),
                        )
                    }
                    FilterChip(
                        selected = speed == 0.5f,
                        onClick = { speed = 0.5f },
                        label = { Text("0.5x") },
                        modifier = Modifier.testTag("speed_0_5x"),
                    )
                    FilterChip(
                        selected = speed == 1f,
                        onClick = { speed = 1f },
                        label = { Text("1x") },
                        modifier = Modifier.testTag("speed_1x"),
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = if (isPlaying) "循环播放中" else "已暂停",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    // 3. 官方分步要领、常见错误与呼吸提示（默认折叠）
    CollapsibleSectionCard(
        title = "官方要点与常见错误",
        subtitle = if (uiState.officialCuesExpanded) {
            "点击收起要领"
        } else {
            "默认折叠（${uiState.steps.size} 条步骤 / ${uiState.mistakes.size} 条避坑）"
        },
        expanded = uiState.officialCuesExpanded,
        onToggle = onToggleOfficialCues,
        testTag = "detail_official_cues_toggle",
    ) {
        Text(
            text = "协同肌群：${if (exercise.secondaryMuscles.isEmpty()) "以目标肌群孤立发力为主" else exercise.secondaryMuscles.joinToString("、")}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "推荐组次：${exercise.defaultSets} 组 × ${exercise.defaultReps} 次 · 休息 ${exercise.restSeconds} 秒",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
        )

        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "分步要领（${uiState.visibleSteps.size}/${uiState.steps.size}）",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        uiState.visibleSteps.forEachIndexed { index, step ->
            Row(
                modifier = Modifier.padding(vertical = 3.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Box(
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(22.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "${index + 1}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = step,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }

        if (uiState.isLocked) {
            Spacer(modifier = Modifier.height(8.dp))
            LockedUpgradeOverlay(
                hiddenStepsCount = (uiState.steps.size - uiState.visibleSteps.size).coerceAtLeast(0),
                onUpgradeClick = onUpgradeClick,
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "常见错误",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (uiState.isLocked) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Lock,
                    contentDescription = "常见错误已锁定",
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "升级后查看完整 ${uiState.mistakes.size} 条常见错误与避坑要点",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            uiState.mistakes.forEach { mistake ->
                Row(
                    modifier = Modifier.padding(vertical = 3.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        Icons.Filled.Warning,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = mistake,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "呼吸提示",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = exercise.breathingTip,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun CollapsibleSectionCard(
    title: String,
    subtitle: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    testTag: String,
    content: @Composable () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .padding(16.dp)
                    .testTag(testTag),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = if (expanded) "收起" else "展开",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    content()
                }
            }
        }
    }
}

@Composable
private fun LockedUpgradeOverlay(
    hiddenStepsCount: Int,
    onUpgradeClick: () -> Unit,
) {
    val overlayStart = MaterialTheme.colorScheme.surface.copy(alpha = 0.80f)
    val overlayEnd = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(148.dp)
            .testTag("upgrade_overlay"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .blur(10.dp)
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            repeat(3) { idx ->
                Text(
                    text = "${idx + 3}. 核心保持稳定，注意关节对位与动作节奏控制……",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(colors = listOf(overlayStart, overlayEnd)))
                .padding(14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Filled.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "升级 Pro 解锁全部 80 个动作详解",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Text(
                    text = "继续查看剩余 $hiddenStepsCount 条分步要领与常见错误提示",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    onClick = onUpgradeClick,
                    modifier = Modifier.testTag("upgrade_button"),
                ) {
                    Text("升级解锁")
                }
            }
        }
    }
}
