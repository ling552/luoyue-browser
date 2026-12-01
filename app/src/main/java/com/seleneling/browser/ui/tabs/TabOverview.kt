package com.seleneling.browser.ui.tabs

import com.seleneling.browser.ui.components.topBarInset
import com.seleneling.browser.ui.components.floatingBottomInset
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seleneling.browser.navigation.AddressInput
import com.seleneling.browser.tab.BrowserTab
import com.seleneling.browser.tab.TabGroup
import com.seleneling.browser.tab.TabGroupSection
import com.seleneling.browser.tab.TabGroups
import com.seleneling.browser.ui.components.Backing
import com.seleneling.browser.ui.glass.GlassStyle
import com.seleneling.browser.ui.glass.GlassSurface
import com.seleneling.browser.ui.glass.LocalGlass
import com.seleneling.browser.ui.icons.LyIcon
import com.seleneling.browser.ui.icons.LyIcons
import com.seleneling.browser.ui.theme.LocalLyPalette
import com.seleneling.browser.ui.theme.LyAccent
import com.seleneling.browser.ui.theme.LyText
import com.seleneling.browser.ui.theme.LyTextSecondary
import com.seleneling.browser.ui.theme.LyTextTertiary

/**
 * 标签总览（设计稿 15 / 16）：标题「N 个标签页」，两列卡片（站点图标 + 标题 + 域名 + 关闭 ×，下方缩略图），
 * 当前标签主题蓝描边；底部浮动栏「完成 / ＋新建标签页 / 标签组 / 隐身」。
 * 普通与隐身标签在不同窗口（隐身是独立进程），点「隐身」会切到另一个窗口。
 *
 * 0.3.23 标签组（Chrome 式，总览页内分组 + 折叠，不另做独立管理页）：
 * tabs 保持扁平列表，分组只是视图层 + 每标签一个 groupId。LazyVerticalGrid 按
 * [TabGroups.groupedView] 分段渲染——未分组段照常两列卡片；每组一段：分组头
 * （颜色点 + 名称 + 数量 + 折叠箭头 + 更多菜单）+ 展开时组内卡片、折叠时只显示头。
 * 隐身模式下不显示分组（入参 groups 应为空，且底部栏「标签组」按钮隐藏）。
 * 第一版不做拖拽排序，卡片长按菜单移入 / 移出分组代替。
 */
