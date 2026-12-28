package com.fitness.core.database.entity

import androidx.room.Entity
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

private val draftJson = Json { ignoreUnknownKeys = true }

/** 会话草稿编解码：每个元素依次对应当前计划日的每个动作。 */
object SessionDraftCodec {
    fun encodeCheckedSets(value: List<List<Int>>): String =
        draftJson.encodeToString(ListSerializer(ListSerializer(Int.serializer())), value)

    fun decodeCheckedSets(json: String): List<List<Int>> =
        draftJson.decodeFromString(ListSerializer(ListSerializer(Int.serializer())), json)

    fun encodeWeightsKg(value: List<Double>): String =
        draftJson.encodeToString(ListSerializer(Double.serializer()), value)

    fun decodeWeightsKg(json: String): List<Double> =
        draftJson.decodeFromString(ListSerializer(Double.serializer()), json)
}

/** 跟练中途「保存进度稍后继续」落库的未完成会话草稿（单条活跃草稿）。 */
@Entity(tableName = "session_drafts")
data class SessionDraftEntity(
    @androidx.room.PrimaryKey val draftKey: String = ACTIVE_KEY,
    val planId: Int,
    val dayIndex: Int,
    val currentExerciseIndex: Int,
    val checkedSetsJson: String,
    val weightsKgJson: String,
    val durationSecondsSoFar: Int,
    val updatedAtEpochMs: Long,
) {
    val checkedSets: List<List<Int>> get() = SessionDraftCodec.decodeCheckedSets(checkedSetsJson)
    val weightsKg: List<Double> get() = SessionDraftCodec.decodeWeightsKg(weightsKgJson)

    companion object {
        const val ACTIVE_KEY: String = "active"
    }
}
