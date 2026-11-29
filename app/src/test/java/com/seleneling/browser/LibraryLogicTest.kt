package com.seleneling.browser

import com.seleneling.browser.data.Bookmark
import com.seleneling.browser.data.BookmarkGrouping
import com.seleneling.browser.data.HistoryEntry
import com.seleneling.browser.data.HistoryGrouping
import com.seleneling.browser.data.HistoryRanking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class LibraryLogicTest {
    private val zone = ZoneId.of("Asia/Shanghai")

    private fun at(year: Int, month: Int, day: Int, hour: Int = 12, minute: Int = 0): Long =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()

    @Test fun historyFilterMatchesTitleUrlAndKeepsOrder() {
        val entries = listOf(
            HistoryEntry("https://example.com/docs", "落月文档", 3),
            HistoryEntry("https://github.com/", "GitHub", 2),
            HistoryEntry("https://news.test/", "新闻", 1),
        )
        assertEquals(listOf("https://example.com/docs"), HistoryGrouping.filter(entries, "落月").map { it.url })
        assertEquals(listOf("https://github.com/"), HistoryGrouping.filter(entries, "GITHUB").map { it.url })
        assertEquals(listOf("https://news.test/"), HistoryGrouping.filter(entries, "news.test").map { it.url })
        assertEquals(entries, HistoryGrouping.filter(entries, "  "))
        assertTrue(HistoryGrouping.filter(entries, "不存在").isEmpty())
    }

    @Test fun historyGroupsTodayYesterdayAndEarlierDates() {
        val now = at(2026, 11, 11, 12)
        val entries = listOf(
            HistoryEntry("https://today.test/", "今天", at(2026, 11, 11, 9)),
            HistoryEntry("https://yesterday.test/", "昨天", at(2026, 11, 10, 23)),
            HistoryEntry("https://older.test/", "更早", at(2026, 11, 8, 18)),
            HistoryEntry("https://last-year.test/", "去年", at(2025, 11, 1, 8)),
        )
        val groups = HistoryGrouping.group(entries, now, zone)
        assertEquals(listOf("今天", "昨天", "11月8日", "2025年11月1日"), groups.map { it.label })
        assertEquals(listOf("https://today.test/"), groups[0].entries.map { it.url })
        assertEquals(listOf("https://yesterday.test/"), groups[1].entries.map { it.url })
        assertEquals(listOf("https://older.test/"), groups[2].entries.map { it.url })
    }

    @Test fun historyGroupSortsWithinDayAndIgnoresInvalidTimes() {
        val now = at(2026, 11, 11, 12)
        val entries = listOf(
            HistoryEntry("https://a.test/", "A", at(2026, 11, 11, 8)),
            HistoryEntry("https://b.test/", "B", at(2026, 11, 11, 10)),
            HistoryEntry("https://zero.test/", "Zero", 0),
        )
        val group = HistoryGrouping.group(entries, now, zone).single()
        assertEquals("今天", group.label)
        assertEquals(listOf("https://b.test/", "https://a.test/"), group.entries.map { it.url })
    }

    @Test fun bookmarkFilterMatchesTitleUrlAndFolder() {
        val items = listOf(
            Bookmark(1, "落月文档", "https://example.com/docs", folder = "工作"),
            Bookmark(2, "GitHub", "https://github.com/", folder = "代码"),
            Bookmark(3, "新闻", "https://news.test/"),
        )
        assertEquals(listOf(1L), BookmarkGrouping.filter(items, "落月").map { it.id })
        assertEquals(listOf(2L), BookmarkGrouping.filter(items, "github").map { it.id })
        assertEquals(listOf(1L), BookmarkGrouping.filter(items, "工作").map { it.id })
        assertEquals(items, BookmarkGrouping.filter(items, ""))
    }

    @Test fun bookmarkGroupsNormalizeFoldersAndPutUnfiledLast() {
        val items = listOf(
            Bookmark(1, "Zeta", "https://z.test/", folder = "Work"),
            Bookmark(2, "Alpha", "https://a.test/", folder = "Work", isFavorite = true),
            Bookmark(3, "Home", "https://h.test/"),
            Bookmark(4, "Beta", "https://b.test/", folder = "   "),
            Bookmark(5, "Moon", "https://m.test/", folder = " 个人 "),
        )
        val groups = BookmarkGrouping.group(items)
        assertEquals(listOf("Work", "个人", null), groups.map { it.folder })
        assertEquals(listOf(2L, 1L), groups[0].bookmarks.map { it.id })
        assertEquals(listOf(5L), groups[1].bookmarks.map { it.id })
        assertEquals(listOf(4L, 3L), groups[2].bookmarks.map { it.id })
        assertNull(groups[2].folder)
    }

    @Test fun bookmarkFoldersAreTrimmedDistinctAndSorted() {
        val items = listOf(
            Bookmark(1, "A", "https://a.test/", folder = " 工作 "),
            Bookmark(2, "B", "https://b.test/", folder = "代码"),
            Bookmark(3, "C", "https://c.test/", folder = "工作"),
            Bookmark(4, "D", "https://d.test/", folder = "  "),
            Bookmark(5, "E", "https://e.test/"),
        )
        assertEquals(listOf("代码", "工作"), BookmarkGrouping.folders(items))
    }

    @Test fun historySanitizeDedupesMergesAndCaps() {
        val entries = listOf(
            HistoryEntry(" https://a.test/ ", "旧标题", 2, 1),
            HistoryEntry("https://b.test/", "B", 3, 2),
            HistoryEntry("https://a.test/", "新标题", 4, 3),
            HistoryEntry("   ", "空网址", 5, 1),
            HistoryEntry("https://c.test/", "C", 1, 1),
        )
        val out = HistoryRanking.sanitize(entries, cap = 10)
        assertEquals(listOf("https://a.test/", "https://b.test/", "https://c.test/"), out.map { it.url })
        assertEquals("新标题", out[0].title)
        assertEquals(4L, out[0].lastVisitedAt)
        assertEquals(4, out[0].visitCount)
        assertEquals(listOf("https://a.test/", "https://b.test/"), HistoryRanking.sanitize(entries, cap = 2).map { it.url })
    }

    @Test fun recordVisitRespectsCustomCapAndDedupes() {
        var list = emptyList<HistoryEntry>()
        for (i in 1..10) list = HistoryRanking.recordVisit(list, "https://a.test/", "A $i", i.toLong(), cap = 5)
        assertEquals(1, list.size)
        assertEquals(10, list.first().visitCount)
        for (i in 1..10) list = HistoryRanking.recordVisit(list, "https://b$i.test/", "B$i", (100 + i).toLong(), cap = 5)
        assertEquals(5, list.size)
        assertEquals("https://b10.test/", list.first().url)
        assertEquals(HistoryRanking.DEFAULT_CAP, 5000)
    }
}
