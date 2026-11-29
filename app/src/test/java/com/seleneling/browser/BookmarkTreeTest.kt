package com.seleneling.browser

import com.seleneling.browser.data.Bookmark
import com.seleneling.browser.data.BookmarkFolder
import com.seleneling.browser.data.BookmarkTree
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class BookmarkTreeTest {
    private fun bookmark(id: Long, title: String, folder: String? = null, folderId: Long? = null) =
        Bookmark(id = id, title = title, url = "https://$id.test/", folder = folder, folderId = folderId)

    private fun folder(id: Long, name: String, parentId: Long? = null, created: Long = 0) =
        BookmarkFolder(id = id, name = name, parentId = parentId, createdAt = created)

    @Test fun migrateLegacyMovesSingleLevelFoldersBeneathRoot() {
        val bookmarks = listOf(
            bookmark(1, "A", folder = " 工作 "),
            bookmark(2, "B"),
            bookmark(3, "C", folder = "   "),
        )
        val (out, folders) = BookmarkTree.migrateLegacy(bookmarks, emptyList(), now = 100)

        assertEquals(listOf(folder(1, "工作", created = 100)), folders)
        assertEquals(1L, out[0].folderId)
        assertNull(out[0].folder)
        assertNull(out[1].folderId)
        assertNull(out[1].folder)
        assertNull(out[2].folderId)
        assertNull(out[2].folder)
    }

    @Test fun migrationMergesNamesIgnoringCaseAndReusesExistingRootFolder() {
        val existing = listOf(
            folder(5, "WORK"),
            folder(6, "work", parentId = 5), // 非根目录同名文件夹不应复用
        )
        val bookmarks = listOf(
            bookmark(1, "A", folder = " work "),
            bookmark(2, "B", folder = "Work"),
            bookmark(3, "C", folder = "wOrK"),
        )
        val (out, folders) = BookmarkTree.migrateLegacy(bookmarks, existing, now = 10)

        assertEquals(existing, folders)
        assertEquals(listOf(5L, 5L, 5L), out.map { it.folderId })
    }

    @Test fun migrationStartsNewIdsAfterMaximumAndIsIdempotent() {
        val existing = listOf(folder(10, "Old"), folder(2, "Nested", parentId = 10))
        val bookmarks = listOf(
            bookmark(1, "Root"),
            bookmark(2, "New", folder = "新文件夹"),
        )
        val first = BookmarkTree.migrateLegacy(bookmarks, existing, now = 50)
        assertEquals(11L, first.second.last().id)
        assertEquals(11L, first.first[1].folderId)
        assertEquals(1L, first.first[0].id) // 根书签不变

        val second = BookmarkTree.migrateLegacy(first.first, first.second, now = 999)
        assertEquals(first.first, second.first)
        assertEquals(first.second, second.second)
        assertEquals(50L, second.second.last().createdAt)
    }

    @Test fun sanitizeFixesMissingParentsAndNormalizesNames() {
        val bookmarks = listOf(bookmark(1, "Lost", folderId = 42), bookmark(2, "Kept", folderId = 3))
        val folders = listOf(
            folder(1, "  A  ", parentId = 99),
            folder(2, "   "),
            folder(3, "B", parentId = 2),
        )
        val (out, cleaned) = BookmarkTree.sanitize(bookmarks, folders)

        assertEquals("A", cleaned[0].name)
        assertNull(cleaned[0].parentId)
        assertEquals(BookmarkTree.UNNAMED, cleaned[1].name)
        assertEquals(2L, cleaned[2].parentId)
        assertNull(out[0].folderId)
        assertEquals(3L, out[1].folderId)
    }

    @Test fun sanitizeBreaksEveryCycleAtSmallestId() {
        val folders = listOf(
            folder(5, "E", parentId = 7),
            folder(7, "G", parentId = 5),
            folder(3, "Self", parentId = 3),
            folder(4, "D", parentId = 7),
        )
        val (_, cleaned) = BookmarkTree.sanitize(emptyList(), folders)
        val byId = cleaned.associateBy { it.id }

        assertNull(byId.getValue(5).parentId)
        assertEquals(5L, byId.getValue(7).parentId)
        assertNull(byId.getValue(3).parentId)
        assertEquals(7L, byId.getValue(4).parentId)
        assertEquals(listOf("E"), BookmarkTree.path(cleaned, 5).map { it.name })
    }

    @Test fun childrenPathFlattenAndDescendantsFollowTree() {
        val folders = listOf(
            folder(1, "Work"),
            folder(2, "alpha"),
            folder(5, "Personal"),
            folder(3, "Projects", parentId = 1),
            folder(4, "Archive", parentId = 1),
            folder(6, "Moon", parentId = 3),
        )

        assertEquals(listOf("Archive", "Projects"), BookmarkTree.children(folders, 1).map { it.name })
        assertEquals(
            listOf("Work", "Projects", "Moon"),
            BookmarkTree.path(folders, 6).map { it.name },
        )
        assertEquals(emptyList<BookmarkFolder>(), BookmarkTree.path(folders, null))
        assertEquals(emptyList<BookmarkFolder>(), BookmarkTree.path(folders, 99))
        assertEquals(setOf(3L, 4L, 6L), BookmarkTree.descendantIds(folders, 1))
        assertEquals(setOf(1L, 2L, 5L, 3L, 4L, 6L), BookmarkTree.descendantIds(folders, null))

        assertEquals(
            listOf(
                "alpha" to 0,
                "Personal" to 0,
                "Work" to 0,
                "Archive" to 1,
                "Projects" to 1,
                "Moon" to 2,
            ),
            BookmarkTree.flatten(folders).map { it.first.name to it.second },
        )
    }

    @Test fun itemCountAndBookmarksInAreScopedToDirectChildren() {
        val folders = listOf(
            folder(1, "Work"),
            folder(3, "Projects", parentId = 1),
            folder(4, "Archive", parentId = 1),
            folder(6, "Moon", parentId = 3),
        )
        val bookmarks = listOf(
            bookmark(1, "Zeta", folderId = 3),
            bookmark(2, "Alpha", folderId = 3).copy(isFavorite = true),
            bookmark(3, "Work item", folderId = 1),
            bookmark(4, "Root item"),
        )

        assertEquals(listOf(2L, 1L), BookmarkTree.bookmarksIn(bookmarks, 3).map { it.id })
        assertEquals(3, BookmarkTree.itemCount(bookmarks, folders, 3)) // 1 子文件夹 + 2 书签
        assertEquals(2, BookmarkTree.itemCount(bookmarks, folders, null)) // 1 根文件夹 + 1 书签
    }

    @Test fun canMoveFolderRejectsSelfDescendantAndMissingTargets() {
        val folders = listOf(
            folder(1, "Root"),
            folder(2, "Child", parentId = 1),
            folder(3, "Grandchild", parentId = 2),
            folder(4, "Sibling"),
        )

        assertFalse(BookmarkTree.canMoveFolder(folders, 1, 1))
        assertFalse(BookmarkTree.canMoveFolder(folders, 1, 2))
        assertFalse(BookmarkTree.canMoveFolder(folders, 1, 3))
        assertTrue(BookmarkTree.canMoveFolder(folders, 1, 4))
        assertTrue(BookmarkTree.canMoveFolder(folders, 1, null))
        assertTrue(BookmarkTree.canMoveFolder(folders, 2, null))
        assertFalse(BookmarkTree.canMoveFolder(folders, 1, 99))
        assertFalse(BookmarkTree.canMoveFolder(folders, 99, null))

        val moved = BookmarkTree.moveFolder(folders, 2, 4)
        assertEquals(4L, moved.first { it.id == 2L }.parentId)
        assertSame(folders, BookmarkTree.moveFolder(folders, 1, 3))
    }

    @Test fun moveBookmarkMovesAndClearsLegacyField() {
        val bookmarks = listOf(
            bookmark(1, "A", folder = "旧文件夹", folderId = 1),
            bookmark(2, "B"),
        )
        val moved = BookmarkTree.moveBookmark(bookmarks, 1, 2)
        assertEquals(2L, moved.first { it.id == 1L }.folderId)
        assertNull(moved.first { it.id == 1L }.folder)

        assertSame(bookmarks, BookmarkTree.moveBookmark(bookmarks, 99, 2))
    }

    @Test fun validateAndRenameHandleBlankDuplicatesAndCaseOnlyChange() {
        val folders = listOf(
            folder(1, "Work"),
            folder(2, "Life"),
            folder(3, "Work", parentId = 1),
        )

        assertEquals(BookmarkTree.NameResult.Ok("工作"), BookmarkTree.validateFolderName(folders, null, " 工作 "))
        assertEquals(BookmarkTree.NameResult.Blank, BookmarkTree.validateFolderName(folders, null, "  "))
        assertEquals(BookmarkTree.NameResult.Duplicate, BookmarkTree.validateFolderName(folders, null, "WORK"))
        assertEquals(
            BookmarkTree.NameResult.Ok("work"),
            BookmarkTree.validateFolderName(folders, null, "work", excludeId = 1),
        )
        assertEquals(BookmarkTree.NameResult.Duplicate, BookmarkTree.validateFolderName(folders, 1, "work"))

        assertEquals("work", BookmarkTree.renameFolder(folders, 1, " work ").first { it.id == 1L }.name)
        assertEquals(folders, BookmarkTree.renameFolder(folders, 1, "LIFE"))
        assertEquals(folders, BookmarkTree.renameFolder(folders, 1, "  "))
        assertEquals(folders, BookmarkTree.renameFolder(folders, 99, "Other"))
    }

    @Test fun createFolderAndFolderIdForNameWorkOnRoot() {
        val folders = listOf(folder(7, "Work"), folder(9, "Child", parentId = 7))

        val (createdList, created) = BookmarkTree.createFolder(folders, " New ", null, now = 100)
        assertEquals(folder(10, "New", created = 100), created)
        assertEquals(created, createdList.last())

        assertEquals(folders to null, BookmarkTree.createFolder(folders, " work ", null, now = 100))
        assertEquals(folders to null, BookmarkTree.createFolder(folders, "   ", null, now = 100))
        assertEquals(folders to null, BookmarkTree.createFolder(folders, "Kids", 99, now = 100))
        assertEquals(7L, BookmarkTree.folderIdForName(folders, " work "))
        assertNull(BookmarkTree.folderIdForName(folders, "missing"))
        assertNull(BookmarkTree.folderIdForName(folders, "Child")) // 只找根目录
    }

    @Test fun deleteFolderMovesBookmarksAndChildFoldersToParent() {
        val folders = listOf(
            folder(1, "Work"),
            folder(2, "Projects", parentId = 1),
            folder(3, "Deep", parentId = 2),
        )
        val bookmarks = listOf(
            bookmark(1, "At work", folderId = 1),
            bookmark(2, "At projects", folderId = 2),
            bookmark(3, "Deep item", folderId = 3),
        )

        val (outBookmarks, outFolders) = BookmarkTree.deleteFolder(bookmarks, folders, 2)
        assertEquals(listOf(1L, 3L), outFolders.map { it.id })
        assertEquals(1L, outFolders.first { it.id == 3L }.parentId)
        assertEquals(1L, outBookmarks.first { it.id == 2L }.folderId)
        assertNull(outBookmarks.first { it.id == 2L }.folder)
        assertEquals(3L, outBookmarks.first { it.id == 3L }.folderId)
        assertEquals(3, outBookmarks.size)
    }

    @Test fun deleteRootFolderMovesEverythingToRoot() {
        val folders = listOf(
            folder(1, "Work"),
            folder(2, "Projects", parentId = 1),
            folder(3, "Deep", parentId = 2),
        )
        val bookmarks = listOf(bookmark(1, "At work", folderId = 1))

        val (outBookmarks, outFolders) = BookmarkTree.deleteFolder(bookmarks, folders, 1)
        assertNull(outFolders.first { it.id == 2L }.parentId)
        assertEquals(2L, outFolders.first { it.id == 3L }.parentId)
        assertNull(outBookmarks.single().folderId)
    }

    @Test fun deleteFolderRenamesCollidingMovedFoldersWithSuffixes() {
        val folders = listOf(
            folder(1, "Work"), // 被删
            folder(2, "Work"), // 根目录已有同名
            folder(3, "Work", parentId = 1), // 上移
            folder(4, "Work", parentId = 1), // 上移
        )
        val (_, outFolders) = BookmarkTree.deleteFolder(emptyList(), folders, 1)
        val rootNames = outFolders.filter { it.parentId == null }.map { it.name }

        assertEquals(listOf("Work", "Work (2)", "Work (3)"), rootNames)
        assertTrue(outFolders.none { it.id == 1L })
    }

    @Test fun deleteMissingFolderReturnsInputs() {
        val bookmarks = listOf(bookmark(1, "A"))
        val folders = listOf(folder(1, "Work"))
        val (outBookmarks, outFolders) = BookmarkTree.deleteFolder(bookmarks, folders, 99)
        assertSame(bookmarks, outBookmarks)
        assertSame(folders, outFolders)
    }
}
