package com.seleneling.browser

import com.seleneling.browser.data.Bookmark
import com.seleneling.browser.data.BookmarkFolder
import com.seleneling.browser.data.BookmarkGrouping
import com.seleneling.browser.data.HistoryEntry
import com.seleneling.browser.data.HistoryGrouping
import com.seleneling.browser.data.PinyinMatcher
import com.seleneling.browser.data.SuggestionEngine
import com.seleneling.browser.data.SuggestionKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PinyinMatcherTest {
    @Test fun syllableOfHandlesChineseOnly() {
        assertEquals("zhong", PinyinMatcher.syllableOf('中'))
        assertEquals("luo", PinyinMatcher.syllableOf('落'))
        assertEquals("lv", PinyinMatcher.syllableOf('绿'))
        assertNull(PinyinMatcher.syllableOf('A'))
        assertNull(PinyinMatcher.syllableOf('1'))
    }

    @Test fun luoyueMatchesFullInitialsCaseAndPrefixes() {
        for (query in listOf("luoyue", "ly", "LY", "LuoYue", "luoy", "lyue", "luoyu")) {
            assertTrue("query=$query", PinyinMatcher.matches("落月", query))
        }
        for (query in listOf("落", "月")) {
            assertTrue("query=$query", PinyinMatcher.matches("落月", query))
        }
        assertFalse(PinyinMatcher.matches("落月", "uoyue"))
        assertFalse(PinyinMatcher.matches("落月", "lx"))
    }

    @Test fun mixedChineseAndSpacesMatch() {
        assertTrue(PinyinMatcher.matches("落月开发文档", "kfwd"))
        assertTrue(PinyinMatcher.matches("落月开发文档", "kaifa"))
        assertTrue(PinyinMatcher.matches("落月开发文档", "ly kf"))
        assertTrue(PinyinMatcher.matches("落 月 开 发 文 档", "luoyuekaifa"))
        assertTrue(PinyinMatcher.matches("落月开发文档", "luoyue"))
    }

    @Test fun mixedLatinAndChineseTextMatch() {
        val text = "GitHub 主页"
        for (query in listOf("git", "zhuye", "zy", "githubzy", "githubzhuye")) {
            assertTrue("query=$query", PinyinMatcher.matches(text, query))
        }
        assertFalse(PinyinMatcher.matches(text, "githubzhang"))
        assertTrue(PinyinMatcher.matches("GitHub主页", "GitHub主页"))
    }

    @Test fun emptyAndBlankQueryMatchEverything() {
        assertTrue(PinyinMatcher.matches("落月", ""))
        assertTrue(PinyinMatcher.matches("落月", "   "))
        assertTrue(PinyinMatcher.matches("", ""))
        assertFalse(PinyinMatcher.matches("", "ly"))
        assertTrue(PinyinMatcher.matchesAny("ly", "落月", null))
        assertFalse(PinyinMatcher.matchesAny("zz", "落月", null))
    }

    @Test fun historyFilterUsesTitlePinyinAndUrlSubstring() {
        val entries = listOf(
            HistoryEntry("https://example.com/docs", "落月文档", 3),
            HistoryEntry("https://news.test/", "新闻", 2),
        )
        assertEquals(listOf("https://example.com/docs"), HistoryGrouping.filter(entries, "luoyue").map { it.url })
        assertEquals(listOf("https://example.com/docs"), HistoryGrouping.filter(entries, "ly").map { it.url })
        assertEquals(listOf("https://news.test/"), HistoryGrouping.filter(entries, "news.test").map { it.url })
        assertTrue(HistoryGrouping.filter(entries, "不存在").isEmpty())
    }

    @Test fun bookmarkFilterUsesTitleAndLegacyFolderPinyin() {
        val items = listOf(
            Bookmark(1, "落月开发文档", "https://example.com/docs", folder = "工作"),
            Bookmark(2, "GitHub", "https://github.com/", folder = "代码"),
        )
        assertEquals(listOf(1L), BookmarkGrouping.filter(items, "kaifa").map { it.id })
        assertEquals(listOf(1L), BookmarkGrouping.filter(items, "gongzuo").map { it.id })
        assertEquals(listOf(2L), BookmarkGrouping.filter(items, "github").map { it.id })
    }

    @Test fun bookmarkSearchMatchesFolderNamesAndReturnsPathText() {
        val folders = listOf(
            BookmarkFolder(1, "工作"),
            BookmarkFolder(2, "项目", parentId = 1),
            BookmarkFolder(3, "个人"),
        )
        val bookmarks = listOf(
            Bookmark(1, "文档", "https://docs.test/", folderId = 2),
            Bookmark(2, "随记", "https://note.test/", folderId = 1),
            Bookmark(3, "GitHub", "https://github.com/", folderId = null),
            Bookmark(4, "相册", "https://photo.test/", folderId = 3),
        )

        // 文件夹名命中时，子孙里的书签也算命中。
        val byFolder = BookmarkGrouping.search(bookmarks, folders, "gongzuo")
        assertEquals(listOf(1L, 2L), byFolder.map { it.bookmark.id })
        assertEquals("工作 › 项目", byFolder[0].folderPath)
        assertEquals("工作", byFolder[1].folderPath)

        val byChildFolder = BookmarkGrouping.search(bookmarks, folders, "xm")
        assertEquals(listOf(1L), byChildFolder.map { it.bookmark.id })

        val byTitle = BookmarkGrouping.search(bookmarks, folders, "xiangce")
        assertEquals(listOf(4L), byTitle.map { it.bookmark.id })
        assertEquals("个人", byTitle.single().folderPath)

        val all = BookmarkGrouping.search(bookmarks, folders, "")
        assertEquals(4, all.size)
        assertEquals("", all.first { it.bookmark.id == 3L }.folderPath)
        assertEquals(listOf(3L), BookmarkGrouping.search(bookmarks, folders, "github").map { it.bookmark.id })
    }

    @Test fun suggestionsFindChineseTitlesByPinyin() {
        val history = listOf(HistoryEntry("https://example.com/docs", "落月浏览器", 1L, 3))
        val bookmarks = listOf(Bookmark(1, "落月开发文档", "https://dev.example.com"))
        val out = SuggestionEngine.suggest("ly", history, bookmarks)

        assertEquals(
            listOf(SuggestionKind.SEARCH, SuggestionKind.HISTORY, SuggestionKind.BOOKMARK),
            out.map { it.kind },
        )
        assertEquals("https://example.com/docs", out[1].target)
        assertEquals("https://dev.example.com", out[2].target)
    }
}
