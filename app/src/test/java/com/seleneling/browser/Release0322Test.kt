package com.seleneling.browser

import com.seleneling.browser.tab.BrowserTab
import com.seleneling.browser.tab.TabBackAction
import com.seleneling.browser.tab.TabBackPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 0.3.22：返回会回到已关闭的网页、其他标签页的网页。
 *
 * 主因①：回到主页没有截断 WebView 的前进后退栈——从主页打开新页后，后退会把
 * 旧会话逐页复活。修复为边界下标：从主页发起导航时记下新页下标
 * （[BrowserTab.homeBoundaryIndex]），后退不得越过它。
 * 主因②：openerId 永不清零，后退耗尽历史时静默关掉当前标签跳回来源标签。
 * 修复为标签内首次用户导航后清掉 openerId，回来源标签时给轻提示。
 * 小缺口③：前面全是 about:blank 时 liveBackSteps 不再兜底返回 -1。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class Release0322Test {

    // ---------- 主因①：主页会话边界 ----------

    @Test
    fun backStepsBoundedByHomeSession() {
        // 浏览 P1 -> P2 -> P3，后退回主页，再从主页打开 Q：栈 [P1, P2, P3, Q]
        val urls = listOf(
            "https://p1.example/",
            "https://p2.example/",
            "https://p3.example/",
            "https://q.example/",
        )
        // Q 的下标 3 即边界：Q 后退应回主页，而不是回到 P3
        assertEquals(0, TabBackPolicy.backStepsToPreviousEntry(urls, 3, minIndex = 3))
        // 无边界时照常退到 P3（既有行为不变）
        assertEquals(-1, TabBackPolicy.backStepsToPreviousEntry(urls, 3))
        // 主页按钮离开 P3 后再打开 Q：同一栈形，同样封存
        assertEquals(0, TabBackPolicy.backStepsToPreviousEntry(urls, 3, minIndex = 3))
    }

    @Test
    fun backStepsWithinHomeSessionStillWorks() {
        // 从主页打开 Q 后继续浏览到 R：栈 [P1, P2, P3, Q, R]，边界 3
        val urls = listOf(
            "https://p1.example/",
            "https://p2.example/",
            "https://p3.example/",
            "https://q.example/",
            "https://r.example/",
        )
        assertEquals(-1, TabBackPolicy.backStepsToPreviousEntry(urls, 4, minIndex = 3))
        assertEquals(0, TabBackPolicy.backStepsToPreviousEntry(urls, 3, minIndex = 3))
    }

    @Test
    fun backStepsAllBlankBeforeReturnsZeroInsteadOfBlankPage() {
        // 小缺口③：前面全是 about:blank 时返回 0，不退到空白页
        assertEquals(
            0,
            TabBackPolicy.backStepsToPreviousEntry(
                listOf("about:blank", "about:blank", "https://a.example/"), 2,
            ),
        )
        assertEquals(
            0,
            TabBackPolicy.backStepsToPreviousEntry(listOf("about:blank", "https://a.example/"), 1),
        )
        // 边界内的空白项同样跳过后无路可退
        assertEquals(
            0,
            TabBackPolicy.backStepsToPreviousEntry(
                listOf("https://p.example/", "about:blank", "https://q.example/"), 2, minIndex = 2,
            ),
        )
    }

    @Test
    fun browserTabHomeBoundaryIsRuntimeOnly() {
        val t = BrowserTab("t1", "https://q.example/", "Q", isIncognito = false, openerId = "op")
        assertEquals(-1, t.homeBoundaryIndex)
        assertFalse(t.hasCommittedPage)
        assertEquals("op", t.toPersisted().openerId)
        t.homeBoundaryIndex = 3
        // 边界是运行时态，不落盘；落盘内容不受其影响
        assertEquals("https://q.example/", t.toPersisted().url)
        assertEquals("op", t.toPersisted().openerId)
    }

    // ---------- 主因②：openerId 清理 ----------

    @Test
    fun shouldClearOpenerOnlyAfterFirstUserNavigation() {
        // 首个页面尚未提交：初始加载、重定向不算用户导航，不清
        assertFalse(
            TabBackPolicy.shouldClearOpener(
                "op", hasCommittedPage = false,
                startedUrl = "https://r.example/", currentUrl = "https://q.example/",
            ),
        )
        // 没有 opener：无事可清
        assertFalse(
            TabBackPolicy.shouldClearOpener(
                "", hasCommittedPage = true,
                startedUrl = "https://r.example/", currentUrl = "https://q.example/",
            ),
        )
        // 同址重载不算导航
        assertFalse(
            TabBackPolicy.shouldClearOpener(
                "op", hasCommittedPage = true,
                startedUrl = "https://q.example/", currentUrl = "https://q.example/",
            ),
        )
        // 空白页开始不算导航
        assertFalse(
            TabBackPolicy.shouldClearOpener(
                "op", hasCommittedPage = true,
                startedUrl = "about:blank", currentUrl = "https://q.example/",
            ),
        )
        assertFalse(
            TabBackPolicy.shouldClearOpener(
                "op", hasCommittedPage = true,
                startedUrl = null, currentUrl = "https://q.example/",
            ),
        )
        // 已提交页面出发去往新地址：首次用户导航，清掉 openerId
        assertTrue(
            TabBackPolicy.shouldClearOpener(
                "op", hasCommittedPage = true,
                startedUrl = "https://r.example/", currentUrl = "https://q.example/",
            ),
        )
    }

    @Test
    fun decideAfterOpenerClearedGoesHomeNotOpener() {
        // 刚打开、还没导航：后退到头关掉并回来源标签（既有行为）
        assertEquals(
            TabBackAction.CLOSE_AND_RETURN_TO_OPENER,
            TabBackPolicy.decideWithNavigation(
                editing = false, showFind = false, showHome = false,
                canGoBack = false, openerStillOpen = true, loadingPendingNavigation = false,
            ),
        )
        // 标签内导航后 openerId 已清：后退到头回主页，不跳来源标签
        assertEquals(
            TabBackAction.GO_HOME,
            TabBackPolicy.decideWithNavigation(
                editing = false, showFind = false, showHome = false,
                canGoBack = false, openerStillOpen = false, loadingPendingNavigation = false,
            ),
        )
    }

    @Test
    fun decideFromHomeSessionGoesHomeEvenWithOpenerTabOpen() {
        // 从主页打开 Q 后：边界内无路可退（canGoBack 为假），且导航时 openerId 已清，
        // 即使来源标签还开着，后退也只回主页
        assertEquals(
            TabBackAction.GO_HOME,
            TabBackPolicy.decideWithNavigation(
                editing = false, showFind = false, showHome = false,
                canGoBack = false, openerStillOpen = false, loadingPendingNavigation = false,
            ),
        )
    }

    @Test
    fun returnToOpenerMessageNamesOpener() {
        assertEquals("已返回到「来源页」", TabBackPolicy.returnToOpenerMessage("来源页"))
        assertEquals(
            "已返回到「https://opener.example/」",
            TabBackPolicy.returnToOpenerMessage("https://opener.example/"),
        )
    }

    @Test
    fun clearedOpenerIsPersistedAsEmpty() {
        val t = BrowserTab("t1", "https://q.example/", "Q", isIncognito = false, openerId = "op")
        t.openerId = ""
        assertEquals("", t.toPersisted().openerId)
    }
}
