package com.fitness.core.network.payment

import android.app.Activity
import android.app.Application
import android.content.Context
import com.alipay.sdk.app.PayTask
import dagger.hilt.android.qualifiers.ApplicationContext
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

    /** 单测注入执行器以验证传入的 Activity；生产默认走真实 PayTask.payV2。 */
    internal var payExecutorForTest: ((Activity, String) -> Map<String, String>)? = null

    override fun payV2(orderString: String): Map<String, String> {
        val app = context.applicationContext as Application
        ForegroundActivityTracker.register(app)
        val activity = ForegroundActivityTracker.currentActivity()
            ?: throw IllegalStateException("当前页面状态不可用，请返回后重新发起支付宝支付")
        val executor = payExecutorForTest
        return if (executor != null) {
            executor(activity, orderString)
        } else {
            PayTask(activity).payV2(orderString, true) ?: emptyMap()
        }
    }
}
