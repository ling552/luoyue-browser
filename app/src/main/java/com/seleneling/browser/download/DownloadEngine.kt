package com.seleneling.browser.download

import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL

/** 下载请求头：Cookie（WebView CookieManager）、当前 UA（含桌面版 UA）、Referer（当前页）。 */
data class DownloadHeaders(val userAgent: String? = null, val cookie: String? = null, val referer: String? = null) {
    /** 实际发出的请求头（单测核对用）。 */
    fun toMap(): Map<String, String> = buildMap {
        userAgent?.takeIf { it.isNotBlank() }?.let { put("User-Agent", it) }
        cookie?.takeIf { it.isNotBlank() }?.let { put("Cookie", it) }
        referer?.takeIf { it.isNotBlank() && (it.startsWith("http://", true) || it.startsWith("https://", true)) }?.let { put("Referer", it) }
    }
}

/** 下载落盘的目标（MediaStore / 公共目录 / 测试用的普通文件）。 */
interface DownloadTarget {
    val output: OutputStream
    /** 打开文件用的地址（content:// 或 file://）。 */
    val uri: String
    /** 最终文件名（MediaStore 可能自动改名）。 */
    fun commit(): String
    fun abort()
}

/** 响应信息：总大小（未知 = -1）、类型、服务器给的 Content-Disposition。 */
data class DownloadResponse(val totalBytes: Long, val contentType: String?, val contentDisposition: String?, val finalUrl: String, val resumed: Boolean = false, val startOffset: Long = 0L)

sealed class DownloadOutcome {
    data class Success(val bytes: Long, val uri: String, val fileName: String) : DownloadOutcome()
    data class Failed(val reason: String, val httpStatus: Int? = null) : DownloadOutcome()
    object Cancelled : DownloadOutcome()
}

/**
 * 0.3.2 应用内下载器的核心（纯 JVM，HttpURLConnection，不加新依赖）。
 * - 手动跟随最多 5 次跳转（跨 http/https 也跟），每一跳按当前网址取 Cookie（跨主机不沿用原 Cookie），带 UA / Referer；
 * - 没有 Content-Length 也能下（总大小 = -1，界面显示「大小未知」）；
 * - 边读边写到 [DownloadTarget]，不进内存；可取消；
 * - 失败记录 HTTP 状态码或具体异常。
 */
object DownloadEngine {
    const val MAX_REDIRECTS = 5
    private const val BUFFER = 64 * 1024

    fun run(
        url: String,
        headers: DownloadHeaders,
        openTarget: (DownloadResponse) -> DownloadTarget,
        onProgress: (read: Long, total: Long) -> Unit = { _, _ -> },
        cancelled: () -> Boolean = { false },
        cookieFor: ((String) -> String?)? = null,
        resumeFrom: Long = 0L,
    ): DownloadOutcome {
        var current = url
        var hops = 0
        try {
            while (true) {
                if (cancelled()) return DownloadOutcome.Cancelled
                val conn = URL(current).openConnection() as HttpURLConnection
                conn.instanceFollowRedirects = false
                conn.connectTimeout = 20_000
                conn.readTimeout = 30_000
                val hop = hopHeaders(headers, url, current, hops, cookieFor)
                hop.toMap().forEach { (k, v) -> conn.setRequestProperty(k, v) }
                if (resumeFrom > 0L && hops == 0) conn.setRequestProperty("Range", "bytes=$resumeFrom-")
                try {
                    val code = conn.responseCode
                    val location = conn.getHeaderField("Location")
                    if (code in 300..399 && location != null) {
                        if (++hops > MAX_REDIRECTS) return DownloadOutcome.Failed("跳转次数过多（超过 $MAX_REDIRECTS 次）")
                        current = URL(URL(current), location).toString()
                        if (!current.startsWith("http://", true) && !current.startsWith("https://", true)) {
                            return DownloadOutcome.Failed("跳转到了不支持的地址：${current.substringBefore(':')}")
                        }
                        continue
                    }
                    if (code !in 200..299) return DownloadOutcome.Failed(httpReason(code, conn.responseMessage), code)
                    val resumed = resumeFrom > 0L && code == 206
                    val rangeTotal = parseContentRangeTotal(conn.getHeaderField("Content-Range"))
                    val length = conn.getHeaderField("Content-Length")?.toLongOrNull()?.takeIf { it >= 0 } ?: -1L
                    val total = when {
                        resumed && rangeTotal != null -> rangeTotal
                        resumed -> if (length >= 0) length + resumeFrom else -1L
                        else -> length
                    }
                    val start = if (resumed) resumeFrom else 0L
                    val response = DownloadResponse(total, conn.contentType, conn.getHeaderField("Content-Disposition"), current, resumed, start)
                    val target = openTarget(response)
                    var read = start
                    try {
                        conn.inputStream.use { input ->
                            target.output.use { out ->
                                val buf = ByteArray(BUFFER)
                                while (true) {
                                    if (cancelled()) { target.abort(); return DownloadOutcome.Cancelled }
                                    val n = input.read(buf)
                                    if (n < 0) break
                                    out.write(buf, 0, n)
                                    read += n
                                    onProgress(read, total)
                                }
                            }
                        }
                        if (total >= 0 && read < total) {
                            target.abort()
                            return DownloadOutcome.Failed("连接中断：只收到 ${DownloadPresentation.formatBytes(read)} / ${DownloadPresentation.formatBytes(total)}")
                        }
                        val name = target.commit()
                        return DownloadOutcome.Success(read, target.uri, name)
                    } catch (e: IOException) {
                        target.abort()
                        throw e
                    }
                } finally {
                    conn.disconnect()
                }
            }
        } catch (e: IOException) {
            return DownloadOutcome.Failed(describe(e))
        } catch (e: SecurityException) {
            return DownloadOutcome.Failed("没有写入权限：${e.message ?: "存储被拒绝"}")
        } catch (e: IllegalArgumentException) {
            return DownloadOutcome.Failed("网址无效：${e.message ?: current}")
        }
    }

