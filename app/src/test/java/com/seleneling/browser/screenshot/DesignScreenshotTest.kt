package com.seleneling.browser.screenshot

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import com.github.takahirom.roborazzi.captureRoboImage
import com.seleneling.browser.data.Bookmark
import com.seleneling.browser.data.BookmarkFolder
import com.seleneling.browser.data.BookmarkTree
import com.seleneling.browser.data.FavoriteTiles
import com.seleneling.browser.data.HistoryEntry
import com.seleneling.browser.data.ReadingListItem
import com.seleneling.browser.data.SuggestionEngine
import com.seleneling.browser.download.DownloadItem
import com.seleneling.browser.download.DownloadStatus
import com.seleneling.browser.settings.BrowserSettings
import com.seleneling.browser.ui.chrome.BottomCapsule
import com.seleneling.browser.ui.chrome.CapsuleActions
import com.seleneling.browser.ui.chrome.CapsuleState
import com.seleneling.browser.ui.chrome.EditingCapsule
import com.seleneling.browser.ui.chrome.Security
import com.seleneling.browser.ui.chrome.SuggestionCard
import com.seleneling.browser.ui.glass.GlassBackdrop
import com.seleneling.browser.ui.glass.ProvideGlass
import com.seleneling.browser.ui.glass.WallpaperLayer
import com.seleneling.browser.ui.glass.rememberWallpaperBackdrop
import com.seleneling.browser.ui.glass.rememberWallpaperImage
import com.seleneling.browser.ui.glass.blurredImageBackdrop
import com.seleneling.browser.ui.glass.blurInPlace
import com.seleneling.browser.ui.glass.BACKDROP_DOWNSCALE
import com.seleneling.browser.ui.chrome.EditingPanel
import com.seleneling.browser.ui.tabs.TabOverview
import com.seleneling.browser.ui.scripts.ScriptListScreen
import com.seleneling.browser.ui.components.UndoBar
import com.seleneling.browser.tab.BrowserTab
import com.seleneling.browser.script.InstalledScript
import com.seleneling.browser.script.UserScriptParser
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.graphics.Canvas as GCanvas
import androidx.compose.ui.graphics.toArgb
import com.seleneling.browser.tab.TabGroup
import com.seleneling.browser.tab.TabGroupPalette
import com.seleneling.browser.ui.home.FavoritesHome
import com.seleneling.browser.ui.hub.QuickHubScreen
import com.seleneling.browser.ui.menu.MainMenuActions
import com.seleneling.browser.ui.menu.MainMenuSheet
import com.seleneling.browser.ui.menu.MainMenuState
import com.seleneling.browser.ui.menu.mainMenuCells
import com.seleneling.browser.ui.pages.BookmarksPage
import com.seleneling.browser.ui.pages.DeleteFolderSheet
import com.seleneling.browser.ui.pages.DownloadsPage
import com.seleneling.browser.ui.pages.FolderNameSheet
import com.seleneling.browser.ui.pages.FrequentPage
import com.seleneling.browser.ui.pages.HistoryPage
import com.seleneling.browser.ui.pages.MoveToFolderSheet
import com.seleneling.browser.ui.pages.ReadingListPage
import com.seleneling.browser.ui.pages.RecentPage
import com.seleneling.browser.ui.settings.SettingsActions
import com.seleneling.browser.ui.settings.SettingsOption
import com.seleneling.browser.ui.settings.SettingsOptionSheet
import com.seleneling.browser.ui.settings.SettingsScreen
import com.seleneling.browser.ui.theme.LuoyueTheme
import com.seleneling.browser.ui.theme.LyBackground
import com.seleneling.browser.ui.wallpaper.WallpaperPickerScreen
import com.seleneling.browser.ui.wallpaper.WallpaperPreviewScreen
import com.seleneling.browser.wallpaper.WallpaperChoice
import com.seleneling.browser.wallpaper.WallpaperPresets
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** 实现截图（Robolectric 原生图形渲染），输出到 design-mocks/impl-screenshots/，用于和设计稿对照。 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xxhdpi")
class DesignScreenshotTest {
    @get:Rule val rule = createComposeRule()

