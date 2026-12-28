package com.fitness.core.database

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.fitness.core.database.entity.WorkoutRecordEntity
import com.fitness.core.database.stats.WorkoutStatsCalculator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WorkoutRecordStatsDaoTest {

    private lateinit var db: FitnessDatabase
    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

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

    private fun ms(dateTime: String): Long =
        LocalDateTime.parse(dateTime).atZone(zone).toInstant().toEpochMilli()

    private fun record(uuid: String, dateTime: String, sets: Int = 10, volume: Double = 1000.0) =
        WorkoutRecordEntity(
            clientUuid = uuid,
            planSlug = "beginner-fat-loss",
            durationSeconds = 1500,
            completedSets = sets,
            volumeKg = volume,
            finishedAtEpochMs = ms(dateTime),
            bodyParts = "腿臀,核心",
        )

    @Test
    fun `保存含部位明细的WorkoutRecord后近7天累计次数周7格圆点与连续天数符合边界`() = runTest {
        val dao = db.workoutRecordDao()
        // 固定时钟：2026-12-24（周四）12:00 Asia/Shanghai；本周一 = 12-21，近7天 = 12-18..12-24
        val nowMs = ms("2026-12-24T12:00:00")
        dao.insert(record("r-mon", "2026-12-21T08:00:00"))
        dao.insert(record("r-tue", "2026-12-22T19:00:00"))
        dao.insert(record("r-wed", "2026-12-23T20:00:00"))
        dao.insert(record("r-sun-prev", "2026-12-20T10:00:00")) // 周日属于上周，不计入本周圆点，但在近7天内
        dao.insert(record("r-outside-7d", "2026-12-17T23:59:00")) // 近7天窗口外

        val all = dao.getAll()
        assertEquals(5, all.size)
        assertEquals("腿臀,核心", all.first().bodyParts)
        assertEquals(5, dao.count())

        val stats = WorkoutStatsCalculator.compute(all, nowMs, zone)
        assertEquals(5, stats.totalCount)
        assertEquals(4, stats.recent7DaysCount)
        assertEquals(4, stats.recent7DaysRecords.size)
        assertEquals(listOf(true, true, true, false, false, false, false), stats.weekDots)
        assertEquals(4, stats.streakDays) // 周一/周二/周三连续 3 天 + 周日(20号)断档？周日20与周一21连续 → 20,21,22,23 连续4天！今天24无记录 → 从昨天23回溯 = 4

        val sinceRecords = dao.getSince(ms("2026-12-18T00:00:00"))
        assertEquals(4, sinceRecords.size)
        assertEquals(4, WorkoutStatsCalculator.compute(sinceRecords, nowMs, zone).recent7DaysCount)
        assertEquals(5, dao.observeAll().first().size)
    }

    @Test
    fun `跨零点固定时钟验证近7天窗口与连续打卡天数按本地自然日推进`() = runTest {
        val dao = db.workoutRecordDao()
        dao.insert(record("d18", "2026-12-18T23:59:00"))
        dao.insert(record("d19", "2026-12-19T00:01:00"))
        dao.insert(record("d23", "2026-12-23T10:00:00"))
        dao.insert(record("d24-night", "2026-12-24T23:58:00"))

        // 12-24 23:59 视角：今天 24 号有记录 → 连击 24 号当天 1 天；近7天窗口含 18 号晚
        val beforeMidnight = WorkoutStatsCalculator.compute(dao.getAll(), ms("2026-12-24T23:59:00"), zone)
        assertEquals(4, beforeMidnight.recent7DaysCount)
        assertEquals(2, beforeMidnight.streakDays)

        // 12-25 00:05 视角：今天 25 号暂无记录但昨天 24 号有 → 连击仍保留为 1；近7天窗口变为 19..25，18 号被挤出
        val afterMidnight = WorkoutStatsCalculator.compute(dao.getAll(), ms("2026-12-25T00:05:00"), zone)
        assertEquals(3, afterMidnight.recent7DaysCount)
        assertEquals(2, afterMidnight.streakDays)
        assertTrue(afterMidnight.recent7DaysRecords.none { it.clientUuid == "d18" })
    }

    @Test
    fun `WorkoutRecord新增isSynced字段默认false且原有字段保留`() = runTest {
        val dao = db.workoutRecordDao()
        val entity = record("sync-1", "2026-12-24T08:00:00")
        dao.insert(entity)
        val loaded = dao.findByClientUuid("sync-1")!!
        assertEquals(false, loaded.isSynced)
        assertEquals(false, loaded.uploadedToCloud)
        assertEquals("腿臀,核心", loaded.bodyParts)
        assertEquals(1500, loaded.durationSeconds)
        assertEquals(10, loaded.completedSets)
        assertEquals(1000.0, loaded.volumeKg, 0.001)
    }

    @Test
    fun `weekDots honors MONDAY vs SUNDAY weekStartDay`() = runTest {
        val dao = db.workoutRecordDao()
        // 2026-12-20 is Sunday; 2026-12-21 is Monday; 2026-12-24 is Thursday
        dao.insert(record("sun", "2026-12-20T09:00:00"))
        dao.insert(record("mon", "2026-12-21T09:00:00"))
        val nowMs = ms("2026-12-24T12:00:00")

        val mondayStart = WorkoutStatsCalculator.compute(dao.getAll(), nowMs, zone, java.time.DayOfWeek.MONDAY)
        assertEquals(listOf(true, false, false, false, false, false, false), mondayStart.weekDots)

        val sundayStart = WorkoutStatsCalculator.compute(dao.getAll(), nowMs, zone, java.time.DayOfWeek.SUNDAY)
        assertEquals(listOf(true, true, false, false, false, false, false), sundayStart.weekDots)
    }
}
