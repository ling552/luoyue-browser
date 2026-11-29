package com.seleneling.browser.screenshot

import androidx.activity.ComponentActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.github.takahirom.roborazzi.captureRoboImage
import com.seleneling.browser.data.Bookmark
import com.seleneling.browser.data.FavoriteTiles
import com.seleneling.browser.data.HistoryEntry
import com.seleneling.browser.data.ReadingListItem
import com.seleneling.browser.download.DownloadItem
import com.seleneling.browser.download.DownloadStatus
import com.seleneling.browser.ui.components.UndoBar
import com.seleneling.browser.ui.glass.ProvideGlass
import com.seleneling.browser.ui.glass.WallpaperLayer
import com.seleneling.browser.ui.glass.rememberWallpaperBackdrop
import com.seleneling.browser.ui.glass.rememberWallpaperImage
import com.seleneling.browser.ui.pages.BookmarksPage
import com.seleneling.browser.ui.pages.DownloadsPage
import com.seleneling.browser.ui.pages.HistoryPage
import com.seleneling.browser.ui.pages.ReadingListPage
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
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * 0.2.7 资料页底部安全区：长列表滚到最底，最后一行必须完整露在红带（导航栏）上方。
 * inset 模拟沿用开发 [InsetsScreenshotTest] 的做法（三键 48dp / 手势条 20dp，红带 = 实际读到的 navigationBars）。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xxhdpi")
class LibraryInsetsScreenshotTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val dir = File(System.getProperty("screenshot.dir") ?: "build/impl-screenshots").apply { mkdirs() }
    private val mist = WallpaperChoice.Preset(WallpaperPresets.all.first())
    private val now = ZonedDateTime.of(2026, 11, 11, 15, 30, 0, 0, ZoneId.of("Asia/Shanghai")).toInstant().toEpochMilli()

    private enum class Nav(val label: String, val status: Int, val nav: Int, val tappable: Int, val mandatory: Int, val gestures: Int) {
        THREE_BUTTON("三键导航 48dp", 24, 48, 48, 48, 48),
        GESTURE("手势导航 20dp", 24, 20, 0, 20, 32),
    }

    private fun applyInsets(nav: Nav) {
        rule.activityRule.scenario.onActivity { a ->
            val d = a.resources.displayMetrics.density
            fun px(v: Int) = (v * d).toInt()
            val b = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, px(nav.status), 0, 0))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, px(nav.nav)))
                .setInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, px(nav.nav)))
                .setInsets(WindowInsetsCompat.Type.tappableElement(), Insets.of(0, px(nav.status), 0, px(nav.tappable)))
                .setInsets(WindowInsetsCompat.Type.mandatorySystemGestures(), Insets.of(0, px(nav.status), 0, px(nav.mandatory)))
                .setInsets(WindowInsetsCompat.Type.systemGestures(), Insets.of(px(16), px(nav.status), px(16), px(nav.gestures)))
            ViewCompat.dispatchApplyWindowInsets(a.window.decorView, b.build())
        }
    }

    /** 滚到最底：多次上滑直到列表停住（[scroll] = 0 时不滚，用于短列表）。 */
    private fun bottomShot(name: String, nav: Nav, scroll: Int = 12, content: @Composable () -> Unit) {
        rule.activityRule.scenario.onActivity { WindowCompat.setDecorFitsSystemWindows(it.window, false) }
        rule.setContent { LuoyueTheme { Box(Modifier.fillMaxSize()) { content(); BarsOverlay(nav) } } }
        applyInsets(nav)
        repeat(3) { rule.waitForIdle(); Thread.sleep(300) }
        applyInsets(nav)
        repeat(scroll) { rule.onRoot().performTouchInput { swipeUp() }; rule.waitForIdle() }
        repeat(3) { rule.waitForIdle(); Thread.sleep(300) }
        rule.onRoot().captureRoboImage(File(dir, "$name.png").absolutePath)
    }

    @Composable
    private fun BarsOverlay(nav: Nav) {
        val navH = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val statusH = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val d = LocalDensity.current
        Canvas(Modifier.fillMaxSize()) {
            val n = with(d) { navH.toPx() }
            drawRect(Color(0x66FF1E1E), Offset(0f, size.height - n), Size(size.width, n))
            drawRect(Color(0x4D1E64FF), size = Size(size.width, with(d) { statusH.toPx() }))
        }
        Box(Modifier.fillMaxSize()) {
            Text(
                "${nav.label} · 读到 nav=${navH.value.toInt()}dp status=${statusH.value.toInt()}dp",
                color = Color(0xFFB00020), fontSize = 9.sp,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 2.dp, end = 6.dp),
            )
        }
    }

    @Composable
    private fun Plain(content: @Composable BoxScope.() -> Unit) =
        Box(Modifier.fillMaxSize().background(LyBackground), content = content)

    @Composable
    private fun GlassWallpaper(content: @Composable BoxScope.() -> Unit) {
        var root by remember { mutableStateOf(Size.Zero) }
        val image by rememberWallpaperImage(mist)
        val glass by rememberWallpaperBackdrop(mist, image, root)
        ProvideGlass(true, glass, root) {
            Box(Modifier.fillMaxSize().background(LyBackground).onSizeChanged { root = it.toSize() }) {
                WallpaperLayer(mist, image, Modifier.fillMaxSize())
                content()
            }
        }
    }

    // 长列表：最后一项标题里带「最后一项」，截图里一眼能看出是否完整露出。
    private val bookmarks = FavoriteTiles.defaults + (1..24).map {
        val n = it.toString().padStart(2, '0') // 补零：书签按标题排序，24 才会排在最后
        Bookmark(300L + it, if (it == 24) "书签示例 $n · 最后一项" else "书签示例 $n", "https://site$it.example.com")
    }
    private val history = (1..30).map {
        HistoryEntry("https://h$it.example.com/", if (it == 30) "历史记录 $it · 最后一项" else "历史记录 $it", now - it * 40 * 60_000L, it % 5 + 1)
    }
    private val downloads = (1..18).map {
        DownloadItem(
            id = "d$it", url = "https://example.com/file$it.zip",
            fileName = if (it == 18) "文件 $it · 最后一项.zip" else "文件 $it.zip",
            mimeType = "application/zip", totalBytes = it * 1024L * 1024, downloadedBytes = it * 1024L * 1024,
            status = DownloadStatus.COMPLETED, createdAtEpochMs = now - it * 60_000L,
        )
    }
    private val reading = (1..20).map {
        ReadingListItem("https://r$it.example.com/", if (it == 20) "稍后阅读 $it · 最后一项" else "稍后阅读 $it", now - it * 3_600_000L, isRead = it > 10)
    }

    @Test fun s100() = bottomShot("100-insets-3button-bookmarks-bottom", Nav.THREE_BUTTON) { Plain { BookmarksPage(bookmarks, {}, {}, {}, {}) } }
    @Test fun s101() = bottomShot("101-insets-gesture-bookmarks-bottom", Nav.GESTURE) { Plain { BookmarksPage(bookmarks, {}, {}, {}, {}) } }
    @Test fun s102() = bottomShot("102-insets-3button-history-bottom", Nav.THREE_BUTTON) { Plain { HistoryPage(history, {}, {}, {}, {}, now = now) } }
    @Test fun s103() = bottomShot("103-insets-gesture-history-bottom", Nav.GESTURE) { Plain { HistoryPage(history, {}, {}, {}, {}, now = now) } }
    @Test fun s104() = bottomShot("104-insets-3button-downloads-bottom", Nav.THREE_BUTTON) { Plain { DownloadsPage(downloads, {}, autoRefresh = false) } }
    @Test fun s105() = bottomShot("105-insets-gesture-downloads-bottom", Nav.GESTURE) { Plain { DownloadsPage(downloads, {}, autoRefresh = false) } }
    @Test fun s106() = bottomShot("106-insets-3button-reading-list-bottom", Nav.THREE_BUTTON) { Plain { ReadingListPage(reading, {}, {}, { _, _ -> }, {}) } }
    @Test fun s107() = bottomShot("107-insets-gesture-reading-list-bottom", Nav.GESTURE) { Plain { ReadingListPage(reading, {}, {}, { _, _ -> }, {}) } }
    @Test fun s108() = bottomShot("108-insets-3button-glass-bookmarks-bottom", Nav.THREE_BUTTON) { GlassWallpaper { BookmarksPage(bookmarks, {}, {}, {}, {}) } }
    @Test fun s109() = bottomShot("109-insets-gesture-glass-history-bottom", Nav.GESTURE) { GlassWallpaper { HistoryPage(history, {}, {}, {}, {}, now = now) } }

    // —— 0.2.7：短列表（iOS 分组式，卡片在最后一行 + 16dp 处结束）与撤销条让位 ——
    private val shortBookmarks = listOf(
        Bookmark(401, "落月开发文档", "https://dev.example.com/docs", isFavorite = true),
        Bookmark(402, "设计稿", "https://design.example.com/mocks"),
        Bookmark(403, "稍后阅读", "https://article.example.com/post"),
    )

    @Test fun s110() = bottomShot("110-short-bookmarks", Nav.THREE_BUTTON, scroll = 0) { Plain { BookmarksPage(shortBookmarks, {}, {}, {}, {}) } }
    @Test fun s111() = bottomShot("111-short-glass-history", Nav.GESTURE, scroll = 0) {
        GlassWallpaper { HistoryPage(history.take(4), {}, {}, {}, {}, now = now) }
    }
    @Test fun s112() = bottomShot("112-empty-history", Nav.THREE_BUTTON, scroll = 0) { Plain { HistoryPage(emptyList(), {}, {}, {}, {}, now = now) } }
    @Test fun s113() = bottomShot("113-short-bookmarks-search", Nav.GESTURE, scroll = 0) {
        Plain { BookmarksPage(bookmarks, {}, {}, {}, {}, initialQuery = "最后") }
    }
    @Test fun s114() = bottomShot("114-insets-3button-bookmarks-undo-bottom", Nav.THREE_BUTTON) {
        Plain {
            BookmarksPage(bookmarks, {}, {}, {}, {}, previewUndoSpace = true)
            UndoBar("已删除「书签示例 25」", key = 1, onUndo = {}, onTimeout = {},
                modifier = Modifier.align(Alignment.BottomCenter), progressOverride = 0.6f)
        }
    }
    @Test fun s115() = bottomShot("115-short-reading-list-glass", Nav.THREE_BUTTON, scroll = 0) {
        GlassWallpaper { ReadingListPage(reading.take(3), {}, {}, { _, _ -> }, {}) }
    }
}
