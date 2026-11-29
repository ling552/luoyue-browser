package com.seleneling.browser

import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.seleneling.browser.settings.SettingsStore
import com.seleneling.browser.ui.theme.LuoyueTheme
import com.seleneling.browser.ui.theme.LyWindowBackground
import com.seleneling.browser.ui.theme.resolveDark

/** 按设置里的「主题」实时切换浅色/深色（含状态栏、导航栏图标颜色）。 */
fun ComponentActivity.setLuoyueContent(content: @Composable () -> Unit) {
    val store = SettingsStore.get(this)
    setContent {
        val settings by store.state.collectAsState()
        val dark = resolveDark(settings.themeMode)
        // 应用内主题可与系统 night 不同：按解析后的深浅色设置窗口底色。
        SideEffect {
            LyWindowBackground.apply(window, dark)
        }
        LaunchedEffect(dark) {
            val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
            enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            LyWindowBackground.apply(window, dark)
        }
        LuoyueTheme(dark = dark) { content() }
    }
}
