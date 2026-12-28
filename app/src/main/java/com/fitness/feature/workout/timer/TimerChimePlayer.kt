package com.fitness.feature.workout.timer

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.fitness.app.backup.RestVolumeLevel

/**
 * 零资源膨胀的 3 档提示音 + 震动反馈播放器：
 * - 不打包任何音频文件，直接调用系统 ToneGenerator；
 * - 3 档语义化音量：静音 / 适中 / 响亮；
 * - 仅使用已声明的 android.permission.VIBRATE 权限。
 */
object TimerChimePlayer {

    fun playRestCompleted(
        context: Context,
        volumeLevel: RestVolumeLevel,
        vibrate: Boolean,
    ) {
        if (vibrate) {
            triggerHapticCompletion(context)
        }
        when (volumeLevel) {
            RestVolumeLevel.MUTE -> Unit
            RestVolumeLevel.MEDIUM -> playTone(AudioManager.STREAM_NOTIFICATION, 55, ToneGenerator.TONE_PROP_BEEP, 180)
            RestVolumeLevel.LOUD -> playTone(AudioManager.STREAM_ALARM, 95, ToneGenerator.TONE_PROP_BEEP2, 300)
        }
    }

    private fun playTone(streamType: Int, volume: Int, toneType: Int, durationMs: Int) {
        try {
            val generator = ToneGenerator(streamType, volume)
            generator.startTone(toneType, durationMs)
            Handler(Looper.getMainLooper()).postDelayed(
                { runCatching { generator.release() } },
                durationMs + 150L,
            )
        } catch (_: Throwable) {
            // 无音频硬件或处于测试/静音限制环境时安全降级
        }
    }

    private fun triggerHapticCompletion(context: Context) {
        try {
            val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vibrator?.hasVibrator() == true) {
                val pattern = longArrayOf(0L, 120L, 80L, 180L)
                vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1))
            }
        } catch (_: Throwable) {
            // 安全降级
        }
    }
}
