package com.seleneling.browser.data

import kotlinx.coroutines.flow.StateFlow

/**
 * 数据接口。界面只依赖这些接口；DSH使用者 可以替换实现（例如改成 Room），不必改界面骨架。
 * 当前实现见 [PrefsBookmarkRepository]、[PrefsHistoryRepository]、[PrefsReadingListRepository]。
 */
interface BookmarkRepository {
    val bookmarks: StateFlow<List<Bookmark>>
    /** 书签文件夹树；根目录的 parentId 为 null。 */
    val folders: StateFlow<List<BookmarkFolder>>

    fun favorites(): List<Bookmark> = bookmarks.value.filter { it.isFavorite }.sortedWith(compareBy({ it.favoriteOrder }, { it.id }))
    fun findByUrl(url: String): Bookmark? = bookmarks.value.firstOrNull { it.url == url }

    /**
     * 旧接口：folder 非空时按名字（忽略大小写）找根目录同名文件夹，找不到就新建一个，
     * 然后设置书签的 folderId。
     */
    fun add(title: String, url: String, favorite: Boolean = false, folder: String? = null): Bookmark

    fun update(bookmark: Bookmark)
    /** 0.3.10：改名称、链接、是否收藏到主页。不存在则返回 null。 */
    fun updateBookmark(id: Long, title: String, url: String, isFavorite: Boolean): Bookmark?
    /** 0.3.10：按 id 顺序重排主页收藏并立刻落盘。[orderedIds] 为书签 id 的十进制字符串。 */
    fun reorderFavorites(orderedIds: List<String>)
    fun remove(id: Long)
    /** 删除并返回可撤销的快照（含文件夹、收藏、图块、创建时间和原位置）。 */
    fun removeForUndo(id: Long): Removed<Bookmark>?
    /** 撤销删除：按原 id、原位置、原文件夹放回；原文件夹已不存在时放回根目录。 */
    fun restore(removed: Removed<Bookmark>)

    /** 新建文件夹；名字为空、同级重名或父目录不存在时返回 null。 */
    fun createFolder(name: String, parentId: Long?): BookmarkFolder?

    /** 重命名；名字非法/重名/文件夹不存在时返回 false。 */
    fun renameFolder(id: Long, name: String): Boolean

    /** 移动文件夹；移进自己/后代或目标不存在时返回 false。 */
    fun moveFolder(id: Long, parentId: Long?): Boolean

    /** 移动书签；目标文件夹不存在时返回 false。 */
    fun moveBookmark(id: Long, folderId: Long?): Boolean

    /** 删除文件夹；其中的书签和子文件夹上移到父目录（不删书签）。 */
    fun deleteFolder(id: Long)

    /** 0.3.20：覆盖导入前清空全部书签与文件夹（之后 id 从头排）。 */
    fun clear()

    /**
     * 0.3.16：导入备份。按网址去重合并（已存在的网址跳过）；文件夹按 id 合并，id 与现有文件夹
     * 冲突时重编号并重映射书签归属；新增书签重编号（id 从现有最大值往后排），收藏排序顺延。
     * 返回新增书签数与新增文件夹数。
     */
    fun importMerged(bookmarks: List<Bookmark>, folders: List<BookmarkFolder>): Pair<Int, Int>
}

interface HistoryRepository {
    val entries: StateFlow<List<HistoryEntry>>
    /** 隐身窗口不要调用（见 IncognitoPolicy.shouldRecordHistory）。 */
    fun record(url: String, title: String, now: Long = System.currentTimeMillis())
    fun updateTitle(url: String, title: String)
    fun recent(limit: Int = 20): List<HistoryEntry> = HistoryRanking.recent(entries.value, limit)
    fun frequent(limit: Int = 12): List<HistoryEntry> = HistoryRanking.frequent(entries.value, limit)
    fun remove(url: String)
    /** 删除并返回可撤销的快照（含标题、最后访问时间、访问次数和原位置）。 */
    fun removeForUndo(url: String): Removed<HistoryEntry>?
    /** 撤销删除；期间又访问过同一网址时合并访问次数。 */
    fun restore(removed: Removed<HistoryEntry>)
    fun clear()

    /**
     * 0.3.16：导入备份。按网址合并：已存在的网址访问次数累加、取更新的标题与时间；
     * 不存在的追加。返回新增条数。
     */
    fun importMerged(entries: List<HistoryEntry>): Int
}