@Composable
fun TabOverview(
    tabs: List<BrowserTab>,
    activeId: String?,
    isIncognito: Boolean,
    onSelect: (BrowserTab) -> Unit,
    onClose: (BrowserTab) -> Unit,
    onNewTab: () -> Unit,
    onDone: () -> Unit,
    onSwitchMode: (incognito: Boolean) -> Unit,
    onTabGroups: () -> Unit = {},
    /** 有壁纸时画壁纸（16），否则纯底色（15）。 */
    onWallpaper: Boolean = false,
    wallpaper: (@Composable () -> Unit)? = null,
    // —— 0.3.23 标签组 ——
    groups: List<TabGroup> = emptyList(),
    onToggleGroupCollapsed: (TabGroup) -> Unit = {},
    onNewTabInGroup: (TabGroup) -> Unit = {},
    onRenameGroup: (TabGroup, String) -> Unit = { _, _ -> },
    onRecolorGroup: (TabGroup, Int) -> Unit = { _, _ -> },
    onDissolveGroup: (TabGroup) -> Unit = {},
    onCloseGroup: (TabGroup) -> Unit = {},
    onMoveTabToGroup: (BrowserTab, String?) -> Unit = { _, _ -> },
) {
    BackHandler(onBack = onDone)
    val palette = LocalLyPalette.current
    val bg = if (isIncognito) palette.incognitoBackground else palette.background
    // 隐身标签永不进组：即使误传了 groups 也按无分组渲染。
    val effectiveGroups = if (isIncognito) emptyList() else groups
    val sections = TabGroups.groupedView(tabs, effectiveGroups)
    val tabCounts: Map<String, Int> = tabs.filter { it.groupId != null }.groupingBy { it.groupId!! }.eachCount()
    var cardMenuTab by remember { mutableStateOf<BrowserTab?>(null) }
    var headerMenuGroup by remember { mutableStateOf<TabGroup?>(null) }
    var editingGroup by remember { mutableStateOf<TabGroup?>(null) }
    BoxWithConstraints(Modifier.fillMaxSize().background(bg).pointerInput(Unit) {}) {
        if (onWallpaper && wallpaper != null) wallpaper()
        val top = topBarInset()
        // 同菜单弹层：底部留系统栏/手势区安全区（至少 24dp，手势条/三键都够）再加 20dp 边距，对齐设计稿 15
        val navInset = floatingBottomInset()
        val bottomGap = maxOf(navInset, 24.dp) + 20.dp
        val headerH = 56.dp
        val barH = 65.dp + 8.dp + bottomGap
        val gap = 10.dp
        val cardH: Dp = ((maxHeight - top - headerH - barH - gap - 12.dp) / 2).coerceIn(200.dp, 330.dp)

        Box(Modifier.fillMaxWidth().padding(top = top).height(headerH), contentAlignment = Alignment.Center) {
            Backing(onWallpaper, shape = RoundedCornerShape(9.dp)) {
                Text(
                    if (isIncognito) "${tabs.size} 个隐身标签页" else "${tabs.size} 个标签页",
                    color = LyText, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = if (onWallpaper) 12.dp else 0.dp, vertical = 3.dp),
                )
            }
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = top + headerH + 4.dp, bottom = barH + 8.dp),
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            sections.forEach { section ->
                when (section) {
                    is TabGroupSection.Ungrouped -> {
                        items(section.tabs, key = { it.id }) { tab ->
                            TabCard(tab, tab.id == activeId, cardH,
                                onSelect = { onSelect(tab) }, onClose = { onClose(tab) },
                                onLongPress = { cardMenuTab = tab })
                        }
                    }
                    is TabGroupSection.Grouped -> {
                        val group = section.group
                        item(span = { GridItemSpan(2) }, key = "group-${group.id}") {
                            GroupHeader(
                                group = group,
                                tabCount = section.tabs.size,
                                onToggleCollapsed = { onToggleGroupCollapsed(group) },
                                onMore = { headerMenuGroup = group },
                                onNewTab = { onNewTabInGroup(group) },
                            )
                        }
                        if (!group.collapsed) {
                            items(section.tabs, key = { it.id }) { tab ->
                                TabCard(tab, tab.id == activeId, cardH,
                                    onSelect = { onSelect(tab) }, onClose = { onClose(tab) },
                                    onLongPress = { cardMenuTab = tab })
                            }
                        }
                    }
                }
            }
        }
        OverviewBar(
            isIncognito = isIncognito, onNewTab = onNewTab, onDone = onDone,
            onSwitchMode = onSwitchMode, onTabGroups = onTabGroups,
            showTabGroups = !isIncognito,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = bottomGap),
        )
        cardMenuTab?.let { tab ->
            TabCardGroupMenu(
                tab = tab, groups = effectiveGroups, tabCounts = tabCounts,
                onMoveIn = { g -> onMoveTabToGroup(tab, g.id) },
                onMoveOut = { onMoveTabToGroup(tab, null) },
                onDismiss = { cardMenuTab = null },
            )
        }
        headerMenuGroup?.let { group ->
            TabGroupMenuDialog(
                group = group, tabCount = tabCounts[group.id] ?: 0,
                onNewTab = { onNewTabInGroup(group) },
                onRename = { editingGroup = group },
                onRecolor = { editingGroup = group },
                onDissolve = { onDissolveGroup(group) },
                onCloseGroup = { onCloseGroup(group) },
                onDismiss = { headerMenuGroup = null },
            )
        }
        editingGroup?.let { group ->
            TabGroupEditorDialog(
                initialName = group.name, initialColorArgb = group.colorArgb, isCreate = false,
                onDismiss = { editingGroup = null },
                onSave = { name, color ->
                    if (name != group.name) onRenameGroup(group, name)
                    if (color != group.colorArgb) onRecolorGroup(group, color)
                    editingGroup = null
                },
            )
        }
    }
}

