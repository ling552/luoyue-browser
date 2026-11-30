package com.seleneling.browser.ui.home

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.seleneling.browser.data.Bookmark
import com.seleneling.browser.data.FavoriteTiles
import com.seleneling.browser.ui.components.FaviconLoader
import com.seleneling.browser.ui.components.LocalFaviconLoader
import com.seleneling.browser.ui.components.LocalFaviconNetworkEnabled
import com.seleneling.browser.ui.theme.LuoyueTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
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

    /**
     * 0.3.19：透明 favicon 的透明处不再透出首字兜底的底色（主页收藏格曾透出紫色 0xFF7B4FD0）。
     * 夹具是 32x32 透明 PNG，只在顶部中央有一条不透明红条（渲染后可定位的标记）；
     * 图标中心是透明像素，应透出收藏卡片的白色，而不是 FavoriteTiles.colorFor 的底色。
     */
    private fun transparentFaviconPng(): ByteArray {
        val bmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawRect(8f, 0f, 24f, 8f, Paint().apply { color = android.graphics.Color.RED })
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        return out.toByteArray()
    }

    private class FixtureLoader(val bytes: ByteArray?) : FaviconLoader {
        val invoked = CountDownLatch(1)
        override suspend fun load(pageUrl: String): ByteArray? {
            invoked.countDown()
            return bytes
        }
    }

    @Test fun transparentFaviconDoesNotShowFallbackColor() {
        val bookmark = Bookmark(1, "示例", "https://example.com/", isFavorite = true)
        val loader = FixtureLoader(transparentFaviconPng())
        rule.setContent {
            LuoyueTheme {
                CompositionLocalProvider(
                    LocalFaviconLoader provides loader,
                    LocalFaviconNetworkEnabled provides true,
                ) {
                    FavoritesHome(listOf(bookmark), false, false, {})
                }
            }
        }
        rule.waitForIdle()
        assertTrue("应调用图标 loader", loader.invoked.await(2, TimeUnit.SECONDS))
        // tile Column 有 2dp 内边距，图标顶 = tile 顶 + 2dp；图标 40dp，中心在顶 + 22dp。
        val tile = rule.onNodeWithTag("favorite-tile-1").fetchSemanticsNode().boundsInRoot
        val centerX = tile.center.x
        val iconTop = tile.top + with(rule.density) { 2.dp.toPx() }
        val centerY = iconTop + with(rule.density) { 20.dp.toPx() }
        val markY = iconTop + with(rule.density) { 5.dp.toPx() }
        val fallback = Color(FavoriteTiles.colorFor(bookmark))
        // 等图标真正渲染出来（顶部红条可见）再采样，避免在解码完成前断言。
        val deadline = System.currentTimeMillis() + 10_000
        var rendered = false
        while (System.currentTimeMillis() < deadline && !rendered) {
            rule.waitForIdle()
            val img = rule.onRoot().captureToImage().toPixelMap()
            val p = img[centerX.toInt(), markY.toInt()]
            rendered = p.red > 0.9f && p.green < 0.15f && p.blue < 0.15f
            if (!rendered) Thread.sleep(100)
        }
        assertTrue("透明 favicon 应已渲染（顶部红色标记可见）", rendered)
        val img = rule.onRoot().captureToImage().toPixelMap()
        // 图标中心是透明像素：应透出收藏卡片的白色，而不是首字兜底的底色。
        for (dx in listOf(-8, 0, 8)) for (dy in listOf(-8, 0, 8)) {
            val p = img[(centerX + dx).toInt(), (centerY + dy).toInt()]
            assertNotEquals("透明处不应透出兜底底色", fallback.toArgb(), p.toArgb())
            assertTrue("透明处应透出卡片白色，实际 $p", p.red > 0.95f && p.green > 0.95f && p.blue > 0.95f)
        }
    }

    /** 0.3.19：无图时首字字母兜底仍画底色（底色只是从 tile 移进了 SiteIcon 的无图分支）。 */
    @Test fun letterFallbackStillShowsFallbackColor() {
        val bookmark = Bookmark(1, "示例", "https://example.com/", isFavorite = true)
        val loader = FixtureLoader(null)
        rule.setContent {
            LuoyueTheme {
                CompositionLocalProvider(
                    LocalFaviconLoader provides loader,
                    LocalFaviconNetworkEnabled provides true,
                ) {
                    FavoritesHome(listOf(bookmark), false, false, {})
                }
            }
        }
        rule.waitForIdle()
        assertTrue("应调用图标 loader", loader.invoked.await(2, TimeUnit.SECONDS))
        val tile = rule.onNodeWithTag("favorite-tile-1").fetchSemanticsNode().boundsInRoot
        val centerX = tile.center.x
        val centerY = tile.top + with(rule.density) { 22.dp.toPx() }
        val fallback = Color(FavoriteTiles.colorFor(bookmark))
        rule.waitForIdle()
        Thread.sleep(300)
        val img = rule.onRoot().captureToImage().toPixelMap()
        // 首字是白字，中心区域除字形外应是底色：至少一个采样点接近底色。
        var found = false
        for (dx in listOf(-10, -5, 0, 5, 10)) for (dy in listOf(-10, -5, 0, 5, 10)) {
            val p = img[(centerX + dx).toInt(), (centerY + dy).toInt()]
            if (kotlin.math.abs(p.red - fallback.red) < 0.06f &&
                kotlin.math.abs(p.green - fallback.green) < 0.06f &&
                kotlin.math.abs(p.blue - fallback.blue) < 0.06f) found = true
        }
        assertTrue("无图时首字兜底应画底色", found)
    }
}
