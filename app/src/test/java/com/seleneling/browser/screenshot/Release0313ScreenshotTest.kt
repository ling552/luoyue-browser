package com.seleneling.browser.screenshot

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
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
import com.seleneling.browser.script.InstalledScript
import com.seleneling.browser.script.RunAt
import com.seleneling.browser.script.UserScriptMeta
import com.seleneling.browser.settings.BrowserSettings
import com.seleneling.browser.translate.ConnectionTestResult
import com.seleneling.browser.translate.FreeTranslateEngine
import com.seleneling.browser.translate.TranslateAccentColor
import com.seleneling.browser.translate.TranslateConfig
import com.seleneling.browser.translate.TranslateDisplayMode
import com.seleneling.browser.translate.TranslateTargetLang
import com.seleneling.browser.translate.TranslateTextStyle
import com.seleneling.browser.ui.glass.ProvideGlass
import com.seleneling.browser.ui.glass.WallpaperLayer
import com.seleneling.browser.ui.glass.rememberWallpaperBackdrop
import com.seleneling.browser.ui.scripts.ScriptListScreen
import com.seleneling.browser.ui.theme.LuoyueTheme
import com.seleneling.browser.ui.theme.LyBackground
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
class Release0313ScreenshotTest {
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

    private val sampleScripts = listOf(
        InstalledScript(
            id = "s1",
            source = "// ==UserScript==",
            meta = UserScriptMeta(
                name = "知乎增强与去广告",
                version = "2.4.1",
                description = "净化信息流与回答页",
                matches = listOf("https://www.zhihu.com/*"),
                excludes = emptyList(),
                runAt = RunAt.DOCUMENT_END,
                grants = setOf("GM_xmlhttpRequest"),
                connects = listOf("api.zhihu.com", "cdn.zhimg.com", "static.zhihu.com"),
            ),
            enabled = true,
            grantedHosts = setOf("api.zhihu.com"),
            sourceUrl = "https://greasyfork.org/scripts/1",
            installedAt = 1L,
        ),
        InstalledScript(
            id = "s2",
            source = "// ==UserScript==",
            meta = UserScriptMeta(
                name = "B 站倍速与画质锁定",
                version = "1.8.0",
                description = "记住播放速度并默认高画质",
                matches = listOf("https://*.bilibili.com/*"),
                excludes = emptyList(),
                runAt = RunAt.DOCUMENT_END,
                grants = setOf("GM_xmlhttpRequest"),
                connects = listOf("api.bilibili.com", "data.bilibili.com"),
            ),
            enabled = true,
            grantedHosts = setOf("api.bilibili.com", "data.bilibili.com"),
            sourceUrl = "https://greasyfork.org/scripts/2",
            installedAt = 2L,
        ),
        InstalledScript(
            id = "s3",
            source = "// ==UserScript==",
            meta = UserScriptMeta(
                name = "纯净阅读排版",
                version = "1.1.0",
                description = "仅本地样式调整，无需联网",
                matches = listOf("https://*/*"),
                excludes = emptyList(),
                runAt = RunAt.DOCUMENT_END,
                grants = emptySet(),
                connects = emptyList(),
            ),
            enabled = true,
            grantedHosts = emptySet(),
            sourceUrl = "https://greasyfork.org/scripts/3",
            installedAt = 3L,
        ),
    )

    @Test
    fun mock67_translateTextStyle() {
        val cfg = TranslateConfig(
            activeEngineId = FreeTranslateEngine.GOOGLE.id,
            displayMode = TranslateDisplayMode.BILINGUAL,
            targetLang = TranslateTargetLang.ZH_CN,
            textStyle = TranslateTextStyle.DASHED,
            accentColor = TranslateAccentColor.BLUE,
        )
        shotAllThemes("266-v0313-67-translate-style") {
            TranslateSettingsScreen(
                config = cfg,
                maskedKeyFor = { "" },
                onBack = {},
                onSelectEngine = {},
                onChangeDisplayMode = {},
                onChangeTargetLang = {},
                onChangeTextStyle = {},
                onChangeAccentColor = {},
                onSavePreset = { _, _, _, _ -> true },
                onSaveCustom = { _, _, _, _, _, _ -> true },
                onDeleteCustom = {},
                onClearKey = {},
                onTestConnection = { _, _ -> ConnectionTestResult(true, "连接正常") },
            )
        }
    }

    @Test
    fun mock68_scriptPerItemCors() {
        shotAllThemes("267-v0313-68-script-per-item-cors") {
            ScriptListScreen(
                settings = BrowserSettings(scriptCrossOriginDefaultAllow = true),
                scripts = sampleScripts,
                documentStartSupported = true,
                onBack = {},
                onUpdate = {},
                onToggle = { _, _ -> },
                onOpen = {},
                onAddFromUrl = {},
                onPaste = {},
                expandedCorsScriptIds = setOf("s1"),
            )
        }
    }
}
