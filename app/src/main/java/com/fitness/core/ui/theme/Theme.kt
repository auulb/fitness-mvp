package com.fitness.core.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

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

private val FitnessDarkColorScheme = darkColorScheme(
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
    error = FitnessDanger,
    onError = FitnessOnAccent,
)

/** 健身 App 深色高对比运动主题（规格 8.1：Material 3 深色主题为主）。 */
@Composable
fun FitnessTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = FitnessDarkColorScheme,
        content = content,
    )
}
