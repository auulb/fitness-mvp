package com.fitness.app.backup

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.fitness.core.ui.theme.ThemeMode
import com.fitness.core.ui.theme.resolveColorScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LocalPreferencesStoreAndThemeTest {

    private lateinit var context: Context
    private lateinit var store: LocalPreferencesStore

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("fitness_local_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        store = LocalPreferencesStore(context)
    }

    @Test
    fun `默认偏好保持极简_可选模块全部关闭且主题跟随系统`() {
        val prefs = store.preferences.value
        assertEquals(ThemeMode.SYSTEM, prefs.themeMode)
        assertEquals(ButtonSize.STANDARD, prefs.buttonSize)
        assertFalse(prefs.bigTextMode)
        assertFalse(prefs.hideImages)
        assertFalse(prefs.hideAnimations)
        assertTrue(prefs.vibrateOnButton)
        assertTrue(prefs.keepScreenOn)
        assertTrue(prefs.showVolume)
        assertTrue(prefs.showPrBadges)
        assertEquals(InputColumnOrder.KG_REPS, prefs.inputColumnOrder)
        assertEquals(PrefillMode.GRAY_PLACEHOLDER, prefs.prefillMode)
        assertFalse(prefs.copySetNotes)
        assertEquals(WeekStartDay.MONDAY, prefs.weekStartDay)
        assertEquals(RestTimerMode.COUNTDOWN, prefs.restTimerMode)
        assertTrue(prefs.restAutoStart)
        assertFalse(prefs.restAdjustUpdatesDefault)
        assertEquals(RestVolumeLevel.MEDIUM, prefs.restVolumeLevel)
        // 可选模块默认关闭
        assertFalse(prefs.bodyMetricsEnabled)
        assertFalse(prefs.dietEnabled)
        assertFalse(prefs.periodTrackingEnabled)
        assertTrue(prefs.injuryTags.isEmpty())
        assertTrue(AppPreferences.DEFAULT_ANALYTICS_CARD_ORDER.contains("pr"))
    }

    @Test
    fun `incrementWorkoutsSinceBackup triggers BackupReminderPolicy and resets cleanly`() {
        store.update {
            it.copy(
                lastBackupEpochMs = 1_700_000_000_000L,
                backupReminderDays = 30,
                backupReminderWorkouts = 3,
                workoutsSinceBackup = 0,
            )
        }
        repeat(2) { store.incrementWorkoutsSinceBackup() }
        assertEquals(2, store.preferences.value.workoutsSinceBackup)
        assertFalse(
            com.fitness.app.backup.storage.BackupReminderPolicy.evaluate(
                store.preferences.value,
                nowEpochMs = 1_700_000_000_000L + 60_000L,
                completedSessionCount = 2,
            ).shouldRemind,
        )

        store.incrementWorkoutsSinceBackup()
        assertEquals(3, store.preferences.value.workoutsSinceBackup)
        assertTrue(
            com.fitness.app.backup.storage.BackupReminderPolicy.evaluate(
                store.preferences.value,
                nowEpochMs = 1_700_000_000_000L + 60_000L,
                completedSessionCount = 3,
            ).shouldRemind,
        )

        store.update { it.copy(workoutsSinceBackup = 0, lastBackupEpochMs = 1_700_000_120_000L) }
        assertEquals(0, store.preferences.value.workoutsSinceBackup)
    }

    @Test
    fun `update实时刷新StateFlow并持久化到新实例`() {
        store.update {
            it.copy(
                themeMode = ThemeMode.OLED_BLACK,
                buttonSize = ButtonSize.XLARGE,
                bigTextMode = true,
                hideImages = true,
                weekStartDay = WeekStartDay.SUNDAY,
                bodyMetricsEnabled = true,
                dietEnabled = true,
                periodTrackingEnabled = false,
                injuryTags = setOf(InjuryTag.SHOULDER, InjuryTag.KNEE),
                prefillMode = PrefillMode.DIRECT_VALUE,
                copySetNotes = true,
                restVolumeLevel = RestVolumeLevel.LOUD,
                restAdjustUpdatesDefault = true,
                analyticsCardOrder = listOf("volume", "duration", "muscles"),
                lastBackupEpochMs = 1_700_000_000_000L,
                workoutsSinceBackup = 5,
            )
        }

        // 当前实例 StateFlow 立即生效
        val live = store.preferences.value
        assertEquals(ThemeMode.OLED_BLACK, live.themeMode)
        assertEquals(ButtonSize.XLARGE, live.buttonSize)
        assertTrue(live.bigTextMode)
        assertTrue(live.hideImages)
        assertEquals(WeekStartDay.SUNDAY, live.weekStartDay)
        assertTrue(live.bodyMetricsEnabled)
        assertTrue(live.dietEnabled)
        assertFalse(live.periodTrackingEnabled)
        assertEquals(setOf(InjuryTag.SHOULDER, InjuryTag.KNEE), live.injuryTags)
        assertEquals(PrefillMode.DIRECT_VALUE, live.prefillMode)
        assertTrue(live.copySetNotes)
        assertEquals(RestVolumeLevel.LOUD, live.restVolumeLevel)
        assertTrue(live.restAdjustUpdatesDefault)
        assertEquals(listOf("volume", "duration", "muscles"), live.analyticsCardOrder)
        assertEquals(1_700_000_000_000L, live.lastBackupEpochMs)
        assertEquals(5, live.workoutsSinceBackup)

        // 重建实例验证持久化读取一致
        val reloaded = LocalPreferencesStore(context).preferences.value
        assertEquals(live, reloaded)
    }

    @Test
    fun `兼容旧BackupPreferences读写并同步刷新StateFlow`() {
        store.write(
            BackupPreferences(
                hideAnimations = true,
                keepScreenOn = false,
                vibrateOnButton = false,
                inputColumnOrder = "REPS_KG",
                buttonSize = "LARGE",
                restTimerMode = "STOPWATCH",
            ),
        )

        val backup = store.read()
        assertTrue(backup.hideAnimations)
        assertFalse(backup.keepScreenOn)
        assertFalse(backup.vibrateOnButton)
        assertEquals("REPS_KG", backup.inputColumnOrder)
        assertEquals("LARGE", backup.buttonSize)
        assertEquals("STOPWATCH", backup.restTimerMode)

        val flowVal = store.preferences.value
        assertTrue(flowVal.hideAnimations)
        assertEquals(InputColumnOrder.REPS_KG, flowVal.inputColumnOrder)
        assertEquals(ButtonSize.LARGE, flowVal.buttonSize)
        assertEquals(RestTimerMode.STOPWATCH, flowVal.restTimerMode)
    }

    @Test
    fun `四模式主题配色解析_OLED纯黑背景与浅深色明确区分`() {
        val light = resolveColorScheme(ThemeMode.LIGHT, isSystemDark = true)
        val dark = resolveColorScheme(ThemeMode.DARK, isSystemDark = false)
        val oled = resolveColorScheme(ThemeMode.OLED_BLACK, isSystemDark = false)
        val sysLight = resolveColorScheme(ThemeMode.SYSTEM, isSystemDark = false)
        val sysDark = resolveColorScheme(ThemeMode.SYSTEM, isSystemDark = true)

        assertEquals(Color.Black, oled.background)
        assertEquals(Color.Black, oled.surface)
        assertNotEquals(light.background, dark.background)
        assertNotEquals(light.surface, dark.surface)
        assertNotEquals(dark.background, oled.background)
        assertEquals(light, sysLight)
        assertEquals(dark, sysDark)
    }
}
