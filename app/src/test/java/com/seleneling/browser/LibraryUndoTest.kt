package com.seleneling.browser

import com.seleneling.browser.data.Bookmark
import com.seleneling.browser.data.HistoryEntry
import com.seleneling.browser.data.PrefsBookmarkRepository
import com.seleneling.browser.data.PrefsHistoryRepository
import com.seleneling.browser.data.UndoList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LibraryUndoTest {
    private fun prefs(name: String) = RuntimeEnvironment.getApplication().getSharedPreferences(name, 0)

    @Test fun undoListRestoresPositionAndMerges() {
        val (rest, removed) = UndoList.remove(listOf("a", "b", "c")) { it == "b" }!!
        assertEquals(listOf("a", "c"), rest)
        assertEquals(listOf("a", "b", "c"), UndoList.restore(rest, removed, key = { it }))
        assertNull(UndoList.remove(listOf("a")) { it == "z" })
        val old = HistoryEntry("https://a.test", "旧标题", lastVisitedAt = 100, visitCount = 5)
        val again = HistoryEntry("https://a.test", "", lastVisitedAt = 200, visitCount = 1)
        assertEquals(HistoryEntry("https://a.test", "旧标题", 200, 6), UndoList.mergeHistory(old, again))
    }

    @Test fun bookmarkUndoRestoresEverything() {
        val p = prefs("undo_bm")
        val repo = PrefsBookmarkRepository(p)
        val target = repo.add("落月文档", "https://docs.test/", favorite = true, folder = "工作")
        repo.update(target.copy(tileColor = 0xFF245BC6, tileLabel = "落"))
        repo.add("另一个", "https://other.test/")
        val before = repo.bookmarks.value
        val snapshot = before.first { it.id == target.id }

        val removed = repo.removeForUndo(target.id)!!
        assertEquals(before.size - 1, repo.bookmarks.value.size)
        repo.restore(removed)
        assertEquals(before, repo.bookmarks.value) // 同 id、同位置，文件夹/收藏/图块/创建时间一致
        val back: Bookmark = repo.bookmarks.value.first { it.id == target.id }
        assertEquals(snapshot, back)
        // 文件夹改为以 folderId 为准（旧 folder 字符串迁移后为 null）
        assertEquals("工作", repo.folders.value.first { it.id == back.folderId }.name)
        assertEquals(before, PrefsBookmarkRepository(p).bookmarks.value) // 磁盘也写回了
        assertNull(repo.removeForUndo(-1))
    }

    @Test fun bookmarkUndoRestoresIntoNestedFolder() {
        val p = prefs("undo_bm_nested")
        val repo = PrefsBookmarkRepository(p)
        val work = repo.createFolder("工作", null)!!
        val project = repo.createFolder("项目", work.id)!!
        val target = repo.add("落月更新日志", "https://changelog.test/")
        repo.moveBookmark(target.id, project.id)
        val before = repo.bookmarks.value

        val removed = repo.removeForUndo(target.id)!!
        repo.restore(removed)
        assertEquals(before, repo.bookmarks.value)
        assertEquals(project.id, repo.bookmarks.value.first { it.id == target.id }.folderId)

        // 撤销前所在文件夹被删（内容上移）：放回时文件夹已不存在 → 回到根目录，而不是指向空文件夹
        val again = repo.removeForUndo(target.id)!!
        repo.deleteFolder(project.id)
        repo.restore(again)
        assertNull(repo.bookmarks.value.first { it.id == target.id }.folderId)
        assertEquals(repo.bookmarks.value, PrefsBookmarkRepository(p).bookmarks.value)
    }

    @Test fun historyUndoRestoresTimestampsAndCounts() {
        val p = prefs("undo_hist")
        val repo = PrefsHistoryRepository(p)
        repo.record("https://a.test/", "A", now = 1_000)
        repo.record("https://b.test/", "B", now = 2_000)
        repo.record("https://b.test/", "B", now = 3_000)
        repo.record("https://c.test/", "C", now = 4_000)
        val before = repo.entries.value
        val removed = repo.removeForUndo("https://b.test/")!!
        assertEquals(listOf("https://c.test/", "https://a.test/"), repo.entries.value.map { it.url })
        repo.restore(removed)
        assertEquals(before, repo.entries.value)
        assertEquals(HistoryEntry("https://b.test/", "B", 3_000, 2), repo.entries.value[1])
        assertEquals(before, PrefsHistoryRepository(p).entries.value)

        // 撤销前又访问了同一网址：合并访问次数，保留较新的时间
        val again = repo.removeForUndo("https://a.test/")!!
        repo.record("https://a.test/", "A2", now = 9_000)
        repo.restore(again)
        val merged = repo.entries.value.first { it.url == "https://a.test/" }
        assertEquals(2, merged.visitCount)
        assertEquals(9_000, merged.lastVisitedAt)
        assertEquals(1, repo.entries.value.count { it.url == "https://a.test/" })
    }
}
