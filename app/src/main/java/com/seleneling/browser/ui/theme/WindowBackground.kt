package com.seleneling.browser.ui.theme

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.Window

/**
 * 窗口底色。与 [LightPalette.background] / [DarkPalette.background] 及
 * `R.color.ly_background`（values / values-night）一致。
 *
 * 应用内主题可以和系统 night 不一致：不能只靠 values-night，还要在
 * [apply] 里按解析后的深浅色设置 [Window.setBackgroundDrawable]。
 */
object LyWindowBackground {
    /** 浅色 `LyBackground` / `#F5F7FB`。 */
    const val LIGHT = 0xFFF5F7FB.toInt()

    /** 深色 `LyBackground` / `#111318`。 */
    const val DARK = 0xFF111318.toInt()

    fun colorInt(dark: Boolean): Int = if (dark) DARK else LIGHT

    fun drawable(dark: Boolean) = ColorDrawable(colorInt(dark))

    /**
     * 按解析后的深浅色设置窗口底色，并关掉导航栏对比度遮罩。
     * 透明导航栏下若 Compose 未铺满，露出的是这个颜色而不是系统默认灰条。
     */
    fun apply(window: Window, dark: Boolean) {
        window.setBackgroundDrawable(drawable(dark))
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 29) {
            window.isNavigationBarContrastEnforced = false
        }
    }
}
