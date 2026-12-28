package com.fitness.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

private val listJson = Json { ignoreUnknownKeys = true }

/** 动作库标准与自定义动作实体（v0.04 扩展：uuid、8 种计量类型、置顶/备注/默认单位/杆重）。 */
@Entity(
    tableName = "exercises",
    indices = [
        Index(value = ["slug"], unique = true),
        Index(value = ["uuid"], unique = true),
    ],
)
data class ExerciseEntity(
    @PrimaryKey val id: Int,
    val slug: String,
    @ColumnInfo(name = "name_zh") val nameZh: String,
    @ColumnInfo(name = "body_part") val bodyPart: String,
    @ColumnInfo(name = "equipment") val equipment: String,
    val difficulty: Int,
    @ColumnInfo(name = "is_free") val isFree: Boolean,
    @ColumnInfo(name = "default_sets") val defaultSets: Int,
    @ColumnInfo(name = "default_reps") val defaultReps: Int,
    @ColumnInfo(name = "rest_seconds") val restSeconds: Int,
    @ColumnInfo(name = "steps_json") val stepsJson: String,
    @ColumnInfo(name = "mistakes_json") val mistakesJson: String,
    @ColumnInfo(name = "breathing_tip") val breathingTip: String,
    @ColumnInfo(name = "lottie_asset") val lottieAsset: String,
    @ColumnInfo(name = "thumbnail_asset") val thumbnailAsset: String,
    @ColumnInfo(name = "substitution_ids_json") val substitutionIdsJson: String,
    @ColumnInfo(name = "secondary_muscles_json") val secondaryMusclesJson: String = "[]",
    @ColumnInfo(name = "uuid", defaultValue = "''") val uuid: String = "builtin-ex-$id",
    @ColumnInfo(name = "measurement_type", defaultValue = "'STRENGTH'") val measurementType: String = MeasurementType.STRENGTH.name,
    @ColumnInfo(name = "is_custom", defaultValue = "0") val isCustom: Boolean = false,
    @ColumnInfo(name = "is_pinned", defaultValue = "0") val isPinned: Boolean = false,
    @ColumnInfo(name = "default_unit", defaultValue = "'KG'") val defaultUnit: String = WeightUnit.KG.name,
    @ColumnInfo(name = "barbell_weight_kg", defaultValue = "20.0") val barbellWeightKg: Double = 20.0,
    @ColumnInfo(name = "pinned_note", defaultValue = "''") val pinnedNote: String = "",
    @ColumnInfo(name = "updated_at", defaultValue = "0") val updatedAtEpochMs: Long = 0L,
    @ColumnInfo(name = "is_archived", defaultValue = "0") val isArchived: Boolean = false,
    @ColumnInfo(name = "injury_tags", defaultValue = "''") val injuryTags: String = "",
    @ColumnInfo(name = "alternative_exercise_uuids", defaultValue = "''") val alternativeExerciseUuids: String = "",
) {
    val steps: List<String>
        get() = listJson.decodeFromString(ListSerializer(String.serializer()), stepsJson)

    val mistakes: List<String>
        get() = listJson.decodeFromString(ListSerializer(String.serializer()), mistakesJson)

    val secondaryMuscles: List<String>
        get() = listJson.decodeFromString(ListSerializer(String.serializer()), secondaryMusclesJson)

    val substitutionIds: List<Int>
        get() = listJson.decodeFromString(ListSerializer(Int.serializer()), substitutionIdsJson)

    val measurementTypeEnum: MeasurementType
        get() = MeasurementType.fromNameOrDefault(measurementType)
}
