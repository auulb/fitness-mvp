package com.fitness.app

import android.app.Application
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class FitnessApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // 纯系统内存级前台 Activity 追踪（非第三方 SDK），供支付宝拉起时获取当前已 resumed Activity
        com.fitness.core.network.payment.ForegroundActivityTracker.register(this)
    }
}
