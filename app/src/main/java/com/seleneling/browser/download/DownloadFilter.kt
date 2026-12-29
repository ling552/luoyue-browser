package com.seleneling.browser.download

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToLong

/** 0.4.0（Issue #23）：下载界面的文件类型筛选项。 */
enum class DownloadFileType(val label: String) {
    DOCUMENT("文档"),
    MEDIA("媒体"),
    ARCHIVE("压缩文件"),
    INSTALLER("安装包"),
    OTHER("其他");

    companion object {
        /** 筛选框内的展示顺序。 */
        val displayOrder = listOf(DOCUMENT, MEDIA, ARCHIVE, INSTALLER, OTHER)
    }
}

/** 0.4.0（Issue #23）：下载界面的时间筛选项。 */
enum class DownloadTimeRange(val label: String) {
    ANY("不限"),
    TODAY("今天"),
    LAST_7_DAYS("近 7 天"),
    LAST_30_DAYS("近 30 天"),
    THIS_YEAR("今年");

    companion object {
        val displayOrder = listOf(ANY, TODAY, LAST_7_DAYS, LAST_30_DAYS, THIS_YEAR)
    }
}

/**
 * 0.4.0（Issue #23）：下载记录搜索与筛选模型（纯函数，便于单元测试）。
 *
 * 不同栏位之间是 AND（类型 + 时间 + 大小 + 关键字同时满足）；
 * 文件类型多选时，命中任一所选类型即可。
 */
