package com.seleneling.browser.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import com.seleneling.browser.ui.glass.GlassStyle
import com.seleneling.browser.ui.glass.GlassSurface
import com.seleneling.browser.ui.glass.LocalGlass
import com.seleneling.browser.ui.home.FavoritesCardColors
import com.seleneling.browser.ui.theme.LocalLyPalette

/** 当前主题对应的卡片风格（0.3.2 下载提示 / 脚本面板沿用 0.3.1 收藏卡片的定值，绝不发灰）。 */
enum class LyCardStyle { LIGHT, DARK, GLASS_LIGHT, GLASS_DARK }

@Composable
fun currentCardStyle(): LyCardStyle {
    val dark = LocalLyPalette.current.isDark
    val glass = LocalGlass.current.enabled
    return when {
        glass && dark -> LyCardStyle.GLASS_DARK
        glass -> LyCardStyle.GLASS_LIGHT
        dark -> LyCardStyle.DARK
        else -> LyCardStyle.LIGHT
    }
}

/**
 * 独立窗口里的面板（Material3 ModalBottomSheet 不在同一 Compose 树，取不到背景做模糊），
 * 玻璃主题用更不透明的同色底保证可读：浅色玻璃 90% 白，深色玻璃 92% #1C1F28，外加白 60% 描边。
 */
object LySheetColors {
    fun container(style: LyCardStyle): Color = when (style) {
        LyCardStyle.LIGHT -> FavoritesCardColors.Light
        LyCardStyle.DARK -> FavoritesCardColors.Dark
        LyCardStyle.GLASS_LIGHT -> Color(0xE6FFFFFF)
        LyCardStyle.GLASS_DARK -> Color(0xEB1C1F28)
    }

    fun stroke(style: LyCardStyle): Color = when (style) {
        LyCardStyle.LIGHT -> FavoritesCardColors.LightStroke
        LyCardStyle.DARK -> FavoritesCardColors.DarkStroke
        else -> FavoritesCardColors.GlassStroke
    }
}

/** 浅色卡片的极淡阴影（黑 6%、模糊 12dp、向下 2dp），与收藏卡片一致。 */
fun Modifier.faintShadow(shape: RoundedCornerShape): Modifier = drawBehind {
    val outline = shape.createOutline(size, layoutDirection, this)
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.TRANSPARENT
        setShadowLayer(FavoritesCardColors.ShadowBlur.toPx(), 0f, FavoritesCardColors.ShadowOffsetY.toPx(), FavoritesCardColors.ShadowColor.toArgb())
    }
    val r = (outline as? androidx.compose.ui.graphics.Outline.Rounded)?.roundRect
    drawIntoCanvas { c ->
        if (r != null) c.nativeCanvas.drawRoundRect(0f, 0f, size.width, size.height, r.topLeftCornerRadius.x, r.topLeftCornerRadius.y, paint)
        else c.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint)
    }
}

/**
 * 与收藏卡片同一套参数的卡片面：浅色 #FFFFFF + 1dp #E2E8F2 + 极淡阴影；深色 #1C1F28 + 1dp #2C3140；
 * 液态玻璃 55% 白（深色 70% #1C1F28）+ 背景模糊 + 白 60% 描边。
 */
@Composable
fun LyCardSurface(
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = RoundedCornerShape(FavoritesCardColors.CornerRadius),
    content: @Composable BoxScope.() -> Unit,
) {
    when (currentCardStyle()) {
        LyCardStyle.GLASS_LIGHT, LyCardStyle.GLASS_DARK -> {
            val dark = LocalLyPalette.current.isDark
            GlassSurface(
                modifier, shape, GlassStyle.Card, shadow = false,
                glassFill = if (dark) FavoritesCardColors.GlassDark else FavoritesCardColors.GlassLight,
                fallbackFill = if (dark) FavoritesCardColors.Dark.copy(alpha = 0.92f) else Color.White.copy(alpha = 0.85f),
            ) { Box(Modifier.border(FavoritesCardColors.StrokeWidth, FavoritesCardColors.GlassStroke, shape), content = content) }
        }
        LyCardStyle.DARK -> Box(
            modifier.clip(shape).background(FavoritesCardColors.Dark).border(FavoritesCardColors.StrokeWidth, FavoritesCardColors.DarkStroke, shape),
            content = content,
        )
        LyCardStyle.LIGHT -> Box(
            modifier.faintShadow(shape).clip(shape).background(FavoritesCardColors.Light).border(FavoritesCardColors.StrokeWidth, FavoritesCardColors.LightStroke, shape),
            content = content,
        )
    }
}

