package com.seleneling.browser

import com.seleneling.browser.tab.NavCover
import com.seleneling.browser.tab.NavCover.NavIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.3.7：新导航盖住旧页残留画面。 */
class NavCoverTest {
    private fun covered(now: Long = 0L) = NavCover().beginLoad(now).onPageStarted(now + 1)

    @Test fun tabRestoreAndAppLoadCoverImmediately() {
        // 标签恢复与搜索 / 打开收藏走同一条 beginLoad（ensureWebView 的 pendingUrl、navigate）
        var c = NavCover().beginLoad(1_000)
        assertTrue("恢复标签必须立刻盖上", c.covering)
        // 旧页还在加载时的 finish / commit / 错误不能揭开（新导航尚未提交）
        c = c.onPageFinished(); assertTrue(c.covering)
        c = c.onCommitVisible(); assertTrue(c.covering)
        c = c.onMainFrameError(); assertTrue(c.covering)
        c = c.onPageStarted(1_500); assertTrue(c.covering); assertFalse(c.awaitingStart)
        // 0.3.21：commit 不再揭开，visual-ready 才揭开
        c = c.onCommitVisible(); assertTrue(c.covering); assertTrue(c.committed)
        c = c.onVisualStateReady(); assertFalse(c.covering)
    }

    @Test fun returningToHiddenWebViewCoversUntilItsVisualStateIsReady() {
        val page = covered().onProgress(1f, now = 10L).onPageFinished(now = 20L)
        val reveal = page.onVisualStateReady().onRevealStart(2_000L)
        assertTrue(reveal.covering)
        assertFalse(reveal.awaitingStart)
        assertFalse(reveal.finished)
        assertEquals(0L, reveal.finishedAt)
        assertFalse(reveal.visualReady)
        assertFalse(reveal.onVisualStateReady().covering)
    }

    @Test fun pageInitiatedNavigationCoversAtPageStarted() {
        var c = NavCover().onPageStarted(10)
        assertTrue(c.covering)
        c = c.onVisualStateReady()
        assertFalse(c.covering)
    }

    @Test fun backForwardCacheHitNeverCovers() {
        var c = NavCover().expect(NavIntent.HISTORY, 100).onPageStarted(200)
        assertFalse("缓存命中先不盖", c.covering)
        assertTrue(c.waitingHistoryCommit)
        c = c.tick(200 + NavCover.HISTORY_MISS_MS - 1)
        assertFalse("150ms 内提交则始终不盖", c.covering)
        c = c.onCommitVisible()
        assertFalse(c.covering)
        assertFalse(c.waitingHistoryCommit)
        // 已提交后再 tick 也不会盖
        c = c.tick(200 + NavCover.HISTORY_MISS_MS + 50)
        assertFalse(c.covering)
    }

    @Test fun backForwardCacheMissCoversAfter150ms() {
        var c = NavCover().expect(NavIntent.HISTORY, 100).onPageStarted(200)
        assertFalse(c.covering)
        c = c.tick(200 + NavCover.HISTORY_MISS_MS - 1)
        assertFalse(c.covering)
        c = c.tick(200 + NavCover.HISTORY_MISS_MS)
        assertTrue("超时视为缓存未命中，盖上", c.covering)
        assertFalse(c.waitingHistoryCommit)
        c = c.onVisualStateReady()
        assertFalse(c.covering)
    }

    @Test fun reloadNeverCovers() {
        var c = NavCover().expect(NavIntent.RELOAD, 300).onPageStarted(400)
        assertFalse(c.covering)
        assertFalse(c.waitingHistoryCommit)
        c = c.tick(400 + NavCover.HISTORY_MISS_MS + 10)
        assertFalse("刷新即使超过 150ms 也不盖", c.covering)
        c = c.onCommitVisible()
        assertFalse(c.covering)
        // 意图只作用一次：下一次网页内跳转照常盖
        c = c.onPageStarted(800)
        assertTrue(c.covering)
    }

