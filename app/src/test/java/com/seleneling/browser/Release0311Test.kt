package com.seleneling.browser

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.seleneling.browser.settings.BrowserSettings
import com.seleneling.browser.settings.SettingsStore
import com.seleneling.browser.tab.BrowserTab
import com.seleneling.browser.tab.TabBackAction
import com.seleneling.browser.tab.TabBackPolicy
import com.seleneling.browser.ui.BrowserRoutes
import com.seleneling.browser.ui.Route
import com.seleneling.browser.ui.home.HomeIconShape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class Release0311Test {

    @Test fun spaVisitedHistoryMustRefreshCanGoBack() {
        val tab = BrowserTab(id = "spa", isIncognito = false)
        tab.showHome = false
        tab.canGoBack = false
        tab.canGoForward = false
        // 模拟 doUpdateVisitedHistory → syncNavigation：WebView 已能后退。
        val liveBack = TabBackPolicy.liveCanGoBack(tab.canGoBack, webViewCanGoBack = true)
        val liveForward = TabBackPolicy.liveCanGoForward(tab.canGoForward, webViewCanGoForward = false)
        tab.canGoBack = liveBack
        tab.canGoForward = liveForward
        assertTrue(tab.canGoBack)
        assertFalse(tab.canGoForward)
        assertEquals(
            TabBackAction.GO_BACK_IN_PAGE,
            TabBackPolicy.decide(false, false, tab.showHome, tab.canGoBack, openerStillOpen = false),
        )
    }

    @Test fun liveWebViewCanGoBackUsesLiveWhenAttachedAndFallsBackWhenNull() {
        assertTrue(TabBackPolicy.liveCanGoBack(cached = false, webViewCanGoBack = true))
        assertFalse(TabBackPolicy.liveCanGoBack(cached = false, webViewCanGoBack = false))
        // WebView 已附着且现场不能再后退时，不得被过期缓存 true 拖住卡死
        assertFalse(TabBackPolicy.liveCanGoBack(cached = true, webViewCanGoBack = false))
        assertTrue(TabBackPolicy.liveCanGoBack(cached = true, webViewCanGoBack = null))
        assertFalse(TabBackPolicy.liveCanGoBack(cached = false, webViewCanGoBack = null))
        assertFalse(TabBackPolicy.liveCanGoForward(cached = true, webViewCanGoForward = false))
        assertTrue(TabBackPolicy.liveCanGoForward(cached = false, webViewCanGoForward = true))
        assertTrue(TabBackPolicy.liveCanGoForward(cached = true, webViewCanGoForward = null))
        val action = TabBackPolicy.decide(
            editing = false,
            showFind = false,
            showHome = false,
            canGoBack = TabBackPolicy.liveCanGoBack(cached = false, webViewCanGoBack = true),
            openerStillOpen = true,
        )
        assertEquals("现场能后退时不得关标签或回主页", TabBackAction.GO_BACK_IN_PAGE, action)
        assertEquals(
            TabBackAction.CLOSE_AND_RETURN_TO_OPENER,
            TabBackPolicy.decide(false, false, false, TabBackPolicy.liveCanGoBack(false, false), true),
        )
    }

    @Test fun restoredHistoryInitializesBackForwardFromCurrentIndex() {
        val middle = com.seleneling.browser.tab.TabStateCodec.RestoredHistory(size = 3, currentIndex = 1, currentUrl = "https://b.test")
        assertTrue(middle.canGoBack)
        assertTrue(middle.canGoForward)
        val first = com.seleneling.browser.tab.TabStateCodec.RestoredHistory(size = 3, currentIndex = 0, currentUrl = "https://a.test")
        assertFalse(first.canGoBack)
        assertTrue(first.canGoForward)
        val last = com.seleneling.browser.tab.TabStateCodec.RestoredHistory(size = 3, currentIndex = 2, currentUrl = "https://c.test")
        assertTrue(last.canGoBack)
        assertFalse(last.canGoForward)
    }

    @Test fun restoredTabWalksBackPageByPageBeforeHome() {
        val steps = mutableListOf<TabBackAction>()
        var canGoBack = true
        var showHome = false
        repeat(3) {
            val action = TabBackPolicy.decide(false, false, showHome, canGoBack, openerStillOpen = false)
            steps += action
            when (action) {
                TabBackAction.GO_BACK_IN_PAGE -> canGoBack = false // 再退就没有历史了
                TabBackAction.GO_HOME -> showHome = true
                else -> Unit
            }
        }
        assertEquals(
            listOf(TabBackAction.GO_BACK_IN_PAGE, TabBackAction.GO_HOME, TabBackAction.LEAVE),
            steps,
        )
    }

    @Test fun routeStackPopsOneScreenAtATime() {
        var routes: List<Route> = listOf(Route.Settings, Route.HomeCustomize)
        routes = BrowserRoutes.pop(routes)
        assertEquals(listOf(Route.Settings), routes)
        routes = BrowserRoutes.pop(routes)
        assertTrue(routes.isEmpty())
        routes = BrowserRoutes.pop(routes)
        assertTrue(routes.isEmpty())
        routes = listOf(Route.Hub, Route.History, Route.Bookmarks)
        routes = BrowserRoutes.pop(routes)
        assertEquals(listOf(Route.Hub, Route.History), routes)
        routes = BrowserRoutes.pop(routes)
        assertEquals(listOf(Route.Hub), routes)
    }

    @Test fun homeIconShapeClampsAndResetsToDefault() {
        assertEquals(0, HomeIconShape.clamp(-8))
        assertEquals(50, HomeIconShape.clamp(99))
        assertEquals(24, HomeIconShape.clamp(24))
        assertEquals(HomeIconShape.DEFAULT_LOGO, 24)
        assertEquals(HomeIconShape.DEFAULT_FAVORITE, 24)
        assertEquals("矩形 · 0%", HomeIconShape.valueLabel(0))
        assertEquals("圆形 · 50%", HomeIconShape.valueLabel(50))
        assertEquals("圆角 · 24%", HomeIconShape.valueLabel(24))
        val resetLogo = HomeIconShape.DEFAULT_LOGO
        val resetFav = HomeIconShape.DEFAULT_FAVORITE
        assertEquals(24, resetLogo)
        assertEquals(24, resetFav)
    }

    @Test fun homeIconShapePersistsAndClampsInSettingsStore() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val prefs = ctx.getSharedPreferences("settings-0311-shape", Context.MODE_PRIVATE)
        prefs.edit().clear().apply()
        val store = SettingsStore.createForTest(prefs)
        assertEquals(24, store.current.homeLogoCornerPercent)
        assertEquals(24, store.current.homeFavoriteCornerPercent)
        store.update { it.copy(homeLogoCornerPercent = 50, homeFavoriteCornerPercent = 0) }
        assertEquals(50, store.current.homeLogoCornerPercent)
        assertEquals(0, store.current.homeFavoriteCornerPercent)
        val reloaded = SettingsStore.loadFromPrefs(prefs)
        assertEquals(50, reloaded.homeLogoCornerPercent)
        assertEquals(0, reloaded.homeFavoriteCornerPercent)
        store.update { it.copy(homeLogoCornerPercent = 80, homeFavoriteCornerPercent = -3) }
        assertEquals(50, store.current.homeLogoCornerPercent)
        assertEquals(0, store.current.homeFavoriteCornerPercent)
        store.update {
            it.copy(
                homeLogoCornerPercent = HomeIconShape.DEFAULT_LOGO,
                homeFavoriteCornerPercent = HomeIconShape.DEFAULT_FAVORITE,
            )
        }
        assertEquals(24, SettingsStore.loadFromPrefs(prefs).homeLogoCornerPercent)
        assertEquals(24, SettingsStore.loadFromPrefs(prefs).homeFavoriteCornerPercent)
        val defaults = BrowserSettings()
        assertEquals(24, defaults.homeLogoCornerPercent)
        assertEquals(24, defaults.homeFavoriteCornerPercent)
    }
}
