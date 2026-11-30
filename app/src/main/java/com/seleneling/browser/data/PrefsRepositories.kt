package com.seleneling.browser.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** 简单实现：SharedPreferences 里存一段 JSON。数据量大时请 DSH使用者 换成 Room。 */
class PrefsBookmarkRepository(private val prefs: SharedPreferences) : BookmarkRepository {
    private val _bookmarks = MutableStateFlow<List<Bookmark>>(emptyList())
    override val bookmarks: StateFlow<List<Bookmark>> = _bookmarks.asStateFlow()

    private val _folders = MutableStateFlow<List<BookmarkFolder>>(emptyList())
    override val folders: StateFlow<List<BookmarkFolder>> = _folders.asStateFlow()

    init {
        if (prefs.getBoolean(KEY_SEEDED, false)) {
            val loadedBookmarks = loadBookmarks()
            val loadedFolders = loadFolders()
            val (migratedBookmarks, migratedFolders) = BookmarkTree.migrateLegacy(
                loadedBookmarks,
                loadedFolders,
                System.currentTimeMillis(),
            )
            val (cleanBookmarks, cleanFolders) = BookmarkTree.sanitize(migratedBookmarks, migratedFolders)
            if (cleanBookmarks != loadedBookmarks || cleanFolders != loadedFolders) {
                // 迁移/整理后立刻落盘一次，之后载入就是幂等的。
                save(cleanBookmarks, cleanFolders)
            } else {
                _bookmarks.value = cleanBookmarks
                _folders.value = cleanFolders
            }
        } else {
            // 首次启动写入默认收藏（与设计稿 06 一致）。
            _bookmarks.value = FavoriteTiles.defaults.mapIndexed { i, b -> b.copy(favoriteOrder = i) }
            _folders.value = emptyList()
            save(_bookmarks.value, _folders.value)
        }
    }

    override fun add(title: String, url: String, favorite: Boolean, folder: String?): Bookmark {
        _bookmarks.value.firstOrNull { it.url == url }?.let { return it }
        val now = System.currentTimeMillis()
        var folderList = _folders.value
        val folderId = if (!folder.isNullOrBlank()) {
            BookmarkTree.folderIdForName(folderList, folder) ?: run {
                val (createdFolders, created) = BookmarkTree.createFolder(folderList, folder, null, now)
                folderList = createdFolders
                created?.id
            }
        } else {
            null
        }
        val id = (_bookmarks.value.maxOfOrNull { it.id } ?: 0L) + 1
        val bookmark = Bookmark(
            id = id,
            title = title.ifBlank { url },
            url = url,
            folder = null,
            isFavorite = favorite,
            createdAt = now,
            folderId = folderId,
            favoriteOrder = if (favorite) nextFavoriteOrder(_bookmarks.value) else 0,
        )
        save(_bookmarks.value + bookmark, folderList)
        return bookmark
    }

    override fun update(bookmark: Bookmark) {
        // 旧界面仍可能只写 folder 字符串：在仓库层补做一次迁移，保证 folderId 为准。
        var folderList = _folders.value
        val normalized = if (!bookmark.folder.isNullOrBlank()) {
            val folderId = ensureRootFolder(folderList, bookmark.folder, System.currentTimeMillis())
            folderList = folderId.first
            bookmark.copy(folderId = folderId.second, folder = null)
        } else {
            bookmark
        }
        save(_bookmarks.value.map { if (it.id == normalized.id) normalized else it }, folderList)
    }

    override fun updateBookmark(id: Long, title: String, url: String, isFavorite: Boolean): Bookmark? {
        val existing = _bookmarks.value.firstOrNull { it.id == id } ?: return null
        val order = when {
            isFavorite && !existing.isFavorite -> nextFavoriteOrder(_bookmarks.value)
            isFavorite -> existing.favoriteOrder
            else -> existing.favoriteOrder
        }
        val updated = existing.copy(
            title = title.trim().ifBlank { url.trim() },
            url = url.trim(),
            isFavorite = isFavorite,
            favoriteOrder = order,
        )
        save(_bookmarks.value.map { if (it.id == id) updated else it }, _folders.value)
        return updated
    }

    override fun reorderFavorites(orderedIds: List<String>) {
        val ids = orderedIds.mapNotNull { it.toLongOrNull() }
        if (ids.isEmpty()) return
        val rank = ids.withIndex().associate { it.value to it.index }
        val next = _bookmarks.value.map { b ->
            if (b.isFavorite && b.id in rank) b.copy(favoriteOrder = rank[b.id]!!) else b
        }
        if (next != _bookmarks.value) save(next, _folders.value)
    }

    override fun remove(id: Long) = save(_bookmarks.value.filter { it.id != id }, _folders.value)