    @Test fun staleIntentExpiresAndCovers() {
        val c = NavCover().expect(NavIntent.HISTORY, 0).onPageStarted(NavCover.INTENT_TTL_MS + 1)
        assertTrue(c.covering)
        assertFalse(c.waitingHistoryCommit)
    }

    @Test fun historyIntentDoesNotCancelPendingAppLoad() {
        val c = NavCover().beginLoad(0).expect(NavIntent.HISTORY, 1).onPageStarted(2)
        assertTrue(c.covering)
        assertFalse(c.waitingHistoryCommit)
    }

    // 0.3.21：commit 只保证旧页不再被画，不代表新页内容已画好——只记 committed，不揭开；
    // 揭开只由 visual-ready 做。
    @Test fun commitVisibleAloneDoesNotUncover() {
        val c = covered().onCommitVisible()
        assertTrue("commit 到达也不揭开，等 visual-ready", c.covering)
        assertTrue(c.committed)
        assertFalse(c.onVisualStateReady().covering)
    }

    @Test fun mainFrameErrorRemovesCover() {
        assertFalse(covered().onMainFrameError().covering)
        // 前进/后退等待首帧时出错，也揭开且不再因超时去盖
        var c = NavCover().expect(NavIntent.HISTORY, 0).onPageStarted(10).onMainFrameError()
        assertFalse(c.covering)
        assertFalse(c.waitingHistoryCommit)
        assertFalse(c.tick(10 + NavCover.HISTORY_MISS_MS).covering)
    }

    @Test fun userStopRemovesCoverEvenBeforeStart() {
        assertFalse(NavCover().beginLoad(0).onStop().covering)
        assertFalse(NavCover().beginLoad(0).onStop().awaitingStart)
        assertFalse(covered().onStop().covering)
    }

    @Test fun pageFinishedRemovesCoverAfterStart() {
        // 0.3.19：正常导航下首帧未提交时，完成事件不揭开——慢网页资源跑完但首帧
        // 还没提交，揭开会露出白底 WebView；首帧提交后再完成才揭开。
        // 0.3.21：完成事件本身永远不揭开——揭开只由 visual-ready 做；commit 只记数。
        assertTrue(covered().onPageFinished().covering)
        assertFalse(covered().onCommitVisible().onVisualStateReady().onPageFinished().covering)
        assertTrue(NavCover().beginLoad(0).onPageFinished().covering)
    }

    // 0.3.19：慢网页——进度 100% 但首帧未提交时仍盖住，等 onCommitVisible 再揭开。
    // 0.3.21：等 visual-ready 再揭开；commit 只记 committed，不揭开。
    @Test fun slowPageProgressHundredKeepsCoverUntilVisualReady() {
        var c = covered()
        c = c.onProgress(1.0f)
        assertTrue("慢网页进度 100% 但内容未画好时仍盖住", c.covering)
        assertTrue(c.progressDone)
        c = c.onCommitVisible()
        assertTrue("commit 到达也不揭开", c.covering)
        assertTrue(c.committed)
        c = c.onVisualStateReady()
        assertFalse(c.covering)
        assertTrue(c.visualReady)
    }

    // 0.3.19：慢网页——完成事件先于首帧提交时仍盖住，等 onCommitVisible 再揭开。
    // 0.3.21：等 visual-ready 再揭开。
    @Test fun slowPageFinishBeforeCommitKeepsCoverUntilVisualReady() {
        var c = covered()
        c = c.onPageFinished()
        assertTrue("慢网页完成事件先于内容画好时仍盖住", c.covering)
        c = c.onCommitVisible()
        assertTrue("commit 到达也不揭开", c.covering)
        c = c.onVisualStateReady()
        assertFalse(c.covering)
    }

