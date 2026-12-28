package com.fitness.feature.diet

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitness.core.database.dao.BodyMetricDao
import com.fitness.core.database.dao.DietDao
import com.fitness.core.database.entity.CarbCycleTemplateEntity
import com.fitness.core.database.entity.CustomFoodEntity
import com.fitness.core.database.entity.DietEntryEntity
import com.fitness.core.database.entity.WaterLogEntity
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class DietUiState(
    val selectedDate: LocalDate = LocalDate.now(),
    val selectedTab: DietTab = DietTab.TODAY,
    val entries: List<DietEntryEntity> = emptyList(),
    val dailyTotals: MacroTotals = MacroTotals(),
    val waterLogs: List<WaterLogEntity> = emptyList(),
    val waterProgress: WaterProgress = WaterProgress(),
    val customFoods: List<CustomFoodEntity> = emptyList(),
    val foodSearchQuery: String = "",
    val filteredFoods: List<CustomFoodEntity> = emptyList(),
    val carbTemplates: List<CarbCycleTemplateEntity> = emptyList(),
    val activeCarbTemplate: CarbCycleTemplateEntity? = null,
    val latestBodyweightKg: Double? = null,
    val hasValidBodyweight: Boolean = false,
    val carbCycleBasisLabel: String = DietCalculator.buildBasisLabel(null),
    val message: String? = null,
    val isBusy: Boolean = false,
)

private data class DietLocalState(
    val selectedDateEpochDay: Long = LocalDate.now().toEpochDay(),
    val selectedTab: DietTab = DietTab.TODAY,
    val foodSearchQuery: String = "",
    val waterTargetMl: Int = WaterProgress.DEFAULT_WATER_TARGET_ML,
    val message: String? = null,
    val isBusy: Boolean = false,
)

private data class DietDbDayData(
    val entries: List<DietEntryEntity>,
    val waterLogs: List<WaterLogEntity>,
)

