package com.seleneling.browser

import com.seleneling.browser.data.Bookmark
import com.seleneling.browser.data.FavoriteTiles
import com.seleneling.browser.data.HistoryEntry
import com.seleneling.browser.data.HistoryRanking
import com.seleneling.browser.data.SuggestionEngine
import com.seleneling.browser.data.SuggestionKind
import com.seleneling.browser.navigation.AddressInput
import com.seleneling.browser.settings.BrowserSettings
import com.seleneling.browser.settings.SearchEngine
import com.seleneling.browser.ui.menu.MainMenuActions
import com.seleneling.browser.ui.menu.MainMenuState
import com.seleneling.browser.ui.menu.MenuCellKind
import com.seleneling.browser.ui.menu.mainMenuCells
import com.seleneling.browser.wallpaper.WallpaperPresets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreLogicTest {
    @Test fun addressBarSubmitSearchesDomainLikeTextButOpensExplicitUrls() {
        val template = "https://search.example/?q=%s"
        assertEquals("https://search.example/?q=example.com", AddressInput.submit("example.com", template))
        assertEquals("https://search.example/?q=taobao.com", AddressInput.submit("taobao.com", template))
        assertEquals("https://example.com/path", AddressInput.submit("https://example.com/path", template))
        assertNull(AddressInput.submit(" javascript:alert(1) ", template))
    }

    @Test fun addressResolvesHostsAndSearch() {
        assertEquals("https://example.com", AddressInput.resolve("example.com"))
        assertEquals("https://www.bing.com/search?q=%E8%90%BD%E6%9C%88%20%E6%B5%8F%E8%A7%88%E5%99%A8", AddressInput.resolve("落月 浏览器"))
        assertEquals("https://duckduckgo.com/?q=a%2Bb", AddressInput.resolve("a+b", SearchEngine.DUCKDUCKGO.template))
        assertNull(AddressInput.resolve("javascript:alert(1)"))
        assertNull(AddressInput.resolve("  "))
    }

    @Test fun displayHostStripsPathAndWww() {
        assertEquals("example.com", AddressInput.displayHost("https://www.example.com/docs?a=1"))
        assertEquals("example.com", AddressInput.hostOf("https://Example.com:8080/x"))
        assertNull(AddressInput.hostOf("about:blank"))
    }

    @Test fun customSearchFallsBackWhenInvalid() {
        val s = BrowserSettings(searchEngine = SearchEngine.CUSTOM, customSearchTemplate = "https://x.test/")
        assertEquals(SearchEngine.BING.template, s.searchTemplate())
        assertEquals("https://x.test/?q=%s", s.copy(customSearchTemplate = "https://x.test/?q=%s").searchTemplate())
    }

    @Test fun siteProtectionRespectsGlobalAndExemptions() {
        val s = BrowserSettings(protectionExemptHosts = setOf("a.com"))
        assertFalse(s.isProtectionActive("a.com"))
        assertTrue(s.isProtectionActive("b.com"))
        assertFalse(s.copy(blockTrackers = false).isProtectionActive("b.com"))
    }

    @Test fun suggestionsCombineSearchHistoryBookmarks() {
        val history = listOf(HistoryEntry("https://example.com/docs", "Docs 落月", 1L, 3))
        val bookmarks = listOf(Bookmark(1, "落月开发文档", "https://dev.example.com"))
        val out = SuggestionEngine.suggest("落月", history, bookmarks)
        assertEquals(listOf(SuggestionKind.SEARCH, SuggestionKind.HISTORY, SuggestionKind.BOOKMARK), out.map { it.kind })
        assertEquals("example.com/docs", out[1].text)
        assertTrue(SuggestionEngine.suggest("", history, bookmarks).isEmpty())
    }

    @Test fun matchRangeIsCaseInsensitive() {
        assertEquals(0 until 2, SuggestionEngine.matchRange("落月 浏览器", "落月"))
        assertEquals(8 until 11, SuggestionEngine.matchRange("example.com", "COM"))
        assertNull(SuggestionEngine.matchRange("abc", "z"))
    }

    @Test fun historyRankingRecentAndFrequent() {
        var list = emptyList<HistoryEntry>()
        list = HistoryRanking.recordVisit(list, "https://a", "A", 1)
        list = HistoryRanking.recordVisit(list, "https://b", "B", 2)
        list = HistoryRanking.recordVisit(list, "https://a", "", 3)
        assertEquals(2, list.size)
        assertEquals("A", list.first { it.url == "https://a" }.title)
        assertEquals("https://a", HistoryRanking.recent(list, 5).first().url)
        assertEquals(2, HistoryRanking.frequent(list, 5).first().visitCount)
    }

    @Test fun mainMenuIsTwentyItemsInFiveColumnsMatchingDesign27() {
        val cells = mainMenuCells(
            MainMenuState(isIncognito = false, desktopMode = true, siteProtection = true, hasPage = true, nightMode = true, noImages = false),
            MainMenuActions(),
        )
        assertEquals(5, com.seleneling.browser.ui.menu.MENU_COLUMNS)
        assertEquals(
            listOf(
                "隐身窗口", "电脑模式", "站点防护", "夜间模式", "无图模式",
                "页内查找", "添加书签", "分享", "复制链接", "刷新",
                "全屏", "文字大小", "保存网页", "添加到主屏", "脚本管理",
                "书签", "历史记录", "下载", "设置", "退出",
            ),
            cells.map { it.label },
        )
        assertEquals(20, cells.size)
        assertEquals(MenuCellKind.Toggle(false), cells[0].kind)
        assertEquals(MenuCellKind.Toggle(true), cells[1].kind)
        assertEquals(MenuCellKind.Toggle(true), cells[3].kind)
        assertEquals(MenuCellKind.Toggle(false), cells[4].kind)
        assertTrue(cells.take(5).all { it.kind is MenuCellKind.Toggle })
        assertEquals(MenuCellKind.Navigate, cells[14].kind)
        assertTrue(cells.subList(15, 19).all { it.kind == MenuCellKind.Navigate })
        assertEquals(MenuCellKind.Action, cells[19].kind)
        // 图标全部来自图标库且各不相同（菜单内）
        assertEquals(20, cells.map { it.icon }.toSet().size)
    }

    @Test fun pageOnlyMenuItemsDisabledWithoutPage() {
        val cells = mainMenuCells(MainMenuState(false, false, false, hasPage = false), MainMenuActions())
        val disabled = cells.filter { !it.enabled }.map { it.label }.toSet()
        // 0.3.22：书签格不跟随 hasPage 禁用，无页面时点它开空白编辑器新增。
        assertEquals(setOf("站点防护", "页内查找", "分享", "复制链接", "刷新", "全屏", "保存网页", "添加到主屏"), disabled)
        val bookmarkCell = cells.first { it.label == "添加书签" }
        assertTrue(bookmarkCell.enabled)
    }

    // 0.3.21 问题 4：已收藏时菜单书签格显示「取消书签」，蓝底 Toggle(true) + 填充星形。
    @Test fun bookmarkedMenuCellShowsCancelBookmark() {
        val cells = mainMenuCells(
            MainMenuState(isIncognito = false, desktopMode = true, siteProtection = true, hasPage = true, isBookmarked = true),
            MainMenuActions(),
        )
        assertEquals(20, cells.size)
        val cell = cells[6]
        assertEquals("取消书签", cell.label)
        assertEquals(MenuCellKind.Toggle(true), cell.kind)
        assertEquals(com.seleneling.browser.ui.icons.LyIcons.StarFilled, cell.icon)
        assertTrue(cell.enabled)
        // 图标仍各不相同
        assertEquals(20, cells.map { it.icon }.toSet().size)
        // 其余 label 顺序不变
        assertEquals(
            listOf(
                "隐身窗口", "电脑模式", "站点防护", "夜间模式", "无图模式",
                "页内查找", "取消书签", "分享", "复制链接", "刷新",
                "全屏", "文字大小", "保存网页", "添加到主屏", "脚本管理",
                "书签", "历史记录", "下载", "设置", "退出",
            ),
            cells.map { it.label },
        )
    }

    // 0.3.21 问题 4：无页面时已收藏态的禁用项是「取消书签」而非「添加书签」。
    // 0.3.22：书签格不再跟随 hasPage 禁用，已收藏态的「取消书签」无页面时也可点。
    @Test fun bookmarkedMenuCellDisabledWithoutPage() {
        val cells = mainMenuCells(MainMenuState(false, false, false, hasPage = false, isBookmarked = true), MainMenuActions())
        val disabled = cells.filter { !it.enabled }.map { it.label }.toSet()
        assertEquals(setOf("站点防护", "页内查找", "分享", "复制链接", "刷新", "全屏", "保存网页", "添加到主屏"), disabled)
        assertTrue(cells.none { it.label == "添加书签" })
        assertTrue(cells.first { it.label == "取消书签" }.enabled)
    }

    // 0.3.22：主页上书签格始终显示「添加书签」且可点，即使上一页已收藏（isBookmarked=true 也不带过来）。
    @Test fun homeMenuCellShowsAddBookmarkEvenIfBookmarked() {
        val cells = mainMenuCells(
            MainMenuState(false, false, false, hasPage = false, isBookmarked = true, isHome = true),
            MainMenuActions(),
        )
        assertEquals(20, cells.size)
        val cell = cells[6]
        assertEquals("添加书签", cell.label)
        assertEquals(MenuCellKind.Action, cell.kind)
        assertEquals(com.seleneling.browser.ui.icons.LyIcons.Star, cell.icon)
        assertTrue(cell.enabled)
        assertTrue(cells.none { it.label == "取消书签" })
    }

    @Test fun menuActionsAreWiredToTheRightCells() {
        val hits = mutableListOf<String>()
        val cells = mainMenuCells(
            MainMenuState(false, false, false, true),
            MainMenuActions(
                onNightMode = { hits += "night" }, onNoImages = { hits += "noimg" }, onCopyLink = { hits += "copy" },
                onTextSize = { hits += "text" }, onSavePage = { hits += "save" }, onAddToHome = { hits += "home" },
                onScripts = { hits += "scripts" }, onExit = { hits += "exit" }, onFullscreen = { hits += "full" },
            ),
        )
        listOf("夜间模式", "无图模式", "复制链接", "文字大小", "保存网页", "添加到主屏", "脚本管理", "退出", "全屏")
            .forEach { l -> cells.first { it.label == l }.onClick() }
        assertEquals(listOf("night", "noimg", "copy", "text", "save", "home", "scripts", "exit", "full"), hits)
    }

    @Test fun menuCellColorsHaveNoGrey() {
        val C = com.seleneling.browser.ui.menu.MenuCellColors
        assertEquals(androidx.compose.ui.graphics.Color(0xFFEAF2FF) to androidx.compose.ui.graphics.Color(0xFF0A84FF), C.of(on = false, dark = false, glass = false))
        assertEquals(androidx.compose.ui.graphics.Color(0xFF0A84FF) to androidx.compose.ui.graphics.Color.White, C.of(on = true, dark = false, glass = false))
        assertEquals(androidx.compose.ui.graphics.Color(0xFF0A84FF), C.of(on = true, dark = true, glass = true).first)
        for (dark in listOf(false, true)) for (glass in listOf(false, true)) {
            val bg = C.of(false, dark, glass).first
            // 「不是灰」：蓝通道明显高于红通道
            assertTrue("$dark $glass $bg", bg.blue - bg.red > 0.05f)
        }
    }

    @Test fun wallpaperPresetsMatchDesign() {
        assertEquals(listOf("晨雾", "湖光", "晚霞", "林间", "夜蓝", "月白"), WallpaperPresets.all.map { it.name })
    }

    @Test fun defaultFavoritesMatchDesign() {
        assertEquals(8, FavoriteTiles.defaults.size)
        assertTrue(FavoriteTiles.defaults.all { it.isFavorite })
        assertEquals("知", FavoriteTiles.labelFor(FavoriteTiles.defaults.first()))
    }
}
