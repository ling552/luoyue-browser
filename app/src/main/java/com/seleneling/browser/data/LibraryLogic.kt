package com.seleneling.browser.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 书签 / 历史页面的纯逻辑：搜索过滤、按日期分组、按文件夹整理。
 * 页面只负责渲染；这里不依赖 Android，便于单元测试。
 */
object HistoryGrouping {
    data class DayGroup(
        val label: String,
        val date: LocalDate,
        val entries: List<HistoryEntry>,
    )

    /**
     * 标题（原文子串或拼音）或网址（原文子串）命中即保留；空查询返回原列表。
     * 「最近」「常用」页可以直接复用同一个函数。
     */
    fun filter(entries: List<HistoryEntry>, query: String): List<HistoryEntry> {
        val q = query.trim()
        if (q.isEmpty()) return entries
        return entries.filter {
            PinyinMatcher.matches(it.title, q) || it.url.contains(q, ignoreCase = true)
        }
    }

    /**
     * 按本地日期分组：今天 / 昨天 / 更早的具体日期（跨年时带年份）。
     * 组内与组间都按最后访问时间倒序；[now] 由调用方传入，保证可测试。
     */
    fun group(
        entries: List<HistoryEntry>,
        now: Long,
        zone: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.CHINA,
    ): List<DayGroup> {
        if (entries.isEmpty()) return emptyList()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val sameYear = DateTimeFormatter.ofPattern("M月d日", locale)
        val otherYear = DateTimeFormatter.ofPattern("yyyy年M月d日", locale)
        return entries
            .filter { it.lastVisitedAt > 0 }
            .sortedByDescending { it.lastVisitedAt }
            .groupBy { Instant.ofEpochMilli(it.lastVisitedAt).atZone(zone).toLocalDate() }
            .map { (date, dayEntries) ->
                val label = when (date) {
                    today -> "今天"
                    today.minusDays(1) -> "昨天"
                    else -> if (date.year == today.year) sameYear.format(date) else otherYear.format(date)
                }
                DayGroup(label, date, dayEntries)
            }
    }
}

/** 书签文件夹整理：去掉文件夹首尾空格，空文件夹归入「未分类」并排在最后。 */
object BookmarkGrouping {
    data class FolderGroup(
        val folder: String?,
        val bookmarks: List<Bookmark>,
    )

    /**
     * 搜索结果的扁平项：[bookmark] 以及它所在的文件夹路径文字（如「工作 › 项目」，
     * 根目录为空字符串），供界面直接显示。
     */
    data class SearchHit(
        val bookmark: Bookmark,
        val folderPath: String,
    )

    /**
     * 标题、网址、文件夹名任一命中即保留；标题和文件夹名支持拼音，网址只做子串匹配。
     * 这里的文件夹名来自旧字段 [Bookmark.folder]；按 folderId 的新搜索请用 [search]。
     * 空查询返回原列表。
     */
    fun filter(items: List<Bookmark>, query: String): List<Bookmark> {
        val q = query.trim()
        if (q.isEmpty()) return items
        return items.filter {
            PinyinMatcher.matches(it.title, q) ||
                it.url.contains(q, ignoreCase = true) ||
                PinyinMatcher.matches(it.folder.orEmpty(), q)
        }
    }

    /**
     * 按 folderId 搜索，返回带文件夹路径的扁平结果（保持 [bookmarks] 的输入顺序）。
     *
     * 命中条件：标题拼音/原文、网址子串、路径上任一文件夹名的拼音/原文。
     * 因此文件夹名命中时，该文件夹及其所有子孙里的书签都会命中。
     * 空查询返回全部书签（根目录的 folderPath 为空）。
     */
    fun search(
        bookmarks: List<Bookmark>,
        folders: List<BookmarkFolder>,
        query: String,
    ): List<SearchHit> {
        val q = query.trim()
        return bookmarks.mapNotNull { bookmark ->
            val folderPath = BookmarkTree.path(folders, bookmark.folderId)
            val pathText = folderPath.joinToString(" › ") { it.name }
            val matched = q.isEmpty() ||
                PinyinMatcher.matches(bookmark.title, q) ||
                bookmark.url.contains(q, ignoreCase = true) ||
                folderPath.any { PinyinMatcher.matches(it.name, q) }
            if (matched) SearchHit(bookmark, pathText) else null
        }
    }

    fun group(items: List<Bookmark>): List<FolderGroup> {
        val normalized = items.map { b ->
            if (b.folder.isNullOrBlank()) b.copy(folder = null) else b.copy(folder = b.folder.trim())
        }
        return normalized
            .sortedWith(
                compareBy<Bookmark> { it.folder == null }
                    .thenBy { it.folder?.lowercase(Locale.ROOT).orEmpty() }
                    .thenByDescending { it.isFavorite }
                    .thenBy { it.title.lowercase(Locale.ROOT) },
            )
            .groupBy { it.folder }
            .map { (folder, bookmarks) -> FolderGroup(folder, bookmarks) }
    }

    /** 已有文件夹名（去重、排序），供编辑书签时快速选择。 */
    fun folders(items: List<Bookmark>): List<String> =
        items.mapNotNull { it.folder?.trim()?.ifBlank { null } }
            .distinct()
            .sortedBy { it.lowercase(Locale.ROOT) }
}
