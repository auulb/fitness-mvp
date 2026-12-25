package com.fitness.feature.billing.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.fitness.core.database.FitnessDatabase
import com.fitness.core.database.entity.WorkoutRecordEntity
import com.fitness.core.network.api.WorkoutSyncApi
import com.fitness.core.network.dto.SyncedWorkoutRecordDto
import com.fitness.core.network.dto.WorkoutSyncRequestDto
import com.fitness.core.network.dto.WorkoutSyncResponseDto
import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WorkoutSyncCoordinatorTest {

    private lateinit var db: FitnessDatabase

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            FitnessDatabase::class.java,
        ).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    /** 模拟服务端按 (user_id, client_uuid) 唯一约束幂等合并（ON CONFLICT DO NOTHING）并返回全量记录。 */
    private class FakeServerSyncApi : WorkoutSyncApi {
        val serverRecords = linkedMapOf<String, WorkoutRecordEntity>()
        var failNext: Boolean = false
        val receivedUuids = mutableListOf<String>()

        override suspend fun syncWorkoutRecords(body: WorkoutSyncRequestDto): WorkoutSyncResponseDto {
            if (failNext) throw IOException("offline")
            body.records.forEach { dto ->
                receivedUuids.add(dto.clientUuid)
                if (!serverRecords.containsKey(dto.clientUuid)) {
                    serverRecords[dto.clientUuid] = WorkoutRecordEntity(
                        clientUuid = dto.clientUuid,
                        planSlug = dto.planSlug,
                        durationSeconds = dto.durationSeconds,
                        completedSets = dto.completedSets,
                        volumeKg = dto.volumeKg,
                        finishedAtEpochMs = dto.finishedAtEpochMs,
                        bodyParts = dto.bodyParts,
                        isSynced = true,
                        uploadedToCloud = true,
                    )
                }
            }
            return WorkoutSyncResponseDto(
                records = serverRecords.values.map {
                    SyncedWorkoutRecordDto(
                        clientUuid = it.clientUuid,
                        planSlug = it.planSlug,
                        durationSeconds = it.durationSeconds,
                        completedSets = it.completedSets,
                        volumeKg = it.volumeKg,
                        bodyParts = it.bodyParts,
                        finishedAtEpochMs = it.finishedAtEpochMs,
                    )
                },
            )
        }
    }

    private fun record(uuid: String) = WorkoutRecordEntity(
        clientUuid = uuid,
        planSlug = "plan-a",
        durationSeconds = 600,
        completedSets = 10,
        volumeKg = 1000.0,
        finishedAtEpochMs = 1_700_000_000_000L,
        isSynced = false,
        uploadedToCloud = false,
    )

    @Test
    fun `3 条未同步本地记录其中 1 条服务端已存在同 clientUuid 同步后全部标记已同步且服务端不重复插入`() = runTest {
        val dao = db.workoutRecordDao()
        dao.insert(record("u1"))
        dao.insert(record("u2"))
        dao.insert(record("u3"))

        val api = FakeServerSyncApi()
        // 服务端预先已有 u2（其他设备上传或上次已传但本地未标记）
        api.serverRecords["u2"] = record("u2").copy(isSynced = true, uploadedToCloud = true)

        val coordinator = WorkoutSyncCoordinator(dao, api)
        val result = coordinator.syncUnsyncedRecords()

        assertTrue(result.success)
        assertEquals(0, result.remainingUnsynced)
        assertEquals(3, api.receivedUuids.sorted().size)
        assertEquals(3, api.serverRecords.size)

        val local = dao.getAll()
        assertEquals(3, local.size)
        assertTrue(local.all { it.isSynced && it.uploadedToCloud })
        assertTrue(dao.getUnsynced().isEmpty())
    }

    @Test
    fun `本地 0 条待上传时仍拉取服务端其他设备记录入库且不重复插入`() = runTest {
        val dao = db.workoutRecordDao()
        val api = FakeServerSyncApi()
        api.serverRecords["remote-a"] = record("remote-a").copy(isSynced = true, uploadedToCloud = true)
        api.serverRecords["remote-b"] = record("remote-b").copy(isSynced = true, uploadedToCloud = true)
        val coordinator = WorkoutSyncCoordinator(dao, api)

        val first = coordinator.syncUnsyncedRecords()
        assertTrue(first.success)
        assertEquals(0, first.uploadedCount)
        assertEquals(2, dao.getAll().size)
        assertTrue(dao.getAll().all { it.isSynced && it.uploadedToCloud })

        // 再次同步（本地仍无 pending）不会重复插入已有 clientUuid
        val second = coordinator.syncUnsyncedRecords()
        assertTrue(second.success)
        assertEquals(2, dao.getAll().size)
        assertEquals(setOf("remote-a", "remote-b"), dao.getAll().map { it.clientUuid }.toSet())
    }

    @Test
    fun `网络失败时保留未同步标记且恢复后可重试成功`() = runTest {
        val dao = db.workoutRecordDao()
        dao.insert(record("r1"))
        val api = FakeServerSyncApi().apply { failNext = true }
        val coordinator = WorkoutSyncCoordinator(dao, api)

        val failed = coordinator.syncUnsyncedRecords()
        assertFalse(failed.success)
        assertEquals(1, failed.remainingUnsynced)
        assertEquals(1, dao.getUnsynced().size)

        api.failNext = false
        val retried = coordinator.syncUnsyncedRecords()
        assertTrue(retried.success)
        assertEquals(0, dao.countUnsynced())
        assertTrue(dao.getAll().first().uploadedToCloud)
    }
}