    // 0.3.20：慢网页 + 漏掉 onPageStarted——进度 100% 与完成事件都先于首帧提交时仍盖住，
    // 等 onPageCommitVisible 再揭开（0.3.19 的慢网页测试只覆盖已 onPageStarted 的场景）。
    // 0.3.21：等 visual-ready 再揭开。
    @Test fun missedPageStartedSlowPageKeepsCoverUntilVisualReady() {
        var c = NavCover().beginLoad(0, fromUrl = "https://a.com/p", targetUrl = "https://b.com/")
        c = c.onProgress(1.0f, "https://b.com/")
        assertTrue("慢网页进度 100% 但内容未画好时仍盖住", c.covering)
        assertTrue(c.progressDone)
        c = c.onPageFinished("https://b.com/")
        assertTrue("慢网页完成事件先于内容画好时仍盖住", c.covering)
        c = c.onCommitVisible("https://b.com/")
        assertTrue("commit 到达也不揭开", c.covering)
        c = c.onVisualStateReady()
        assertFalse(c.covering)
        assertTrue(c.visualReady)
    }

    @Test fun renderProcessGoneRemovesCover() {
        assertFalse(covered().onRenderProcessGone().covering)
        assertFalse(NavCover().beginLoad(0).onRenderProcessGone().awaitingStart)
    }

    @Test fun leaveTabRemovesCoverSoItCannotLeak() {
        assertFalse(covered().onLeaveTab().covering)
        var c = NavCover().expect(NavIntent.HISTORY, 0).onPageStarted(10).onLeaveTab()
        assertFalse(c.waitingHistoryCommit)
        assertFalse(c.tick(10 + NavCover.HISTORY_MISS_MS).covering)
    }

    @Test fun downloadOrScriptAbortUncovers() {
        assertFalse(NavCover().beginLoad(0).abort().covering)
    }

    @Test fun safetyTimeoutRemovesCover() {
        val c = NavCover().beginLoad(0)
        assertTrue(c.tick(NavCover.TIMEOUT_MS).covering)
        assertFalse(c.tick(NavCover.TIMEOUT_MS + 1).covering)
        // 缓存未命中盖上之后，同样受 20 秒超时约束
        val miss = NavCover().expect(NavIntent.HISTORY, 0).onPageStarted(0).tick(NavCover.HISTORY_MISS_MS)
        assertTrue(miss.covering)
        assertFalse(miss.tick(NavCover.HISTORY_MISS_MS + NavCover.TIMEOUT_MS + 1).covering)
    }

    @Test fun coverColorsMatchStripFallbacks() {
        assertEquals(0xFFFFFFFF, NavCover.coverArgb(false))
        assertEquals(0xFF16181E, NavCover.coverArgb(true))
    }

    @Test fun progressShownWhileCovering() {
        assertEquals(0.08f, NavCover.shownProgress(true, 1f)!!, 0f)
        assertEquals(0.4f, NavCover.shownProgress(true, 0.4f)!!, 0f)
        assertNull(NavCover.shownProgress(false, 1f))
        // 0.3.20：资源跑完但内容未画好时，进度条停在最后一格，别消失
        assertEquals(0.99f, NavCover.shownProgress(false, 1f, visualReady = false)!!, 0f)
        assertEquals(0.99f, NavCover.shownProgress(true, 1f, visualReady = false)!!, 0f)
        assertNull(NavCover.shownProgress(false, 1f, visualReady = true))
        assertNull(NavCover.shownProgress(false, 0f, visualReady = false))
    }

    @Test fun sameDocumentNavigationDoesNotCoverAndVisitedHistoryAbortsAwaitingStart() {
        assertTrue(NavCover.sameDocument("https://a.com/p", "https://a.com/p#sec"))
        assertTrue(NavCover.sameDocument("https://a.com/p/", "https://a.com/p#sec"))
        assertFalse(NavCover.sameDocument("https://a.com/p", "https://a.com/other"))
        assertFalse(NavCover.sameDocument(null, "https://a.com/p"))
        // 误对同文档调用了 beginLoad：没有 onPageStarted，只改 fragment 的 history 更新必须揭开
        val waiting = NavCover().beginLoad(0, fromUrl = "https://a.com/p", targetUrl = "https://a.com/p#sec")
        assertTrue(waiting.covering)
        assertTrue(waiting.awaitingStart)
        val after = waiting.onVisitedHistory("https://a.com/p#sec")
        assertFalse(after.covering)
        assertFalse(after.awaitingStart)
        // 已经 onPageStarted 的正常导航：visited history 不得误揭
        val real = NavCover().beginLoad(0, fromUrl = "https://a.com/p", targetUrl = "https://b.com/").onPageStarted(1)
        assertTrue(real.covering)
        assertTrue(real.onVisitedHistory("https://b.com/").covering)
        // commit 在 awaitingStart 时也不揭（等真正开始或 visited history）
        assertTrue(NavCover().beginLoad(0, fromUrl = "https://a.com/p", targetUrl = "https://b.com/").onCommitVisible().covering)
        assertFalse(NavCover().beginLoad(0).onPageStarted(1).onVisualStateReady().covering)
    }

