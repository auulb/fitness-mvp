package com.fitness.feature.workout.timer

import android.os.SystemClock

/** 单调时钟接缝：测试可注入假时钟模拟切后台/锁屏时间流逝，不受系统时区与改时间影响。 */
fun interface ElapsedClock {
    fun elapsedRealtimeMs(): Long

    companion object {
        fun systemDefault(): ElapsedClock = ElapsedClock { SystemClock.elapsedRealtime() }
    }
}
