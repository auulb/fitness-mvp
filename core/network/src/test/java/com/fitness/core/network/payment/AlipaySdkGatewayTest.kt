package com.fitness.core.network.payment

import android.app.Activity
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AlipaySdkGatewayTest {

    @Test
    fun `Activity resumed 后首次 payV2 即拿到当前前台 Activity`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        ForegroundActivityTracker.register(app)
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        assertEquals(activity, ForegroundActivityTracker.currentActivity())

        val gateway = DefaultAlipaySdkGateway(app)
        var capturedActivity: Activity? = null
        gateway.payExecutorForTest = { act, orderStr ->
            capturedActivity = act
            mapOf("resultStatus" to "9000", "echo" to orderStr)
        }
        val result = gateway.payV2("order=test")
        assertEquals("9000", result["resultStatus"])
        assertEquals(activity, capturedActivity)
        controller.pause()
        assertNull(ForegroundActivityTracker.currentActivity())
        controller.destroy()
    }

    @Test
    fun `无前台 Activity 时给出明确异常不静默崩溃`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        ForegroundActivityTracker.register(app)
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        controller.pause().stop().destroy()
        assertNull(ForegroundActivityTracker.currentActivity())

        val gateway = DefaultAlipaySdkGateway(app)
        val err = runCatching { gateway.payV2("order=test") }.exceptionOrNull()
        assertTrue(err is IllegalStateException)
        assertNotNull(err?.message)
    }
}
