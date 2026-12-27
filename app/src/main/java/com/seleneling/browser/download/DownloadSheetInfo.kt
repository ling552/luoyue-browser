package com.seleneling.browser.download

import java.net.HttpURLConnection
import java.net.URL

/**
 * 0.3.3「下载文件？」面板（零真机反馈 + 安卓设计稿 36）用的纯函数：文件类型、风险小字、改名规则、预先探测大小。
 * 每次下载都先弹这个面板：主体是文件信息，风险只用一行小字（没有风险就不显示）。
 */
object DownloadSheetInfo {
    enum class Kind { APK, ARCHIVE, DOCUMENT, PDF, IMAGE, VIDEO, AUDIO, TEXT, WEB, EXECUTABLE, FILE }

    const val TITLE = "下载文件？"
    const val SAVE_TO = "保存到 Download"

    fun extension(fileName: String): String =
        fileName.substringAfterLast('.', missingDelimiterValue = "").lowercase().takeIf { it.isNotEmpty() && it.length <= 8 && !fileName.endsWith(".") }.orEmpty()

    fun kind(fileName: String, mimeType: String?): Kind {
        val ext = extension(fileName)
        val mime = mimeType?.lowercase().orEmpty()
        return when {
            ext in setOf("apk", "apks", "xapk") || mime == "application/vnd.android.package-archive" -> Kind.APK
            ext in setOf("exe", "msi", "bat", "cmd", "com", "scr", "pif", "dex", "jar") || mime == "application/x-msdownload" -> Kind.EXECUTABLE
            ext in setOf("html", "htm", "shtml", "js", "mjs") || mime == "text/html" || mime.endsWith("javascript") -> Kind.WEB
            ext == "pdf" || mime == "application/pdf" -> Kind.PDF
            ext in setOf("zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz") || mime.contains("zip") || mime.contains("compressed") -> Kind.ARCHIVE
            ext in setOf("png", "jpg", "jpeg", "gif", "webp", "bmp", "svg", "heic", "avif") || mime.startsWith("image/") -> Kind.IMAGE
            ext in setOf("mp4", "mkv", "webm", "mov", "avi", "m4v", "flv") || mime.startsWith("video/") -> Kind.VIDEO
            ext in setOf("mp3", "flac", "wav", "aac", "ogg", "m4a", "opus") || mime.startsWith("audio/") -> Kind.AUDIO
            ext in setOf("doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods", "odp", "epub") -> Kind.DOCUMENT
            ext in setOf("txt", "csv", "json", "xml", "md", "log") || mime.startsWith("text/") -> Kind.TEXT
            else -> Kind.FILE
        }
    }

    /** 0.3.28（issue #15）：下载列表缩略预览的类型：图片 / 视频首帧 / 不预览。 */
    enum class Preview { IMAGE, VIDEO, NONE }

    fun preview(fileName: String, mimeType: String?): Preview = when (kind(fileName, mimeType)) {
        Kind.IMAGE -> Preview.IMAGE
        Kind.VIDEO -> Preview.VIDEO
        else -> Preview.NONE
    }

    /** 「APK 安装包」「PDF 文档」「ZIP 压缩包」… */
    fun typeLabel(fileName: String, mimeType: String?): String {
        val ext = extension(fileName).uppercase()
        return when (kind(fileName, mimeType)) {
            Kind.APK -> "APK 安装包"
            Kind.EXECUTABLE -> if (ext.isNotEmpty()) "$ext 可执行文件" else "可执行文件"
            Kind.WEB -> if (ext.isNotEmpty()) "$ext 网页文件" else "网页文件"
            Kind.PDF -> "PDF 文档"
            Kind.ARCHIVE -> if (ext.isNotEmpty()) "$ext 压缩包" else "压缩包"
            Kind.IMAGE -> if (ext.isNotEmpty()) "$ext 图片" else "图片"
            Kind.VIDEO -> if (ext.isNotEmpty()) "$ext 视频" else "视频"
            Kind.AUDIO -> if (ext.isNotEmpty()) "$ext 音频" else "音频"
            Kind.DOCUMENT -> if (ext.isNotEmpty()) "$ext 文档" else "文档"
            Kind.TEXT -> if (ext.isNotEmpty()) "$ext 文本" else "文本"
            Kind.FILE -> mimeType?.takeIf { it.isNotBlank() && it != "application/octet-stream" }?.let { "文件（$it）" }
                ?: if (ext.isNotEmpty()) "$ext 文件" else "文件"
        }
    }

