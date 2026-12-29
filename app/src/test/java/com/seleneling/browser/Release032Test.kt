package com.seleneling.browser

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.seleneling.browser.download.DownloadBridge
import com.seleneling.browser.download.DownloadEngine
import com.seleneling.browser.download.DownloadEvent
import com.seleneling.browser.download.DownloadHeaders
import com.seleneling.browser.download.DownloadItem
import com.seleneling.browser.download.DownloadNames
import com.seleneling.browser.download.DownloadOutcome
import com.seleneling.browser.download.DownloadPresentation
import com.seleneling.browser.download.DownloadRequest
import com.seleneling.browser.download.DownloadStatus
import com.seleneling.browser.download.FileDownloadTarget
import com.seleneling.browser.script.ScriptFetcher
import com.seleneling.browser.script.ScriptInjector
import com.seleneling.browser.script.ScriptLinkKind
import com.seleneling.browser.script.ScriptLinks
import com.seleneling.browser.script.UserScriptHeader
import com.seleneling.browser.script.UserScriptMeta
import com.seleneling.browser.script.UserScriptParser
import com.seleneling.browser.script.UserScriptStore
import com.seleneling.browser.settings.IslandPosition
import com.seleneling.browser.ui.chrome.DynamicToolbarPill
import com.seleneling.browser.ui.chrome.IslandActions
import com.seleneling.browser.ui.chrome.IslandTransparent
import com.seleneling.browser.ui.chrome.Security
import com.seleneling.browser.ui.downloads.DownloadPromptBar
import com.seleneling.browser.ui.downloads.DownloadPromptKind
import com.seleneling.browser.ui.downloads.DownloadPromptUi
import com.seleneling.browser.ui.scripts.ScriptInstallPanelContent
import com.seleneling.browser.ui.scripts.ScriptInstallUi
import com.seleneling.browser.ui.scripts.ScriptSites
import com.seleneling.browser.ui.scripts.grantsLabel
import com.seleneling.browser.ui.theme.LuoyueTheme
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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

