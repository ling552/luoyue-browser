package com.seleneling.browser.ui.wallpaper

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.seleneling.browser.data.Bookmark
import com.seleneling.browser.ui.components.FaviconLoader
import com.seleneling.browser.ui.components.LocalFaviconLoader
import com.seleneling.browser.ui.components.LocalFaviconLoadingEnabled
import com.seleneling.browser.ui.components.LocalFaviconNetworkEnabled
import com.seleneling.browser.ui.components.SiteIcon
import com.seleneling.browser.ui.theme.LuoyueTheme
import com.seleneling.browser.wallpaper.WallpaperChoice
import com.seleneling.browser.wallpaper.WallpaperPresets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * 壁纸预览的 favicon 隐私边界。
 *
 * 预览不依赖路由是否隐身：它必须在自己的 Compose 子树里硬关闭图标加载，
 * 即使测试注入一个具备联网能力的 loader，也不能被调用；同时保留字母兜底、
 * 主题壁纸和底部「取消/应用」预览。
 *
 * 机制：SiteIcon 在调用注入 loader 或 FaviconRepository.from(context) 之前
 * 先检查 LocalFaviconLoadingEnabled 与 LocalFaviconNetworkEnabled；任一为 false
 * 即直接返回。因此本测试同时断言 loader 次数为 0，且 cacheDir/favicons
 * 无新建目录或文件写入（仓库磁盘缓存路径）。这不是真实网络探测。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xxhdpi")
class WallpaperPreviewPrivacyTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val favorites = listOf(
        Bookmark(1, "GitHub", "https://github.com/", isFavorite = true),
        Bookmark(2, "示例站点", "https://example.com/", isFavorite = true),
    )

    /** 记录调用次数；一旦被调用，latch 立即释放，测试可稳定判失败。 */
    private class CountingLoader : FaviconLoader {
        val calls = AtomicInteger()
        val invoked = CountDownLatch(1)
        override suspend fun load(pageUrl: String): ByteArray? {
            calls.incrementAndGet()
            invoked.countDown()
            return null
        }
    }


    private fun faviconCacheDir(): File = File(rule.activity.applicationContext.cacheDir, "favicons")

    private data class CacheSnapshot(val exists: Boolean, val files: Map<String, Pair<Long, Long>>)

    private fun snapshotCache(): CacheSnapshot {
        val dir = faviconCacheDir()
        if (!dir.exists()) return CacheSnapshot(false, emptyMap())
        val files = dir.walkTopDown().filter { it.isFile }.associate { f ->
            f.relativeTo(dir).path to (f.length() to f.lastModified())
        }
        return CacheSnapshot(true, files)
    }

    private fun assertCacheUntouched(before: CacheSnapshot) {
        val after = snapshotCache()
        assertEquals("关闭加载后不应新建持久 favicon 缓存目录", before.exists, after.exists)
        assertEquals("关闭加载后不应读写持久 favicon 缓存文件", before.files, after.files)
    }

    private fun showPreview(loader: CountingLoader, networkEnabled: Boolean) {
        rule.setContent {
            LuoyueTheme {
                CompositionLocalProvider(
                    LocalFaviconLoader provides loader,
                    // true = 普通入口；false = 隐身入口可提供的路由状态。
                    LocalFaviconNetworkEnabled provides networkEnabled,
                ) {
                    WallpaperPreviewScreen(
                        choice = WallpaperChoice.Preset(WallpaperPresets.all.first()),
                        favorites = favorites,
                        onCancel = {},
                        onApply = {},
                    )
                }
            }
        }
        rule.waitForIdle()
    }

    private fun showIcon(loader: CountingLoader, networkEnabled: Boolean, loadingEnabled: Boolean) {
        rule.setContent {
            LuoyueTheme {
                CompositionLocalProvider(
                    LocalFaviconLoader provides loader,
                    LocalFaviconNetworkEnabled provides networkEnabled,
                    LocalFaviconLoadingEnabled provides loadingEnabled,
                ) {
                    SiteIcon(url = "https://github.com/", title = "GitHub", size = 40.dp)
                }
            }
        }
        rule.waitForIdle()
    }

    private fun assertNotLoaded(loader: CountingLoader, cacheBefore: CacheSnapshot) {
        assertFalse(
            "图标加载边界被绕过：loader 在壁纸预览/关闭状态下仍被调用",
            loader.invoked.await(500, TimeUnit.MILLISECONDS),
        )
        assertEquals(0, loader.calls.get())
        assertCacheUntouched(cacheBefore)
    }

    private fun assertPreviewChrome() {
        rule.onNodeWithText("预览 · 晨雾").assertExists()
        rule.onNodeWithText("取消").assertExists()
        rule.onNodeWithText("应用").assertExists()
    }

    @Test fun previewSkipsInjectedLoaderOnNormalEntry() {
        val loader = CountingLoader()
        val cacheBefore = snapshotCache()
        showPreview(loader, networkEnabled = true)
        assertPreviewChrome()
        assertNotLoaded(loader, cacheBefore)
    }

    @Test fun previewSkipsInjectedLoaderOnIncognitoEntry() {
        val loader = CountingLoader()
        val cacheBefore = snapshotCache()
        showPreview(loader, networkEnabled = false)
        assertPreviewChrome()
        assertNotLoaded(loader, cacheBefore)
    }

    @Test fun networkDisabledSkipsInjectedLoader() {
        val loader = CountingLoader()
        val cacheBefore = snapshotCache()
        showIcon(loader, networkEnabled = false, loadingEnabled = true)
        assertNotLoaded(loader, cacheBefore)
    }

    @Test fun hardGateSkipsInjectedLoaderEvenWhenNetworkEnabled() {
        val loader = CountingLoader()
        val cacheBefore = snapshotCache()
        showIcon(loader, networkEnabled = true, loadingEnabled = false)
        assertNotLoaded(loader, cacheBefore)
    }

    /** 正向对照：两侧都开启时 loader 确实可被观察到，排除测试假阴性。 */
    @Test fun injectedLoaderIsObservableWhenEnabled() {
        val loader = CountingLoader()
        showIcon(loader, networkEnabled = true, loadingEnabled = true)
        assertTrue("启用状态下注入 loader 未被调用", loader.invoked.await(2, TimeUnit.SECONDS))
        assertEquals(1, loader.calls.get())
    }
}
