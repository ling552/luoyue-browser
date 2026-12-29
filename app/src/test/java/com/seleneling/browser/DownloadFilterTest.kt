package com.seleneling.browser

import com.seleneling.browser.download.DownloadFileType
import com.seleneling.browser.download.DownloadFilter
import com.seleneling.browser.download.DownloadItem
import com.seleneling.browser.download.DownloadStatus
import com.seleneling.browser.download.DownloadTimeRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/** 0.4.0（Issue #23）：下载筛选与标题搜索逻辑。 */
class DownloadFilterTest {
    private val utc = TimeZone.getTimeZone("UTC")
    private val now = utc(2026, 12, 29, 12, 0, 0)

    private fun utc(year: Int, month: Int, day: Int, hour: Int = 0, minute: Int = 0, second: Int = 0): Long =
        Calendar.getInstance(utc).apply {
            set(year, month - 1, day, hour, minute, second)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    private fun item(
        id: String,
        fileName: String,
        mime: String? = null,
        total: Long? = 1_000L,
        downloaded: Long = total ?: 0L,
        created: Long = now,
        url: String = "https://example.test/$fileName",
        status: DownloadStatus = DownloadStatus.COMPLETED,
    ) = DownloadItem(
        id = id, url = url, fileName = fileName, mimeType = mime, totalBytes = total,
        downloadedBytes = downloaded, status = status, createdAtEpochMs = created,
    )

    @Test fun fileTypesClassifyByExtensionAndMimeFallback() {
        assertEquals(DownloadFileType.DOCUMENT, DownloadFilter.fileTypeOf("report.PDF", null))
        assertEquals(DownloadFileType.MEDIA, DownloadFilter.fileTypeOf("clip.mp4", null))
        assertEquals(DownloadFileType.MEDIA, DownloadFilter.fileTypeOf("photo.webp", null))
        assertEquals(DownloadFileType.ARCHIVE, DownloadFilter.fileTypeOf("backup.tar.gz", null))
        assertEquals(DownloadFileType.INSTALLER, DownloadFilter.fileTypeOf("app.apk", null))
        assertEquals(DownloadFileType.OTHER, DownloadFilter.fileTypeOf("noext", null))
        // 未知扩展名时按 MIME 兜底
        assertEquals(DownloadFileType.DOCUMENT, DownloadFilter.fileTypeOf("blob", "application/pdf"))
        assertEquals(DownloadFileType.MEDIA, DownloadFilter.fileTypeOf("blob", "video/mp4"))
        assertEquals(DownloadFileType.ARCHIVE, DownloadFilter.fileTypeOf("blob", "application/zip"))
        assertEquals(DownloadFileType.INSTALLER, DownloadFilter.fileTypeOf("blob", "application/vnd.android.package-archive"))
    }

    @Test fun typeFilterIsMultiSelectOr() {
        val items = listOf(
            item("1", "a.pdf"),
            item("2", "b.zip"),
            item("3", "c.apk"),
            item("4", "d.txt"),
        )
        val filter = DownloadFilter(types = setOf(DownloadFileType.ARCHIVE, DownloadFileType.INSTALLER))
        assertEquals(listOf("2", "3"), filter.apply(items, now, utc).map { it.id })
        assertTrue(filter.isActive)
        assertTrue(DownloadFilter().types.isEmpty())
        assertFalse(DownloadFilter().isActive)
    }

    @Test fun timeRangesUseLocalDayBoundaries() {
        val today = item("today", "a.txt", created = utc(2026, 12, 29, 0, 0, 0))
        val yesterday = item("yesterday", "b.txt", created = utc(2026, 12, 28, 23, 59, 59))
        val sixDaysAgo = item("d6", "c.txt", created = utc(2026, 12, 23, 0, 0, 0))
        val sevenDaysAgo = item("d7", "d.txt", created = utc(2026, 12, 22, 23, 59, 59))
        val thisYear = item("year", "e.txt", created = utc(2026, 1, 1, 0, 0, 0))
        val lastYear = item("old", "f.txt", created = utc(2025, 12, 31, 23, 59, 59))
        val all = listOf(today, yesterday, sixDaysAgo, sevenDaysAgo, thisYear, lastYear)

        assertEquals(listOf("today"), DownloadFilter(time = DownloadTimeRange.TODAY).apply(all, now, utc).map { it.id })
        assertEquals(listOf("today", "yesterday", "d6"), DownloadFilter(time = DownloadTimeRange.LAST_7_DAYS).apply(all, now, utc).map { it.id })
        assertEquals(
            listOf("today", "yesterday", "d6", "d7"),
            DownloadFilter(time = DownloadTimeRange.LAST_30_DAYS).apply(all, now, utc).map { it.id },
        )
        assertEquals(
            listOf("today", "yesterday", "d6", "d7", "year"),
            DownloadFilter(time = DownloadTimeRange.THIS_YEAR).apply(all, now, utc).map { it.id },
        )
        assertNull(DownloadFilter.timeStart(DownloadTimeRange.ANY, now, utc))
        assertNotNull(DownloadFilter.timeStart(DownloadTimeRange.TODAY, now, utc))
    }

    @Test fun sizeRangeIsInclusiveAndExcludesUnknownWhenActive() {
        val small = item("small", "a.txt", total = 100)
        val mid = item("mid", "b.txt", total = 1024 * 1024)
        val big = item("big", "c.txt", total = 10 * 1024 * 1024)
        val unknown = item("unknown", "d.txt", total = null, downloaded = 0)
        val all = listOf(small, mid, big, unknown)

        val filter = DownloadFilter(minBytes = 500, maxBytes = 5L * 1024 * 1024)
        assertEquals(listOf("mid"), filter.apply(all, now, utc).map { it.id })
        assertEquals(listOf("mid", "big"), DownloadFilter(minBytes = 1024 * 1024).apply(all, now, utc).map { it.id })
        assertTrue(DownloadFilter().apply(all, now, utc).any { it.id == "unknown" })
    }

    @Test fun searchMatchesFileNameAndUrlIgnoringCaseWithAllTokens() {
        val a = item("a", "Annual Report 2026.PDF", url = "https://files.example.test/reports/annual")
        val b = item("b", "notes.txt", url = "https://example.test/OTHER")
        val c = item("c", "archive.zip", url = "https://cdn.example.test/download?id=42")

        assertEquals(listOf("a"), DownloadFilter(query = "annual").apply(listOf(a, b, c), now, utc).map { it.id })
        assertEquals(listOf("a"), DownloadFilter(query = "report annual").apply(listOf(a, b, c), now, utc).map { it.id })
        assertEquals(listOf("c"), DownloadFilter(query = "download 42").apply(listOf(a, b, c), now, utc).map { it.id })
        assertEquals(listOf("a"), DownloadFilter(query = "FILES.EXAMPLE").apply(listOf(a, b, c), now, utc).map { it.id })
        assertTrue(DownloadFilter(query = "   ").apply(listOf(a), now, utc).isNotEmpty())
        assertFalse(DownloadFilter(query = " ").isSearching)
    }

    @Test fun combinedCriteriaRequireAllFilters() {
        val match = item(
            "match", "project.pdf", total = 2L * 1024 * 1024,
            created = utc(2026, 12, 29, 1, 0, 0), url = "https://docs.example.test/project",
        )
        val wrongType = item("wrongType", "project.zip", total = 2L * 1024 * 1024, created = utc(2026, 12, 29, 1, 0, 0))
        val tooOld = item("old", "project.pdf", total = 2L * 1024 * 1024, created = utc(2026, 1, 2, 0, 0, 0))
        val tooBig = item("big", "project.pdf", total = 50L * 1024 * 1024, created = utc(2026, 12, 29, 1, 0, 0))
        val filter = DownloadFilter(
            types = setOf(DownloadFileType.DOCUMENT),
            time = DownloadTimeRange.TODAY,
            minBytes = 1L * 1024 * 1024,
            maxBytes = 5L * 1024 * 1024,
            query = "docs",
        )
        assertEquals(
            listOf("match"),
            filter.apply(listOf(match, wrongType, tooOld, tooBig), now, utc).map { it.id },
        )
    }

    @Test fun sizeInputValidationAndFormatting() {
        assertEquals(1024L * 1024L, DownloadFilter.parseSizeBytes("1"))
        assertEquals(512L * 1024L, DownloadFilter.parseSizeBytes("0.5"))
        assertNull(DownloadFilter.parseSizeBytes(""))
        assertNull(DownloadFilter.parseSizeBytes("-1"))
        assertNull(DownloadFilter.parseSizeBytes("abc"))
        assertTrue(DownloadFilter.isValidSizeInput(""))
        assertFalse(DownloadFilter.isValidSizeInput("abc"))
        assertNotNull(DownloadFilter.sizeRangeError("10", "5"))
        assertNull(DownloadFilter.sizeRangeError("5", "10"))
        assertNull(DownloadFilter.sizeRangeError("", "10"))
        assertEquals("2", DownloadFilter.formatSizeInput(2L * 1024 * 1024))
        assertEquals("0.5", DownloadFilter.formatSizeInput(512L * 1024))
        assertEquals("", DownloadFilter.formatSizeInput(null))
        assertEquals(2L * 1024 * 1024, DownloadFilter.parseSizeBytes(DownloadFilter.formatSizeInput(2L * 1024 * 1024)))
    }
}
