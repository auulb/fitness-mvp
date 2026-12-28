package com.fitness.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.fitness.core.database.seed.ExerciseSeedCallback
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExerciseDaoTest {

    private lateinit var context: Context
    private lateinit var db: FitnessDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, FitnessDatabase::class.java)
            .addCallback(ExerciseSeedCallback(context))
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `预置导入后总数80且Free为40且肌群分布符合规格`() = runTest {
        val dao = db.exerciseDao()
        assertEquals(80, dao.count())
        assertEquals(40, dao.countFree())

        val all = dao.getAll()
        val byPart = all.groupingBy { it.bodyPart }.eachCount()
        assertEquals(
            mapOf("胸" to 12, "背" to 14, "肩" to 10, "腿臀" to 18, "手臂" to 10, "核心" to 16),
            byPart,
        )
        assertEquals(40, all.filter { it.isFree }.size)
        assertEquals(35, all.count { it.equipment == "徒手" })
        assertEquals(20, all.count { it.equipment == "哑铃" })
        assertEquals(25, all.count { it.equipment == "器械" })
    }

    @Test
    fun `按搜索词肌群与器械组合过滤结果准确`() = runTest {
        val dao = db.exerciseDao()

        val chestDumbbellPress = dao.search("卧推", "胸", "哑铃").map { it.nameZh }
        assertEquals(setOf("哑铃平板卧推", "哑铃上斜卧推", "地板哑铃卧推"), chestDumbbellPress.toSet())
        assertEquals(3, chestDumbbellPress.size)

        val legBodyweightSquat = dao.search("深蹲", "腿臀", "徒手").map { it.nameZh }
        assertEquals(setOf("徒手深蹲", "徒手相扑深蹲"), legBodyweightSquat.toSet())

        assertEquals(12, dao.search(null, "胸", null).size)
        assertEquals(25, dao.search("", null, "器械").size)
        assertEquals(80, dao.search(null, null, null).size)
        assertEquals(0, dao.search("卧推", "背", "哑铃").size)
    }

    @Test
    fun `每个动作替代ID存在且同肌群且不包含自身`() = runTest {
        val dao = db.exerciseDao()
        val all = dao.getAll()
        val byId = all.associateBy { it.id }

        for (item in all) {
            val subs = item.substitutionIds
            assertTrue("${item.slug} 替代数量应为1-3", subs.size in 1..3)
            assertTrue("${item.slug} 替代不能包含自身", item.id !in subs)
            for (subId in subs) {
                val sub = byId[subId]
                assertNotNull("${item.slug} 替代ID $subId 必须存在", sub)
                assertEquals(item.bodyPart, sub!!.bodyPart)
            }
            assertEquals(item.id, dao.findById(item.id)?.id)
        }
    }

    @Test
    fun `动作库组合查询预热50次后平均耗时小于16ms`() = runTest {
        val dao = db.exerciseDao()
        repeat(50) { i ->
            dao.search("深蹲", if (i % 2 == 0) null else "腿臀", null)
        }

        val iterations = 100
        val startNs = System.nanoTime()
        repeat(iterations) { i ->
            dao.search(
                query = if (i % 3 == 0) "卧推" else null,
                bodyPart = if (i % 2 == 0) "胸" else null,
                equipment = if (i % 4 == 0) "哑铃" else null,
            )
        }
        val avgMs = (System.nanoTime() - startNs) / 1_000_000.0 / iterations
        println("ExerciseDao 组合查询平均耗时（预热50次后测100次均值）: ${"%.3f".format(avgMs)} ms")
        assertTrue("平均查询耗时 ${avgMs}ms 应小于 16ms", avgMs < 16.0)
    }
}
