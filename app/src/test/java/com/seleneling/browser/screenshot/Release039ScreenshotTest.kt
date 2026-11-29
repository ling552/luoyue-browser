package com.seleneling.browser.screenshot

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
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
import com.seleneling.browser.privacy.adblock.AdblockCatalog
import com.seleneling.browser.privacy.adblock.AdblockState
import com.seleneling.browser.privacy.adblock.Subscription
import com.seleneling.browser.privacy.adblock.UpdateInterval
import com.seleneling.browser.settings.BrowserSettings
import com.seleneling.browser.source.PageSource
import com.seleneling.browser.ui.adblock.AdblockScreenActions
import com.seleneling.browser.ui.adblock.AdblockSettingsPage
import com.seleneling.browser.ui.adblock.CustomRulesPage
import com.seleneling.browser.ui.adblock.PrivacyWebRtcUndoPage
import com.seleneling.browser.ui.components.TabUndoBar
import com.seleneling.browser.ui.contextmenu.ContextMenuOverlay
import com.seleneling.browser.ui.download.DownloadDirSheet
import com.seleneling.browser.ui.glass.ProvideGlass
import com.seleneling.browser.ui.glass.WallpaperLayer
import com.seleneling.browser.ui.glass.rememberWallpaperBackdrop
import com.seleneling.browser.ui.menu.MainMenuActions
import com.seleneling.browser.ui.menu.MainMenuSheet
import com.seleneling.browser.ui.menu.MainMenuState
import com.seleneling.browser.ui.menu.mainMenuCells
import com.seleneling.browser.ui.settings.DownloadSettingsPage
import com.seleneling.browser.ui.source.ViewSourceScreen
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
class Release039ScreenshotTest {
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
    private fun FakePage(dark: Boolean, glass: Boolean = false, barColor: Color? = null) {
        val bg = when {
            glass -> Color.White.copy(alpha = 0.28f)
            dark -> Color(0xFF16181E)
            else -> Color.White
        }
        val bar = barColor ?: if (dark) Color(0xFF2A2E38) else Color(0xFFE9EAEC).copy(alpha = if (glass) 0.7f else 1f)
        Column(Modifier.fillMaxSize().background(bg)) {
            Spacer(Modifier.height(72.dp))
            listOf(1f, 0.75f, 0.6f, 1f, 0.75f, 0.6f, 1f, 0.75f, 0.6f, 1f, 0.7f).forEach { f ->
                Box(Modifier.padding(horizontal = 20.dp, vertical = 10.dp).fillMaxWidth(f).height(16.dp).background(bar, RoundedCornerShape(8.dp)))
                Spacer(Modifier.height(10.dp))
            }
        }
    }

    private fun pageBackdrop(dark: Boolean): Bitmap {
        val w = 393 * 3
        val h = 852 * 3
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(if (dark) 0xFF16181E.toInt() else 0xFFFFFFFF.toInt())
        val p = Paint().apply { color = if (dark) 0xFF2A2E38.toInt() else 0xFFE9EAEC.toInt(); isAntiAlias = true }
        var y = 72 * 3
        for (f in listOf(1f, 0.75f, 0.6f, 1f, 0.75f, 0.6f, 1f, 0.75f, 0.6f, 1f, 0.7f)) {
            c.drawRoundRect(20f * 3, y.toFloat(), (20 + (393 - 40) * f) * 3, (y + 16 * 3).toFloat(), 16f, 16f, p)
            y += 26 * 3
        }
        return bmp
    }

