package com.fitness.core.network.payment

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import com.alipay.sdk.app.PayTask
import dagger.hilt.android.qualifiers.ApplicationContext
import java.lang.ref.WeakReference
import javax.inject.Inject
import javax.inject.Singleton

/** 支付宝 SDK 桥：封装 PayTask.payV2 同步调用，便于无 AAR 或单测时替换为 Fake 实现。 */
interface AlipaySdkGateway {
    /** 同步阻塞返回支付宝结果 map（含 resultStatus 等），必须在非主线程调用。 */
    fun payV2(orderString: String): Map<String, String>
}

@Singleton
class DefaultAlipaySdkGateway @Inject constructor(
    @ApplicationContext private val context: Context,
) : AlipaySdkGateway {
    @Volatile
    private var activityRef: WeakReference<Activity>? = null

    @Volatile
    private var callbacksRegistered = false

    /** 懒注册 Activity 追踪（只在首次发起支付宝支付时注册，不在 Application.onCreate 初始化）。 */
    private fun ensureActivityTracker() {
        if (callbacksRegistered) return
        synchronized(this) {
            if (callbacksRegistered) return
            val app = context.applicationContext as Application
            app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
                override fun onActivityResumed(activity: Activity) {
                    activityRef = WeakReference(activity)
                }
                override fun onActivityStarted(activity: Activity) {
                    if (activityRef?.get() == null) activityRef = WeakReference(activity)
                }
                override fun onActivityPaused(activity: Activity) {
                    if (activityRef?.get() === activity) activityRef = null
                }
                override fun onActivityStopped(activity: Activity) {}
                override fun onActivityDestroyed(activity: Activity) {
                    if (activityRef?.get() === activity) activityRef = null
                }
                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            })
            callbacksRegistered = true
        }
    }

    override fun payV2(orderString: String): Map<String, String> {
        ensureActivityTracker()
        val activity = activityRef?.get()
            ?: throw IllegalStateException("当前页面状态不可用，请返回后重新发起支付宝支付")
        val result = PayTask(activity).payV2(orderString, true)
        return result ?: emptyMap()
    }
}