data class DownloadFilter(
    val types: Set<DownloadFileType> = emptySet(),
    val time: DownloadTimeRange = DownloadTimeRange.ANY,
    val minBytes: Long? = null,
    val maxBytes: Long? = null,
    val query: String = "",
) {
    /** 是否启用了筛选条件（不把标题搜索算在内）。 */
    val isActive: Boolean
        get() = types.isNotEmpty() || time != DownloadTimeRange.ANY || minBytes != null || maxBytes != null

    val isSearching: Boolean
        get() = query.isNotBlank()

    fun copyWithQuery(text: String): DownloadFilter = copy(query = text)

    fun matches(
        item: DownloadItem,
        nowMs: Long = System.currentTimeMillis(),
        zone: TimeZone = TimeZone.getDefault(),
    ): Boolean {
        if (types.isNotEmpty() && fileTypeOf(item.fileName, item.mimeType) !in types) return false

        val threshold = timeStart(time, nowMs, zone)
        if (threshold != null && item.createdAtEpochMs < threshold) return false

        if (minBytes != null || maxBytes != null) {
            val size = item.totalBytes?.takeIf { it > 0L } ?: item.downloadedBytes.takeIf { it > 0L }
            if (size == null) return false
            if (minBytes != null && size < minBytes) return false
            if (maxBytes != null && size > maxBytes) return false
        }

        val tokens = query.trim().lowercase(Locale.ROOT).split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (tokens.isNotEmpty()) {
            val haystack = (item.fileName + "\n" + item.url).lowercase(Locale.ROOT)
            if (tokens.any { it !in haystack }) return false
        }
        return true
    }

    fun apply(
        items: List<DownloadItem>,
        nowMs: Long = System.currentTimeMillis(),
        zone: TimeZone = TimeZone.getDefault(),
    ): List<DownloadItem> = items.filter { matches(it, nowMs, zone) }

    companion object {
        private val documentExt = setOf(
            "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "md", "markdown",
            "csv", "rtf", "odt", "ods", "odp", "epub", "mobi", "azw3", "log",
        )
        private val mediaExt = setOf(
            "jpg", "jpeg", "png", "gif", "webp", "bmp", "svg", "heic", "heif", "avif", "tif", "tiff",
            "mp3", "wav", "flac", "aac", "ogg", "oga", "opus", "m4a", "wma",
            "mp4", "m4v", "mkv", "mov", "avi", "webm", "3gp", "3g2", "ts", "mts", "m2ts", "flv", "wmv",
        )
        private val archiveExt = setOf(
            "zip", "rar", "7z", "tar", "gz", "gzip", "bz2", "bzip2", "xz", "tgz", "tbz2",
            "txz", "zst", "lz4", "iso", "cab", "jar", "war",
        )
        private val installerExt = setOf(
            "apk", "apks", "xapk", "apkm", "exe", "msi", "msix", "dmg", "pkg", "deb", "rpm", "appimage",
        )

        /** 按扩展名优先、MIME 兜底分类；未知归入「其他」。 */
        fun fileTypeOf(fileName: String, mimeType: String?): DownloadFileType {
            val ext = fileName.substringAfterLast('.', missingDelimiterValue = "")
                .substringBefore('?').substringBefore('#').lowercase(Locale.ROOT)
            when (ext) {
                in documentExt -> return DownloadFileType.DOCUMENT
                in mediaExt -> return DownloadFileType.MEDIA
                in archiveExt -> return DownloadFileType.ARCHIVE
                in installerExt -> return DownloadFileType.INSTALLER
            }
            val mime = mimeType?.lowercase(Locale.ROOT).orEmpty()
            if (mime.isNotEmpty()) {
                if (mime == "application/pdf" || mime.startsWith("text/") ||
                    mime.startsWith("application/msword") ||
                    mime.startsWith("application/vnd.ms-") ||
                    mime.startsWith("application/vnd.openxmlformats-officedocument") ||
                    mime == "application/rtf" || mime == "application/epub+zip"
                ) return DownloadFileType.DOCUMENT
                if (mime.startsWith("image/") || mime.startsWith("audio/") || mime.startsWith("video/")) {
                    return DownloadFileType.MEDIA
                }
                if (mime == "application/vnd.android.package-archive" ||
                    mime == "application/x-msdownload" || mime == "application/x-msi" ||
                    mime == "application/vnd.debian.binary-package" || mime == "application/x-rpm" ||
                    mime == "application/x-apple-diskimage"
                ) return DownloadFileType.INSTALLER
                if (mime.contains("zip") || mime.contains("rar") || mime.contains("tar") ||
                    mime.contains("gzip") || mime.contains("compressed") ||
                    mime == "application/x-7z-compressed" || mime == "application/x-xz" ||
                    mime == "application/x-bzip2" || mime == "application/zstd"
                ) return DownloadFileType.ARCHIVE
            }
            return DownloadFileType.OTHER
        }

        /** 解析 MB 文本为字节；空白或非法输入返回 null。 */
        fun parseSizeBytes(text: String): Long? {
            val t = text.trim()
            if (t.isEmpty()) return null
            val value = t.toDoubleOrNull() ?: return null
            if (!value.isFinite() || value < 0.0) return null
            val bytes = value * 1024.0 * 1024.0
            if (bytes > Long.MAX_VALUE.toDouble()) return null
            return bytes.roundToLong()
        }

        fun isValidSizeInput(text: String): Boolean = text.isBlank() || parseSizeBytes(text) != null

        /** 把已保存的字节数还原为筛选框里的 MB 文本。 */
        fun formatSizeInput(bytes: Long?): String {
            if (bytes == null) return ""
            val mb = bytes.toDouble() / (1024.0 * 1024.0)
            val rounded = mb.roundToLong()
            return if (kotlin.math.abs(mb - rounded.toDouble()) < 0.0001) rounded.toString()
            else String.format(Locale.US, "%.2f", mb).trimEnd('0').trimEnd('.')
        }

        /** 大小输入错误提示；null 表示合法。 */
        fun sizeRangeError(minText: String, maxText: String): String? {
            if (!isValidSizeInput(minText) || !isValidSizeInput(maxText)) return "请输入有效的大小（MB）"
            val min = parseSizeBytes(minText)
            val max = parseSizeBytes(maxText)
            if (min != null && max != null && min > max) return "最小大小不能大于最大大小"
            return null
        }

        /** 时间筛选的起始毫秒（含）；不限或未启用返回 null。 */
        fun timeStart(range: DownloadTimeRange, nowMs: Long, zone: TimeZone = TimeZone.getDefault()): Long? {
            if (range == DownloadTimeRange.ANY) return null
            val today = DownloadDates.startOfDay(nowMs, zone)
            val cal = Calendar.getInstance(zone)
            cal.timeInMillis = today
            return when (range) {
                DownloadTimeRange.ANY -> null
                DownloadTimeRange.TODAY -> today
                DownloadTimeRange.LAST_7_DAYS -> {
                    cal.add(Calendar.DAY_OF_YEAR, -6)
                    cal.timeInMillis
                }
                DownloadTimeRange.LAST_30_DAYS -> {
                    cal.add(Calendar.DAY_OF_YEAR, -29)
                    cal.timeInMillis
                }
                DownloadTimeRange.THIS_YEAR -> {
                    cal.set(Calendar.DAY_OF_YEAR, 1)
                    cal.set(Calendar.HOUR_OF_DAY, 0)
                    cal.set(Calendar.MINUTE, 0)
                    cal.set(Calendar.SECOND, 0)
                    cal.set(Calendar.MILLISECOND, 0)
                    cal.timeInMillis
                }
            }
        }
    }
}
