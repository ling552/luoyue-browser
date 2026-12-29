package com.seleneling.browser.ui.pages

import java.util.TimeZone

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import com.seleneling.browser.ui.components.UNDO_DURATION_MS
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.seleneling.browser.data.Bookmark
import com.seleneling.browser.data.BookmarkFolder
import com.seleneling.browser.data.BookmarkGrouping
import com.seleneling.browser.data.BookmarkTree
import com.seleneling.browser.data.FavoriteTiles
import com.seleneling.browser.data.HistoryEntry
import com.seleneling.browser.data.HistoryGrouping
import com.seleneling.browser.data.PinyinMatcher
import com.seleneling.browser.data.ReadingListItem
import com.seleneling.browser.data.SuggestionEngine
import com.seleneling.browser.download.DownloadActions
import com.seleneling.browser.download.DownloadDates
import com.seleneling.browser.download.DownloadFileType
import com.seleneling.browser.download.DownloadFilter
import com.seleneling.browser.download.DownloadIcons
import com.seleneling.browser.download.DownloadItem
import com.seleneling.browser.download.DownloadSpeedTracker
import com.seleneling.browser.download.DownloadSpeeds
import com.seleneling.browser.download.DownloadPresentation
import com.seleneling.browser.download.DownloadSheetInfo
import com.seleneling.browser.download.DownloadStatus
import com.seleneling.browser.download.DownloadThumbnails
import com.seleneling.browser.download.DownloadTimeRange
import com.seleneling.browser.ui.components.EmptyHint
import com.seleneling.browser.ui.components.SiteIcon
import com.seleneling.browser.ui.components.floatingBottomInset
import com.seleneling.browser.ui.components.FullPage
import com.seleneling.browser.ui.components.LyBottomSheet
import com.seleneling.browser.ui.glass.GlassStyle
import com.seleneling.browser.ui.glass.GlassSurface
import com.seleneling.browser.ui.icons.LyIcon
import com.seleneling.browser.ui.icons.LyIcons
import com.seleneling.browser.ui.theme.LyAccent
import com.seleneling.browser.ui.theme.LyDivider
import com.seleneling.browser.ui.theme.LyField
import com.seleneling.browser.ui.theme.LySurface
import com.seleneling.browser.ui.theme.LyText
import com.seleneling.browser.ui.theme.LyTextSecondary
import com.seleneling.browser.ui.theme.LyTextTertiary
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/*
 * 快捷中心 / 菜单进入的资料页。
 * 书签、历史、最近、常用共用 Safari 式浅色分组列表：玻璃卡片 + 分组标题 + 左滑删除。
 * 数据只从 data/Repositories.kt 的接口来；分组与搜索逻辑在 data/LibraryLogic.kt（纯函数）。
 */

internal val DeleteRed = Color(0xFFD93025)

/**
 * 0.3.2 下载列表配色（安卓设计复核）：图标底块不再用灰色 field。
 * 浅色：下载中 / 已完成 = 浅蓝 #EAF2FF + 主题蓝图标；失败 = 浅红 #FDECEC + 红色图标。
 * 深色：下载中 / 已完成 = #1E2C42；失败 = #3A1F24；图标同样是主题蓝 / 红。
 */
object DownloadListColors {
    val LightTile = Color(0xFFEAF2FF)
    val LightFailedTile = Color(0xFFFDECEC)
    val DarkTile = Color(0xFF1E2C42)
    val DarkFailedTile = Color(0xFF3A1F24)
    val Red = DeleteRed

    fun tile(dark: Boolean, failed: Boolean): Color = when {
        dark && failed -> DarkFailedTile
        dark -> DarkTile
        failed -> LightFailedTile
        else -> LightTile
    }

    /** [accent] = 当前主题蓝（LightPalette / DarkPalette.accent）。 */
    fun icon(accent: Color, failed: Boolean): Color = if (failed) Red else accent
}
private val FavoriteGold = Color(0xFFE0A100)

