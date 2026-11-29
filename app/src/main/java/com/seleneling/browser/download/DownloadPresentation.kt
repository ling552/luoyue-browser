package com.seleneling.browser.download

import java.util.Locale

/** 下载页展示用的纯函数（进度、状态、大小），便于单元测试。 */
object DownloadPresentation {
    fun statusLabel(status: DownloadStatus): String = when (status) {
        DownloadStatus.QUEUED -> "等待中"
        DownloadStatus.RUNNING -> "下载中"
        DownloadStatus.PAUSED -> "已暂停"
        DownloadStatus.COMPLETED -> "已完成"
        DownloadStatus.FAILED -> "下载失败"
        DownloadStatus.CANCELED -> "已取消"
    }

    /** 0..1；总大小未知或未开始时为 null。 */
    fun progress(item: DownloadItem): Float? {
        if (item.status == DownloadStatus.COMPLETED) return 1f
        val total = item.totalBytes ?: return null
        if (total <= 0L) return null
        return (item.downloadedBytes.toDouble() / total.toDouble()).toFloat().coerceIn(0f, 1f)
    }

    fun canOpen(item: DownloadItem): Boolean =
        item.status == DownloadStatus.COMPLETED && (item.localUri != null || item.systemDownloadId != null)

    fun detail(item: DownloadItem): String {
        val status = statusLabel(item.status)
        val progress = progress(item)
        val size = if (item.totalBytes != null && item.totalBytes > 0L) {
            "${formatBytes(item.downloadedBytes)} / ${formatBytes(item.totalBytes)}"
        } else if (item.status == DownloadStatus.COMPLETED) {
            formatBytes(item.downloadedBytes)
        } else {
            "${formatBytes(item.downloadedBytes)} · 大小未知"
        }
        val percent = progress?.let { " ${(it * 100).toInt()}%" }.orEmpty()
        return "$status$percent · $size"
    }

    /** 下载提示里的大小：未知（null / ≤0）写「大小未知」。 */
    fun sizeOrUnknown(bytes: Long?): String = if (bytes == null || bytes <= 0L) "大小未知" else formatBytes(bytes)

    /** 失败原因短句（提示条用）：有 HTTP 状态码写「服务器返回 403」，否则用记录的原因。 */
    fun failureShort(item: DownloadItem): String = item.httpStatus?.let { "服务器返回 $it" }
        ?: item.failureReason?.substringBefore('（')?.take(24)?.ifBlank { null } ?: "下载失败"

    fun compactLine(item: DownloadItem, speed: DownloadSpeedView? = null): String = compactParts(item, speed).text

    /** 第二行文案。下载中的速率段用 [rateRange] 标出，界面里画成蓝色中粗。 */
    data class CompactParts(val text: String, val rateStart: Int = -1, val rateEnd: Int = -1) {
        val rateRange: IntRange? get() = if (rateStart >= 0 && rateEnd > rateStart) rateStart until rateEnd else null
    }

    fun compactParts(item: DownloadItem, speed: DownloadSpeedView? = null): CompactParts = when (item.status) {
        DownloadStatus.COMPLETED -> {
            val size = formatBytes(item.totalBytes?.takeIf { it > 0 } ?: item.downloadedBytes)
            val avg = speed?.averageBytesPerSec?.takeIf { it > 0 }?.let { DownloadSpeeds.formatRate(it) }
            if (avg != null) CompactParts("已完成 · $size · 平均 $avg") else CompactParts("已完成 · $size")
        }
        DownloadStatus.FAILED -> CompactParts("失败 · ${failureCompact(item)}")
        DownloadStatus.CANCELED -> CompactParts("已取消")
        DownloadStatus.QUEUED -> {
            val ahead = speed?.queueAhead ?: 0
            CompactParts(if (ahead > 0) "等待中 · 前面还有 ${ahead} 个" else statusLabel(item.status))
        }
        DownloadStatus.RUNNING -> compactRunning(item, speed)
        DownloadStatus.PAUSED -> {
            val label = statusLabel(item.status)
            val total = item.totalBytes?.takeIf { it > 0 }
            val text = if (total != null) {
                val pct = ((progress(item) ?: 0f) * 100).toInt()
                "$label $pct% · ${formatBytesPair(item.downloadedBytes, total)}"
            } else "$label · ${formatBytes(item.downloadedBytes)} · 大小未知"
            CompactParts(text)
        }
    }

    private fun compactRunning(item: DownloadItem, speed: DownloadSpeedView?): CompactParts {
        val total = item.totalBytes?.takeIf { it > 0 }
        val rate = speed?.bytesPerSec?.takeIf { it >= 0 }?.let { DownloadSpeeds.formatRate(it) }
        if (total == null) {
            val size = formatBytes(item.downloadedBytes)
            return if (rate == null) CompactParts("${statusLabel(item.status)} · $size · 大小未知")
            else CompactParts("$size · $rate · 大小未知", size.length + 3, size.length + 3 + rate.length)
        }
        val size = formatBytesPair(item.downloadedBytes, total)
        if (rate == null) {
            val label = statusLabel(item.status)
            val pct = ((progress(item) ?: 0f) * 100).toInt()
            return CompactParts("$label $pct% · $size")
        }
        val eta = speed.etaSeconds?.let { " · ${DownloadSpeeds.formatEta(it)}" }.orEmpty()
        val start = size.length + 3
        return CompactParts("$size · $rate$eta", start, start + rate.length)
    }

    /** 「8.2 / 20.0 MB」：已下和总量共用一个单位（设计稿 40）。 */
    fun formatBytesPair(downloaded: Long, total: Long): String {
        val t = total.coerceAtLeast(0L)
        val d = downloaded.coerceAtLeast(0L)
        return when {
            t < 1024L -> "$d / $t B"
            t < 1024L * 1024L -> pair(d / 1024.0, t / 1024.0, "KB")
            t < 1024L * 1024L * 1024L -> pair(d / (1024.0 * 1024.0), t / (1024.0 * 1024.0), "MB")
            else -> pair(d / (1024.0 * 1024.0 * 1024.0), t / (1024.0 * 1024.0 * 1024.0), "GB")
        }
    }

    private fun pair(downloaded: Double, total: Double, unit: String): String =
        "${DownloadSpeeds.formatNumber(downloaded)} / ${DownloadSpeeds.formatNumber(total)} $unit"

    /** 失败原因短句（紧凑列表，设计稿 35）：「服务器拒绝访问 (403)」「连接超时」；完整原因点行展开。 */
    fun failureCompact(item: DownloadItem): String {
        item.httpStatus?.let { code ->
            val label = when (code) {
                401 -> "需要登录"
                403 -> "服务器拒绝访问"
                404 -> "文件不存在"
                410 -> "文件已删除"
                416 -> "请求范围无效"
                429 -> "请求太频繁"
                in 500..599 -> "服务器出错"
                else -> "服务器返回错误"
            }
            return "$label ($code)"
        }
        return item.failureReason?.substringBefore('（')?.substringBefore('(')?.trim()?.take(20)?.ifBlank { null } ?: "下载失败"
    }

    fun canRetry(item: DownloadItem): Boolean =
        (item.status == DownloadStatus.FAILED || item.status == DownloadStatus.CANCELED) &&
            (item.url.startsWith("http://", true) || item.url.startsWith("https://", true))

    fun formatBytes(bytes: Long): String {
        val b = bytes.coerceAtLeast(0L)
        if (b < 1024L) return "$b B"
        val kb = b / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
        return String.format(Locale.US, "%.2f GB", mb / 1024.0)
    }
}
