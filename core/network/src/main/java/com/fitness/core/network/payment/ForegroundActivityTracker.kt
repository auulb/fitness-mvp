package com.fitness.core.network.payment

import android.app.Activity
import android.app.Application
import android.os.Bundle
import java.lang.ref.WeakReference

/**
 * 应用级前台 Activity 追踪（纯 Android 系统 API，内存弱引用，不涉及任何第三方 SDK 初始化）。
 * 在 Application.onCreate 调用 register 后，onActivityResumed 写入、onActivityPaused 清空，
 * 保证支付宝 PayTask.payV2 首次调用就能拿到当前已 resumed 的 Activity。
 */
object ForegroundActivityTracker {
    @Volatile
    private var activityRef: WeakReference<Activity>? = null

    @Volatile
    private var registered: Boolean = false

    fun register(application: Application) {
        if (registered) return
        synchronized(this) {
            if (registered) return
            application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
                override fun onActivityResumed(activity: Activity) {
                    activityRef = WeakReference(activity)
                }

                override fun onActivityPaused(activity: Activity) {
                    if (activityRef?.get() === activity) activityRef = null
                }

                override fun onActivityDestroyed(activity: Activity) {
                    if (activityRef?.get() === activity) activityRef = null
                }

                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
                override fun onActivityStarted(activity: Activity) {}
                override fun onActivityStopped(activity: Activity) {}
                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            })
            registered = true
        }
    }

    fun currentActivity(): Activity? = activityRef?.get()
}