@Composable
fun BookmarksPage(
    items: List<Bookmark>,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    onUpdate: (Bookmark) -> Unit,
    onDelete: (Long) -> Unit,
    folders: List<BookmarkFolder> = emptyList(),
    onCreateFolder: (String, Long?) -> BookmarkFolder? = { _, _ -> null },
    onRenameFolder: (Long, String) -> Boolean = { _, _ -> false },
    onMoveFolder: (Long, Long?) -> Boolean = { _, _ -> false },
    onMoveBookmark: (Long, Long?) -> Boolean = { _, _ -> false },
    onDeleteFolder: (Long) -> Unit = {},
    initialFolderId: Long? = null,
    initialQuery: String = "",
    /** 仅截图用：假装撤销条正在显示（列表底部加撤销条让位）。 */
    previewUndoSpace: Boolean = false,
    /** 撤销条是否在显示（由 BrowserScreen 传入）；null 时用页面自己的 5 秒计时。 */
    undoVisible: Boolean? = null,
    /** 0.4.0（Issue #20）：有壁纸时铺壁纸背景（FullPage 不再盖主题底色）。 */
    onWallpaper: Boolean = false,
) {
    val undoSpace = rememberUndoSpace({ key -> items.any { it.id == key } }, previewUndoSpace)
    val deleteBookmark: (Long) -> Unit = { id -> undoSpace.deleted(id); onDelete(id) }
    var query by rememberSaveable { mutableStateOf(initialQuery) }
    var currentFolderId by rememberSaveable { mutableStateOf(initialFolderId) }
    var actionTarget by remember { mutableStateOf<Bookmark?>(null) }
    var editingTarget by remember { mutableStateOf<Bookmark?>(null) }
    var movingBookmarkTarget by remember { mutableStateOf<Bookmark?>(null) }
    var folderActionTarget by remember { mutableStateOf<BookmarkFolder?>(null) }
    var renamingFolderTarget by remember { mutableStateOf<BookmarkFolder?>(null) }
    var movingFolderTarget by remember { mutableStateOf<BookmarkFolder?>(null) }
    var deletingFolderTarget by remember { mutableStateOf<BookmarkFolder?>(null) }
    var showNewFolderSheet by remember { mutableStateOf(false) }

    val currentFolder = folders.firstOrNull { it.id == currentFolderId }
    val effectiveFolderId = currentFolder?.id
    // 进程重建后原文件夹可能已被删除：直接回到根目录。
    LaunchedEffect(currentFolderId, folders) {
        if (currentFolderId != null && folders.none { it.id == currentFolderId }) {
            currentFolderId = null
        }
    }
    BackHandler(enabled = currentFolderId != null) { currentFolderId = currentFolder?.parentId }

    LibraryPage(
        title = currentFolder?.name ?: "书签",
        onWallpaper = onWallpaper,
        onBack = {
            if (currentFolder != null) currentFolderId = currentFolder.parentId else onBack()
        },
        searchQuery = query,
        onSearchChange = { query = it },
        trailing = {
            Spacer(Modifier.size(8.dp))
            Box(
                Modifier.size(38.dp).clip(CircleShape).background(LyField)
                    .clickable { showNewFolderSheet = true },
                contentAlignment = Alignment.Center,
            ) {
                LyIcon(LyIcons.NewFolder, "新建文件夹", LyAccent, size = 21.dp)
            }
        },
    ) {
        if (currentFolder != null) {
            BookmarkBreadcrumb(folders, currentFolder.id) { target -> currentFolderId = target }
        }
        LibraryCard(
            Modifier.fillMaxWidth().weight(1f).padding(horizontal = 14.dp).padding(top = 2.dp),
            undoVisible = undoVisible ?: undoSpace.visible,
        ) {
            if (query.isBlank()) {
                val childFolders = BookmarkTree.children(folders, effectiveFolderId)
                val childBookmarks = BookmarkTree.bookmarksIn(items, effectiveFolderId)
                if (childFolders.isEmpty() && childBookmarks.isEmpty()) {
                    LibraryEmpty(if (currentFolder == null) "还没有书签" else "文件夹是空的")
                } else {
                    LibraryList {
                        itemsIndexed(
                            childFolders,
                            key = { _, folder -> "bookmark-folder:${folder.id}" },
                        ) { index, folder ->
                            FolderRow(
                                folder = folder,
                                subtitle = "${BookmarkTree.itemCount(items, folders, folder.id)} 项",
                                showDivider = index < childFolders.lastIndex || childBookmarks.isNotEmpty(),
                                onClick = { currentFolderId = folder.id },
                                onMore = { folderActionTarget = folder },
                            )
                        }
                        itemsIndexed(childBookmarks, key = { _, bookmark -> bookmark.id }) { index, bookmark ->
                            SwipeDeleteRow(onDelete = { deleteBookmark(bookmark.id) }) {
                                BookmarkRow(
                                    bookmark = bookmark,
                                    showDivider = index < childBookmarks.lastIndex,
                                    onClick = { onOpen(bookmark.url) },
                                    onMore = { actionTarget = bookmark },
                                )
                            }
                        }
                    }
                }
            } else {
                val matchedFolders = remember(query, folders) {
                    BookmarkTree.flatten(folders).map { it.first }
                        .filter { PinyinMatcher.matches(it.name, query) }
                }
                val hits = remember(items, folders, query) {
                    BookmarkGrouping.search(items, folders, query)
                }
                if (matchedFolders.isEmpty() && hits.isEmpty()) {
                    LibraryEmpty("没有匹配的书签")
                } else {
                    LibraryList {
                        itemsIndexed(
                            matchedFolders,
                            key = { _, folder -> "search-folder:${folder.id}" },
                        ) { index, folder ->
                            FolderRow(
                                folder = folder,
                                subtitle = folderPathText(folders, folder.id),
                                showDivider = index < matchedFolders.lastIndex || hits.isNotEmpty(),
                                onClick = {
                                    query = ""
                                    currentFolderId = folder.id
                                },
                                onMore = { folderActionTarget = folder },
                            )
                        }
                        itemsIndexed(hits, key = { _, hit -> hit.bookmark.id }) { index, hit ->
                            val url = SuggestionEngine.displayUrl(hit.bookmark.url)
                            SwipeDeleteRow(onDelete = { deleteBookmark(hit.bookmark.id) }) {
                                BookmarkRow(
                                    bookmark = hit.bookmark,
                                    subtitle = if (hit.folderPath.isBlank()) url else "${hit.folderPath} · $url",
                                    showDivider = index < hits.lastIndex,
                                    onClick = { onOpen(hit.bookmark.url) },
                                    onMore = { actionTarget = hit.bookmark },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    val target = actionTarget
    if (target != null) {
        BookmarkActionSheet(
            bookmark = target,
            onDismiss = { actionTarget = null },
            onEdit = {
                actionTarget = null
                editingTarget = target
            },
            onMoveTo = {
                actionTarget = null
                movingBookmarkTarget = target
            },
            onToggleFavorite = {
                onUpdate(target.copy(isFavorite = !target.isFavorite))
                actionTarget = null
            },
            onDelete = {
                deleteBookmark(target.id)
                actionTarget = null
            },
        )
    }

    val editing = editingTarget
    if (editing != null) {
        BookmarkEditorSheet(
            bookmark = editing,
            onDismiss = { editingTarget = null },
            onSave = {
                onUpdate(it)
                editingTarget = null
            },
        )
    }

    val movingBookmark = movingBookmarkTarget
    if (movingBookmark != null) {
        MoveToFolderSheet(
            folders = folders,
            movingFolderId = null,
            currentParentId = movingBookmark.folderId,
            onDismiss = { movingBookmarkTarget = null },
            onPick = { folderId ->
                onMoveBookmark(movingBookmark.id, folderId)
                movingBookmarkTarget = null
            },
        )
    }

    val folderTarget = folderActionTarget
    if (folderTarget != null) {
        BookmarkFolderActionSheet(
            folder = folderTarget,
            onDismiss = { folderActionTarget = null },
            onRename = {
                folderActionTarget = null
                renamingFolderTarget = folderTarget
            },
            onMoveTo = {
                folderActionTarget = null
                movingFolderTarget = folderTarget
            },
            onDelete = {
                folderActionTarget = null
                if (BookmarkTree.itemCount(items, folders, folderTarget.id) == 0) {
                    onDeleteFolder(folderTarget.id)
                } else {
                    deletingFolderTarget = folderTarget
                }
            },
        )
    }

    val renaming = renamingFolderTarget
    if (renaming != null) {
        FolderNameSheet(
            title = "重命名文件夹",
            initial = renaming.name,
            validate = { name ->
                BookmarkTree.validateFolderName(folders, renaming.parentId, name, excludeId = renaming.id)
            },
            onDismiss = { renamingFolderTarget = null },
            onConfirm = { name ->
                onRenameFolder(renaming.id, name)
                renamingFolderTarget = null
            },
        )
    }

    if (showNewFolderSheet) {
        FolderNameSheet(
            title = "新建文件夹",
            initial = "",
            validate = { name -> BookmarkTree.validateFolderName(folders, effectiveFolderId, name) },
            onDismiss = { showNewFolderSheet = false },
            onConfirm = { name ->
                if (onCreateFolder(name, effectiveFolderId) != null) showNewFolderSheet = false
            },
        )
    }

    val movingFolder = movingFolderTarget
    if (movingFolder != null) {
        MoveToFolderSheet(
            folders = folders,
            movingFolderId = movingFolder.id,
            currentParentId = movingFolder.parentId,
            onDismiss = { movingFolderTarget = null },
            onPick = { parentId ->
                onMoveFolder(movingFolder.id, parentId)
                movingFolderTarget = null
            },
        )
    }

    val deleting = deletingFolderTarget
    if (deleting != null) {
        DeleteFolderSheet(
            folder = deleting,
            bookmarkCount = items.count { it.folderId == deleting.id },
            folderCount = folders.count { it.parentId == deleting.id },
            parentName = folders.firstOrNull { it.id == deleting.parentId }?.name ?: "书签",
            onDismiss = { deletingFolderTarget = null },
            onConfirm = {
                onDeleteFolder(deleting.id)
                deletingFolderTarget = null
            },
        )
    }
}

/** 「书签 › 工作 › 项目」：前段可点回跳，最后一段是当前文件夹。 */
@Composable
private fun BookmarkBreadcrumb(
    folders: List<BookmarkFolder>,
    currentFolderId: Long,
    onNavigate: (Long?) -> Unit,
) {
    val path = remember(folders, currentFolderId) { BookmarkTree.path(folders, currentFolderId) }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
            .padding(start = 18.dp, end = 18.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "书签",
            color = LyAccent,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { onNavigate(null) }
                .padding(horizontal = 2.dp, vertical = 2.dp),
        )
        path.forEachIndexed { index, folder ->
            Text("›", color = LyTextTertiary, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 6.dp))
            val isCurrent = index == path.lastIndex
            Text(
                folder.name,
                color = if (isCurrent) LyText else LyAccent,
                fontSize = 13.sp,
                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                modifier = if (isCurrent) {
                    Modifier.padding(horizontal = 2.dp, vertical = 2.dp)
                } else {
                    Modifier.clip(RoundedCornerShape(6.dp)).clickable { onNavigate(folder.id) }
                        .padding(horizontal = 2.dp, vertical = 2.dp)
                },
            )
        }
    }
}

private fun folderPathText(folders: List<BookmarkFolder>, folderId: Long): String =
    (listOf("书签") + BookmarkTree.path(folders, folderId).map { it.name }).joinToString(" › ")

@Composable
fun HistoryPage(
    items: List<HistoryEntry>,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    onDelete: (String) -> Unit,
    onClear: () -> Unit,
    now: Long = System.currentTimeMillis(),
    initialQuery: String = "",
    undoVisible: Boolean? = null,
    onWallpaper: Boolean = false,
) {
    val undoSpace = rememberUndoSpace({ key -> items.any { it.url == key } })
    val deleteEntry: (String) -> Unit = { url -> undoSpace.deleted(url); onDelete(url) }
    var query by rememberSaveable { mutableStateOf(initialQuery) }
    var confirmClear by remember { mutableStateOf(false) }
    val filtered = remember(items, query) { HistoryGrouping.filter(items, query) }
    val groups = remember(filtered, now) { HistoryGrouping.group(filtered, now) }
    // 0.3.21 问题 5：悬浮日期要知道第一个可见项属于哪个分组，把 listState 提升到本页持有。
    val listState = rememberLazyListState()
    // 当前分组的 label：只在列表可滚动时显示（短列表不显示）；groups 为空时不显示。
    // 每组占 1 个 header item + N 个 row item，另有末尾 1 个让位 item。
    val floatingDate by remember(groups) {
        derivedStateOf {
            if (!listState.canScrollForward && !listState.canScrollBackward) null
            else {
                var remaining = listState.firstVisibleItemIndex
                var found: String? = null
                for (group in groups) {
                    val size = 1 + group.entries.size
                    if (remaining < size) { found = group.label; break }
                    remaining -= size
                }
                // 滚到最底、第一个可见项是末尾让位项时，仍显示最后一组
                found ?: groups.lastOrNull()?.label
            }
        }
    }

    LibraryPage(
        title = "历史",
        onWallpaper = onWallpaper,
        onBack = onBack,
        searchQuery = query,
        onSearchChange = { query = it },
        trailing = {
            if (items.isNotEmpty()) {
                TextButton(onClick = { confirmClear = true }) {
                    Text("清除", color = LyAccent, fontSize = 15.sp)
                }
            }
        },
    ) {
        LibraryCard(
            Modifier.fillMaxWidth().weight(1f).padding(horizontal = 14.dp).padding(top = 2.dp),
            undoVisible = undoVisible ?: undoSpace.visible,
        ) {
            Box(Modifier.fillMaxSize()) {
                if (groups.isEmpty()) {
                    LibraryEmpty(if (items.isEmpty()) "还没有历史记录" else "没有匹配的历史记录")
                } else {
                    LibraryList(listState = listState) {
                        groups.forEach { group ->
                            item(key = "history-day:${group.date}") { HistoryDayHeader(group.label) }
                            itemsIndexed(group.entries, key = { _, entry -> entry.url }) { index, entry ->
                                SwipeDeleteRow(onDelete = { deleteEntry(entry.url) }) {
                                    HistoryRow(
                                        entry = entry,
                                        showDivider = index < group.entries.lastIndex,
                                        onClick = { onOpen(entry.url) },
                                    )
                                }
                            }
                        }
                    }
                    // 悬浮日期：左上角、搜索栏下方的小标签，只做显示、不消费触摸
                    val label = floatingDate
                    if (label != null) {
                        HistoryFloatingDate(label, Modifier.align(Alignment.TopStart).padding(start = 20.dp, top = 8.dp))
                    }
                }
            }
        }
    }

    if (confirmClear) {
        ClearHistorySheet(
            onDismiss = { confirmClear = false },
            onConfirm = {
                onClear()
                confirmClear = false
            },
        )
    }
}

@Composable
fun RecentPage(
    items: List<HistoryEntry>,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    onDelete: (String) -> Unit,
    initialQuery: String = "",
    undoVisible: Boolean? = null,
    onWallpaper: Boolean = false,
) = RankedHistoryPage("最近", "最近没有浏览过的页面", items, onBack, onOpen, onDelete, initialQuery = initialQuery, undoVisible = undoVisible, onWallpaper = onWallpaper)

@Composable
fun FrequentPage(
    items: List<HistoryEntry>,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    onDelete: (String) -> Unit,
    initialQuery: String = "",
    undoVisible: Boolean? = null,
    onWallpaper: Boolean = false,
) = RankedHistoryPage(
    "常用", "常用站点会在多次访问后出现", items, onBack, onOpen, onDelete,
    showVisitCount = true, initialQuery = initialQuery, undoVisible = undoVisible, onWallpaper = onWallpaper,
)

@Composable
private fun RankedHistoryPage(
    title: String,
    empty: String,
    items: List<HistoryEntry>,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    onDelete: (String) -> Unit,
    showVisitCount: Boolean = false,
    initialQuery: String = "",
    undoVisible: Boolean? = null,
    onWallpaper: Boolean = false,
) {
    val undoSpace = rememberUndoSpace({ key -> items.any { it.url == key } })
    val deleteEntry: (String) -> Unit = { url -> undoSpace.deleted(url); onDelete(url) }
    var query by rememberSaveable { mutableStateOf(initialQuery) }
    val filtered = remember(items, query) { HistoryGrouping.filter(items, query) }
    LibraryPage(
        title = title,
        onWallpaper = onWallpaper,
        onBack = onBack,
        searchQuery = query,
        onSearchChange = { query = it },
    ) {
        LibraryCard(
            Modifier.fillMaxWidth().weight(1f).padding(horizontal = 14.dp).padding(top = 8.dp),
            undoVisible = undoVisible ?: undoSpace.visible,
        ) {
            if (filtered.isEmpty()) {
                LibraryEmpty(if (items.isEmpty()) empty else "没有匹配的记录")
            } else {
                LibraryList {
                    itemsIndexed(filtered, key = { _, entry -> entry.url }) { index, entry ->
                        SwipeDeleteRow(onDelete = { deleteEntry(entry.url) }) {
                            HistoryRow(
                                entry = entry,
                                showVisitCount = showVisitCount,
                                showDivider = index < filtered.lastIndex,
                                onClick = { onOpen(entry.url) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ReadingListPage(
    items: List<ReadingListItem>,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    onMarkRead: (String, Boolean) -> Unit,
    onDelete: (String) -> Unit,
    onWallpaper: Boolean = false,
) {
    val unread = remember(items) { items.filter { !it.isRead } }
    val read = remember(items) { items.filter { it.isRead } }
    LibraryPage(title = "阅读列表", onWallpaper = onWallpaper, onBack = onBack) {
        LibraryCard(
            Modifier.fillMaxWidth().weight(1f).padding(horizontal = 14.dp).padding(top = 8.dp),
        ) {
            if (items.isEmpty()) {
                LibraryEmpty("阅读列表是空的")
            } else {
                LibraryList {
                    if (unread.isNotEmpty()) {
                        item(key = "reading-unread") { ListSectionHeader("未读", unread.size) }
                        itemsIndexed(unread, key = { _, item -> "unread:${item.url}" }) { index, item ->
                            SwipeDeleteRow(onDelete = { onDelete(item.url) }) {
                                ReadingRow(
                                    item = item,
                                    showDivider = index < unread.lastIndex,
                                    onClick = {
                                        if (!item.isRead) onMarkRead(item.url, true)
                                        onOpen(item.url)
                                    },
                                    onToggleRead = { onMarkRead(item.url, !item.isRead) },
                                )
                            }
                        }
                    }
                    if (read.isNotEmpty()) {
                        item(key = "reading-read") { ListSectionHeader("已读", read.size) }
                        itemsIndexed(read, key = { _, item -> "read:${item.url}" }) { index, item ->
                            SwipeDeleteRow(onDelete = { onDelete(item.url) }) {
                                ReadingRow(
                                    item = item,
                                    showDivider = index < read.lastIndex,
                                    onClick = { onOpen(item.url) },
                                    onToggleRead = { onMarkRead(item.url, !item.isRead) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DownloadsPage(
    items: List<DownloadItem>,
    onBack: () -> Unit,
    onOpenFile: (DownloadItem) -> Unit = {},
    onDelete: (String) -> Unit = {},
    onRefresh: () -> Unit = {},
    autoRefresh: Boolean = true,
    /** 0.3.2：失败 / 已取消的下载重试。 */
    onRetry: (DownloadItem) -> Unit = {},
    /** 0.3.2：取消进行中的下载。 */
    onCancel: (DownloadItem) -> Unit = {},
    onPause: (DownloadItem) -> Unit = {},
    onResume: (DownloadItem) -> Unit = {},
    onRename: (DownloadItem, String) -> Unit = { _, _ -> },
    onRedownload: (DownloadItem) -> Unit = {},
    onCopyLink: (DownloadItem) -> Unit = {},
    onShare: (DownloadItem) -> Unit = {},
    onDeleteConfirmed: (DownloadItem, Boolean) -> Unit = { item, _ -> onDelete(item.id) },
    nowMs: Long = System.currentTimeMillis(),
    timeZone: TimeZone = TimeZone.getDefault(),
    onWallpaper: Boolean = false,
) {
    val active = items.any {
        it.status == DownloadStatus.QUEUED || it.status == DownloadStatus.RUNNING || it.status == DownloadStatus.PAUSED
    }
    LaunchedEffect(Unit) { onRefresh() }
    LaunchedEffect(active, autoRefresh) {
        if (!autoRefresh || !active) return@LaunchedEffect
        while (true) {
            delay(1_000)
            onRefresh()
        }
    }
    val totalSpeed = DownloadSpeedTracker.totalBytesPerSec(items)
    var menuItem by remember { mutableStateOf<DownloadItem?>(null) }
    var renameItem by remember { mutableStateOf<DownloadItem?>(null) }
    var deleteItem by remember { mutableStateOf<DownloadItem?>(null) }

    // 0.4.0（Issue #23）：下载记录搜索与多条件筛选。
    var searchActive by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by remember { mutableStateOf(DownloadFilter()) }
    var showFilter by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val searchFocus = remember { FocusRequester() }
    val effectiveFilter = remember(filter, query) { filter.copyWithQuery(query) }
    val visibleItems = remember(items, effectiveFilter, nowMs, timeZone) {
        effectiveFilter.apply(items, nowMs, timeZone)
    }
    LaunchedEffect(searchActive) {
        if (searchActive) {
            searchFocus.requestFocus()
            keyboard?.show()
        } else {
            keyboard?.hide()
        }
    }
    fun closeSearch() {
        searchActive = false
        query = ""
        keyboard?.hide()
        focusManager.clearFocus()
    }

    LibraryPage(
        title = "下载",
        onWallpaper = onWallpaper,
        onBack = onBack,
        titleContent = if (searchActive) {
            {
                DownloadSearchField(
                    query = query,
                    onQueryChange = { query = it },
                    focusRequester = searchFocus,
                )
            }
        } else null,
        titleEndPadding = if (searchActive) 58.dp else 98.dp,
        action = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!searchActive) {
                    IconButton(
                        onClick = { searchActive = true },
                        modifier = Modifier.size(40.dp).testTag("download-search-open"),
                    ) {
                        LyIcon(LyIcons.Search, "搜索下载记录", LyText, size = 22.dp)
                    }
                }
                IconButton(
                    onClick = {
                        if (searchActive) closeSearch() else showFilter = true
                    },
                    modifier = Modifier.size(40.dp).testTag(if (searchActive) "download-search-close" else "download-filter-open"),
                ) {
                    if (searchActive) {
                        LyIcon(LyIcons.Close, "关闭搜索", LyText, size = 22.dp)
                    } else {
                        Box(contentAlignment = Alignment.TopEnd) {
                            LyIcon(LyIcons.Filter, "筛选下载", if (filter.isActive) LyAccent else LyText, size = 22.dp)
                            if (filter.isActive) {
                                Box(
                                    Modifier.align(Alignment.TopEnd).size(7.dp)
                                        .clip(CircleShape).background(LyAccent),
                                )
                            }
                        }
                    }
                }
            }
        },
    ) {
        if (totalSpeed != null) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 2.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    DownloadSpeeds.formatRate(totalSpeed),
                    color = LyAccent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.testTag("download-total-speed"),
                )
            }
        }
        LibraryCard(
            Modifier.fillMaxWidth().weight(1f).padding(horizontal = 14.dp).padding(top = 8.dp),
        ) {
            when {
                items.isEmpty() -> LibraryEmpty("还没有下载")
                visibleItems.isEmpty() -> LibraryEmpty("没有符合条件的下载")
                else -> {
                    val groups = DownloadDates.group(visibleItems, nowMs, timeZone)
                    LibraryList {
                        groups.forEach { group ->
                            item(key = "sec-${group.key}") {
                                Text(
                                    group.title,
                                    color = LyTextSecondary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 4.dp)
                                        .testTag("download-section-${group.key}"),
                                )
                            }
                            itemsIndexed(group.items, key = { _, item -> item.id }) { index, item ->
                                SwipeDeleteRow(onDelete = { deleteItem = item }) {
                                    DownloadRow(
                                        item = item,
                                        speed = DownloadSpeedTracker.view(item, items),
                                        showDivider = index < group.items.lastIndex,
                                        subtitle = DownloadDates.subtitle(item, nowMs, timeZone),
                                        onOpen = { onOpenFile(item) },
                                        onRetry = { onRetry(item) },
                                        onCancel = { onCancel(item) },
                                        onLongPress = { menuItem = item },
                                        onPause = { onPause(item) },
                                        onResume = { onResume(item) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (showFilter) {
        DownloadFilterDialog(
            initial = filter,
            onDismiss = { showFilter = false },
            onApply = { next ->
                filter = next.copyWithQuery("")
                showFilter = false
            },
        )
    }
    menuItem?.let { item ->
        DownloadActionSheet(
            item = item,
            onDismiss = { menuItem = null },
            onOpen = { menuItem = null; onOpenFile(item) },
            onRename = { menuItem = null; renameItem = item },
            onRedownload = { menuItem = null; onRedownload(item) },
            onCopyLink = { menuItem = null; onCopyLink(item) },
            onShare = { menuItem = null; onShare(item) },
            onPause = { menuItem = null; onPause(item) },
            onResume = { menuItem = null; onResume(item) },
            onCancel = { menuItem = null; onCancel(item) },
            onDelete = { menuItem = null; deleteItem = item },
        )
    }
    renameItem?.let { item ->
        var value by remember(item.id) { mutableStateOf(item.fileName) }
        AlertDialog(
            onDismissRequest = { renameItem = null },
            title = { Text("重命名下载") },
            text = { OutlinedTextField(value = value, onValueChange = { value = it }, singleLine = true, label = { Text("文件名") }) },
            confirmButton = { TextButton(onClick = { onRename(item, value); renameItem = null }) { Text("保存") } },
            dismissButton = { TextButton(onClick = { renameItem = null }) { Text("取消") } },
        )
    }
    deleteItem?.let { item ->
        AlertDialog(
            onDismissRequest = { deleteItem = null },
            title = { Text("删除下载？") },
            text = {
                val active = item.status in setOf(DownloadStatus.RUNNING, DownloadStatus.QUEUED, DownloadStatus.PAUSED)
                val message = when {
                    active && item.systemDownloadId == null -> "删除记录会取消任务。是否同时删除已下载的部分文件？"
                    active -> "是否同时删除本地文件？若选择保留，系统下载可能继续，但记录会从列表移除。"
                    else -> "是否同步删除本地文件「${item.fileName}」？选择保留文件只会移除下载列表记录。"
                }
                Text(message)
            },
            confirmButton = { TextButton(onClick = { onDeleteConfirmed(item, true); deleteItem = null }) { Text("删除记录和文件") } },
            dismissButton = {
                Row {
                    TextButton(onClick = { onDeleteConfirmed(item, false); deleteItem = null }) { Text("保留文件") }
                    TextButton(onClick = { deleteItem = null }) { Text("取消") }
                }
            },
        )
    }
}

@Composable
private fun DownloadSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    focusRequester: FocusRequester,
) {
    Row(
        Modifier.fillMaxWidth().height(38.dp).clip(RoundedCornerShape(13.dp)).background(LyField)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LyIcon(LyIcons.Search, null, LyTextSecondary, size = 18.dp)
        Spacer(Modifier.width(6.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) {
                Text("搜索下载记录", color = LyTextTertiary, fontSize = 14.sp, maxLines = 1)
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = TextStyle(color = LyText, fontSize = 14.sp),
                cursorBrush = SolidColor(LyAccent),
                modifier = Modifier.fillMaxWidth().focusRequester(focusRequester).testTag("download-search-field"),
            )
        }
    }
}

@Composable
private fun DownloadFilterDialog(
    initial: DownloadFilter,
    onDismiss: () -> Unit,
    onApply: (DownloadFilter) -> Unit,
) {
    var types by remember(initial) { mutableStateOf(initial.types) }
    var time by remember(initial) { mutableStateOf(initial.time) }
    var minText by remember(initial) { mutableStateOf(DownloadFilter.formatSizeInput(initial.minBytes)) }
    var maxText by remember(initial) { mutableStateOf(DownloadFilter.formatSizeInput(initial.maxBytes)) }
    val rangeError = remember(minText, maxText) { DownloadFilter.sizeRangeError(minText, maxText) }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(LySurface)
                    .padding(16.dp).testTag("download-filter-dialog"),
            ) {
                Text("筛选下载", color = LyText, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Column(Modifier.weight(1.18f)) {
                        Text("文件类型", color = LyTextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(4.dp))
                        DownloadFileType.displayOrder.forEach { option ->
                            DownloadFilterChoiceRow(
                                label = option.label,
                                selected = option in types,
                                tag = "download-filter-type-${option.name}",
                                onClick = {
                                    types = if (option in types) types - option else types + option
                                },
                            )
                        }
                    }
                    Column(Modifier.weight(0.95f)) {
                        Text("时间", color = LyTextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(4.dp))
                        DownloadTimeRange.displayOrder.forEach { option ->
                            DownloadFilterChoiceRow(
                                label = option.label,
                                selected = time == option,
                                tag = "download-filter-time-${option.name}",
                                onClick = { time = option },
                            )
                        }
                    }
                    Column(Modifier.weight(1.12f)) {
                        Text("大小范围 (MB)", color = LyTextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(4.dp))
                        DownloadSizeField(
                            value = minText,
                            hint = "最小",
                            tag = "download-filter-min",
                            onValueChange = { minText = it },
                        )
                        Spacer(Modifier.height(8.dp))
                        DownloadSizeField(
                            value = maxText,
                            hint = "最大",
                            tag = "download-filter-max",
                            onValueChange = { maxText = it },
                        )
                        Spacer(Modifier.height(6.dp))
                        Text("留空表示不限", color = LyTextTertiary, fontSize = 10.sp, lineHeight = 13.sp)
                    }
                }
                if (rangeError != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(rangeError, color = DeleteRed, fontSize = 11.sp)
                }
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = {
                        types = emptySet()
                        time = DownloadTimeRange.ANY
                        minText = ""
                        maxText = ""
                    }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)) {
                        Text("重置")
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                        Text("取消")
                    }
                    Spacer(Modifier.width(4.dp))
                    Button(
                        onClick = {
                            onApply(
                                DownloadFilter(
                                    types = types,
                                    time = time,
                                    minBytes = DownloadFilter.parseSizeBytes(minText),
                                    maxBytes = DownloadFilter.parseSizeBytes(maxText),
                                ),
                            )
                        },
                        enabled = rangeError == null,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    ) {
                        Text("应用")
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadFilterChoiceRow(
    label: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().height(30.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick)
            .testTag(tag).padding(horizontal = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(16.dp).clip(RoundedCornerShape(4.dp)).background(if (selected) LyAccent else LyField),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) LyIcon(LyIcons.Check, null, Color.White, size = 12.dp)
        }
        Spacer(Modifier.width(5.dp))
        Text(label, color = if (selected) LyText else LyTextSecondary, fontSize = 12.sp, maxLines = 1)
    }
}

@Composable
private fun DownloadSizeField(
    value: String,
    hint: String,
    tag: String,
    onValueChange: (String) -> Unit,
) {
    Box(
        Modifier.fillMaxWidth().height(34.dp).clip(RoundedCornerShape(9.dp)).background(LyField)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (value.isEmpty()) Text(hint, color = LyTextTertiary, fontSize = 12.sp)
        BasicTextField(
            value = value,
            onValueChange = { next ->
                if (next.length <= 10 && next.all { it.isDigit() || it == '.' }) onValueChange(next)
            },
            singleLine = true,
            textStyle = TextStyle(color = LyText, fontSize = 13.sp),
            cursorBrush = SolidColor(LyAccent),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth().testTag(tag),
        )
    }
}

@Composable
private fun DownloadActionSheet(
    item: DownloadItem,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onRedownload: () -> Unit,
    onCopyLink: () -> Unit,
    onShare: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
) {
    LyBottomSheet(title = item.fileName, onDismiss = onDismiss) {
        val open = DownloadActions.enabled(DownloadActions.Action.OPEN, item)
        val rename = DownloadActions.enabled(DownloadActions.Action.RENAME, item)
        val redownload = DownloadActions.enabled(DownloadActions.Action.REDOWNLOAD, item)
        val copyLink = DownloadActions.enabled(DownloadActions.Action.COPY_LINK, item)
        val share = DownloadActions.enabled(DownloadActions.Action.SHARE, item)
        val pause = DownloadActions.enabled(DownloadActions.Action.PAUSE, item)
        val resume = DownloadActions.enabled(DownloadActions.Action.RESUME, item)
        val cancel = DownloadActions.enabled(DownloadActions.Action.CANCEL, item)
        SheetActionRow(LyIcons.File, "打开", enabled = open, onClick = onOpen)
        SheetActionRow(LyIcons.Rename, "重命名", enabled = rename, onClick = onRename)
        SheetActionRow(LyIcons.Download, "重新下载", enabled = redownload, onClick = onRedownload)
        SheetActionRow(LyIcons.Copy, "复制下载链接", enabled = copyLink, onClick = onCopyLink)
        SheetActionRow(LyIcons.Share, "分享", enabled = share, onClick = onShare)
        if (pause) SheetActionRow(LyIcons.Pause, "暂停下载", onClick = onPause)
        if (resume) SheetActionRow(LyIcons.Play, "继续下载", onClick = onResume)
        if (cancel) SheetActionRow(LyIcons.Close, "取消下载", onClick = onCancel)
        SheetActionRow(LyIcons.Delete, "删除…", tint = DeleteRed, textColor = DeleteRed, onClick = onDelete)
    }
}

@Composable
private fun LibraryPage(
    title: String,
    onBack: () -> Unit,
    onWallpaper: Boolean = false,
    searchQuery: String? = null,
    onSearchChange: (String) -> Unit = {},
    trailing: (@Composable RowScope.() -> Unit)? = null,
    action: (@Composable () -> Unit)? = null,
    titleContent: (@Composable () -> Unit)? = null,
    titleEndPadding: androidx.compose.ui.unit.Dp? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    FullPage(title, onBack, onWallpaper = onWallpaper, action = action, titleContent = titleContent, titleEndPadding = titleEndPadding) {
        if (searchQuery != null) {
            Row(
                Modifier.fillMaxWidth().padding(start = 14.dp, end = 8.dp, top = 2.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SearchField(searchQuery, onSearchChange, Modifier.weight(1f))
                trailing?.invoke(this)
            }
        }
        content()
    }
}

@Composable
private fun SearchField(value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier) {
    GlassSurface(modifier.height(44.dp), RoundedCornerShape(14.dp), GlassStyle.Bar, shadow = false) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LyIcon(LyIcons.Search, null, LyTextTertiary, size = 20.dp)
            Spacer(Modifier.size(8.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) {
                    Text("搜索", color = LyTextTertiary, fontSize = 16.sp)
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    textStyle = TextStyle(color = LyText, fontSize = 16.sp),
                    cursorBrush = SolidColor(LyAccent),
                )
            }
            if (value.isNotEmpty()) {
                Box(
                    Modifier.size(26.dp).clip(CircleShape).clickable { onValueChange("") },
                    contentAlignment = Alignment.Center,
                ) {
                    LyIcon(LyIcons.Clear, "清除搜索", LyTextTertiary, size = 17.dp)
                }
            }
        }
    }
}

/*
 * 资料页卡片（0.2.7）：
 *  - 内容比可用高度短（含空状态、搜索结果）：iOS 分组列表式，卡片在最后一行 + 16dp 处结束，四角同为 22dp，下面露出页面底色；
 *  - 内容够长、需要滚动：卡片铺到屏幕底边（导航栏/手势条后面），只圆上两角，列表末尾放与行同色的让位项。
 * 两种形态之间卡片高度和下圆角做 220ms 动画，删行到变短时卡片平滑收起，不跳。
 * 撤销条显示期间（[LibraryCard] 的 undoVisible），让位加高到撤销条上沿以上，最后一行可滚到撤销条上方。
 */
internal const val LIBRARY_CARD_TAG = "library-card"
private val CardRadius = 22.dp
private val ShortTail = 16.dp
/** 与 UndoBar 一致：高 54dp，底边距 max(floatingBottomInset, 16dp) + 8dp；再留 8dp 间隙。 */
private val UndoBarHeight = 54.dp

@Stable
private class LibraryCardState {
    /** 列表模式（[LibraryList]）还是静态内容（[LibraryEmpty]）。 */
    var isList by mutableStateOf(false)
    /** 静态内容的自然高度。 */
    var staticHeight by mutableStateOf(0.dp)
    /** 列表内容是否短到不需要滚动（以及此时卡片应有的高度）。 */
    var shortHeight by mutableStateOf<Dp?>(null)
    var undoVisible by mutableStateOf(false)
    var fullHeight by mutableStateOf(0.dp)
}

private val LocalLibraryCard = staticCompositionLocalOf<LibraryCardState?> { null }

@Composable
private fun LibraryCard(modifier: Modifier, undoVisible: Boolean = false, content: @Composable () -> Unit) {
    val state = remember { LibraryCardState() }
    SideEffect { state.undoVisible = undoVisible }
    BoxWithConstraints(modifier) {
        val full = maxHeight
        SideEffect { state.fullHeight = full }
        val long = state.isList && state.shortHeight == null
        val target = when {
            long -> maxHeight
            state.isList -> state.shortHeight ?: maxHeight
            else -> state.staticHeight
        }.coerceAtMost(maxHeight)
        // 首次出现直接定高，之后的高度变化才做动画。
        var settled by remember { mutableStateOf(false) }
        val height by animateDpAsState(target, if (settled) tween(220) else snap(), label = "libraryCardHeight")
        val bottomRadius by animateDpAsState(if (long) 0.dp else CardRadius, if (settled) tween(220) else snap(), label = "libraryCardRadius")
        LaunchedEffect(target) { if (target > 0.dp) { delay(32); settled = true } }
        val shape = RoundedCornerShape(CardRadius, CardRadius, bottomRadius, bottomRadius)
        GlassSurface(Modifier.fillMaxWidth().height(height).testTag(LIBRARY_CARD_TAG), shape, GlassStyle.Card) {
            CompositionLocalProvider(LocalLibraryCard provides state) {
                Box(Modifier.fillMaxSize()) { content() }
            }
        }
    }
}

/** 卡片里的空状态 / 无结果提示：按自然高度定卡片高度（四角圆角）。 */
@Composable
private fun LibraryEmpty(text: String) {
    val state = LocalLibraryCard.current
    val density = LocalDensity.current
    SideEffect { state?.isList = false }
    // 不受卡片当前高度约束地量自身高度（卡片初始为 0 高时也能量出来）。
    Box(Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true).onSizeChanged { state?.staticHeight = with(density) { it.height.toDp() } }) {
        EmptyHint(text)
    }
}

/**
 * 资料页列表：顶部 6dp；末尾一项是与行同色（LySurface）的让位：
 *  - 短列表：16dp（卡片就在这里结束）；
 *  - 长列表：浮动控件安全区 floatingBottomInset()（导航栏 / 手势条 / 刘海，至少 12dp）+ 16dp；
 *  - 撤销条显示时：撤销条上沿 + 8dp。
 * 用末尾项而不是 contentPadding：行是不透明 LySurface（左滑删除需要），玻璃模式下 contentPadding 会露出一截灰色玻璃底。
 * [listState] 可由调用方传入（0.3.21 历史页悬浮日期需要读第一个可见项），默认内部创建。
 */
internal const val LIBRARY_LIST_TAG = "library-list"

@Composable
internal fun LibraryList(listState: LazyListState = rememberLazyListState(), content: LazyListScope.() -> Unit) {
    val card = LocalLibraryCard.current
    val density = LocalDensity.current
    SideEffect { card?.isList = true }

    val inset = floatingBottomInset()
    val undoReserve = maxOf(inset, 16.dp) + 8.dp + UndoBarHeight + 8.dp
    val undoVisible = card?.undoVisible == true
    val longTail = if (undoVisible) undoReserve else inset + ShortTail
    val isShort = card?.shortHeight != null
    val tail by animateDpAsState(if (isShort) ShortTail else longTail, tween(220), label = "libraryListTail")

    // 内容是否短：所有项都已排布、没有滚动，且「最后一行 + 16dp」仍在底部让位（导航栏或撤销条）之上。
    if (card != null) {
        LaunchedEffect(listState, card, density) {
            snapshotFlow {
                val info = listState.layoutInfo
                val items = info.visibleItemsInfo
                val all = info.totalItemsCount >= 2 && items.size == info.totalItemsCount &&
                    listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
                if (!all) {
                    null
                } else {
                    val lastRow = items[items.size - 2] // 最后一项是让位
                    val rowsEndPx = lastRow.offset + lastRow.size - info.viewportStartOffset
                    val shortH = with(density) { rowsEndPx.toDp() } + ShortTail
                    val reserve = if (card.undoVisible) undoReserve else inset
                    if (shortH + reserve <= card.fullHeight) shortH else null
                }
            }.collect { card.shortHeight = it }
        }
    }

    // 撤销条出现时，若列表已在最底，把多出的让位滚出来，最后一行停在撤销条上方。
    LaunchedEffect(undoVisible) {
        if (undoVisible && !isShort && !listState.canScrollForward) {
            delay(240)
            listState.animateScrollBy(with(density) { (undoReserve - inset - ShortTail).toPx() }.coerceAtLeast(0f))
        }
    }

    LazyColumn(Modifier.fillMaxSize().testTag(LIBRARY_LIST_TAG), state = listState, contentPadding = PaddingValues(top = 6.dp)) {
        content()
        item(key = "library-bottom-inset") {
            Spacer(Modifier.fillMaxWidth().height(tail).background(LySurface))
        }
    }
}

/**
 * 撤销条可见性的本地镜像：撤销条由 BrowserScreen 在调用 onDelete 后显示 [UNDO_DURATION_MS]，
 * 撤销后被删项会回到列表。这里在 onDelete 时开始计时，计时结束或被删项重新出现时结束。
 * [previewVisible] 只给截图测试用。
 */
@Stable
private class UndoSpaceTracker {
    var pulse by mutableIntStateOf(0)
    var lastKey: Any? = null
    /** 被删项已从列表消失过（之后再出现 = 用户点了撤销）。 */
    var seenGone = false
    var visible by mutableStateOf(false)
    fun deleted(key: Any) { lastKey = key; seenGone = false; pulse++ }
}

@Composable
private fun rememberUndoSpace(present: (Any) -> Boolean, previewVisible: Boolean = false): UndoSpaceTracker {
    val tracker = remember { UndoSpaceTracker().also { it.visible = previewVisible } }
    LaunchedEffect(tracker.pulse) {
        if (tracker.pulse == 0) return@LaunchedEffect
        tracker.visible = true
        delay(UNDO_DURATION_MS.toLong())
        tracker.visible = false
    }
    val key = tracker.lastKey
    SideEffect {
        if (key != null) {
            if (!present(key)) tracker.seenGone = true
            else if (tracker.seenGone && tracker.visible) tracker.visible = false
        }
    }
    return tracker
}

@Composable
private fun HistoryDayHeader(label: String) {
    Text(
        label,
        color = LyTextSecondary,
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 4.dp),
    )
}

/** 历史页悬浮日期（0.3.21 问题 5）：左上角、搜索栏下方的小标签，只做显示、不消费触摸。 */
internal const val HISTORY_FLOATING_DATE_TAG = "history-floating-date"

@Composable
private fun HistoryFloatingDate(label: String, modifier: Modifier = Modifier) {
    // 非玻璃模式下底色用 LyField（比卡片白底略深，芯片看得出托底）；玻璃模式走玻璃填充。
    GlassSurface(modifier, RoundedCornerShape(12.dp), GlassStyle.Backing, solidColor = LyField, shadow = false) {
        Text(
            label,
            color = LyText,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp).testTag(HISTORY_FLOATING_DATE_TAG),
        )
    }
}

@Composable
private fun FolderRow(
    folder: BookmarkFolder,
    subtitle: String,
    showDivider: Boolean,
    onClick: () -> Unit,
    onMore: () -> Unit,
) {
    LibraryRow(
        title = folder.name,
        subtitle = subtitle,
        showDivider = showDivider,
        onClick = onClick,
        leading = {
            Box(
                Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(LyField),
                contentAlignment = Alignment.Center,
            ) {
                LyIcon(LyIcons.Folder, null, LyAccent, size = 21.dp)
            }
        },
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(38.dp).clip(CircleShape).clickable(onClick = onMore),
                    contentAlignment = Alignment.Center,
                ) {
                    LyIcon(LyIcons.More, "文件夹操作", LyTextTertiary, size = 22.dp)
                }
                LyIcon(LyIcons.Chevron, null, LyTextTertiary, size = 18.dp)
            }
        },
    )
}

@Composable
private fun BookmarkRow(
    bookmark: Bookmark,
    showDivider: Boolean,
    onClick: () -> Unit,
    onMore: () -> Unit,
    subtitle: String = SuggestionEngine.displayUrl(bookmark.url),
) {
    LibraryRow(
        title = bookmark.title.ifBlank { SuggestionEngine.displayUrl(bookmark.url) },
        subtitle = subtitle,
        showDivider = showDivider,
        onClick = onClick,
        leading = {
            SiteIcon(
                url = bookmark.url,
                title = bookmark.title,
                size = 38.dp,
                shape = RoundedCornerShape(10.dp),
                fallbackBackground = Color(FavoriteTiles.colorFor(bookmark)),
                permanent = true,
            )
        },
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (bookmark.isFavorite) {
                    LyIcon(LyIcons.StarFilled, "已收藏", FavoriteGold, size = 18.dp)
                    Spacer(Modifier.size(4.dp))
                }
                Box(
                    Modifier.size(38.dp).clip(CircleShape).clickable(onClick = onMore),
                    contentAlignment = Alignment.Center,
                ) {
                    LyIcon(LyIcons.More, "更多操作", LyTextTertiary, size = 22.dp)
                }
            }
        },
    )
}

@Composable
private fun HistoryRow(
    entry: HistoryEntry,
    showDivider: Boolean,
    showVisitCount: Boolean = false,
    onClick: () -> Unit,
) {
    val subtitle = buildString {
        if (showVisitCount) append("访问 ${entry.visitCount} 次 · ")
        append(SuggestionEngine.displayUrl(entry.url))
    }
    LibraryRow(
        title = entry.title.ifBlank { SuggestionEngine.displayUrl(entry.url) },
        subtitle = subtitle,
        showDivider = showDivider,
        onClick = onClick,
        trailing = {
            Text(hhmm(entry.lastVisitedAt), color = LyTextTertiary, fontSize = 12.sp)
        },
    )
}

@Composable
private fun LibraryRow(
    title: String,
    subtitle: String?,
    showDivider: Boolean,
    onClick: () -> Unit,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    // 行本身必须有不透明底色，否则左滑删除的红色背景会在未滑动时从透明行下方透出。
    Column(Modifier.background(LySurface)) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onClick)
                .padding(start = 16.dp, end = 10.dp, top = 9.dp, bottom = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leading != null) {
                leading()
                Spacer(Modifier.size(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(title, color = LyText, fontSize = 16.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                if (!subtitle.isNullOrBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        subtitle,
                        color = LyTextSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                }
            }
            if (trailing != null) {
                Spacer(Modifier.size(8.dp))
                trailing()
            }
        }
        if (showDivider) {
            HorizontalDivider(
                Modifier.padding(start = if (leading != null) 66.dp else 18.dp, end = 16.dp),
                color = LyDivider,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeDeleteRow(onDelete: () -> Unit, content: @Composable RowScope.() -> Unit) {
    val state = rememberSwipeToDismissBoxState(positionalThreshold = { total -> total * 0.35f })
    // 撤销删除后同一 key 的行会回来，LazyColumn 会恢复它「已滑走」的保存状态；进入组合时复位，避免空白红条
    LaunchedEffect(Unit) { if (state.currentValue != SwipeToDismissBoxValue.Settled) state.snapTo(SwipeToDismissBoxValue.Settled) }
    SwipeToDismissBox(
        state = state,
        backgroundContent = {
            Row(
                Modifier.fillMaxSize().background(DeleteRed).padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LyIcon(LyIcons.Delete, null, Color.White, size = 20.dp)
                Spacer(Modifier.size(6.dp))
                Text("删除", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
        },
        enableDismissFromStartToEnd = false,
        onDismiss = { value -> if (value == SwipeToDismissBoxValue.EndToStart) onDelete() },
        content = content,
    )
}

@Composable
private fun BookmarkActionSheet(
    bookmark: Bookmark,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onMoveTo: () -> Unit,
    onToggleFavorite: () -> Unit,
    onDelete: () -> Unit,
) {
    LyBottomSheet(title = bookmark.title.ifBlank { SuggestionEngine.displayUrl(bookmark.url) }, onDismiss = onDismiss) {
        Text(
            SuggestionEngine.displayUrl(bookmark.url),
            color = LyTextSecondary,
            fontSize = 13.sp,
            modifier = Modifier.padding(start = 6.dp, end = 6.dp, bottom = 10.dp),
        )
        SheetActionRow(LyIcons.Edit, "编辑标题与网址", onClick = onEdit)
        HorizontalDivider(Modifier.padding(horizontal = 6.dp), color = LyDivider)
        SheetActionRow(LyIcons.MoveTo, "移动到…", onClick = onMoveTo)
        HorizontalDivider(Modifier.padding(horizontal = 6.dp), color = LyDivider)
        SheetActionRow(
            LyIcons.Star,
            if (bookmark.isFavorite) "取消收藏" else "设为收藏",
            tint = if (bookmark.isFavorite) FavoriteGold else LyTextSecondary,
            onClick = onToggleFavorite,
        )
        HorizontalDivider(Modifier.padding(horizontal = 6.dp), color = LyDivider)
        SheetActionRow(LyIcons.Delete, "删除书签", tint = DeleteRed, textColor = DeleteRed, onClick = onDelete)
    }
}

@Composable
private fun BookmarkEditorSheet(
    bookmark: Bookmark,
    onDismiss: () -> Unit,
    onSave: (Bookmark) -> Unit,
) {
    var title by remember(bookmark.id) { mutableStateOf(bookmark.title) }
    var url by remember(bookmark.id) { mutableStateOf(bookmark.url) }

    LyBottomSheet(title = "编辑书签", onDismiss = onDismiss) {
        OutlinedTextField(
            value = title,
            onValueChange = { title = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("标题") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = url,
            onValueChange = { url = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("网址") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            shape = RoundedCornerShape(14.dp),
        )
        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onDismiss) { Text("取消", color = LyTextSecondary) }
            Spacer(Modifier.size(8.dp))
            Button(
                onClick = {
                    val cleanUrl = url.trim()
                    onSave(
                        bookmark.copy(
                            title = title.trim().ifBlank { cleanUrl },
                            url = cleanUrl,
                            folder = null,
                        ),
                    )
                },
                enabled = url.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = LyAccent),
            ) { Text("保存") }
        }
    }
}

@Composable
internal fun SheetActionRow(
    icon: Int,
    label: String,
    tint: Color = LyTextSecondary,
    textColor: Color = LyText,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().height(54.dp).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val alpha = if (enabled) 1f else 0.38f
        LyIcon(icon, null, tint.copy(alpha = alpha), size = 22.dp)
        Spacer(Modifier.size(12.dp))
        Text(label, color = textColor.copy(alpha = alpha), fontSize = 17.sp)
    }
}

@Composable
private fun ListSectionHeader(label: String, count: Int) {
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = LyTextSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        Text("$count", color = LyTextTertiary, fontSize = 12.sp)
    }
}

@Composable
private fun ReadingRow(
    item: ReadingListItem,
    showDivider: Boolean,
    onClick: () -> Unit,
    onToggleRead: () -> Unit,
) {
    LibraryRow(
        title = item.title.ifBlank { SuggestionEngine.displayUrl(item.url) },
        subtitle = SuggestionEngine.displayUrl(item.url),
        showDivider = showDivider,
        onClick = onClick,
        leading = {
            Box(
                Modifier.size(10.dp).clip(CircleShape)
                    .background(if (item.isRead) LyDivider else LyAccent),
            )
        },
        trailing = {
            Box(
                Modifier.clip(RoundedCornerShape(10.dp))
                    .background(if (item.isRead) LyField else LyAccent.copy(alpha = 0.10f))
                    .clickable(onClick = onToggleRead)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            ) {
                Text(
                    if (item.isRead) "已读" else "未读",
                    color = if (item.isRead) LyTextSecondary else LyAccent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        },
    )
}

/**
 * 0.3.3 紧凑下载行（零真机反馈 + 安卓设计稿 35）：
 * 普通 52dp、带进度条 56dp（原来约 70–82dp）；上下 8dp；图标块 32dp / 圆角 8dp / 图标 18dp；
 * 第一行文件名 14sp 中粗单行（中间省略、保留扩展名），第二行 11.5sp 大小 / 状态 / 进度；
 * 进度条 2dp 放在文字列底部；右侧 0.4.1 起改为 20dp 官方矢量图标按钮（无底色，点击区 40×44dp，
 * 原 13sp 文字按钮移除）；分隔线左缩进 58dp。失败行点一下展开完整原因，再点收起。
 * 颜色沿用 0.3.2（浅蓝 / 浅红图标块、主题蓝图标）。
 */
object DownloadRowSpec {
    val Height = 52.dp
    val HeightWithProgress = 56.dp
    val Tile = 32.dp
    val TileRadius = 8.dp
    val Icon = 18.dp
    val TextStart = 58.dp
    val ProgressHeight = 2.dp
    const val TAG_PREFIX = "download-row-"
}

@Composable
private fun DownloadRow(
    item: DownloadItem,
    showDivider: Boolean,
    onOpen: () -> Unit,
    onRetry: () -> Unit = {},
    onCancel: () -> Unit = {},
    onPause: () -> Unit = {},
    onResume: () -> Unit = {},
    onLongPress: () -> Unit = {},
    speed: com.seleneling.browser.download.DownloadSpeedView? = null,
    subtitle: String? = null,
) {
    val progress = DownloadPresentation.progress(item)
    val canOpen = DownloadPresentation.canOpen(item)
    val failed = item.status == DownloadStatus.FAILED
    val active = item.status in setOf(DownloadStatus.QUEUED, DownloadStatus.RUNNING, DownloadStatus.PAUSED)
    var expanded by remember(item.id) { mutableStateOf(false) }
    val fullReason = item.failureReason?.takeIf { failed && it.isNotBlank() }
    val accent = LyAccent
    val lineColor = if (failed) DeleteRed else LyTextSecondary
    Column(Modifier.background(LySurface).testTag(DownloadRowSpec.TAG_PREFIX + item.id)) {
        Row(
            Modifier.fillMaxWidth()
                .heightIn(min = if (active) DownloadRowSpec.HeightWithProgress else DownloadRowSpec.Height)
                .combinedClickable(
                    onClick = { if (canOpen) onOpen() else if (fullReason != null) expanded = !expanded },
                    onLongClick = onLongPress,
                )
                .padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(DownloadRowSpec.Tile).clip(RoundedCornerShape(DownloadRowSpec.TileRadius))
                    .background(DownloadListColors.tile(com.seleneling.browser.ui.theme.LocalLyPalette.current.isDark, failed)),
                contentAlignment = Alignment.Center,
            ) {
                if (item.status == DownloadStatus.COMPLETED && isPreviewDownload(item)) {
                    DownloadMediaPreview(item, Modifier.fillMaxSize())
                } else {
                    LyIcon(
                        when (item.status) {
                            DownloadStatus.FAILED -> LyIcons.Error
                            DownloadStatus.COMPLETED -> DownloadIcons.icon(item.fileName, item.mimeType)
                            else -> LyIcons.Download
                        },
                        null, DownloadListColors.icon(accent, failed), size = DownloadRowSpec.Icon,
                    )
                }
            }
            Spacer(Modifier.size(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                com.seleneling.browser.ui.downloads.MiddleEllipsisTitle(
                    "", item.fileName,
                    TextStyle(color = LyText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, lineHeight = 19.sp),
                    Modifier.fillMaxWidth(),
                )
                val parts = DownloadPresentation.compactParts(item, speed)
                val dated = subtitle
                val lineText = if (expanded && fullReason != null) "失败 · $fullReason" else dated ?: parts.text
                val rate = parts.rateRange.takeIf { expanded.not() || fullReason == null }
                Text(
                    if (rate == null) androidx.compose.ui.text.AnnotatedString(lineText)
                    else buildAnnotatedString {
                        append(lineText)
                        addStyle(SpanStyle(color = accent, fontWeight = FontWeight.Medium), rate.first, rate.last + 1)
                    },
                    color = lineColor,
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp,
                    maxLines = if (expanded) 6 else 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
                if (active) {
                    Spacer(Modifier.height(3.dp))
                    val bar = Modifier.fillMaxWidth().height(DownloadRowSpec.ProgressHeight).clip(RoundedCornerShape(1.dp))
                    if (progress != null) LinearProgressIndicator(progress = { progress }, modifier = bar, color = accent, trackColor = LyDivider, gapSize = 0.dp, drawStopIndicator = {})
                    else LinearProgressIndicator(modifier = bar, color = accent, trackColor = LyDivider, gapSize = 0.dp)
                }
            }
            // 0.4.0（Issue #18）：已完成条目不显示行内「打开」，把空间让给文件名；
            // 点击整行打开、长按整行弹菜单，长按菜单仍保留「打开」。
            // 0.4.1（Issue #18 追加）：行内「取消 / 暂停 / 继续 / 重试」由文字改为官方图标按钮
            // （Material Symbols Rounded：close / pause / play_arrow / refresh，非手绘），文字仅作无障碍描述。
            val action: Triple<Int, String, () -> Unit>? = when {
                DownloadPresentation.canRetry(item) -> Triple(LyIcons.Refresh, "重试下载", onRetry)
                item.status == DownloadStatus.PAUSED && item.systemDownloadId == null -> Triple(LyIcons.Play, "继续下载", onResume)
                item.status == DownloadStatus.RUNNING && item.systemDownloadId == null -> Triple(LyIcons.Pause, "暂停下载", onPause)
                active -> Triple(LyIcons.Close, "取消下载", onCancel)
                else -> null
            }
            if (action != null) {
                Box(
                    Modifier.testTag("download-action-${item.id}")
                        .padding(start = 4.dp).width(40.dp).height(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClickLabel = action.second, onClick = action.third),
                    contentAlignment = Alignment.Center,
                ) {
                    LyIcon(action.first, action.second, if (failed) DeleteRed else accent, size = 20.dp)
                }
            }
        }
        if (showDivider) {
            HorizontalDivider(Modifier.padding(start = DownloadRowSpec.TextStart, end = 16.dp), color = LyDivider)
        }
    }
}



private fun isPreviewDownload(item: DownloadItem): Boolean =
    DownloadSheetInfo.preview(item.fileName, item.mimeType) != DownloadSheetInfo.Preview.NONE

@Composable
private fun DownloadMediaPreview(item: DownloadItem, modifier: Modifier = Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var bitmap by remember(item.id, item.localUri, item.fileName, item.downloadedBytes, item.systemDownloadId) {
        mutableStateOf(DownloadThumbnails.get(item))
    }
    LaunchedEffect(item.id, item.localUri, item.fileName, item.downloadedBytes, item.systemDownloadId) {
        if (bitmap != null && !bitmap!!.isRecycled) return@LaunchedEffect
        val loaded = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val storedUri = item.localUri?.let(android.net.Uri::parse)
                val actualUri = if (item.systemDownloadId != null) {
                    runCatching {
                        (context.getSystemService(android.content.Context.DOWNLOAD_SERVICE) as android.app.DownloadManager)
                            .getUriForDownloadedFile(item.systemDownloadId)
                    }.getOrNull() ?: storedUri ?: return@runCatching null
                } else storedUri ?: return@runCatching null
                val isVideo = DownloadSheetInfo.preview(item.fileName, item.mimeType) == DownloadSheetInfo.Preview.VIDEO
                if (isVideo) {
                    val retriever = android.media.MediaMetadataRetriever()
                    try {
                        if (actualUri.scheme == "content") retriever.setDataSource(context, actualUri)
                        else retriever.setDataSource(actualUri.path ?: return@runCatching null)
                        if (android.os.Build.VERSION.SDK_INT >= 27) {
                            retriever.getScaledFrameAtTime(0, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 128, 128)
                        } else {
                            retriever.getFrameAtTime(0, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                                ?.let { com.seleneling.browser.preview.VideoFrameExtractor.scaleBitmap(it, 128, 128) }
                        }
                    } finally { runCatching { retriever.release() } }
                } else {
                    val localPath = actualUri.path
                    if (actualUri.scheme != "content" && localPath == null) return@runCatching null
                    fun open() = if (actualUri.scheme == "content") context.contentResolver.openInputStream(actualUri)
                        else java.io.FileInputStream(java.io.File(localPath!!))
                    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    open()?.use { android.graphics.BitmapFactory.decodeStream(it, null, bounds) }
                    val opts = android.graphics.BitmapFactory.Options().apply {
                        inSampleSize = com.seleneling.browser.preview.PreviewDecoder.sampleSize(bounds.outWidth, bounds.outHeight, 128, 128)
                        inPreferredConfig = android.graphics.Bitmap.Config.RGB_565
                    }
                    open()?.use { android.graphics.BitmapFactory.decodeStream(it, null, opts) }
                }
            }.getOrNull()
        }
        if (loaded != null) DownloadThumbnails.put(item, loaded)
        bitmap = loaded
    }
    val image = bitmap
    if (image != null && !image.isRecycled) {
        androidx.compose.foundation.Image(
            bitmap = image.asImageBitmap(),
            contentDescription = item.fileName,
            modifier = modifier,
            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
        )
    } else {
        LyIcon(DownloadIcons.icon(item.fileName, item.mimeType), null, LyTextSecondary, size = DownloadRowSpec.Icon)
    }
}

@Composable
private fun ClearHistorySheet(onDismiss: () -> Unit, onConfirm: () -> Unit) {
    LyBottomSheet(title = "清除历史记录", onDismiss = onDismiss) {
        Text(
            "将删除全部历史记录，且无法撤销。",
            color = LyTextSecondary,
            fontSize = 15.sp,
            lineHeight = 21.sp,
            modifier = Modifier.padding(horizontal = 6.dp),
        )
        Spacer(Modifier.height(20.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onDismiss) { Text("取消", color = LyTextSecondary) }
            Spacer(Modifier.size(8.dp))
            Button(onClick = onConfirm, colors = ButtonDefaults.buttonColors(containerColor = DeleteRed)) {
                Text("清除全部")
            }
        }
    }
}

private fun hhmm(ms: Long): String = SimpleDateFormat("HH:mm", Locale.CHINA).format(Date(ms))
