package com.seleneling.browser.ui.home

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.seleneling.browser.data.Bookmark
import com.seleneling.browser.ui.components.FaviconLoader
import com.seleneling.browser.ui.components.LocalFaviconLoader
import com.seleneling.browser.ui.components.LocalFaviconNetworkEnabled
import com.seleneling.browser.ui.theme.LuoyueTheme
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
 * 普通 / 无痕主页的站点图标隔离。
 *
 * FavoritesHome 按 isIncognito 提供 LocalFaviconNetworkEnabled = !isIncognito。
 * SiteIcon 在该开关为 false 时，于调用注入 loader 或 FaviconRepository.from 之前返回，
 * 因此无痕主页既不访问网络，也不读写 cacheDir/favicons。
 * 这不是真机 WebView / 真实网络验证。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xxhdpi")
class FavoritesFaviconIsolationTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val favorites = listOf(
        Bookmark(1, "GitHub", "https://github.com/", isFavorite = true),
        Bookmark(2, "示例站点", "https://example.com/", isFavorite = true),
    )

    private class CountingLoader : FaviconLoader {
        val calls = AtomicInteger()
        val invoked = CountDownLatch(1)
        override suspend fun load(pageUrl: String): ByteArray? {
            calls.incrementAndGet()
            invoked.countDown()
            return null
        }
    }

    private data class CacheSnapshot(val exists: Boolean, val files: Map<String, Pair<Long, Long>>)

    private fun faviconCacheDir(): File = File(rule.activity.applicationContext.cacheDir, "favicons")

    private fun snapshotCache(): CacheSnapshot {
        val dir = faviconCacheDir()
        if (!dir.exists()) return CacheSnapshot(false, emptyMap())
        val files = dir.walkTopDown().filter { it.isFile }.associate { f ->
            f.relativeTo(dir).path to (f.length() to f.lastModified())
        }
        return CacheSnapshot(true, files)
    }

    private fun showHome(loader: CountingLoader, incognito: Boolean, parentNetworkEnabled: Boolean = true) {
        rule.setContent {
            LuoyueTheme {
                CompositionLocalProvider(
                    LocalFaviconLoader provides loader,
                    // 即使父级误开网络，主页仍应按 isIncognito 自己关断。
                    LocalFaviconNetworkEnabled provides parentNetworkEnabled,
                ) {
                    FavoritesHome(favorites, incognito, false, {})
                }
            }
        }
        rule.waitForIdle()
    }

    @Test fun incognitoHomeSkipsLoaderAndPersistentCache() {
        val loader = CountingLoader()
        val cacheBefore = snapshotCache()
        showHome(loader, incognito = true, parentNetworkEnabled = true)
        rule.onNodeWithText("落月隐身").assertExists()
        assertFalse("无痕主页不应调用图标 loader", loader.invoked.await(500, TimeUnit.MILLISECONDS))
        assertEquals(0, loader.calls.get())
        assertEquals(cacheBefore.exists, snapshotCache().exists)
        assertEquals(cacheBefore.files, snapshotCache().files)
    }

    @Test fun normalHomeInvokesInjectedLoader() {
        val loader = CountingLoader()
        showHome(loader, incognito = false, parentNetworkEnabled = true)
        rule.onNodeWithText("落月").assertExists()
        assertTrue("普通主页应能观察到注入的离线 loader", loader.invoked.await(2, TimeUnit.SECONDS))
        assertEquals(2, loader.calls.get())
    }
}
