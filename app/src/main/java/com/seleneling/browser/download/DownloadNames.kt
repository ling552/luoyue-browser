package com.seleneling.browser.download

import java.net.URLDecoder
import java.nio.charset.StandardCharsets

object DownloadNames {
    private val reserved = Regex("""[\\/:*?"<>|\u0000-\u001F]""")

    fun resolve(request: DownloadRequest): String {
        val fromHeader = fileNameFromContentDisposition(request.contentDisposition)
        val raw = fromHeader
            ?: fileNameFromUrl(request.url)
            ?: fallbackName(request.mimeType)
        return sanitize(raw)
    }

    fun uniquify(desired: String, existingLowercase: Set<String>): String {
        if (desired.lowercase() !in existingLowercase) return desired
        val dot = desired.lastIndexOf('.')
        val stem = if (dot > 0) desired.substring(0, dot) else desired
        val ext = if (dot > 0) desired.substring(dot) else ""
        var n = 1
        while (true) {
            val candidate = "$stem ($n)$ext"
            if (candidate.lowercase() !in existingLowercase) return candidate
            n += 1
        }
    }

    /**
     * 0.3.2 下载提示：文件名太长时中间省略，保留扩展名（以及扩展名前的几个字）。
     * 例：「落月浏览器-v0.3.2-源码.zip」→「落月浏览器-v0…2-源码.zip」。[maxChars] 含省略号。
     */
    fun middleEllipsize(name: String, maxChars: Int): String {
        if (name.length <= maxChars) return name
        val dot = name.lastIndexOf('.')
        val ext = if (dot > 0 && name.length - dot in 2..10) name.substring(dot) else ""
        val stem = name.substring(0, name.length - ext.length)
        val budget = maxChars - ext.length - 1 // 1 = 省略号
        if (budget < 2) {
            // 太窄：至少保留扩展名
            return if (maxChars > ext.length) "${stem.take((maxChars - ext.length - 1).coerceAtLeast(0))}…$ext" else "…$ext"
        }
        val tail = budget / 3
        val head = budget - tail
        return stem.take(head) + "…" + stem.takeLast(tail) + ext
    }

    fun fileNameFromContentDisposition(header: String?): String? {
        if (header.isNullOrBlank()) return null
        val star = Regex(
            """filename\*\s*=\s*([^']*)''([^;]+)""",
            RegexOption.IGNORE_CASE,
        ).find(header)
        if (star != null) {
            val encoded = star.groupValues[2].trim().trim('"')
            return decode(encoded)
        }
        val plain = Regex(
            """filename\s*=\s*("?)([^";]+)\1""",
            RegexOption.IGNORE_CASE,
        ).find(header)
        return plain?.groupValues?.get(2)?.trim()?.let(::decode)
    }

    private fun fileNameFromUrl(url: String): String? {
        val path = url.substringBefore('#').substringBefore('?')
        val last = path.substringAfterLast('/', missingDelimiterValue = "")
        if (last.isBlank() || last == path) return null
        return decode(last)
    }

    private fun fallbackName(mimeType: String?): String {
        return when (mimeType?.lowercase()) {
            "application/pdf" -> "document.pdf"
            "application/zip" -> "archive.zip"
            "image/jpeg" -> "image.jpg"
            "image/png" -> "image.png"
            "text/plain" -> "file.txt"
            else -> "download"
        }
    }

    private fun decode(value: String): String {
        return try {
            URLDecoder.decode(value.replace('+', ' '), StandardCharsets.UTF_8.name())
        } catch (_: Exception) {
            value
        }
    }

    fun sanitize(name: String): String {
        var cleaned = reserved.replace(name, "_").trim().trim('.')
        if (cleaned.isBlank() || cleaned == "_" ) cleaned = "download"
        if (cleaned.length > 180) {
            val ext = cleaned.substringAfterLast('.', missingDelimiterValue = "")
            val stem = cleaned.substringBeforeLast('.', missingDelimiterValue = cleaned)
            val keepExt = if (ext.isNotEmpty() && ext.length <= 12) ".$ext" else ""
            cleaned = stem.take(180 - keepExt.length) + keepExt
        }
        return cleaned
    }
}
