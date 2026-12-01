package com.seleneling.browser

import com.seleneling.browser.tab.NavCover
import com.seleneling.browser.tab.NavCover.NavIntent
import com.seleneling.browser.ui.isSpaNavigation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 0.3.23 第 3 项：加载退化 + 进度条。
 *
 * 根因：v0.3.22 每次导航后 1.2 秒的空白探针是全局退化点——慢页面首帧多是骨架屏，
 * 1.2 秒内容还没到就判空白→整页重载→重载又从零拉数据→再误判→再重载，一次导航
 * 最多变 3 次加载；重载还会 abort 在途请求，越重载越慢。另有放大器：进度 ≥ 0.99
 * 单独计时 5 秒的第二条兜底线、预算 1→2 且重载重新盖板重新武装、20 秒超时后也探
 * 空白重载、SPA 内跳也探。
 *
 * 本类只覆盖第 3 项（NavCover 层可单测的部分；BrowserScreen 的 Compose 渲染与
 * LaunchedEffect 门控不在 Robolectric 单测范围内，以代码审查为准）：
 * 一次导航只加载一次、兜底只剩单线、超时不重载、SPA 不探、进度条只渲染确定态。
 */
class Release0323LoadingTest {
    private fun covered(now: Long = 0L) = NavCover().beginLoad(now).onPageStarted(now + 1)

    /** 一次导航只加载一次（正常路）：visual-ready 揭开后不探空白、不重载。 */
    @Test fun visualReadyNavigationLoadsOnceWithoutProbeOrReload() {
        var c = covered(now = 0L)
            .onProgress(1.0f, null, now = 100L)
            .onPageFinished(null, null, now = 200L)
            .onVisualStateReady()
        assertFalse(c.covering)
        assertTrue(c.visualReady)
        assertFalse("visual-ready 本身就是内容可画的信号，不置兜底标记", c.visualMissed)
        assertEquals(0, c.reloadCount)
        // 宽限过去也不会再兜底：visual-ready 已到，tick 不触发
        c = c.tick(200L + NavCover.VISUAL_MISS_MS + 10_000L)
        assertFalse(c.visualMissed)
        assertEquals(0, c.reloadCount)
    }

    /** 一次导航只加载一次（兜底路）：兜底触发后最多重载 1 次，重载不再盖板、不再武装兜底。 */
    @Test fun fallbackReloadsAtMostOncePerNavigation() {
        var c = covered(now = 0L)
            .onProgress(1.0f, null, now = 100L)
            .onPageFinished(null, null, now = 200L)
            .tick(200L + NavCover.VISUAL_MISS_MS)
        assertTrue(c.visualMissed)
        // 兜底触发后保留 finishedAt，供界面算「距完成 ≥ 4 秒」才探空白
        assertEquals(200L, c.finishedAt)
        assertEquals(4_000L, NavCover.BLANK_PROBE_MIN_FINISH_AGE_MS)
        c = c.markReloadAttempted()
        assertEquals(1, c.reloadCount)
        // 自动重载走 RELOAD 意图：不盖板，计数保留，兜底不再武装
        c = c.expect(NavIntent.RELOAD, 3_000L).onPageStarted(3_001L)
        assertFalse(c.covering)
        assertEquals(1, c.reloadCount)
        assertFalse(c.finished)
        assertEquals(0L, c.visualMissDeadline())
        // 重载的那一次再空白：预算用完，不再兜底、不再重载
        c = c.onProgress(1.0f, null, now = 3_100L)
            .onPageFinished(null, null, now = 3_200L)
            .tick(3_200L + NavCover.VISUAL_MISS_MS)
        assertFalse(c.visualMissed)
        assertEquals(1, c.reloadCount)
    }

