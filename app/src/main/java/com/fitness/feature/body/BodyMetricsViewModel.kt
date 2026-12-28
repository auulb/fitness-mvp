package com.fitness.feature.body

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fitness.app.backup.LocalPreferencesStore
import com.fitness.app.backup.WeekStartDay
import com.fitness.core.database.dao.BodyMetricDao
import com.fitness.core.database.entity.BodyMetricEntity
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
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

enum class BodyMetricsTab(val label: String) {
    LIST("列表"),
    CHART("趋势图"),
    CALENDAR("日历"),
}

data class BodyMetricsUiState(
    val entries: List<BodyMetricEntity> = emptyList(),
    val deltasByIdKg: Map<Long, Double?> = emptyMap(),
    val movingAveragePoints: List<MovingAveragePoint> = emptyList(),
    val unit: BodyWeightUnit = BodyWeightUnit.KG,
    val selectedTab: BodyMetricsTab = BodyMetricsTab.LIST,
    val calendarMonth: YearMonth = YearMonth.now(),
    val weekStartDay: WeekStartDay = WeekStartDay.MONDAY,
    val profile: BodyProfile = BodyProfile(),
    val latestWeightKg: Double? = null,
    val latestBodyFatPct: Double? = null,
    val targetWeightKg: Double? = null,
    val latest7DayAvgKg: Double? = null,
    val derived: DerivedBodyMetrics = BodyMetricsCalculator.computeDerived(null, null, BodyProfile()),
    val pendingImportPreview: BodyCsvImportPreview? = null,
    val message: String? = null,
    val isBusy: Boolean = false,
)

private data class LocalBodyUiState(
    val unit: BodyWeightUnit,
    val selectedTab: BodyMetricsTab = BodyMetricsTab.LIST,
    val calendarMonth: YearMonth = YearMonth.now(),
    val profile: BodyProfile,
    val pendingImportPreview: BodyCsvImportPreview? = null,
    val message: String? = null,
    val isBusy: Boolean = false,
)

