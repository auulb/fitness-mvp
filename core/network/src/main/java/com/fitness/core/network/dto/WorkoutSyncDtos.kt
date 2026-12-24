package com.fitness.core.network.dto

import kotlinx.serialization.Serializable

@Serializable
data class WorkoutRecordUploadDto(
    val clientUuid: String,
    val planSlug: String = "",
    val durationSeconds: Int = 0,
    val completedSets: Int = 0,
    val volumeKg: Double = 0.0,
    val bodyParts: String = "",
    val finishedAtEpochMs: Long,
)

@Serializable
data class WorkoutSyncRequestDto(
    val records: List<WorkoutRecordUploadDto>,
)

@Serializable
data class SyncedWorkoutRecordDto(
    val clientUuid: String,
    val planSlug: String = "",
    val durationSeconds: Int = 0,
    val completedSets: Int = 0,
    val volumeKg: Double = 0.0,
    val bodyParts: String = "",
    val finishedAtEpochMs: Long = 0L,
    val createdAt: String? = null,
)

@Serializable
data class WorkoutSyncResponseDto(
    val records: List<SyncedWorkoutRecordDto> = emptyList(),
)