    @Test fun visitedHistoryUncoversOnlyFragmentChangeNotPushState() {
        val load = NavCover().beginLoad(0, fromUrl = "https://a.com/old", targetUrl = "https://b.com/new")
        // 旧页 pushState 只改 hash：不得揭开
        assertTrue(load.onVisitedHistory("https://a.com/old#x").covering)
        assertTrue(load.onVisitedHistory("https://a.com/old#x").awaitingStart)
        // 旧页 pushState 改 path：不得揭开
        assertTrue(load.onVisitedHistory("https://a.com/other").covering)
        // 真正的同文档目标（只差 fragment）才揭开
        val hash = NavCover().beginLoad(0, fromUrl = "https://a.com/p", targetUrl = "https://a.com/p#sec")
        assertFalse(hash.onVisitedHistory("https://a.com/p#sec").covering)
    }

    @Test fun historyMissPollIsNotDelayedByOneSecondTimeoutTick() {
        val c = NavCover().expect(NavCover.NavIntent.HISTORY, 0).onPageStarted(100)
        assertTrue(c.waitingHistoryCommit)
        assertFalse(c.covering)
        assertEquals(NavCover.HISTORY_MISS_MS, c.nextPollDelay(100))
        assertEquals(50L, c.nextPollDelay(200))
        // 已在盖板超时轮询时，间隔最多 1 秒；进入 waitingHistory 后必须立刻按 150ms 重算
        val covered = NavCover().beginLoad(0)
        assertTrue(covered.nextPollDelay(0) <= 1_000L)
        assertTrue(c.nextPollDelay(100) <= NavCover.HISTORY_MISS_MS)
        assertTrue(c.nextPollDelay(100) < 1_000L)
    }

    // 0.3.20：真机漏掉 onPageStarted 时，完成事件也不直接揭开——首帧未提交时仍盖住，
    // 等 onPageCommitVisible（目标页首帧提交）再揭开。0.3.16 的地址兜底不再单独揭开。
    // 0.3.21：等 visual-ready 再揭开；commit 只记数。
    @Test fun missedPageStartedTargetFinishStaysCoveredUntilVisualReady() {
        val c = NavCover().beginLoad(0, fromUrl = "https://a.com/p", targetUrl = "https://b.com/")
        assertTrue(c.awaitingStart)
        assertTrue(c.onPageFinished("https://b.com/").covering)
        assertTrue(c.onPageFinished("https://b.com/#top").covering)
        assertFalse(c.onPageFinished("https://b.com/").onVisualStateReady().covering)
    }

    // 0.3.20：真机漏掉 onPageStarted 且本次进度已到 100% 时，完成事件也不直接揭开——
    // 首帧未提交时仍盖住（慢网页进度 100% 但首帧未提交，揭开会露出白底）；首帧提交后才揭开。
    // 0.3.21：等 visual-ready 再揭开。
    @Test fun missedPageStartedProgressDoneStaysCoveredUntilVisualReady() {
        val c = NavCover().beginLoad(0, fromUrl = "https://a.com/p", targetUrl = "https://b.com/")
            .onProgress(0.99f, null)
        assertTrue(c.progressDone)
        assertTrue(c.covering)
        assertTrue(c.onPageFinished("https://a.com/p").covering)
        assertFalse(c.onPageFinished("https://a.com/p").onVisualStateReady().covering)
    }

