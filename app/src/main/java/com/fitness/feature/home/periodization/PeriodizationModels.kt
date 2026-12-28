package com.fitness.feature.home.periodization

import java.time.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

enum class ScheduleType(val displayName: String) {
    WEEKLY("固定周循环"),
    ROLLING("N 天滚动循环"),
    ;

    companion object {
        fun fromNameOrDefault(raw: String?): ScheduleType =
            entries.firstOrNull { it.name == raw } ?: WEEKLY
    }
}

@Serializable
data class ScheduleSlot(
    val slotIndex: Int,
    val label: String,
    val planId: Int? = null,
    val dayIndex: Int? = null,
    val isRestDay: Boolean = false,
    val colorHex: String = "",
)

object PeriodizationSlotsCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encode(slots: List<ScheduleSlot>): String =
        json.encodeToString(ListSerializer(ScheduleSlot.serializer()), slots)

    fun decode(raw: String): List<ScheduleSlot> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            json.decodeFromString(ListSerializer(ScheduleSlot.serializer()), raw)
        }.getOrDefault(emptyList())
    }
}

data class TodayScheduleResolution(
    val date: LocalDate,
    val slotIndex: Int,
    val slot: ScheduleSlot?,
    val cycleLength: Int,
    val postponeOffsetDays: Int,
    val isForcedRestToday: Boolean,
) {
    val isRestDay: Boolean
        get() = isForcedRestToday || (slot?.isRestDay == true)

    val displayLabel: String
        get() = when {
            isForcedRestToday -> "今日休息（已顺延）"
            slot == null -> "未安排"
            slot.isRestDay -> slot.label.ifBlank { "休息日" }
            else -> slot.label.ifBlank { "训练日" }
        }
}