    private val dir = File(System.getProperty("screenshot.dir") ?: "build/impl-screenshots").apply { mkdirs() }
    private val mist = WallpaperChoice.Preset(WallpaperPresets.all.first())
    private val favorites = FavoriteTiles.defaults
    private val noop = {}
    private val now = java.time.ZonedDateTime.of(2026, 11, 11, 15, 30, 0, 0, java.time.ZoneId.of("Asia/Shanghai"))
        .toInstant().toEpochMilli()
    private val libraryFolders = listOf(
        BookmarkFolder(1, "工作"),
        BookmarkFolder(2, "项目", parentId = 1),
        BookmarkFolder(3, "设计资源", parentId = 1),
        BookmarkFolder(4, "个人"),
        BookmarkFolder(5, "归档", parentId = 2),
    )
    private val libraryBookmarks = favorites + listOf(
        Bookmark(101, "落月开发文档", "https://dev.example.com/docs", isFavorite = true, folderId = 2),
        Bookmark(102, "设计稿", "https://design.example.com/mocks", folderId = 3),
        Bookmark(103, "稍后阅读", "https://article.example.com/post", folderId = 4),
        Bookmark(104, "落月更新日志", "https://dev.example.com/changelog", folderId = 2),
        Bookmark(105, "Material Symbols 图标库", "https://fonts.google.com/icons", folderId = 3),
        Bookmark(106, "旅行计划", "https://trip.example.com", folderId = 4),
    )
    private val libraryHistory = listOf(
        HistoryEntry("https://example.com/docs", "落月文档", now - 20 * 60_000L, 5),
        HistoryEntry("https://github.com/", "GitHub", now - 2 * 60 * 60_000L, 12),
        HistoryEntry("https://news.test/", "今日新闻", now - 26 * 60 * 60_000L, 3),
        HistoryEntry("https://sspai.com/", "少数派", now - 30 * 60 * 60_000L, 9),
        HistoryEntry("https://developer.mozilla.org/", "MDN Web Docs", now - 4 * 24 * 60 * 60_000L, 7),
    )
    private val readingList = listOf(
        ReadingListItem("https://sspai.com/post/1", "如何整理你的阅读列表", now - 40 * 60_000L),
        ReadingListItem("https://developer.mozilla.org/docs", "MDN · CSS 容器查询", now - 3 * 60 * 60_000L),
        ReadingListItem("https://example.com/design", "液态玻璃设计笔记", now - 2 * 24 * 60 * 60_000L, isRead = true),
        ReadingListItem("https://news.test/weekly", "本周科技新闻摘要", now - 4 * 24 * 60 * 60_000L, isRead = true),
    )
    private val downloads = listOf(
        DownloadItem(
            id = "d1", url = "https://example.com/luoyue-design.zip", fileName = "落月-设计稿.zip",
            mimeType = "application/zip", totalBytes = 24L * 1024 * 1024,
            downloadedBytes = 11L * 1024 * 1024, status = DownloadStatus.RUNNING,
            createdAtEpochMs = now,
        ),
        DownloadItem(
            id = "d2", url = "https://example.com/photo.jpg", fileName = "旅行照片.jpg",
            mimeType = "image/jpeg", totalBytes = 3L * 1024 * 1024,
            downloadedBytes = 3L * 1024 * 1024, status = DownloadStatus.COMPLETED,
            localUri = "file:/storage/emulated/0/Download/落月/旅行照片.jpg", createdAtEpochMs = now - 60_000L,
        ),
        DownloadItem(
            id = "d3", url = "https://example.com/app.apk", fileName = "安装包.apk",
            mimeType = "application/vnd.android.package-archive", totalBytes = 8L * 1024 * 1024,
            downloadedBytes = 2L * 1024 * 1024, status = DownloadStatus.FAILED,
            failureReason = "网络中断", createdAtEpochMs = now - 120_000L,
        ),
    )

    private fun shot(name: String, dark: Boolean = false, content: @Composable () -> Unit) {
        rule.setContent { LuoyueTheme(dark = dark) { content() } }
        // 壁纸背景源在后台线程预模糊：等它回来再截
        repeat(3) { rule.waitForIdle(); Thread.sleep(300) }
        rule.waitForIdle()
        Thread.sleep(500)
        rule.waitForIdle()
        rule.onRoot().captureRoboImage(File(dir, "$name.png").absolutePath)
    }

