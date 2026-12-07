package com.cornetum.loopalarm.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Dark by default (and only, for now). One accent colour, deep near-black surfaces. */
private val Dark = darkColorScheme(
    primary = Color(0xFF9D8CFF),
    onPrimary = Color(0xFF1A1240),
    primaryContainer = Color(0xFF3A2F7A),
    onPrimaryContainer = Color(0xFFE6E0FF),
    secondary = Color(0xFF7FD6C2),
    onSecondary = Color(0xFF00382F),
    secondaryContainer = Color(0xFF1F4A42),
    onSecondaryContainer = Color(0xFFC9F2E8),
    tertiary = Color(0xFFFFB86B),
    error = Color(0xFFFF6B6B),
    errorContainer = Color(0xFF5C1D1D),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF0F1016),
    onBackground = Color(0xFFE6E6EE),
    surface = Color(0xFF0F1016),
    onSurface = Color(0xFFE6E6EE),
    surfaceVariant = Color(0xFF242533),
    onSurfaceVariant = Color(0xFFB4B4C6),
    surfaceContainerLowest = Color(0xFF0A0B10),
    surfaceContainerLow = Color(0xFF15161F),
    surfaceContainer = Color(0xFF1A1B25),
    surfaceContainerHigh = Color(0xFF20212D),
    surfaceContainerHighest = Color(0xFF282936),
    outline = Color(0xFF4A4B5E),
    outlineVariant = Color(0xFF33344A),
)

val Warn = Color(0xFFFFB86B)
val Good = Color(0xFF7FD6C2)

@Composable
fun LoopAlarmTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Dark, content = content)
}
