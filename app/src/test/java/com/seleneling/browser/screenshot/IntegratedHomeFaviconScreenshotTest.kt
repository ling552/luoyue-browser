package com.seleneling.browser.screenshot

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import com.seleneling.browser.data.Bookmark
import com.seleneling.browser.ui.chrome.CapsuleActions
import com.seleneling.browser.ui.chrome.CapsuleState
import com.seleneling.browser.ui.chrome.Security
import com.seleneling.browser.ui.chrome.TopCompactToolbar
import com.seleneling.browser.ui.chrome.WebChromeScaffold
import com.seleneling.browser.ui.components.FaviconLoader
import com.seleneling.browser.ui.components.LocalFaviconLoader
import com.seleneling.browser.ui.components.topBarInset
import com.seleneling.browser.ui.glass.ProvideGlass
import com.seleneling.browser.ui.glass.WallpaperLayer
import com.seleneling.browser.ui.glass.rememberWallpaperBackdrop
import com.seleneling.browser.ui.home.FavoritesHome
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
import java.net.URI

/**
 * 整合验收截图 143–145：使用当前生产组件合成「正式主页 logo + 顶部紧凑工具栏 + 五列收藏」。
 *
 * 限制（必须按此理解，不能当作真机/模拟器或真实网络证据）：
 * - Robolectric + Compose 在电脑上渲染，不是真机或模拟器实测；
 * - 图标来自测试资源离线 fixture（GitHub / Wikipedia / MDN / 知乎转 PNG），其余书签走首字母回退；
 * - 不访问网络，也不走 FaviconRepository 真实抓取与磁盘缓存；
 * - 知乎 fixture 由 ICO 转 PNG，不能证明 ICO 容器可解码；
 * - 顶部工具栏与主页 logo 是生产 Compose 组件，但手势手感、WebView、真实 favicon 网络均未在此验证。
 *
 * 140–142 只覆盖收藏网格（外加旧底栏夹具），不能代替本页的完整主页合成。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xxhdpi")
class IntegratedHomeFaviconScreenshotTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val dir = File(System.getProperty("screenshot.dir") ?: "build/impl-screenshots").apply { mkdirs() }
    private val mist = WallpaperChoice.Preset(WallpaperPresets.all.first())
    private val favorites = listOf(
        Bookmark(1, "知乎", "https://www.zhihu.com/", isFavorite = true, tileColor = 0xFF0A84D0),
        Bookmark(2, "GitHub", "https://github.com/", isFavorite = true, tileColor = 0xFF24292F),
        Bookmark(3, "哔哩哔哩", "https://www.bilibili.com/", isFavorite = true, tileColor = 0xFFFB7299),
        Bookmark(4, "微博", "https://weibo.com/", isFavorite = true, tileColor = 0xFFE6312E),
        Bookmark(5, "维基百科", "https://zh.wikipedia.org/", isFavorite = true, tileColor = 0xFF202122),
        Bookmark(6, "MDN", "https://developer.mozilla.org/zh-CN/", isFavorite = true, tileColor = 0xFF00897B),
        Bookmark(7, "少数派", "https://sspai.com/", isFavorite = true, tileColor = 0xFFD7322B),
        Bookmark(8, "豆瓣", "https://www.douban.com/", isFavorite = true, tileColor = 0xFF007722),
    )
    private val fixtures = mapOf(
        "www.zhihu.com" to "zhihu.png",
        "github.com" to "github.png",
        "zh.wikipedia.org" to "wikipedia.png",
        "developer.mozilla.org" to "mdn.png",
    )
    private val offlineLoader = FaviconLoader { url ->
        val host = runCatching { URI(url).host }.getOrNull()
        fixtures[host]?.let { name ->
            javaClass.getResourceAsStream("/favicons/$name")?.use { it.readBytes() }
        }
    }
    private val noop = {}
    private val actions = CapsuleActions(noop, noop, noop, noop, noop, noop, noop, noop, noop)

    private fun applyStatusAndNavInsets() {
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
    private fun StatusBarMock(dark: Boolean) {
        val ink = if (dark) Color(0xFFE8EAEE) else Color(0xFF1F2430)
        Box(Modifier.fillMaxWidth().height(24.dp).padding(horizontal = 18.dp)) {
            Box(Modifier.align(Alignment.CenterStart).size(30.dp, 8.dp).background(ink.copy(alpha = 0.35f), RoundedCornerShape(4.dp)))
            Text("9:41", color = ink, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Center))
            Row(Modifier.align(Alignment.CenterEnd), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(12.dp, 9.dp).background(ink.copy(alpha = 0.7f), RoundedCornerShape(2.dp)))
                Spacer(Modifier.width(5.dp))
                Box(Modifier.size(20.dp, 10.dp).border(1.dp, ink.copy(alpha = 0.7f), RoundedCornerShape(3.dp)).padding(2.dp)) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(0.7f).background(ink.copy(alpha = 0.7f), RoundedCornerShape(1.dp)))
                }
            }
        }
    }

    @Composable
    private fun IntegratedHome(glass: Boolean) {
        var root by remember { mutableStateOf(Size.Zero) }
        val wallpaperGlass by rememberWallpaperBackdrop(mist, null, root)
        val statusDp = topBarInset()
        val wallpaper = if (glass) mist else WallpaperChoice.None
        ProvideGlass(glass, if (glass) wallpaperGlass else null, root) {
            Box(Modifier.fillMaxSize().background(LyBackground).onSizeChanged { root = it.toSize() }) {
                if (glass) WallpaperLayer(mist, null, Modifier.fillMaxSize())
                CompositionLocalProvider(LocalFaviconLoader provides offlineLoader) {
                    WebChromeScaffold(
                        atTop = true, webVisible = false, collapse = 0f, reserveCollapsed = false,
                        pageKeyboard = false, showChrome = true,
                        stripFill = { _, _, _ -> }, page = {},
                        middle = { chromeTop, _ ->
                            FavoritesHome(
                                favorites, false, wallpaper !is WallpaperChoice.None, {},
                                PaddingValues(top = (chromeTop - statusDp).coerceAtLeast(0.dp) + 8.dp, bottom = 28.dp),
                            )
                        },
                        chrome = {
                            TopCompactToolbar(
                                CapsuleState(
                                    "", Security.NONE, false,
                                    canBack = false, canForward = false, canShare = false,
                                    tabCount = 4, homeSelected = true, isIncognito = false,
                                ),
                                actions,
                                tint = null,
                            )
                        },
                    )
                }
            }
        }
    }

    private fun shot(name: String, dark: Boolean, glass: Boolean) {
        rule.activityRule.scenario.onActivity { WindowCompat.setDecorFitsSystemWindows(it.window, false) }
        rule.setContent {
            LuoyueTheme(dark = dark) {
                Box(Modifier.fillMaxSize()) {
                    IntegratedHome(glass)
                    StatusBarMock(dark)
                }
            }
        }
        applyStatusAndNavInsets()
        repeat(3) { rule.waitForIdle(); Thread.sleep(300) }
        applyStatusAndNavInsets()
        repeat(5) { rule.waitForIdle(); Thread.sleep(200) }
        rule.onRoot().captureRoboImage(File(dir, "$name.png").absolutePath)
    }

    @Test fun s143_integratedLight() = shot("143-home-integrated-favicons-light", dark = false, glass = false)

    @Test fun s144_integratedDark() = shot("144-home-integrated-favicons-dark", dark = true, glass = false)

    @Test fun s145_integratedGlass() = shot("145-home-integrated-favicons-glass", dark = false, glass = true)
}