    /** 和正式代码一样：网页快照缩小 1/8 再模糊，玻璃只取样这张小图。 */
    private fun blurredPage(w: Int, h: Int, density: Float): ImageBitmap {
        val img = ImageBitmap((w / BACKDROP_DOWNSCALE).coerceAtLeast(1), (h / BACKDROP_DOWNSCALE).coerceAtLeast(1))
        CanvasDrawScope().draw(Density(density / BACKDROP_DOWNSCALE), LayoutDirection.Ltr, GCanvas(img),
            Size(img.width.toFloat(), img.height.toFloat())) { drawFakePage(size) }
        return blurInPlace(img)
    }

    private fun thumb(kind: Int): ImageBitmap {
        val img = ImageBitmap(360, 620)
        CanvasDrawScope().draw(Density(1.4f), LayoutDirection.Ltr, GCanvas(img), Size(360f, 620f)) {
            when (kind) {
                0 -> drawFakePage(size)
                1 -> {
                    drawRect(Color.White, size = size)
                    drawRect(Color(0xFF0084C6), size = Size(size.width, 64f))
                    for (i in 0 until 4) {
                        drawCircle(if (i == 0) Color(0xFF0084C6) else Color(0xFFC8862A), 12f, Offset(34f, 110f + i * 96))
                        drawRoundRect(Color(0xFFECEFF4), Offset(60f, 100f + i * 96), Size(260f, 16f), CornerRadius(4f))
                        drawRoundRect(Color(0xFFECEFF4), Offset(60f, 128f + i * 96), Size(200f, 12f), CornerRadius(4f))
                    }
                }
                else -> {
                    drawRect(Color.White, size = size)
                    drawRect(Color(0xFF24292E), size = Size(size.width, 56f))
                    for (i in 0 until 14) {
                        val c = if (i % 3 == 0) Color(0xFF24292E) else if (i % 2 == 0) Color(0xFF50A05A) else Color(0xFFB4BAC2)
                        drawRoundRect(c, Offset(20f, 90f + i * 30), Size(60f + (i * 37) % 220, 12f), CornerRadius(3f))
                    }
                }
            }
        }
        return img
    }

    @Composable
    private fun Frame(
        glass: Boolean,
        wallpaper: WallpaperChoice = WallpaperChoice.None,
        page: Boolean = false,
        /** 顶部工具栏时网页从工具栏下方开始（正式代码给 WebView 加了同样的上边距）。 */
        pageTop: androidx.compose.ui.unit.Dp = 0.dp,
        /** 和正式代码一样读取预设壁纸图片（57–68 用）；默认 false 时只画渐变底色，其它截图保持不变。 */
        realWallpaper: Boolean = false,
        content: @Composable BoxScope.() -> Unit,
    ) {
        var root by remember { mutableStateOf(Size.Zero) }
        val loaded by rememberWallpaperImage(wallpaper)
        val wallpaperImage = if (realWallpaper) loaded else null
        val wallpaperGlass by rememberWallpaperBackdrop(wallpaper, wallpaperImage, root)
        val pageGlass = remember(root) {
            if (root.width <= 0f) null else blurredImageBackdrop(blurredPage(root.width.toInt(), root.height.toInt(), 2.75f))
        }
        val backdrop = when {
            wallpaper !is WallpaperChoice.None -> wallpaperGlass
            page -> pageGlass
            else -> null
        }
        ProvideGlass(glass, backdrop, root) {
            Box(Modifier.fillMaxSize().background(LyBackground).onSizeChanged { root = it.toSize() }) {
                if (wallpaper !is WallpaperChoice.None) WallpaperLayer(wallpaper, wallpaperImage, Modifier.fillMaxSize())
                if (page) Box(Modifier.fillMaxSize().padding(top = pageTop)) {
                    Canvas(Modifier.fillMaxSize()) { drawFakePage(size) }
                    PageText()
                }
                content()
            }
        }
    }

