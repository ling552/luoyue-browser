package com.seleneling.browser.screenshot

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import com.github.takahirom.roborazzi.captureRoboImage
import com.seleneling.browser.data.Bookmark
import com.seleneling.browser.ui.chrome.BottomCapsule
import com.seleneling.browser.ui.chrome.CapsuleActions
import com.seleneling.browser.ui.chrome.CapsuleState
import com.seleneling.browser.ui.chrome.Security
import com.seleneling.browser.ui.components.FaviconLoader
import com.seleneling.browser.ui.components.LocalFaviconLoader
import com.seleneling.browser.ui.glass.ProvideGlass
import com.seleneling.browser.ui.glass.WallpaperLayer
import com.seleneling.browser.ui.glass.rememberWallpaperBackdrop
import com.seleneling.browser.ui.glass.rememberWallpaperImage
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
 * 140–142：收藏网格三主题截图（正式主页 logo 随 FavoritesHome 一起出现）。
 * 图标来自测试资源里的离线 fixture（GitHub apple-touch-icon、Wikipedia / 知乎 favicon.ico
 * 无损转 PNG，MDN 原站 PNG）；其余书签走首字兜底；页面不访问网络。
 * 本夹具底部仍使用旧的 BottomCapsule，不包含当前生产顶部工具栏，
 * 不能当作「完整主页（logo + 新工具栏 + 五列收藏）」整合证据；完整合成见 143–145。
 * Robolectric/Compose 渲染，不是真机或模拟器实测。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xxhdpi")
class FaviconScreenshotTest {
    @get:Rule val rule = createComposeRule()

    private val dir = File(System.getProperty("screenshot.dir") ?: "build/impl-screenshots").apply { mkdirs() }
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

    private fun shot(name: String, dark: Boolean = false, glass: Boolean = false, wallpaper: WallpaperChoice = WallpaperChoice.None) {
        rule.setContent {
            LuoyueTheme(dark = dark) {
                Frame(glass, wallpaper) {
                    CompositionLocalProvider(
                        // loader 非空即完全离线；不要再 provide network=false，
                        // 那现在会硬关闭图标加载并让 fixture 截图退回字母兜底。
                        LocalFaviconLoader provides offlineLoader,
                    ) {
                        FavoritesHome(favorites, false, wallpaper !is WallpaperChoice.None, {}, PaddingValues(bottom = 140.dp))
                    }
                    Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp)) {
                        BottomCapsule(
                            CapsuleState(
                                "", Security.NONE, false,
                                canBack = false, canForward = false, canShare = false,
                                tabCount = 4, homeSelected = true, isIncognito = false,
                            ),
                            CapsuleActions(noop, noop, noop, noop, noop, noop, noop, noop, noop),
                            tint = null,
                        )
                    }
                }
            }
        }
        repeat(5) {
            rule.waitForIdle()
            Thread.sleep(200)
        }
        rule.waitForIdle()
        rule.onRoot().captureRoboImage(File(dir, "$name.png").absolutePath)
    }

    @Composable
    private fun Frame(
        glass: Boolean,
        wallpaper: WallpaperChoice,
        content: @Composable BoxScope.() -> Unit,
    ) {
        var root by remember { mutableStateOf(Size.Zero) }
        val loaded by rememberWallpaperImage(wallpaper)
        val backdrop by rememberWallpaperBackdrop(wallpaper, loaded, root)
        ProvideGlass(glass, backdrop, root) {
            Box(Modifier.fillMaxSize().background(LyBackground).onSizeChanged { root = it.toSize() }) {
                if (wallpaper !is WallpaperChoice.None) WallpaperLayer(wallpaper, loaded, Modifier.fillMaxSize())
                content()
            }
        }
    }

    @Test fun s140_faviconLight() = shot("140-home-favorites-favicons-light")

    @Test fun s141_faviconDark() = shot("141-home-favorites-favicons-dark", dark = true)

    @Test fun s142_faviconGlass() = shot(
        "142-home-favorites-favicons-glass",
        glass = true,
        wallpaper = WallpaperChoice.Preset(WallpaperPresets.all.first()),
    )
}
