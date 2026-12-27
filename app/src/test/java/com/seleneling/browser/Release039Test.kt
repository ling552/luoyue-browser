package com.seleneling.browser

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.seleneling.browser.contextmenu.HitKind
import com.seleneling.browser.contextmenu.PageHit
import com.seleneling.browser.download.DownloadDirectory
import com.seleneling.browser.download.DestKind
import com.seleneling.browser.download.DownloadNames
import com.seleneling.browser.download.OpenPlan
import com.seleneling.browser.download.SafTreeTarget
import com.seleneling.browser.download.DownloadActions
import com.seleneling.browser.download.DownloadEngine
import com.seleneling.browser.download.DownloadItem
import com.seleneling.browser.download.DownloadSheetInfo
import com.seleneling.browser.download.DownloadStatus
import com.seleneling.browser.download.FileDownloadTarget
import com.seleneling.browser.preview.LongPressPreview
import com.seleneling.browser.preview.PreviewDecoder
import com.seleneling.browser.preview.VideoFrameExtractor
import com.seleneling.browser.ui.source.ViewSourceHighlight
import com.seleneling.browser.preview.MediaPreview
import com.seleneling.browser.privacy.WebRtcShield
import com.seleneling.browser.privacy.adblock.AbpPattern
import com.seleneling.browser.privacy.adblock.AdblockCatalog
import com.seleneling.browser.privacy.adblock.UserRuleKind
import com.seleneling.browser.privacy.adblock.UserRules
import com.seleneling.browser.privacy.adblock.defaultEasyList
import com.seleneling.browser.privacy.adblock.Subscription
import com.seleneling.browser.privacy.adblock.CosmeticCss
import com.seleneling.browser.privacy.adblock.EasyListParser
import com.seleneling.browser.privacy.adblock.AdblockEngine
import com.seleneling.browser.privacy.adblock.AdblockFetcher
import com.seleneling.browser.privacy.adblock.AdblockState
import com.seleneling.browser.privacy.adblock.AdblockStore
import com.seleneling.browser.privacy.adblock.FilterMatcher
import com.seleneling.browser.privacy.adblock.FilterMemory
import com.seleneling.browser.privacy.adblock.RequestType
import com.seleneling.browser.privacy.adblock.UpdateInterval
import com.seleneling.browser.settings.BrowserSettings
import com.seleneling.browser.settings.SettingsStore
import com.seleneling.browser.source.ViewSource
import com.seleneling.browser.util.BoundedReads
import com.seleneling.browser.tab.BrowserTab
import com.seleneling.browser.tab.ForegroundTabs
import com.seleneling.browser.tab.LaunchIntentConsumption
import com.seleneling.browser.tab.PersistedTab
import com.seleneling.browser.tab.PersistedTabs
import com.seleneling.browser.tab.PersistedTabsCodec
import com.seleneling.browser.tab.TabBackAction
import com.seleneling.browser.tab.TabBackPolicy
import com.seleneling.browser.tab.TabHomePolicy
import com.seleneling.browser.tab.TabsStore
import com.seleneling.browser.tab.UndoCloseController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class Release039Test {

    // ---------- A. 返回到已关闭页面 / 标签 ----------

    @Test fun backOnHomeDoesNotWalkWebHistory() {
        assertEquals(
            TabBackAction.LEAVE,
            TabBackPolicy.decide(editing = false, showFind = false, showHome = true, canGoBack = true, openerStillOpen = false),
        )
    }

    @Test fun backOnFirstPageWithoutOpenerGoesHome() {
        assertEquals(
            TabBackAction.GO_HOME,
            TabBackPolicy.decide(false, false, showHome = false, canGoBack = false, openerStillOpen = false),
        )
    }

    @Test fun backOnLinkedNewTabClosesAndReturnsToOpener() {
        assertEquals(
            TabBackAction.CLOSE_AND_RETURN_TO_OPENER,
            TabBackPolicy.decide(false, false, showHome = false, canGoBack = false, openerStillOpen = true),
        )
    }

    @Test fun backUsesWebHistoryWhenNotOnHome() {
        assertEquals(
            TabBackAction.GO_BACK_IN_PAGE,
            TabBackPolicy.decide(false, false, showHome = false, canGoBack = true, openerStillOpen = true),
        )
    }

    // 0.3.22：0.3.9 的纯策略级覆盖扩展到接线层——边界下标封存旧会话，opener 只在首次导航前有效。
    @Test fun homeSessionBoundarySealsPreviousSession() {
        // P1 -> P2 -> P3，后退回主页，再从主页打开 Q：栈 [P1, P2, P3, Q]，Q 下标 3 即边界
        val urls = listOf(
            "https://p1.example/",
            "https://p2.example/",
            "https://p3.example/",
            "https://q.example/",
        )
        assertEquals(0, TabBackPolicy.backStepsToPreviousEntry(urls, 3, minIndex = 3))
        assertEquals(-1, TabBackPolicy.backStepsToPreviousEntry(urls, 3, minIndex = 0))
    }

    @Test fun openerClearedAfterFirstUserNavigation() {
        assertFalse(TabBackPolicy.shouldClearOpener("op", false, "https://r.example/", "https://q.example/"))
        assertTrue(TabBackPolicy.shouldClearOpener("op", true, "https://r.example/", "https://q.example/"))
        assertEquals(
            TabBackAction.GO_HOME,
            TabBackPolicy.decideWithNavigation(
                editing = false, showFind = false, showHome = false,
                canGoBack = false, openerStillOpen = false, loadingPendingNavigation = false,
            ),
        )
    }

    @Test fun navigationCallbackMustNotRevealHome() {
        assertFalse(TabHomePolicy.shouldRevealFromNavigation(showHome = true))
        assertTrue(TabHomePolicy.shouldRevealFromNavigation(showHome = false))
        assertFalse(TabHomePolicy.shouldLoadPending(showHome = true, pendingUrl = "https://closed.example/"))
        assertTrue(TabHomePolicy.shouldLoadPending(showHome = false, pendingUrl = "https://a.example/"))
    }

    @Test fun launchIntentNotReplayedAfterRecreation() {
        assertTrue(LaunchIntentConsumption.shouldHonorOnCreate(savedInstanceStatePresent = false))
        assertFalse(LaunchIntentConsumption.shouldHonorOnCreate(savedInstanceStatePresent = true))
    }

    @Test fun foregroundRestoreIgnoresStaleClosedTabs() {
        val disk = PersistedTabs(
            listOf(
                PersistedTab("live", "https://a.example/", "A"),
                PersistedTab("closed", "https://closed.example/", "Closed"),
            ),
            activeIndex = 1,
        )
        val live = setOf("live")
        assertEquals(setOf("closed"), ForegroundTabs.staleIds(disk, live))
        assertEquals(setOf("live"), ForegroundTabs.liveIds(disk, live))
        assertTrue("不得把已关闭的 id 再合并进当前会话", "closed" !in ForegroundTabs.liveIds(disk, live))
    }

    @Test fun codecV3PersistsShowHomeAndOpenerAndReadsV2() {
        val state = PersistedTabs(
            listOf(
                PersistedTab("a", "https://a.example/page", "A", 40, showHome = true, openerId = "op"),
                PersistedTab("b", "https://b.example/", "B", 0, showHome = false, openerId = ""),
            ),
            activeIndex = 0, savedAt = 99L,
        )
        val back = PersistedTabsCodec.decode(PersistedTabsCodec.encode(state))
        assertEquals(state, back)
        val v2 = "v2\t0\t10\nid\thttps://old.example/\tOld\t12"
        val old = PersistedTabsCodec.decode(v2)
        assertEquals("https://old.example/", old.tabs[0].url)
        assertFalse(old.tabs[0].showHome)
        assertEquals("", old.tabs[0].openerId)
        assertEquals(12, old.tabs[0].scrollY)
    }

    @Test fun closeTabPersistsImmediatelyAndIsGoneOnLoad() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val store = TabsStore(ctx)
        store.clear()
        val keep = BrowserTab("keep", "https://keep.example/", "Keep", isIncognito = false)
        val gone = BrowserTab("gone", "https://gone.example/", "Gone", isIncognito = false)
        store.save(listOf(keep, gone), "gone")
        // 关闭 gone 后立刻再 save（与 closeTab → persistTabs 相同），再 load 不得再见
        store.save(listOf(keep), "keep")
        val loaded = store.load()
        assertEquals(listOf("keep"), loaded.tabs.map { it.id })
        assertTrue(loaded.tabs.none { it.id == "gone" || it.url.contains("gone.example") })
    }

    @Test fun goingHomeIsPersistedAndRestoredAsHome() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val store = TabsStore(ctx)
        store.clear()
        val t = BrowserTab("h", "https://page.example/", "Page", isIncognito = false).apply { showHome = true }
        store.save(listOf(t), "h")
        val loaded = store.load()
        assertTrue(loaded.tabs[0].showHome)
        assertEquals("https://page.example/", loaded.tabs[0].url)
    }

    @Test fun settingsDefaultsForNewToggles() {
        val s = BrowserSettings()
        assertFalse(s.blockWebRtc)
        assertTrue(s.promptUndoOnCloseTab)
        assertEquals("", s.downloadTreeUri)
        assertEquals(WebRtcShield.SETTING_DEFAULT, s.blockWebRtc)
        assertEquals(UndoCloseController.SETTING_DEFAULT, s.promptUndoOnCloseTab)
        assertTrue(AdblockCatalog.SETTING_DEFAULT_ON)
        assertEquals(UpdateInterval.WEEK, UpdateInterval.DEFAULT)
    }

    @Test fun settingsStoreRoundTripsNewKeys() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val prefs = ctx.getSharedPreferences("luoyue_test_039_settings", Context.MODE_PRIVATE)
        prefs.edit().clear()
            .putBoolean("block_webrtc", true)
            .putBoolean("prompt_undo_close_tab", false)
            .putString("download_tree_uri", "content://com.android.externalstorage.documents/tree/primary%3ADownload")
            .commit()
        val loaded = SettingsStore.loadFromPrefs(prefs)
        assertTrue(loaded.blockWebRtc)
        assertFalse(loaded.promptUndoOnCloseTab)
        assertTrue(loaded.downloadTreeUri.contains("tree"))
    }

    // ---------- Undo ----------

    @Test fun undoCloseKeepsOnlyLatestAndExpires() {
        var now = 1_000L
        val c = UndoCloseController(timeoutMs = 5_000, now = { now })
        val first = c.onClosed("a", "Alpha", 0, false, true)
        assertNull(first)
        assertEquals("已关闭「Alpha」", c.current?.label())
        val replaced = c.onClosed("b", "Beta", 2, false, true)
        assertEquals("a", replaced?.tabId)
        assertEquals("b", c.current?.tabId)
        now = 6_000L
        assertNotNull(c.peek(5_500))
        val expired = c.expire(7_000)
        assertEquals("b", expired?.tabId)
        assertNull(c.current)
        c.onClosed("c", "C", 0, true, promptEnabled = false)
        assertNull(c.current)
    }

    // ---------- WebRTC ----------

    @Test fun webRtcScriptNeutralizesApisAndDeniesCapture() {
        val js = WebRtcShield.SCRIPT
        for (name in listOf("RTCPeerConnection", "webkitRTCPeerConnection", "RTCDataChannel", "RTCSessionDescription", "RTCIceCandidate", "getUserMedia", "enumerateDevices", "getDisplayMedia")) {
            assertTrue(name, js.contains(name))
        }
        assertFalse(WebRtcShield.SETTING_CAPTION.contains("完全禁用"))
        assertEquals("拦截网页的 WebRTC 接口和摄像头、麦克风请求，可减少真实 IP 泄露；网页视频通话将不可用", WebRtcShield.SETTING_CAPTION)
        assertFalse(WebRtcShield.SETTING_CAPTION.endsWith("。"))
        assertTrue(WebRtcShield.shouldDenyPermission(true, arrayOf(WebRtcShield.RESOURCE_VIDEO_CAPTURE)))
        assertTrue(WebRtcShield.shouldDenyPermission(true, arrayOf(WebRtcShield.RESOURCE_AUDIO_CAPTURE)))
        assertFalse(WebRtcShield.shouldDenyPermission(false, arrayOf(WebRtcShield.RESOURCE_VIDEO_CAPTURE)))
        assertFalse(WebRtcShield.shouldDenyPermission(true, arrayOf("android.webkit.resource.PROTECTED_MEDIA_ID")))
    }

    // ---------- View source ----------

    @Test fun viewSourceUsesDomAndCapsAndSearches() {
        assertTrue(ViewSource.CAPTURE_JS.contains("outerHTML"))
        assertEquals(ViewSource.TITLE, "当前页面源码（含脚本修改）")
        val quoted = "\"<html>\\n<body>Hello</body></html>\""
        val src = ViewSource.fromJsResult(quoted, "https://a.example/", "A", 1L)
        assertTrue(src.html.contains("Hello"))
        assertTrue(src.html.contains("\n"))
        assertFalse(src.truncated)
        assertEquals(listOf(1), ViewSource.searchLineIndexes(src.html, "hello"))
        val huge = "x".repeat(ViewSource.CAP_CHARS + 10)
        assertTrue(ViewSource.fromJsResult("\"" + huge + "\"", "u", "t").truncated)
    }

    // ---------- Long-press preview ----------

    @Test fun previewUsesOriginalImageAndPosterThenFrame() {
        val img = LongPressPreview.fromHit(PageHit(HitKind.IMAGE, imageUrl = "https://cdn.example/orig.jpg", imageWidth = 4000, imageHeight = 2000))
        assertEquals(MediaPreview.Image("https://cdn.example/orig.jpg", 4000, 2000), img)
        val poster = LongPressPreview.fromHit(PageHit(HitKind.VIDEO, mediaUrl = "https://cdn.example/v.mp4", posterUrl = "https://cdn.example/p.jpg"))
        assertTrue(poster is MediaPreview.VideoPoster)
        val frame = LongPressPreview.fromHit(PageHit(HitKind.VIDEO, mediaUrl = "https://cdn.example/v.mp4"))
        assertTrue(frame is MediaPreview.VideoFrameRequest)
        val incog = LongPressPreview.fromHit(PageHit(HitKind.VIDEO, mediaUrl = "https://cdn.example/v.mp4"), incognito = true)
        assertEquals(MediaPreview.Placeholder(MediaPreview.Placeholder.Kind.VIDEO), incog)
        assertEquals(
            MediaPreview.Placeholder(MediaPreview.Placeholder.Kind.VIDEO),
            LongPressPreview.finalizeFrame(LongPressPreview.FrameResult.TimedOut, "https://cdn.example/v.mp4"),
        )
    }

    // ---------- Download dir ----------

    @Test fun downloadDirectoryFallbackAndInAppWhenCustom() {
        assertEquals("Download/落月", DownloadDirectory.displayLabel(null))
        assertTrue(DownloadDirectory.shouldFallback("content://tree/x", persisted = false, treeExists = true))
        assertFalse(DownloadDirectory.isTreeUsable("content://tree/x", persisted = true, treeExists = false))
        assertTrue(DownloadDirectory.mustUseInApp(true, "https://cdn.example/a.zip"))
        assertFalse(DownloadDirectory.mustUseInApp(false, "https://cdn.example/a.zip"))
        assertEquals(100L, DownloadEngine.parseContentRangeTotal("bytes 50-99/100"))
        assertNull(DownloadEngine.parseContentRangeTotal(null))
        assertEquals(DestKind.Default, OpenPlan.of(null, persisted = false, treeExists = false, canWrite = false, alreadyNotified = false).kind)
        val invalid = OpenPlan.of("content://tree/x", persisted = false, treeExists = true, canWrite = false, alreadyNotified = false)
        assertEquals(DestKind.Fallback, invalid.kind)
        assertTrue(invalid.showFallbackToast)
        val already = OpenPlan.of("content://tree/x", persisted = false, treeExists = false, canWrite = false, alreadyNotified = true)
        assertEquals(DestKind.Fallback, already.kind)
        assertFalse(already.showFallbackToast)
        val ok = OpenPlan.of("content://tree/x", persisted = true, treeExists = true, canWrite = true, alreadyNotified = false)
        assertEquals(DestKind.Custom, ok.kind)
        assertFalse(ok.showFallbackToast)
        assertEquals("photo (1).jpg", DownloadNames.uniquify("photo.jpg", setOf("photo.jpg")))
        val dir = File(ApplicationProvider.getApplicationContext<Context>().cacheDir, "saf039").apply { mkdirs() }
        val file = File(dir, "photo.jpg")
        val target = SafTreeTarget.toFile(file)
        target.output.use { it.write(byteArrayOf(1, 2, 3)) }
        assertEquals("photo.jpg", target.commit())
        assertEquals(3, file.length().toInt())
        val doomed = File(dir, "gone.bin")
        val aborting = SafTreeTarget.toFile(doomed)
        aborting.output.use { it.write(byteArrayOf(9)) }
        aborting.abort()
        assertFalse(doomed.exists())
    }

    @Test fun downloadEngineParsesAndValidatesContentRangeStart() {
        assertEquals(50L, DownloadEngine.parseContentRangeStart("bytes 50-99/100"))
        assertEquals(50L, DownloadEngine.parseContentRangeStart("Bytes 50-99/*"))
        assertEquals(49L, DownloadEngine.parseContentRangeStart("bytes 49-99/100"))
        assertNull(DownloadEngine.parseContentRangeStart("invalid"))
        assertEquals(100L, DownloadEngine.parseContentRangeTotal("bytes 50-99/100"))
        assertTrue(DownloadEngine.isResumeRange("bytes 50-99/100", 50L))
        assertFalse(DownloadEngine.isResumeRange("bytes 49-99/100", 50L))
        assertFalse(DownloadEngine.isResumeRange(null, 50L))
        assertFalse(DownloadEngine.isResumeRange("bytes 50-99/100", 0L))
        assertFalse(DownloadEngine.isResumeRange("bytes 50-90/100", 50L)) // Range must reach EOF.
        assertFalse(DownloadEngine.isResumeRange("bytes 50-99/*", 50L)) // Unknown total is not append-safe.
        assertFalse(DownloadEngine.isResumeRange("bytes 50-99/100", 50L, 40L)) // Content-Length mismatch.
        assertTrue(DownloadEngine.isResumeRange("bytes 50-99/100", 50L, 50L))
        assertFalse(DownloadEngine.isResumeRange("bytes 50-99/*", 50L, 50L))
    }

    @Test fun downloadActionsEnableByState() {
        fun item(status: DownloadStatus, url: String = "https://cdn.test/a.png", localUri: String? = "file:///tmp/a.png") = DownloadItem(
            id = "a", url = url, fileName = "a.png", mimeType = "image/png", totalBytes = 100L,
            status = status, localUri = localUri, createdAtEpochMs = 1L,
        )
        val completed = item(DownloadStatus.COMPLETED)
        val running = item(DownloadStatus.RUNNING)
        val paused = item(DownloadStatus.PAUSED)
        val data = item(DownloadStatus.COMPLETED, url = "data:text/plain;base64,QQ==")
        val noLocal = item(DownloadStatus.COMPLETED, localUri = null)
        assertTrue(DownloadActions.enabled(DownloadActions.Action.OPEN, completed))
        assertFalse(DownloadActions.enabled(DownloadActions.Action.OPEN, running))
        assertTrue(DownloadActions.enabled(DownloadActions.Action.RENAME, completed))
        assertFalse(DownloadActions.enabled(DownloadActions.Action.RENAME, running))
        assertFalse(DownloadActions.enabled(DownloadActions.Action.RENAME, noLocal))
        assertTrue(DownloadActions.enabled(DownloadActions.Action.REDOWNLOAD, paused))
        assertFalse(DownloadActions.enabled(DownloadActions.Action.REDOWNLOAD, running))
        assertFalse(DownloadActions.enabled(DownloadActions.Action.REDOWNLOAD, data))
        assertTrue(DownloadActions.enabled(DownloadActions.Action.COPY_LINK, running))
        assertTrue(DownloadActions.enabled(DownloadActions.Action.SHARE, completed))
        assertFalse(DownloadActions.enabled(DownloadActions.Action.SHARE, running))
        assertTrue(DownloadActions.enabled(DownloadActions.Action.DELETE, running))
        assertTrue(DownloadActions.enabled(DownloadActions.Action.PAUSE, running))
        assertTrue(DownloadActions.enabled(DownloadActions.Action.RESUME, paused))
        assertTrue(com.seleneling.browser.download.DownloadResume.hasStableValidator(completed.copy(entityTag = "\"strong\"")))
        assertFalse(com.seleneling.browser.download.DownloadResume.hasStableValidator(completed.copy(entityTag = "W/\"weak\"")))
        assertTrue(com.seleneling.browser.download.DownloadResume.hasStableValidator(completed.copy(lastModified = "Wed, 21 Oct 2015 07:28:00 GMT")))
        assertFalse(com.seleneling.browser.download.DownloadResume.hasStableValidator(completed.copy(entityTag = null, lastModified = null)))
        assertFalse(DownloadActions.enabled(DownloadActions.Action.PAUSE, running.copy(systemDownloadId = 9L)))
        assertFalse(DownloadActions.enabled(DownloadActions.Action.RESUME, paused.copy(systemDownloadId = 9L)))
    }

    @Test fun downloadPreviewKindDetectsImagesAndVideos() {
        assertEquals(DownloadSheetInfo.Preview.IMAGE, DownloadSheetInfo.preview("a.png", null))
        assertEquals(DownloadSheetInfo.Preview.IMAGE, DownloadSheetInfo.preview("noext", "image/jpeg"))
        assertEquals(DownloadSheetInfo.Preview.VIDEO, DownloadSheetInfo.preview("a.mp4", null))
        assertEquals(DownloadSheetInfo.Preview.VIDEO, DownloadSheetInfo.preview("noext", "video/webm"))
        assertEquals(DownloadSheetInfo.Preview.NONE, DownloadSheetInfo.preview("a.apk", "application/vnd.android.package-archive"))
        assertEquals(DownloadSheetInfo.Preview.NONE, DownloadSheetInfo.preview("a.pdf", "application/pdf"))
    }

    @Test fun quickEngineQueryUsesTypedTextFirstThenPageKeyword() {
        assertEquals("天气", com.seleneling.browser.search.SearchKeyword.quickEngineQuery(
            "  天气 ", "https://www.google.com/search?q=old", "",
        ))
        assertEquals("old", com.seleneling.browser.search.SearchKeyword.quickEngineQuery(
            "   ", "https://www.google.com/search?q=old", "",
        ))
        assertNull(com.seleneling.browser.search.SearchKeyword.quickEngineQuery("", "https://example.com/", ""))
    }

    @Test fun stagedDownloadTargetPreservesPartialOnAbortAndPublishesOnCommit() {
        val dir = File(ApplicationProvider.getApplicationContext<Context>().cacheDir, "staged039").apply { mkdirs() }
        val part = File(dir, "stable-id.part")
        val final = File(dir, "published.bin")
        part.writeBytes(byteArrayOf(1, 2, 3))
        val paused = com.seleneling.browser.download.StagedFileDownloadTarget(part, { FileDownloadTarget(final) }, resumeFrom = 3L)
        paused.output.write(byteArrayOf(4, 5))
        paused.abort()
        assertTrue(part.exists())
        assertEquals(5, part.length().toInt())
        val mismatched = com.seleneling.browser.download.StagedFileDownloadTarget(part, { FileDownloadTarget(final) }, resumeFrom = 6L)
        var rejectedMismatch = false
        try { mismatched.output } catch (_: java.io.IOException) { rejectedMismatch = true }
        assertTrue(rejectedMismatch)
        val resumed = com.seleneling.browser.download.StagedFileDownloadTarget(part, { FileDownloadTarget(final) }, resumeFrom = 5L)
        resumed.output.write(byteArrayOf(6))
        assertEquals("published.bin", resumed.commit())
        assertFalse(part.exists())
        assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5, 6), final.readBytes())
    }

    @Test fun downloadEngineResumesWithRange() {
        val port = startRangeServer()
        val dir = File(ApplicationProvider.getApplicationContext<Context>().cacheDir, "dl039").apply { mkdirs() }
        val out = File(dir, "file.bin")
        val part = File(dir, "file.bin.part")
        part.writeBytes(ByteArray(4) { 1 })
        val target = { resp: com.seleneling.browser.download.DownloadResponse ->
            assertTrue(resp.resumed)
            assertEquals(4L, resp.startOffset)
            com.seleneling.browser.download.FileDownloadTarget(out, resumeFrom = 4L)
        }
        val result = DownloadEngine.run("http://127.0.0.1:$port/range.bin", com.seleneling.browser.download.DownloadHeaders(), target, resumeFrom = 4L)
        assertTrue(result.toString(), result is com.seleneling.browser.download.DownloadOutcome.Success)
        val data = out.readBytes()
        assertEquals(8, data.size)
        assertEquals(1, data[0].toInt())
        assertEquals(2, data[4].toInt())
        stopRangeServer()
    }

    // ---------- Adblock ----------

    @Test fun easyListSampleParsesAndMatches() {
        val text = javaClass.classLoader!!.getResourceAsStream("adblock/sample.txt")!!.reader().readText()
        val list = EasyListParser.parse(text)
        assertTrue(list.stats.parsedNetwork >= 5)
        assertTrue(list.stats.parsedCosmetic >= 2)
        assertTrue(list.stats.skipped >= 2) // #?# and $popup and maybe regex
        val m = FilterMatcher(list)
        assertTrue(m.shouldBlock("https://ads.example.com/x.js", "https://news.example.com/", RequestType.SCRIPT).blocked)
        assertFalse(m.shouldBlock("https://ads.example.com/allowed.js", "https://news.example.com/", RequestType.SCRIPT).blocked)
        assertTrue(m.shouldBlock("https://tracker.test/pixel", "https://news.example.com/", RequestType.IMAGE).blocked)
        assertFalse(m.shouldBlock("https://tracker.test/pixel", "https://tracker.test/", RequestType.IMAGE).blocked) // first-party vs ${'$'}third-party
        val important = m.shouldBlock("https://important-ads.test/x", "https://a.example/", RequestType.OTHER)
        assertTrue(important.blocked)
        assertTrue(important.important)
        val css = m.cosmeticCss("example.com")
        assertTrue(css.contains(".ad-slot"))
        assertTrue(css.contains(".generic-ad"))
        assertFalse(css.contains(".keep-this"))
        val generic = m.cosmeticCss("other.com")
        assertTrue(generic.contains(".generic-ad"))
        assertFalse(generic.contains(".ad-slot"))
    }

    @Test fun subscriptionUrlMustBeHttpsAndUpdateInterval() {
        assertTrue(AdblockCatalog.isValidSubscriptionUrl(AdblockCatalog.EASYLIST_URL))
        assertFalse(AdblockCatalog.isValidSubscriptionUrl("http://easylist-downloads.adblockplus.org/easylist.txt"))
        assertFalse(AdblockCatalog.isValidSubscriptionUrl("https://"))
        assertEquals(7L * 24 * 60 * 60 * 1000, UpdateInterval.WEEK.millis)
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val store = AdblockStore(ctx)
        val state = AdblockState(subscriptions = listOf(com.seleneling.browser.privacy.adblock.defaultEasyList().copy(lastUpdated = 1_000L)), interval = UpdateInterval.WEEK)
        assertTrue(store.isDue(state, now = 1_000L + UpdateInterval.WEEK.millis + 1))
        assertFalse(store.isDue(state, now = 1_000L + 1_000L))
        val first = AdblockState(subscriptions = listOf(com.seleneling.browser.privacy.adblock.defaultEasyList()))
        assertTrue("first launch with no attempt is due", store.isDue(first, now = 5_000L))
        val failedOnce = AdblockState(
            subscriptions = listOf(com.seleneling.browser.privacy.adblock.defaultEasyList().copy(lastAttemptedAt = 1_000L)),
            interval = UpdateInterval.WEEK,
        )
        assertFalse("failed first attempt waits for the interval", store.isDue(failedOnce, now = 1_000L + 1_000L))
        assertTrue(store.isDue(failedOnce, now = 1_000L + UpdateInterval.WEEK.millis + 1))
        val afterFailAndOldSuccess = AdblockState(
            subscriptions = listOf(com.seleneling.browser.privacy.adblock.defaultEasyList().copy(lastUpdated = 1_000L, lastAttemptedAt = 2_000L)),
            interval = UpdateInterval.WEEK,
        )
        assertFalse(store.isDue(afterFailAndOldSuccess, now = 2_000L + 1_000L))
        assertTrue(store.isDue(afterFailAndOldSuccess, now = 2_000L + UpdateInterval.WEEK.millis + 1))
    }

    @Test fun adblockAllowlistSkipsMatching() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        AdblockEngine.resetForTests()
        val engine = AdblockEngine.get(ctx)
        engine.setUserRules("||blocked.example^")
        engine.rebuild()
        assertTrue(engine.shouldBlock("https://blocked.example/a", "https://page.example/", RequestType.OTHER).blocked)
        engine.setAllowHost("page.example", true)
        assertTrue(engine.isSiteAllowed("sub.page.example"))
        assertFalse(engine.shouldBlock("https://blocked.example/a", "https://page.example/", RequestType.OTHER).blocked)
        AdblockEngine.resetForTests()
    }

    @Test fun segmentMatcherAgreesWithLegacyRegexOnCommonPatterns() {
        data class Case(val pattern: String, val url: String, val expect: Boolean? = null)
        val cases = listOf(
            Case("||ads.example.com^", "https://ads.example.com/x.js", true),
            Case("||ads.example.com^", "https://www.ads.example.com/x.js", true),
            Case("||ads.example.com^", "https://notads.example.com/x.js", false),
            Case("||ads.example.com^", "https://ads.example.com.evil/x.js", false),
            Case("|https://evil.example/ads|", "https://evil.example/ads", true),
            Case("|https://evil.example/ads|", "https://evil.example/ads?x=1", false),
            Case("|https://evil.example/ads", "https://evil.example/ads/i.png", true),
            Case("*banner.js*", "https://cdn.example/foo/banner.js?cache=1", true),
            Case("*banner.js*", "https://cdn.example/foo/other.js", false),
            Case("^ads^", "https://news.example/ads/x", true),
            Case("^ads^", "https://news.example/adds/x", false),
            Case("||example.com^*/banner", "https://cdn.example.com/a/banner", true),
            Case("/ad.js", "https://a.example/static/ad.js", true),
            Case("||ads.example.com^", "HTTPS://ADS.EXAMPLE.COM/X", true),
        )
        for (c in cases) {
            val got = AbpPattern.parse(c.pattern).matches(c.url)
            if (c.expect != null) assertEquals("${c.pattern} vs ${c.url}", c.expect, got)
            val rx = EasyListParser.patternToRegex(c.pattern)
            assertNotNull(c.pattern, rx)
            val old = rx!!.containsMatchIn(c.url)
            assertEquals("regex vs segment: ${c.pattern} ${c.url}", old, got)
        }
        // 多层子域：旧正则的 `(?:[^/]+\.)?` 里 [^/]+ 本身可含点，因此两边都应命中。
        assertTrue(AbpPattern.parse("||example.com^").matches("https://a.b.example.com/"))
        assertTrue(EasyListParser.patternToRegex("||example.com^")!!.containsMatchIn("https://a.b.example.com/"))
        // 新匹配按主机标签边界，能跳过 userinfo；旧正则从 "://" 后直接拼，会错过。
        assertTrue(AbpPattern.parse("||example.com^").matches("https://user:pass@example.com/x"))
        assertFalse(EasyListParser.patternToRegex("||example.com^")!!.containsMatchIn("https://user:pass@example.com/x"))
        assertTrue(AbpPattern.parse("Ads", matchCase = true).matches("https://x/Ads"))
        assertFalse(AbpPattern.parse("Ads", matchCase = true).matches("https://x/ads"))
        assertTrue(AbpPattern.parse("Ads", matchCase = false).matches("https://x/ads"))
    }

    @Test fun matcherHonorsDomainExceptionAndImportantOnUrls() {
        val text = """
            ||track.example^${'$'}third-party
            @@||track.example^${'$'}domain=allowed.example
            ||hard.example^${'$'}important
            @@||hard.example^
            ||onlynews.example^${'$'}domain=news.example|~sport.news.example
        """.trimIndent()
        val m = FilterMatcher(EasyListParser.parse(text))
        assertTrue(m.shouldBlock("https://track.example/p", "https://news.example/", RequestType.IMAGE).blocked)
        assertFalse(m.shouldBlock("https://track.example/p", "https://allowed.example/", RequestType.IMAGE).blocked)
        val hard = m.shouldBlock("https://hard.example/x", "https://a.example/", RequestType.OTHER)
        assertTrue(hard.blocked && hard.important)
        assertTrue(m.shouldBlock("https://onlynews.example/x", "https://news.example/", RequestType.OTHER).blocked)
        assertFalse(m.shouldBlock("https://onlynews.example/x", "https://sport.news.example/", RequestType.OTHER).blocked)
        assertFalse(m.shouldBlock("https://onlynews.example/x", "https://other.example/", RequestType.OTHER).blocked)
    }

    @Test fun cosmeticCssIsChunkedAndCapped() {
        val many = (1..9000).map { ".ad-slot-$it" }
        val result = CosmeticCss.build(many)
        assertTrue(result.truncated)
        assertTrue(result.selectorCount <= CosmeticCss.MAX_SELECTORS_PER_PAGE)
        assertTrue(result.chunks.isNotEmpty())
        assertTrue("every chunk must stay under the cap", result.chunks.all { it.length <= CosmeticCss.MAX_CSS_CHARS })
        assertTrue(result.chunks.all { it.endsWith(CosmeticCss.RULE_SUFFIX) })
        assertTrue("must not be a single giant selector list", result.chunks.size > 1)
        val script = CosmeticCss.hidingScript(result.chunks)
        assertTrue(script.contains("data-ly-adblock"))
        assertTrue(script.contains("for(var i=0"))
        val small = FilterMatcher(EasyListParser.parse("##.generic-ad\nexample.com##.ad-slot\nexample.com#@#.keep-this")).cosmeticCssResult("example.com")
        assertFalse(small.truncated)
        assertTrue(small.css.contains(".generic-ad") && small.css.contains(".ad-slot"))
        assertFalse(small.css.contains(".keep-this"))
    }

    @Test fun easylistSubsetParsesWithRecordedMemory() {
        val text = javaClass.classLoader!!.getResourceAsStream("adblock/easylist-subset.txt")!!.reader().readText()
        val mem = measureParse("subset", text, alsoRegex = true)
        assertTrue(mem.network > 100)
        assertTrue(mem.parseMs < 2_000)
        println(mem.report())
    }

    @Test fun easylistFullParseWhenFixturePresent() {
        val file = fullEasyListFile() ?: return
        val text = file.readText()
        val alsoRegex = System.getProperty("easylist.regexMem") == "true"
        val mem = measureParse("full", text, alsoRegex = alsoRegex)
        assertTrue("full EasyList should parse thousands of network rules, got ${mem.network}", mem.network > 10_000)
        assertTrue(mem.cosmetic > 5_000)
        assertTrue("parse should stay well under a few seconds, was ${mem.parseMs} ms", mem.parseMs < 15_000)
        println(mem.report())
        easylistStats = mem.report()
    }



    @Test fun viewSourceCapIsTwoMegabytesAndHttpOnly() {
        assertEquals(2_000_000, ViewSource.CAP_CHARS)
        assertEquals("网页源码", ViewSource.MENU_LABEL)
        assertTrue(ViewSource.isHttpPage("https://example.com/a"))
        assertTrue(ViewSource.isHttpPage("HTTP://example.com"))
        assertFalse(ViewSource.isHttpPage("ftp://example.com/a"))
        assertFalse(ViewSource.isHttpPage("luoyue://home"))
        assertFalse(ViewSource.isHttpPage(null))
        val footer = ViewSource.sizeFooter("a\nb", truncated = true)
        assertTrue(footer.contains("2MB"))
    }

    @Test fun downloadDirCopyAndWifiBadgeHelpers() {
        assertEquals("保存位置", DownloadDirectory.SETTING_LABEL)
        assertEquals("Download/落月（默认）", DownloadDirectory.DEFAULT_OPTION_TITLE)
        assertEquals("应用直接写入，无需授权", DownloadDirectory.DEFAULT_OPTION_CAPTION)
        assertEquals("其他文件夹…", DownloadDirectory.OTHER_OPTION_TITLE)
        assertEquals(12, WebRtcShield.CAPTION_SIZE_SP)
        assertEquals("订阅下载中", AdblockCatalog.menuBadge(false, 12))
        assertNull(AdblockCatalog.menuBadge(true, 0))
        assertEquals("12", AdblockCatalog.menuBadge(true, 12))
        val store = AdblockStore(ApplicationProvider.getApplicationContext())
        val never = AdblockState()
        assertTrue(store.isDue(never, 1L))
        val fresh = AdblockState(subscriptions = listOf(defaultEasyList().copy(lastUpdated = 1_000L)))
        assertFalse(store.isDue(fresh, 1_000L + UpdateInterval.WEEK.millis - 1))
        assertTrue(store.isDue(fresh, 1_000L + UpdateInterval.WEEK.millis + 1))
        val mixed = AdblockState(subscriptions = listOf(
            defaultEasyList(),
            Subscription(id = "other", url = "https://example.com/r.txt", title = "x", lastUpdated = 1_000L),
        ))
        assertTrue("未下载的 EasyList 到期就该重试", store.isDue(mixed, 1_000L + 10))
    }

    @Test fun mainMenu039FillsRowFourSlotAndKeepsLegacyTwenty() {
        val legacy = com.seleneling.browser.ui.menu.mainMenuCells(
            com.seleneling.browser.ui.menu.MainMenuState(false, false, false, hasPage = true),
            com.seleneling.browser.ui.menu.MainMenuActions(),
        )
        assertEquals(20, legacy.size)
        val http = com.seleneling.browser.ui.menu.mainMenuCells(
            com.seleneling.browser.ui.menu.MainMenuState(
                false, false, false, hasPage = true,
                include039Cells = true, httpPage = true, adblockBadge = "7",
            ),
            com.seleneling.browser.ui.menu.MainMenuActions(),
        )
        assertEquals(listOf("网页源码", "广告拦截", "书签", "历史记录", "下载", "设置", "退出"), http.takeLast(7).map { it.label })
        assertEquals("7", http.first { it.label == "广告拦截" }.badge)
        val noHttp = com.seleneling.browser.ui.menu.mainMenuCells(
            com.seleneling.browser.ui.menu.MainMenuState(false, false, false, hasPage = false, include039Cells = true, httpPage = false, adblockBadge = "订阅下载中"),
            com.seleneling.browser.ui.menu.MainMenuActions(),
        )
        assertTrue(noHttp.none { it.kind is com.seleneling.browser.ui.menu.MenuCellKind.Empty })
        assertEquals("广告拦截", noHttp[15].label)
        assertEquals("订阅下载中", noHttp.first { it.label == "广告拦截" }.badge)
    }

    data class ParseMem(
        val label: String,
        val network: Int,
        val cosmetic: Int,
        val skipped: Int,
        val parseMs: Double,
        val indexMs: Double,
        val matchUs: List<Double>,
        val usedHeapDeltaMb: Double,
        val usedHeapAbsoluteMb: Double,
        val estimatedRetainedMb: Double,
        val estimatedFiltersMb: Double,
        val estimatedIndexMb: Double,
        val regexMb: Double?,
    ) {
        fun report(): String = buildString {
            append(label).append(": network=").append(network).append(" cosmetic=").append(cosmetic)
            append(" skipped=").append(skipped)
            append(" parse=").append("%.1f".format(parseMs)).append("ms index=").append("%.1f".format(indexMs)).append("ms")
            append(" match=").append(matchUs.joinToString { "%.0f".format(it) + "us" })
            append(" used-heap-delta=").append("%.1f".format(usedHeapDeltaMb)).append("MB")
            append(" (method=Runtime.totalMemory()-freeMemory() after 5x System.gc+runFinalization+50ms, refs held)")
            append(" used-heap-absolute=").append("%.1f".format(usedHeapAbsoluteMb)).append("MB")
            append(" estimated-retained-graph=").append("%.1f".format(estimatedRetainedMb)).append("MB")
            append(" (filters=").append("%.1f".format(estimatedFiltersMb)).append("MB")
            append(" index=").append("%.1f".format(estimatedIndexMb)).append("MB)")
            if (regexMb != null) append(" regex-retained=").append("%.1f".format(regexMb)).append("MB")
        }
    }

    /**
     * 方法：连续 5 次 System.gc()+50ms，再读 Runtime.totalMemory()-freeMemory()。
     * 这是 JVM used-heap，不是对象图保留大小：套件后半段绝对值会被其它测试、类元数据和堆膨胀抬高到约 32MB，
     * 与隔离 delta（解析前后相减）不是同一个量。
     */
    private fun usedHeap(): Long {
        repeat(5) {
            System.gc()
            System.runFinalization()
            Thread.sleep(50)
        }
        val rt = Runtime.getRuntime()
        return rt.totalMemory() - rt.freeMemory()
    }

    private fun measureParse(label: String, text: String, alsoRegex: Boolean): ParseMem {
        val before = usedHeap()
        val t0 = System.nanoTime()
        val list = EasyListParser.parse(text)
        val parseMs = (System.nanoTime() - t0) / 1_000_000.0
        val t1 = System.nanoTime()
        val matcher = FilterMatcher(list)
        val indexMs = (System.nanoTime() - t1) / 1_000_000.0
        val urls = listOf(
            "https://www.example.com/article" to RequestType.DOCUMENT,
            "https://ads.example.com/banner.js" to RequestType.SCRIPT,
            "https://cdn.example.com/style.css" to RequestType.STYLESHEET,
            "https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js" to RequestType.SCRIPT,
            "https://example.com/favicon.ico" to RequestType.IMAGE,
        )
        val times = LongArray(urls.size)
        repeat(200) { i ->
            val (u, ty) = urls[i % urls.size]
            val s = System.nanoTime()
            matcher.shouldBlock(u, "https://www.example.com/article", ty)
            times[i % urls.size] += System.nanoTime() - s
        }
        val after = usedHeap()
        // 保留 list/matcher 引用，避免测量前被回收。
        assertTrue(label, list.network.isNotEmpty() && matcher.shouldBlock(urls[1].first, urls[0].first, urls[1].second) != null)
        val usedHeapDeltaMb = (after - before) / (1024.0 * 1024.0)
        val usedHeapAbsoluteMb = after / (1024.0 * 1024.0)
        val estimatedFiltersMb = FilterMemory.listBytes(list) / (1024.0 * 1024.0)
        val estimatedIndexMb = matcher.indexOverheadBytes() / (1024.0 * 1024.0)
        val estimatedRetainedMb = estimatedFiltersMb + estimatedIndexMb
        val perUs = times.map { it / 40.0 / 1_000.0 }
        var regexMb: Double? = null
        if (alsoRegex) {
            val b2 = usedHeap()
            val compiled = list.network.map { EasyListParser.patternToRegex(it.pattern) }
            compiled.forEach { it?.containsMatchIn("https://example.com/") }
            val a2 = usedHeap()
            regexMb = (a2 - b2) / (1024.0 * 1024.0)
            assertTrue("touch ${compiled.size}", compiled.isNotEmpty())
        }
        return ParseMem(label, list.stats.parsedNetwork, list.stats.parsedCosmetic, list.stats.skipped, parseMs, indexMs, perUs, usedHeapDeltaMb, usedHeapAbsoluteMb, estimatedRetainedMb, estimatedFiltersMb, estimatedIndexMb, regexMb)
    }

    private fun fullEasyListFile(): File? {
        val prop = System.getProperty("easylist.full")?.trim()?.takeIf { it.isNotEmpty() }
        val file = if (prop != null) File(prop) else File("/workspace/luoyue-fixtures/easylist.txt")
        return file.takeIf { it.isFile }
    }


    @Test fun userRulesClassifyAndImport() {
        val rows = listOf(
            "||doubleclick.net^" to UserRuleKind.DOMAIN,
            "||cdn.example.com/ad/*" to UserRuleKind.ADDRESS,
            "zhihu.com##.Pc-word" to UserRuleKind.ELEMENT,
            "@@||bilibili.com^${'$'}document" to UserRuleKind.EXCEPTION,
            "##.ad-banner" to UserRuleKind.ELEMENT,
            "||tracker.xyz^${'$'}third-party" to UserRuleKind.THIRD_PARTY,
            """/ad\d+\.js/""" to UserRuleKind.REGEX,
            "!! 这是注释" to UserRuleKind.COMMENT,
        )
        rows.forEach { (raw, kind) ->
            val line = UserRules.classify(raw)
            assertEquals(kind, line.kind)
            if (kind == UserRuleKind.REGEX) {
                assertTrue(line.invalid)
                assertEquals(UserRules.INVALID_REASON, line.invalidReason)
            }
        }
        val text = rows.joinToString("\n") { it.first }
        val (merged, n) = UserRules.mergeImport(text, text + "\n||new.example.com^\n")
        assertEquals(1, n)
        assertTrue(merged.contains("||new.example.com^"))
        val (_, err) = UserRules.add(text, "||doubleclick.net^")
        assertEquals("已经有这条规则", err)
        assertEquals(2L * 1024 * 1024, UserRules.IMPORT_MAX_BYTES)
        assertEquals(2_000L, com.seleneling.browser.preview.LongPressPreview.FRAME_TIMEOUT_MS)
        assertEquals("1.2 MB", com.seleneling.browser.preview.PreviewDecoder.formatBytes((1.2 * 1024 * 1024).toLong()))
        assertTrue(BrowserSettings().notifyOnDownloadComplete)
    }


    @Test fun previewDecisionRejectsBlobAndHlsAndTimesOut() = runBlocking {
        val poster = LongPressPreview.videoPreview("https://cdn.example/p.jpg", "https://cdn.example/live.m3u8", incognito = false)
        assertTrue(poster is MediaPreview.VideoPoster)
        val hls = LongPressPreview.videoPreview(null, "https://cdn.example/live.m3u8", incognito = false)
        assertTrue(hls is MediaPreview.Placeholder)
        assertEquals(LongPressPreview.UNPREVIEWABLE, (hls as MediaPreview.Placeholder).reason)
        val blob = LongPressPreview.videoPreview(null, "blob:https://cdn.example/uuid", incognito = false)
        assertEquals(LongPressPreview.UNPREVIEWABLE, (blob as MediaPreview.Placeholder).reason)
        assertTrue(LongPressPreview.videoPreview(null, "https://cdn.example/v.mp4", incognito = false) is MediaPreview.VideoFrameRequest)
        assertTrue(LongPressPreview.videoPreview(null, "https://cdn.example/v.webm", incognito = false) is MediaPreview.VideoFrameRequest)
        assertTrue(LongPressPreview.videoPreview(null, "https://cdn.example/v.mp4", incognito = true) is MediaPreview.Placeholder)
        assertTrue(LongPressPreview.isExtractableVideo("https://a.test/clip.mp4?x=1"))
        assertFalse(LongPressPreview.isExtractableVideo("https://a.test/live.m3u8"))
        assertFalse(LongPressPreview.isExtractableVideo("blob:https://a.test/1"))
        assertFalse(PreviewDecoder.usesAnimatedDecoder(26))
        assertFalse(PreviewDecoder.usesAnimatedDecoder(27))
        assertTrue(PreviewDecoder.usesAnimatedDecoder(28))
        assertEquals(100 to 50, PreviewDecoder.targetSize(200, 100, 100, 100))
        assertEquals(mapOf("User-Agent" to "UA"), VideoFrameExtractor.headers("UA", "sid=1", incognito = true))
        assertEquals(
            mapOf("User-Agent" to "UA", "Cookie" to "sid=1"),
            VideoFrameExtractor.headers("UA", "sid=1", incognito = false),
        )
        val timed = VideoFrameExtractor.grab(
            "https://cdn.example/v.mp4", emptyMap(), timeoutMs = 80,
        ) { _, _, _, _ -> Thread.sleep(5_000); null }
        assertEquals(LongPressPreview.FrameResult.TimedOut, timed)
        var cancelled: LongPressPreview.FrameResult? = null
        val job = launch {
            try {
                cancelled = VideoFrameExtractor.grab(
                    "https://cdn.example/v.mp4", emptyMap(), timeoutMs = 8_000,
                ) { _, _, _, _ -> Thread.sleep(8_000); null }
            } catch (e: kotlinx.coroutines.CancellationException) {
                cancelled = LongPressPreview.FrameResult.Cancelled
                throw e
            }
        }
        delay(40)
        val t0 = System.nanoTime()
        job.cancelAndJoin()
        assertEquals(LongPressPreview.FrameResult.Cancelled, cancelled)
        assertTrue("cancel should return quickly", System.nanoTime() - t0 < 1_000_000_000L)
        assertEquals(
            MediaPreview.Placeholder(MediaPreview.Placeholder.Kind.VIDEO),
            LongPressPreview.finalizeFrame(LongPressPreview.FrameResult.TimedOut, "https://cdn.example/v.mp4"),
        )
    }

    @Test fun viewSourceColorsClosingTagsAndDarkPlainText() {
        val line = "    <title>落月浏览器</title>"
        val dark = ViewSourceHighlight.colorize(line, dark = true)
        val light = ViewSourceHighlight.colorize(line, dark = false)
        fun colorAt(s: androidx.compose.ui.text.AnnotatedString, i: Int): androidx.compose.ui.graphics.Color {
            val span = s.spanStyles.last { i >= it.start && i < it.end }
            return span.item.color
        }
        val textAt = line.indexOf("落月")
        assertEquals(ViewSourceHighlight.PlainDark, colorAt(dark, textAt))
        assertEquals(ViewSourceHighlight.PlainLight, colorAt(light, textAt))
        val closeAt = line.indexOf("</title>")
        assertEquals(ViewSourceHighlight.TagDark, colorAt(dark, closeAt))
        assertEquals(ViewSourceHighlight.TagLight, colorAt(light, closeAt))
        val openAt = line.indexOf("<title>")
        assertEquals(ViewSourceHighlight.TagDark, colorAt(dark, openAt))
        val github = ViewSourceHighlight.colorize("        GitHub", dark = true)
        assertEquals(ViewSourceHighlight.PlainDark, colorAt(github, github.text.indexOf("GitHub")))
        val long = "<div class=\"x\">" + "a".repeat(ViewSourceHighlight.MAX_HIGHLIGHT_CHARS)
        val plainLong = ViewSourceHighlight.colorize(long, dark = false)
        val styles = plainLong.spanStyles
        assertEquals(1, styles.size)
        assertEquals(ViewSourceHighlight.PlainLight, styles[0].item.color)
    }


    @Test fun shouldBlockNeverBlocksMainFrameDocument() {
        val list = EasyListParser.parse(
            """
            ||example.com^
            ||example.com^${'$'}document
            ||ads.example.com^
            """.trimIndent(),
        )
        val m = FilterMatcher(list)
        assertFalse(m.shouldBlock("https://example.com/", "https://example.com/", RequestType.DOCUMENT).blocked)
        assertFalse(m.shouldBlock("https://ads.example.com/banner.js", "https://example.com/", RequestType.DOCUMENT).blocked)
        assertTrue(m.shouldBlock("https://ads.example.com/banner.js", "https://example.com/", RequestType.SCRIPT).blocked)
    }

    @Test fun cosmeticSelectorsWithBracesAreRejected() {
        val list = EasyListParser.parse(
            """
            example.com##.ad
            example.com##.ad{display:none}
            example.com##.x} body {background:red
            example.com#@#.keep{color:red}
            """.trimIndent(),
        )
        assertEquals(listOf(".ad"), list.cosmetic.map { it.selector })
        val css = FilterMatcher(list).cosmeticCss("example.com")
        assertTrue(css.contains(".ad"))
        assertFalse(css.contains("{display:none}"))
        assertFalse(css.contains("background:red"))
        val built = CosmeticCss.build(listOf(".ok", ".bad{x}", ".also}"))
        assertEquals(1, built.selectorCount)
        assertTrue(built.chunks.joinToString().contains(".ok"))
        assertFalse(built.chunks.joinToString().contains(".bad"))
    }

    @Test fun boundedReadsAbortsWhenContentLengthMissing() {
        val ok = BoundedReads.readAtMost(ByteArrayInputStream(ByteArray(16) { 1 }), 16)
        assertNotNull(ok)
        assertEquals(16, ok!!.size)
        assertNull(BoundedReads.readAtMost(ByteArrayInputStream(ByteArray(17) { 1 }), 16))
        val fetcher = AdblockFetcher(maxBytes = 32) {
            object : java.net.HttpURLConnection(java.net.URL(it)) {
                override fun connect() {}
                override fun disconnect() {}
                override fun usingProxy() = false
                override fun getResponseCode() = 200
                override fun getContentLengthLong() = -1L
                override fun getContentLength() = -1
                override fun getInputStream() = ByteArrayInputStream(ByteArray(64) { 2 })
            }
        }
        val out = fetcher.download("https://example.com/list.txt")
        assertNull(out.body)
        assertTrue(out.error.orEmpty(), out.error!!.contains("超过"))
    }


    companion object {
        var easylistStats: String = "(fixture missing)"
        private var rangeServer: com.sun.net.httpserver.HttpServer? = null

        fun startRangeServer(): Int {
            val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
            val body = ByteArray(8) { if (it < 4) 1 else 2 }
            server.createContext("/range.bin") { ex ->
                val range = ex.requestHeaders.getFirst("Range")
                if (range == "bytes=4-") {
                    ex.responseHeaders.add("Content-Range", "bytes 4-7/8")
                    ex.sendResponseHeaders(206, 4)
                    ex.responseBody.write(body, 4, 4)
                } else {
                    ex.sendResponseHeaders(200, 8)
                    ex.responseBody.write(body)
                }
                ex.responseBody.close()
            }
            server.start()
            rangeServer = server
            return server.address.port
        }

        fun stopRangeServer() {
            rangeServer?.stop(0)
            rangeServer = null
        }
    }
}
