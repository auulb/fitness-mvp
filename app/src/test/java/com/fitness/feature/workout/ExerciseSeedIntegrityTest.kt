package com.fitness.feature.workout

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.airbnb.lottie.LottieCompositionFactory
import com.fitness.core.database.FitnessDatabase
import com.fitness.core.database.seed.ExerciseSeedCallback
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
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
class ExerciseSeedIntegrityTest {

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
    fun `80个动作要领常见错误数量合规且Lottie与首帧缩略图均存在且合法`() = runTest {
        val all = db.exerciseDao().getAll()
        assertEquals(80, all.size)

        for (item in all) {
            assertTrue("${item.slug} steps 应为 3-5 条", item.steps.size in 3..5)
            assertTrue("${item.slug} steps 不应含空文案", item.steps.all { it.isNotBlank() })
            assertTrue("${item.slug} mistakes 应为 2-3 条", item.mistakes.size in 2..3)
            assertTrue("${item.slug} breathingTip 非空", item.breathingTip.isNotBlank())
            assertTrue("${item.slug} 难度应在1-3", item.difficulty in 1..3)
            assertTrue(item.defaultSets > 0 && item.defaultReps > 0 && item.restSeconds > 0)

            val lottieText = context.assets.open(item.lottieAsset).bufferedReader().use { it.readText() }
            val obj = JSONObject(lottieText)
            assertTrue(obj.has("v") && obj.has("fr") && obj.has("layers"))
            assertTrue(obj.getJSONArray("layers").length() > 0)
            assertTrue(obj.getDouble("op") > obj.getDouble("ip"))

            val lottieResult = LottieCompositionFactory.fromAssetSync(context, item.lottieAsset)
            assertNotNull("${item.slug} Lottie 解析失败: ${lottieResult.exception}", lottieResult.value)

            val thumbBytes = context.assets.open(item.thumbnailAsset).use { it.readBytes() }
            assertTrue("${item.slug} 必须是合法 WebP 容器", thumbBytes.size > 100)
            assertEquals("RIFF", String(thumbBytes, 0, 4, Charsets.US_ASCII))
            assertEquals("WEBP", String(thumbBytes, 8, 4, Charsets.US_ASCII))
            assertEquals("VP8 ", String(thumbBytes, 12, 4, Charsets.US_ASCII))
            val width = (thumbBytes[26].toInt() and 0xFF) or ((thumbBytes[27].toInt() and 0xFF) shl 8)
            assertEquals(240, width and 0x3FFF)
        }
    }
}
