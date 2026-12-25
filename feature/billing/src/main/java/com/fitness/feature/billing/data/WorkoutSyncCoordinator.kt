package com.fitness.feature.billing.data

import com.fitness.core.database.dao.WorkoutRecordDao
import com.fitness.core.database.entity.WorkoutRecordEntity
import com.fitness.core.network.api.WorkoutSyncApi
import com.fitness.core.network.dto.WorkoutRecordUploadDto
import com.fitness.core.network.dto.WorkoutSyncRequestDto
import java.io.IOException
import javax.inject.Inject

data class SyncResult(
    val success: Boolean,
    val uploadedCount: Int = 0,
    val remainingUnsynced: Int = 0,
    val errorMessage: String? = null,
)

/** 云同步协调器抽象（供 ViewModel 依赖与测试 Fake 替换）。 */
interface WorkoutSyncer {
    suspend fun syncUnsyncedRecords(): SyncResult
    suspend fun getUnsyncedCount(): Int
}

fun WorkoutRecordEntity.toUploadDto(): WorkoutRecordUploadDto = WorkoutRecordUploadDto(
    clientUuid = clientUuid,
    planSlug = planSlug,
    durationSeconds = durationSeconds,
    completedSets = completedSets,
    volumeKg = volumeKg,
    bodyParts = bodyParts,
    finishedAtEpochMs = finishedAtEpochMs,
)

/**
 * 本地未同步（isSynced=0）打卡记录上传合并协调器：
 * 服务端按 (user_id, client_uuid) 幂等合并并返回服务端全量记录；仅服务端确认存在的 clientUuid 才在本地标记已同步。
 */
class WorkoutSyncCoordinator @Inject constructor(
    private val workoutRecordDao: WorkoutRecordDao,
    private val workoutSyncApi: WorkoutSyncApi,
) : WorkoutSyncer {

    override suspend fun getUnsyncedCount(): Int = workoutRecordDao.countUnsynced()

    override suspend fun syncUnsyncedRecords(): SyncResult {
        val pending = workoutRecordDao.getUnsynced()

        return try {
            // 即使本地无待上传记录也请求服务端（传空 records 列表），拉取其他设备/重装前的云端打卡记录合并
            val response = workoutSyncApi.syncWorkoutRecords(
                WorkoutSyncRequestDto(records = pending.map { it.toUploadDto() }),
            )
            // 双向合并：本地不存在的 clientUuid 直接以已同步状态落库；已存在的本地行保留不动（不覆盖本地未上传修改）
            val remoteNewRows = response.records.map { remote ->
                WorkoutRecordEntity(
                    clientUuid = remote.clientUuid,
                    planSlug = remote.planSlug,
                    durationSeconds = remote.durationSeconds,
                    completedSets = remote.completedSets,
                    volumeKg = remote.volumeKg,
                    finishedAtEpochMs = remote.finishedAtEpochMs,
                    uploadedToCloud = true,
                    bodyParts = remote.bodyParts,
                    isSynced = true,
                )
            }
            if (remoteNewRows.isNotEmpty()) {
                workoutRecordDao.insertAllIgnore(remoteNewRows)
            }
            val serverUuids = response.records.mapTo(HashSet()) { it.clientUuid }
            val confirmedLocalUuids = pending
                .map { it.clientUuid }
                .filter { it in serverUuids }
            if (confirmedLocalUuids.isNotEmpty()) {
                workoutRecordDao.markSyncedByClientUuids(confirmedLocalUuids)
            }
            val remaining = workoutRecordDao.countUnsynced()
            SyncResult(
                success = remaining == 0,
                uploadedCount = confirmedLocalUuids.size,
                remainingUnsynced = remaining,
                errorMessage = if (remaining == 0) null else "部分记录未确认同步，可稍后重试",
            )
        } catch (e: IOException) {
            SyncResult(
                success = false,
                remainingUnsynced = pending.size,
                errorMessage = "网络异常，云端同步失败；本地记录已保留，可稍后重试",
            )
        } catch (e: Exception) {
            SyncResult(
                success = false,
                remainingUnsynced = pending.size,
                errorMessage = e.message?.let { "同步失败：$it" } ?: "云端同步失败，请稍后重试",
            )
        }
    }
}