/**
 * 0.3.2：脚本链接解析 / 大脚本流式存储 / 应用内下载器 / 透明工具栏。
 * 本地 HTTP 服务器用 JDK 自带的 com.sun.net.httpserver（不加依赖）。
 * DSH 核对用例：download_bigFile_*、download_noContentLength_*、download_cookie_*、plainJs_*（名字前缀可直接 --tests 过滤）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Release032Test {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var server: HttpServer
    private val seenHeaders = ConcurrentHashMap<String, Map<String, String>>()
    private val app get() = RuntimeEnvironment.getApplication()
    private val base get() = "http://127.0.0.1:${server.address.port}"

    private fun header(name: String, version: String = "1.0", extra: String = "") =
        "// ==UserScript==\n// @name $name\n// @namespace https://luoyue.test\n// @version $version\n// @author moonlight-dev\n" +
            "// @description 去除广告与悬浮窗\n// @match https://*.zhihu.com/*\n// @match https://*.bilibili.com/*\n" +
            "// @match https://github.com/*\n// @match https://a.test/*\n// @grant GM_setValue\n$extra// ==/UserScript==\n"

    @Before fun startServer() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = java.util.concurrent.Executors.newCachedThreadPool()
        server.start()
    }

    @After fun stopServer() = server.stop(0)

    private fun route(path: String, handler: (HttpExchange) -> Unit) {
        server.createContext(path) { ex ->
            seenHeaders[path] = ex.requestHeaders.mapValues { it.value.joinToString(", ") }.mapKeys { it.key.lowercase() }
            try { handler(ex) } finally { ex.close() }
        }
    }

    private fun serveBytes(ex: HttpExchange, bytes: ByteArray, contentLength: Boolean = true, type: String = "application/octet-stream") {
        ex.responseHeaders.add("Content-Type", type)
        ex.sendResponseHeaders(200, if (contentLength) bytes.size.toLong() else 0L) // 0 = chunked，没有 Content-Length
        ex.responseBody.use { it.write(bytes) }
    }

    private fun tmp(name: String) = File(app.cacheDir, "t032/$name").also { it.parentFile?.mkdirs(); it.delete() }

    // ======================= 1. 透明工具栏 =======================

    // 0.3.3：胶囊恢复主题底色，透明 / 亮度墨色相关断言移到 Release033Test（只保留条带透明 + 状态栏图标亮度判断）
    @Test fun toolbar_bandAlphaZero() {
        assertEquals(0f, IslandTransparent.BandFill.alpha)
    }

    @Test fun toolbar_statusIconThresholdHysteresis() {
        assertTrue(IslandTransparent.darkInk(0.51f))
        assertFalse(IslandTransparent.darkInk(0.50f)) // > 0.5 才用深色图标
        assertFalse(IslandTransparent.darkInk(0.2f))
        assertTrue(IslandTransparent.darkInk(0.48f, previous = true))
        assertFalse(IslandTransparent.darkInk(0.52f, previous = false))
        assertFalse(IslandTransparent.darkInk(0.40f, previous = true))
        assertTrue(IslandTransparent.darkInk(0.60f, previous = false))
    }

    @Test fun toolbar_luminanceHelpers() {
        assertEquals(1f, IslandTransparent.averageLuminance(IntArray(4) { 0xFFFFFFFF.toInt() }), 0.001f)
        assertEquals(0f, IslandTransparent.averageLuminance(IntArray(4) { 0xFF000000.toInt() }), 0.001f)
        assertTrue(IslandTransparent.fallbackLuminance(Color(0xFF2D5FA0), false) < 0.5f)
        assertTrue(IslandTransparent.fallbackLuminance(null, false) > 0.5f)
        assertTrue(IslandTransparent.fallbackLuminance(null, true) < 0.5f)
    }

    // ======================= 2. 脚本链接识别 =======================

    @Test fun script_userJsRecognition() {
        assertEquals(ScriptLinkKind.USER_SCRIPT, ScriptLinks.classify("https://greasyfork.org/scripts/1/code/a.user.js"))
        assertEquals(ScriptLinkKind.USER_SCRIPT, ScriptLinks.classify("http://x.test/A.USER.JS?v=2#top"))
        assertEquals(ScriptLinkKind.PLAIN_JS, ScriptLinks.classify("https://cdn.test/lib/jquery.min.js"))
        assertEquals(ScriptLinkKind.NONE, ScriptLinks.classify("https://x.test/user.js.html"))
        assertEquals(ScriptLinkKind.NONE, ScriptLinks.classify("https://x.test/?file=a.user.js"))
        assertEquals(ScriptLinkKind.NONE, ScriptLinks.classify("file:///sdcard/a.user.js"))
        assertEquals(ScriptLinkKind.NONE, ScriptLinks.classify("https://x.test"))
    }

    @Test fun plainJs_headDetection_withHeaderShowsPanel() {
        val body = header("普通后缀的脚本") + "console.log(1);\n"
        route("/lib/withheader.js") { serveBytes(it, body.toByteArray(), type = "application/javascript") }
        var metaSeen: UserScriptMeta? = null
        val r = ScriptFetcher.fetch("$base/lib/withheader.js", ScriptFetcher.Headers(), tmp("a.js"), object : ScriptFetcher.Listener {
            override fun onMeta(meta: UserScriptMeta, totalBytes: Long) { metaSeen = meta }
        })
        assertTrue(r is ScriptFetcher.Result.Done)
        assertEquals("普通后缀的脚本", metaSeen?.name)
    }

    /** 普通 .js（没有 // ==UserScript==）：只读开头 64KB 就判定不是脚本，照常打开，不提示。 */
    @Test fun plainJs_withoutHeader_opensNormallyNoPrompt() {
        val body = ("var x = 1;\n".repeat(200_000)).toByteArray() // ≈ 2.2MB
        var sentBytes = 0L
        route("/lib/app.js") { ex ->
            ex.sendResponseHeaders(200, body.size.toLong())
            runCatching { ex.responseBody.use { out -> var i = 0; while (i < body.size) { val n = minOf(8192, body.size - i); out.write(body, i, n); sentBytes += n; i += n } } }
        }
        val out = tmp("b.js")
        val r = ScriptFetcher.fetch("$base/lib/app.js", ScriptFetcher.Headers(), out)
        assertEquals(ScriptFetcher.Result.NotUserScript, r)
        assertFalse(out.exists())
        // 照常打开：放行一次后 WebView 不再拦截
        ScriptLinks.allowOnce(null, "$base/lib/app.js")
        assertTrue(ScriptLinks.consumeAllowance(null, "$base/lib/app.js"))
        assertFalse(ScriptLinks.consumeAllowance(null, "$base/lib/app.js"))
    }

    @Test fun script_cancelOpensNormally() {
        val url = "https://greasyfork.org/x.user.js"
        val view = android.webkit.WebView(app)
        assertFalse(ScriptLinks.consumeAllowance(view, url))
        ScriptLinks.allowOnce(view, url) // 面板「取消」
        assertTrue(ScriptLinks.consumeAllowance(view, url)) // 这次 shouldOverrideUrlLoading 放行 = 照常打开 / 下载
        assertFalse(ScriptLinks.consumeAllowance(view, url)) // 只放行一次
    }

    @Test fun script_panelShowsInstallAndUpdateTexts() {
        val meta = UserScriptParser.parse(header("网页净化助手", "2.5.1", "// @match https://b.test/*\n// @match https://c.test/*\n// @grant GM_xmlhttpRequest\n"))
        assertEquals("moonlight-dev", meta.author)
        assertEquals("*.zhihu.com、*.bilibili.com、github.com 等 6 个", ScriptSites.summary(meta))
        assertEquals("GM_setValue、GM_xmlhttpRequest", grantsLabel(meta))
        val install = ScriptInstallUi("https://greasyfork.org/a.user.js", meta, 1_887_437, 1_887_437, ready = true)
        assertEquals("解析并安装", install.confirmLabel)
        assertEquals("1.8 MB", install.sizeText)
        val update = install.copy(existingVersion = "2.4.0", isUpdate = true)
        assertEquals("2.4.0 → 2.5.1", update.versionText)
        assertEquals("更新", update.confirmLabel)
        rule.setContent { LuoyueTheme { ScriptInstallPanelContent(update, {}, {}) } }
        rule.onNodeWithText("更新脚本？").assertExists()
        rule.onNodeWithText("2.4.0 → 2.5.1").assertExists()
        rule.onNodeWithText("来自 greasyfork.org · 1.8 MB").assertExists()
        rule.onNodeWithText("脚本会在上面的网站运行，请只安装信任来源的脚本。").assertExists()
    }

    @Test fun script_userJsWithoutHeader_reportsReason() {
        route("/bad.user.js") { serveBytes(it, "<html>404</html>".toByteArray()) }
        assertEquals(ScriptFetcher.Result.NotUserScript, ScriptFetcher.fetch("$base/bad.user.js", ScriptFetcher.Headers(), tmp("bad.js")))
        route("/gone.user.js") { it.sendResponseHeaders(404, -1) }
        val r = ScriptFetcher.fetch("$base/gone.user.js", ScriptFetcher.Headers(), tmp("gone.js"))
        assertTrue(r is ScriptFetcher.Result.Failed && r.reason.contains("HTTP 404"))
    }

    // ======================= 3. 大脚本流式存储 =======================

    /** ≈20MB 合成脚本：流式下载（元数据头先到）、写私有临时文件、安装进脚本目录、读回、注入代码按需从文件读。 */
    @Test fun script_largeScript20MB_streamDownloadParseStoreRead() {
        val head = header("超大脚本", "3.0.0")
        val line = "window.__ly_big = (window.__ly_big || 0) + 1; // padding padding padding padding\n"
        val target = 20L * 1024 * 1024
        val count = ((target - head.length) / line.length).toInt()
        val bytes = java.io.ByteArrayOutputStream(target.toInt() + 1024).apply {
            write(head.toByteArray()); val l = line.toByteArray(); repeat(count) { write(l) }
        }.toByteArray()
        route("/big.user.js") { serveBytes(it, bytes) }
        var metaAt = -1L
        var progressCalls = 0
        val started = System.nanoTime()
        val out = File(UserScriptStore(app).tmpDir(), "big.user.js")
        val r = ScriptFetcher.fetch("$base/big.user.js", ScriptFetcher.Headers(), out, object : ScriptFetcher.Listener {
            override fun onMeta(meta: UserScriptMeta, totalBytes: Long) { metaAt = out.length(); assertEquals(bytes.size.toLong(), totalBytes) }
            override fun onProgress(readBytes: Long, totalBytes: Long) { progressCalls++ }
        })
        val ms = (System.nanoTime() - started) / 1_000_000
        assertTrue(r is ScriptFetcher.Result.Done)
        r as ScriptFetcher.Result.Done
        assertEquals(bytes.size.toLong(), r.bytes)
        assertTrue("元数据头应在下载早期到达（$metaAt）", metaAt in 0..(512 * 1024))
        assertTrue(progressCalls > 100)
        val store = UserScriptStore(app)
        val installed = store.installFile(r.file, r.meta, emptySet(), "$base/big.user.js")
        assertEquals(bytes.size.toLong(), installed.sizeBytes)
        assertEquals("", installed.source) // 列表里没有正文
        assertTrue(store.sourceFile(installed.id).length() == bytes.size.toLong())
        // 索引里只有元数据（远小于正文）
        val index = app.getSharedPreferences("luoyue_scripts", 0).getString("scripts_index_v2", "")!!
        assertTrue(index.length < 4096)
        // 重启后列表只读元数据，正文按需读回且完整
        val reloaded = UserScriptStore(app).scripts.value.single()
        assertEquals("超大脚本", reloaded.meta.name)
        val src = store.readSource(reloaded)
        assertEquals(bytes.size, src.toByteArray().size)
        assertTrue(src.endsWith(line))
        val js = ScriptInjector.payload(reloaded, "tok", src)
        assertTrue(js.length > bytes.size)
        assertEquals(setOf("https://*.zhihu.com", "https://zhihu.com", "https://*.bilibili.com", "https://bilibili.com", "https://github.com", "https://a.test"),
            ScriptInjector.originRules(reloaded.meta))
        println("[0.3.2] 20MB 脚本：${bytes.size} 字节，下载+写盘 ${ms}ms，元数据头在第 $metaAt 字节时解析，进度回调 $progressCalls 次")
    }

    @Test fun script_limitAtLeast20MB_andOversizeRejected() {
        assertTrue(UserScriptStore.MAX_SCRIPT_BYTES >= 20L * 1024 * 1024)
        val r = ScriptFetcher.stream(java.io.ByteArrayInputStream(ByteArray(10)), 64L * 1024 * 1024, tmp("x.js"))
        assertTrue(r is ScriptFetcher.Result.Failed && r.reason.contains("超过"))
    }

    @Test fun script_cancelDuringDownloadDeletesTemp() {
        var cancel = false
        val out = tmp("c.user.js")
        val input = object : java.io.InputStream() {
            var n = 0
            val h = header("取消测试").toByteArray()
            override fun read(): Int = if (n < h.size) h[n++].toInt() else { n++; if (n > 300_000) cancel = true; 'a'.code }
        }
        val r = ScriptFetcher.stream(input, -1, out, cancelled = { cancel })
        assertEquals(ScriptFetcher.Result.Cancelled, r)
        assertFalse(out.exists())
    }

    /** 0.3.1 → 0.3.2 迁移：旧索引（id/启用/来源/时间/授权域名 + 正文文件，或更早的内联正文）→ 新的只含元数据的索引，授权保留。 */
    @Test fun script_migrationFrom031_preservesGrants() {
        val dir = File(app.filesDir, "userscripts").apply { mkdirs() }
        File(dir, "id-a.user.js").writeText(header("旧脚本A", "1.2", "// @grant GM_xmlhttpRequest\n// @connect api.a.test\n") + "console.log('A');")
        val legacy = org.json.JSONArray().apply {
            put(org.json.JSONObject().put("id", "id-a").put("enabled", false).put("url", "https://a.test/a.user.js").put("at", 123L)
                .put("hosts", org.json.JSONArray(listOf("api.a.test"))))
            put(org.json.JSONObject().put("id", "id-b").put("enabled", true).put("url", "").put("at", 456L)
                .put("hosts", org.json.JSONArray()).put("source", header("旧脚本B", "0.9") + "console.log('B');")) // 更早版本的内联正文
            put(org.json.JSONObject().put("id", "id-missing").put("enabled", true)) // 文件丢失：跳过
        }
        app.getSharedPreferences("luoyue_scripts", 0).edit().putString("scripts_index", legacy.toString()).commit()
        val store = UserScriptStore(app)
        val list = store.scripts.value
        assertEquals(listOf("旧脚本A", "旧脚本B"), list.map { it.meta.name })
        val a = list[0]
        assertEquals("id-a", a.id)
        assertFalse(a.enabled)
        assertEquals(setOf("api.a.test"), a.grantedHosts)
        assertEquals("https://a.test/a.user.js", a.sourceUrl)
        assertEquals(123L, a.installedAt)
        assertEquals(listOf("api.a.test"), a.meta.connects)
        assertTrue(store.readSource(list[1]).contains("console.log('B')"))
        assertTrue(File(dir, "id-b.user.js").exists())
        assertNotNull(app.getSharedPreferences("luoyue_scripts", 0).getString("scripts_index_v2", null))
        // 再开一次直接读新索引，结果一致
        assertEquals(list, UserScriptStore(app).scripts.value)
    }

    @Test fun script_headerReaderStopsAtEndMarker() {
        val f = tmp("h.user.js")
        f.writeText(header("只读头") + "x".repeat(5_000_000))
        assertEquals("只读头", UserScriptHeader.read(f)?.name)
        val g = tmp("n.js"); g.writeText("var a=1;\n".repeat(20_000))
        assertNull(UserScriptHeader.read(g))
    }

    // ======================= 4. 应用内下载器 =======================

    private fun runDownload(path: String, headers: DownloadHeaders = DownloadHeaders(), out: File = tmp(path.substringAfterLast('/')),
                            progress: (Long, Long) -> Unit = { _, _ -> }): Pair<DownloadOutcome, File> {
        val outcome = DownloadEngine.run("$base$path", headers, { FileDownloadTarget(out) }, progress)
        return outcome to out
    }

    @Test fun download_bigFile_streamsToDisk() {
        val size = 24 * 1024 * 1024
        val chunk = ByteArray(64 * 1024) { (it % 251).toByte() }
        route("/files/big.bin") { ex ->
            ex.sendResponseHeaders(200, size.toLong())
            ex.responseBody.use { out -> var left = size; while (left > 0) { val n = minOf(chunk.size, left); out.write(chunk, 0, n); left -= n } }
        }
        var lastTotal = 0L
        var calls = 0
        val (outcome, file) = runDownload("/files/big.bin") { _, total -> lastTotal = total; calls++ }
        assertTrue(outcome.toString(), outcome is DownloadOutcome.Success)
        assertEquals(size.toLong(), (outcome as DownloadOutcome.Success).bytes)
        assertEquals(size.toLong(), file.length())
        assertEquals(size.toLong(), lastTotal)
        assertTrue(calls > 100)
        assertFalse(File(file.parentFile, file.name + ".part").exists())
    }

    @Test fun download_noContentLength_unknownSize() {
        val body = ByteArray(300_000) { 7 }
        route("/files/stream") { serveBytes(it, body, contentLength = false) }
        var seenTotal = 0L
        val (outcome, file) = runDownload("/files/stream") { _, total -> seenTotal = total }
        assertTrue(outcome is DownloadOutcome.Success)
        assertEquals(-1L, seenTotal) // 没有 Content-Length
        assertEquals(body.size.toLong(), file.length())
        val item = DownloadItem("1", "u", "stream.bin", null, totalBytes = null, downloadedBytes = 1024, status = DownloadStatus.RUNNING, createdAtEpochMs = 0)
        assertTrue(DownloadPresentation.detail(item).contains("大小未知"))
        assertEquals("大小未知", DownloadPromptUi.from(DownloadPromptKind.STARTED, item).sizeText)
    }

    @Test fun download_cookie_uaReferer_sentIncludingRedirect() {
        route("/dl/start") { ex -> ex.responseHeaders.add("Location", "/dl/final.zip"); ex.sendResponseHeaders(302, -1) }
        route("/dl/final.zip") { ex ->
            if (ex.requestHeaders.getFirst("Cookie")?.contains("sid=abc") == true) serveBytes(ex, "PK-data".toByteArray())
            else ex.sendResponseHeaders(403, -1)
        }
        val headers = DownloadHeaders(userAgent = "Mozilla/5.0 (X11; Linux x86_64) Luoyue-Desktop", cookie = "sid=abc; theme=dark", referer = "https://site.test/page")
        assertEquals(setOf("User-Agent", "Cookie", "Referer"), headers.toMap().keys)
        val outcome = DownloadEngine.run("$base/dl/start", headers, { FileDownloadTarget(tmp("final.zip")) }, cookieFor = { "sid=abc; theme=dark" })
        assertTrue(outcome.toString(), outcome is DownloadOutcome.Success)
        val h = seenHeaders["/dl/final.zip"]!!
        assertEquals("sid=abc; theme=dark", h["cookie"])
        assertEquals("Mozilla/5.0 (X11; Linux x86_64) Luoyue-Desktop", h["user-agent"])
        assertEquals("https://site.test/page", h["referer"])
        // 没带 Cookie → 403，失败原因写出状态码
        val noCookie = DownloadEngine.run("$base/dl/final.zip", DownloadHeaders(), { FileDownloadTarget(tmp("nc.zip")) })
        assertTrue(noCookie is DownloadOutcome.Failed)
        noCookie as DownloadOutcome.Failed
        assertEquals(403, noCookie.httpStatus)
        assertTrue(noCookie.reason.startsWith("服务器返回 403"))
    }

    /** 普通 .js（非用户脚本）点开后按普通网页 / 文件处理：下载器照常下载，不当脚本。 */
    @Test fun plainJs_nonScriptDownloadsNormally() {
        val js = "function hello(){return 42}\n".repeat(1000).toByteArray()
        route("/static/app.js") { serveBytes(it, js, type = "application/javascript") }
        assertEquals(ScriptLinkKind.PLAIN_JS, ScriptLinks.classify("$base/static/app.js"))
        assertEquals(ScriptFetcher.Result.NotUserScript, ScriptFetcher.fetch("$base/static/app.js", ScriptFetcher.Headers(), tmp("s.js")))
        val (outcome, file) = runDownload("/static/app.js")
        assertTrue(outcome is DownloadOutcome.Success)
        assertEquals(js.size.toLong(), file.length())
    }

    @Test fun download_failureRecordsExceptionWhenNoServer() {
        val outcome = DownloadEngine.run("http://127.0.0.1:1/x.bin", DownloadHeaders(), { FileDownloadTarget(tmp("x.bin")) })
        assertTrue(outcome is DownloadOutcome.Failed)
        assertTrue((outcome as DownloadOutcome.Failed).reason.contains("Exception") || outcome.reason.contains("无法连接"))
        assertNull(outcome.httpStatus)
    }

    @Test fun download_filenameAndSizeFormatting() {
        val name = DownloadNames.resolve(DownloadRequest("https://x.test/d?id=1", contentDisposition = "attachment; filename*=UTF-8''%E8%90%BD%E6%9C%88.zip"))
        assertEquals("落月.zip", name)
        assertEquals("12.4 MB", DownloadPresentation.formatBytes(13_002_342))
        assertEquals("大小未知", DownloadPresentation.sizeOrUnknown(null))
        assertEquals("大小未知", DownloadPresentation.sizeOrUnknown(-1))
        val item = DownloadItem("1", "u", "落月浏览器-v0.3.2-源码.zip", null, totalBytes = 13_002_342, createdAtEpochMs = 0)
        val started = DownloadPromptUi.from(DownloadPromptKind.STARTED, item)
        assertEquals("开始下载 · ", started.titlePrefix)
        assertEquals("12.4 MB · 点击查看下载", started.subtitle)
        assertEquals("查看下载", started.action)
        assertEquals(4_000L, started.durationMs)
        val done = DownloadPromptUi.from(DownloadPromptKind.COMPLETED, item.copy(downloadedBytes = 13_002_342, status = DownloadStatus.COMPLETED))
        assertEquals("12.4 MB · 已保存到 下载", done.subtitle)
        assertEquals("打开", done.action)
        val failed = DownloadPromptUi.from(DownloadPromptKind.FAILED, item.copy(status = DownloadStatus.FAILED, httpStatus = 403, failureReason = "服务器返回 403 · 服务器拒绝访问"))
        assertEquals("服务器返回 403 · 点击查看详情", failed.subtitle)
        assertEquals("重试", failed.action)
        assertTrue(DownloadBridge.systemFailureReason(404).contains("404"))
    }

    @Test fun download_duplicateNumbering() {
        assertEquals("a (1).zip", DownloadNames.uniquify("a.zip", setOf("a.zip")))
        assertEquals("a (2).zip", DownloadNames.uniquify("a.zip", setOf("a.zip", "a (1).zip")))
        val dir = File(app.cacheDir, "dup").apply { deleteRecursively(); mkdirs() }
        File(dir, "report.pdf").writeText("1"); File(dir, "report (1).pdf").writeText("2")
        assertEquals("report (2).pdf", FileDownloadTarget.uniqueIn(dir, "report.pdf").name)
    }

    @Test fun download_middleEllipsisKeepsExtension() {
        val n = "落月浏览器-v0.3.2-源码-very-long-name.zip"
        val e = DownloadNames.middleEllipsize(n, 20)
        assertEquals(20, e.length)
        assertTrue(e.endsWith(".zip"))
        assertTrue(e.startsWith("落月浏览器"))
        assertTrue(e.contains("…"))
        assertEquals("short.pdf", DownloadNames.middleEllipsize("short.pdf", 20))
        assertTrue(DownloadNames.middleEllipsize("abcdefghijklmnopqrstuvwxyz.tar.gz", 12).endsWith(".gz"))
        assertEquals("…", DownloadNames.middleEllipsize("abcdef", 1).take(1))
    }

    @Test fun download_promptClickNavigatesToDownloads() {
        var opened = 0
        var action = 0
        val item = DownloadItem("1", "u", "落月浏览器-v0.3.2-源码-非常非常非常长的文件名称版本.zip", null, totalBytes = 13_002_342, createdAtEpochMs = 0)
        rule.setContent {
            LuoyueTheme {
                Box(Modifier.width(393.dp)) {
                    DownloadPromptBar(DownloadPromptUi.from(DownloadEvent.Started(item)), onClick = { opened++ }, onAction = { action++ }, modifier = Modifier.fillMaxWidth())
                }
            }
        }
        rule.onNodeWithText("12.4 MB · 点击查看下载").performClick() // 点提示条任意处
        assertEquals(1, opened)
        rule.onNodeWithText("查看下载").performClick()
        assertEquals(1, action)
        // 标题在按钮前截断：中间省略、保留扩展名
        rule.onNodeWithText("…", substring = true).assertExists()
        rule.onNodeWithText(".zip", substring = true).assertExists()
    }

    // ======================= 0.3.2 复核：下载列表 / 深色玻璃搜索框 / http 来源提示 =======================

    @Test fun downloadList_iconTileColors() {
        val c = com.seleneling.browser.ui.pages.DownloadListColors
        assertEquals(Color(0xFFEAF2FF), c.tile(dark = false, failed = false))
        assertEquals(Color(0xFFFDECEC), c.tile(dark = false, failed = true))
        assertEquals(Color(0xFF1E2C42), c.tile(dark = true, failed = false))
        assertEquals(Color(0xFF3A1F24), c.tile(dark = true, failed = true))
        // 图标：主题蓝 / 红（不再是灰色 #F1F3F7 底 + 灰图标）
        val lightAccent = com.seleneling.browser.ui.theme.LightPalette.accent
        val darkAccent = com.seleneling.browser.ui.theme.DarkPalette.accent
        assertEquals(Color(0xFF245BC6), c.icon(lightAccent, failed = false))
        assertEquals(Color(0xFF4A7FE8), c.icon(darkAccent, failed = false))
        assertEquals(Color(0xFFD93025), c.icon(lightAccent, failed = true))
        assertEquals(Color(0xFFD93025), c.icon(darkAccent, failed = true))
        listOf(false, true).forEach { d -> listOf(false, true).forEach { f -> assertTrue(c.tile(d, f) != Color(0xFFF1F3F7)) } }
    }

    /** 0.4.1（Issue #18）：行内「取消」改为官方图标按钮，不再显示文字；图标着色仍为主题蓝 #245BC6。 */
    @Test fun downloadList_cancelIsBlue() {
        // 系统下载（systemDownloadId != null）没有暂停入口，行内动作仍是取消图标按钮。
        val running = DownloadItem("r", "https://x.test/a", "a.apk", null, totalBytes = 100, downloadedBytes = 40, status = DownloadStatus.RUNNING, systemDownloadId = 1L, createdAtEpochMs = 0)
        rule.setContent { LuoyueTheme { com.seleneling.browser.ui.pages.DownloadsPage(listOf(running), {}, autoRefresh = false) } }
        rule.onNodeWithText("取消").assertDoesNotExist()
        val img = rule.onRoot().captureToImage().toPixelMap()
        val b = rule.onNodeWithContentDescription("取消下载").fetchSemanticsNode().boundsInRoot
        var found = false
        for (x in b.left.toInt() until b.right.toInt()) for (y in b.top.toInt() until b.bottom.toInt()) {
            val p = img[x, y]
            if (kotlin.math.abs(p.red - 0x24 / 255f) < 0.06f && kotlin.math.abs(p.green - 0x5B / 255f) < 0.06f && kotlin.math.abs(p.blue - 0xC6 / 255f) < 0.06f) found = true
        }
        assertTrue("「取消下载」图标应为主题蓝 #245BC6", found)
    }

    @Test fun searchField_darkGlassColors() {
        val c = com.seleneling.browser.ui.chrome.SearchFieldColors
        assertEquals(0xCC1C1F28.toInt(), c.fill(dark = true, glass = true)!!.toArgb())
        assertEquals(0.80f, c.fill(dark = true, glass = true)!!.alpha, 0.005f)
        assertEquals(Color.White.copy(alpha = 0.72f).toArgb(), c.hint(dark = true, glass = true)!!.toArgb())
        // 其它主题不动
        assertNull(c.fill(dark = false, glass = true)); assertNull(c.hint(dark = false, glass = true))
        assertNull(c.fill(dark = true, glass = false)); assertNull(c.hint(dark = true, glass = false))
        assertNull(c.fill(dark = false, glass = false)); assertNull(c.hint(dark = false, glass = false))
    }

    private val warnMeta get() = UserScriptParser.parse(header("网页净化助手", "2.5.1"))

    @Test fun script_httpSourceShowsWarning() {
        val ui = ScriptInstallUi("http://scripts.example.org/clean.user.js", warnMeta, 2048, 2048, ready = true)
        assertTrue(ui.insecureSource)
        rule.setContent { LuoyueTheme { ScriptInstallPanelContent(ui, {}, {}) } }
        rule.onNodeWithText("非加密链接，脚本内容可能被篡改").assertExists()
        rule.onNodeWithText("解析并安装").assertExists() // 照样可以安装
    }

    @Test fun script_httpUpdateAlsoShowsWarning() {
        val ui = ScriptInstallUi("HTTP://scripts.example.org/clean.user.js", warnMeta, 2048, 2048, ready = true, existingVersion = "2.4.0", isUpdate = true)
        rule.setContent { LuoyueTheme { ScriptInstallPanelContent(ui, {}, {}) } }
        rule.onNodeWithText("非加密链接，脚本内容可能被篡改").assertExists()
        rule.onNodeWithText("更新").assertExists()
    }

    @Test fun script_httpsSourceHasNoWarning() {
        val ui = ScriptInstallUi("https://greasyfork.org/clean.user.js", warnMeta, 2048, 2048, ready = true)
        assertFalse(ui.insecureSource)
        rule.setContent { LuoyueTheme { ScriptInstallPanelContent(ui, {}, {}) } }
        rule.onNodeWithText("非加密链接，脚本内容可能被篡改").assertDoesNotExist()
    }

    @Test fun script_httpWarningColorsNotGrey() {
        val c = com.seleneling.browser.ui.scripts.InsecureSourceColors
        assertEquals(Color(0xFFFFF1E6), c.background(com.seleneling.browser.ui.components.LyCardStyle.LIGHT))
        assertEquals(Color(0xFF3A2618), c.background(com.seleneling.browser.ui.components.LyCardStyle.DARK))
        assertEquals(Color(0xE6FFF1E6), c.background(com.seleneling.browser.ui.components.LyCardStyle.GLASS_LIGHT))
        assertEquals(Color(0xFFC2410C), c.content(com.seleneling.browser.ui.components.LyCardStyle.LIGHT))
        assertEquals(Color(0xFFFFB27A), c.content(com.seleneling.browser.ui.components.LyCardStyle.DARK))
        com.seleneling.browser.ui.components.LyCardStyle.entries.forEach { st ->
            val bg = c.background(st)
            assertTrue("$st 底色不能是灰色", bg.red > bg.blue + 0.03f) // 暖色底，非中性灰
        }
    }

    // ======================= 0.3.2 DSH：脚本下载跳转不带原站 Cookie =======================

    private val port get() = server.address.port
    /** 模拟 WebView CookieManager：只有 127.0.0.1 有登录 Cookie，localhost（另一个 host）没有。 */
    private val jar = mapOf("127.0.0.1" to "sid=A-secret")
    private val cookieFor: (String) -> String? = { u -> jar[java.net.URL(u).host] }
    private fun redirect(ex: HttpExchange, to: String, code: Int = 302) {
        ex.responseHeaders.add("Location", to); ex.sendResponseHeaders(code, -1)
    }
    private fun fetchWithJar(url: String, referer: String? = "$base/page/list?q=1#top", useJar: Boolean = true, out: File = tmp("redir.user.js")) =
        ScriptFetcher.fetch(url, ScriptFetcher.Headers("Luoyue-UA/1.0", cookieFor(url), referer), out, cookieFor = if (useJar) cookieFor else null)

    @Test fun scriptFetch_crossHostRedirect_doesNotSendOriginCookie() {
        route("/xa/start.user.js") { redirect(it, "http://localhost:$port/xb/target.user.js") }
        route("/xb/target.user.js") { serveBytes(it, header("跨域").toByteArray()) }
        val r = fetchWithJar("$base/xa/start.user.js")
        assertTrue(r.toString(), r is ScriptFetcher.Result.Done)
        assertEquals("sid=A-secret", seenHeaders["/xa/start.user.js"]!!["cookie"]) // A 自己照常带
        val b = seenHeaders["/xb/target.user.js"]!!
        assertTrue("B 的 Host 应是 localhost：${b["host"]}", b["host"]!!.startsWith("localhost"))
        assertNull("B（localhost）不能收到 A（127.0.0.1）的 Cookie", b["cookie"])
        assertEquals("Luoyue-UA/1.0", b["user-agent"])
        // 跨源 Referer 只给源，不暴露路径和查询
        assertEquals("http://127.0.0.1:$port/", b["referer"])
    }

    @Test fun scriptFetch_crossHostRedirect_withoutCookieLookup_sendsNoCookie() {
        route("/xc/start.user.js") { redirect(it, "http://localhost:$port/xd/target.user.js", 301) }
        route("/xd/target.user.js") { serveBytes(it, header("跨域2").toByteArray()) }
        val r = fetchWithJar("$base/xc/start.user.js", useJar = false)
        assertTrue(r is ScriptFetcher.Result.Done)
        assertNull(seenHeaders["/xd/target.user.js"]!!["cookie"])
    }

    @Test fun scriptFetch_sameHostRedirect_keepsCookie() {
        route("/sa/start.user.js") { redirect(it, "/sb/target.user.js") }
        route("/sb/target.user.js") { serveBytes(it, header("同域").toByteArray()) }
        val r = fetchWithJar("$base/sa/start.user.js")
        assertTrue(r is ScriptFetcher.Result.Done)
        val b = seenHeaders["/sb/target.user.js"]!!
        assertEquals("同域跳转仍按当前网址带 Cookie", "sid=A-secret", b["cookie"])
        assertEquals("同源 Referer 带完整地址（去掉 #片段）", "$base/page/list?q=1", b["referer"])
    }

    @Test fun scriptFetch_crossHostThenBack_cookieRefetchedPerHop() {
        route("/ba/1.user.js") { redirect(it, "http://localhost:$port/bb/2.user.js") }
        route("/bb/2.user.js") { redirect(it, "http://127.0.0.1:$port/bc/3.user.js", 307) }
        route("/bc/3.user.js") { serveBytes(it, header("往返").toByteArray()) }
        val r = fetchWithJar("$base/ba/1.user.js")
        assertTrue(r is ScriptFetcher.Result.Done)
        assertNull(seenHeaders["/bb/2.user.js"]!!["cookie"])
        assertEquals("sid=A-secret", seenHeaders["/bc/3.user.js"]!!["cookie"])
    }

    @Test fun scriptFetch_plainJsSniff_crossHostRedirect_noCookie() {
        // ScriptLinks 的普通 .js 只是分类，读文件头走的是同一个 ScriptFetcher.fetch：同样不能泄露
        assertEquals(ScriptLinkKind.PLAIN_JS, ScriptLinks.classify("$base/pa/lib.js"))
        route("/pa/lib.js") { redirect(it, "http://localhost:$port/pb/lib.js") }
        route("/pb/lib.js") { serveBytes(it, ByteArray(70 * 1024) { 'a'.code.toByte() }) }
        val r = fetchWithJar("$base/pa/lib.js", out = tmp("lib.js"))
        assertEquals(ScriptFetcher.Result.NotUserScript, r)
        assertNull(seenHeaders["/pb/lib.js"]!!["cookie"])
    }

    @Test fun scriptFetch_manualRedirects_limitedToFive() {
        for (i in 0 until 6) route("/hop$i/") { redirect(it, "/hop${i + 1}/") }
        route("/hop6/") { serveBytes(it, header("跳").toByteArray()) }
        val fail = fetchWithJar("$base/hop0/")
        assertTrue(fail.toString(), fail is ScriptFetcher.Result.Failed && "跳转次数过多" in fail.reason)
        assertEquals(5, ScriptFetcher.MAX_REDIRECTS)
        assertTrue(fetchWithJar("$base/hop1/") is ScriptFetcher.Result.Done) // 正好 5 跳可以
    }

    @Test fun scriptFetch_refererPolicy() {
        val f = ScriptFetcher::refererFor
        assertEquals("https://a.test/p?x=1", f("https://a.test/p?x=1#h", "https://a.test/s.user.js"))
        assertEquals("https://a.test/", f("https://a.test/p?x=1", "https://cdn.test/s.user.js"))
        assertEquals("https://a.test:8443/", f("https://a.test:8443/p", "https://a.test/s.user.js"))
        assertNull("https → http 降级不带", f("https://a.test/p", "http://a.test/s.user.js"))
        assertEquals("http://a.test/", f("http://a.test/p", "https://a.test/s.user.js"))
        assertNull(f("about:blank", "https://a.test/s.user.js"))
        assertNull(f(null, "https://a.test/s.user.js"))
    }
}