    private fun posterImage(): Bitmap {
        val w = 400
        val h = 600
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint()
        p.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), intArrayOf(0xFF283C78.toInt(), 0xFFFAB496.toInt()), null, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        p.shader = null
        p.color = 0xFFFFF5DC.toInt()
        c.drawCircle(w * 0.72f, h * 0.28f, 50f, p)
        p.color = 0xFF1E283C.toInt()
        c.drawPath(android.graphics.Path().apply {
            moveTo(0f, h * 0.8f); lineTo(w * 0.4f, h * 0.6f); lineTo(w * 0.7f, h * 0.76f); lineTo(w.toFloat(), h * 0.56f)
            lineTo(w.toFloat(), h.toFloat()); lineTo(0f, h.toFloat()); close()
        }, p)
        return bmp
    }

    private fun videoPoster(): Bitmap {
        val w = 660
        val h = 372
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint().apply { isAntiAlias = true }
        p.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), intArrayOf(0xFF141E3C.toInt(), 0xFF5A3C6E.toInt()), null, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        p.shader = null
        p.color = 0xFFF0C878.toInt()
        c.drawRoundRect(80f, 220f, 280f, h.toFloat(), 12f, 12f, p)
        p.color = 0xFFFFE6C8.toInt()
        c.drawCircle(480f, 160f, 80f, p)
        p.color = 0xFFFFFFFF.toInt()
        p.textSize = 42f
        p.isFakeBoldText = true
        c.drawText("落月 发布会", 36f, 70f, p)
        return bmp
    }

    private fun imageHit() = PageHits.merge(
        PageHits.IMAGE_TYPE,
        "https://cdn.test/moon-poster.jpg",
        JsHit(image = "https://cdn.test/moon-poster.jpg", imageAlt = "moon-poster.jpg", imageWidth = 1080, imageHeight = 1620),
        "https://a.test/",
    )!!

    private fun videoHit() = PageHit(
        HitKind.VIDEO,
        pageUrl = "https://a.test/live",
        mediaUrl = "https://cdn.test/keynote.mp4",
        mediaTitle = "发布会回放.mp4",
        durationSec = 768.0,
        mediaWidth = 1920,
        mediaHeight = 1080,
        posterUrl = "https://cdn.test/keynote-poster.jpg",
    )

    private val sampleSource = PageSource(
        url = "https://www.luoyue.test/",
        title = "落月浏览器",
        html = SOURCE_HTML,
        capturedAt = 0L,
        truncated = false,
    )

    private val sampleRules = """
        ||doubleclick.net^
        ||cdn.example.com/ad/*
        zhihu.com##.Pc-word
        @@||bilibili.com^${'$'}document
        ##.ad-banner
        ||tracker.xyz^${'$'}third-party
        /ad\d+\.js/
        !! 这是注释
        ||ads.extra1.com^
        ||ads.extra2.com^
        ||ads.extra3.com^
        ||ads.extra4.com^
    """.trimIndent()

    private fun adblockState(): AdblockState {
        val now = System.currentTimeMillis()
        return AdblockState(
            enabled = true,
            subscriptions = listOf(
                Subscription(
                    id = AdblockCatalog.EASYLIST_ID,
                    url = AdblockCatalog.EASYLIST_URL,
                    title = "EasyList",
                    enabled = true,
                    builtin = true,
                    lastUpdated = now - 2L * 60 * 60 * 1000,
                    ruleCount = 63_219,
                ),
                Subscription(
                    id = "easylist-china",
                    url = "https://easylist-downloads.adblockplus.org/easylistchina.txt",
                    title = "EasyList China",
                    enabled = true,
                    lastUpdated = now - 25L * 60 * 60 * 1000,
                    ruleCount = 5_180,
                ),
                Subscription(
                    id = "mine",
                    url = "https://example.com/rules.txt",
                    title = "我的订阅",
                    enabled = false,
                    lastError = "网络超时",
                ),
            ),
            userRules = sampleRules,
            interval = UpdateInterval.WEEK,
            wifiOnly = true,
        )
    }

    private val adbActions = AdblockScreenActions({}, {}, {}, { _, _ -> }, {}, {}, {}, {}, {})

    private fun themes(stub: String, body: (Theme) -> Unit) {
        Theme.entries.forEach { theme ->
            body(theme)
        }
    }

    @Test fun s240a() = s50(Theme.LIGHT)
    @Test fun s240b() = s50(Theme.DARK)
    @Test fun s240c() = s50(Theme.GLASS)
    @Test fun s240d() = s50b(Theme.LIGHT)
    @Test fun s240e() = s50b(Theme.DARK)
    @Test fun s240f() = s50b(Theme.GLASS)
    @Test fun s240g() = s51(Theme.LIGHT)
    @Test fun s240h() = s51(Theme.DARK)
    @Test fun s240i() = s51(Theme.GLASS)
    @Test fun s240j() = s52(Theme.LIGHT)
    @Test fun s240k() = s52(Theme.DARK)
    @Test fun s240l() = s52(Theme.GLASS)
    @Test fun s240m() = s52b(Theme.LIGHT)
    @Test fun s240n() = s52b(Theme.DARK)
    @Test fun s240o() = s52b(Theme.GLASS)
    @Test fun s240p() = s53(Theme.LIGHT)
    @Test fun s240q() = s53(Theme.DARK)
    @Test fun s240r() = s53(Theme.GLASS)
    @Test fun s240s() = s54(Theme.LIGHT)
    @Test fun s240t() = s54(Theme.DARK)
    @Test fun s240u() = s54(Theme.GLASS)
    @Test fun s240v() = s54b(Theme.LIGHT)
    @Test fun s240w() = s54b(Theme.DARK)
    @Test fun s240x() = s54b(Theme.GLASS)
    @Test fun s240y() = s55(Theme.LIGHT, "3")
    @Test fun s240z() = s55(Theme.DARK, "3")
    @Test fun s241a() = s55(Theme.GLASS, "3")
    @Test fun s241b() = s55b(Theme.LIGHT)
    @Test fun s241c() = s55b(Theme.DARK)
    @Test fun s241d() = s55b(Theme.GLASS)

    private fun s50(theme: Theme) {
        val model = ContextMenus.build(imageHit(), imageSearchAvailable = true, pipAvailable = true)
        val preview = posterImage()
        val backdrop = pageBackdrop(theme.dark)
        shot("240-v039-50-image-preview-${theme.tag}-渲染截图", theme) {
            ContextMenuOverlay(
                model, {}, {},
                backdrop = backdrop,
                imagePreview = preview,
                previewBytes = (1.2 * 1024 * 1024).toLong(),
                glass = theme.glass,
            )
        }
    }

    private fun s50b(theme: Theme) {
        val model = ContextMenus.build(videoHit(), imageSearchAvailable = true, pipAvailable = true)
        val preview = videoPoster()
        val backdrop = pageBackdrop(theme.dark)
        shot("240-v039-50b-video-preview-${theme.tag}-渲染截图", theme) {
            ContextMenuOverlay(
                model, {}, {},
                backdrop = backdrop,
                imagePreview = preview,
                glass = theme.glass,
            )
        }
    }

    private fun s51(theme: Theme) {
        shot("240-v039-51-source-${theme.tag}-渲染截图", theme) {
            ViewSourceScreen(sampleSource, onBack = {}, onWallpaper = theme.glass)
        }
    }

    private fun s52(theme: Theme) {
        shot("240-v039-52-adblock-${theme.tag}-渲染截图", theme) {
            AdblockSettingsPage(
                state = adblockState(),
                todayBlocked = 1_284,
                pageBlocked = 3,
                actions = adbActions,
                onBack = {},
                onWallpaper = theme.glass,
            )
        }
    }

    private fun s52b(theme: Theme) {
        shot("240-v039-52b-rules-${theme.tag}-渲染截图", theme) {
            CustomRulesPage(text = sampleRules, onChange = {}, onBack = {}, onWallpaper = theme.glass)
        }
    }

    private fun s53(theme: Theme) {
        shot("240-v039-53-download-dir-${theme.tag}-渲染截图", theme) {
            Box(Modifier.fillMaxSize()) {
                DownloadSettingsPage(
                    settings = BrowserSettings(),
                    onPickLocation = {},
                    onNotify = {},
                    onBack = {},
                    onWallpaper = theme.glass,
                )
                DownloadDirSheet(customTreeUri = null, onDefault = {}, onOther = {}, onDismiss = {})
            }
        }
    }

    private fun s54(theme: Theme) {
        shot("240-v039-54-privacy-${theme.tag}-渲染截图", theme) {
            PrivacyWebRtcUndoPage(
                adblockOn = true,
                siteProtectionOn = true,
                blockWebRtc = true,
                onWebRtc = {},
                promptUndo = true,
                onUndo = {},
                onAdblock = {},
                onSiteProtection = {},
                onVault = {},
                onBack = {},
                onWallpaper = theme.glass,
                undoPreview = true,
            )
        }
    }

    private fun s54b(theme: Theme) {
        shot("240-v039-54b-undo-bar-${theme.tag}-渲染截图", theme) {
            Box(Modifier.fillMaxSize()) {
                FakePage(
                    theme.dark,
                    theme.glass,
                    barColor = if (theme.dark) Color(0xFF28405F) else Color(0xFFDCEBFF),
                )
                TabUndoBar(
                    message = "已关闭「知乎 - 有问题…」",
                    key = "preview-54b",
                    url = "https://www.zhihu.com/",
                    title = "知乎",
                    onUndo = {},
                    onTimeout = {},
                    progressOverride = 0.6f,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
    }

    private fun s55(theme: Theme, badge: String) {
        shot("240-v039-55-menu-badge-${theme.tag}-渲染截图", theme) {
            Box(Modifier.fillMaxSize()) {
                FakePage(theme.dark, theme.glass)
                MainMenuSheet(
                    mainMenuCells(
                        MainMenuState(
                            isIncognito = false,
                            desktopMode = false,
                            siteProtection = true,
                            hasPage = true,
                            include039Cells = true,
                            httpPage = true,
                            adblockBadge = badge,
                        ),
                        MainMenuActions(),
                    ),
                    onDismiss = {},
                    host = "www.zhihu.com",
                )
            }
        }
    }

    private fun s55b(theme: Theme) {
        shot("240-v039-55b-menu-downloading-${theme.tag}-渲染截图", theme) {
            Box(Modifier.fillMaxSize()) {
                FakePage(theme.dark, theme.glass)
                MainMenuSheet(
                    mainMenuCells(
                        MainMenuState(
                            isIncognito = false,
                            desktopMode = false,
                            siteProtection = true,
                            hasPage = true,
                            include039Cells = true,
                            httpPage = true,
                            adblockBadge = AdblockCatalog.MENU_DOWNLOADING,
                        ),
                        MainMenuActions(),
                    ),
                    onDismiss = {},
                    host = "www.zhihu.com",
                )
            }
        }
    }

    companion object {
        private const val SOURCE_HTML = "<!DOCTYPE html>\n" +
            "<html lang=\"zh-CN\">\n" +
            "  <head>\n" +
            "    <meta charset=\"utf-8\">\n" +
            "    <title>落月浏览器</title>\n" +
            "    <link rel=\"icon\" href=\"/favicon.ico\">\n" +
            "    <script src=\"/app.js\" defer></script>\n" +
            "  </head>\n" +
            "  <body class=\"home\">\n" +
            "    <!-- 主页 -->\n" +
            "    <div id=\"app\">\n" +
            "      <h1>落月</h1>\n" +
            "      <a href=\"https://github.com\">\n" +
            "        GitHub\n" +
            "      </a>\n" +
            "    </div>\n" +
            "  </body>\n" +
            "</html>"
    }
}