    // 0.3.16：上面两条兜底不得误揭旧页残留——进度未到 100% 时，旧页的 finish 仍要盖住。
    @Test fun missedPageStartedStaleFinishStaysCovered() {
        val c = NavCover().beginLoad(0, fromUrl = "https://a.com/p", targetUrl = "https://b.com/")
        assertTrue(c.onPageFinished("https://a.com/p").covering)
        assertTrue(c.onPageFinished().covering)
        assertTrue(c.onPageFinished("https://a.com/p").awaitingStart)
    }

    // 0.3.16：真机漏掉 onPageStarted 时，目标页首帧提交 → 记 committed；旧页首帧提交 → 不记。
    // 0.3.21：commit 只记数，不揭开。
    @Test fun missedPageStartedCommitVisibleMarksCommittedByUrl() {
        val load = NavCover().beginLoad(0, fromUrl = "https://a.com/p", targetUrl = "https://b.com/")
        assertTrue(load.onCommitVisible("https://b.com/").committed)
        assertTrue(load.onCommitVisible("https://b.com/").covering)
        assertFalse(load.onCommitVisible("https://a.com/p").committed)
        assertTrue(load.onCommitVisible("https://a.com/p").covering)
        assertFalse(load.onCommitVisible().committed)
        assertTrue(load.onCommitVisible("https://c.com/other").committed)
    }

    // 0.3.20：进度到 100% 也不直接揭开——只代表资源跑完，不代表首帧已提交；首帧未提交
    // 时只记 progressDone，等 onPageCommitVisible 再揭开。进度 99% 但地址仍是旧页时
    // 同样只记进度不揭开。
    // 0.3.21：等 visual-ready 再揭开。
    @Test fun missedPageStartedProgressToOneHundredStaysCoveredUntilVisualReady() {
        val load = NavCover().beginLoad(0, fromUrl = "https://a.com/p", targetUrl = "https://b.com/")
        assertTrue(load.onProgress(1.0f, "https://b.com/").covering)
        assertTrue(load.onProgress(1.0f, "https://a.com/p").covering)
        assertTrue(load.onProgress(1.0f, "https://b.com/").progressDone)
        assertFalse(load.onProgress(1.0f, "https://b.com/").onVisualStateReady().covering)
        val still = load.onProgress(0.99f, "https://a.com/p")
        assertTrue(still.covering)
        assertTrue(still.progressDone)
        assertTrue(still.onPageFinished("https://a.com/p").covering)
    }

    // 0.3.20：目标页重定向回旧页地址——完成地址是旧页、WebView 当前地址也是旧页时，
    // 完成事件也不直接揭开，首帧未提交时仍盖住；首帧提交（提交地址与当前地址一致）才揭开。
    // 0.3.21：等 visual-ready 再揭开。
    @Test fun missedPageStartedRedirectFinishStaysCoveredUntilVisualReady() {
        val c = NavCover().beginLoad(0, fromUrl = "https://a.com/p", targetUrl = "https://b.com/")
        assertTrue(c.onPageFinished("https://a.com/p", "https://a.com/p").covering)
        assertTrue(c.onPageFinished("https://a.com/p/", "https://a.com/p").covering)
        assertFalse(c.onPageFinished("https://a.com/p", "https://a.com/p").onVisualStateReady().covering)
    }

    // 0.3.17：上面一条不得误揭旧页残留——完成地址是旧页，但 WebView 当前地址已是新页 → 继续盖。
    @Test fun missedPageStartedStaleFinishWithNewCurrentUrlStaysCovered() {
        val c = NavCover().beginLoad(0, fromUrl = "https://a.com/p", targetUrl = "https://b.com/")
        assertTrue(c.onPageFinished("https://a.com/p", "https://b.com/").covering)
        assertTrue(c.onPageFinished("https://a.com/p", "https://b.com/").awaitingStart)
    }

