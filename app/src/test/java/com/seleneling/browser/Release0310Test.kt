package com.seleneling.browser

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import com.seleneling.browser.contextmenu.DataUris
import com.seleneling.browser.contextmenu.HitKind
import com.seleneling.browser.data.Bookmark
import com.seleneling.browser.data.BookmarkMigration
import com.seleneling.browser.data.PrefsBookmarkRepository
import com.seleneling.browser.download.DownloadDates
import com.seleneling.browser.download.DownloadEngine
import com.seleneling.browser.download.DownloadHeaders
import com.seleneling.browser.download.DownloadItem
import com.seleneling.browser.download.DownloadOutcome
import com.seleneling.browser.download.DownloadResume
import com.seleneling.browser.download.DownloadStatus
import com.seleneling.browser.download.FileDownloadTarget
import com.seleneling.browser.nav.ExternalAppLinks
import com.seleneling.browser.preview.LongPressPreview
import com.seleneling.browser.preview.PreviewDecoder
import com.seleneling.browser.preview.PreviewPlaceholder
import com.seleneling.browser.tab.TabRestorePolicy
import com.seleneling.browser.tab.TabStateCodec
import com.seleneling.browser.tab.TabStateMemory
import com.seleneling.browser.tab.TabStateStore
import com.seleneling.browser.ui.home.FavoriteGridDrag
import com.seleneling.browser.ui.icons.LyIcons
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Calendar
import java.util.TimeZone
import kotlinx.coroutines.runBlocking

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class Release0310Test {

    private val zone: TimeZone = TimeZone.getTimeZone("Asia/Shanghai")
    private var rangeServer: com.sun.net.httpserver.HttpServer? = null

    @After fun tearDown() {
        rangeServer?.stop(0)
        rangeServer = null
    }

    // ---------- Tab state ----------

    @Test fun incognitoStateNeverGoesToDisk() {
        assertFalse(TabRestorePolicy.mayPersistToDisk(isIncognito = true))
        assertTrue(TabRestorePolicy.mayPersistToDisk(isIncognito = false))
    }

    @Test fun tabStateStoreSaveLoadDeleteAndPrune() {
        val dir = File(ApplicationProvider.getApplicationContext<Context>().cacheDir, "tab-states-0310").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val store = TabStateStore(dir, maxBytes = 64 * 1024)
        val payload = "hello-history".toByteArray()
        assertTrue(store.save("tab-a", payload))
        store.flush()
        assertArrayEquals(payload, store.load("tab-a"))
        store.save("tab-b", "other".toByteArray())
        assertEquals(1, store.prune(setOf("tab-a")))
        assertNull(store.load("tab-b"))
        assertNotNull(store.load("tab-a"))
        store.delete("tab-a")
        store.flush()
        assertNull(store.load("tab-a"))
        // 先排队保存再立刻删除：旧的保存不得覆盖删除
        assertTrue(store.save("tab-c", "later".toByteArray()))
        store.delete("tab-c")
        store.flush()
        assertNull(store.load("tab-c"))
    }

    @Test fun tabStateStoreRejectsCorruptAndOversized() {
        val dir = File(ApplicationProvider.getApplicationContext<Context>().cacheDir, "tab-states-0310b").apply { mkdirs() }
        val store = TabStateStore(dir, maxBytes = 16)
        assertFalse(store.save("big", ByteArray(32) { 1 }))
        store.flush()
        assertNull(store.load("big"))
        store.fileOf(TabStateStore.safeId("odd")).writeBytes(ByteArray(8) { 7 })
        // 长度合法但不是 Parcel，fromBytes 走 load 只校验大小
        assertNotNull(store.load("odd"))
        assertNull(TabStateCodec.fromBytes(byteArrayOf(1, 2, 3, 4)))
        val bundle = Bundle().apply { putString("u", "https://example.com") }
        val bytes = TabStateCodec.toBytes(bundle)!!
        val back = TabStateCodec.fromBytes(bytes)!!
        assertEquals("https://example.com", back.getString("u"))
        assertNull(TabStateCodec.toBytes(bundle, maxBytes = 4))
    }

    @Test fun tabStateMemoryIsIndependentOfDisk() {
        val mem = TabStateMemory()
        mem.put("incog", byteArrayOf(9, 9))
        assertArrayEquals(byteArrayOf(9, 9), mem.get("incog"))
        assertArrayEquals(byteArrayOf(9, 9), mem.take("incog"))
        assertNull(mem.get("incog"))
    }

    @Test fun tabRestorePolicySkipsHomeAndRestored() {
        assertFalse(TabRestorePolicy.shouldLoadUrl(showHome = true, pendingUrl = "https://a.test", restored = false))
        assertFalse(TabRestorePolicy.shouldLoadUrl(showHome = false, pendingUrl = "https://a.test", restored = true))
        assertTrue(TabRestorePolicy.shouldLoadUrl(showHome = false, pendingUrl = "https://a.test", restored = false))
        assertFalse(TabRestorePolicy.shouldRestore(showHome = true, isIncognito = false, hasMemory = true, hasDisk = true))
        assertTrue(TabRestorePolicy.shouldRestore(showHome = false, isIncognito = true, hasMemory = true, hasDisk = true))
        assertFalse(TabRestorePolicy.shouldRestore(showHome = false, isIncognito = true, hasMemory = false, hasDisk = true))
    }

    // ---------- Preview ----------

    @Test fun previewHeadersIncludeRefererUaAcceptAndSkipCookieWhenIncognito() {
        val headers = PreviewDecoder.requestHeaders(
            referer = "https://www.bilibili.com/video/1",
            userAgent = "LuoYue/0.3.10",
            cookie = "sid=abc",
            sendCookie = false,
        )
        assertEquals(PreviewDecoder.ACCEPT, headers["Accept"])
        assertEquals("LuoYue/0.3.10", headers["User-Agent"])
        assertEquals("https://www.bilibili.com/video/1", headers["Referer"])
        assertNull(headers["Cookie"])
        val withCookie = PreviewDecoder.requestHeaders("https://a.test", "UA", "sid=1", sendCookie = true)
        assertEquals("sid=1", withCookie["Cookie"])
        val noReferer = PreviewDecoder.requestHeaders("javascript:alert(1)", "UA", null, true)
        assertFalse(noReferer.containsKey("Referer"))
    }

    @Test fun previewDecodesDataImageAndRespectsMaxBytes() {
        val png = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+X89QAAAAASUVORK5CYII="
        val url = "data:image/png;base64,$png"
        val decoded = PreviewDecoder.decodeDataUrl(url)!!
        assertTrue(decoded.first.isNotEmpty())
        assertEquals("image/png", decoded.second)
        assertNull(PreviewDecoder.decodeDataUrl(url, maxBytes = 4))
        val fetched = runBlocking { PreviewDecoder.fetch(url) }
        assertNotNull(fetched)
        assertEquals("image/png", fetched!!.second)
        assertEquals(6_000L, LongPressPreview.IMAGE_TIMEOUT_MS)
        assertEquals(2_000L, LongPressPreview.FRAME_TIMEOUT_MS)
    }

    @Test fun failedImagePlaceholderIsImageIconNotPlay() {
        assertEquals(LyIcons.Image, PreviewPlaceholder.icon(HitKind.IMAGE, failed = true))
        assertEquals(LyIcons.Image, PreviewPlaceholder.icon(HitKind.IMAGE_LINK, failed = true))
        assertEquals(LyIcons.Play, PreviewPlaceholder.icon(HitKind.VIDEO, failed = true))
        assertEquals(LyIcons.Play, PreviewPlaceholder.icon(HitKind.AUDIO, failed = true))
    }

    // ---------- External apps ----------

    @Test fun externalAppInterceptsCustomSchemesAndPassesInternal() {
        assertTrue(ExternalAppLinks.isInternal("https://www.bilibili.com/"))
        assertTrue(ExternalAppLinks.isInternal("about:blank"))
        assertTrue(ExternalAppLinks.isInternal("data:text/html,hi"))
        assertTrue(ExternalAppLinks.isInternal("javascript:void(0)"))
        assertTrue(ExternalAppLinks.isExternal("bilibili://video/123"))
        assertTrue(ExternalAppLinks.isExternal("intent://scan/#Intent;scheme=zxing;end"))
        assertTrue(ExternalAppLinks.isExternal("mailto:a@b.c"))
        val resolver = ExternalAppLinks.AppResolver { "哔哩哔哩" }
        val hit = ExternalAppLinks.decide("bilibili://video/123", resolver)
        assertTrue(hit is ExternalAppLinks.Decision.ConfirmLaunch)
        hit as ExternalAppLinks.Decision.ConfirmLaunch
        assertEquals("哔哩哔哩", hit.appLabel)
        assertEquals("bilibili", hit.scheme)
        assertEquals(Intent.ACTION_VIEW, hit.intent.action)
        assertTrue(hit.intent.categories.contains(Intent.CATEGORY_BROWSABLE))
        assertNull(hit.intent.component)
        assertNull(hit.intent.selector)
    }

    @Test fun intentFallbackMustBeHttpAndSelfPackageIsIgnored() {
        val noApp = ExternalAppLinks.AppResolver { null }
        val withHttp = "intent://host/path#Intent;scheme=bilibili;S.browser_fallback_url=https%3A%2F%2Fm.bilibili.com%2F;end"
        val fb = ExternalAppLinks.decide(withHttp, noApp)
        assertTrue("empty resolver must still confirm, not gate on queryIntentActivities", fb is ExternalAppLinks.Decision.ConfirmLaunch)
        fb as ExternalAppLinks.Decision.ConfirmLaunch
        assertEquals("https://m.bilibili.com/", fb.fallbackUrl)
        assertEquals("bilibili", fb.appLabel)
        assertEquals("bilibili", fb.scheme)

        val bad = "intent://host/#Intent;scheme=bilibili;S.browser_fallback_url=file%3A%2F%2Ftmp%2Fx;end"
        val stillConfirm = ExternalAppLinks.decide(bad, noApp)
        assertTrue(stillConfirm is ExternalAppLinks.Decision.ConfirmLaunch)
        stillConfirm as ExternalAppLinks.Decision.ConfirmLaunch
        assertNull(stillConfirm.fallbackUrl)
        assertEquals("bilibili", stillConfirm.appLabel)

        val none = ExternalAppLinks.decide("weixin://dl/chat", noApp)
        assertTrue(none is ExternalAppLinks.Decision.ConfirmLaunch)
        none as ExternalAppLinks.Decision.ConfirmLaunch
        assertEquals("weixin", none.appLabel)
        assertNull(none.fallbackUrl)

        val selfIntent = "intent://host/#Intent;scheme=https;package=com.seleneling.browser;S.browser_fallback_url=https%3A%2F%2Fexample.com%2F;end"
        val self = ExternalAppLinks.decide(selfIntent, noApp)
        assertTrue(self is ExternalAppLinks.Decision.FallbackUrl)
        assertEquals("https://example.com/", (self as ExternalAppLinks.Decision.FallbackUrl).fallbackUrl)

        val selfNoFb = "intent://host/#Intent;scheme=https;package=com.seleneling.browser;end"
        assertTrue(ExternalAppLinks.decide(selfNoFb, noApp) is ExternalAppLinks.Decision.NotInstalled)

        assertEquals("当前网页请求打开「哔哩哔哩」", ExternalAppLinks.promptMessage("哔哩哔哩"))
        assertEquals("未安装可打开此链接的应用", ExternalAppLinks.TOAST_NOT_INSTALLED)
        assertNull(ExternalAppLinks.httpFallback("javascript:alert(1)"))
        assertEquals("https://a.test/", ExternalAppLinks.httpFallback("https://a.test/"))
    }

    @Test fun launchFailureUsesHttpFallbackOrToast() {
        val intent = Intent(Intent.ACTION_VIEW)
        val started = ExternalAppLinks.attemptLaunch(intent, "https://m.bilibili.com/") { }
        assertEquals(ExternalAppLinks.LaunchResult.Started, started)

        val fallback = ExternalAppLinks.attemptLaunch(intent, "https://m.bilibili.com/") {
            throw ActivityNotFoundException("none")
        }
        assertTrue(fallback is ExternalAppLinks.LaunchResult.Fallback)
        assertEquals("https://m.bilibili.com/", (fallback as ExternalAppLinks.LaunchResult.Fallback).url)

        val ignoredFile = ExternalAppLinks.attemptLaunch(intent, "file:///tmp/x") {
            throw ActivityNotFoundException("none")
        }
        assertEquals(ExternalAppLinks.LaunchResult.NotInstalled, ignoredFile)

        val security = ExternalAppLinks.attemptLaunch(intent, null) {
            throw SecurityException("blocked")
        }
        assertEquals(ExternalAppLinks.LaunchResult.NotInstalled, security)
    }

    @Test fun favoriteGridDragComputes2dTargetAndClamps() {
        // 5 列：下标 0-4 第一行，5-9 第二行
        assertEquals(2, FavoriteGridDrag.targetIndex(1, dx = 48f, dy = 0f, cellWidth = 48f, cellHeight = 60f, count = 10))
        assertEquals(0, FavoriteGridDrag.targetIndex(1, dx = -48f, dy = 0f, cellWidth = 48f, cellHeight = 60f, count = 10))
        // 跨行
        assertEquals(6, FavoriteGridDrag.targetIndex(1, dx = 0f, dy = 60f, cellWidth = 48f, cellHeight = 60f, count = 10))
        assertEquals(1, FavoriteGridDrag.targetIndex(6, dx = 0f, dy = -60f, cellWidth = 48f, cellHeight = 60f, count = 10))
        // 对角线
        assertEquals(7, FavoriteGridDrag.targetIndex(1, dx = 48f, dy = 60f, cellWidth = 48f, cellHeight = 60f, count = 10))
        // 越界夹紧
        assertEquals(4, FavoriteGridDrag.targetIndex(4, dx = 200f, dy = 0f, cellWidth = 48f, cellHeight = 60f, count = 10))
        assertEquals(0, FavoriteGridDrag.targetIndex(0, dx = -200f, dy = -200f, cellWidth = 48f, cellHeight = 60f, count = 10))
        assertEquals(9, FavoriteGridDrag.targetIndex(7, dx = 200f, dy = 200f, cellWidth = 48f, cellHeight = 60f, count = 10))
        assertEquals(0, FavoriteGridDrag.targetIndex(0, dx = 10f, dy = 10f, cellWidth = 48f, cellHeight = 60f, count = 1))
    }

    @Test fun dataUriRejectsOversizedBase64BeforeDecode() {
        val png = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+X89QAAAAASUVORK5CYII="
        val ok = DataUris.decode("data:image/png;base64,$png")
        assertNotNull(ok)
        assertTrue(ok!!.bytes.isNotEmpty())
        assertTrue(DataUris.exceedsMaxBytes("A".repeat(20), isBase64 = true, maxBytes = 8))
        assertFalse(DataUris.exceedsMaxBytes(png, isBase64 = true, maxBytes = 8L * 1024 * 1024))
        // 超长 Base64 在 decode 之前就被拒，不会走进 Base64.decode
        val huge = "data:image/png;base64," + "A".repeat(10_000)
        assertNull(DataUris.decode(huge, maxBytes = 8))
        assertNull(DataUris.decode("data:text/plain," + "x".repeat(100), maxBytes = 16))
    }

    // ---------- Bookmarks ----------

    @Test fun legacyBookmarkWithoutFavDefaultsToFavorite() {
        assertTrue(BookmarkMigration.isFavorite(hasFavKey = false, favValue = false))
        assertFalse(BookmarkMigration.isFavorite(hasFavKey = true, favValue = false))
        assertTrue(BookmarkMigration.isFavorite(hasFavKey = true, favValue = true))
        val missing = JSONObject("""{"id":1,"title":"知乎","url":"https://zhihu.com"}""")
        assertTrue(BookmarkMigration.isFavorite(missing))
        val off = JSONObject("""{"id":1,"title":"知乎","url":"https://zhihu.com","fav":false}""")
        assertFalse(BookmarkMigration.isFavorite(off))
    }

    @Test fun bookmarkRepoMigratesAndReordersFavorites() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val prefs = ctx.getSharedPreferences("bm-0310", Context.MODE_PRIVATE)
        prefs.edit().clear()
            .putBoolean("bookmarks_seeded", true)
            .putString(
                "bookmarks_json",
                """[{"id":1,"title":"旧收藏","url":"https://a.test/"},{"id":2,"title":"仅列表","url":"https://b.test/","fav":false},{"id":3,"title":"主页","url":"https://c.test/","fav":true}]""",
            )
            .apply()
        val repo = PrefsBookmarkRepository(prefs)
        val a = repo.bookmarks.value.first { it.id == 1L }
        assertTrue(a.isFavorite)
        assertNull(repo.bookmarks.value.first { it.id == 2L }.let { if (it.isFavorite) it else null })
        assertTrue(repo.favorites().any { it.id == 1L })
        assertTrue(repo.favorites().none { it.id == 2L })
        val edited = repo.updateBookmark(3, "主页改", "https://c.test/home", isFavorite = false)!!
        assertFalse(edited.isFavorite)
        assertTrue(repo.favorites().none { it.id == 3L })
        val added = repo.add("新", "https://d.test/", favorite = true)
        repo.reorderFavorites(listOf(added.id.toString(), "1"))
        assertEquals(listOf(added.id, 1L), repo.favorites().map { it.id })
    }

    // ---------- Downloads ----------

    @Test fun downloadDatesGroupTodayYesterdayAndRaw() {
        val cal = Calendar.getInstance(zone)
        cal.set(2026, Calendar.NOVEMBER, 29, 15, 0, 0)
        cal.set(Calendar.MILLISECOND, 0)
        val now = cal.timeInMillis
        fun at(day: Int, hour: Int, minute: Int): Long {
            val c = Calendar.getInstance(zone)
            c.set(2026, Calendar.NOVEMBER, day, hour, minute, 0)
            c.set(Calendar.MILLISECOND, 0)
            return c.timeInMillis
        }
        val today = item("t", at(29, 14, 18), 11_400_000, DownloadStatus.COMPLETED)
        val yesterday = item("y", at(28, 9, 5), 2_000_000, DownloadStatus.COMPLETED)
        val older = item("o", at(20, 8, 0), 500_000, DownloadStatus.FAILED)
        val groups = DownloadDates.group(listOf(older, today, yesterday), now, zone)
        assertEquals(listOf("今天 (2026-11-29)", "昨天", "2026-11-20"), groups.map { it.title })
        assertEquals("11-29 14:18 · 10.9 MB · 已完成", DownloadDates.subtitle(today, now, zone))
        assertTrue(DownloadDates.subtitle(yesterday, now, zone).startsWith("11-28 09:05"))
    }

    @Test fun resumeOffsetRequiresExistingPartAndKeepsPartOnAbort() {
        val dir = File(ApplicationProvider.getApplicationContext<Context>().cacheDir, "resume-0310").apply { mkdirs() }
        val name = "movie.bin"
        assertEquals(0L, DownloadResume.safeOffset(item("m", 0L, 100, DownloadStatus.FAILED, downloaded = 40), 0L))
        File(dir, "$name.part").writeBytes(ByteArray(40) { 1 })
        assertEquals(40L, DownloadResume.safeOffset(item("m", 0L, 100, DownloadStatus.FAILED, downloaded = 12, file = name), 40L))
        val dest = File(dir, "keep.bin")
        val part = File(dir, "keep.bin.part")
        val target = FileDownloadTarget(dest, resumeFrom = 0L)
        target.output.use { it.write(ByteArray(8) { 3 }) }
        target.abort()
        assertTrue(part.exists())
        assertEquals(8, part.length().toInt())
    }

    @Test fun engineResumesOn206AndRewritesOn200() {
        val port = startDualServer()
        val dir = File(ApplicationProvider.getApplicationContext<Context>().cacheDir, "engine-0310").apply { mkdirs() }
        val out206 = File(dir, "ok.bin")
        File(dir, "ok.bin.part").writeBytes(ByteArray(4) { 1 })
        val r206 = DownloadEngine.run(
            "http://127.0.0.1:$port/partial.bin",
            DownloadHeaders(),
            { resp ->
                assertTrue(resp.resumed)
                assertEquals(4L, resp.startOffset)
                FileDownloadTarget(out206, resumeFrom = resp.startOffset)
            },
            resumeFrom = 4L,
        )
        assertTrue(r206.toString(), r206 is DownloadOutcome.Success)
        val data206 = out206.readBytes()
        assertEquals(8, data206.size)
        assertEquals(1, data206[0].toInt())
        assertEquals(2, data206[4].toInt())

        val out200 = File(dir, "full.bin")
        File(dir, "full.bin.part").writeBytes(ByteArray(4) { 1 })
        val r200 = DownloadEngine.run(
            "http://127.0.0.1:$port/full.bin",
            DownloadHeaders(),
            { resp ->
                assertFalse(resp.resumed)
                assertEquals(0L, resp.startOffset)
                FileDownloadTarget(out200, resumeFrom = if (resp.resumed) resp.startOffset else 0L)
            },
            resumeFrom = 4L,
        )
        assertTrue(r200.toString(), r200 is DownloadOutcome.Success)
        val data200 = out200.readBytes()
        assertEquals(8, data200.size)
        assertTrue(data200.all { it.toInt() == 9 })
    }

    private fun item(
        id: String,
        created: Long,
        bytes: Long,
        status: DownloadStatus,
        downloaded: Long = bytes,
        file: String = "$id.bin",
    ) = DownloadItem(
        id = id,
        url = "https://cdn.test/$file",
        fileName = file,
        mimeType = "application/octet-stream",
        totalBytes = bytes,
        downloadedBytes = downloaded,
        status = status,
        createdAtEpochMs = created,
    )

    private fun startDualServer(): Int {
        val server = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0)
        val body = ByteArray(8) { if (it < 4) 1 else 2 }
        val full = ByteArray(8) { 9 }
        server.createContext("/partial.bin") { ex ->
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
        server.createContext("/full.bin") { ex ->
            // 即使带 Range 也返回 200 全文，验证不得追加
            ex.sendResponseHeaders(200, 8)
            ex.responseBody.write(full)
            ex.responseBody.close()
        }
        server.start()
        rangeServer = server
        return server.address.port
    }
}
