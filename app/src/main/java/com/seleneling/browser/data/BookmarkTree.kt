package com.seleneling.browser.data

import java.util.Locale

/**
 * 书签文件夹树的纯逻辑（不依赖 Android），供仓库与界面共用。
 *
 * 约定：
 * - 根目录「书签」用 `parentId = null` / `folderId = null` 表示；
 * - 文件夹名已去首尾空格，空白名统一为 [UNNAMED]；
 * - 所有“非法移动”都原样返回输入，不抛异常；
 * - [migrateLegacy]、[sanitize] 返回新的 bookmarks/folders（未变化时返回原列表引用）。
 */
object BookmarkTree {
    const val UNNAMED = "未命名文件夹"

    /** 文件夹名校验结果。[Ok] 里是去掉首尾空格后的名字。 */
    sealed class NameResult {
        data class Ok(val name: String) : NameResult()
        data object Blank : NameResult()
        data object Duplicate : NameResult()
    }

    /**
     * 把旧书签的 [Bookmark.folder] 字符串迁移成根目录下的真实文件夹。
     *
     * 同名（去首尾空格、忽略大小写）合并；已存在的根文件夹直接复用，否则从现有最大
     * folder id + 1 开始新建。迁移后 [Bookmark.folder] 置 null、[Bookmark.folderId] 指向文件夹。
     * 幂等：再次调用不会改变结果。
     */
    fun migrateLegacy(
        bookmarks: List<Bookmark>,
        folders: List<BookmarkFolder>,
        now: Long,
    ): Pair<List<Bookmark>, List<BookmarkFolder>> {
        if (bookmarks.none { it.folder != null }) {
            return bookmarks to folders
        }

        val resultFolders = folders.toMutableList()
        var nextFolderId = (folders.maxOfOrNull { it.id } ?: 0L) + 1
        val rootIdByName = HashMap<String, Long>()
        folders.filter { it.parentId == null }
            .sortedBy { it.id }
            .forEach { rootIdByName.putIfAbsent(normalizeName(it.name), it.id) }

        val resultBookmarks = bookmarks.map { bookmark ->
            when {
                bookmark.folder == null -> bookmark
                // 已有 folderId 或旧 folder 为空白：只把旧字段清掉，不再新建文件夹。
                bookmark.folderId != null || bookmark.folder.isBlank() -> bookmark.copy(folder = null)
                else -> {
                    val name = bookmark.folder.trim()
                    val key = normalizeName(name)
                    val folderId = rootIdByName[key] ?: run {
                        val id = nextFolderId++
                        resultFolders += BookmarkFolder(id, name, parentId = null, createdAt = now)
                        rootIdByName[key] = id
                        id
                    }
                    bookmark.copy(folderId = folderId, folder = null)
                }
            }
        }
        return resultBookmarks to resultFolders
    }

    /**
     * 修正载入的数据：
     * - 指向不存在文件夹的 [Bookmark.folderId] → null（根目录）；
     * - 指向不存在父文件夹的 [BookmarkFolder.parentId] → null；
     * - 成环的 parent 链，把环里 id 最小的节点 parentId 改 null 断环；
     * - 文件夹名去首尾空格，空名改成 [UNNAMED]。
     */
    fun sanitize(
        bookmarks: List<Bookmark>,
        folders: List<BookmarkFolder>,
    ): Pair<List<Bookmark>, List<BookmarkFolder>> {
        val existingIds = folders.map { it.id }.toSet()
        val byId = folders.associateBy { it.id }.toMutableMap()
        folders.forEach { folder ->
            val clean = folder.copy(
                name = folder.name.trim().ifBlank { UNNAMED },
                parentId = folder.parentId?.takeIf { it in existingIds },
            )
            byId[folder.id] = clean
        }

        // 功能图里每个连通分量最多一个环；每次断掉 id 最小的环，直到无环。
        while (true) {
            val cycle = findCycle(byId) ?: break
            val smallest = cycle.min()
            val node = byId[smallest] ?: break
            byId[smallest] = node.copy(parentId = null)
        }

        val cleanFolders = folders.map { byId[it.id] ?: it }
        val validFolderIds = cleanFolders.map { it.id }.toSet()
        val cleanBookmarks = bookmarks.map { bookmark ->
            if (bookmark.folderId != null && bookmark.folderId !in validFolderIds) {
                bookmark.copy(folderId = null)
            } else {
                bookmark
            }
        }
        return cleanBookmarks to cleanFolders
    }

    /** 某个父目录下的直接子文件夹，按名字（忽略大小写）排序。 */
    fun children(folders: List<BookmarkFolder>, parentId: Long?): List<BookmarkFolder> =
        folders.filter { it.parentId == parentId }
            .sortedWith(compareBy({ normalizeName(it.name) }, { it.id }))

    /** 某文件夹里的直接书签：收藏优先，再按标题（忽略大小写）。 */
    fun bookmarksIn(bookmarks: List<Bookmark>, folderId: Long?): List<Bookmark> =
        bookmarks.filter { it.folderId == folderId }
            .sortedWith(
                compareByDescending<Bookmark> { it.isFavorite }
                    .thenBy { it.title.lowercase(Locale.ROOT) }
                    .thenBy { it.id },
            )