    // 0.3.20：完成地址拿不到、但本次进度已到 100% 时也不直接揭开——首帧未提交时仍盖住，
    // 等 onPageCommitVisible 再揭开；进度未到时同样继续等。
    // 0.3.21：等 visual-ready 再揭开。
    @Test fun missedPageStartedFinishNullUrlStaysCoveredUntilVisualReady() {
        val c = NavCover().beginLoad(0, fromUrl = "https://a.com/p", targetUrl = "https://b.com/")
            .onProgress(0.99f, null)
        assertTrue(c.progressDone)
        assertTrue(c.covering)
        assertTrue(c.onPageFinished(null).covering)
        assertFalse(c.onPageFinished(null).onVisualStateReady().covering)
        val noProgress = NavCover().beginLoad(0, fromUrl = "https://a.com/p", targetUrl = "https://b.com/")
        assertTrue(noProgress.onPageFinished(null).covering)
    }

    // 0.3.17：提交的就是当前正显示的文档（重定向回旧页）→ 记 committed；旧页残留的提交、
    // 当前地址已是新页 → 不记。0.3.21：commit 只记数，不揭开。
    @Test fun missedPageStartedCommitVisibleWithCurrentUrlMarksCommitted() {
        val load = NavCover().beginLoad(0, fromUrl = "https://a.com/p", targetUrl = "https://b.com/")
        assertTrue(load.onCommitVisible("https://a.com/p", "https://a.com/p").committed)
        assertTrue(load.onCommitVisible("https://a.com/p", "https://a.com/p").covering)
        assertFalse(load.onCommitVisible("https://a.com/p", "https://b.com/").committed)
        assertTrue(load.onCommitVisible("https://a.com/p", "https://b.com/").covering)
    }

    // —— 0.3.21：visual-ready 门控与漏信号兜底 ——

    // 0.99 分支不再揭开：进度在 [0.99, 1.0) 只记 progressDone，等 visual-ready。
    @Test fun progress99DoesNotUncoverWithoutVisualReady() {
        val c = covered().onProgress(0.99f)
        assertTrue(c.covering)
        assertTrue(c.progressDone)
        assertFalse(c.onVisualStateReady().covering)
    }

    // 完成 + 进度 100% 后 2.5 秒内无 visual-ready：不立即揭开，宽限到了才兜底揭开并置 visualMissed。
    @Test fun finishAndFullProgressWithoutVisualReadyGraceThenFallbackUncovers() {
        var c = covered(now = 0L)
        c = c.onProgress(1.0f, null, now = 100L)
        assertTrue(c.progressDone)
        c = c.onPageFinished(null, null, now = 200L)
        assertTrue("完成 + 100% 后 2.5 秒内仍盖住", c.covering)
        assertEquals(200L, c.finishedAt)
        c = c.tick(200L + NavCover.VISUAL_MISS_MS - 1)
        assertTrue("宽限未到仍盖住", c.covering)
        assertFalse(c.visualMissed)
        c = c.tick(200L + NavCover.VISUAL_MISS_MS)
        assertFalse("宽限到了兜底揭开", c.covering)
        assertTrue(c.visualMissed)
        // 0.3.23：兜底触发后保留 finishedAt，供界面算「距完成 ≥ 4 秒」才探空白。
        assertEquals(200L, c.finishedAt)
        // 兜底只触发一次：再 tick 不重复置标记
        val again = c.tick(200L + NavCover.VISUAL_MISS_MS + 5_000L)
        assertTrue(again.visualMissed)
        assertFalse(again.covering)
    }

