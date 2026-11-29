package com.seleneling.browser.ui.home

import androidx.compose.foundation.shape.RoundedCornerShape

/**
 * 0.3.11：主页落月图标 / 收藏图标的圆角比例。
 * 0% = 矩形，24% = 默认圆角，50% = 圆形。百分比相对图标自身边长。
 */
object HomeIconShape {
    const val MIN = 0
    const val MAX = 50
    const val DEFAULT_LOGO = 24
    const val DEFAULT_FAVORITE = 24
    const val PRESET_RECT = 0
    const val PRESET_ROUNDED = 24
    const val PRESET_CIRCLE = 50

    fun clamp(percent: Int): Int = percent.coerceIn(MIN, MAX)

    fun shape(percent: Int): RoundedCornerShape = RoundedCornerShape(percent = clamp(percent))

    fun valueLabel(percent: Int): String = when (val p = clamp(percent)) {
        PRESET_RECT -> "矩形 · 0%"
        PRESET_CIRCLE -> "圆形 · 50%"
        else -> "圆角 · $p%"
    }

    data class Preset(val label: String, val percent: Int)

    val presets: List<Preset> = listOf(
        Preset("矩形", PRESET_RECT),
        Preset("圆角", PRESET_ROUNDED),
        Preset("圆形", PRESET_CIRCLE),
    )
}
