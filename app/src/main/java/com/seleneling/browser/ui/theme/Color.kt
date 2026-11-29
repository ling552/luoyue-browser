package com.seleneling.browser.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * 颜色令牌。浅色为设计稿 ui-review-light 的取值；深色按同一套令牌推导（0.2.1）。
 * 界面里直接用 LyText / LyAccent 等（会跟随当前主题），不要写死十六进制颜色。
 */
@Immutable
data class LyPalette(
    val isDark: Boolean,
    val background: Color,
    val surface: Color,
    val text: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val accent: Color,
    val divider: Color,
    val field: Color,
    /** 菜单网格：中性格（跳转项 / 动作项）。 */
    val cellNeutral: Color,
    /** 菜单网格：开关项关闭态，比中性格深并带描边。 */
    val cellOff: Color,
    val cellOffBorder: Color,
    val disabled: Color,
    val scrim: Color,
    val incognitoBackground: Color,
    /** 玻璃面的底色（再按不透明度叠加）。 */
    val glassFill: Color,
    /** 玻璃描边 / 高光颜色。 */
    val glassEdge: Color,
)

val LightPalette = LyPalette(
    isDark = false,
    background = Color(0xFFF5F7FB),
    surface = Color(0xFFFFFFFF),
    text = Color(0xFF1F2430),
    textSecondary = Color(0xFF6B7280),
    textTertiary = Color(0xFF9AA0AB),
    accent = Color(0xFF245BC6),
    divider = Color(0xFFE6E9EF),
    field = Color(0xFFF1F3F7),
    cellNeutral = Color(0xFFECEFF4),
    cellOff = Color(0xFFB9BFC9),
    cellOffBorder = Color(0xFF7F8794),
    disabled = Color(0xFFB4BAC4),
    scrim = Color(0xFF1F2430),
    incognitoBackground = Color(0xFFEFEDF6),
    glassFill = Color(0xFFFFFFFF),
    glassEdge = Color(0xFFFFFFFF),
)

val DarkPalette = LyPalette(
    isDark = true,
    background = Color(0xFF111318),
    surface = Color(0xFF1C1F26),
    text = Color(0xFFECEEF3),
    textSecondary = Color(0xFFA3A9B6),
    textTertiary = Color(0xFF747B89),
    accent = Color(0xFF4A7FE8),
    divider = Color(0xFF2B2F38),
    field = Color(0xFF272B34),
    cellNeutral = Color(0xFF272B34),
    cellOff = Color(0xFF3B404B),
    cellOffBorder = Color(0xFF8D95A3),
    disabled = Color(0xFF4C525E),
    scrim = Color(0xFF000000),
    incognitoBackground = Color(0xFF16131E),
    glassFill = Color(0xFF1C1F26),
    glassEdge = Color(0xFFB9C2D6),
)

val LocalLyPalette = staticCompositionLocalOf { LightPalette }

val LyBackground: Color @Composable @ReadOnlyComposable get() = LocalLyPalette.current.background
val LySurface: Color @Composable @ReadOnlyComposable get() = LocalLyPalette.current.surface
val LyText: Color @Composable @ReadOnlyComposable get() = LocalLyPalette.current.text
val LyTextSecondary: Color @Composable @ReadOnlyComposable get() = LocalLyPalette.current.textSecondary
val LyTextTertiary: Color @Composable @ReadOnlyComposable get() = LocalLyPalette.current.textTertiary
val LyAccent: Color @Composable @ReadOnlyComposable get() = LocalLyPalette.current.accent
val LyDivider: Color @Composable @ReadOnlyComposable get() = LocalLyPalette.current.divider
val LyField: Color @Composable @ReadOnlyComposable get() = LocalLyPalette.current.field
val LyCellNeutral: Color @Composable @ReadOnlyComposable get() = LocalLyPalette.current.cellNeutral
val LyCellOff: Color @Composable @ReadOnlyComposable get() = LocalLyPalette.current.cellOff
val LyCellOffBorder: Color @Composable @ReadOnlyComposable get() = LocalLyPalette.current.cellOffBorder
val LyDisabled: Color @Composable @ReadOnlyComposable get() = LocalLyPalette.current.disabled
val LyScrim: Color @Composable @ReadOnlyComposable get() = LocalLyPalette.current.scrim
val LyIncognitoBackground: Color @Composable @ReadOnlyComposable get() = LocalLyPalette.current.incognitoBackground

/** 菜单开关「开」的主题蓝（深浅色都用设计稿 #245BC6 的同色系）。 */
val LyToggleOn = Color(0xFF245BC6)

/** 玻璃上的浅色内衬：浅色主题是白色半透明，深色主题换成很淡的白（不然会发灰发亮）。 */
@Composable
@ReadOnlyComposable
fun glassWhite(alpha: Float): Color =
    if (LocalLyPalette.current.isDark) Color.White.copy(alpha = alpha * 0.18f) else Color.White.copy(alpha = alpha)
