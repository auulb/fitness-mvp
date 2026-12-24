package com.fitness.core.network.api

import com.fitness.core.network.dto.WorkoutSyncRequestDto
import com.fitness.core.network.dto.WorkoutSyncResponseDto
import retrofit2.http.Body
import retrofit2.http.POST

interface WorkoutSyncApi {
    @POST("api/v1/workout-records/sync")
    suspend fun syncWorkoutRecords(@Body body: WorkoutSyncRequestDto): WorkoutSyncResponseDto
}