@HiltViewModel
class BodyMetricsViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val bodyMetricDao: BodyMetricDao,
    private val profileStore: BodyMetricsProfileStore,
    private val preferencesStore: LocalPreferencesStore,
) : ViewModel() {

    private val localState = MutableStateFlow(
        LocalBodyUiState(
            unit = profileStore.readUnit(),
            profile = profileStore.readProfile(),
        ),
    )

    val uiState: StateFlow<BodyMetricsUiState> = combine(
        bodyMetricDao.observeAll().onStart { emit(emptyList()) },
        preferencesStore.preferences,
        localState,
    ) { entries, prefs, local ->
        val latestWeight = entries.firstOrNull { it.weightKg != null && it.weightKg.isFinite() && it.weightKg > 0.0 }
        val latestFat = entries.firstOrNull { it.bodyFatPct != null && it.bodyFatPct.isFinite() && it.bodyFatPct > 0.0 }
        val latestTarget = entries.firstOrNull { it.targetWeightKg != null && it.targetWeightKg.isFinite() && it.targetWeightKg > 0.0 }
        val movingAvg = BodyMetricsCalculator.compute7DayMovingAverage(entries)
        val derived = BodyMetricsCalculator.computeDerived(
            weightKg = latestWeight?.weightKg,
            bodyFatPct = latestFat?.bodyFatPct ?: latestWeight?.bodyFatPct,
            profile = local.profile,
        )
        BodyMetricsUiState(
            entries = entries,
            deltasByIdKg = BodyMetricsCalculator.computeDeltaFromPreviousKg(entries),
            movingAveragePoints = movingAvg,
            unit = local.unit,
            selectedTab = local.selectedTab,
            calendarMonth = local.calendarMonth,
            weekStartDay = prefs.weekStartDay,
            profile = local.profile,
            latestWeightKg = latestWeight?.weightKg,
            latestBodyFatPct = latestFat?.bodyFatPct ?: latestWeight?.bodyFatPct,
            targetWeightKg = latestTarget?.targetWeightKg,
            latest7DayAvgKg = movingAvg.lastOrNull()?.avg7DayKg,
            derived = derived,
            pendingImportPreview = local.pendingImportPreview,
            message = local.message,
            isBusy = local.isBusy,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = BodyMetricsUiState(
            unit = profileStore.readUnit(),
            profile = profileStore.readProfile(),
            derived = BodyMetricsCalculator.computeDerived(null, null, profileStore.readProfile()),
        ),
    )

    fun setUnit(unit: BodyWeightUnit) {
        profileStore.writeUnit(unit)
        localState.value = localState.value.copy(unit = unit)
    }

    fun selectTab(tab: BodyMetricsTab) {
        localState.value = localState.value.copy(selectedTab = tab)
    }

    fun changeCalendarMonth(deltaMonths: Long) {
        val current = localState.value.calendarMonth
        localState.value = localState.value.copy(calendarMonth = current.plusMonths(deltaMonths))
    }

    fun clearMessage() {
        localState.value = localState.value.copy(message = null)
    }

    fun dismissImportPreview() {
        localState.value = localState.value.copy(pendingImportPreview = null)
    }

    fun saveProfile(
        heightCmInput: String,
        ageInput: String,
        sex: Sex?,
        activityLevel: ActivityLevel,
    ) {
        val height = heightCmInput.trim().takeIf { it.isNotEmpty() }?.toDoubleOrNull()
        if (heightCmInput.isNotBlank() && (height == null || !height.isFinite() || height !in 50.0..260.0)) {
            localState.value = localState.value.copy(message = "身高需在 50–260 cm 之间")
            return
        }
        val age = ageInput.trim().takeIf { it.isNotEmpty() }?.toIntOrNull()
        if (ageInput.isNotBlank() && (age == null || age !in 5..120)) {
            localState.value = localState.value.copy(message = "年龄需在 5–120 岁之间")
            return
        }
        val profile = BodyProfile(
            heightCm = height,
            ageYears = age,
            sex = sex,
            activityLevel = activityLevel,
        )
        profileStore.writeProfile(profile)
        localState.value = localState.value.copy(
            profile = profile,
            message = "身体档案已更新",
        )
    }

    fun saveEntry(
        existingId: Long?,
        existingUuid: String?,
        date: LocalDate,
        weightInput: String,
        targetWeightInput: String,
        bodyFatInput: String,
        chestInput: String,
        waistInput: String,
        hipInput: String,
        armInput: String,
        thighInput: String,
        note: String,
        zoneId: ZoneId = ZoneId.systemDefault(),
        nowEpochMs: Long = System.currentTimeMillis(),
    ) {
        val unit = localState.value.unit

        val weightKg = parseOptionalField(weightInput, "体重") { v ->
            val kg = unit.toKg(v)
            require(kg in 1.0..500.0) { "体重超出合理范围（1–500 kg）" }
            kg
        }.getOrElse {
            localState.value = localState.value.copy(message = it.message)
            return
        }

        val targetKg = parseOptionalField(targetWeightInput, "目标体重") { v ->
            val kg = unit.toKg(v)
            require(kg in 1.0..500.0) { "目标体重超出合理范围（1–500 kg）" }
            kg
        }.getOrElse {
            localState.value = localState.value.copy(message = it.message)
            return
        }

        val bodyFat = parseOptionalField(bodyFatInput, "体脂率") { v ->
            require(v in 1.0..80.0) { "体脂率需在 1–80% 之间" }
            v
        }.getOrElse {
            localState.value = localState.value.copy(message = it.message)
            return
        }

        val chest = parseOptionalField(chestInput, "胸围") { v ->
            require(v in 1.0..300.0) { "胸围超出合理范围（1–300 cm）" }
            v
        }.getOrElse {
            localState.value = localState.value.copy(message = it.message)
            return
        }

        val waist = parseOptionalField(waistInput, "腰围") { v ->
            require(v in 1.0..300.0) { "腰围超出合理范围（1–300 cm）" }
            v
        }.getOrElse {
            localState.value = localState.value.copy(message = it.message)
            return
        }

        val hip = parseOptionalField(hipInput, "臀围") { v ->
            require(v in 1.0..300.0) { "臀围超出合理范围（1–300 cm）" }
            v
        }.getOrElse {
            localState.value = localState.value.copy(message = it.message)
            return
        }

        val arm = parseOptionalField(armInput, "臂围") { v ->
            require(v in 1.0..300.0) { "臂围超出合理范围（1–300 cm）" }
            v
        }.getOrElse {
            localState.value = localState.value.copy(message = it.message)
            return
        }

        val thigh = parseOptionalField(thighInput, "腿围") { v ->
            require(v in 1.0..300.0) { "腿围超出合理范围（1–300 cm）" }
            v
        }.getOrElse {
            localState.value = localState.value.copy(message = it.message)
            return
        }

        if (listOf(weightKg, targetKg, bodyFat, chest, waist, hip, arm, thigh).all { it == null }) {
            localState.value = localState.value.copy(message = "请至少填写一项身体数据")
            return
        }

        val timeOfDay = if (date == LocalDate.now(zoneId)) {
            Instant.ofEpochMilli(nowEpochMs).atZone(zoneId).toLocalTime()
        } else {
            LocalTime.of(8, 0)
        }
        val recordedAt = date.atTime(timeOfDay).atZone(zoneId).toInstant().toEpochMilli()

        val entity = BodyMetricEntity(
            id = existingId ?: 0L,
            uuid = existingUuid?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(),
            recordedAtEpochMs = recordedAt,
            weightKg = weightKg,
            targetWeightKg = targetKg,
            bodyFatPct = bodyFat,
            chestCm = chest,
            waistCm = waist,
            hipCm = hip,
            armCm = arm,
            thighCm = thigh,
            note = note.trim(),
            updatedAtEpochMs = nowEpochMs,
        )

        viewModelScope.launch {
            bodyMetricDao.upsert(entity)
            localState.value = localState.value.copy(
                message = if (existingId != null && existingId > 0L) "已更新身体数据" else "已记录身体数据",
            )
        }
    }

    fun deleteEntry(id: Long) {
        viewModelScope.launch {
            bodyMetricDao.deleteById(id)
            localState.value = localState.value.copy(message = "已删除该条记录")
        }
    }

    fun exportCsvToUri(uri: Uri) {
        val unit = localState.value.unit
        viewModelScope.launch {
            localState.value = localState.value.copy(isBusy = true, message = null)
            val result = runCatching {
                val entries = bodyMetricDao.getAllAscending()
                val csv = BodyMetricCsvCodec.exportCsv(entries, unit = unit)
                withContext(Dispatchers.IO) {
                    appContext.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(csv.toByteArray(Charsets.UTF_8))
                    } ?: error("无法写入目标文件")
                }
            }
            localState.value = localState.value.copy(
                isBusy = false,
                message = result.fold(
                    onSuccess = { "身体数据 CSV 已导出（单位：${unit.label}，UTF-8 BOM）" },
                    onFailure = { "CSV 导出失败：${it.message}" },
                ),
            )
        }
    }

    fun readCsvForPreview(uri: Uri) {
        viewModelScope.launch {
            localState.value = localState.value.copy(isBusy = true, message = null)
            val result = runCatching {
                val raw = withContext(Dispatchers.IO) {
                    appContext.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                        it.readText()
                    } ?: error("无法读取所选文件")
                }
                BodyMetricCsvCodec.parseAndValidate(raw, defaultUnit = localState.value.unit)
            }
            localState.value = result.fold(
                onSuccess = { preview ->
                    localState.value.copy(isBusy = false, pendingImportPreview = preview)
                },
                onFailure = { err ->
                    localState.value.copy(isBusy = false, message = "CSV 读取失败：${err.message}")
                },
            )
        }
    }

    fun previewCsvRaw(rawCsv: String, zoneId: ZoneId = ZoneId.systemDefault()) {
        val preview = BodyMetricCsvCodec.parseAndValidate(
            rawCsv = rawCsv,
            defaultUnit = localState.value.unit,
            zoneId = zoneId,
        )
        localState.value = localState.value.copy(pendingImportPreview = preview)
    }

    fun confirmCsvImport() {
        val preview = localState.value.pendingImportPreview ?: return
        if (preview.validRows.isEmpty()) {
            localState.value = localState.value.copy(
                pendingImportPreview = null,
                message = "没有可导入的有效记录",
            )
            return
        }
        viewModelScope.launch {
            localState.value = localState.value.copy(isBusy = true, pendingImportPreview = null)
            val result = runCatching {
                bodyMetricDao.importInTransaction(preview.validRows)
            }
            localState.value = localState.value.copy(
                isBusy = false,
                message = result.fold(
                    onSuccess = { count ->
                        val skipped = preview.errorRows.size
                        if (skipped > 0) {
                            "已导入 $count 条身体数据（已跳过 $skipped 条异常行）"
                        } else {
                            "已成功导入 $count 条身体数据"
                        }
                    },
                    onFailure = { "导入已回滚：${it.message}" },
                ),
            )
        }
    }

    private fun parseOptionalField(
        raw: String,
        label: String,
        validateAndConvert: (Double) -> Double,
    ): Result<Double?> = runCatching {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return@runCatching null
        val value = trimmed.toDoubleOrNull() ?: error("${label}不是有效数字")
        require(value.isFinite() && value > 0.0) { "${label}必须大于 0" }
        validateAndConvert(value)
    }
}
