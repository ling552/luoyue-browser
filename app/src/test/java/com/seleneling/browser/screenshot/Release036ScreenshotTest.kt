package com.seleneling.browser.screenshot

import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.github.takahirom.roborazzi.captureRoboImage
import com.seleneling.browser.settings.BrowserSettings
import com.seleneling.browser.settings.CapsuleAction
import com.seleneling.browser.settings.CapsuleGestureMap
import com.seleneling.browser.settings.IslandPosition
import com.seleneling.browser.ui.chrome.DynamicToolbarPill
import com.seleneling.browser.ui.chrome.IslandActions
import com.seleneling.browser.ui.chrome.IslandLayout
import com.seleneling.browser.ui.chrome.IslandTransparent
import com.seleneling.browser.ui.chrome.Security
import com.seleneling.browser.ui.glass.ProvideGlass
import com.seleneling.browser.ui.glass.WallpaperLayer
import com.seleneling.browser.ui.glass.rememberWallpaperBackdrop
import com.seleneling.browser.ui.settings.SettingsActions
import com.seleneling.browser.ui.settings.SettingsScreen
import com.seleneling.browser.ui.settings.ToolbarPositionPage
import com.seleneling.browser.ui.theme.LuoyueTheme
import com.seleneling.browser.ui.theme.LyBackground
import com.seleneling.browser.ui.theme.LyWindowBackground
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
class Release036ScreenshotTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val dir = File(System.getProperty("screenshot.dir") ?: "build/impl-screenshots").apply { mkdirs() }
    private val mist = WallpaperChoice.Preset(WallpaperPresets.all.first())
    private val noop = SettingsActions({}, {}, {}, {}, {})
    private val longGestures = CapsuleGestureMap(
        left = CapsuleAction.BACK,
        right = CapsuleAction.FORWARD,
        down = CapsuleAction.NEW_TAB,
        doubleTap = CapsuleAction.REFRESH,
    )
    private val toolbarSettings = BrowserSettings(capsuleGestures = longGestures)

    private enum class Theme(val tag: String, val dark: Boolean, val glass: Boolean) {
        LIGHT("light", false, false), DARK("dark", true, false), GLASS("glass", false, true),
    }

    private fun applyInsets(dark: Boolean) {
        rule.activityRule.scenario.onActivity { a ->
            WindowCompat.setDecorFitsSystemWindows(a.window, false)
            LyWindowBackground.apply(a.window, dark)
            val d = a.resources.displayMetrics.density
            fun px(v: Float) = (v * d).toInt()
            val b = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, px(24f), 0, 0))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, px(20f)))
                .setInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, px(20f)))
                .setInsets(WindowInsetsCompat.Type.mandatorySystemGestures(), Insets.of(0, px(24f), 0, px(20f)))
                .setInsets(WindowInsetsCompat.Type.systemGestures(), Insets.of(px(16f), px(24f), px(16f), px(32f)))
            ViewCompat.dispatchApplyWindowInsets(a.window.decorView, b.build())
            a.findViewById<ViewGroup>(android.R.id.content)?.setPadding(0, 0, 0, 0)
        }
    }

    private fun shot(name: String, theme: Theme, fontScale: Float = 1f, after: () -> Unit = {}, content: @Composable () -> Unit) {
        rule.activityRule.scenario.onActivity { a ->
            WindowCompat.setDecorFitsSystemWindows(a.window, false)
            LyWindowBackground.apply(a.window, theme.dark)
            val cfg = a.resources.configuration
            if (cfg.fontScale != fontScale) {
                cfg.fontScale = fontScale
                @Suppress("DEPRECATION")
                a.resources.updateConfiguration(cfg, a.resources.displayMetrics)
            }
        }
        rule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(baseDensity.density, fontScale)) {
                LuoyueTheme(dark = theme.dark) {
                    var root by remember { mutableStateOf(Size.Zero) }
                    val wallpaperGlass by rememberWallpaperBackdrop(mist, null, root)
                    ProvideGlass(theme.glass, if (theme.glass) wallpaperGlass else null, root) {
                        Box(Modifier.fillMaxSize().background(LyBackground).onSizeChanged { root = it.toSize() }) {
                            if (theme.glass) WallpaperLayer(mist, null, Modifier.fillMaxSize())
                            content()
                            StatusBar(theme.dark)
                        }
                    }
                }
            }
        }
        applyInsets(theme.dark)
        repeat(3) { rule.waitForIdle(); Thread.sleep(250) }
        applyInsets(theme.dark)
        repeat(3) { rule.waitForIdle(); Thread.sleep(250) }
        after()
        rule.waitForIdle()
        rule.onRoot().captureRoboImage(File(dir, "$name.png").absolutePath)
    }

    @Composable
    private fun StatusBar(dark: Boolean) {
        val ink = if (dark) Color(0xFFE8EAEE) else Color(0xFF1F2430)
        Box(Modifier.fillMaxWidth().height(24.dp).padding(horizontal = 18.dp)) {
            Text("9:41", color = ink, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterStart))
            Text("5G 100%", color = ink, fontSize = 12.sp, modifier = Modifier.align(Alignment.CenterEnd))
        }
    }

    @Composable
    private fun ColorfulPageBody(dark: Boolean) {
        val pageBg = if (dark) Color(0xFF16181E) else Color.White
        val header = Color(0xFF0A84FF)
        Column(Modifier.fillMaxWidth().background(pageBg)) {
            Box(
                Modifier.padding(horizontal = 16.dp, vertical = 12.dp).fillMaxWidth().height(40.dp)
                    .background(if (dark) Color(0xFF2A2E38) else Color(0xFFE9EAEC), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text("Ask anything or type @ to add context", color = if (dark) Color(0xFFAEB4BE) else Color(0xFF8A9099), fontSize = 13.sp, maxLines = 1)
            }
            Box(
                Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(120.dp)
                    .background(header, RoundedCornerShape(14.dp)).padding(16.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text("落月浏览器 0.3.6", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(16.dp))
            repeat(10) { i ->
                Box(
                    Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                        .fillMaxWidth(1f - (i % 3) * 0.12f).height(14.dp)
                        .background(if (dark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f), RoundedCornerShape(6.dp)),
                )
            }
            Spacer(Modifier.height(200.dp))
        }
    }

    @Composable
    private fun StripScene(expandProgress: Float) {
        val density = LocalDensity.current
        var root by remember { mutableStateOf(Size.Zero) }
        val css = Color.White
        Box(Modifier.fillMaxSize().onSizeChanged { root = it.toSize() }.background(css)) {
            val band = if (root.width > 0f) {
                IslandLayout.reserve(root.width, 0f, emptyList(), density.density)
            } else {
                (IslandLayout.PLAIN_TOP_DP + IslandLayout.PLAIN_HEIGHT_DP + IslandLayout.PAGE_GAP_DP) * density.density
            }
            val topPx = IslandTransparent.pageLayoutTop(band, expandProgress)
            val topDp = with(density) { topPx.toDp() }
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(top = topDp),
            ) {
                ColorfulPageBody(dark = false)
            }
            DynamicToolbarPill(
                url = "https://github.com/ling552/Oxbrowser",
                security = Security.SECURE,
                progress = null,
                cutouts = emptyList(),
                topInset = 0f,
                position = IslandPosition.FOLLOW_CAMERA,
                actions = IslandActions({}, {}, {}),
                showHandle = expandProgress > 0.99f,
            )
        }
    }

    /** 用与生产布局相同的 pageTop / 高度数学模拟 position:fixed 底栏（Roborazzi 无法渲染真实 WebView）。 */
    @Composable
    private fun FixedBottomBarScene(expandProgress: Float, shortPage: Boolean = false) {
        val density = LocalDensity.current
        var root by remember { mutableStateOf(Size.Zero) }
        val nav = 20.dp
        val css = Color.White
        Box(Modifier.fillMaxSize().onSizeChanged { root = it.toSize() }.background(css)) {
            val band = if (root.width > 0f) {
                IslandLayout.reserve(root.width, 0f, emptyList(), density.density)
            } else {
                (IslandLayout.PLAIN_TOP_DP + IslandLayout.PLAIN_HEIGHT_DP + IslandLayout.PAGE_GAP_DP) * density.density
            }
            val topPx = IslandTransparent.pageLayoutTop(band, expandProgress)
            val topDp = with(density) { topPx.toDp() }
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(top = topDp, bottom = nav),
            ) {
                Box(Modifier.fillMaxSize().background(css)) {
                    if (shortPage) {
                        Column(Modifier.fillMaxWidth().padding(20.dp)) {
                            Text("短页面", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1F2430))
                            Spacer(Modifier.height(8.dp))
                            Text("滚动范围不足 96dp，条带保持展开。底部按钮须完整可见。", fontSize = 15.sp, color = Color(0xFF5C6370))
                        }
                    } else {
                        ColorfulPageBody(dark = false)
                    }
                    if (shortPage) {
                        Box(
                            Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp, vertical = 10.dp)
                                .fillMaxWidth().height(56.dp)
                                .background(Color(0xFF0A84FF), RoundedCornerShape(16.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("position:fixed 按钮", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        }
                    } else {
                        Box(
                            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(56.dp)
                                .background(Color(0xFF1C1C1E)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("position:fixed 底栏", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(nav)
                    .background(Color(0xFFE8EAED)),
                contentAlignment = Alignment.Center,
            ) {
                Text("系统导航栏", color = Color(0xFF5C6370), fontSize = 11.sp)
            }
            DynamicToolbarPill(
                url = "https://github.com/ling552/Oxbrowser",
                security = Security.SECURE,
                progress = null,
                cutouts = emptyList(),
                topInset = 0f,
                position = IslandPosition.FOLLOW_CAMERA,
                actions = IslandActions({}, {}, {}),
                showHandle = expandProgress > 0.99f,
            )
        }
    }

    @Test fun s210a() = shot("210-v036-toolbar-settings-light-渲染截图", Theme.LIGHT) {
        ToolbarPositionPage(toolbarSettings, false, {}, {}, {})
    }
    @Test fun s210b() = shot("210-v036-toolbar-settings-dark-渲染截图", Theme.DARK) {
        ToolbarPositionPage(toolbarSettings, false, {}, {}, {})
    }
    @Test fun s210c() = shot("210-v036-toolbar-settings-glass-渲染截图", Theme.GLASS) {
        ToolbarPositionPage(toolbarSettings, true, {}, {}, {})
    }
    @Test fun s210d() = shot("210-v036-toolbar-settings-glass-font13-渲染截图", Theme.GLASS, fontScale = 1.3f) {
        ToolbarPositionPage(toolbarSettings, true, {}, {}, {})
    }
    @Test fun s210e() = shot(
        "210-v036-settings-long-summary-font13-渲染截图",
        Theme.LIGHT,
        fontScale = 1.3f,
        after = {
            rule.onNodeWithText("自定义壁纸").performScrollTo()
        },
    ) {
        SettingsScreen(
            settings = toolbarSettings,
            wallpaperName = "清晨山间薄雾与远处的湖岸线",
            onWallpaper = false,
            actions = noop,
        )
    }
    @Test fun s210f() = shot("210-v036-strip-scroll-expanded-light-渲染截图", Theme.LIGHT) { StripScene(1f) }
    @Test fun s210g() = shot("210-v036-strip-scroll-mid-light-渲染截图", Theme.LIGHT) { StripScene(0.5f) }
    @Test fun s210h() = shot("210-v036-strip-scroll-collapsed-light-渲染截图", Theme.LIGHT) { StripScene(0f) }
    @Test fun s210i() = shot("210-v036-fixed-bottom-bar-short-expanded-渲染截图", Theme.LIGHT) { FixedBottomBarScene(1f, shortPage = true) }
    @Test fun s210j() = shot("210-v036-fixed-bottom-bar-expanded-渲染截图", Theme.LIGHT) { FixedBottomBarScene(1f) }
    @Test fun s210k() = shot("210-v036-fixed-bottom-bar-collapsed-渲染截图", Theme.LIGHT) { FixedBottomBarScene(0f) }
}
