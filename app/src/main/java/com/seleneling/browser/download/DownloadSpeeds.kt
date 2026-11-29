package com.seleneling.browser.download

import java.util.ArrayDeque
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** 下载速率快照（不落盘）。 */
data class DownloadSpeedView(
    val bytesPerSec: Long? = null,
    val etaSeconds: Long? = null,
    val averageBytesPerSec: Long? = null,
    val queueAhead: Int = 0,
)

/**
 * 按下载任务记录字节样本，计算 3 秒滑动平均速率。
 * 活跃任务（下载中）才显示速率；暂停 / 失败 / 完成不显示实时速率（完成可带平均速率）。
 */
object DownloadSpeedTracker {
    const val WINDOW_MS = 3_000L

    private data class Sample(val at: Long, val bytes: Long)

    private val windows = ConcurrentHashMap<String, ArrayDeque<Sample>>()
    private val started = ConcurrentHashMap<String, Sample>()
    private val averages = ConcurrentHashMap<String, Long>()

    @Synchronized
    fun note(item: DownloadItem, now: Long = System.currentTimeMillis()) {
        when (item.status) {
            DownloadStatus.RUNNING, DownloadStatus.QUEUED -> {
                val q = windows.getOrPut(item.id) { ArrayDeque() }
                if (started[item.id] == null) started[item.id] = Sample(now, item.downloadedBytes)
                val last = q.peekLast()
                if (last == null || last.at != now) q.addLast(Sample(now, item.downloadedBytes))
                else {
                    q.removeLast()
                    q.addLast(Sample(now, item.downloadedBytes))
                }
                while (q.size > 1 && now - q.first.at > WINDOW_MS) q.removeFirst()
            }
            DownloadStatus.COMPLETED -> {
                val start = started.remove(item.id)
                windows.remove(item.id)
                if (start != null) {
                    val dt = (now - start.at).coerceAtLeast(1L)
                    val gained = (item.downloadedBytes - start.bytes).coerceAtLeast(0L)
                    if (gained > 0L) averages[item.id] = (gained * 1000L) / dt
                }
            }
            else -> {
                windows.remove(item.id)
                started.remove(item.id)
            }
        }
    }

    fun view(item: DownloadItem, all: List<DownloadItem> = emptyList(), now: Long = System.currentTimeMillis()): DownloadSpeedView {
        return when (item.status) {
            DownloadStatus.RUNNING -> {
                val speed = speedOf(item.id, now)
                val remain = if (speed != null && speed > 0L) {
                    item.totalBytes?.takeIf { it > 0 }?.let { total ->
                        val left = (total - item.downloadedBytes).coerceAtLeast(0L)
                        (left + speed - 1) / speed
                    }
                } else null
                DownloadSpeedView(bytesPerSec = speed, etaSeconds = remain)
            }
            DownloadStatus.QUEUED -> DownloadSpeedView(queueAhead = queueAhead(item, all))
            DownloadStatus.COMPLETED -> DownloadSpeedView(averageBytesPerSec = averages[item.id])
            else -> DownloadSpeedView()
        }
    }

    fun totalBytesPerSec(items: List<DownloadItem>, now: Long = System.currentTimeMillis()): Long? {
        var sum = 0L
        var any = false
        items.forEach { item ->
            if (item.status == DownloadStatus.RUNNING) {
                speedOf(item.id, now)?.let { sum += it; any = true }
            }
        }
        return if (any) sum else null
    }

    fun clear(id: String) {
        windows.remove(id)
        started.remove(id)
        averages.remove(id)
    }

    fun reset() {
        windows.clear()
        started.clear()
        averages.clear()
    }

    private fun speedOf(id: String, now: Long): Long? {
        val q = windows[id] ?: return null
        while (q.size > 1 && now - q.first.at > WINDOW_MS) q.removeFirst()
        if (q.size < 2) return null
        val first = q.first()
        val last = q.last()
        val dt = last.at - first.at
        if (dt < 200L) return null
        val gained = (last.bytes - first.bytes).coerceAtLeast(0L)
        return (gained * 1000L) / dt
    }

    private fun queueAhead(item: DownloadItem, all: List<DownloadItem>): Int =
        all.count { it.status == DownloadStatus.QUEUED && it.createdAtEpochMs < item.createdAtEpochMs && it.id != item.id }
}

object DownloadSpeeds {
    /** B/s、KB/s、MB/s；保留 1 位小数，≥100 不留小数。 */
    fun formatRate(bytesPerSec: Long): String {
        val b = bytesPerSec.coerceAtLeast(0L)
        if (b < 1024L) return "$b B/s"
        val kb = b / 1024.0
        if (kb < 1024.0) return formatNumber(kb) + " KB/s"
        val mb = kb / 1024.0
        if (mb < 1024.0) return formatNumber(mb) + " MB/s"
        return formatNumber(mb / 1024.0) + " GB/s"
    }

    fun formatEta(seconds: Long): String {
        val s = seconds.coerceAtLeast(0L)
        return when {
            s < 60L -> "剩 ${s} 秒"
            s < 3600L -> "剩 ${s / 60} 分"
            else -> "剩 ${s / 3600} 小时"
        }
    }

    fun formatNumber(value: Double): String {
        if (value >= 100.0) return String.format(Locale.US, "%.0f", value)
        return String.format(Locale.US, "%.1f", value)
    }
}