    @Composable
    private fun PageText() {
        Column(Modifier.padding(start = 24.dp, top = 40.dp)) {
            Text("落月", color = Color(0xFF8A909A), fontSize = 13.sp)
            Spacer(Modifier.height(16.dp))
            Text("页面标题示例", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1F2430))
            Spacer(Modifier.height(8.dp))
            listOf("浅色主题 · Safari 式底部胶囊", "菜单以底部弹层显示", "设置从菜单进入全屏页面").forEach {
                Text(it, fontSize = 16.sp, color = Color(0xFF4B5563))
            }
        }
    }

    private fun DrawScope.drawFakePage(r: Size) {
        drawRect(Color.White, size = r)
        val d = density
        for (i in 0 until 3) {
            drawRoundRect(Color(0xFFECEFF4), Offset(24 * d, (220 + i * 44) * d), Size(r.width - 48 * d, 32 * d), CornerRadius(10 * d))
        }
        drawRoundRect(
            Brush.linearGradient(listOf(Color(0xFF2E5C78), Color(0xFF7DB9B0))),
            Offset(24 * d, r.height - 300 * d), Size(r.width - 48 * d, 260 * d), CornerRadius(14 * d),
        )
    }

    @Composable
    private fun BoxScope.Capsule(host: String, homeSelected: Boolean = false, atTop: Boolean = false, tabs: Int = 4) {
        Box(Modifier.align(if (atTop) Alignment.TopCenter else Alignment.BottomCenter).padding(top = if (atTop) 34.dp else 0.dp, bottom = if (atTop) 0.dp else 16.dp)) {
            val st = CapsuleState(host, if (host.isEmpty()) Security.NONE else Security.SECURE, false,
                canBack = host.isNotEmpty(), canForward = host.isNotEmpty(), canShare = host.isNotEmpty(),
                tabCount = tabs, homeSelected = homeSelected, isIncognito = false)
            val ac = CapsuleActions(noop, noop, noop, noop, noop, noop, noop, noop, noop)
            // 0.2.9：工具栏在顶部时是一行的紧凑工具栏
            if (atTop) com.seleneling.browser.ui.chrome.TopCompactToolbar(st, ac, tint = null)
            else BottomCapsule(st, ac, tint = null, atTop = false)
        }
    }

    @Composable
    private fun Menu() = MainMenuSheet(
        mainMenuCells(
            MainMenuState(isIncognito = false, desktopMode = true, siteProtection = true, hasPage = true),
            MainMenuActions(noop, noop, noop, noop, noop, noop, noop, noop, noop),
        ),
        onDismiss = {},
    )

    @Composable
    private fun BoxScope.Editing(atTop: Boolean = false) {
        val history = listOf(HistoryEntry("https://example.com/docs", "落月 docs", 1, 2))
        val bm = listOf(Bookmark(9, "落月开发文档", "https://dev.example.com"))
        EditingPanel(
            atTop = atTop, baseColor = LyBackground,
            modifier = Modifier.align(if (atTop) Alignment.TopCenter else Alignment.BottomCenter).padding(top = if (atTop) 28.dp else 0.dp),
            suggestions = { SuggestionCard("落月", SuggestionEngine.suggest("落月", history, bm), onPick = {}) },
            capsule = { EditingCapsule(TextFieldValue("落月"), false, {}, {}, {}) },
        )
    }

    private fun demoTabs(): List<BrowserTab> = listOf(
        BrowserTab("t1", "https://example.com/", "页面标题示例", false).apply { showHome = false; thumbnail = thumb(0) },
        BrowserTab("t2", "https://www.zhihu.com/", "知乎", false).apply { showHome = false; thumbnail = thumb(1) },
        BrowserTab("t3", "https://github.com/luoyue/browser", "GitHub", false).apply { showHome = false; thumbnail = thumb(2) },
        BrowserTab("t4", "", "", false),
    )

    private fun demoScripts(): List<InstalledScript> = listOf(
        Triple("知乎净化", "https://www.zhihu.com/*", "隐藏广告与登录墙") to true,
        Triple("GitHub 宽屏", "https://github.com/*", "加宽代码阅读区") to true,
        Triple("B 站播放增强", "https://*.bilibili.com/*", "默认最高画质") to false,
        Triple("夜间阅读", "*://*/*", "深色样式，保护视力") to false,
    ).mapIndexed { i, (t, on) ->
        val src = "// ==UserScript==\n// @name ${t.first}\n// @match ${t.second}\n// @description ${t.third}\n// ==/UserScript==\n"
        InstalledScript("s$i", src, UserScriptParser.parse(src), enabled = on)
    }

    @Composable
    private fun Scripts(glass: Boolean) {
        val list = demoScripts()
        ScriptListScreen(list, BrowserSettings(liquidGlass = glass), true, {}, {}, { _, _ -> }, {}, {}, {}, {}, revealedId = list.last().id)
    }

    private val settingsActions = SettingsActions({}, {}, {}, {}, {})
    private val glassSettings = BrowserSettings(liquidGlass = true)

    @Test fun s01_browse() = shot("01-browse") { Frame(false, page = true) { Capsule("example.com") } }
    @Test fun s02_menu() = shot("02-menu") { Frame(false, page = true) { Capsule("example.com"); Menu() } }
    @Test fun s03_suggest() = shot("03-suggestions") { Frame(false, page = true) { Editing() } }
    @Test fun s04_settings() = shot("04-settings") {
        Frame(false) { SettingsScreen(BrowserSettings(), "晨雾", false, settingsActions) }
    }
    @Test fun s05_option() = shot("05-settings-option") {
        Frame(false) {
            SettingsScreen(BrowserSettings(), "晨雾", false, settingsActions)
            SettingsOptionSheet(SettingsOption.SEARCH_ENGINE, BrowserSettings(), {}, {})
        }
    }
    @Test fun s06_home() = shot("06-home") {
        Frame(false) {
            FavoritesHome(favorites, false, false, {}, PaddingValues(bottom = 140.dp))
            Capsule("")
        }
    }
    @Test fun s07_hub() = shot("07-hub") {
        Frame(false) {
            QuickHubScreen(false, {}, {}, PaddingValues(bottom = 140.dp))
            Capsule("", homeSelected = true)
        }
    }
    @Test fun s08_picker() = shot("08-wallpaper") { Frame(false) { WallpaperPickerScreen(mist, {}, {}, {}) } }
    @Test fun s08b_preview() = shot("08b-wallpaper-preview") { Frame(false) { WallpaperPreviewScreen(mist, favorites, {}, {}) } }
    @Test fun s09_glassBrowse() = shot("09-glass-browse") { Frame(true, page = true) { Capsule("example.com") } }
    @Test fun s10_glassMenu() = shot("10-glass-menu") { Frame(true, page = true) { Capsule("example.com"); Menu() } }
    @Test fun s11_glassHome() = shot("11-glass-home-wallpaper") {
        Frame(true, wallpaper = mist) {
            FavoritesHome(favorites, false, true, {}, PaddingValues(bottom = 140.dp))
            Capsule("")
        }
    }
    @Test fun s12_glassSuggest() = shot("12-glass-suggestions") { Frame(true, page = true) { Editing() } }
    @Test fun s13_glassSettings() = shot("13-glass-settings") {
        Frame(true, wallpaper = mist) { SettingsScreen(glassSettings, "晨雾", true, settingsActions) }
    }
    @Test fun s14_glassHub() = shot("14-glass-hub") {
        Frame(true, wallpaper = mist) {
            QuickHubScreen(true, {}, {}, PaddingValues(bottom = 140.dp))
            Capsule("", homeSelected = true)
        }
    }
    @Test fun s15_bookmarks() = shot("15-library-bookmarks") {
        Frame(false) { BookmarksPage(libraryBookmarks, {}, {}, {}, {}, folders = libraryFolders) }
    }
    @Test fun s16_history() = shot("16-library-history") {
        Frame(false) { HistoryPage(libraryHistory, {}, {}, {}, {}, now = now) }
    }
    @Test fun s17_recent() = shot("17-library-recent") {
        Frame(false) { RecentPage(libraryHistory.take(4), {}, {}, {}) }
    }
    @Test fun s18_frequent() = shot("18-library-frequent") {
        Frame(false) { FrequentPage(libraryHistory.sortedByDescending { it.visitCount }, {}, {}, {}) }
    }
    @Test fun s50_downloads() = shot("50-downloads") {
        Frame(false) { DownloadsPage(downloads, {}, autoRefresh = false) }
    }
    @Test fun s51_readingList() = shot("51-reading-list") {
        Frame(false) { ReadingListPage(readingList, {}, {}, { _, _ -> }, {}) }
    }
    @Test fun s52_homePageOption() = shot("52-settings-home-page") {
        Frame(false) {
            SettingsScreen(BrowserSettings(), "晨雾", false, settingsActions)
            SettingsOptionSheet(SettingsOption.HOME_PAGE, BrowserSettings(), {}, {})
        }
    }
    @Test fun s53_themeOption() = shot("53-settings-theme") {
        Frame(false) {
            SettingsScreen(BrowserSettings(), "晨雾", false, settingsActions)
            SettingsOptionSheet(SettingsOption.THEME, BrowserSettings(), {}, {})
        }
    }
    @Test fun s54_toolbarOption() = shot("54-settings-toolbar-position") {
        Frame(false) {
            SettingsScreen(BrowserSettings(), "晨雾", false, settingsActions)
            SettingsOptionSheet(SettingsOption.TOOLBAR_POSITION, BrowserSettings(), {}, {})
        }
    }
    @Test fun s55_clearDataOption() = shot("55-settings-clear-data") {
        Frame(false) {
            SettingsScreen(BrowserSettings(), "晨雾", false, settingsActions)
            SettingsOptionSheet(SettingsOption.CLEAR_DATA, BrowserSettings(), {}, {})
        }
    }
    @Test fun s56_wallpaperPicker() = shot("56-wallpaper-picker") {
        Frame(false) { WallpaperPickerScreen(mist, {}, {}, {}) }
    }

    private fun homeShot(name: String, presetIndex: Int, glass: Boolean) = shot(name) {
        val choice = WallpaperChoice.Preset(WallpaperPresets.all[presetIndex])
        Frame(glass, wallpaper = choice, realWallpaper = true) {
            FavoritesHome(favorites, false, true, {}, PaddingValues(bottom = 140.dp))
            Capsule("")
        }
    }

    @Test fun s57_homeMist() = homeShot("57-home-wallpaper-mist", 0, glass = false)
    @Test fun s58_homeLake() = homeShot("58-home-wallpaper-lake", 1, glass = false)
    @Test fun s59_homeSunset() = homeShot("59-home-wallpaper-sunset", 2, glass = false)
    @Test fun s60_homeForest() = homeShot("60-home-wallpaper-forest", 3, glass = false)
    @Test fun s61_homeNight() = homeShot("61-home-wallpaper-night", 4, glass = false)
    @Test fun s62_homeMoon() = homeShot("62-home-wallpaper-moon", 5, glass = false)

    @Test fun s63_glassHomeMist() = homeShot("63-glass-home-wallpaper-mist", 0, glass = true)
    @Test fun s64_glassHomeLake() = homeShot("64-glass-home-wallpaper-lake", 1, glass = true)
    @Test fun s65_glassHomeSunset() = homeShot("65-glass-home-wallpaper-sunset", 2, glass = true)
    @Test fun s66_glassHomeForest() = homeShot("66-glass-home-wallpaper-forest", 3, glass = true)
    @Test fun s67_glassHomeNight() = homeShot("67-glass-home-wallpaper-night", 4, glass = true)
    @Test fun s68_glassHomeMoon() = homeShot("68-glass-home-wallpaper-moon", 5, glass = true)

    // —— 书签多级文件夹 / 拼音搜索（编号从 69 起） ——
    @Test fun s69_bookmarksNestedFolder() = shot("69-bookmarks-nested-folder") {
        Frame(false) {
            BookmarksPage(libraryBookmarks, {}, {}, {}, {}, folders = libraryFolders, initialFolderId = 2)
        }
    }
    @Test fun s70_bookmarksRenameFolder() = shot("70-bookmarks-rename-folder") {
        Frame(false) {
            BookmarksPage(libraryBookmarks, {}, {}, {}, {}, folders = libraryFolders, initialFolderId = 1)
            FolderNameSheet(
                title = "重命名文件夹",
                initial = "设计资源",
                validate = { name -> BookmarkTree.validateFolderName(libraryFolders, 1, name, excludeId = 3) },
                onDismiss = {},
                onConfirm = {},
            )
        }
    }
    @Test fun s71_bookmarksNewFolderDuplicate() = shot("71-bookmarks-new-folder-duplicate") {
        Frame(false) {
            BookmarksPage(libraryBookmarks, {}, {}, {}, {}, folders = libraryFolders, initialFolderId = 1)
            FolderNameSheet(
                title = "新建文件夹",
                initial = "项目",
                validate = { name -> BookmarkTree.validateFolderName(libraryFolders, 1, name) },
                onDismiss = {},
                onConfirm = {},
            )
        }
    }
    @Test fun s72_bookmarksMovePicker() = shot("72-bookmarks-move-picker") {
        Frame(false) {
            BookmarksPage(libraryBookmarks, {}, {}, {}, {}, folders = libraryFolders)
            MoveToFolderSheet(
                folders = libraryFolders,
                movingFolderId = 1,
                currentParentId = null,
                onDismiss = {},
                onPick = {},
            )
        }
    }
    @Test fun s73_bookmarksDeleteFolderConfirm() = shot("73-bookmarks-delete-folder-confirm") {
        Frame(false) {
            BookmarksPage(libraryBookmarks, {}, {}, {}, {}, folders = libraryFolders)
            DeleteFolderSheet(
                folder = libraryFolders.first { it.id == 1L },
                bookmarkCount = libraryBookmarks.count { it.folderId == 1L },
                folderCount = libraryFolders.count { it.parentId == 1L },
                parentName = "书签",
                onDismiss = {},
                onConfirm = {},
            )
        }
    }
    @Test fun s74_bookmarksPinyinSearch() = shot("74-bookmarks-pinyin-search") {
        Frame(false) {
            BookmarksPage(
                libraryBookmarks, {}, {}, {}, {},
                folders = libraryFolders,
                initialQuery = "ly",
            )
        }
    }
    @Test fun s75_historyPinyinSearch() = shot("75-history-pinyin-search") {
        Frame(false) { HistoryPage(libraryHistory, {}, {}, {}, {}, now = now, initialQuery = "shaoshu") }
    }
    @Test fun s76_recentPinyinSearch() = shot("76-recent-pinyin-search") {
        Frame(false) { RecentPage(libraryHistory, {}, {}, {}, initialQuery = "ly") }
    }

    // —— 0.2.1 新增（编号从 20 起，避开 DSH 分支的 15–18） ——
    @Test fun s20_tabs() = shot("20-tab-overview") {
        Frame(false) { TabOverview(demoTabs(), "t1", false, {}, {}, {}, {}, {}) }
    }
    @Test fun s21_glassTabs() = shot("21-glass-tab-overview") {
        Frame(true, wallpaper = mist) {
            TabOverview(demoTabs(), "t1", false, {}, {}, {}, {}, {}, onWallpaper = true,
                wallpaper = { WallpaperLayer(mist, null, Modifier.fillMaxSize()) })
        }
    }
    @Test fun s22_scripts() = shot("22-script-manager") { Frame(false) { Scripts(false) } }
    @Test fun s23_glassScripts() = shot("23-glass-script-manager") {
        Frame(true, wallpaper = mist) { Scripts(true) }
    }
    @Test fun s24_darkBrowse() = shot("24-dark-browse", dark = true) { Frame(false, page = true) { Capsule("example.com") } }
    @Test fun s25_darkMenu() = shot("25-dark-menu", dark = true) { Frame(false, page = true) { Capsule("example.com"); Menu() } }
    @Test fun s26_darkSettings() = shot("26-dark-settings", dark = true) {
        Frame(false) { SettingsScreen(BrowserSettings(), "晨雾", false, settingsActions) }
    }
    @Test fun s27_darkHome() = shot("27-dark-home", dark = true) {
        Frame(false) {
            FavoritesHome(favorites, false, false, {}, PaddingValues(bottom = 140.dp))
            Capsule("")
        }
    }
    @Test fun s28_topToolbar() = shot("28-top-toolbar") { Frame(false, page = true, pageTop = 150.dp) { Capsule("example.com", atTop = true) } }
    @Test fun s29_topSuggest() = shot("29-top-toolbar-suggestions") { Frame(false, page = true, pageTop = 150.dp) { Editing(atTop = true) } }
    @Test fun s30_darkTabs() = shot("30-dark-tab-overview", dark = true) {
        Frame(false) { TabOverview(demoTabs(), "t1", false, {}, {}, {}, {}, {}) }
    }

    // —— 0.3.23 标签组（80–82） ——
    private fun groupDemoTabs(): List<BrowserTab> = listOf(
        BrowserTab("t1", "https://example.com/", "页面标题示例", false).apply { showHome = false; thumbnail = thumb(0); groupId = "g1" },
        BrowserTab("t2", "https://www.zhihu.com/", "知乎", false).apply { showHome = false; thumbnail = thumb(1); groupId = "g1" },
        BrowserTab("t3", "https://github.com/luoyue/browser", "GitHub", false).apply { showHome = false; thumbnail = thumb(2) },
        BrowserTab("t4", "", "", false),
    )

    private fun groupDemoGroups(collapsed: Boolean = false, empty: Boolean = false): List<TabGroup> = listOf(
        TabGroup(id = "g1", name = "工作", colorArgb = TabGroupPalette[0].toArgb(), collapsed = collapsed),
        TabGroup(id = "g2", name = "稍后读", colorArgb = TabGroupPalette[2].toArgb(), collapsed = true),
    ).let { if (empty) it.filter { g -> g.id == "g2" } else it }

    @Test fun s80_tabGroups() = shot("80-tab-groups") {
        Frame(false) {
            TabOverview(groupDemoTabs(), "t1", false, {}, {}, {}, {}, {},
                groups = groupDemoGroups())
        }
    }
    @Test fun s81_tabGroupsCollapsed() = shot("81-tab-groups-collapsed") {
        Frame(false) {
            TabOverview(groupDemoTabs(), "t1", false, {}, {}, {}, {}, {},
                groups = groupDemoGroups(collapsed = true))
        }
    }
    @Test fun s82_tabGroupsEmpty() = shot("82-tab-groups-empty") {
        Frame(false) {
            TabOverview(groupDemoTabs(), "t1", false, {}, {}, {}, {}, {},
                groups = groupDemoGroups(empty = true))
        }
    }

    @Composable
    private fun BoxScope.ScriptUndo(glass: Boolean) {
        val list = demoScripts().dropLast(1)
        ScriptListScreen(list, BrowserSettings(liquidGlass = glass), true, {}, {}, { _, _ -> }, {}, {}, {}, {})
        UndoBar("已删除「夜间阅读」", key = 1, onUndo = {}, onTimeout = {},
            modifier = Modifier.align(Alignment.BottomCenter), progressOverride = 0.6f)
    }
    @Test fun s31_scriptUndo() = shot("31-script-undo") { Frame(false) { ScriptUndo(false) } }
    @Test fun s32_undoDark() = shot("32-undo-dark", dark = true) { Frame(false) { ScriptUndo(false) } }
    @Test fun s33_undoGlass() = shot("33-undo-glass") { Frame(true, wallpaper = mist) { ScriptUndo(true) } }
    @Test fun s34_bookmarkUndo() = shot("34-bookmark-undo") {
        Frame(false) {
            BookmarksPage(libraryBookmarks.drop(1), {}, {}, {}, {})
            UndoBar("已删除「${libraryBookmarks.first().title}」", key = 1, onUndo = {}, onTimeout = {},
                modifier = Modifier.align(Alignment.BottomCenter), progressOverride = 0.6f)
        }
    }

    /** 09 像素核对用：同一页面不放胶囊（输出到 build/，不进设计目录）。 */
    @Test fun glassCheckReference() {
        rule.setContent { LuoyueTheme { Frame(true, page = true) {} } }
        repeat(3) { rule.waitForIdle(); Thread.sleep(300) }
        rule.onRoot().captureRoboImage(File("build/glass-check/09-ref.png").absolutePath)
    }
    @Test fun glassCheckDark() {
        rule.setContent { LuoyueTheme(dark = true) { Frame(true, page = true) { Capsule("example.com") } } }
        repeat(3) { rule.waitForIdle(); Thread.sleep(300) }
        rule.onRoot().captureRoboImage(File("build/glass-check/09-dark.png").absolutePath)
    }
    @Test fun glassCheckDarkReference() {
        rule.setContent { LuoyueTheme(dark = true) { Frame(true, page = true) {} } }
        repeat(3) { rule.waitForIdle(); Thread.sleep(300) }
        rule.onRoot().captureRoboImage(File("build/glass-check/09-dark-ref.png").absolutePath)
    }
    @Suppress("unused")
    private fun unused() = Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(1.dp))
}