private data class DietDbCatalogData(
    val foods: List<CustomFoodEntity>,
    val templates: List<CarbCycleTemplateEntity>,
    val latestWeightKg: Double?,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class DietViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val dietDao: DietDao,
    private val bodyMetricDao: BodyMetricDao,
    private val dietPrefsStore: DietPreferencesStore,
) : ViewModel() {

    private val selectedDateFlow = MutableStateFlow(LocalDate.now().toEpochDay())

    private val localState = MutableStateFlow(
        DietLocalState(
            selectedDateEpochDay = selectedDateFlow.value,
            waterTargetMl = dietPrefsStore.readDailyWaterTargetMl(),
        ),
    )

    private val dayDataFlow = selectedDateFlow.flatMapLatest { day ->
        combine(
            dietDao.observeEntriesForDay(day).onStart { emit(emptyList()) },
            dietDao.observeWaterLogsForDay(day).onStart { emit(emptyList()) },
        ) { entries, waterLogs ->
            DietDbDayData(entries = entries, waterLogs = waterLogs)
        }
    }

    private val catalogDataFlow = combine(
        dietDao.observeCustomFoods().onStart { emit(emptyList()) },
        dietDao.observeCarbCycleTemplates().onStart { emit(emptyList()) },
        bodyMetricDao.observeLatestWeight().onStart { emit(null) },
    ) { foods, templates, latestWeight ->
        DietDbCatalogData(
            foods = foods,
            templates = templates,
            latestWeightKg = latestWeight?.weightKg?.takeIf { DietCalculator.isValidBodyweight(it) },
        )
    }

    val uiState: StateFlow<DietUiState> = combine(
        dayDataFlow,
        catalogDataFlow,
        localState,
    ) { dayData, catalog, local ->
        val sortedTemplates = catalog.templates.sortedBy { CarbCycleTier.fromToken(it.tier).ordinal }
        val activeTemplate = sortedTemplates.firstOrNull { it.isActive }
        val filteredFoods = DietCalculator.sortAndFilterCustomFoods(catalog.foods, local.foodSearchQuery)
        val hasWeight = DietCalculator.isValidBodyweight(catalog.latestWeightKg)
        DietUiState(
            selectedDate = LocalDate.ofEpochDay(local.selectedDateEpochDay),
            selectedTab = local.selectedTab,
            entries = dayData.entries,
            dailyTotals = DietCalculator.sumMacros(dayData.entries),
            waterLogs = dayData.waterLogs,
            waterProgress = DietCalculator.computeWaterProgress(dayData.waterLogs, local.waterTargetMl),
            customFoods = catalog.foods,
            foodSearchQuery = local.foodSearchQuery,
            filteredFoods = filteredFoods,
            carbTemplates = sortedTemplates,
            activeCarbTemplate = activeTemplate,
            latestBodyweightKg = catalog.latestWeightKg,
            hasValidBodyweight = hasWeight,
            carbCycleBasisLabel = DietCalculator.buildBasisLabel(catalog.latestWeightKg),
            message = local.message,
            isBusy = local.isBusy,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = DietUiState(
            waterProgress = WaterProgress(totalMl = 0, targetMl = dietPrefsStore.readDailyWaterTargetMl()),
        ),
    )

    init {
        ensureDefaultCarbTemplates()
    }

    fun ensureDefaultCarbTemplates() {
        viewModelScope.launch {
            if (dietDao.getAllCarbCycleTemplates().isEmpty()) {
                val weightKg = bodyMetricDao.getLatestValidWeight()?.weightKg
                val defaults = DietCalculator.buildCarbCycleTemplates(
                    weightKg = weightKg,
                    existing = emptyList(),
                    nowEpochMs = System.currentTimeMillis(),
                )
                dietDao.seedDefaultCarbCycleTemplatesIfEmpty(defaults)
            }
        }
    }

    fun selectTab(tab: DietTab) {
        localState.value = localState.value.copy(selectedTab = tab)
    }

    fun changeDate(deltaDays: Long) {
        val next = localState.value.selectedDateEpochDay + deltaDays
        selectedDateFlow.value = next
        localState.value = localState.value.copy(selectedDateEpochDay = next)
    }

    fun goToToday() {
        val today = LocalDate.now().toEpochDay()
        selectedDateFlow.value = today
        localState.value = localState.value.copy(selectedDateEpochDay = today)
    }

    fun updateFoodSearchQuery(query: String) {
        localState.value = localState.value.copy(foodSearchQuery = query)
    }

    fun clearMessage() {
        localState.value = localState.value.copy(message = null)
    }

    fun quickLogEntry(
        existingId: Long?,
        existingUuid: String?,
        mealType: MealType,
        nameInput: String,
        proteinInput: String,
        carbsInput: String,
        fatInput: String,
        noteInput: String,
        nowEpochMs: Long = System.currentTimeMillis(),
    ) {
        val p = parseNonNegativeMacro(proteinInput, "蛋白质").getOrElse {
            localState.value = localState.value.copy(message = it.message)
            return
        }
        val c = parseNonNegativeMacro(carbsInput, "碳水").getOrElse {
            localState.value = localState.value.copy(message = it.message)
            return
        }
        val f = parseNonNegativeMacro(fatInput, "脂肪").getOrElse {
            localState.value = localState.value.copy(message = it.message)
            return
        }
        if (p == 0.0 && c == 0.0 && f == 0.0) {
            localState.value = localState.value.copy(message = "请至少填写一项大于 0 的营养素克数")
            return
        }

        val name = nameInput.trim().ifBlank { "${mealType.label}快速录入" }
        val kcal = DietCalculator.computeCaloriesKcal(p, c, f)
        val entry = DietEntryEntity(
            id = existingId ?: 0L,
            uuid = existingUuid?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(),
            dateEpochDay = localState.value.selectedDateEpochDay,
            mealType = mealType.name,
            name = name,
            proteinG = DietCalculator.roundOneDecimal(p),
            carbsG = DietCalculator.roundOneDecimal(c),
            fatG = DietCalculator.roundOneDecimal(f),
            caloriesKcal = kcal,
            note = noteInput.trim(),
            updatedAtEpochMs = nowEpochMs,
        )
        viewModelScope.launch {
            dietDao.upsertEntry(entry)
            localState.value = localState.value.copy(
                message = if (existingId != null && existingId > 0L) "已更新饮食记录" else "已计入${mealType.label}（$kcal kcal）",
            )
        }
    }

    fun deleteEntry(id: Long) {
        viewModelScope.launch {
            dietDao.deleteEntryById(id)
            localState.value = localState.value.copy(message = "已删除饮食记录")
        }
    }

    fun saveCustomFood(
        existingId: Long?,
        existingUuid: String?,
        nameInput: String,
        servingDescInput: String,
        proteinInput: String,
        carbsInput: String,
        fatInput: String,
        isFavorite: Boolean,
        nowEpochMs: Long = System.currentTimeMillis(),
    ) {
        val name = nameInput.trim()
        if (name.isEmpty()) {
            localState.value = localState.value.copy(message = "请填写食物名称")
            return
        }
        val p = parseNonNegativeMacro(proteinInput, "蛋白质").getOrElse {
            localState.value = localState.value.copy(message = it.message)
            return
        }
        val c = parseNonNegativeMacro(carbsInput, "碳水").getOrElse {
            localState.value = localState.value.copy(message = it.message)
            return
        }
        val f = parseNonNegativeMacro(fatInput, "脂肪").getOrElse {
            localState.value = localState.value.copy(message = it.message)
            return
        }
        val kcal = DietCalculator.computeCaloriesKcal(p, c, f)
        val food = CustomFoodEntity(
            id = existingId ?: 0L,
            uuid = existingUuid?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(),
            name = name,
            servingDesc = servingDescInput.trim().ifBlank { "1 份" },
            proteinG = DietCalculator.roundOneDecimal(p),
            carbsG = DietCalculator.roundOneDecimal(c),
            fatG = DietCalculator.roundOneDecimal(f),
            caloriesKcal = kcal,
            isFavorite = isFavorite,
            updatedAtEpochMs = nowEpochMs,
        )
        viewModelScope.launch {
            dietDao.upsertCustomFood(food)
            localState.value = localState.value.copy(
                message = if (existingId != null && existingId > 0L) "已更新常用食物" else "已添加常用食物",
            )
        }
    }

    fun toggleCustomFoodFavorite(food: CustomFoodEntity) {
        viewModelScope.launch {
            dietDao.upsertCustomFood(
                food.copy(
                    isFavorite = !food.isFavorite,
                    updatedAtEpochMs = System.currentTimeMillis(),
                ),
            )
        }
    }

    fun deleteCustomFood(id: Long) {
        viewModelScope.launch {
            dietDao.deleteCustomFoodById(id)
            localState.value = localState.value.copy(message = "已删除常用食物")
        }
    }

    fun logCustomFood(
        food: CustomFoodEntity,
        mealType: MealType,
        multiplierInput: String,
        nowEpochMs: Long = System.currentTimeMillis(),
    ) {
        val factor = multiplierInput.trim().toDoubleOrNull()
        if (factor == null || !factor.isFinite() || factor <= 0.0 || factor > 50.0) {
            localState.value = localState.value.copy(message = "份数倍率需在 0–50 之间")
            return
        }
        val scaled = DietCalculator.scaleCustomFood(food, factor)
        val displayMultiplier = DietCalculator.formatMacroGrams(factor)
        val displayName = if (factor == 1.0) food.name else "${food.name} ×$displayMultiplier"
        val entry = DietEntryEntity(
            uuid = UUID.randomUUID().toString(),
            dateEpochDay = localState.value.selectedDateEpochDay,
            mealType = mealType.name,
            name = displayName,
            proteinG = scaled.proteinG,
            carbsG = scaled.carbsG,
            fatG = scaled.fatG,
            caloriesKcal = scaled.caloriesKcal,
            note = food.servingDesc,
            updatedAtEpochMs = nowEpochMs,
        )
        viewModelScope.launch {
            dietDao.upsertEntry(entry)
            localState.value = localState.value.copy(
                message = "已记入${mealType.label}：$displayName（${scaled.caloriesKcal} kcal）",
            )
        }
    }

    fun addWater(amountMl: Int, nowEpochMs: Long = System.currentTimeMillis()) {
        if (amountMl <= 0 || amountMl > 5000) {
            localState.value = localState.value.copy(message = "单次饮水量需在 1–5000 ml 之间")
            return
        }
        val log = WaterLogEntity(
            uuid = UUID.randomUUID().toString(),
            dateEpochDay = localState.value.selectedDateEpochDay,
            amountMl = amountMl,
            loggedAtEpochMs = nowEpochMs,
            updatedAtEpochMs = nowEpochMs,
        )
        viewModelScope.launch {
            dietDao.upsertWaterLog(log)
        }
    }

    fun addCustomWater(amountInput: String, nowEpochMs: Long = System.currentTimeMillis()) {
        val ml = amountInput.trim().toIntOrNull()
        if (ml == null || ml <= 0 || ml > 5000) {
            localState.value = localState.value.copy(message = "请输入有效的饮水量（1–5000 ml）")
            return
        }
        addWater(ml, nowEpochMs)
    }

    fun undoLastWaterLog() {
        val lastLog = uiState.value.waterLogs.lastOrNull() ?: return
        viewModelScope.launch {
            dietDao.deleteWaterLogById(lastLog.id)
            localState.value = localState.value.copy(message = "已撤销最近一次饮水（${lastLog.amountMl} ml）")
        }
    }

    fun resetTodayWaterLogs() {
        val day = localState.value.selectedDateEpochDay
        viewModelScope.launch {
            dietDao.deleteWaterLogsForDay(day)
            localState.value = localState.value.copy(message = "已清空当日饮水记录")
        }
    }

    fun updateDailyWaterTarget(targetInput: String) {
        val target = targetInput.trim().toIntOrNull()
        if (target == null || target !in DietPreferencesStore.MIN_WATER_TARGET_ML..DietPreferencesStore.MAX_WATER_TARGET_ML) {
            localState.value = localState.value.copy(
                message = "饮水目标需在 ${DietPreferencesStore.MIN_WATER_TARGET_ML}–${DietPreferencesStore.MAX_WATER_TARGET_ML} ml 之间",
            )
            return
        }
        dietPrefsStore.writeDailyWaterTargetMl(target)
        localState.value = localState.value.copy(
            waterTargetMl = target,
            message = "每日饮水目标已更新为 $target ml",
        )
    }

    fun saveCarbCycleTemplate(
        template: CarbCycleTemplateEntity,
        nameInput: String,
        proteinInput: String,
        carbsInput: String,
        fatInput: String,
        nowEpochMs: Long = System.currentTimeMillis(),
    ) {
        val p = parseNonNegativeMacro(proteinInput, "蛋白质目标").getOrElse {
            localState.value = localState.value.copy(message = it.message)
            return
        }
        val c = parseNonNegativeMacro(carbsInput, "碳水目标").getOrElse {
            localState.value = localState.value.copy(message = it.message)
            return
        }
        val f = parseNonNegativeMacro(fatInput, "脂肪目标").getOrElse {
            localState.value = localState.value.copy(message = it.message)
            return
        }
        val tier = CarbCycleTier.fromToken(template.tier)
        val kcal = DietCalculator.computeCaloriesKcal(p, c, f)
        val updated = template.copy(
            name = nameInput.trim().ifBlank { tier.label },
            proteinG = DietCalculator.roundOneDecimal(p),
            carbsG = DietCalculator.roundOneDecimal(c),
            fatG = DietCalculator.roundOneDecimal(f),
            caloriesKcal = kcal,
            updatedAtEpochMs = nowEpochMs,
        )
        viewModelScope.launch {
            dietDao.upsertCarbCycleTemplate(updated)
            localState.value = localState.value.copy(message = "已保存「${updated.name}」（$kcal kcal）")
        }
    }

    fun applyTemplateToToday(templateId: Long, nowEpochMs: Long = System.currentTimeMillis()) {
        viewModelScope.launch {
            dietDao.applyCarbCycleTemplateInTransaction(templateId, nowEpochMs)
            val label = dietDao.getAllCarbCycleTemplates().firstOrNull { it.id == templateId }?.name ?: "模板"
            localState.value = localState.value.copy(message = "已将「$label」应用到今天")
        }
    }

    fun estimateTemplatesFromBodyweight(nowEpochMs: Long = System.currentTimeMillis()) {
        viewModelScope.launch {
            val weightKg = bodyMetricDao.getLatestValidWeight()?.weightKg
            if (!DietCalculator.isValidBodyweight(weightKg)) {
                localState.value = localState.value.copy(
                    message = "未找到有效体重记录，请先在「身体数据」录入体重，或直接手动编辑三档克数",
                )
                return@launch
            }
            val existing = dietDao.getAllCarbCycleTemplates()
            val updated = DietCalculator.buildCarbCycleTemplates(
                weightKg = weightKg,
                existing = existing,
                nowEpochMs = nowEpochMs,
            )
            dietDao.upsertCarbCycleTemplatesInTransaction(updated)
            localState.value = localState.value.copy(
                message = "已按最近体重 ${String.format(java.util.Locale.US, "%.1f", weightKg)} kg 重新估算三档模板",
            )
        }
    }

    suspend fun buildCsvExportString(): String {
        val entries = dietDao.getAllEntries()
        val waterLogs = dietDao.getAllWaterLogs()
        return DietCsvExporter.exportCsv(entries, waterLogs)
    }

    fun exportCsvToUri(uri: Uri) {
        viewModelScope.launch {
            localState.value = localState.value.copy(isBusy = true, message = null)
            val result = runCatching {
                val csv = buildCsvExportString()
                withContext(Dispatchers.IO) {
                    appContext.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(csv.toByteArray(Charsets.UTF_8))
                    } ?: error("无法写入目标文件")
                }
            }
            localState.value = localState.value.copy(
                isBusy = false,
                message = result.fold(
                    onSuccess = { "饮食记录与饮水汇总 CSV 已导出（UTF-8 BOM）" },
                    onFailure = { "CSV 导出失败：${it.message}" },
                ),
            )
        }
    }

    private fun parseNonNegativeMacro(raw: String, label: String): Result<Double> = runCatching {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return@runCatching 0.0
        val value = trimmed.toDoubleOrNull() ?: error("${label}不是有效数字")
        require(value.isFinite() && value >= 0.0) { "${label}不能为负数" }
        require(value <= 2000.0) { "${label}数值超出合理范围（0–2000 g）" }
        value
    }
}