    /** 兜底只剩一条线：只有「完成 + 进度 ≥ 0.99 后 2.5 秒」才武装；进度到 0.99 但
     * 完成事件迟迟不来时，兜底永不武装（第二条 5 秒计时线已删）。 */
    @Test fun fallbackHasSingleLineOnly() {
        val noFinish = covered(now = 0L).onProgress(1.0f, null, now = 100L)
        assertEquals(0L, noFinish.visualMissDeadline())
        assertFalse(noFinish.tick(100L + 5_000L).visualMissed)
        assertFalse(noFinish.tick(100L + 10_000L).visualMissed)
        // 有完成事件才武装，且只按 VISUAL_MISS_MS 计时
        val armed = covered(now = 0L)
            .onProgress(1.0f, null, now = 100L)
            .onPageFinished(null, null, now = 200L)
        assertEquals(200L + NavCover.VISUAL_MISS_MS, armed.visualMissDeadline())
        assertTrue(armed.tick(200L + NavCover.VISUAL_MISS_MS - 1).covering)
        assertTrue(armed.tick(200L + NavCover.VISUAL_MISS_MS).visualMissed)
    }

    /** 20 秒超时只揭开、不重载、不探空白。 */
    @Test fun timeoutOnlyUncoversNeverReloads() {
        val timedOut = NavCover().beginLoad(0).tick(NavCover.TIMEOUT_MS + 1)
        assertFalse(timedOut.covering)
        assertFalse(timedOut.visualMissed)
        assertEquals(0, timedOut.reloadCount)
    }

    /** SPA 内跳不进探针：pushState 改路径仍是内跳（不走 onPageStarted / onPageFinished，
     * 不盖板、不武装兜底）；内跳到达的 visual-ready 只标记就绪，不置兜底、不计重载。 */
    @Test fun spaNavigationNeverEntersBlankProbe() {
        assertTrue(isSpaNavigation("https://a.com/list", "https://a.com/detail", false))
        assertFalse(isSpaNavigation("https://a.com/p", "https://a.com/p#sec", false))
        assertFalse(isSpaNavigation("https://a.com/p", "https://a.com/other", true))
        // 内跳的 visual-ready：NavCover 层无盖板、无兜底、无重载
        val c = NavCover().onVisualStateReady()
        assertTrue(c.visualReady)
        assertFalse(c.covering)
        assertFalse(c.visualMissed)
        assertEquals(0, c.reloadCount)
        assertEquals(0L, c.visualMissDeadline())
        // 整页导航完成后再内跳：同样不进探针
        val loaded = covered(now = 0L)
            .onProgress(1.0f, null, now = 100L)
            .onPageFinished(null, null, now = 200L)
            .onVisualStateReady()
            .onVisualStateReady()
        assertFalse(loaded.visualMissed)
        assertEquals(0, loaded.reloadCount)
    }

    /** 进度条永远只渲染确定态：shownProgress 在各状态下都给出确定值（或 null 表示隐藏），
     * 界面只渲染 LinearProgressIndicator(progress = { barProgress })，不再切不定态。 */
    @Test fun progressBarAlwaysDeterminate() {
        // 盖板期间：至少露一点，表示已开始加载
        assertEquals(0.08f, NavCover.shownProgress(true, 0f)!!, 0f)
        assertEquals(0.08f, NavCover.shownProgress(true, 1f)!!, 0f)
        // 加载中：进度原样显示
        assertEquals(0.4f, NavCover.shownProgress(true, 0.4f)!!, 0f)
        assertEquals(0.1f, NavCover.shownProgress(false, 0.1f)!!, 0f)
        // 资源跑完但内容未画好：停在最后一格，别消失
        assertEquals(0.99f, NavCover.shownProgress(false, 1f, visualReady = false)!!, 0f)
        assertEquals(0.99f, NavCover.shownProgress(true, 1f, visualReady = false)!!, 0f)
        // 内容已画好：进度条隐藏
        assertNull(NavCover.shownProgress(false, 1f, visualReady = true))
        assertNull(NavCover.shownProgress(false, 0f, visualReady = false))
    }
}
