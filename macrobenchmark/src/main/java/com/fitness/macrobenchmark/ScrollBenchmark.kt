package com.fitness.macrobenchmark

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiObject2
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 规格 8.3 / 11.3：动作库列表滚动帧率基准（FrameTimingMetric，Partial Profile）。 */
@RunWith(AndroidJUnit4::class)
class ScrollBenchmark {

    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    @Test
    fun exerciseLibraryScroll() = benchmarkRule.measureRepeated(
        packageName = "com.fitness.mvp",
        metrics = listOf(FrameTimingMetric()),
        compilationMode = CompilationMode.Partial(),
        iterations = 5,
        startupMode = StartupMode.COLD,
        setupBlock = {
            pressHome()
            startActivityAndWait()
            grantPrivacyConsentIfNeeded()
            openExerciseLibrary()
        },
    ) {
        val list = findVerticalScrollable() ?: error("未找到动作库垂直滚动列表")
        val rect = list.visibleBounds
        val startX = rect.centerX()
        val topY = (rect.top + rect.height() * 0.8f).toInt()
        val bottomY = (rect.top + rect.height() * 0.2f).toInt()
        // 慢速多步触控滑动（避免一步跳变不产生动画帧），上下各滑动一次
        device.swipe(startX, topY, startX, bottomY, 60)
        device.swipe(startX, bottomY, startX, topY, 60)
        device.waitForIdle()
    }

    private fun androidx.benchmark.macro.MacrobenchmarkScope.grantPrivacyConsentIfNeeded() {
        device.findObject(By.text("同意并继续"))?.let {
            it.click()
            device.waitForIdle()
        }
    }

    private fun androidx.benchmark.macro.MacrobenchmarkScope.openExerciseLibrary() {
        // 底部导航「动作」标签（首页「动作」精确文本不会与「动作库」混淆）
        device.findObject(By.text("动作"))?.click()
        device.waitForIdle()
        device.wait(androidx.test.uiautomator.Until.hasObject(By.scrollable(true)), 10_000)
    }

    private fun androidx.benchmark.macro.MacrobenchmarkScope.findVerticalScrollable(): UiObject2? {
        val candidates = device.findObjects(By.scrollable(true))
        // 过滤掉筛选 Chip 的横向 LazyRow，取高度大于宽度的垂直 LazyColumn
        return candidates.firstOrNull {
            it.visibleBounds.height() > it.visibleBounds.width()
        } ?: candidates.firstOrNull()
    }
}
