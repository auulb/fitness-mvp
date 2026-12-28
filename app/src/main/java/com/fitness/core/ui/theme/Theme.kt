package com.fitness.core.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/** 外观主题四档（支持实时重组切换，无需重启 Activity）。 */
enum class ThemeMode(val displayName: String) {
    SYSTEM("跟随系统"),
    LIGHT("浅色"),
    DARK("深色"),
    OLED_BLACK("OLED 纯黑"),
    ;

    companion object {
        fun fromNameOrDefault(raw: String?): ThemeMode =
            entries.firstOrNull { it.name == raw } ?: SYSTEM
    }
}

// 兼容保留原有命名，业务界面请统一消费 MaterialTheme.colorScheme.* 语义色槽。
val FitnessBackground = Color(0xFF0D0F12)
val FitnessSurface = Color(0xFF161A21)
val FitnessSurfaceVariant = Color(0xFF1D232E)
val FitnessOutline = Color(0xFF2A3342)
val FitnessAccent = Color(0xFFC8F542)
val FitnessMaxAccent = Color(0xFFFF9F43)
val FitnessOnAccent = Color(0xFF111111)
val FitnessTextPrimary = Color(0xFFF4F6F9)
val FitnessTextMuted = Color(0xFF98A3B3)
val FitnessDanger = Color(0xFFFF6B6B)

val FitnessLightColorScheme: ColorScheme = lightColorScheme(
    primary = Color(0xFF3F6F00),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDFF4B8),
    onPrimaryContainer = Color(0xFF1D3500),
    secondary = Color(0xFFC26400),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFE4C4),
    onSecondaryContainer = Color(0xFF3E1E00),
    tertiary = Color(0xFFC26400),
    background = Color(0xFFF6F7F9),
    onBackground = Color(0xFF14181F),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF14181F),
    surfaceVariant = Color(0xFFEAEEF3),
    onSurfaceVariant = Color(0xFF545F70),
    outline = Color(0xFFC6CED9),
    outlineVariant = Color(0xFFDDE2E9),
    error = Color(0xFFC62828),
    onError = Color.White,
)

val FitnessDarkColorScheme: ColorScheme = darkColorScheme(
    primary = FitnessAccent,
    onPrimary = FitnessOnAccent,
    primaryContainer = FitnessSurfaceVariant,
    onPrimaryContainer = FitnessAccent,
    secondary = FitnessMaxAccent,
    onSecondary = FitnessOnAccent,
    tertiary = FitnessMaxAccent,
    background = FitnessBackground,
    onBackground = FitnessTextPrimary,
    surface = FitnessSurface,
    onSurface = FitnessTextPrimary,
    surfaceVariant = FitnessSurfaceVariant,
    onSurfaceVariant = FitnessTextMuted,
    outline = FitnessOutline,
    outlineVariant = Color(0xFF232B38),
    error = FitnessDanger,
    onError = FitnessOnAccent,
)

val FitnessOledColorScheme: ColorScheme = darkColorScheme(
    primary = FitnessAccent,
    onPrimary = FitnessOnAccent,
    primaryContainer = Color(0xFF171C12),
    onPrimaryContainer = FitnessAccent,
    secondary = FitnessMaxAccent,
    onSecondary = FitnessOnAccent,
    tertiary = FitnessMaxAccent,
    background = Color.Black,
    onBackground = Color.White,
    surface = Color.Black,
    onSurface = Color.White,
    surfaceVariant = Color(0xFF12151B),
    onSurfaceVariant = Color(0xFF9BA3B0),
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF0A0C10),
    surfaceContainer = Color(0xFF101319),
    surfaceContainerHigh = Color(0xFF161A22),
    surfaceContainerHighest = Color(0xFF1D222C),
    outline = Color(0xFF262C37),
    outlineVariant = Color(0xFF1B2029),
    error = FitnessDanger,
    onError = FitnessOnAccent,
)

fun resolveColorScheme(themeMode: ThemeMode, isSystemDark: Boolean): ColorScheme = when (themeMode) {
    ThemeMode.SYSTEM -> if (isSystemDark) FitnessDarkColorScheme else FitnessLightColorScheme
    ThemeMode.LIGHT -> FitnessLightColorScheme
    ThemeMode.DARK -> FitnessDarkColorScheme
    ThemeMode.OLED_BLACK -> FitnessOledColorScheme
}

fun isThemeDark(themeMode: ThemeMode, isSystemDark: Boolean): Boolean = when (themeMode) {
    ThemeMode.SYSTEM -> isSystemDark
    ThemeMode.LIGHT -> false
    ThemeMode.DARK, ThemeMode.OLED_BLACK -> true
}

/** 健身 App 四模式实时主题（跟随系统 / 浅色 / 深色 / OLED 纯黑）。 */
@Composable
fun FitnessTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val useDarkIcons = !isThemeDark(themeMode, systemDark)
    val colorScheme = resolveColorScheme(themeMode, systemDark)
    val view = LocalView.current

    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            @Suppress("DEPRECATION")
            window.statusBarColor = colorScheme.background.toArgb()
            @Suppress("DEPRECATION")
            window.navigationBarColor = colorScheme.surface.toArgb()
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = useDarkIcons
                isAppearanceLightNavigationBars = useDarkIcons
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content,
    )
}