interface ReadingListRepository {
    val items: StateFlow<List<ReadingListItem>>
    fun add(url: String, title: String)
    fun markRead(url: String, read: Boolean = true)
    fun remove(url: String)

    /** 0.3.20：覆盖导入前清空稍后阅读。 */
    fun clear()

    /** 0.3.16：导入备份。按网址去重合并（已存在的跳过）。返回新增条数。 */
    fun importMerged(items: List<ReadingListItem>): Int
}

/** 纯函数，便于单元测试。 */
object HistoryRanking {
    /** 历史上限。SharedPreferences 存 JSON 时约 1MB 量级，再大建议换 Room。 */
    const val DEFAULT_CAP = 5000

    fun recent(entries: List<HistoryEntry>, limit: Int): List<HistoryEntry> =
        entries.sortedByDescending { it.lastVisitedAt }.take(limit)

    fun frequent(entries: List<HistoryEntry>, limit: Int): List<HistoryEntry> =
        entries.sortedWith(compareByDescending<HistoryEntry> { it.visitCount }.thenByDescending { it.lastVisitedAt })
            .take(limit)

    fun recordVisit(
        entries: List<HistoryEntry>,
        url: String,
        title: String,
        now: Long,
        cap: Int = DEFAULT_CAP,
    ): List<HistoryEntry> {
        val cleanUrl = url.trim()
        if (cleanUrl.isEmpty()) return entries
        if (cap <= 0) return emptyList()
        val existing = entries.firstOrNull { it.url == cleanUrl }
        val updated = existing?.copy(
            title = title.ifBlank { existing.title },
            lastVisitedAt = now,
            visitCount = existing.visitCount + 1,
        ) ?: HistoryEntry(cleanUrl, title, now, 1)
        return (listOf(updated) + entries.filter { it.url != cleanUrl }).take(cap)
    }

    /**
     * 载入旧数据时做一次整理：去掉空网址、同一网址合并（保留最新标题/时间，访问次数相加），
     * 按最近访问倒序并截到 [cap]。这样即使旧版本写入过重复项，也不会在分组里重复出现。
     */
    fun sanitize(entries: List<HistoryEntry>, cap: Int = DEFAULT_CAP): List<HistoryEntry> {
        if (entries.isEmpty() || cap <= 0) return emptyList()
        val merged = LinkedHashMap<String, HistoryEntry>()
        entries.forEach { entry ->
            val url = entry.url.trim()
            if (url.isEmpty()) return@forEach
            val current = merged[url]
            merged[url] = if (current == null) {
                entry.copy(url = url)
            } else {
                val newest = if (entry.lastVisitedAt >= current.lastVisitedAt) entry else current
                current.copy(
                    title = newest.title.ifBlank { current.title.ifBlank { entry.title } },
                    lastVisitedAt = maxOf(current.lastVisitedAt, entry.lastVisitedAt),
                    visitCount = current.visitCount + entry.visitCount,
                )
            }
        }
        return merged.values.sortedByDescending { it.lastVisitedAt }.take(cap)
    }
}

/** 地址栏建议：搜索词 + 历史 + 书签，最多 [limit] 条。 */
object SuggestionEngine {
    fun suggest(
        query: String,
        history: List<HistoryEntry>,
        bookmarks: List<Bookmark>,
        limit: Int = 5,
    ): List<Suggestion> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val out = mutableListOf(Suggestion(SuggestionKind.SEARCH, q, q))
        history.asSequence()
            .filter { it.url.contains(q, true) || PinyinMatcher.matches(it.title, q) }
            .sortedByDescending { it.visitCount }
            .take(2)
            .forEach { out += Suggestion(SuggestionKind.HISTORY, displayUrl(it.url), it.url) }
        bookmarks.asSequence()
            .filter { PinyinMatcher.matches(it.title, q) || it.url.contains(q, true) }
            .filter { b -> out.none { it.target == b.url } }
            .take(2)
            .forEach { out += Suggestion(SuggestionKind.BOOKMARK, it.title.ifBlank { displayUrl(it.url) }, it.url) }
        return out.take(limit)
    }

    fun displayUrl(url: String): String =
        url.removePrefix("https://").removePrefix("http://").removePrefix("www.").trimEnd('/')

    /** 命中区间（忽略大小写），用于加粗；未命中返回 null。 */
    fun matchRange(text: String, query: String): IntRange? {
        val q = query.trim()
        if (q.isEmpty()) return null
        val i = text.indexOf(q, ignoreCase = true)
        return if (i < 0) null else i until i + q.length
    }
}
