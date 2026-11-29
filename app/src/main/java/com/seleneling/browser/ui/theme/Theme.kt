package com.seleneling.browser.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider

enum class ThemeMode(val label: String) { LIGHT("浅色"), DARK("深色"), SYSTEM("跟随系统") }

fun resolveDark(mode: ThemeMode, systemDark: Boolean): Boolean = when (mode) {
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
    ThemeMode.SYSTEM -> systemDark
}

@Composable
fun resolveDark(mode: ThemeMode): Boolean = resolveDark(mode, isSystemInDarkTheme())

@Composable
fun LuoyueTheme(dark: Boolean = false, content: @Composable () -> Unit) {
    val p = if (dark) DarkPalette else LightPalette
    val scheme = if (dark) {
        darkColorScheme(
            primary = p.accent, onPrimary = p.surface, secondary = p.accent, background = p.background,
            onBackground = p.text, surface = p.surface, onSurface = p.text, surfaceVariant = p.field,
            onSurfaceVariant = p.textSecondary, outline = p.divider, surfaceContainerLow = p.surface,
            surfaceContainer = p.surface, surfaceContainerHigh = p.surface, surfaceContainerHighest = p.field,
        )
    } else {
        lightColorScheme(
            primary = p.accent, onPrimary = p.surface, secondary = p.accent, background = p.background,
            onBackground = p.text, surface = p.surface, onSurface = p.text, surfaceVariant = p.field,
            onSurfaceVariant = p.textSecondary, outline = p.divider, surfaceContainerLow = p.surface,
            surfaceContainer = p.surface, surfaceContainerHigh = p.surface,
        )
    }
    CompositionLocalProvider(LocalLyPalette provides p) {
        MaterialTheme(colorScheme = scheme, typography = Typography(), content = content)
    }
}