    /** 0.3.20：覆盖导入前清空全部书签与文件夹（之后 id 从头排）。 */
    override fun clear() = save(emptyList(), emptyList())

    override fun removeForUndo(id: Long): Removed<Bookmark>? =
        UndoList.remove(_bookmarks.value) { it.id == id }?.let { (list, removed) -> save(list, _folders.value); removed }

    override fun restore(removed: Removed<Bookmark>) {
        // 撤销期间所在文件夹若已被删除，放回根目录，避免指向不存在的文件夹。
        val item = removed.item.let { b ->
            if (b.folderId != null && _folders.value.none { it.id == b.folderId }) b.copy(folderId = null) else b
        }
        save(UndoList.restore(_bookmarks.value, removed.copy(item = item), key = { it.id }), _folders.value)
    }

    override fun createFolder(name: String, parentId: Long?): BookmarkFolder? {
        val (updated, created) = BookmarkTree.createFolder(
            _folders.value,
            name,
            parentId,
            System.currentTimeMillis(),
        )
        if (created == null) return null
        save(_bookmarks.value, updated)
        return created
    }

    override fun renameFolder(id: Long, name: String): Boolean {
        val folder = _folders.value.firstOrNull { it.id == id } ?: return false
        val checked = BookmarkTree.validateFolderName(_folders.value, folder.parentId, name, excludeId = id)
        if (checked !is BookmarkTree.NameResult.Ok) return false
        val updated = BookmarkTree.renameFolder(_folders.value, id, checked.name)
        if (updated !== _folders.value) save(_bookmarks.value, updated)
        return true
    }

    override fun moveFolder(id: Long, parentId: Long?): Boolean {
        if (!BookmarkTree.canMoveFolder(_folders.value, id, parentId)) return false
        val updated = BookmarkTree.moveFolder(_folders.value, id, parentId)
        if (updated != _folders.value) save(_bookmarks.value, updated)
        return true
    }

    override fun moveBookmark(id: Long, folderId: Long?): Boolean {
        if (_bookmarks.value.none { it.id == id }) return false
        if (folderId != null && _folders.value.none { it.id == folderId }) return false
        val updated = BookmarkTree.moveBookmark(_bookmarks.value, id, folderId)
        if (updated != _bookmarks.value) save(updated, _folders.value)
        return true
    }

    override fun deleteFolder(id: Long) {
        val (updatedBookmarks, updatedFolders) = BookmarkTree.deleteFolder(_bookmarks.value, _folders.value, id)
        if (updatedBookmarks != _bookmarks.value || updatedFolders != _folders.value) {
            save(updatedBookmarks, updatedFolders)
        }
    }

    override fun importMerged(bookmarks: List<Bookmark>, folders: List<BookmarkFolder>): Pair<Int, Int> {
        val currentBookmarks = _bookmarks.value
        val currentFolders = _folders.value
        val existingUrls = currentBookmarks.map { it.url }.toSet()
        // 1) 文件夹按 id 合并：id 相同且同名同父目录视为同一文件夹；id 冲突时重编号。
        val folderIdRemap = HashMap<Long, Long>()
        var nextFolderId = (currentFolders.maxOfOrNull { it.id } ?: 0L) + 1
        val mergedFolders = currentFolders.toMutableList()
        var newFolderCount = 0
        for (f in folders) {
            val existing = currentFolders.firstOrNull { it.id == f.id }
            if (existing != null && existing.name.trim() == f.name.trim() && existing.parentId == f.parentId) {
                folderIdRemap[f.id] = f.id
            } else if (existing == null) {
                folderIdRemap[f.id] = f.id
                mergedFolders += f
                newFolderCount++
            } else {
                val nid = nextFolderId++
                folderIdRemap[f.id] = nid
                mergedFolders += f.copy(id = nid)
                newFolderCount++
            }
        }
        // 2) 新加文件夹的 parentId 按重映射改写（指向备份内被重编号的文件夹时）。
        val fixedFolders = mergedFolders.map { f ->
            val p = f.parentId?.let { folderIdRemap[it] ?: it }
            if (p != f.parentId) f.copy(parentId = p) else f
        }
        // 3) 书签按网址去重：已存在跳过；新增的重编号、归属按重映射、收藏排序顺延。
        var nextId = (currentBookmarks.maxOfOrNull { it.id } ?: 0L) + 1
        var nextFavOrder = nextFavoriteOrder(currentBookmarks)
        val mergedBookmarks = currentBookmarks.toMutableList()
        var newCount = 0
        for (b in bookmarks) {
            if (b.url.isBlank() || b.url in existingUrls) continue
            val folderId = b.folderId?.let { folderIdRemap[it] }?.takeIf { id -> fixedFolders.any { it.id == id } }
            mergedBookmarks += b.copy(
                id = nextId++,
                folderId = folderId,
                folder = null,
                favoriteOrder = if (b.isFavorite) nextFavOrder++ else 0,
            )
            newCount++
        }
        val (cleanBookmarks, cleanFolders) = BookmarkTree.sanitize(
            BookmarkMigration.normalizeOrders(mergedBookmarks), fixedFolders,
        )
        save(cleanBookmarks, cleanFolders)
        return newCount to newFolderCount
    }