    /**
     * 从根到 [folderId] 的文件夹链（面包屑）。遇缺失父节点或环时安全终止；
     * 传入 null 返回空列表。
     */
    fun path(folders: List<BookmarkFolder>, folderId: Long?): List<BookmarkFolder> {
        if (folderId == null) return emptyList()
        val byId = folders.associateBy { it.id }
        val collected = ArrayList<BookmarkFolder>()
        val visited = HashSet<Long>()
        var current: Long? = folderId
        while (current != null && visited.add(current)) {
            val folder = byId[current] ?: break
            collected += folder
            current = folder.parentId
        }
        return collected.asReversed()
    }

    /** [folderId] 的所有子孙文件夹 id（不含自己）；成环/缺失时安全终止。 */
    fun descendantIds(folders: List<BookmarkFolder>, folderId: Long?): Set<Long> {
        val result = LinkedHashSet<Long>()
        val visited = HashSet<Long>()
        if (folderId != null) visited += folderId
        val queue = ArrayDeque<Long>()
        folders.forEach { folder ->
            if (folder.parentId == folderId && visited.add(folder.id)) {
                result += folder.id
                queue += folder.id
            }
        }
        while (queue.isNotEmpty()) {
            val parent = queue.removeFirst()
            folders.forEach { folder ->
                if (folder.parentId == parent && visited.add(folder.id)) {
                    result += folder.id
                    queue += folder.id
                }
            }
        }
        return result
    }

    /** 直接子文件夹数 + 直接书签数（不含子孙里的内容）。 */
    fun itemCount(bookmarks: List<Bookmark>, folders: List<BookmarkFolder>, folderId: Long?): Int =
        folders.count { it.parentId == folderId } + bookmarks.count { it.folderId == folderId }

    /**
     * 深度优先展开整棵树，附带深度（根下为 0），同级按名字（忽略大小写）排序。
     * 供「移动到」选择器缩进显示；缺失父节点的孤儿或环不会无限递归。
     */
    fun flatten(folders: List<BookmarkFolder>): List<Pair<BookmarkFolder, Int>> {
        val result = ArrayList<Pair<BookmarkFolder, Int>>()
        val visited = HashSet<Long>()
        fun visit(parentId: Long?, depth: Int) {
            children(folders, parentId).forEach { folder ->
                if (visited.add(folder.id)) {
                    result += folder to depth
                    visit(folder.id, depth + 1)
                }
            }
        }
        visit(null, 0)
        return result
    }

    /**
     * 能否把 [folderId] 移到 [targetParentId] 下。
     * 不能移进自己或自己的后代；根（null）总是允许；文件夹或目标不存在返回 false。
     */
    fun canMoveFolder(folders: List<BookmarkFolder>, folderId: Long, targetParentId: Long?): Boolean {
        if (folders.none { it.id == folderId }) return false
        if (targetParentId == folderId) return false
        if (targetParentId != null) {
            if (folders.none { it.id == targetParentId }) return false
            if (targetParentId in descendantIds(folders, folderId)) return false
        }
        return true
    }

    /** 非法移动原样返回；成功时只改目标文件夹的 parentId。 */
    fun moveFolder(
        folders: List<BookmarkFolder>,
        folderId: Long,
        targetParentId: Long?,
    ): List<BookmarkFolder> {
        if (!canMoveFolder(folders, folderId, targetParentId)) return folders
        return folders.map { if (it.id == folderId) it.copy(parentId = targetParentId) else it }
    }

    /**
     * 把书签移到 [targetFolderId]（null = 根）。书签不存在时原样返回。
     * 目标文件夹是否存在由仓库先校验；这里只负责结构移动并清掉旧 [Bookmark.folder]。
     */
    fun moveBookmark(
        bookmarks: List<Bookmark>,
        bookmarkId: Long,
        targetFolderId: Long?,
    ): List<Bookmark> {
        if (bookmarks.none { it.id == bookmarkId }) return bookmarks
        return bookmarks.map {
            if (it.id == bookmarkId) it.copy(folderId = targetFolderId, folder = null) else it
        }
    }

    /**
     * 校验同一父目录下的文件夹名：去首尾空格后不能为空，忽略大小写不能重名。
     * 重命名时用 [excludeId] 排除自己（所以只改大小写是允许的）。
     */
    fun validateFolderName(
        folders: List<BookmarkFolder>,
        parentId: Long?,
        name: String,
        excludeId: Long? = null,
    ): NameResult {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return NameResult.Blank
        val key = normalizeName(trimmed)
        val duplicate = folders.any {
            it.id != excludeId && it.parentId == parentId && normalizeName(it.name) == key
        }
        return if (duplicate) NameResult.Duplicate else NameResult.Ok(trimmed)
    }

