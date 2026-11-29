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
import com.seleneling.browser.crash.CrashLogStore
import com.seleneling.browser.download.DownloadItem
import com.seleneling.browser.download.DownloadSpeedTracker
import com.seleneling.browser.download.DownloadStatus
import com.seleneling.browser.settings.BrowserSettings
import com.seleneling.browser.settings.CapsuleAction
import com.seleneling.browser.settings.CapsuleGesture
import com.seleneling.browser.settings.IslandPosition
import com.seleneling.browser.ui.chrome.DynamicToolbarPill
import com.seleneling.browser.ui.chrome.IslandActions
import com.seleneling.browser.ui.chrome.Security
import com.seleneling.browser.ui.crash.CrashLogPage
import com.seleneling.browser.ui.crash.RenderCrashOverlay
import com.seleneling.browser.ui.glass.ProvideGlass
import com.seleneling.browser.ui.glass.WallpaperLayer
import com.seleneling.browser.ui.glass.rememberWallpaperBackdrop
import com.seleneling.browser.ui.pages.DownloadsPage
import com.seleneling.browser.ui.settings.CapsuleActionPickerSheet
import com.seleneling.browser.ui.settings.CapsuleGesturePage
import com.seleneling.browser.ui.theme.LuoyueTheme
import com.seleneling.browser.ui.theme.LyWindowBackground
import com.seleneling.browser.ui.theme.LyBackground
import com.seleneling.browser.wallpaper.WallpaperChoice
import com.seleneling.browser.wallpaper.WallpaperPresets
import org.junit.After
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
class Release035ScreenshotTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val dir = File(System.getProperty("screenshot.dir") ?: "build/impl-screenshots").apply { mkdirs() }
    private val mist = WallpaperChoice.Preset(WallpaperPresets.all.first())

    private enum class Theme(val tag: String, val dark: Boolean, val glass: Boolean) {
        LIGHT("light", false, false), DARK("dark", true, false), GLASS("glass", false, true),
    }

    @After fun reset() { DownloadSpeedTracker.reset() }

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
            // 模拟导航栏 inset 只提供给 Compose 做内容让位，不要把内容根视图垫高，
            // 否则窗口底部会露出 Robolectric 未上色的灰条。背景必须画到屏幕底。
            a.findViewById<ViewGroup>(android.R.id.content)?.setPadding(0, 0, 0, 0)
        }
    }

    private fun shot(name: String, theme: Theme, content: @Composable () -> Unit) {
        rule.activityRule.scenario.onActivity { a ->
            WindowCompat.setDecorFitsSystemWindows(a.window, false)
            LyWindowBackground.apply(a.window, theme.dark)
        }
        rule.setContent {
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
        applyInsets(theme.dark)
        repeat(3) { rule.waitForIdle(); Thread.sleep(250) }
        applyInsets(theme.dark)
        repeat(3) { rule.waitForIdle(); Thread.sleep(250) }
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
    private fun ColorfulPage(scrolled: Boolean, dark: Boolean) {
        val pageBg = if (dark) Color(0xFF16181E) else Color.White
        val header = Color(0xFF0A84FF)
        Column(Modifier.fillMaxSize().background(pageBg)) {
            if (scrolled) {
                // 已滚过 48dp：内容从透明条带下经过，蓝色主卡片顶到屏幕顶
                Box(
                    Modifier.fillMaxWidth().height(140.dp).background(header).padding(horizontal = 16.dp, vertical = 28.dp),
                    contentAlignment = Alignment.BottomStart,
                ) {
                    Text("落月浏览器 0.3.5", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }
            } else {
                // 静止：网页从胶囊下方开始。上方空隙是页面自己的 CSS 底色（白 / #16181E），不是模糊或像素平均。
                Spacer(Modifier.height(48.dp))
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
                    Text("落月浏览器 0.3.5", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(16.dp))
            repeat(10) { i ->
                Box(
                    Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                        .fillMaxWidth(1f - (i % 3) * 0.12f).height(14.dp)
                        .background(if (dark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f), RoundedCornerShape(6.dp)),
                )
            }
        }
    }

    @Composable
    private fun ToolbarScene(theme: Theme, scrolled: Boolean) {
        Box(Modifier.fillMaxSize()) {
            ColorfulPage(scrolled, theme.dark)
            DynamicToolbarPill(
                url = "https://github.com/ling552/Oxbrowser",
                security = Security.SECURE,
                progress = null,
                cutouts = emptyList(),
                topInset = 0f,
                position = IslandPosition.FOLLOW_CAMERA,
                actions = IslandActions({}, {}, {}),
                showHandle = !scrolled,
            )
        }
    }

    @Test fun s200a() = shot("200-v035-toolbar-transparent-light-rest-渲染截图", Theme.LIGHT) { ToolbarScene(Theme.LIGHT, false) }
    @Test fun s200b() = shot("200-v035-toolbar-transparent-light-scrolled-渲染截图", Theme.LIGHT) { ToolbarScene(Theme.LIGHT, true) }
    @Test fun s200c() = shot("200-v035-toolbar-transparent-dark-rest-渲染截图", Theme.DARK) { ToolbarScene(Theme.DARK, false) }
    @Test fun s200d() = shot("200-v035-toolbar-transparent-dark-scrolled-渲染截图", Theme.DARK) { ToolbarScene(Theme.DARK, true) }
    @Test fun s200c2() = shot("200-v035-toolbar-transparent-glass-rest-渲染截图", Theme.GLASS) { ToolbarScene(Theme.GLASS, false) }
    @Test fun s200d2() = shot("200-v035-toolbar-transparent-glass-scrolled-渲染截图", Theme.GLASS) { ToolbarScene(Theme.GLASS, true) }

    private fun runningKnown(): DownloadItem {
        val item = DownloadItem(
            "r", "https://x.test/a.apk", "落月浏览器-v0.3.5.apk", null,
            totalBytes = 20L * 1048576, downloadedBytes = (8.2 * 1048576).toLong(),
            status = DownloadStatus.RUNNING, createdAtEpochMs = 3,
        )
        val now = System.currentTimeMillis()
        DownloadSpeedTracker.note(item.copy(downloadedBytes = 0), now - 1_000L)
        DownloadSpeedTracker.note(item, now)
        return item
    }

    private fun runningUnknown(): DownloadItem {
        val item = DownloadItem(
            "u", "https://x.test/b.csv", "dataset-export.csv", null,
            totalBytes = null, downloadedBytes = (3.2 * 1048576).toLong(),
            status = DownloadStatus.RUNNING, createdAtEpochMs = 2,
        )
        val now = System.currentTimeMillis()
        DownloadSpeedTracker.note(item.copy(downloadedBytes = 0), now - 1_000L)
        DownloadSpeedTracker.note(item, now)
        return item
    }

    private fun queuedList(): List<DownloadItem> {
        val first = DownloadItem(
            "q0", "https://x.test/c0.bin", "pending.bin", null,
            totalBytes = 10L * 1048576, downloadedBytes = 0, status = DownloadStatus.QUEUED, createdAtEpochMs = 4,
        )
        val second = DownloadItem(
            "q", "https://x.test/c.mp4", "video-1080p.mp4", null,
            totalBytes = 100L * 1048576, downloadedBytes = 0, status = DownloadStatus.QUEUED, createdAtEpochMs = 5,
        )
        return listOf(first, second)
    }

    @Test fun s200e() = shot("200-v035-downloads-speed-known-渲染截图", Theme.LIGHT) {
        DownloadSpeedTracker.reset()
        DownloadsPage(listOf(runningKnown()), {}, autoRefresh = false)
    }
    @Test fun s200f() = shot("200-v035-downloads-speed-unknown-渲染截图", Theme.LIGHT) {
        DownloadSpeedTracker.reset()
        DownloadsPage(listOf(runningUnknown()), {}, autoRefresh = false)
    }
    @Test fun s200e2() = shot("200-v035-downloads-speed-queued-渲染截图", Theme.LIGHT) {
        DownloadSpeedTracker.reset()
        DownloadsPage(queuedList(), {}, autoRefresh = false)
    }

    @Test fun s200g() = shot("200-v035-capsule-gestures-light-渲染截图", Theme.LIGHT) {
        CapsuleGesturePage(BrowserSettings(), false, {}, {})
    }
    @Test fun s200i() = shot("200-v035-capsule-action-picker-light-渲染截图", Theme.LIGHT) {
        Box(Modifier.fillMaxSize()) {
            CapsuleGesturePage(BrowserSettings(), false, {}, {})
            CapsuleActionPickerSheet(CapsuleGesture.RIGHT, CapsuleAction.BACK, {}, {})
        }
    }

    @Composable
    private fun RenderCrashScene(theme: Theme) {
        Box(Modifier.fillMaxSize()) {
            // 放在下面：若覆盖层半透明，标题和这句会漏出来
            ColorfulPage(scrolled = true, dark = theme.dark)
            RenderCrashOverlay({})
            DynamicToolbarPill(
                url = "https://github.com/ling552/Oxbrowser",
                security = Security.SECURE,
                progress = null,
                cutouts = emptyList(),
                topInset = 0f,
                position = IslandPosition.FOLLOW_CAMERA,
                actions = IslandActions({}, {}, {}),
                showHandle = false,
            )
        }
    }

    @Test fun s200j() = shot("200-v035-render-crash-light-渲染截图", Theme.LIGHT) { RenderCrashScene(Theme.LIGHT) }
    @Test fun s200j2() = shot("200-v035-render-crash-dark-渲染截图", Theme.DARK) { RenderCrashScene(Theme.DARK) }

    @Test fun s200k() = shot("200-v035-crash-log-light-渲染截图", Theme.LIGHT) {
        val sample = CrashLogStore(File(".")).format(
            IllegalStateException("WebView renderer gone"),
            "应用：落月 0.3.5 (20)\n设备：Pixel Test\nAndroid：16 (API 36)",
            now = 1_764_000_000_000L,
            pageUrl = "https://github.com/ling552/Oxbrowser?tab=readme#log",
        )
        CrashLogPage(sample, false, {}, {})
    }
}
