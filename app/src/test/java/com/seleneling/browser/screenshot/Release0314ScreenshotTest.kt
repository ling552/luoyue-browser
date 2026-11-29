package com.seleneling.browser.screenshot

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.github.takahirom.roborazzi.captureRoboImage
import com.seleneling.browser.settings.IslandPosition
import com.seleneling.browser.settings.IslandStyle
import com.seleneling.browser.translate.ConnectionTestResult
import com.seleneling.browser.translate.FreeTranslateEngine
import com.seleneling.browser.translate.TranslateAccentColor
import com.seleneling.browser.translate.TranslateConfig
import com.seleneling.browser.translate.TranslateDisplayMode
import com.seleneling.browser.translate.TranslateTargetLang
import com.seleneling.browser.translate.TranslateTextStyle
import com.seleneling.browser.ui.chrome.CapsuleActions
import com.seleneling.browser.ui.chrome.CapsuleState
import com.seleneling.browser.ui.chrome.DynamicToolbarExpanded
import com.seleneling.browser.ui.chrome.DynamicToolbarPill
import com.seleneling.browser.ui.chrome.IslandActions
import com.seleneling.browser.ui.chrome.Security
import com.seleneling.browser.ui.glass.ProvideGlass
import com.seleneling.browser.ui.glass.WallpaperLayer
import com.seleneling.browser.ui.glass.rememberWallpaperBackdrop
import com.seleneling.browser.ui.theme.LuoyueTheme
import com.seleneling.browser.ui.theme.LyBackground
import com.seleneling.browser.ui.theme.LyTextSecondary
import com.seleneling.browser.ui.translate.TranslateSettingsScreen
import com.seleneling.browser.wallpaper.WallpaperChoice
import com.seleneling.browser.wallpaper.WallpaperPresets
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xxhdpi")
class Release0314ScreenshotTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val dir = File(System.getProperty("screenshot.dir") ?: "build/impl-screenshots").apply { mkdirs() }
    private val mist = WallpaperChoice.Preset(WallpaperPresets.all.first())

    private enum class Theme(val tag: String, val dark: Boolean, val glass: Boolean) {
        LIGHT("light", false, false),
        DARK("dark", true, false),
        GLASS("glass", false, true),
    }

    private fun applyInsets() {
        rule.activityRule.scenario.onActivity { a ->
            val d = a.resources.displayMetrics.density
            fun px(v: Float) = (v * d).toInt()
            val b = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, px(24f), 0, 0))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, px(20f)))
                .setInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, px(20f)))
                .setInsets(WindowInsetsCompat.Type.mandatorySystemGestures(), Insets.of(0, px(24f), 0, px(20f)))
                .setInsets(WindowInsetsCompat.Type.systemGestures(), Insets.of(px(16f), px(24f), px(16f), px(32f)))
            ViewCompat.dispatchApplyWindowInsets(a.window.decorView, b.build())
        }
    }

    @Composable
    private fun StatusBarBar(dark: Boolean) {
        val ink = if (dark) Color(0xFFE8EAEE) else Color(0xFF1F2430)
        Box(Modifier.fillMaxWidth().height(24.dp).padding(horizontal = 18.dp)) {
            Text("9:41", color = ink, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterStart))
        }
    }

    private fun shotAllThemes(name: String, content: @Composable () -> Unit) {
        rule.activityRule.scenario.onActivity { WindowCompat.setDecorFitsSystemWindows(it.window, false) }
        val currentTheme = mutableStateOf(Theme.LIGHT)
        rule.setContent {
            val theme = currentTheme.value
            LuoyueTheme(dark = theme.dark) {
                var root by remember { mutableStateOf(Size.Zero) }
                val wallpaperGlass by rememberWallpaperBackdrop(mist, null, root)
                ProvideGlass(theme.glass, if (theme.glass) wallpaperGlass else null, root) {
                    Box(Modifier.fillMaxSize().background(LyBackground).onSizeChanged { root = it.toSize() }) {
                        if (theme.glass) WallpaperLayer(mist, null, Modifier.fillMaxSize())
                        content()
                        StatusBarBar(theme.dark)
                    }
                }
            }
        }
        applyInsets()
        Theme.entries.forEach { t ->
            currentTheme.value = t
            rule.waitForIdle()
            rule.onRoot().captureRoboImage(File(dir, "$name-${t.tag}.png").path)
        }
    }

    @Test
    fun capture69TranslateSettingsV2() {
        val cfg = TranslateConfig(
            activeEngineId = FreeTranslateEngine.GOOGLE.id,
            displayMode = TranslateDisplayMode.BILINGUAL,
            targetLang = TranslateTargetLang.ZH_CN,
            textStyle = TranslateTextStyle.DOTTED,
            accentColor = TranslateAccentColor.CORAL,
            autoTranslateDynamic = true,
            rememberSiteTranslations = true,
        )
        shotAllThemes("268-v0314-69-translate-settings-v2") {
            TranslateSettingsScreen(
                config = cfg,
                maskedKeyFor = { "" },
                onBack = {},
                onSelectEngine = {},
                onChangeDisplayMode = {},
                onChangeTargetLang = {},
                onChangeTextStyle = {},
                onChangeAccentColor = {},
                onChangeCustomMarkColor = {},
                onChangeAutoTranslateDynamic = {},
                onChangeRememberSiteTranslations = {},
                memoryStats = 42 to 3,
                onClearMemory = {},
                onSavePreset = { _, _, _, _ -> true },
                onSaveCustom = { _, _, _, _, _, _ -> true },
                onDeleteCustom = {},
                onClearKey = {},
                onTestConnection = { _, _ -> ConnectionTestResult(true, "连接正常") },
            )
        }
    }

    @Test
    fun capture70IslandTranslateProgress() {
        val coral = Color(TranslateAccentColor.CORAL.swatchArgb)
        val noOpIsland = IslandActions(onExpand = {}, onBack = {}, onForward = {})
        val noOpCapsule = CapsuleActions(
            onStartEdit = {}, onBack = {}, onForward = {}, onHome = {},
            onReload = {}, onSecurity = {}, onTabs = {}, onMenu = {}, onShare = {},
        )
        val capState = CapsuleState(
            host = "github.com",
            security = Security.SECURE,
            canBack = true,
            canForward = false,
            canShare = true,
            homeSelected = false,
            isIncognito = false,
            tabCount = 3,
            loading = false,
        )
        shotAllThemes("269-v0314-70-island-translate-progress") {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(top = 42.dp, start = 14.dp, end = 14.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Text("灵动工具栏内置浅色翻译进度条（取消底部独立翻译栏）", color = LyTextSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)

                Text("翻译中（65% · 浅色标识色从左向右推进）", color = LyTextSecondary, fontSize = 12.sp)
                DynamicToolbarPill(
                    url = "https://github.com/explore",
                    security = Security.SECURE,
                    progress = null,
                    cutouts = emptyList(),
                    topInset = 0f,
                    position = IslandPosition.FOLLOW_CAMERA,
                    actions = noOpIsland,
                    style = IslandStyle.FOLLOW_THEME,
                    interactive = false,
                    showHandle = false,
                    translateProgress = 0.65f,
                    translateColor = coral,
                )

                Text("翻译完成（100% 满格浅色常驻，保持翻译态提示）", color = LyTextSecondary, fontSize = 12.sp)
                DynamicToolbarPill(
                    url = "https://github.com/explore",
                    security = Security.SECURE,
                    progress = null,
                    cutouts = emptyList(),
                    topInset = 0f,
                    position = IslandPosition.FOLLOW_CAMERA,
                    actions = noOpIsland,
                    style = IslandStyle.FOLLOW_THEME,
                    interactive = false,
                    showHandle = false,
                    translateProgress = 1f,
                    translateColor = coral,
                )

                Text("展开态（100% 满格浅色常驻）", color = LyTextSecondary, fontSize = 12.sp)
                DynamicToolbarExpanded(
                    state = capState,
                    actions = noOpCapsule,
                    cameraBand = 24.dp,
                    style = IslandStyle.FOLLOW_THEME,
                    translateProgress = 1f,
                    translateColor = coral,
                )

                Text("取消 / 还原翻译（进度颜色立即消失，恢复默认外观）", color = LyTextSecondary, fontSize = 12.sp)
                DynamicToolbarPill(
                    url = "https://github.com/explore",
                    security = Security.SECURE,
                    progress = null,
                    cutouts = emptyList(),
                    topInset = 0f,
                    position = IslandPosition.FOLLOW_CAMERA,
                    actions = noOpIsland,
                    style = IslandStyle.FOLLOW_THEME,
                    interactive = false,
                    showHandle = false,
                    translateProgress = null,
                    translateColor = null,
                )
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}