    /** Content-Range: bytes 0-99/100 → 100；无法解析则 null。 */
    fun parseContentRangeTotal(header: String?): Long? {
        val h = header?.trim() ?: return null
        val slash = h.lastIndexOf('/')
        if (slash < 0) return null
        return h.substring(slash + 1).toLongOrNull()?.takeIf { it >= 0 }
    }

    /**
     * 0.3.3：每一跳的请求头。第一跳用 [headers]；之后：
     * - 有 [cookieFor] → 按当前这一跳的网址重新取 Cookie（取不到就不带）；
     * - 没有 [cookieFor] → 只有和最初网址同一主机才沿用原 Cookie，跨主机一律不带。
     */
    fun hopHeaders(headers: DownloadHeaders, original: String, current: String, hops: Int, cookieFor: ((String) -> String?)?): DownloadHeaders {
        if (hops == 0) return headers
        if (cookieFor != null) return headers.copy(cookie = runCatching { cookieFor(current) }.getOrNull())
        val sameHost = runCatching { java.net.URL(original).host.equals(java.net.URL(current).host, ignoreCase = true) }.getOrDefault(false)
        return if (sameHost) headers else headers.copy(cookie = null)
    }

    fun httpReason(code: Int, message: String?): String {
        val hint = when (code) {
            401 -> "需要登录"
            403 -> "服务器拒绝访问（可能需要登录或防盗链）"
            404 -> "文件不存在"
            410 -> "链接已失效"
            416 -> "请求范围无效"
            429 -> "请求过于频繁"
            in 500..599 -> "服务器出错"
            else -> message?.takeIf { it.isNotBlank() } ?: "请求失败"
        }
        return "服务器返回 $code · $hint"
    }

    fun describe(e: Throwable): String = when (e) {
        is java.net.UnknownHostException -> "找不到服务器（UnknownHostException：${e.message ?: "DNS 失败"}）"
        is java.net.SocketTimeoutException -> "连接超时（SocketTimeoutException）"
        is java.net.ConnectException -> "无法连接服务器（ConnectException：${e.message ?: "拒绝连接"}）"
        is javax.net.ssl.SSLException -> "安全连接失败（${e.javaClass.simpleName}：${e.message ?: "SSL"}）"
        else -> "${e.javaClass.simpleName}：${e.message ?: "读写失败"}"
    }
}

/** 写到普通文件（Android 8–9 的公共下载目录 / 兜底的应用专属目录 / 单测）。 */
class FileDownloadTarget(private val file: File, private val resumeFrom: Long = 0L) : DownloadTarget {
    private val part = File(file.parentFile, file.name + ".part")
    private var opened = false
    val destName: String get() = file.name
    override val output: OutputStream by lazy {
        opened = true
        file.parentFile?.mkdirs()
        // 200 或 resumeFrom=0：整段重写。206：从偏移处追加；部分文件更长时先截到偏移。
        val append = if (resumeFrom > 0L && part.exists()) {
            if (part.length() > resumeFrom) {
                java.io.RandomAccessFile(part, "rw").use { it.setLength(resumeFrom) }
            }
            part.length() == resumeFrom
        } else {
            false
        }
        java.io.FileOutputStream(part, append).buffered(BUFFER_SIZE)
    }
    override val uri: String get() = file.toURI().toString()
    override fun commit(): String {
        if (file.exists()) file.delete()
        if (!part.renameTo(file)) throw IOException("无法重命名 ${part.name}")
        return file.name
    }
    /** 失败/取消时关闭流但保留 .part，以便重试续传。彻底放弃请调用 [discard]。 */
    override fun abort() { if (opened) runCatching { output.close() } }
    fun discard() { abort(); part.delete() }

    companion object {
        private const val BUFFER_SIZE = 256 * 1024

        /** 目录里已有同名文件时编号：name (1).ext、name (2).ext…… */
        fun uniqueIn(dir: File, name: String): File {
            val taken = dir.list()?.map { it.lowercase() }?.toSet().orEmpty()
            return File(dir, DownloadNames.uniquify(name, taken))
        }
    }
}
