package com.seleneling.browser.script

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * 0.3.2：流式下载用户脚本到应用私有目录的临时文件。
 * - 边下边找元数据头：`==/UserScript==` 一到就回调 [Listener.onMeta]，面板马上能填内容；
 * - 普通 .js 只看开头 64KB，没有 `// ==UserScript==` 就返回 [Result.NotUserScript]（照常打开，不提示）；
 * - 正文直接写文件，不在内存里拼大字符串；可随时取消；失败给出具体原因。
 */
object ScriptFetcher {
    const val MAX_REDIRECTS = 5

    interface Listener {
        fun onMeta(meta: UserScriptMeta, totalBytes: Long) {}
        fun onProgress(readBytes: Long, totalBytes: Long) {}
    }

    sealed class Result {
        data class Done(val file: File, val meta: UserScriptMeta, val bytes: Long) : Result()
        object NotUserScript : Result()
        object Cancelled : Result()
        data class Failed(val reason: String) : Result()
    }

    data class Headers(val userAgent: String? = null, val cookie: String? = null, val referer: String? = null)

    /** 把 [input] 写到 [out]；[totalBytes] 未知传 -1。 */
    fun stream(
        input: InputStream,
        totalBytes: Long,
        out: File,
        listener: Listener = object : Listener {},
        cancelled: () -> Boolean = { false },
        maxBytes: Long = UserScriptStore.MAX_SCRIPT_BYTES,
    ): Result {
        if (totalBytes > maxBytes) return Result.Failed("脚本超过 ${maxBytes / (1024 * 1024)}MB（${totalBytes / (1024 * 1024)}MB）")
        out.parentFile?.mkdirs()
        val head = java.io.ByteArrayOutputStream()
        var meta: UserScriptMeta? = null
        var startSeen = false
        var read = 0L
        var lastProgress = 0L
        val buf = ByteArray(64 * 1024)
        try {
            out.outputStream().buffered(256 * 1024).use { sink ->
                while (true) {
                    if (cancelled()) { sink.close(); out.delete(); return Result.Cancelled }
                    val n = input.read(buf)
                    if (n < 0) break
                    sink.write(buf, 0, n)
                    read += n
                    if (read > maxBytes) { sink.close(); out.delete(); return Result.Failed("脚本超过 ${maxBytes / (1024 * 1024)}MB") }
                    if (meta == null) {
                        if (head.size() < UserScriptHeader.MAX_HEADER_BYTES) head.write(buf, 0, n)
                        val text = String(head.toByteArray(), Charsets.UTF_8)
                        if (!startSeen) startSeen = UserScriptHeader.hasStart(text)
                        if (!startSeen && head.size() >= UserScriptHeader.SNIFF_BYTES) {
                            sink.close(); out.delete(); return Result.NotUserScript
                        }
                        if (startSeen && UserScriptHeader.hasEnd(text)) {
                            meta = UserScriptParser.parse(text).also { listener.onMeta(it, totalBytes) }
                            head.reset()
                        } else if (head.size() >= UserScriptHeader.MAX_HEADER_BYTES) {
                            sink.close(); out.delete(); return Result.Failed("元数据头不完整（缺少 // ==/UserScript==）")
                        }
                    }
                    if (read - lastProgress >= 64 * 1024) { lastProgress = read; listener.onProgress(read, totalBytes) }
                }
            }
        } catch (e: IOException) {
            out.delete()
            return Result.Failed(describe(e))
        }
        listener.onProgress(read, totalBytes)
        val m = meta
        if (m == null) {
            out.delete()
            return if (!startSeen) Result.NotUserScript else Result.Failed("元数据头不完整（缺少 // ==/UserScript==）")
        }
        return Result.Done(out, m, read)
    }

