package com.seleneling.browser

import android.os.Looper
import androidx.compose.ui.graphics.Color
import com.seleneling.browser.crash.CrashLogStore
import com.seleneling.browser.crash.RenderProcessRecovery
import com.seleneling.browser.download.DownloadItem
import com.seleneling.browser.download.DownloadPresentation
import com.seleneling.browser.download.DownloadSpeedTracker
import com.seleneling.browser.download.DownloadSpeeds
import com.seleneling.browser.download.DownloadStatus
import com.seleneling.browser.script.ScriptFileIo
import com.seleneling.browser.script.UserScriptMatcher
import com.seleneling.browser.script.UserScriptParser
import com.seleneling.browser.script.UserScriptStore
import com.seleneling.browser.settings.BrowserSettings
import com.seleneling.browser.settings.CapsuleAction
import com.seleneling.browser.settings.CapsuleGesture
import com.seleneling.browser.settings.CapsuleGestureMap
import com.seleneling.browser.settings.SettingsStore
import com.seleneling.browser.tab.PersistedTabsCodec
import com.seleneling.browser.tab.RecentlyClosedCodec
import com.seleneling.browser.ui.CssColors
import com.seleneling.browser.ui.chrome.IslandGesture
import com.seleneling.browser.ui.chrome.IslandGestures
import com.seleneling.browser.ui.chrome.IslandTransparent
import com.seleneling.browser.ui.theme.resolveDark
import com.seleneling.browser.ui.theme.ThemeMode
import com.seleneling.browser.ui.theme.LyWindowBackground
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Release035Test {

    @After fun resetSpeeds() {
        DownloadSpeedTracker.reset()
        CrashLogStore.noteCurrentPage(null, incognito = false)
    }

    // —— 已确认：3a9c983 未实现 onRenderProcessGone，这是 0.3.5 的首要崩溃原因 ——

    @Test fun renderProcessGone_firstCrashAutoReloadsCurrentPage() {
        val plan = RenderProcessRecovery.plan("https://github.com/ling552", "落月", now = 1_000L, lastCrashAtMs = null)
        assertEquals("https://github.com/ling552", plan.url)
        assertTrue(plan.autoReload)
        assertTrue(plan.showRecovery)
    }

    @Test fun renderProcessGone_blankUrlDoesNotAutoReload() {
        val plan = RenderProcessRecovery.plan("about:blank", "", now = 1L, lastCrashAtMs = null)
        assertEquals("", plan.url)
        assertFalse(plan.autoReload)
        assertTrue(plan.showRecovery)
    }

    @Test fun renderProcessGone_loopShowsRecoveryWithoutAutoReload() {
        val first = 10_000L
        val second = first + RenderProcessRecovery.LOOP_WINDOW_MS - 1
        val plan = RenderProcessRecovery.plan("https://a.test/", "A", now = second, lastCrashAtMs = first)
        assertFalse(plan.autoReload)
        assertTrue(plan.showRecovery)
        assertEquals("https://a.test/", plan.url)
    }

    @Test fun renderProcessGone_afterWindowAutoReloadsAgain() {
        val plan = RenderProcessRecovery.plan(
            "https://a.test/", "A",
            now = 10_000L + RenderProcessRecovery.LOOP_WINDOW_MS + 1,
            lastCrashAtMs = 10_000L,
        )
        assertTrue(plan.autoReload)
    }

    @Test fun renderProcessGone_multiTabOnlyCurrentReloadsUnmatchedDestroyed() {
        class Tab(val id: String, var url: String, var title: String = id) {
            var view: String? = "view-$id"
            var pendingUrl: String? = null
            var renderCrashed = false
            var renderCrashUrl = ""
            var lastCrashAt: Long? = null
            var reloadCount = 0
            val destroyedViews = mutableListOf<String>()
        }
        val current = Tab("current", "https://current.test/page", "Current")
        val background = Tab("bg", "https://bg.test/secret?x=1", "Background")
        val healthy = Tab("healthy", "https://healthy.test/", "Healthy")
        val tabs = listOf(current, background, healthy)
        val currentId = current.id
        val destroyedOrphans = mutableListOf<String>()
        val healthyViewBefore = healthy.view
        val currentViewBefore = current.view

        fun gone(viewId: String, now: Long) {
            val tab = tabs.firstOrNull { it.view == viewId }
            val decision = RenderProcessRecovery.decide(
                matched = tab?.let {
                    RenderProcessRecovery.MatchedTab(it.id, it.id == currentId, it.url, it.title)
                },
                now = now,
                lastCrashAtMs = tab?.lastCrashAt,
            )
            if (decision.unmatched) {
                destroyedOrphans += viewId
                return
            }
            checkNotNull(tab)
            tab.lastCrashAt = now
            tab.view?.let { tab.destroyedViews += it }
            tab.view = null
            tab.pendingUrl = decision.pendingUrl
            tab.renderCrashUrl = decision.recoveryUrl
            tab.renderCrashed = decision.showRecovery
            if (decision.autoReload && decision.recoveryUrl.isNotEmpty()) {
                tab.view = "reloaded-${tab.id}"
                tab.reloadCount++
                tab.renderCrashed = false
            }
        }

        val now = 50_000L
        gone(current.view!!, now)
        val overlayAfterCurrent = current.renderCrashed
        val recoveryUrlAfterCurrent = current.renderCrashUrl
        val viewAfterCurrent = current.view
        val reloadAfterCurrent = current.reloadCount

        gone(background.view!!, now + 1)
        // 后台结果不得覆盖当前标签的恢复状态
        assertEquals(overlayAfterCurrent, current.renderCrashed)
        assertEquals(recoveryUrlAfterCurrent, current.renderCrashUrl)
        assertEquals(viewAfterCurrent, current.view)
        assertEquals(reloadAfterCurrent, current.reloadCount)

        val unmatched = "view-orphan"
        gone(unmatched, now + 2)
        assertEquals(listOf(unmatched), destroyedOrphans)
        assertEquals(viewAfterCurrent, current.view)
        assertEquals(healthyViewBefore, healthy.view)
        assertEquals(0, healthy.reloadCount)
        assertNull(healthy.pendingUrl)
        assertFalse(healthy.renderCrashed)
        assertTrue(healthy.destroyedViews.isEmpty())
        assertEquals(currentViewBefore, current.destroyedViews.single())

        assertEquals(1, current.reloadCount)
        assertEquals("reloaded-current", current.view)
        assertFalse(current.renderCrashed)
        assertNull(current.pendingUrl)
        assertEquals("https://current.test/page", current.renderCrashUrl)

        assertEquals(0, background.reloadCount)
        assertNull(background.view)
        assertEquals("https://bg.test/secret?x=1", background.pendingUrl)
        assertFalse(background.renderCrashed)
        assertEquals(listOf("view-bg"), background.destroyedViews)

        val orphan = RenderProcessRecovery.decide(null, now)
        assertTrue(orphan.unmatched)
        assertNull(orphan.tabId)
        assertFalse(orphan.autoReload)
        assertFalse(orphan.showRecovery)
        assertNull(orphan.pendingUrl)
    }

    // —— UserScriptStore 文件读写离开主线程 ——

    @Test fun userScriptStore_readWriteLeaveMainThread() {
        val app = RuntimeEnvironment.getApplication()
        val store = UserScriptStore(app)
        val main = Looper.getMainLooper().thread
        assertEquals(main, Thread.currentThread())
        val src = "// ==UserScript==\n// @name IoCheck\n// @match https://a.test/*\n// ==/UserScript==\nconsole.log(1);"
        val installed = store.install(src, emptySet(), null)
        assertNotNull(ScriptFileIo.lastIoThread)
        assertNotEquals("writeText must leave the main thread", main, ScriptFileIo.lastIoThread)
        val text = store.readSource(installed)
        assertTrue(text.contains("console.log(1)"))
        assertNotEquals("readText must leave the main thread", main, ScriptFileIo.lastIoThread)
    }

    @Test fun userScriptParser_fuzzInvalidInputsDoNotThrow() {
        val cases = listOf(
            "",
            "not a script",
            "// ==UserScript==\n// @name only",
            "// ==UserScript==\n// @match [\n// ==/UserScript==",
            "// ==UserScript==\n// @match *://[::1]/*\n// @exclude (\n// ==/UserScript==\n",
            "// ==UserScript==\n// @name ${"x".repeat(10_000)}\n// @include ${"*".repeat(200)}\n// ==/UserScript==",
            "{",
            "\u0000\u0001",
        )
        cases.forEach { raw ->
            val meta = UserScriptParser.parse(raw)
            assertTrue(meta.name.isNotBlank())
            UserScriptMatcher.matches("https://example.com/", meta)
            UserScriptMatcher.matchPattern("https://example.com/a", raw.take(80))
        }
    }

    // —— 崩溃日志 ——

    @Test fun crashLogStore_keepsLastFiveAndFormatsStack() {
        val dir = File(RuntimeEnvironment.getApplication().cacheDir, "crash-test-${System.nanoTime()}").apply { mkdirs() }
        val store = CrashLogStore(dir)
        repeat(7) { i ->
            store.record(IllegalStateException("boom-$i"), "设备：测试机", now = 1_700_000_000_000L + i)
        }
        assertEquals(CrashLogStore.KEEP, store.list().size)
        val text = store.latestText()
        assertNotNull(text)
        assertTrue(text!!.contains("boom-6"))
        assertTrue(text.contains("IllegalStateException"))
        assertTrue(text.contains("设备：测试机"))
        assertFalse(store.list().any { it.readText().contains("boom-0") })
        assertFalse(store.list().any { it.readText().contains("boom-1") })
    }

    @Test fun crashLogStore_recordsOnlyUrlHostAndRedactsCookies() {
        assertEquals("github.com", CrashLogStore.redactPageUrl("https://github.com/ling552/Oxbrowser?tab=readme#frag"))
        assertEquals("a.test", CrashLogStore.redactPageUrl("https://user:pass@a.test:8443/secret?cookie=abc#x"))
        assertEquals("192.168.1.8", CrashLogStore.redactPageUrl("http://192.168.1.8/admin"))
        assertNull(CrashLogStore.redactPageUrl("about:blank"))
        assertNull(CrashLogStore.redactPageUrl(""))
        assertNull(CrashLogStore.redactPageUrl(null))
        assertNull(CrashLogStore.redactPageUrl("file:///data/data/com.seleneling.browser/cache/x"))

        val dir = File(RuntimeEnvironment.getApplication().cacheDir, "crash-redact-${System.nanoTime()}").apply { mkdirs() }
        val store = CrashLogStore(dir)
        val err = IllegalStateException(
            "load failed https://a.test/path?q=1#frag Cookie: sid=super-secret; Path=/",
        )
        store.record(
            err,
            deviceInfo = "设备：测试机",
            now = 1_764_000_000_000L,
            pageUrl = "https://a.test/login?next=/admin&token=abc#top",
        )
        val text = store.latestText()!!
        assertTrue(text, text.contains("页面：a.test"))
        assertFalse(text.contains("/path"))
        assertFalse(text.contains("q=1"))
        assertFalse(text.contains("#frag"))
        assertFalse(text.contains("/login"))
        assertFalse(text.contains("next="))
        assertFalse(text.contains("token=abc"))
        assertFalse(text.contains("super-secret"))
        assertFalse(text.contains("sid="))
        assertTrue(text, text.contains("页面：a.test") && text.contains("a.test"))
        assertTrue(text, text.contains("Cookie: [redacted]") || text.contains("Cookie:[redacted]"))
    }

    @Test fun crashLogStore_incognitoRecordsStackOnlyNoPage() {
        CrashLogStore.noteCurrentPage("https://secret.test/inbox?q=1#frag", incognito = true)
        assertNull(CrashLogStore.currentPageUrl)
        assertTrue(CrashLogStore.currentIsIncognito)

        val dir = File(RuntimeEnvironment.getApplication().cacheDir, "crash-incognito-${System.nanoTime()}").apply { mkdirs() }
        val store = CrashLogStore(dir)
        val err = IllegalStateException("boom at https://secret.test/inbox?q=1")
        store.record(
            err,
            deviceInfo = "设备：测试机",
            now = 1_764_000_000_000L,
            pageUrl = "https://secret.test/inbox?q=1#frag",
            incognito = true,
        )
        val text = store.latestText()!!
        assertTrue(text, text.contains("IllegalStateException"))
        assertTrue(text, text.contains("boom"))
        assertTrue(text, text.contains("时间："))
        assertFalse(text, text.contains("页面："))
        assertFalse(text, text.contains("secret.test"))
        assertFalse(text, text.contains("/inbox"))
        assertFalse(text, text.contains("q=1"))

        CrashLogStore.noteCurrentPage("https://hidden.test/private", incognito = true)
        store.record(IllegalStateException("again"), now = 1_764_000_000_001L)
        val later = store.latestText()!!
        assertFalse(later, later.contains("页面："))
        assertFalse(later, later.contains("hidden.test"))
        assertTrue(later, later.contains("again"))

        CrashLogStore.noteCurrentPage("https://a.test/x", incognito = false)
        assertEquals("https://a.test/x", CrashLogStore.currentPageUrl)
        assertFalse(CrashLogStore.currentIsIncognito)
    }

    // —— 窗口底色：应用内深色可与系统 night 不同 ——

    @Test fun windowBackground_followsInAppThemeNotSystemNight() {
        assertEquals(LyWindowBackground.LIGHT, LyWindowBackground.colorInt(resolveDark(ThemeMode.LIGHT, systemDark = true)))
        assertEquals(LyWindowBackground.DARK, LyWindowBackground.colorInt(resolveDark(ThemeMode.DARK, systemDark = false)))
        assertEquals(LyWindowBackground.DARK, LyWindowBackground.colorInt(resolveDark(ThemeMode.SYSTEM, systemDark = true)))
        assertEquals(LyWindowBackground.LIGHT, LyWindowBackground.colorInt(resolveDark(ThemeMode.SYSTEM, systemDark = false)))
        assertEquals(0xFFF5F7FB.toInt(), LyWindowBackground.LIGHT)
        assertEquals(0xFF111318.toInt(), LyWindowBackground.DARK)
        val drawable = LyWindowBackground.drawable(true)
        assertEquals(LyWindowBackground.DARK, drawable.color)
    }

    @Test fun windowBackground_lightColorResourceMatchesPalette() {
        val color = RuntimeEnvironment.getApplication().getColor(R.color.ly_background)
        assertEquals(LyWindowBackground.LIGHT, color)
    }

    @Test
    @Config(qualifiers = "night")
    fun windowBackground_nightColorResourceMatchesPalette() {
        val color = RuntimeEnvironment.getApplication().getColor(R.color.ly_background)
        assertEquals(LyWindowBackground.DARK, color)
    }

    // —— 损坏的恢复数据 ——

    @Test fun persistTabs_badDataYieldsEmpty() {
        assertTrue(PersistedTabsCodec.decode(null).tabs.isEmpty())
        assertTrue(PersistedTabsCodec.decode("").tabs.isEmpty())
        assertTrue(PersistedTabsCodec.decode("{not tabs}").tabs.isEmpty())
        assertTrue(PersistedTabsCodec.decode("v9\t0\t1").tabs.isEmpty())
        val ok = PersistedTabsCodec.decode("v2\t0\t1\n\t\nid\thttps://a.test/\t标题\t12")
        assertEquals(1, ok.tabs.size)
        assertEquals("https://a.test/", ok.tabs[0].url)
        assertTrue(RecentlyClosedCodec.decode("!!!").isEmpty())
        assertTrue(RecentlyClosedCodec.decode(null).isEmpty())
    }

    // —— 胶囊手势默认、映射、持久化 ——

    @Test fun capsuleGestures_defaultsAreLeftForwardRightBack() {
        val d = CapsuleGestureMap.DEFAULT
        assertEquals(CapsuleAction.FORWARD, d.left)
        assertEquals(CapsuleAction.BACK, d.right)
        assertEquals(CapsuleAction.REFRESH, d.down)
        assertEquals(CapsuleAction.TAB_OVERVIEW, d.doubleTap)
        assertTrue(d.waitForDoubleTap)
        assertFalse(d.with(CapsuleGesture.DOUBLE_TAP, CapsuleAction.NONE).waitForDoubleTap)
        assertEquals("无操作", CapsuleAction.NONE.label)
        assertEquals("已复制链接", CapsuleAction.COPY_LINK.doneFlash)
        assertEquals("标签页", CapsuleAction.TAB_OVERVIEW.label)
        CapsuleAction.entries.forEach { action ->
            assertTrue("${action.name} label '${action.label}' is longer than 4", action.label.length <= 4)
        }
        CapsuleGesture.entries.forEach { gesture ->
            assertTrue("${gesture.name} label '${gesture.label}' is longer than 4", gesture.label.length <= 4)
        }
        assertEquals(19, com.seleneling.browser.settings.CapsuleActionPickerItems.size)
        assertFalse(com.seleneling.browser.settings.CapsuleActionPickerItems.contains(CapsuleAction.HOME))
        com.seleneling.browser.settings.CapsuleActionPickerItems.forEach { action ->
            assertTrue("${action.name} label '${action.label}' is longer than 4", action.label.length <= 4)
        }
    }

    @Test fun capsuleGestures_persistByNameRoundTrip() {
        val saved = CapsuleGestureMap.DEFAULT.with(CapsuleGesture.LEFT, CapsuleAction.HOME)
            .with(CapsuleGesture.DOUBLE_TAP, CapsuleAction.NONE)
        val loaded = CapsuleGestureMap.fromNames(
            saved.left.name, saved.right.name, saved.down.name, saved.doubleTap.name,
        )
        assertEquals(saved, loaded)
        assertEquals(CapsuleAction.HOME, loaded.left)
        assertEquals(CapsuleAction.NONE, loaded.doubleTap)
        assertEquals(CapsuleGestureMap.DEFAULT, BrowserSettings().capsuleGestures)
    }

    @Test fun capsuleGestures_fromNamesFallsBackOnGarbage() {
        val map = CapsuleGestureMap.fromNames("NOPE", null, "SHARE", "???")
        assertEquals(CapsuleAction.FORWARD, map.left)
        assertEquals(CapsuleAction.BACK, map.right)
        assertEquals(CapsuleAction.SHARE, map.down)
        assertEquals(CapsuleAction.TAB_OVERVIEW, map.doubleTap)
    }

    @Test fun islandGestures_horizontalIs24dpAnd30Degrees() {
        assertEquals(24f, IslandGestures.THRESHOLD_DP)
        val dp = 3f
        val t = IslandGestures.THRESHOLD_DP * dp
        assertEquals(IslandGesture.BACK, IslandGestures.classify(t, 0f, t, dp = dp))
        assertEquals(IslandGesture.FORWARD, IslandGestures.classify(-t, 0f, t, dp = dp))
        assertEquals(IslandGesture.NONE, IslandGestures.classify(t - 1f, 0f, t, dp = dp))
        // 约 43°（超过 30°）不再算左右滑
        assertEquals(IslandGesture.NONE, IslandGestures.classify(t * 1.5f, t * 1.4f, t, dp = dp))
        assertEquals(com.seleneling.browser.settings.CapsuleGesture.RIGHT, IslandGestures.kind(t, 0f, t, dp = dp))
        assertEquals(com.seleneling.browser.settings.CapsuleGesture.LEFT, IslandGestures.kind(-t, 0f, t, dp = dp))
        // 0.3.20：胶囊下拉阈值从 16dp 统一到把手区的 72dp，16dp 不再算下拉刷新。
        assertEquals(null, IslandGestures.kind(0f, 16f * dp, t, dp = dp))
        assertEquals(com.seleneling.browser.settings.CapsuleGesture.DOWN, IslandGestures.kind(0f, 72f * dp, t, dp = dp))
    }

    // —— 条带：CSS 纯色，滚动收起（设计稿 39） ——

    @Test fun toolbarBand_usesCssNotAverageAndCollapsesOver48dp() {
        assertEquals(0f, IslandTransparent.BandFill.alpha)
        assertFalse(IslandTransparent.EDGE_TO_EDGE)
        val css = Color(0xFF0A84FF)
        assertEquals(css, IslandTransparent.restBandColor(css, darkPage = false))
        assertEquals(IslandTransparent.FallbackPageLight, IslandTransparent.restBandColor(null, darkPage = false))
        assertEquals(IslandTransparent.FallbackPageDark, IslandTransparent.restBandColor(null, darkPage = true))
        assertEquals(0f, IslandTransparent.scrollCollapse(0f, 3f))
        assertEquals(0.5f, IslandTransparent.scrollCollapse(24f * 3f, 3f), 0.001f)
        assertEquals(1f, IslandTransparent.scrollCollapse(48f * 3f, 3f), 0.001f)
        assertEquals(0, IslandTransparent.islandPageTop(androidx.compose.ui.unit.Dp(48f), 1f).value.toInt())
        assertEquals(48, IslandTransparent.islandPageTop(androidx.compose.ui.unit.Dp(48f), 0f).value.toInt())
    }

    @Test fun cssColors_parseHexAndRgb() {
        assertEquals(Color(0xFF0A84FF), CssColors.parse("#0A84FF"))
        val rgb = CssColors.parse("rgb(10, 132, 255)")
        assertNotNull(rgb)
        assertEquals(10, (rgb!!.red * 255).toInt())
        assertNull(CssColors.parse("rgba(0, 0, 0, 0)"))
        assertNull(CssColors.parse(""))
        assertNull(CssColors.parse("null"))
    }

    // —— 下载速率 ——

    @Test fun downloadSpeeds_formatRateAndEta() {
        assertEquals("512 B/s", DownloadSpeeds.formatRate(512))
        assertEquals("1.5 KB/s", DownloadSpeeds.formatRate(1536))
        assertEquals("2.4 MB/s", DownloadSpeeds.formatRate((2.4 * 1024 * 1024).toLong()))
        assertEquals("120 KB/s", DownloadSpeeds.formatRate(120 * 1024L))
        assertEquals("剩 5 秒", DownloadSpeeds.formatEta(5))
        assertEquals("剩 2 分", DownloadSpeeds.formatEta(120))
    }

    @Test fun downloadSpeeds_compactLineUsesSmoothedRateForRunningOnly() {
        val running = DownloadItem("r", "https://x.test/a.apk", "a.apk", null, totalBytes = 20L * 1048576,
            downloadedBytes = (8.2 * 1048576).toLong(), status = DownloadStatus.RUNNING, createdAtEpochMs = 0)
        // 无样本：沿用 0.3.3 文案
        assertEquals("下载中 41% · 8.2 / 20.0 MB", DownloadPresentation.compactLine(running))
        val t0 = 1_000L
        DownloadSpeedTracker.note(running.copy(downloadedBytes = 0), t0)
        DownloadSpeedTracker.note(running, t0 + 1_000L)
        val view = DownloadSpeedTracker.view(running, now = t0 + 1_000L)
        assertNotNull(view.bytesPerSec)
        val line = DownloadPresentation.compactLine(running, view)
        assertTrue(line, line.contains("/s"))
        assertTrue(line, line.contains("剩"))
        assertFalse(line.startsWith("下载中"))
        val paused = running.copy(status = DownloadStatus.PAUSED)
        assertFalse(DownloadPresentation.compactLine(paused, DownloadSpeedTracker.view(paused)).contains("/s") && paused.status != DownloadStatus.RUNNING)
        val done = running.copy(status = DownloadStatus.COMPLETED, downloadedBytes = running.totalBytes!!, localUri = "content://x")
        assertEquals("已完成 · 20.0 MB", DownloadPresentation.compactLine(done)) // 无平均样本
        val failed = running.copy(status = DownloadStatus.FAILED, httpStatus = 403, failureReason = "x")
        assertEquals("失败 · 服务器拒绝访问 (403)", DownloadPresentation.compactLine(failed, DownloadSpeedTracker.view(failed)))

        val unknown = running.copy(id = "u", totalBytes = null, downloadedBytes = (3.2 * 1048576).toLong())
        DownloadSpeedTracker.reset()
        DownloadSpeedTracker.note(unknown.copy(downloadedBytes = 0), t0)
        DownloadSpeedTracker.note(unknown, t0 + 1_000L)
        val unknownLine = DownloadPresentation.compactLine(unknown, DownloadSpeedTracker.view(unknown, now = t0 + 1_000L))
        assertTrue(unknownLine, unknownLine.contains("/s"))
        assertTrue(unknownLine, unknownLine.contains("大小未知"))
        assertFalse(unknownLine, unknownLine.contains("剩"))
        assertTrue(unknownLine, unknownLine.startsWith("3.2 MB"))
        val unknownParts = DownloadPresentation.compactParts(unknown, DownloadSpeedTracker.view(unknown, now = t0 + 1_000L))
        assertNotNull(unknownParts.rateRange)
        assertEquals("下载中 · 3.2 MB · 大小未知", DownloadPresentation.compactLine(unknown))
        assertEquals("8.2 / 20.0 MB", DownloadPresentation.formatBytesPair((8.2 * 1048576).toLong(), 20L * 1048576))
    }

    @Test fun downloadSpeeds_queueAndTotal() {
        val a = DownloadItem("a", "https://x.test/a", "a.bin", null, 100, 0, DownloadStatus.QUEUED, createdAtEpochMs = 1)
        val b = DownloadItem("b", "https://x.test/b", "b.bin", null, 100, 0, DownloadStatus.QUEUED, createdAtEpochMs = 2)
        assertEquals("等待中 · 前面还有 1 个", DownloadPresentation.compactLine(b, DownloadSpeedTracker.view(b, listOf(a, b))))
        assertNull(DownloadSpeedTracker.totalBytesPerSec(listOf(a, b)))
    }

    @Test fun defaultSettings_startAt035() {
        assertEquals(CapsuleGestureMap.DEFAULT, BrowserSettings().capsuleGestures)
    }
}
