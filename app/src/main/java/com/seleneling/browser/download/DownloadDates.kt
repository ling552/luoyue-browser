package com.seleneling.browser.download

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * 0.3.10：下载列表按日分组，副标题以精确时间开头。
 * 分组：「今天 (YYYY-MM-DD)」「昨天」「YYYY-MM-DD」。
 * 副标题：`MM-DD HH:mm · 大小 · 状态`（跨年用 `YYYY-MM-DD HH:mm`）。
 */
object DownloadDates {
    data class DayGroup(val key: String, val title: String, val items: List<DownloadItem>)

    fun startOfDay(epochMs: Long, zone: TimeZone = TimeZone.getDefault()): Long {
        val cal = Calendar.getInstance(zone)
        cal.timeInMillis = epochMs
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    fun dayStamp(epochMs: Long, zone: TimeZone = TimeZone.getDefault()): String {
        val cal = Calendar.getInstance(zone)
        cal.timeInMillis = epochMs
        return "%04d-%02d-%02d".format(
            Locale.US,
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH),
        )
    }

    fun sectionTitle(epochMs: Long, nowMs: Long, zone: TimeZone = TimeZone.getDefault()): String {
        val day = startOfDay(epochMs, zone)
        val today = startOfDay(nowMs, zone)
        val stamp = dayStamp(epochMs, zone)
        return when (day) {
            today -> "今天 ($stamp)"
            today - 24L * 60 * 60 * 1000 -> "昨天"
            else -> stamp
        }
    }

    fun itemTime(epochMs: Long, nowMs: Long, zone: TimeZone = TimeZone.getDefault()): String {
        val cal = Calendar.getInstance(zone)
        cal.timeInMillis = epochMs
        val y = cal.get(Calendar.YEAR)
        val now = Calendar.getInstance(zone)
        now.timeInMillis = nowMs
        val time = "%02d-%02d %02d:%02d".format(
            Locale.US,
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH),
            cal.get(Calendar.HOUR_OF_DAY),
            cal.get(Calendar.MINUTE),
        )
        return if (y == now.get(Calendar.YEAR)) time else "$y-$time"
    }

    fun subtitle(item: DownloadItem, nowMs: Long = System.currentTimeMillis(), zone: TimeZone = TimeZone.getDefault()): String {
        val time = itemTime(item.createdAtEpochMs, nowMs, zone)
        val status = DownloadPresentation.statusLabel(item.status)
        val size = when {
            item.status == DownloadStatus.RUNNING || item.status == DownloadStatus.PAUSED -> {
                val total = item.totalBytes?.takeIf { it > 0 }
                if (total != null) DownloadPresentation.formatBytesPair(item.downloadedBytes, total)
                else DownloadPresentation.formatBytes(item.downloadedBytes)
            }
            else -> DownloadPresentation.formatBytes(item.totalBytes?.takeIf { it > 0 } ?: item.downloadedBytes)
        }
        if (item.status == DownloadStatus.FAILED) {
            return "$time · $size · 失败 · ${DownloadPresentation.failureCompact(item)}"
        }
        return "$time · $size · $status"
    }

    fun group(
        items: List<DownloadItem>,
        nowMs: Long = System.currentTimeMillis(),
        zone: TimeZone = TimeZone.getDefault(),
    ): List<DayGroup> {
        val sorted = items.sortedByDescending { it.createdAtEpochMs }
        return sorted.groupBy { startOfDay(it.createdAtEpochMs, zone) }
            .toSortedMap(compareByDescending { it })
            .map { (day, list) ->
                val key = dayStamp(day, zone)
                DayGroup(key, sectionTitle(day, nowMs, zone), list)
            }
    }
}
