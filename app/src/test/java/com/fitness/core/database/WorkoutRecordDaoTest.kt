package com.fitness.core.database

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.fitness.core.database.entity.WorkoutRecordEntity
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WorkoutRecordDaoTest {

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

    @Test
    fun `插入跟练记录后可按 clientUuid 查询且统计条数正确`() = runTest {
        val dao = db.workoutRecordDao()
        dao.insert(
            WorkoutRecordEntity(
                clientUuid = "uuid-1",
                planSlug = "beginner-fat-loss",
                durationSeconds = 1200,
                completedSets = 16,
                volumeKg = 3200.0,
                finishedAtEpochMs = 1_700_000_000_000L,
            ),
        )
        dao.insert(
            WorkoutRecordEntity(
                clientUuid = "uuid-2",
                planSlug = "bodyweight-muscle",
                durationSeconds = 1800,
                completedSets = 20,
                volumeKg = 4500.0,
                finishedAtEpochMs = 1_700_000_100_000L,
            ),
        )

        assertEquals(2, dao.count())
        val found = dao.findByClientUuid("uuid-1")
        assertNotNull(found)
        assertEquals(1200, found!!.durationSeconds)
        assertEquals(16, found.completedSets)
        assertEquals("uuid-2", dao.getAll().first().clientUuid)
    }

    @Test
    fun `相同 clientUuid 重复写入不重复建行（去重）`() = runTest {
        val dao = db.workoutRecordDao()
        val record = WorkoutRecordEntity(
            clientUuid = "uuid-dup",
            planSlug = "office-stretch",
            durationSeconds = 600,
            completedSets = 8,
            volumeKg = 0.0,
            finishedAtEpochMs = 1_700_000_000_000L,
        )
        dao.insert(record)
        dao.insert(record.copy(durationSeconds = 660))

        assertEquals(1, dao.count())
        assertEquals(660, dao.findByClientUuid("uuid-dup")?.durationSeconds)
    }
}
