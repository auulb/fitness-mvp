package com.fitness.feature.home.periodization

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.fitness.core.database.DatabaseHolder
import com.fitness.core.database.FitnessDatabase
import com.fitness.feature.history.HistorySessionType
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PeriodizationRepositoryTest {

    private lateinit var db: FitnessDatabase
    private lateinit var repo: PeriodizationRepository
    private val zone = ZoneId.of("Asia/Shanghai")

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, FitnessDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = PeriodizationRepository(DatabaseHolder(context) { db })
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `创建滚动周期并顺延1天会递增偏移且记录今日休息不破坏槽位`() = runBlocking {
        val today = LocalDate.of(2026, 12, 28)
        val slots = PeriodizationCalculator.defaultRollingSlots(4)
        val created = repo.createSchedule(
            name = "4天推拉腿休",
            scheduleType = ScheduleType.ROLLING,
            slots = slots,
            anchorDate = today,
            activate = true,
        )
        assertEquals(4, created.cycleLengthDays)
        assertEquals(0, created.postponeOffsetDays)
        assertTrue(created.isActive)

        val postponed = repo.postponeTodayByOneDay(created.id, today, zone)
        assertNotNull(postponed)
        assertEquals(1, postponed!!.postponeOffsetDays)
        assertEquals(slots, PeriodizationSlotsCodec.decode(postponed.slotsJson))

        // 今日被记录为 REST 会话
        val restDates = repo.getRestDatesInRange(zone)
        assertTrue(today in restDates)
        val restSessions = db.workoutSessionDao().getAllSessions()
            .filter { it.sessionType == HistorySessionType.REST.name }
        assertEquals(1, restSessions.size)

        // 连续再点一次顺延 -> offset 增至 2，但同日 REST 会话不重复插入
        val postponed2 = repo.postponeTodayByOneDay(created.id, today, zone)
        assertEquals(2, postponed2!!.postponeOffsetDays)
        assertEquals(
            1,
            db.workoutSessionDao().getAllSessions().count { it.sessionType == HistorySessionType.REST.name },
        )

        // 切换启用另一周期后旧周期自动取消 active
        val weekly = repo.createSchedule(
            name = "固定周循环",
            scheduleType = ScheduleType.WEEKLY,
            slots = PeriodizationCalculator.defaultWeeklySlots(),
            anchorDate = today,
            activate = true,
        )
        val all = db.periodizationDao().getAllSchedules()
        assertTrue(all.first { it.id == weekly.id }.isActive)
        assertFalse(all.first { it.id == created.id }.isActive)
    }
}
