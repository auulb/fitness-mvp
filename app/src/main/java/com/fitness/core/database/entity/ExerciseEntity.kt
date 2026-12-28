package com.fitness.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

private val listJson = Json { ignoreUnknownKeys = true }

/** 动作库标准动作实体（规格 7.2，数据库列名严格对齐规格下划线字段）。 */
@Entity(
    tableName = "exercises",
    indices = [Index(value = ["slug"], unique = true)],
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
) {
    val steps: List<String>
        get() = listJson.decodeFromString(ListSerializer(String.serializer()), stepsJson)

    val mistakes: List<String>
        get() = listJson.decodeFromString(ListSerializer(String.serializer()), mistakesJson)

    val secondaryMuscles: List<String>
        get() = listJson.decodeFromString(ListSerializer(String.serializer()), secondaryMusclesJson)

    val substitutionIds: List<Int>
        get() = listJson.decodeFromString(ListSerializer(Int.serializer()), substitutionIdsJson)
}