    /** 图标块里的扩展名角标（最多 4 个字母）。 */
    fun badge(fileName: String): String = extension(fileName).uppercase().take(4)

    /** 风险小字（一行）；没有风险返回 null。 */
    fun riskLine(fileName: String, mimeType: String?): String? = when (kind(fileName, mimeType)) {
        Kind.APK -> "安装包可能有风险，请确认来源可信"
        Kind.EXECUTABLE -> "可执行文件可能有风险，请确认来源可信"
        Kind.WEB -> "网页 / 脚本文件可能有风险，请确认来源可信"
        else -> if (DangerousDownloads.isDangerous(fileName, mimeType)) "此类文件可能有风险，请确认来源可信" else null
    }

    const val INCOGNITO_NOTE = "隐身模式：文件会保存到公共下载目录"
    fun mobileNote(bytes: Long) = "正在使用移动网络，文件较大（${DownloadPresentation.formatBytes(bytes)}）"

    /**
     * 用户改过的文件名 → 实际保存的文件名：去掉非法字符；空了就用原名；
     * 删掉了扩展名就补回原扩展名（「报告」→「报告.pdf」）；改成别的扩展名按用户的来。
     */
    fun finalName(edited: String, original: String): String {
        if (edited.isBlank()) return original
        val clean = DownloadNames.sanitize(edited.trim()).trim().trimEnd('.')
        if (clean.isBlank()) return original
        val origExt = extension(original)
        return if (extension(clean).isEmpty() && origExt.isNotEmpty()) "$clean.$origExt" else clean
    }

    /**
     * 点文件名进入改名时的选中范围：扩展名前面的部分（0 until 最后一个点）；没有扩展名（或只有开头一个点，如 .bashrc）就全选。
     */
    fun renameSelection(name: String): IntRange {
        val dot = name.lastIndexOf('.')
        val end = if (dot > 0) dot else name.length
        return 0 until end
    }

    /** 来源域名（面板右上角和「来自 xxx」）。 */
    fun sourceDomain(url: String, referer: String?): String {
        fun host(u: String?) = u?.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
            ?.let { runCatching { URL(it).host }.getOrNull() }?.removePrefix("www.")?.ifBlank { null }
        return host(referer) ?: host(url) ?: if (url.startsWith("data:", true)) "网页内生成" else "未知来源"
    }

    /**
     * 触发下载时没有大小 → 发一次 HEAD 取 Content-Length（手动跳转最多 5 跳，每跳按当前网址取 Cookie，跨主机不沿用原 Cookie）。
     * 超时很短（默认 2.5s），失败返回 null，面板先显示「大小未知」不等待。
     */
    fun probeLength(url: String, headers: DownloadHeaders, cookieFor: ((String) -> String?)? = null, timeoutMs: Int = 2_500): Long? {
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return null
        var current = url
        var hops = 0
        return runCatching {
            while (true) {
                val conn = URL(current).openConnection() as HttpURLConnection
                try {
                    conn.instanceFollowRedirects = false
                    conn.requestMethod = "HEAD"
                    conn.connectTimeout = timeoutMs
                    conn.readTimeout = timeoutMs
                    DownloadEngine.hopHeaders(headers, url, current, hops, cookieFor).toMap().forEach { (k, v) -> conn.setRequestProperty(k, v) }
                    val code = conn.responseCode
                    val location = conn.getHeaderField("Location")
                    if (code in 300..399 && location != null) {
                        if (++hops > DownloadEngine.MAX_REDIRECTS) return@runCatching null
                        current = URL(URL(current), location).toString()
                        if (!current.startsWith("http://", true) && !current.startsWith("https://", true)) return@runCatching null
                        continue
                    }
                    if (code !in 200..299) return@runCatching null
                    return@runCatching conn.getHeaderField("Content-Length")?.toLongOrNull()?.takeIf { it > 0 }
                } finally {
                    conn.disconnect()
                }
            }
            @Suppress("UNREACHABLE_CODE") null
        }.getOrNull()
    }
}