    /**
     * 新建文件夹，返回新的文件夹列表和新建的文件夹（名字非法或父目录不存在时后者为 null）。
     * id 从现有最大 id + 1 开始。
     */
    fun createFolder(
        folders: List<BookmarkFolder>,
        name: String,
        parentId: Long?,
        now: Long,
    ): Pair<List<BookmarkFolder>, BookmarkFolder?> {
        if (parentId != null && folders.none { it.id == parentId }) return folders to null
        val checked = validateFolderName(folders, parentId, name)
        if (checked !is NameResult.Ok) return folders to null
        val folder = BookmarkFolder(
            id = (folders.maxOfOrNull { it.id } ?: 0L) + 1,
            name = checked.name,
            parentId = parentId,
            createdAt = now,
        )
        return (folders + folder) to folder
    }

    /** 重命名。名字非法/重名/文件夹不存在时原样返回。 */
    fun renameFolder(
        folders: List<BookmarkFolder>,
        id: Long,
        name: String,
    ): List<BookmarkFolder> {
        val folder = folders.firstOrNull { it.id == id } ?: return folders
        val checked = validateFolderName(folders, folder.parentId, name, excludeId = id)
        if (checked !is NameResult.Ok) return folders
        if (folder.name == checked.name) return folders
        return folders.map { if (it.id == id) it.copy(name = checked.name) else it }
    }

    /**
     * 删除文件夹。**不删除书签**：
     * - 其中的直接书签上移到被删文件夹的父目录（删除根下文件夹时回到根目录）；
     * - 直接子文件夹也上移到父目录，里面的内容随之保留；
     * - 上移若造成同级重名，给上移的文件夹追加「 (2)」「 (3)」…直到不重名。
     *
     * 这是有意选择：Safari 删除文件夹会连同内容一起删，这里选择更安全的上移，
     * 避免误删用户收藏。文件夹不存在时原样返回。
     */
    fun deleteFolder(
        bookmarks: List<Bookmark>,
        folders: List<BookmarkFolder>,
        folderId: Long,
    ): Pair<List<Bookmark>, List<BookmarkFolder>> {
        val target = folders.firstOrNull { it.id == folderId } ?: return bookmarks to folders
        val newParentId = target.parentId
        val movedFolderIds = folders
            .filter { it.parentId == folderId && it.id != folderId }
            .map { it.id }
            .toSet()

        val movedFolders = folders
            .filter { it.id != folderId }
            .map { if (it.id in movedFolderIds) it.copy(parentId = newParentId) else it }

        val resultFolders = resolveNameCollisions(movedFolders, movedFolderIds, newParentId)
        val resultBookmarks = bookmarks.map { bookmark ->
            if (bookmark.folderId == folderId) {
                bookmark.copy(folderId = newParentId, folder = null)
            } else {
                bookmark
            }
        }
        return resultBookmarks to resultFolders
    }

    /** 供旧接口 `add(..., folder: String?)` 用：根目录下按名字（忽略大小写）找文件夹。 */
    fun folderIdForName(folders: List<BookmarkFolder>, name: String): Long? {
        val key = name.trim().ifBlank { return null }.let(::normalizeName)
        return folders.filter { it.parentId == null && normalizeName(it.name) == key }
            .minByOrNull { it.id }
            ?.id
    }

    private fun resolveNameCollisions(
        folders: List<BookmarkFolder>,
        movedIds: Set<Long>,
        parentId: Long?,
    ): List<BookmarkFolder> {
        if (movedIds.isEmpty()) return folders
        val result = folders.toMutableList()
        val taken = result
            .filter { it.parentId == parentId && it.id !in movedIds }
            .map { normalizeName(it.name) }
            .toMutableSet()
        result.forEachIndexed { index, folder ->
            if (folder.id !in movedIds) return@forEachIndexed
            val base = folder.name.trim().ifBlank { UNNAMED }
            var candidate = base
            var suffix = 2
            while (normalizeName(candidate) in taken) {
                candidate = "$base ($suffix)"
                suffix++
            }
            if (candidate != folder.name) result[index] = folder.copy(name = candidate)
            taken += normalizeName(candidate)
        }
        return result
    }

    private fun normalizeName(name: String): String = name.trim().lowercase(Locale.ROOT)

    /** 在 parent 指针图里找一个环；返回环上的 id（至少 1 个）。 */
    private fun findCycle(byId: Map<Long, BookmarkFolder>): List<Long>? {
        val state = HashMap<Long, Int>() // 1 = 当前路径，2 = 已完成
        for (start in byId.keys) {
            if (state[start] != null) continue
            val path = ArrayList<Long>()
            val indexInPath = HashMap<Long, Int>()
            var current: Long? = start
            while (current != null) {
                val node = current
                when (state[node]) {
                    1 -> {
                        val from = indexInPath[node] ?: return null
                        return path.subList(from, path.size).toList()
                    }
                    2 -> break
                    else -> {
                        state[node] = 1
                        indexInPath[node] = path.size
                        path += node
                        current = byId[node]?.parentId
                    }
                }
            }
            path.forEach { state[it] = 2 }
        }
        return null
    }
}
