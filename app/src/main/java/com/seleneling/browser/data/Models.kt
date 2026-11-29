package com.seleneling.browser.data

/**
 * 书签。[isFavorite] 为 true 的书签显示在主页「收藏」网格。
 * [tileColor]/[tileLabel] 是收藏格的占位图块（无网站图标时用首字 + 品牌色），可为空，由 [FavoriteTiles] 推断。
 *
 * [folder] 只用于迁移旧数据；新代码一律以 [folderId] 为准，迁移后 [folder] 置 null。
 */
data class Bookmark(
    val id: Long,
    val title: String,
    val url: String,
    val folder: String? = null,
    val isFavorite: Boolean = false,
    val tileColor: Long? = null,
    val tileLabel: String? = null,
    val createdAt: Long = 0L,
    /** 所属文件夹 id；null 表示根目录「书签」下。新代码以这个字段为准。 */
    val folderId: Long? = null,
    /** 主页收藏的排序；数字越小越靠前。非收藏可忽略。 */
    val favoriteOrder: Int = 0,
)

/**
 * 书签文件夹。[parentId] 为 null 表示在根目录「书签」下。
 * 文件夹名由 [BookmarkTree.sanitize] 保证已去首尾空格且非空。
 */
data class BookmarkFolder(
    val id: Long,
    val name: String,
    val parentId: Long? = null,
    val createdAt: Long = 0L,
)

data class HistoryEntry(
    val url: String,
    val title: String,
    val lastVisitedAt: Long,
    val visitCount: Int = 1,
)

data class ReadingListItem(
    val url: String,
    val title: String,
    val addedAt: Long,
    val isRead: Boolean = false,
)

/** 地址栏建议的来源，决定图标和右侧标签。 */
enum class SuggestionKind(val label: String) {
    SEARCH("搜索"),
    HISTORY("历史"),
    BOOKMARK("书签"),
    /** 输入像网址时的「打开网址」行。 */
    OPEN_URL("打开网址"),
}

data class Suggestion(
    val kind: SuggestionKind,
    /** 显示文本（搜索词或网址/标题）。 */
    val text: String,
    /** 点按后提交给地址栏的内容。 */
    val target: String,
    /** 历史/收藏/打开网址的第二行。 */
    val subtitle: String? = null,
    /**
     * 引擎联想里「补全」的后缀（已输入前缀之后的文字），界面加粗。
     * 空表示没有可加粗的补全（例如原样搜索第一行）。
     */
    val completion: String = "",
)
