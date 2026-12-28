package com.fitness.feature.diet

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitness.core.database.entity.CarbCycleTemplateEntity
import com.fitness.core.database.entity.CustomFoodEntity
import com.fitness.core.database.entity.DietEntryEntity
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private data class QuickEntryDialogState(
    val mealType: MealType,
    val existing: DietEntryEntity? = null,
)

private data class CustomFoodDialogState(
    val existing: CustomFoodEntity? = null,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DietScreen(
    onBack: () -> Unit,
    viewModel: DietViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    var quickEntryDialog by remember { mutableStateOf<QuickEntryDialogState?>(null) }
    var customFoodDialog by remember { mutableStateOf<CustomFoodDialogState?>(null) }
    var logFoodTarget by remember { mutableStateOf<CustomFoodEntity?>(null) }
    var showCustomWaterDialog by remember { mutableStateOf(false) }
    var showWaterTargetDialog by remember { mutableStateOf(false) }
    var editTemplateTarget by remember { mutableStateOf<CarbCycleTemplateEntity?>(null) }

    val exportCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri -> if (uri != null) viewModel.exportCsvToUri(uri) }

    val today = remember { LocalDate.now() }
    val dateFmt = remember { DateTimeFormatter.ofPattern("MM/dd") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("极简饮食", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            exportCsvLauncher.launch("diet_logs_${state.selectedDate}.csv")
                        },
                    ) {
                        Icon(Icons.Filled.FileUpload, contentDescription = "导出饮食 CSV")
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state.isBusy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            state.message?.let { msg ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = viewModel::clearMessage) { Text("知道了") }
                    }
                }
            }

            // 日期切换条
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { viewModel.changeDate(-1) }) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "前一天")
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.clickable { viewModel.goToToday() },
                ) {
                    val label = when (state.selectedDate) {
                        today -> "今天 · ${state.selectedDate.format(dateFmt)}"
                        today.minusDays(1) -> "昨天 · ${state.selectedDate.format(dateFmt)}"
                        today.plusDays(1) -> "明天 · ${state.selectedDate.format(dateFmt)}"
                        else -> state.selectedDate.toString()
                    }
                    Text(
                        text = label,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                IconButton(onClick = { viewModel.changeDate(1) }) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "后一天")
                }
            }

            DailySummaryCard(
                totals = state.dailyTotals,
                activeTarget = state.activeCarbTemplate,
                onApplyTemplateClick = { viewModel.selectTab(DietTab.CARB_CYCLE) },
            )

            WaterTrackerCard(
                progress = state.waterProgress,
                logCount = state.waterLogs.size,
                onAdd250 = { viewModel.addWater(250) },
                onAdd500 = { viewModel.addWater(500) },
                onCustomAdd = { showCustomWaterDialog = true },
                onUndo = viewModel::undoLastWaterLog,
                onReset = viewModel::resetTodayWaterLogs,
                onEditTarget = { showWaterTargetDialog = true },
            )

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                DietTab.entries.forEachIndexed { idx, tab ->
                    SegmentedButton(
                        selected = state.selectedTab == tab,
                        onClick = { viewModel.selectTab(tab) },
                        shape = SegmentedButtonDefaults.itemShape(index = idx, count = DietTab.entries.size),
                        label = { Text(tab.label) },
                    )
                }
            }

            when (state.selectedTab) {
                DietTab.TODAY -> TodayMealsSection(
                    entries = state.entries,
                    onQuickAdd = { meal -> quickEntryDialog = QuickEntryDialogState(mealType = meal) },
                    onEditEntry = { entry ->
                        quickEntryDialog = QuickEntryDialogState(
                            mealType = MealType.fromToken(entry.mealType),
                            existing = entry,
                        )
                    },
                    onDeleteEntry = { entry -> viewModel.deleteEntry(entry.id) },
                )

                DietTab.FOODS -> CustomFoodsSection(
                    foods = state.filteredFoods,
                    searchQuery = state.foodSearchQuery,
                    onSearchChange = viewModel::updateFoodSearchQuery,
                    onAddFood = { customFoodDialog = CustomFoodDialogState() },
                    onToggleFavorite = viewModel::toggleCustomFoodFavorite,
                    onEditFood = { food -> customFoodDialog = CustomFoodDialogState(existing = food) },
                    onDeleteFood = { food -> viewModel.deleteCustomFood(food.id) },
                    onQuickLogFood = { food -> logFoodTarget = food },
                )

                DietTab.CARB_CYCLE -> CarbCycleSection(
                    templates = state.carbTemplates,
                    hasValidBodyweight = state.hasValidBodyweight,
                    basisLabel = state.carbCycleBasisLabel,
                    onRecalculateFromWeight = { viewModel.estimateTemplatesFromBodyweight() },
                    onEditTemplate = { editTemplateTarget = it },
                    onApplyTemplate = { viewModel.applyTemplateToToday(it.id) },
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    quickEntryDialog?.let { dialog ->
        QuickEntryDialog(
            initialMealType = dialog.mealType,
            existing = dialog.existing,
            onDismiss = { quickEntryDialog = null },
            onSave = { meal, name, p, c, f, note ->
                viewModel.quickLogEntry(
                    existingId = dialog.existing?.id,
                    existingUuid = dialog.existing?.uuid,
                    mealType = meal,
                    nameInput = name,
                    proteinInput = p,
                    carbsInput = c,
                    fatInput = f,
                    noteInput = note,
                )
                quickEntryDialog = null
            },
        )
    }

    customFoodDialog?.let { dialog ->
        CustomFoodDialog(
            existing = dialog.existing,
            onDismiss = { customFoodDialog = null },
            onSave = { name, serving, p, c, f, fav ->
                viewModel.saveCustomFood(
                    existingId = dialog.existing?.id,
                    existingUuid = dialog.existing?.uuid,
                    nameInput = name,
                    servingDescInput = serving,
                    proteinInput = p,
                    carbsInput = c,
                    fatInput = f,
                    isFavorite = fav,
                )
                customFoodDialog = null
            },
        )
    }

    logFoodTarget?.let { food ->
        LogCustomFoodDialog(
            food = food,
            onDismiss = { logFoodTarget = null },
            onConfirm = { meal, multiplier ->
                viewModel.logCustomFood(food, meal, multiplier)
                logFoodTarget = null
            },
        )
    }

    if (showCustomWaterDialog) {
        SingleNumberDialog(
            title = "自定义饮水量 (ml)",
            label = "毫升 (1–5000)",
            initialValue = "350",
            confirmLabel = "记录",
            onDismiss = { showCustomWaterDialog = false },
            onConfirm = { input ->
                viewModel.addCustomWater(input)
                showCustomWaterDialog = false
            },
        )
    }

    if (showWaterTargetDialog) {
        SingleNumberDialog(
            title = "每日饮水目标 (ml)",
            label = "目标毫升 (500–10000)",
            initialValue = state.waterProgress.targetMl.toString(),
            confirmLabel = "保存",
            onDismiss = { showWaterTargetDialog = false },
            onConfirm = { input ->
                viewModel.updateDailyWaterTarget(input)
                showWaterTargetDialog = false
            },
        )
    }

    editTemplateTarget?.let { template ->
        EditCarbCycleTemplateDialog(
            template = template,
            onDismiss = { editTemplateTarget = null },
            onSave = { name, p, c, f ->
                viewModel.saveCarbCycleTemplate(template, name, p, c, f)
                editTemplateTarget = null
            },
        )
    }
}

@Composable
private fun DailySummaryCard(
    totals: MacroTotals,
    activeTarget: CarbCycleTemplateEntity?,
    onApplyTemplateClick: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = "当日总热量",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = buildString {
                            append("${totals.caloriesKcal}")
                            if (activeTarget != null && activeTarget.caloriesKcal > 0) {
                                append(" / ${activeTarget.caloriesKcal}")
                            }
                            append(" kcal")
                        },
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (activeTarget != null) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                    modifier = Modifier.clickable { onApplyTemplateClick() },
                ) {
                    Text(
                        text = activeTarget?.name ?: "设置碳循环目标",
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (activeTarget != null) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }

            if (activeTarget != null && activeTarget.caloriesKcal > 0) {
                LinearProgressIndicator(
                    progress = { (totals.caloriesKcal.toFloat() / activeTarget.caloriesKcal.toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MacroProgressChip(
                    label = "蛋白",
                    current = totals.proteinG,
                    target = activeTarget?.proteinG,
                    modifier = Modifier.weight(1f),
                )
                MacroProgressChip(
                    label = "碳水",
                    current = totals.carbsG,
                    target = activeTarget?.carbsG,
                    modifier = Modifier.weight(1f),
                )
                MacroProgressChip(
                    label = "脂肪",
                    current = totals.fatG,
                    target = activeTarget?.fatG,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun MacroProgressChip(
    label: String,
    current: Double,
    target: Double?,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(10.dp),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = buildString {
                    append(DietCalculator.formatMacroGrams(current))
                    if (target != null && target > 0.0) {
                        append("/${DietCalculator.formatMacroGrams(target)}")
                    }
                    append("g")
                },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (target != null && target > 0.0) {
                LinearProgressIndicator(
                    progress = { (current / target).toFloat().coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun WaterTrackerCard(
    progress: WaterProgress,
    logCount: Int,
    onAdd250: () -> Unit,
    onAdd500: () -> Unit,
    onCustomAdd: () -> Unit,
    onUndo: () -> Unit,
    onReset: () -> Unit,
    onEditTarget: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.WaterDrop,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "饮水打卡",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "${progress.totalMl} / ${progress.targetMl} ml",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                    )
                }
                TextButton(onClick = onEditTarget) { Text("改目标") }
            }

            LinearProgressIndicator(
                progress = { progress.ratio },
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(onClick = onAdd250, modifier = Modifier.weight(1f)) {
                    Text("+250")
                }
                OutlinedButton(onClick = onAdd500, modifier = Modifier.weight(1f)) {
                    Text("+500")
                }
                OutlinedButton(onClick = onCustomAdd, modifier = Modifier.weight(1f)) {
                    Text("自定义")
                }
                IconButton(onClick = onUndo, enabled = logCount > 0) {
                    Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "撤销最近一次饮水")
                }
                IconButton(onClick = onReset, enabled = logCount > 0) {
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription = "重置当日饮水",
                        tint = if (logCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun TodayMealsSection(
    entries: List<DietEntryEntity>,
    onQuickAdd: (MealType) -> Unit,
    onEditEntry: (DietEntryEntity) -> Unit,
    onDeleteEntry: (DietEntryEntity) -> Unit,
) {
    Button(
        onClick = { onQuickAdd(MealType.LUNCH) },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text("快速录入（仅填蛋白 / 碳水 / 脂肪）")
    }

    val grouped = entries.groupBy { MealType.fromToken(it.mealType) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        MealType.entries.forEach { meal ->
            val mealEntries = grouped[meal].orEmpty()
            val mealTotals = DietCalculator.sumMacros(mealEntries)
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text(
                                text = meal.label,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = if (mealEntries.isEmpty()) {
                                    "尚未记录"
                                } else {
                                    "${mealTotals.caloriesKcal} kcal · P${DietCalculator.formatMacroGrams(mealTotals.proteinG)} " +
                                        "C${DietCalculator.formatMacroGrams(mealTotals.carbsG)} F${DietCalculator.formatMacroGrams(mealTotals.fatG)}"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = { onQuickAdd(meal) }) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(2.dp))
                            Text("添加")
                        }
                    }

                    mealEntries.forEachIndexed { idx, entry ->
                        if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    text = "P${DietCalculator.formatMacroGrams(entry.proteinG)}g · " +
                                        "C${DietCalculator.formatMacroGrams(entry.carbsG)}g · " +
                                        "F${DietCalculator.formatMacroGrams(entry.fatG)}g · " +
                                        "${entry.caloriesKcal} kcal",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (entry.note.isNotBlank()) {
                                    Text(
                                        text = entry.note,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            IconButton(onClick = { onEditEntry(entry) }) {
                                Icon(Icons.Filled.Edit, contentDescription = "编辑", modifier = Modifier.size(18.dp))
                            }
                            IconButton(onClick = { onDeleteEntry(entry) }) {
                                Icon(
                                    Icons.Filled.Delete,
                                    contentDescription = "删除",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CustomFoodsSection(
    foods: List<CustomFoodEntity>,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    onAddFood: () -> Unit,
    onToggleFavorite: (CustomFoodEntity) -> Unit,
    onEditFood: (CustomFoodEntity) -> Unit,
    onDeleteFood: (CustomFoodEntity) -> Unit,
    onQuickLogFood: (CustomFoodEntity) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchChange,
            placeholder = { Text("搜索个人常用食物") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
        Button(onClick = onAddFood) {
            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text("新建")
        }
    }

    if (foods.isEmpty()) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("暂无个人常用食物", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    text = "纯本地极简维护常吃食物（无在线庞大食物库），星标收藏后将置顶显示，支持一键按份数倍率记一餐。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
        return
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        foods.forEach { food ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { onToggleFavorite(food) }) {
                        Icon(
                            imageVector = if (food.isFavorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                            contentDescription = if (food.isFavorite) "取消收藏" else "收藏常用",
                            tint = if (food.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${food.name}（${food.servingDesc}）",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "P${DietCalculator.formatMacroGrams(food.proteinG)}g · " +
                                "C${DietCalculator.formatMacroGrams(food.carbsG)}g · " +
                                "F${DietCalculator.formatMacroGrams(food.fatG)}g · " +
                                "${food.caloriesKcal} kcal",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = { onQuickLogFood(food) }) { Text("记一餐") }
                    IconButton(onClick = { onEditFood(food) }) {
                        Icon(Icons.Filled.Edit, contentDescription = "编辑", modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = { onDeleteFood(food) }) {
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = "删除",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CarbCycleSection(
    templates: List<CarbCycleTemplateEntity>,
    hasValidBodyweight: Boolean,
    basisLabel: String,
    onRecalculateFromWeight: () -> Unit,
    onEditTemplate: (CarbCycleTemplateEntity) -> Unit,
    onApplyTemplate: (CarbCycleTemplateEntity) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (hasValidBodyweight) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            },
        ),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = basisLabel,
                style = MaterialTheme.typography.bodySmall,
                color = if (hasValidBodyweight) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            OutlinedButton(onClick = onRecalculateFromWeight) {
                Text("按最新体重重算三档")
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        templates.forEach { template ->
            val tier = CarbCycleTier.fromToken(template.tier)
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = template.name,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = tier.description,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = "${template.caloriesKcal} kcal",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }

                    Text(
                        text = "蛋白 ${DietCalculator.formatMacroGrams(template.proteinG)}g · " +
                            "碳水 ${DietCalculator.formatMacroGrams(template.carbsG)}g · " +
                            "脂肪 ${DietCalculator.formatMacroGrams(template.fatG)}g",
                        style = MaterialTheme.typography.bodyMedium,
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = { onEditTemplate(template) },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("手动覆写")
                        }
                        Button(
                            onClick = { onApplyTemplate(template) },
                            enabled = !template.isActive,
                            modifier = Modifier.weight(1f),
                        ) {
                            if (template.isActive) {
                                Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("今日生效中")
                            } else {
                                Text("应用到今天")
                            }
                        }
                    }
                }
            }
        }
    }
}
