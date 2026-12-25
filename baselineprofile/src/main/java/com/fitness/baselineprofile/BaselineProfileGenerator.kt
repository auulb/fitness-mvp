package com.fitness.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 生成关键启动与主路径的 Baseline Profile，供 :app release 打包使用。 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val baselineProfileRule = BaselineProfileRule()

    @Test
    fun generate() = baselineProfileRule.collect(
        packageName = "com.fitness.mvp",
    ) {
        startActivityAndWait()
        grantPrivacyConsentIfNeeded()

        listOf("动作", "计划", "我的", "首页").forEach { label ->
            device.findObject(By.text(label))?.click()
            device.waitForIdle()
            grantPrivacyConsentIfNeeded()
        }
    }

    private fun androidx.benchmark.macro.MacrobenchmarkScope.grantPrivacyConsentIfNeeded() {
        device.findObject(By.text("同意并继续"))?.let {
            it.click()
            device.waitForIdle()
        }
    }
}