/** 0.3.23：分组头——颜色点 + 名称 + 数量 + 折叠箭头；点按折叠/展开，长按或「⋯」打开分组操作菜单。 */
@Composable
private fun GroupHeader(
    group: TabGroup,
    tabCount: Int,
    onToggleCollapsed: () -> Unit,
    onMore: () -> Unit,
    onNewTab: () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    val glass = LocalGlass.current.enabled
    GlassSurface(Modifier.fillMaxWidth().height(48.dp), shape, if (glass) GlassStyle.Sheet else GlassStyle.Card) {
        Row(
            Modifier.fillMaxSize()
                .combinedClickable(onClick = onToggleCollapsed, onLongClick = onMore)
                .padding(start = 12.dp, end = 4.dp)
                .testTag("tab-group-header-${group.id}"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(12.dp).background(group.color, CircleShape))
            Spacer(Modifier.width(8.dp))
            Text(group.name, color = LyText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.width(8.dp))
            Text(groupCountText(tabCount), color = LyTextSecondary, fontSize = 11.sp)
            Spacer(Modifier.weight(1f))
            Box(
                Modifier.size(32.dp).clip(CircleShape).clickable(onClick = onNewTab)
                    .testTag("tab-group-new-tab-${group.id}"),
                contentAlignment = Alignment.Center,
            ) { LyIcon(LyIcons.Add, "在组内新建标签", LyTextSecondary, size = 18.dp) }
            Box(
                Modifier.size(32.dp).clip(CircleShape).clickable(onClick = onMore)
                    .testTag("tab-group-more-${group.id}"),
                contentAlignment = Alignment.Center,
            ) { LyIcon(LyIcons.More, "分组操作", LyTextSecondary, size = 20.dp) }
            LyIcon(
                if (group.collapsed) LyIcons.Chevron else LyIcons.Down,
                if (group.collapsed) "展开分组" else "折叠分组",
                LyTextSecondary, size = 20.dp,
            )
        }
    }
}