    /**
     * 下载 [url]（http/https）。跳转一律手动逐跳处理（instanceFollowRedirects = false），最多 [MAX_REDIRECTS] 跳。
     *
     * 安全（0.3.2 DSH）：
     * - Cookie：第一跳用 [headers].cookie（调用方按最初网址从 CookieManager 取的）；之后每一跳都用 [cookieFor]
     *   按「当前这一跳的网址」重新取，取不到 / 没传 [cookieFor] 就不带 —— 绝不把原站 Cookie 带到别的域名。
     * - Referer：按 [refererFor]（strict-origin-when-cross-origin）逐跳计算，跨源只给源、https→http 不给。
     * - UA：每一跳照常带（UA 不含个人凭据，跨域发送与浏览器行为一致）。
     */
    fun fetch(
        url: String,
        headers: Headers,
        out: File,
        listener: Listener = object : Listener {},
        cancelled: () -> Boolean = { false },
        cookieFor: ((String) -> String?)? = null,
    ): Result {
        var current = url
        var hops = 0
        try {
            while (true) {
                if (cancelled()) return Result.Cancelled
                val conn = URL(current).openConnection() as HttpURLConnection
                conn.instanceFollowRedirects = false
                conn.connectTimeout = 15_000
                conn.readTimeout = 30_000
                headers.userAgent?.takeIf { it.isNotBlank() }?.let { conn.setRequestProperty("User-Agent", it) }
                val cookie = if (hops == 0) headers.cookie else cookieFor?.let { f -> runCatching { f(current) }.getOrNull() }
                cookie?.takeIf { it.isNotBlank() }?.let { conn.setRequestProperty("Cookie", it) }
                refererFor(headers.referer, current)?.let { conn.setRequestProperty("Referer", it) }
                try {
                    val code = conn.responseCode
                    val location = conn.getHeaderField("Location")
                    if (code in 300..399 && location != null) {
                        if (++hops > MAX_REDIRECTS) return Result.Failed("跳转次数过多（超过 $MAX_REDIRECTS 次）")
                        current = URL(URL(current), location).toString()
                        if (!current.startsWith("http://", true) && !current.startsWith("https://", true)) {
                            return Result.Failed("跳转到了不支持的地址")
                        }
                        continue
                    }
                    if (code !in 200..299) return Result.Failed("下载失败（HTTP $code${conn.responseMessage?.let { " $it" } ?: ""}）")
                    val total = conn.getHeaderField("Content-Length")?.toLongOrNull() ?: -1L
                    return conn.inputStream.use { stream(it, total, out, listener, cancelled) }
                } finally {
                    conn.disconnect()
                }
            }
        } catch (e: IOException) {
            return Result.Failed(describe(e))
        } catch (e: IllegalArgumentException) {
            return Result.Failed("网址无效：${e.message ?: current}")
        }
    }

    /**
     * Referer 策略（strict-origin-when-cross-origin，比下载器「每跳都带完整 Referer」更严）：
     * - 来源页不是 http/https → 不带；
     * - 来源页 https、目标 http（降级）→ 不带；
     * - 同源（协议 + 主机 + 端口相同）→ 带完整来源页网址（去掉 #片段）；
     * - 跨源 → 只带源（scheme://host[:port]/）。
     */
    fun refererFor(referer: String?, target: String): String? {
        if (referer.isNullOrBlank()) return null
        val r = runCatching { URL(referer) }.getOrNull() ?: return null
        val t = runCatching { URL(target) }.getOrNull() ?: return null
        val rs = r.protocol.lowercase(); val ts = t.protocol.lowercase()
        if (rs != "http" && rs != "https") return null
        if (rs == "https" && ts == "http") return null
        fun port(u: URL) = if (u.port != -1) u.port else u.defaultPort
        val sameOrigin = rs == ts && r.host.equals(t.host, ignoreCase = true) && port(r) == port(t)
        return if (sameOrigin) referer.substringBefore('#')
        else "$rs://${r.host.lowercase()}${if (r.port != -1 && r.port != r.defaultPort) ":${r.port}" else ""}/"
    }

    fun describe(e: Throwable): String = when (e) {
        is java.net.UnknownHostException -> "找不到服务器（${e.message ?: "DNS 失败"}）"
        is java.net.SocketTimeoutException -> "连接超时"
        is java.net.ConnectException -> "无法连接服务器（${e.message ?: "拒绝连接"}）"
        is javax.net.ssl.SSLException -> "安全连接失败（${e.message ?: "SSL"}）"
        else -> "${e.javaClass.simpleName}：${e.message ?: "读写失败"}"
    }
}