    // 0.3.23：兜底重载每个导航链最多一次——自动重载走 RELOAD 意图，不再重新盖板、
    // 不再重新武装兜底；第二次仍空白不再兜底，只等 20 秒超时。
    // 手动刷新与新导航都会把预算清零。
    @Test fun visualMissReloadAtMostOncePerNavigation() {
        assertEquals(1, NavCover.MAX_AUTO_RELOADS)
        var c = covered(now = 0L)
            .onProgress(1.0f, null, now = 100L)
            .onPageFinished(null, null, now = 200L)
            .tick(200L + NavCover.VISUAL_MISS_MS)
        assertTrue(c.visualMissed)
        // 第一次自动重载：计数 1，走 RELOAD 意图，不盖板，onPageStarted 保留计数
        c = c.markReloadAttempted()
        assertEquals(1, c.reloadCount)
        assertTrue(c.reloadAttempted)
        assertFalse(c.visualMissed)
        c = c.expect(NavIntent.RELOAD, 3_000L).onPageStarted(3_001L)
        assertFalse("自动重载不再重新盖板", c.covering)
        assertEquals(1, c.reloadCount)
        assertFalse("重载后兜底不再武装：完成事件清零", c.finished)
        assertEquals(0L, c.finishedAt)
        // 第二次仍空白：预算用完，兜底不再触发
        c = c.onProgress(1.0f, null, now = 3_100L)
            .onPageFinished(null, null, now = 3_200L)
            .tick(3_200L + NavCover.VISUAL_MISS_MS)
        assertFalse("预算用完不再兜底", c.visualMissed)
        assertEquals(1, c.reloadCount)
        assertFalse("自动重载后不再盖板", c.covering)
        // 手动刷新清零预算；新导航也清零
        assertEquals(0, c.resetAutoReloads().reloadCount)
        assertFalse(c.beginLoad(10_000L).reloadAttempted)
        assertEquals(0, c.beginLoad(10_000L).reloadCount)
    }

    // 0.3.22：进度卡在 0.99 也能武装兜底——完成事件已到、进度 0.99 时记 finishedAt，
    // 2.5 秒后兜底揭开。记时 ≠ 揭开，0.99 本身仍不揭开（见 progress99DoesNotUncoverWithoutVisualReady）。
    @Test fun progress99ArmsVisualMissFallback() {
        var c = covered(now = 0L)
        c = c.onPageFinished(null, null, now = 100L)
        c = c.onProgress(0.99f, null, now = 200L)
        assertTrue(c.progressDone)
        assertEquals(200L, c.finishedAt)
        assertTrue(c.tick(200L + NavCover.VISUAL_MISS_MS - 1).covering)
        val missed = c.tick(200L + NavCover.VISUAL_MISS_MS)
        assertFalse(missed.covering)
        assertTrue(missed.visualMissed)
    }

    // 0.3.27：完成事件已到、进度仍卡在 0.99 以下时，使用有界宽限揭开；不自动重载。
    @Test fun finishWithoutProgressArmsBoundedFallback() {
        var c = covered(now = 0L).onPageFinished(null, null, now = 100L)
        assertEquals("旧语义：进度未到时不写 finishedAt", 0L, c.finishedAt)
        assertEquals(100L, c.finishedNoProgressAt)
        assertEquals(
            100L + NavCover.NO_PROGRESS_VISUAL_MISS_MS,
            c.visualMissDeadline(),
        )
        assertTrue(c.tick(100L + NavCover.NO_PROGRESS_VISUAL_MISS_MS - 1).covering)
        c = c.tick(100L + NavCover.NO_PROGRESS_VISUAL_MISS_MS)
        assertFalse("有界兜底必须揭开，不能等到 20 秒", c.covering)
        assertTrue(c.visualMissed)
        // 兜底只揭开，不自动重载：reloadCount 仍为 0。
        assertEquals(0, c.reloadCount)
    }

    @Test fun lateOldPageFinishAfterPageStartedIsIgnored() {
        var c = NavCover().beginLoad(0L, fromUrl = "https://a.com/p", targetUrl = "https://b.com/")
        c = c.onPageStarted(10L).onProgress(1.0f, "https://b.com/", now = 20L)
        val afterOld = c.onPageFinished("https://a.com/p", "https://b.com/", now = 30L)
        assertFalse("迟到的旧页完成不得置 finished", afterOld.finished)
        assertEquals(0L, afterOld.finishedNoProgressAt)
        val afterNew = c.onPageFinished("https://b.com/", "https://b.com/", now = 40L)
        assertTrue(afterNew.finished)
        assertEquals(40L, afterNew.finishedNoProgressAt)
    }

