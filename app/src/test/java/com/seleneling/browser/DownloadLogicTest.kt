package com.seleneling.browser

import com.seleneling.browser.download.DownloadItem
import com.seleneling.browser.download.DownloadPresentation
import com.seleneling.browser.download.DownloadRecords
import com.seleneling.browser.download.DownloadStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadLogicTest {
    private fun item(
        id: String,
        created: Long,
        status: DownloadStatus = DownloadStatus.RUNNING,
        total: Long? = 100L,
        downloaded: Long = 40L,
        fileName: String = "file.zip",
    ) = DownloadItem(
        id = id,
        url = "https://example.com/$fileName",
        fileName = fileName,
        mimeType = null,
        totalBytes = total,
        downloadedBytes = downloaded,
        status = status,
        createdAtEpochMs = created,
    )

    @Test fun recordsUpsertMovesUpdatedItemToFrontAndDeduplicates() {
        val old = item("a", 1)
        val updated = old.copy(status = DownloadStatus.COMPLETED, downloadedBytes = 100)
        val list = DownloadRecords.upsert(listOf(old, item("b", 2)), updated)
        assertEquals(listOf("b", "a"), list.map { it.id })
        assertEquals(DownloadStatus.COMPLETED, list.last().status)
        assertEquals(2, list.size)
    }

    @Test fun recordsSanitizeDropsBlankAndSortsNewestFirst() {
        val list = DownloadRecords.sanitize(
            listOf(
                item("old", 10),
                item("bad", 99, fileName = ""),
                item("new", 30),
                item("old", 20, status = DownloadStatus.COMPLETED),
            ),
        )
        assertEquals(listOf("new", "old"), list.map { it.id })
        assertEquals(DownloadStatus.COMPLETED, list.last().status)
    }

    @Test fun recordsCapAndRemove() {
        val list = DownloadRecords.sanitize((1..5).map { item("$it", it.toLong()) }, cap = 3)
        assertEquals(listOf("5", "4", "3"), list.map { it.id })
        assertEquals(listOf("5", "3"), DownloadRecords.remove(list, "4").map { it.id })
    }

    @Test fun progressHandlesUnknownTotalAndClamps() {
        assertNull(DownloadPresentation.progress(item("x", 1, total = null)))
        assertNull(DownloadPresentation.progress(item("x", 1, total = 0)))
        assertEquals(0.4f, DownloadPresentation.progress(item("x", 1))!!, 0.0001f)
        assertEquals(1f, DownloadPresentation.progress(item("x", 1, downloaded = 200))!!, 0.0001f)
        assertEquals(1f, DownloadPresentation.progress(item("x", 1, status = DownloadStatus.COMPLETED))!!, 0.0001f)
    }

    @Test fun progressDetailAndFormatting() {
        val running = item("x", 1, total = 1024L * 1024L, downloaded = 512L * 1024L)
        assertTrue(DownloadPresentation.detail(running).contains("下载中 50%"))
        assertTrue(DownloadPresentation.detail(running).contains("512.0 KB / 1.0 MB"))
        assertEquals("0 B", DownloadPresentation.formatBytes(0))
        assertEquals("1023 B", DownloadPresentation.formatBytes(1023))
        assertEquals("1.5 KB", DownloadPresentation.formatBytes(1536))
        assertEquals("1.00 GB", DownloadPresentation.formatBytes(1024L * 1024L * 1024L))
    }

    @Test fun canOpenOnlyCompletedWithFile() {
        assertFalse(DownloadPresentation.canOpen(item("x", 1)))
        assertTrue(
            DownloadPresentation.canOpen(
                item("x", 1, status = DownloadStatus.COMPLETED).copy(localUri = "file:/tmp/x"),
            ),
        )
        assertTrue(
            DownloadPresentation.canOpen(
                item("x", 1, status = DownloadStatus.COMPLETED).copy(systemDownloadId = 3),
            ),
        )
    }
}