    private fun nextFavoriteOrder(list: List<Bookmark>): Int =
        (list.filter { it.isFavorite }.maxOfOrNull { it.favoriteOrder } ?: -1) + 1

    private fun ensureRootFolder(

        folders: List<BookmarkFolder>,
        name: String,
        now: Long,
    ): Pair<List<BookmarkFolder>, Long?> {
        BookmarkTree.folderIdForName(folders, name)?.let { return folders to it }
        val (updated, created) = BookmarkTree.createFolder(folders, name, null, now)
        return updated to created?.id
    }

    private fun save(list: List<Bookmark>, folderList: List<BookmarkFolder>) {
        _bookmarks.value = list
        _folders.value = folderList
        val arr = JSONArray()
        list.forEach { b ->
            arr.put(JSONObject().apply {
                put("id", b.id); put("title", b.title); put("url", b.url)
                // 旧版本仍读 folder；迁移/新数据统一为空字符串，真正归属看 folderId。
                put("folder", b.folder ?: ""); put("fav", b.isFavorite); put("favOrder", b.favoriteOrder)
                b.tileColor?.let { put("color", it) }; put("label", b.tileLabel ?: "")
                put("created", b.createdAt)
                b.folderId?.let { put("folderId", it) }
            })
        }
        val folderArr = JSONArray()
        folderList.forEach { f ->
            folderArr.put(JSONObject().apply {
                put("id", f.id); put("name", f.name)
                // 根目录不写 parent；写成 -1 也能读回 null。
                f.parentId?.let { put("parent", it) }
                put("created", f.createdAt)
            })
        }
        prefs.edit()
            .putString(KEY, arr.toString())
            .putString(KEY_FOLDERS, folderArr.toString())
            .putBoolean(KEY_SEEDED, true)
            .apply()
    }

    private fun loadBookmarks(): List<Bookmark> {
        val raw = prefs.getString(KEY, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Bookmark(
                    id = o.getLong("id"), title = o.optString("title"), url = o.optString("url"),
                    folder = o.optString("folder").ifBlank { null },
                    isFavorite = BookmarkMigration.isFavorite(o),
                    tileColor = if (o.has("color")) o.getLong("color") else null,
                    tileLabel = o.optString("label").ifBlank { null }, createdAt = o.optLong("created"),
                    folderId = if (o.has("folderId") && !o.isNull("folderId")) o.getLong("folderId") else null,
                    favoriteOrder = BookmarkMigration.favoriteOrder(o, i),
                )
            }
        }.getOrDefault(emptyList()).let { BookmarkMigration.normalizeOrders(it) }
    }

    private fun loadFolders(): List<BookmarkFolder> = runCatching {
        val arr = JSONArray(prefs.getString(KEY_FOLDERS, null) ?: return emptyList())
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            BookmarkFolder(
                id = o.getLong("id"),
                name = o.optString("name"),
                parentId = if (o.has("parent") && !o.isNull("parent")) {
                    o.optLong("parent").takeIf { it >= 0 }
                } else {
                    null
                },
                createdAt = o.optLong("created"),
            )
        }
    }.getOrDefault(emptyList())

    private companion object {
        const val KEY = "bookmarks_json"
        const val KEY_FOLDERS = "bookmark_folders_json"
        const val KEY_SEEDED = "bookmarks_seeded"
    }
}

class PrefsHistoryRepository(private val prefs: SharedPreferences) : HistoryRepository {
    private val _entries = MutableStateFlow(load())
    override val entries: StateFlow<List<HistoryEntry>> = _entries.asStateFlow()

    override fun record(url: String, title: String, now: Long) {
        if (!url.startsWith("http")) return
        save(HistoryRanking.recordVisit(_entries.value, url, title, now))
    }

    override fun updateTitle(url: String, title: String) {
        if (title.isBlank() || _entries.value.none { it.url == url && it.title != title }) return
        save(_entries.value.map { if (it.url == url) it.copy(title = title) else it })
    }

    override fun remove(url: String) = save(_entries.value.filter { it.url != url })

    override fun removeForUndo(url: String): Removed<HistoryEntry>? =
        UndoList.remove(_entries.value) { it.url == url }?.let { (list, removed) -> save(list); removed }

