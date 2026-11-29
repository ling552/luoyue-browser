package com.seleneling.browser.screenshot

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
import com.seleneling.browser.contextmenu.ContextMenus
import com.seleneling.browser.contextmenu.HitKind
import com.seleneling.browser.contextmenu.JsHit
import com.seleneling.browser.contextmenu.PageHit
import com.seleneling.browser.contextmenu.PageHits
import com.seleneling.browser.settings.BrowserSettings
import com.seleneling.browser.system.BrowserDiagnostic
import com.seleneling.browser.tab.PersistedTab
import com.seleneling.browser.tab.PersistedTabs
import com.seleneling.browser.tab.RestorePolicy
import com.seleneling.browser.ui.chrome.IslandTransparent
import com.seleneling.browser.ui.components.floatingBottomInset
import com.seleneling.browser.ui.contextmenu.BackgroundOpenHint
import com.seleneling.browser.ui.contextmenu.ContextMenuOverlay
import com.seleneling.browser.ui.contextmenu.RestoreAskCard
import com.seleneling.browser.ui.glass.ProvideGlass
import com.seleneling.browser.ui.glass.WallpaperLayer
import com.seleneling.browser.ui.glass.rememberWallpaperBackdrop
import com.seleneling.browser.ui.settings.SettingsActions
import com.seleneling.browser.ui.settings.SettingsScreen
import com.seleneling.browser.ui.settings.SettingsSubPage
import com.seleneling.browser.ui.theme.LuoyueTheme
import com.seleneling.browser.ui.theme.LyBackground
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
class Release034ScreenshotTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val dir = File(System.getProperty("screenshot.dir") ?: "build/impl-screenshots").apply { mkdirs() }
    private val mist = WallpaperChoice.Preset(WallpaperPresets.all.first())

    private enum class Theme(val tag: String, val dark: Boolean, val glass: Boolean) {
        LIGHT("light", false, false), DARK("dark", true, false), GLASS("glass", false, true),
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

    private fun shot(name: String, theme: Theme, content: @Composable () -> Unit) {
        rule.activityRule.scenario.onActivity { WindowCompat.setDecorFitsSystemWindows(it.window, false) }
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
        applyInsets()
        repeat(3) { rule.waitForIdle(); Thread.sleep(250) }
        applyInsets()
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
    private fun FakePage(dark: Boolean, glass: Boolean = false) {
        val bg = when {
            glass -> Color.White.copy(alpha = 0.28f)
            dark -> Color(0xFF16181E)
            else -> Color.White
        }
        val bar = if (dark) Color(0xFF2A2E38) else Color(0xFFE9EAEC).copy(alpha = if (glass) 0.7f else 1f)
        Column(Modifier.fillMaxSize().background(bg)) {
            Spacer(Modifier.height(72.dp))
            listOf(1f, 0.75f, 0.6f, 1f, 0.75f, 0.6f, 1f, 0.75f, 0.6f).forEach { f ->
                Box(Modifier.padding(horizontal = 20.dp, vertical = 10.dp).fillMaxWidth(f).height(16.dp).background(bar, RoundedCornerShape(8.dp)))
                Spacer(Modifier.height(10.dp))
            }
        }
    }

    private val noop = SettingsActions({}, {}, {}, {}, {})

    private fun linkHit() = PageHits.merge(
        PageHits.SRC_ANCHOR_TYPE, "https://github.com/ling552/Oxbrowser",
        JsHit(link = "https://github.com/ling552/Oxbrowser", linkText = "ling552/Oxbrowser: 落月浏览器源码"),
        "https://github.com/",
    )!!

    private fun imageHit(withLink: Boolean) = PageHits.merge(
        if (withLink) PageHits.SRC_IMAGE_ANCHOR_TYPE else PageHits.IMAGE_TYPE,
        "https://cdn.test/moon-wallpaper.jpg",
        JsHit(
            image = "https://cdn.test/moon-wallpaper.jpg", imageAlt = "moon",
            imageWidth = 1920, imageHeight = 1080,
            link = if (withLink) "https://a.test/gallery" else null,
        ),
        "https://a.test/",
    )!!

    private fun streamVideo() = PageHit(
        HitKind.VIDEO, pageUrl = "https://a.test/live", mediaUrl = "https://cdn.test/live.m3u8",
        mediaTitle = "发布会回放.mp4", durationSec = 768.0, mediaWidth = 1920, mediaHeight = 1080,
    )

    private fun menuShot(name: String, theme: Theme, hit: PageHit, search: Boolean = true) {
        val model = ContextMenus.build(hit, imageSearchAvailable = search, pipAvailable = true, playbackRate = 1.0)
        shot(name, theme) {
            FakePage(theme.dark, theme.glass)
            ContextMenuOverlay(model, {}, {}, glass = theme.glass)
        }
    }

    @Test fun s190a() = menuShot("190-v034-longpress-link-light-渲染截图", Theme.LIGHT, linkHit())
    @Test fun s190b() = menuShot("190-v034-longpress-link-dark-渲染截图", Theme.DARK, linkHit())
    @Test fun s190c() = menuShot("190-v034-longpress-link-glass-渲染截图", Theme.GLASS, linkHit())
    @Test fun s190d() = menuShot("190-v034-longpress-image-light-渲染截图", Theme.LIGHT, imageHit(false))
    @Test fun s190e() = menuShot("190-v034-longpress-image-dark-渲染截图", Theme.DARK, imageHit(false))
    @Test fun s190f() = menuShot("190-v034-longpress-image-glass-渲染截图", Theme.GLASS, imageHit(false))
    @Test fun s190g() = menuShot("190-v034-longpress-image-link-light-渲染截图", Theme.LIGHT, imageHit(true))
    @Test fun s190h() = menuShot("190-v034-longpress-image-link-dark-渲染截图", Theme.DARK, imageHit(true))
    @Test fun s190i() = menuShot("190-v034-longpress-image-link-glass-渲染截图", Theme.GLASS, imageHit(true))
    @Test fun s190j() = menuShot("190-v034-longpress-video-stream-light-渲染截图", Theme.LIGHT, streamVideo())
    @Test fun s190k() = menuShot("190-v034-longpress-video-stream-dark-渲染截图", Theme.DARK, streamVideo())
    @Test fun s190l() = menuShot("190-v034-longpress-video-stream-glass-渲染截图", Theme.GLASS, streamVideo())

    @Test fun s190m() = shot("190-v034-background-open-hint-light-渲染截图", Theme.LIGHT) {
        FakePage(false)
        Box(Modifier.fillMaxSize().padding(bottom = 28.dp), contentAlignment = Alignment.BottomCenter) {
            BackgroundOpenHint({}, subtitle = "github.com")
        }
    }

    private fun restoreState() = PersistedTabs(
        listOf(
            PersistedTab("1", "https://github.com/ling552", "GitHub"),
            PersistedTab("2", "https://www.zhihu.com/", "知乎"),
            PersistedTab("3", "https://www.bilibili.com/", "哔哩哔哩"),
            PersistedTab("4", "https://a.test/4", "四"),
            PersistedTab("5", "https://a.test/5", "五"),
            PersistedTab("6", "https://a.test/6", "六"),
        ),
        0, savedAt = 1_795_794_060_000L,
    )

    private fun askShot(theme: Theme) = shot("190-v034-restore-ask-${theme.tag}-渲染截图", theme) {
        FakePage(theme.dark, theme.glass)
        Box(Modifier.fillMaxSize().padding(bottom = 24.dp), contentAlignment = Alignment.BottomCenter) {
            RestoreAskCard(restoreState(), rememberChoice = false, {}, {}, {}, now = 1_795_852_800_000L)
        }
    }
    @Test fun s190n() = askShot(Theme.LIGHT)
    @Test fun s190o() = askShot(Theme.DARK)
    @Test fun s190p() = askShot(Theme.GLASS)

    @Test fun s190q() = shot("190-v034-restore-setting-light-渲染截图", Theme.LIGHT) {
        SettingsScreen(
            settings = BrowserSettings(restorePolicy = RestorePolicy.ASK),
            wallpaperName = "默认",
            onWallpaper = false,
            actions = noop,
            restorePolicy = RestorePolicy.ASK,
        )
    }

    @Test fun s190r() = shot("190-v034-diagnostics-light-渲染截图", Theme.LIGHT) {
        SettingsScreen(
            settings = BrowserSettings(),
            wallpaperName = "默认",
            onWallpaper = false,
            actions = noop,
            initialSubPage = SettingsSubPage.BROWSER_DIAGNOSTICS,
            diagnostic = BrowserDiagnostic(
                androidRelease = "14", sdk = 34, manufacturer = "Xiaomi", model = "2304FPN6DC",
                display = "OS2.0.200.0.VMBCNXM", rom = "HyperOS OS2.0.200.0；MIUI V816",
                roleAvailable = true, roleHeld = false,
                defaultPackage = "com.android.chrome", defaultActivity = "com.google.android.apps.chrome.Main",
                candidates = listOf(
                    "com.android.chrome/com.google.android.apps.chrome.Main",
                    "com.seleneling.browser/com.seleneling.browser.MainActivity",
                ),
                weAreCandidate = true, ourPackage = "com.seleneling.browser", handleAllWeb = true,
            ),
        )
    }
}
