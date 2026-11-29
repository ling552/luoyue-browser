package com.seleneling.browser

import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import com.seleneling.browser.download.DownloadEngine
import com.seleneling.browser.download.DownloadHeaders
import com.seleneling.browser.download.DownloadItem
import com.seleneling.browser.download.DownloadOutcome
import com.seleneling.browser.download.DownloadPresentation
import com.seleneling.browser.download.DownloadSheetInfo
import com.seleneling.browser.download.DownloadStatus
import com.seleneling.browser.download.FileDownloadTarget
import com.seleneling.browser.navigation.IncomingIntents
import com.seleneling.browser.navigation.IncomingIntents.Incoming
import com.seleneling.browser.script.GmXhr
import com.seleneling.browser.settings.BrowserSettings
import com.seleneling.browser.settings.IslandPosition
import com.seleneling.browser.system.DefaultBrowser
import com.seleneling.browser.ui.chrome.DynamicToolbarPill
import com.seleneling.browser.ui.chrome.IslandActions
import com.seleneling.browser.ui.chrome.IslandTransparent
import com.seleneling.browser.ui.chrome.Security
import com.seleneling.browser.ui.downloads.DownloadConfirmSheetContent
import com.seleneling.browser.ui.downloads.DownloadSheetColors
import com.seleneling.browser.ui.downloads.DownloadSheetTags
import com.seleneling.browser.ui.downloads.DownloadSheetUi
import com.seleneling.browser.ui.pages.DownloadRowSpec
import com.seleneling.browser.ui.pages.DownloadsPage
import com.seleneling.browser.ui.settings.SettingsActions
import com.seleneling.browser.ui.settings.SettingsScreen
import com.seleneling.browser.ui.theme.LuoyueTheme
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * 0.3.3：GM_xmlhttpRequest 逐跳授权、下载器跨主机不沿用 Cookie、浏览器 intent / 清单、
 * 不透明胶囊、紧凑下载行、「下载文件？」面板、默认浏览器入口。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Release033Test {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var server: HttpServer
    private val seen = ConcurrentHashMap<String, Map<String, String>>()
    private val hits = ConcurrentHashMap<String, AtomicInteger>()
    private val app get() = RuntimeEnvironment.getApplication()
    private val port get() = server.address.port
    private val a get() = "http://127.0.0.1:$port"
    private val b get() = "http://localhost:$port"

    @Before fun start() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = java.util.concurrent.Executors.newCachedThreadPool()
        server.start()
    }

    @After fun stop() = server.stop(0)

    private fun route(path: String, handler: (HttpExchange) -> Unit) {
        server.createContext(path) { ex ->
            seen[path] = ex.requestHeaders.mapValues { it.value.joinToString(", ") }.mapKeys { it.key.lowercase() } + ("method" to ex.requestMethod)
            hits.getOrPut(path) { AtomicInteger() }.incrementAndGet()
            try { handler(ex) } finally { ex.close() }
        }
    }
    private fun redirect(ex: HttpExchange, to: String, code: Int = 302) { ex.responseHeaders.add("Location", to); ex.sendResponseHeaders(code, -1) }
    private fun ok(ex: HttpExchange, body: String) { val bytes = body.toByteArray(); ex.sendResponseHeaders(200, bytes.size.toLong()); ex.responseBody.use { it.write(bytes) } }
    private fun tmp(name: String) = File(app.cacheDir, "t033/$name").also { it.parentFile?.mkdirs(); it.delete() }
    private fun host(h: String) = java.net.URL(h).host

    // ======================= 5a. GM_xmlhttpRequest：逐跳授权 =======================

    private fun xhr(url: String, method: String = "GET", headers: Map<String, String> = emptyMap(), data: String? = null, allowed: Set<String>) =
        GmXhr.perform(JSONObject().put("url", url).put("method", method).put("headers", JSONObject(headers)).put("data", data ?: JSONObject.NULL)) { it in allowed }

    @Test fun gmXhr_redirectToUnauthorizedHost_isDenied() {
        route("/ga/start") { redirect(it, "$b/gb/secret") }
        route("/gb/secret") { ok(it, "should not be reached") }
        val r = xhr("$a/ga/start", allowed = setOf("127.0.0.1"))
        assertTrue(r.toString(), r.has("error"))
        assertTrue(r.getString("error").contains("未授权访问 localhost"))
        assertNull("未授权主机不能被请求", hits["/gb/secret"])
    }

    @Test fun gmXhr_redirectWithinAuthorizedHosts_followedManually() {
        route("/gc/start") { redirect(it, "$b/gd/data", 301) }
        route("/gd/data") { ok(it, "hello") }
        val r = xhr("$a/gc/start", allowed = setOf("127.0.0.1", "localhost"))
        assertEquals(200, r.getInt("status"))
        assertEquals("hello", r.getString("text"))
        assertEquals("$b/gd/data", r.getString("url"))
    }

    @Test fun gmXhr_redirectLimitedToFiveHops() {
        for (i in 0 until 6) route("/gh$i/") { redirect(it, "/gh${i + 1}/") }
        route("/gh6/") { ok(it, "end") }
        val fail = xhr("$a/gh0/", allowed = setOf("127.0.0.1"))
        assertTrue(fail.optString("error").contains("跳转次数过多"))
        assertEquals(5, GmXhr.MAX_REDIRECTS)
        assertEquals(200, xhr("$a/gh1/", allowed = setOf("127.0.0.1")).getInt("status"))
    }

    @Test fun gmXhr_crossHostHopDropsScriptCredentials() {
        route("/gk/start") { redirect(it, "$b/gl/end", 307) }
        route("/gl/end") { ok(it, "x") }
        xhr("$a/gk/start", headers = mapOf("Cookie" to "sid=1", "Authorization" to "Bearer t", "X-Test" to "keep"), allowed = setOf("127.0.0.1", "localhost"))
        assertEquals("sid=1", seen["/gk/start"]!!["cookie"])
        assertNull(seen["/gl/end"]!!["cookie"])
        assertNull(seen["/gl/end"]!!["authorization"])
        assertEquals("keep", seen["/gl/end"]!!["x-test"])
    }

    @Test fun gmXhr_303BecomesGet_307KeepsPost() {
        route("/gp/303") { redirect(it, "/gp/after303", 303) }
        route("/gp/after303") { ok(it, "a") }
        route("/gp/307") { redirect(it, "/gp/after307", 307) }
        route("/gp/after307") { ok(it, it.requestBody.readBytes().decodeToString()) }
        xhr("$a/gp/303", method = "POST", data = "x=1", allowed = setOf("127.0.0.1"))
        assertEquals("GET", seen["/gp/after303"]!!["method"])
        val r = xhr("$a/gp/307", method = "POST", data = "x=2", allowed = setOf("127.0.0.1"))
        assertEquals("POST", seen["/gp/after307"]!!["method"])
        assertEquals("x=2", r.getString("text"))
    }

    // ======================= 5b. DownloadEngine：没有 Cookie 查询时跨主机不沿用原 Cookie =======================

    @Test fun downloadEngine_noCookieLookup_crossHostDropsCookie() {
        route("/da/start.bin") { redirect(it, "$b/db/file.bin") }
        route("/db/file.bin") { ok(it, "data") }
        val out = DownloadEngine.run("$a/da/start.bin", DownloadHeaders("UA", "sid=A", "$a/page"), { FileDownloadTarget(tmp("x1.bin")) })
        assertTrue(out.toString(), out is DownloadOutcome.Success)
        assertEquals("sid=A", seen["/da/start.bin"]!!["cookie"])
        assertNull("跨主机不能带原站 Cookie", seen["/db/file.bin"]!!["cookie"])
    }

    @Test fun downloadEngine_noCookieLookup_sameHostKeepsCookie() {
        route("/dc/start.bin") { redirect(it, "/dd/file.bin") }
        route("/dd/file.bin") { ok(it, "data") }
        val out = DownloadEngine.run("$a/dc/start.bin", DownloadHeaders("UA", "sid=A", null), { FileDownloadTarget(tmp("x2.bin")) })
        assertTrue(out is DownloadOutcome.Success)
        assertEquals("sid=A", seen["/dd/file.bin"]!!["cookie"])
    }

    @Test fun downloadEngine_withCookieLookup_usesCurrentUrlCookie() {
        route("/de/start.bin") { redirect(it, "$b/df/file.bin") }
        route("/df/file.bin") { ok(it, "data") }
        val jar = mapOf("127.0.0.1" to "sid=A", "localhost" to "sid=B")
        DownloadEngine.run("$a/de/start.bin", DownloadHeaders("UA", "sid=A", null), { FileDownloadTarget(tmp("x3.bin")) }, cookieFor = { jar[host(it)] })
        assertEquals("sid=B", seen["/df/file.bin"]!!["cookie"])
    }

    @Test fun downloadEngine_hopHeadersRules() {
        val h = DownloadHeaders("UA", "sid=A", "r")
        assertEquals(h, DownloadEngine.hopHeaders(h, "https://a.test/x", "https://b.test/y", 0, null))
        assertNull(DownloadEngine.hopHeaders(h, "https://a.test/x", "https://b.test/y", 1, null).cookie)
        assertEquals("sid=A", DownloadEngine.hopHeaders(h, "https://a.test/x", "https://A.test/z", 1, null).cookie)
        assertNull(DownloadEngine.hopHeaders(h, "https://a.test/x", "https://a.test/z", 1) { null }.cookie)
    }

    // ======================= 3. 浏览器 intent / 清单 =======================

    private val pm get() = app.packageManager
    private fun resolves(intent: Intent): Boolean =
        pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY).any { it.activityInfo.name == MainActivity::class.java.name }

    @Test fun manifest_viewHttpHttpsBrowsable() {
        for (scheme in listOf("http", "https")) {
            val i = Intent(Intent.ACTION_VIEW, Uri.parse("$scheme://example.com/a?b=1")).addCategory(Intent.CATEGORY_BROWSABLE).setPackage(app.packageName)
            assertTrue("VIEW+DEFAULT+BROWSABLE $scheme 应解析到 MainActivity", resolves(i))
        }
        val html = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("https://example.com/p"), "text/html").addCategory(Intent.CATEGORY_BROWSABLE).setPackage(app.packageName)
        assertTrue(resolves(html))
        val local = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("content://x.provider/page.html"), "text/html").setPackage(app.packageName)
        assertTrue(resolves(local))
        // 其它 scheme 不接
        assertFalse(resolves(Intent(Intent.ACTION_VIEW, Uri.parse("javascript:alert(1)")).setPackage(app.packageName)))
    }

    @Test fun manifest_mainAppBrowserWebSearchSend() {
        assertTrue(resolves(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_BROWSER).setPackage(app.packageName)))
        assertTrue(resolves(Intent(Intent.ACTION_WEB_SEARCH).setPackage(app.packageName)))
        assertTrue(resolves(Intent(Intent.ACTION_SEND).setType("text/plain").setPackage(app.packageName)))
        // 启动器入口保留
        assertTrue(pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(app.packageName), 0)
            .any { it.activityInfo.name == MainActivity::class.java.name })
    }

    @Test fun manifest_mainActivitySingleTask() {
        val info = pm.getActivityInfo(ComponentName(app, MainActivity::class.java), 0)
        assertEquals(ActivityInfo.LAUNCH_SINGLE_TASK, info.launchMode)
    }

    @Test fun incomingIntents_parse() {
        assertEquals(Incoming.Url("https://a.test/x"), IncomingIntents.parse(IncomingIntents.ACTION_VIEW, "https://a.test/x", null, null, null))
        assertEquals(Incoming.Url("http://a.test"), IncomingIntents.parse(IncomingIntents.ACTION_VIEW, "http://a.test", null, null, null))
        assertNull(IncomingIntents.parse(IncomingIntents.ACTION_VIEW, "javascript:alert(1)", null, null, null))
        assertNull(IncomingIntents.parse(IncomingIntents.ACTION_VIEW, "file:///sdcard/a.html", "text/html", null, null))
        assertNull(IncomingIntents.parse(IncomingIntents.ACTION_VIEW, "intent://x#Intent;end", null, null, null))
        assertNull(IncomingIntents.parse(IncomingIntents.ACTION_VIEW, "https://", null, null, null))
        assertEquals(Incoming.LocalPage("content://p/a.html"), IncomingIntents.parse(IncomingIntents.ACTION_VIEW, "content://p/a.html", "text/html", null, null))
        assertNull(IncomingIntents.parse(IncomingIntents.ACTION_VIEW, "content://p/a.png", "image/png", null, null))
        assertEquals(Incoming.Search("落月 浏览器"), IncomingIntents.parse(IncomingIntents.ACTION_WEB_SEARCH, null, null, " 落月 浏览器 ", null))
        assertEquals(Incoming.Url("https://b.test/"), IncomingIntents.parse(IncomingIntents.ACTION_WEB_SEARCH, null, null, "https://b.test/", null))
        assertNull(IncomingIntents.parse(IncomingIntents.ACTION_WEB_SEARCH, null, null, "javascript:alert(1)", null))
        assertEquals(Incoming.Url("https://c.test/p?q=1"), IncomingIntents.parse(IncomingIntents.ACTION_SEND, null, "text/plain", null, "看看这个 https://c.test/p?q=1 。"))
        assertEquals(Incoming.Search("hello world"), IncomingIntents.parse(IncomingIntents.ACTION_SEND, null, "text/plain", null, "hello world"))
        assertNull(IncomingIntents.parse(IncomingIntents.ACTION_SEND, null, "image/png", null, "x"))
        assertNull(IncomingIntents.parse(Intent.ACTION_MAIN, null, null, null, null))
    }

    @Test fun incomingIntents_searchUsesCurrentEngine() {
        val tpl = "https://www.google.com/search?q=%s"
        assertEquals("https://www.google.com/search?q=%E8%90%BD%E6%9C%88%20a%2Bb", IncomingIntents.target(Incoming.Search("落月 a+b"), tpl))
        assertEquals("https://a.test/", IncomingIntents.target(Incoming.Url("https://a.test/"), tpl))
        assertEquals(BrowserSettings().searchTemplate().replace("%s", "x"), IncomingIntents.target(Incoming.Search("x"), BrowserSettings().searchTemplate()))
    }

    // ======================= 1. 胶囊不透明，条带透明 =======================

    @Test fun toolbar_pillOpaqueOnRedPage() {
        rule.setContent {
            LuoyueTheme {
                Box(Modifier.fillMaxSize().background(Color.Red)) {
                    DynamicToolbarPill("https://www.example.com/abc", Security.SECURE, null, emptyList(), 30f * 3, IslandPosition.FOLLOW_CAMERA,
                        IslandActions({}, {}, {}, {}), showHandle = false)
                }
            }
        }
        val img = rule.onRoot().captureToImage().toPixelMap()
        val node = rule.onNodeWithContentDescription("灵动工具栏", substring = true).fetchSemanticsNode().boundsInRoot
        val p = img[node.left.toInt() + 6, node.center.y.toInt()]
        assertNotEquals("胶囊内部不能透出红色网页", Color.Red.toArgb(), p.toArgb())
        assertTrue("浅色胶囊应接近白色：$p", p.red > 0.95f && p.green > 0.95f && p.blue > 0.95f)
    }

    @Test fun toolbar_pillOpaqueDark() {
        rule.setContent {
            LuoyueTheme(dark = true) {
                Box(Modifier.fillMaxSize().background(Color.Red)) {
                    DynamicToolbarPill("https://www.example.com/abc", Security.SECURE, null, emptyList(), 30f * 3, IslandPosition.FOLLOW_CAMERA,
                        IslandActions({}, {}, {}, {}), showHandle = false)
                }
            }
        }
        val img = rule.onRoot().captureToImage().toPixelMap()
        val node = rule.onNodeWithContentDescription("灵动工具栏", substring = true).fetchSemanticsNode().boundsInRoot
        val p = img[node.left.toInt() + 6, node.center.y.toInt()]
        assertEquals(Color(0xFF1E2430).toArgb(), p.toArgb())
    }

    @Test fun toolbar_bandTransparentAndColorOrder() {
        assertEquals(0f, IslandTransparent.BandFill.alpha)
        assertFalse(IslandTransparent.EDGE_TO_EDGE)
        val sampled = Color(0xFFFAFBFC); val theme = Color(0xFF1E2327); val base = Color.White
        assertEquals(sampled, IslandTransparent.bandColor(sampled, theme, base))
        assertEquals(theme, IslandTransparent.bandColor(null, theme, base))
        assertEquals(base, IslandTransparent.bandColor(null, null, base))
    }

    // ======================= 2. 紧凑下载行 =======================

    private val running = DownloadItem("r", "https://x.test/a.apk", "落月浏览器-v0.3.2.apk", null, totalBytes = 20L * 1048576, downloadedBytes = (8.2 * 1048576).toLong(), status = DownloadStatus.RUNNING, createdAtEpochMs = 0)
    private val done = DownloadItem("c", "https://x.test/b.zip", "落月浏览器-v0.3.2-源码.zip", null, totalBytes = (12.4 * 1048576).toLong(), downloadedBytes = (12.4 * 1048576).toLong(), status = DownloadStatus.COMPLETED, localUri = "content://x/1", createdAtEpochMs = 0)
    private val failed = DownloadItem("f", "https://x.test/r.pdf", "report-2026-11.pdf", null, totalBytes = null, status = DownloadStatus.FAILED,
        failureReason = "服务器返回 403（服务器拒绝访问，可能需要登录或防盗链）", httpStatus = 403, createdAtEpochMs = 0)

    @Test fun downloadList_compactRowHeights() {
        rule.setContent { LuoyueTheme { DownloadsPage(listOf(running, done, failed), {}, autoRefresh = false) } }
        val d = rule.density.density
        fun h(id: String) = rule.onNodeWithTag(DownloadRowSpec.TAG_PREFIX + id).fetchSemanticsNode().boundsInRoot.height / d
        val hd = h("c"); val hf = h("f"); val hr = h("r")
        assertTrue("已完成行 52–64dp：$hd", hd in 51f..64f)
        assertTrue("失败行 52–64dp：$hf", hf in 51f..64f)
        assertTrue("下载中行稍高但 ≤ 64dp：$hr", hr in 55f..64f && hr >= hd)
        assertEquals(32f, DownloadRowSpec.Tile.value)
    }

    @Test fun downloadList_compactLines() {
        assertEquals("下载中 41% · 8.2 / 20.0 MB", DownloadPresentation.compactLine(running))
        assertEquals("已完成 · 12.4 MB", DownloadPresentation.compactLine(done))
        assertEquals("失败 · 服务器拒绝访问 (403)", DownloadPresentation.compactLine(failed))
        assertEquals("失败 · 连接超时", DownloadPresentation.compactLine(failed.copy(httpStatus = null, failureReason = "连接超时（SocketTimeoutException）")))
        assertEquals("下载中 · 3.0 MB · 大小未知", DownloadPresentation.compactLine(running.copy(totalBytes = null, downloadedBytes = 3L * 1048576)))
    }

    @Test fun downloadList_failedRowExpandsFullReason() {
        rule.setContent { LuoyueTheme { DownloadsPage(listOf(failed), {}, autoRefresh = false) } }
        rule.onNodeWithText("失败 · 服务器拒绝访问 (403)", substring = true).assertExists().performClick()
        rule.onNodeWithText("失败 · 服务器返回 403（服务器拒绝访问，可能需要登录或防盗链）").assertExists()
    }

    // ======================= 4.「下载文件？」面板 =======================

    private val apkUi = DownloadSheetUi("OX-2.0.1-release (1).apk", "application/vnd.android.package-archive", (13.2 * 1048576).toLong(),
        "https://objects.githubusercontent.com/x/OX.apk", "https://github.com/ling552/x/releases/tag/2.0.1")

    @Test fun sheetInfo_typesRiskAndNames() {
        assertEquals("APK 安装包", DownloadSheetInfo.typeLabel("a.apk", null))
        assertEquals("PDF 文档", DownloadSheetInfo.typeLabel("a.pdf", null))
        assertEquals("ZIP 压缩包", DownloadSheetInfo.typeLabel("a.zip", "application/zip"))
        assertEquals("安装包可能有风险，请确认来源可信", DownloadSheetInfo.riskLine("a.apk", null))
        assertNull(DownloadSheetInfo.riskLine("a.pdf", "application/pdf"))
        assertEquals("报告.pdf", DownloadSheetInfo.finalName("报告", "report.pdf"))
        assertEquals("报告.txt", DownloadSheetInfo.finalName("报告.txt", "report.pdf"))
        assertEquals("report.pdf", DownloadSheetInfo.finalName("   ", "report.pdf"))
        assertEquals("a_b.pdf", DownloadSheetInfo.finalName("a/b", "x.pdf"))
        assertEquals("github.com", apkUi.domain)
        assertEquals("13.2 MB · APK 安装包", apkUi.metaLine)
        assertEquals("大小未知 · APK 安装包", apkUi.copy(sizeBytes = null).metaLine)
    }

    @Test fun sheet_showsFileInfo_riskIsOneSmallLineBelowCard() {
        rule.setContent { LuoyueTheme { DownloadConfirmSheetContent(apkUi, {}, {}) } }
        rule.onNodeWithText("下载文件？").assertExists()
        rule.onNodeWithText("请自行判断").assertDoesNotExist()
        rule.onNodeWithText("13.2 MB · APK 安装包").assertExists()
        rule.onNodeWithText("保存到 Download · 来自 github.com").assertExists()
        val risk = rule.onNodeWithText("安装包可能有风险，请确认来源可信").fetchSemanticsNode()
        val card = rule.onNodeWithText("13.2 MB · APK 安装包").fetchSemanticsNode().boundsInRoot
        val confirm = rule.onNodeWithTag(DownloadSheetTags.CONFIRM).fetchSemanticsNode().boundsInRoot
        assertTrue("风险小字在文件信息下面", risk.boundsInRoot.top > card.bottom)
        assertTrue("风险小字在按钮上面", risk.boundsInRoot.bottom < confirm.top)
        val rh = risk.boundsInRoot.height / rule.density.density; assertTrue("风险只有一行（11sp）：$rh", rh < 20f)
        rule.onNodeWithText("下载").assertExists()
        rule.onNodeWithText("取消").assertExists()
        assertEquals(Color(0xFFC2410C), DownloadSheetColors.LightWarn)
    }

    @Test fun sheet_noRiskLineForPdf_unknownSize() {
        rule.setContent { LuoyueTheme { DownloadConfirmSheetContent(DownloadSheetUi("report.pdf", "application/pdf", null, "https://a.test/r.pdf", null), {}, {}) } }
        rule.onNodeWithText("大小未知 · PDF 文档").assertExists()
        rule.onNodeWithTag(DownloadSheetTags.RISK).assertDoesNotExist()
    }

    @Test fun sheet_filenameEditable_keepsExtension() {
        var confirmed: String? = null
        rule.setContent { LuoyueTheme { DownloadConfirmSheetContent(apkUi, {}, { confirmed = it }) } }
        rule.onNodeWithTag(DownloadSheetTags.NAME).performClick()
        rule.onNodeWithTag(DownloadSheetTags.NAME_FIELD).performTextReplacement("OX 正式版")
        rule.onNodeWithTag(DownloadSheetTags.CONFIRM).performClick()
        assertEquals("OX 正式版.apk", confirmed)
    }

    @Test fun sheet_probeLengthViaHead() {
        route("/pl/redir.bin") { redirect(it, "/pl/file.bin") }
        route("/pl/file.bin") { ex ->
            ex.responseHeaders.add("Content-Length", "123456")
            if (ex.requestMethod == "HEAD") ex.sendResponseHeaders(200, -1) else ok(ex, "x")
        }
        assertEquals(123456L, DownloadSheetInfo.probeLength("$a/pl/redir.bin", DownloadHeaders("UA", null, null)))
        assertEquals("HEAD", seen["/pl/file.bin"]!!["method"])
        assertNull(DownloadSheetInfo.probeLength("http://127.0.0.1:1/x", DownloadHeaders(), timeoutMs = 500))
        assertNull(DownloadSheetInfo.probeLength("data:text/plain,hi", DownloadHeaders()))
    }

    // ======================= 3b. 设置里的「设为默认浏览器」 =======================

    private fun settingsScreen(isDefault: Boolean, onDefault: () -> Unit = {}) {
        rule.setContent {
            LuoyueTheme {
                SettingsScreen(BrowserSettings(), "无", false, SettingsActions({}, {}, {}, {}, {}, onDefaultBrowser = onDefault), isDefaultBrowser = isDefault)
            }
        }
    }

    @Test fun settings_defaultBrowserEntry_notHeld() {
        var clicked = false
        settingsScreen(false) { clicked = true }
        rule.onNodeWithText(DefaultBrowser.LABEL).assertIsDisplayed().performClick()
        rule.onNodeWithText(DefaultBrowser.NOT_HELD).assertExists()
        assertTrue(clicked)
    }

    @Test fun settings_defaultBrowserEntry_held() {
        settingsScreen(true)
        rule.onNodeWithText("已是默认浏览器").assertExists()
    }

    @Test fun defaultBrowser_requestIntentsFallbacks() {
        val intents = DefaultBrowser.requestIntents(app)
        assertTrue(intents.any { it.action == android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS })
        assertEquals(android.provider.Settings.ACTION_SETTINGS, intents.last().action)
        assertFalse(DefaultBrowser.isDefault(app) && false)
    }

    // ======================= 0.3.3 复核：改名只选主名 / 风险小字用次要文字色 =======================

    @Test fun sheetInfo_renameSelection() {
        assertEquals(0 until 20, DownloadSheetInfo.renameSelection("OX-2.0.1-release (1).apk"))
        assertEquals(0 until 11, DownloadSheetInfo.renameSelection("archive.tar.gz"))
        assertEquals(0 until 6, DownloadSheetInfo.renameSelection("README"))
        assertEquals(0 until 7, DownloadSheetInfo.renameSelection(".bashrc"))
    }

    private fun nameFieldSelection() = rule.onNodeWithTag(DownloadSheetTags.NAME_FIELD).fetchSemanticsNode()
        .config[androidx.compose.ui.semantics.SemanticsProperties.TextSelectionRange]

    @Test fun sheet_renameSelectsOnlyPartBeforeExtension() {
        rule.setContent { LuoyueTheme { DownloadConfirmSheetContent(apkUi, {}, {}) } }
        rule.onNodeWithTag(DownloadSheetTags.NAME).performClick()
        rule.waitForIdle()
        assertEquals(androidx.compose.ui.text.TextRange(0, "OX-2.0.1-release (1)".length), nameFieldSelection())
    }

    @Test fun sheet_renameSelectsWholeNameWithoutExtension() {
        rule.setContent { LuoyueTheme { DownloadConfirmSheetContent(apkUi.copy(fileName = "README", mimeType = "text/plain"), {}, {}) } }
        rule.onNodeWithTag(DownloadSheetTags.NAME).performClick()
        rule.waitForIdle()
        assertEquals(androidx.compose.ui.text.TextRange(0, 6), nameFieldSelection())
    }

    private fun near(p: Color, c: Color, tol: Float = 0.08f) =
        kotlin.math.abs(p.red - c.red) < tol && kotlin.math.abs(p.green - c.green) < tol && kotlin.math.abs(p.blue - c.blue) < tol

    @Test fun sheet_riskTextSecondaryColour_dotOrange() {
        rule.setContent { LuoyueTheme { DownloadConfirmSheetContent(apkUi, {}, {}) } }
        val img = rule.onRoot().captureToImage().toPixelMap()
        val row = rule.onNodeWithTag(DownloadSheetTags.RISK).fetchSemanticsNode().boundsInRoot
        val text = rule.onNodeWithText("安装包可能有风险，请确认来源可信").fetchSemanticsNode().boundsInRoot
        val orange = DownloadSheetColors.LightWarn
        val secondary = com.seleneling.browser.ui.theme.LightPalette.textSecondary
        var textOrange = 0; var textSecondary = 0; var dotOrange = 0
        for (y in text.top.toInt() until text.bottom.toInt()) {
            for (x in text.left.toInt() until text.right.toInt()) { val p = img[x, y]; if (near(p, orange)) textOrange++; if (near(p, secondary, 0.05f)) textSecondary++ }
            for (x in row.left.toInt() until text.left.toInt()) if (near(img[x, y], orange)) dotOrange++
        }
        assertEquals("风险文字不能是橙色", 0, textOrange)
        assertTrue("风险文字应是次要文字色", textSecondary > 10)
        assertTrue("前面的小圆点仍是橙色", dotOrange > 10)
    }

    @Test fun sheet_noticeLines_secondaryText_blueDot_noRiskTag() {
        val ui = DownloadSheetUi("report.pdf", "application/pdf", 1_400_000, "https://a.test/r.pdf", null,
            notes = listOf(DownloadSheetInfo.INCOGNITO_NOTE, DownloadSheetInfo.mobileNote(60L * 1048576)))
        rule.setContent { LuoyueTheme { DownloadConfirmSheetContent(ui, {}, {}) } }
        rule.onNodeWithTag(DownloadSheetTags.RISK).assertDoesNotExist()
        rule.onNodeWithText(DownloadSheetInfo.INCOGNITO_NOTE).assertExists()
        rule.onNodeWithText("正在使用移动网络，文件较大（60.0 MB）").assertExists()
        val img = rule.onRoot().captureToImage().toPixelMap()
        val text = rule.onNodeWithText(DownloadSheetInfo.INCOGNITO_NOTE).fetchSemanticsNode().boundsInRoot
        var orange = 0; var blueDot = 0
        val blue = com.seleneling.browser.ui.scripts.ScriptPanelColors.tileText(com.seleneling.browser.ui.components.LyCardStyle.LIGHT)
        for (y in text.top.toInt() until text.bottom.toInt()) {
            for (x in text.left.toInt() until text.right.toInt()) if (near(img[x, y], DownloadSheetColors.LightWarn)) orange++
            for (x in 0 until text.left.toInt()) if (near(img[x, y], blue)) blueDot++
        }
        assertEquals(0, orange)
        assertTrue("提醒小圆点是蓝色", blueDot > 10)
    }
}