    override fun restore(removed: Removed<HistoryEntry>) =
        save(UndoList.restore(_entries.value, removed, key = { it.url }, merge = UndoList::mergeHistory))

    override fun clear() = save(emptyList())

    override fun importMerged(entries: List<HistoryEntry>): Int {
        val merged = _entries.value.associateBy { it.url }.toMutableMap()
        var added = 0
        var changed = false
        for (e in entries) {
            if (e.url.isBlank() || !e.url.startsWith("http")) continue
            val count = e.visitCount.coerceAtLeast(1)
            val cur = merged[e.url]
            if (cur == null) {
                merged[e.url] = e.copy(visitCount = count)
                added++
                changed = true
            } else {
                val next = if (e.lastVisitedAt >= cur.lastVisitedAt) {
                    cur.copy(
                        title = e.title.ifBlank { cur.title },
                        lastVisitedAt = e.lastVisitedAt,
                        visitCount = cur.visitCount + count,
                    )
                } else {
                    cur.copy(visitCount = cur.visitCount + count)
                }
                if (next != cur) {
                    merged[e.url] = next
                    changed = true
                }
            }
        }
        if (changed) save(merged.values.toList())
        return added
    }

    private fun save(list: List<HistoryEntry>) {
        val capped = list.take(HistoryRanking.DEFAULT_CAP)
        _entries.value = capped
        val arr = JSONArray()
        capped.forEach { e ->
            arr.put(JSONObject().apply {
                put("url", e.url); put("title", e.title); put("at", e.lastVisitedAt); put("n", e.visitCount)
            })
        }
        prefs.edit().putString(KEY, arr.toString()).apply()
    }

    private fun load(): List<HistoryEntry> = runCatching {
        val arr = JSONArray(prefs.getString(KEY, null) ?: return emptyList())
        val loaded = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            HistoryEntry(o.getString("url"), o.optString("title"), o.optLong("at"), o.optInt("n", 1))
        }
        HistoryRanking.sanitize(loaded)
    }.getOrDefault(emptyList())

    private companion object { const val KEY = "history_json" }
}

class PrefsReadingListRepository(private val prefs: SharedPreferences) : ReadingListRepository {
    private val _items = MutableStateFlow(load())
    override val items: StateFlow<List<ReadingListItem>> = _items.asStateFlow()

    override fun add(url: String, title: String) {
        if (_items.value.any { it.url == url }) return
        save(listOf(ReadingListItem(url, title, System.currentTimeMillis())) + _items.value)
    }

    override fun markRead(url: String, read: Boolean) =
        save(_items.value.map { if (it.url == url) it.copy(isRead = read) else it })

    override fun remove(url: String) = save(_items.value.filter { it.url != url })

    /** 0.3.20：覆盖导入前清空稍后阅读。 */
    override fun clear() = save(emptyList())

    override fun importMerged(items: List<ReadingListItem>): Int {
        val urls = _items.value.map { it.url }.toSet()
        val fresh = items.filter { it.url.isNotBlank() && it.url !in urls }
        if (fresh.isEmpty()) return 0
        save(fresh + _items.value)
        return fresh.size
    }

    private fun save(list: List<ReadingListItem>) {
        _items.value = list
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().apply { put("url", it.url); put("title", it.title); put("at", it.addedAt); put("read", it.isRead) }) }
        prefs.edit().putString(KEY, arr.toString()).apply()
    }

    private fun load(): List<ReadingListItem> = runCatching {
        val arr = JSONArray(prefs.getString(KEY, null) ?: return emptyList())
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            ReadingListItem(o.getString("url"), o.optString("title"), o.optLong("at"), o.optBoolean("read"))
        }
    }.getOrDefault(emptyList())

    private companion object { const val KEY = "reading_list_json" }
}

/** 进程内单例。隐身进程也会拿到同一份磁盘数据，但隐身时不写历史。 */
object AppData {
    @Volatile private var bookmarks: BookmarkRepository? = null
    @Volatile private var history: HistoryRepository? = null
    @Volatile private var reading: ReadingListRepository? = null

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences("luoyue_data", Context.MODE_PRIVATE)

    fun bookmarks(context: Context): BookmarkRepository = bookmarks ?: synchronized(this) {
        bookmarks ?: PrefsBookmarkRepository(prefs(context)).also { bookmarks = it }
    }

    fun history(context: Context): HistoryRepository = history ?: synchronized(this) {
        history ?: PrefsHistoryRepository(prefs(context)).also { history = it }
    }

    fun readingList(context: Context): ReadingListRepository = reading ?: synchronized(this) {
        reading ?: PrefsReadingListRepository(prefs(context)).also { reading = it }
    }
}