    @Test fun revealFallbackIsBounded() {
        val reveal = covered(now = 0L)
            .onPageFinished(null, null, now = 100L)
            .onVisualStateReady()
            .onRevealStart(2_000L)
        assertTrue(reveal.covering)
        assertTrue(NavCover.REVEAL_FALLBACK_MS > 0L)
        assertTrue("reveal 兜底必须短于普通 20 秒", NavCover.REVEAL_FALLBACK_MS < NavCover.TIMEOUT_MS)
        assertFalse(reveal.onStop().covering)
    }

    // 0.3.23：完成事件迟迟不来时不再另起第二条计时线——只有进度 ≥ 0.99、完成事件
    // 没到时，兜底永不武装（流式响应 / 长连接的页面进度到 0.99 后完成事件可能还要
    // 等一阵，不应被当成漏信号揭开重载）；只等 20 秒超时。轮询间隔也不再按
    // 第二条计时线算，只剩 20 秒超时那档（最多 1 秒）。
    @Test fun progress99WithoutFinishNeverArmsFallback() {
        var c = covered(now = 0L).onProgress(1.0f, null, now = 100L)
        assertEquals(0L, c.finishedAt)
        assertEquals(0L, c.visualMissDeadline())
        assertTrue(c.tick(100L + 5_000L).covering)
        assertFalse(c.tick(100L + 5_000L).visualMissed)
        assertTrue(c.tick(100L + 10_000L).covering)
        assertFalse(c.tick(100L + 10_000L).visualMissed)
        val armed = covered(now = 0L).onProgress(1.0f, null, now = 100L)
        assertEquals(1_000L, armed.nextPollDelay(4_500L))
    }

    // 0.3.23：20 秒超时只揭开、不重载、不探空白——超时本身多是网络慢，重载只会更慢。
    @Test fun safetyTimeoutOnlyUncoversWithoutReload() {
        val timedOut = NavCover().beginLoad(0).tick(NavCover.TIMEOUT_MS + 1)
        assertFalse(timedOut.covering)
        assertFalse("超时不置 visualMissed，不探空白、不重载", timedOut.visualMissed)
        assertEquals(0, timedOut.reloadCount)
        assertFalse(NavCover().beginLoad(0).onStop().visualMissed)
    }

    // onPageStarted 漏掉时，完成 + 100% 同样能武装兜底计时（Chromium 漏信号的主战场）。
    @Test fun missedPageStartedFinishArmsVisualMissFallback() {
        var c = NavCover().beginLoad(0, fromUrl = "https://a.com/p", targetUrl = "https://b.com/")
        c = c.onProgress(1.0f, "https://b.com/", now = 100L)
        // 旧页残留的完成不武装兜底
        assertEquals(0L, c.onPageFinished("https://a.com/p").finishedAt)
        c = c.onPageFinished("https://b.com/", "https://b.com/", now = 200L)
        assertEquals(200L, c.finishedAt)
        assertTrue(c.tick(200L + NavCover.VISUAL_MISS_MS - 1).covering)
        val missed = c.tick(200L + NavCover.VISUAL_MISS_MS)
        assertFalse(missed.covering)
        assertTrue(missed.visualMissed)
    }

    // visual-ready 到达后，前进 / 后退的缓存等待也清掉（否则 150ms 后误盖）。
    @Test fun visualReadyClearsWaitingHistoryCommit() {
        var c = NavCover().expect(NavIntent.HISTORY, 0).onPageStarted(10)
        assertTrue(c.waitingHistoryCommit)
        c = c.onVisualStateReady()
        assertFalse(c.waitingHistoryCommit)
        assertFalse(c.tick(10 + NavCover.HISTORY_MISS_MS).covering)
    }

    // 兜底轮询不晚于宽限：nextPollDelay 按 visual-miss 剩余时间算。
    @Test fun visualMissPollDelayFollowsGraceDeadline() {
        val c = covered(now = 0L)
            .onProgress(1.0f, null, now = 100L)
            .onPageFinished(null, null, now = 200L)
        assertEquals(1_000L, c.nextPollDelay(700L)) // 剩余 2000ms，但轮询间隔最多 1 秒
        assertEquals(700L, c.nextPollDelay(2_000L))
        assertEquals(1L, c.nextPollDelay(200L + NavCover.VISUAL_MISS_MS - 1))
    }
}
