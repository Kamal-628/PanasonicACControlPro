package com.panasonicac.controlpro.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.panasonicac.controlpro.data.settings.ThemeMode
import com.panasonicac.controlpro.domain.AcMode

private val Dark = darkColorScheme(
    primary = Color(0xFF5CD6F5), onPrimary = Color(0xFF00363F),
    secondary = Color(0xFF9AA9FF), tertiary = Color(0xFFFFB86B),
    background = Color(0xFF0A1428), onBackground = Color(0xFFE6EEF7),
    surface = Color(0xFF111F38), onSurface = Color(0xFFE6EEF7),
    surfaceVariant = Color(0xFF1A2D4D), onSurfaceVariant = Color(0xFF9FB1C4),
    outline = Color(0xFF52667A), error = Color(0xFFFF8A80)
)
private val Light = lightColorScheme(
    primary = Color(0xFF006A80), onPrimary = Color.White,
    secondary = Color(0xFF4A5ACF), tertiary = Color(0xFFB65F00),
    background = Color(0xFFF2F7FA), onBackground = Color(0xFF0B1118),
    surface = Color.White, onSurface = Color(0xFF0B1118),
    surfaceVariant = Color(0xFFE1EBF2), onSurfaceVariant = Color(0xFF475C70),
    outline = Color(0xFF8AA0B4), error = Color(0xFFB3261E)
)

@Composable
fun AppTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (mode) { ThemeMode.SYSTEM -> isSystemInDarkTheme(); ThemeMode.LIGHT -> false; ThemeMode.DARK -> true }
    MaterialTheme(colorScheme = if (dark) Dark else Light, typography = Typography(), content = content)
}

fun modeColor(m: AcMode): Color = when (m) {
    AcMode.COOL -> Color(0xFF5CD6F5); AcMode.HEAT -> Color(0xFFFF8A5C); AcMode.DRY -> Color(0xFF7BE0A8)
    AcMode.FAN -> Color(0xFFB4A7FF); AcMode.AUTO -> Color(0xFFFFB86B)
}