@Composable
private fun TabCard(tab: BrowserTab, active: Boolean, height: Dp, onSelect: () -> Unit, onClose: () -> Unit, onLongPress: () -> Unit = {}) {
    val shape = RoundedCornerShape(14.dp)
    val glass = LocalGlass.current.enabled
    Box(Modifier.fillMaxWidth().height(height)) {
        GlassSurface(Modifier.fillMaxSize(), shape, if (glass) GlassStyle.Sheet else GlassStyle.Card) {
            Column(Modifier.fillMaxSize().combinedClickable(onClick = onSelect, onLongClick = onLongPress)) {
                Row(Modifier.fillMaxWidth().height(32.dp).padding(start = 5.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    SiteBadge(tab)
                    Column(Modifier.weight(1f).padding(start = 6.dp)) {
                        Text(tabLabel(tab), color = LyText, fontSize = 11.sp, fontWeight = FontWeight.Bold, lineHeight = 13.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(tabSubtitle(tab), color = LyTextSecondary, fontSize = 9.sp, lineHeight = 11.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Box(
                        Modifier.size(28.dp).clip(CircleShape).clickable(onClick = onClose),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.size(16.dp).background(if (glass) Color(0xDCD2D6DC) else Color(0xFFDCDFE4), CircleShape),
                            contentAlignment = Alignment.Center) {
                            LyIcon(LyIcons.Close, "关闭标签页", Color(0xFF1F2430), size = 11.dp)
                        }
                    }
                }
                Box(
                    Modifier.fillMaxWidth().weight(1f).padding(start = 4.dp, end = 4.dp, bottom = 4.dp)
                        .clip(RoundedCornerShape(10.dp)).background(LocalLyPalette.current.background),
                ) {
                    val thumb = tab.thumbnail
                    if (thumb != null && tab.hasPage && !tab.showHome) {
                        Image(thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
                    } else {
                        Placeholder(tab)
                    }
                }
            }
        }
        if (active) Box(Modifier.fillMaxSize().border(3.dp, LyAccent, shape))
    }
}

private val BadgeColors = listOf(
    Color(0xFF245BC6), Color(0xFF0084C6), Color(0xFF24292E), Color(0xFFE24539),
    Color(0xFF2E8B57), Color(0xFFC8862A), Color(0xFF7A4FC4), Color(0xFFFB7299),
)

@Composable
private fun SiteBadge(tab: BrowserTab) {
    val home = !tab.hasPage || tab.showHome
    val host = AddressInput.displayHost(tab.url)
    val color = if (home) Color(0xFFE24539) else BadgeColors[(host.hashCode() and 0x7fffffff) % BadgeColors.size]
    val letter = when {
        home -> "落"
        else -> (tab.title.firstOrNull { !it.isWhitespace() } ?: host.firstOrNull() ?: '·').toString().uppercase()
    }
    Box(Modifier.size(18.dp).background(color, RoundedCornerShape(4.dp)), contentAlignment = Alignment.Center) {
        Text(letter, color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold, lineHeight = 10.sp)
    }
}

@Composable
private fun Placeholder(tab: BrowserTab) {
    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        if (tab.hasPage && !tab.showHome) {
            val host = AddressInput.displayHost(tab.url)
            Text(host, color = LyTextSecondary, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        } else {
            LyIcon(if (tab.isIncognito) LyIcons.Incognito else LyIcons.Search, null, LyTextTertiary, size = 28.dp)
            Text(if (tab.isIncognito) "隐身标签页" else "新标签页", color = LyTextTertiary, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

fun tabLabel(tab: BrowserTab): String = when {
    !tab.hasPage || tab.showHome -> "落月"
    tab.title.isNotBlank() -> tab.title
    else -> AddressInput.displayHost(tab.url)
}

fun tabSubtitle(tab: BrowserTab): String = when {
    !tab.hasPage || tab.showHome -> if (tab.isIncognito) "隐身标签页" else "新标签页"
    else -> AddressInput.displayHost(tab.url)
}

@Composable
private fun OverviewBar(
    isIncognito: Boolean,
    onNewTab: () -> Unit,
    onDone: () -> Unit,
    onSwitchMode: (Boolean) -> Unit,
    onTabGroups: () -> Unit,
    modifier: Modifier,
    /** 0.3.23：隐身模式下隐藏「标签组」按钮（隐身标签不进分组）。 */
    showTabGroups: Boolean = true,
) {
    val glass = LocalGlass.current.enabled
    GlassSurface(modifier.fillMaxWidth().padding(horizontal = 12.dp).height(65.dp), RoundedCornerShape(18.dp),
        if (glass) GlassStyle.Sheet else GlassStyle.Card) {
        Box(Modifier.fillMaxSize()) {
            Text("完成", color = LyAccent, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.CenterStart).clip(RoundedCornerShape(8.dp)).clickable(onClick = onDone)
                    .padding(horizontal = 16.dp, vertical = 10.dp))
            Row(
                Modifier.align(Alignment.Center).width(160.dp).height(36.dp).clip(RoundedCornerShape(12.dp))
                    .background(if (glass) LyAccent.copy(alpha = 0.9f) else LyAccent).clickable(onClick = onNewTab)
                    .padding(start = 12.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LyIcon(LyIcons.Add, null, Color.White, size = 22.dp)
                Spacer(Modifier.weight(1f))
                Text(if (isIncognito) "新建隐身标签" else "新建标签页", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
            }
            Row(Modifier.align(Alignment.CenterEnd).padding(end = 6.dp)) {
                if (showTabGroups) BarItem(LyIcons.TabGroup, "标签组", selected = false, onClick = onTabGroups)
                BarItem(LyIcons.Incognito, "隐身", selected = isIncognito) { onSwitchMode(!isIncognito) }
            }
        }
    }
}

@Composable
private fun BarItem(icon: Int, label: String, selected: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.width(42.dp).height(52.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        LyIcon(icon, null, if (selected) LyAccent else LyText, size = 22.dp)
        Text(label, color = if (selected) LyAccent else LyTextSecondary, fontSize = 8.sp, lineHeight = 10.sp,
            modifier = Modifier.padding(top = 3.dp))
    }
}
