package com.fitness.engine.rust

import com.fitness.core.engine.AdaptiveEngine
import com.fitness.core.engine.AdaptiveEngineDefaults
import com.fitness.core.engine.AdaptiveEngineProvider
import com.fitness.core.engine.AdaptiveGoal
import com.fitness.core.engine.AdaptivePlan
import com.fitness.core.engine.AdaptivePlanRequest
import com.fitness.core.engine.EngineException
import com.fitness.core.engine.ExerciseSummary
import com.fitness.core.engine.ExperienceLevel
import com.fitness.core.engine.KotlinAdaptiveEngine
import com.fitness.core.engine.WeekCompletionSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RustAdaptiveEngineFfiTest {
    private val rustEngine: AdaptiveEngine = RustAdaptiveEngine()
    private val kotlinEngine: AdaptiveEngine = KotlinAdaptiveEngine()

    private fun exercises(): List<ExerciseSummary> {
        val parts = listOf("胸", "背", "肩", "腿臀", "手臂", "核心")
        val eqs = listOf("徒手", "哑铃", "器械")
        val list = mutableListOf<ExerciseSummary>()
        var id = 1
        for (p in parts) {
            for (e in eqs) {
                for (n in 0 until 3) {
                    list.add(ExerciseSummary(id, "${e}${p}动作$n", p, e, (n % 3) + 1, 3, 10 + n, 60))
                    id++
                }
            }
        }
        return list
    }

    private fun req(days: Int = 4, eq: List<String> = listOf("徒手", "哑铃")) = AdaptivePlanRequest(
        goal = AdaptiveGoal.MUSCLE_GAIN,
        experienceLevel = ExperienceLevel.BEGINNER,
        availableEquipment = eq,
        daysPerWeek = days,
        sessionMinutes = 60,
        exercises = exercises(),
        weeks = 4,
    )

    @Test
    fun `Rust FFI 真调用满足确定性天数器械与调整契约`() {
        for (days in 1..7) {
            val r = req(days)
            val a = rustEngine.generatePlan(r, 123L)
            val b = rustEngine.generatePlan(r, 123L)
            assertEquals("同 seed 两次 Rust FFI 输出必须完全一致", a, b)
            assertEquals(4, a.weeks)
            assertEquals(days, a.daysPerWeek)
            assertEquals(4, a.weekPlans.size)
            for (w in a.weekPlans) {
                assertEquals(days, w.days.size)
                for (d in w.days) {
                    assertTrue(d.exercises.isNotEmpty())
                    for (pe in d.exercises) {
                        assertTrue("器械 ${pe.equipment} 必须在可用列表内", pe.equipment in r.availableEquipment)
                        assertTrue(pe.sets in 2..20)
                    }
                }
            }
        }

        val r = req(4)
        val current = rustEngine.generatePlan(r, 9L)
        val up = rustEngine.adjustNextWeek(r, WeekCompletionSummary(1, 1.0, 6.5), current, 9L)
        assertEquals(2, up.weekPlans.first().weekIndex)
        assertTrue(up.weekPlans.first().weeklyTotalSets >= current.weekPlans.first().weeklyTotalSets || up.weekPlans.first().intensityMultiplier > current.weekPlans.first().intensityMultiplier)
        assertTrue(!up.adjustmentReason.isNullOrBlank())

        val down = rustEngine.adjustNextWeek(r, WeekCompletionSummary(1, 0.4, 7.0), current, 9L)
        assertTrue(down.weekPlans.first().weeklyTotalSets <= current.weekPlans.first().weeklyTotalSets)
        assertTrue(down.weekPlans.first().intensityMultiplier < current.weekPlans.first().intensityMultiplier)
        assertEquals(up.weekPlans.first().days.size, req(4).daysPerWeek)

        assertThrows(EngineException::class.java) { rustEngine.generatePlan(req(0), 1L) }
        assertThrows(EngineException::class.java) { rustEngine.generatePlan(req(8), 1L) }
        assertThrows(EngineException::class.java) { rustEngine.generatePlan(r.copy(sessionMinutes = 0), 1L) }
        assertThrows(EngineException::class.java) {
            rustEngine.generatePlan(r.copy(availableEquipment = listOf("杠铃"), exercises = r.exercises.filter { it.equipment == "徒手" }), 1L)
        }
    }

    @Test
    fun `同 seed 与输入下 Kotlin 与 Rust 计划结构约束一致`() {
        val r = req(4, listOf("徒手", "哑铃", "器械"))
        val k: AdaptivePlan = kotlinEngine.generatePlan(r, 777L)
        val rs: AdaptivePlan = rustEngine.generatePlan(r, 777L)
        assertEquals(k.daysPerWeek, rs.daysPerWeek)
        assertEquals(k.weeks, rs.weeks)
        for (i in k.weekPlans.indices) {
            assertEquals(k.weekPlans[i].days.size, rs.weekPlans[i].days.size)
            assertEquals(k.weekPlans[i].weeklyTotalSets, rs.weekPlans[i].weeklyTotalSets)
            assertEquals(
                k.weekPlans[i].days.map { it.exercises.map { e -> e.exerciseId } },
                rs.weekPlans[i].days.map { it.exercises.map { e -> e.exerciseId } },
            )
        }
        assertEquals(AdaptiveEngineDefaults.USE_RUST_ENGINE, AdaptiveEngineProvider().useRustEngine)
    }

    @Test
    fun `微基准_预热50后3轮x200交替统计均值与P95并验证小于50ms`() {
        val r = req(4, listOf("徒手", "哑铃", "器械"))
        val seed = 2026L
        val initial = kotlinEngine.generatePlan(r, seed)
        val feedback = WeekCompletionSummary(weekIndex = 1, completionRate = 0.92, averageRpe = 7.0)

        fun runGenerate(engine: com.fitness.core.engine.AdaptiveEngine): AdaptivePlan = engine.generatePlan(r, seed)

        fun runCombined(engine: com.fitness.core.engine.AdaptiveEngine) {
            val p = engine.generatePlan(r, seed)
            engine.adjustNextWeek(r, feedback, p, seed)
        }

        // 预热 50 次
        repeat(50) {
            runGenerate(kotlinEngine)
            runGenerate(rustEngine)
            runCombined(kotlinEngine)
            runCombined(rustEngine)
        }

        val kGen = mutableListOf<Double>()
        val rGen = mutableListOf<Double>()
        val kComb = mutableListOf<Double>()
        val rComb = mutableListOf<Double>()

        for (round in 0 until 3) {
            // 交替先后顺序防热节流：第偶轮先 Kotlin，第奇轮先 Rust；逐次交替穿插
            for (i in 0 until 200) {
                if ((round + i) % 2 == 0) {
                    measureInto(kGen) { runGenerate(kotlinEngine) }
                    measureInto(rGen) { runGenerate(rustEngine) }
                    measureInto(kComb) { runCombined(kotlinEngine) }
                    measureInto(rComb) { runCombined(rustEngine) }
                } else {
                    measureInto(rComb) { runCombined(rustEngine) }
                    measureInto(kComb) { runCombined(kotlinEngine) }
                    measureInto(rGen) { runGenerate(rustEngine) }
                    measureInto(kGen) { runGenerate(kotlinEngine) }
                }
            }
        }

        val report = buildString {
            appendLine("{")
            appendLine("  \"env\": \"JVM ${System.getProperty("java.version") ?: "17"} on ${System.getProperty("os.arch") ?: "aarch64"} host dylib via UniFFI JNA\",")
            appendLine("  \"samplesPerEngine\": ${kGen.size},")
            appendLine("  \"kotlinGenerateMs\": ${statsJson(kGen)},")
            appendLine("  \"rustGenerateMs\": ${statsJson(rGen)},")
            appendLine("  \"kotlinGenerateAdjustMs\": ${statsJson(kComb)},")
            appendLine("  \"rustGenerateAdjustMs\": ${statsJson(rComb)}")
            append("}")
        }
        val outFile = File(projectBuildDir(), "reports/engine-benchmark.json")
        outFile.parentFile?.mkdirs()
        outFile.writeText(report)
        println("T07_BENCHMARK_RESULT=$report")

        assertTrue("Rust 单次生成均值须 <50ms，实测 ${mean(rGen)}", mean(rGen) < 50.0)
        assertTrue("Kotlin 单次生成均值须 <50ms，实测 ${mean(kGen)}", mean(kGen) < 50.0)
        assertNotNull(kotlinEngine.adjustNextWeek(r, feedback, initial, seed))
    }

    private fun projectBuildDir(): File {
        var dir = File(System.getProperty("user.dir")).absoluteFile
        repeat(6) {
            if (File(dir, "engine/rust/Cargo.toml").isFile) {
                return File(dir, "engine/rust/build")
            }
            if (File(dir, "Cargo.toml").isFile && dir.name == "rust") {
                return File(dir, "build")
            }
            dir = dir.parentFile ?: return dir
        }
        return File(System.getProperty("java.io.tmpdir"), "t07-benchmark")
    }

    private fun measureInto(list: MutableList<Double>, block: () -> Unit) {
        val t0 = System.nanoTime()
        block()
        val dtMs = (System.nanoTime() - t0) / 1_000_000.0
        list.add(dtMs)
    }

    private fun mean(values: List<Double>): Double = values.average()

    private fun statsJson(values: List<Double>): String {
        val sorted = values.sorted()
        val p50 = percentile(sorted, 0.50)
        val p95 = percentile(sorted, 0.95)
        return "{\"mean\": %.4f, \"p50\": %.4f, \"p95\": %.4f, \"min\": %.4f, \"max\": %.4f}".format(
            mean(values), p50, p95, sorted.first(), sorted.last(),
        )
    }

    private fun percentile(sorted: List<Double>, p: Double): Double {
        val idx = ((sorted.size - 1) * p).toInt()
        return sorted[idx.coerceIn(0, sorted.lastIndex)]
    }
}
