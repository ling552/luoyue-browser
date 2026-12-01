package com.seleneling.browser.ui.menu

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seleneling.browser.privacy.adblock.AdblockCatalog
import com.seleneling.browser.source.ViewSource
import com.seleneling.browser.ui.components.LyBottomSheet
import com.seleneling.browser.ui.glass.LocalGlass
import com.seleneling.browser.ui.icons.LyIcon
import com.seleneling.browser.ui.icons.LyIcons
import com.seleneling.browser.ui.theme.LocalLyPalette
import com.seleneling.browser.ui.theme.LyText

/** 网格格子的三种样式（设计稿 27）。 */
sealed interface MenuCellKind {
    /** 开关项：开 = 实心主题蓝 + 白图标；关 = 浅强调色底 + 蓝图标（不再有灰底）。 */
    data class Toggle(val on: Boolean) : MenuCellKind
    /** 跳转项：浅强调色底 + 图标块右上角蓝色小圆点（打开二级页面）。 */
    data object Navigate : MenuCellKind
    /** 动作项：浅强调色底。 */
    data object Action : MenuCellKind
    /** 保留类型兼容旧引用；0.3.12 起菜单自动向前紧凑排布，不再插入空格。 */
    data object Empty : MenuCellKind
}

data class MenuCell(
    val label: String,
    @param:DrawableRes val icon: Int,
    val kind: MenuCellKind,
    val enabled: Boolean = true,
    val onClick: () -> Unit,
    val onLongClick: (() -> Unit)? = null,
    /** 广告拦截格右上角：数字或「订阅下载中」；0 / 空则不画。 */
    val badge: String? = null,
)

data class MainMenuState(
    val isIncognito: Boolean,
    val desktopMode: Boolean,
    val siteProtection: Boolean,
    val hasPage: Boolean,
    val nightMode: Boolean = false,
    val noImages: Boolean = false,
    /** 为 true 时插入「网页源码 / 广告拦截」（默认 false，不影响旧的 20 格截图与单测）。 */
    val include039Cells: Boolean = false,
    val httpPage: Boolean = false,
    val adblockBadge: String? = null,
    /** 0.3.12：网页翻译（在网页内显示，翻译中/已翻译高亮蓝底，长按进翻译设置）。 */
    val includeTranslateCell: Boolean = false,
    val translating: Boolean = false,
    /** 0.3.21：当前页面已在书签中，菜单书签格显示「取消书签」（蓝底填充星形）。 */
    val isBookmarked: Boolean = false,
    /** 0.3.22：主页没有当前页面，书签格始终显示「添加书签」且可点（上一页的收藏状态不带到主页）。 */
    val isHome: Boolean = false,
)

class MainMenuActions(
    val onIncognito: () -> Unit = {},
    val onDesktopMode: () -> Unit = {},
    val onSiteProtection: () -> Unit = {},
    val onNightMode: () -> Unit = {},
    val onNoImages: () -> Unit = {},
    val onFindInPage: () -> Unit = {},
    val onAddBookmark: () -> Unit = {},
    val onShare: () -> Unit = {},
    val onCopyLink: () -> Unit = {},
    val onRefresh: () -> Unit = {},
    val onFullscreen: () -> Unit = {},
    val onTextSize: () -> Unit = {},
    val onSavePage: () -> Unit = {},
    val onAddToHome: () -> Unit = {},
    val onScripts: () -> Unit = {},
    val onBookmarks: () -> Unit = {},
    val onHistory: () -> Unit = {},
    val onDownloads: () -> Unit = {},
    val onSettings: () -> Unit = {},
    val onExit: () -> Unit = {},
    val onViewSource: () -> Unit = {},
    val onAdblock: () -> Unit = {},
    val onTranslate: () -> Unit = {},
    val onTranslateSettings: () -> Unit = {},
)

/** 每行格数（设计稿 27：5 列，零要求至少 5 个）。 */
const val MENU_COLUMNS = 5

/**
 * 菜单项顺序与设计稿 27 一致；0.3.9 在第 4 行原「书签」前插入「网页源码」
 * （非 http/https 时空出该格）和「广告拦截」。
 */
fun mainMenuCells(state: MainMenuState, actions: MainMenuActions): List<MenuCell> {
    val page = state.hasPage
    return buildList {
        add(MenuCell("隐身窗口", LyIcons.Incognito, MenuCellKind.Toggle(state.isIncognito), onClick = actions.onIncognito))
        add(MenuCell("电脑模式", LyIcons.Desktop, MenuCellKind.Toggle(state.desktopMode), onClick = actions.onDesktopMode))
        add(MenuCell("站点防护", LyIcons.Shield, MenuCellKind.Toggle(state.siteProtection), enabled = page, onClick = actions.onSiteProtection))
        add(MenuCell("夜间模式", LyIcons.NightMode, MenuCellKind.Toggle(state.nightMode), onClick = actions.onNightMode))
        add(MenuCell("无图模式", LyIcons.NoImages, MenuCellKind.Toggle(state.noImages), onClick = actions.onNoImages))

        add(MenuCell("页内查找", LyIcons.FindInPage, MenuCellKind.Action, enabled = page, onClick = actions.onFindInPage))
        // 0.3.21：已收藏时显示「取消书签」，Toggle(true) 蓝底白图标 + 填充星形即填充颜色。
        // 0.3.22：主页上始终显示「添加书签」；书签格不跟随 hasPage 禁用，无页面时点它开空白编辑器新增。
        if (state.isBookmarked && !state.isHome) {
            add(MenuCell("取消书签", LyIcons.StarFilled, MenuCellKind.Toggle(true), onClick = actions.onAddBookmark))
        } else {
            add(MenuCell("添加书签", LyIcons.Star, MenuCellKind.Action, onClick = actions.onAddBookmark))
        }
        add(MenuCell("分享", LyIcons.Share, MenuCellKind.Action, enabled = page, onClick = actions.onShare))
        add(MenuCell("复制链接", LyIcons.Link, MenuCellKind.Action, enabled = page, onClick = actions.onCopyLink))
        add(MenuCell("刷新", LyIcons.Refresh, MenuCellKind.Action, enabled = page, onClick = actions.onRefresh))

        // 0.3.12（设计稿 63）：按当前页面状态先过滤可见项再连续排布，绝不留空位
        if (state.includeTranslateCell && page) {
            add(
                MenuCell(
                    label = "网页翻译",
                    icon = LyIcons.Translate,
                    kind = MenuCellKind.Toggle(state.translating),
                    enabled = page,
                    onClick = actions.onTranslate,
                    onLongClick = actions.onTranslateSettings,
                ),
            )
        }
        add(MenuCell("全屏", LyIcons.Fullscreen, MenuCellKind.Action, enabled = page, onClick = actions.onFullscreen))
        add(MenuCell("文字大小", LyIcons.TextSize, MenuCellKind.Action, onClick = actions.onTextSize))
        add(MenuCell("保存网页", LyIcons.SavePage, MenuCellKind.Action, enabled = page, onClick = actions.onSavePage))
        add(MenuCell("添加到主屏", LyIcons.AddToHome, MenuCellKind.Action, enabled = page, onClick = actions.onAddToHome))
        add(MenuCell("脚本管理", LyIcons.Code, MenuCellKind.Navigate, onClick = actions.onScripts))

        if (state.include039Cells) {
            if (state.httpPage) {
                add(MenuCell(ViewSource.MENU_LABEL, LyIcons.Notes, MenuCellKind.Action, enabled = page, onClick = actions.onViewSource))
            }
            add(MenuCell(AdblockCatalog.SETTING_LABEL, LyIcons.Block, MenuCellKind.Action, onClick = actions.onAdblock, badge = state.adblockBadge))
        }
        add(MenuCell("书签", LyIcons.Bookmarks, MenuCellKind.Navigate, onClick = actions.onBookmarks))
        add(MenuCell("历史记录", LyIcons.History, MenuCellKind.Navigate, onClick = actions.onHistory))
        add(MenuCell("下载", LyIcons.Download, MenuCellKind.Navigate, onClick = actions.onDownloads))
        add(MenuCell("设置", LyIcons.Settings, MenuCellKind.Navigate, onClick = actions.onSettings))
        add(MenuCell("退出", LyIcons.Close, MenuCellKind.Action, onClick = actions.onExit))
    }.filterNot { it.kind is MenuCellKind.Empty }
}

/** 格子配色（设计稿 27）：全部用浅强调色系，绝不出现灰底。纯函数，单测直接校验色值。 */
object MenuCellColors {
    val Accent = Color(0xFF0A84FF)
    /** 浅色：未开启 / 普通格 = 浅蓝底 #EAF2FF + 蓝图标。 */
    val LightOff = Color(0xFFEAF2FF)
    /** 深色：深蓝底 + 亮蓝图标。 */
    val DarkOff = Color(0xFF1D2A40)
    val DarkIcon = Color(0xFF6AAEFF)
    /** 玻璃（浅色）：白色半透底 + 蓝图标。 */
    val GlassLightOff = Color(0xC7EEF5FF)
    val GlassDarkOff = Color(0x991D2A40)
    val Dot = Color(0xFF0A84FF)

    /** @return 图标块底色 to 图标颜色 */
    fun of(on: Boolean, dark: Boolean, glass: Boolean): Pair<Color, Color> = when {
        on -> Accent to Color.White
        dark -> (if (glass) GlassDarkOff else DarkOff) to DarkIcon
        glass -> GlassLightOff to Accent
        else -> LightOff to Accent
    }
}

@Composable
fun MainMenuSheet(cells: List<MenuCell>, onDismiss: () -> Unit, host: String? = null) {
    LyBottomSheet(title = "菜单", onDismiss = onDismiss, trailing = host, maxHeightFraction = 0.8f) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            cells.chunked(MENU_COLUMNS).forEach { row ->
                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    row.forEach { cell -> MenuCellView(cell, Modifier.weight(1f)) }
                    repeat(MENU_COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** 每格 72×70dp：42dp 图标块 + 下方 11sp 文字（设计稿 27）。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MenuCellView(cell: MenuCell, modifier: Modifier) {
    if (cell.kind is MenuCellKind.Empty) {
        Spacer(modifier.height(70.dp))
        return
    }
    val glass = LocalGlass.current.enabled
    val dark = LocalLyPalette.current.isDark
    val kind = cell.kind
    val on = kind is MenuCellKind.Toggle && kind.on
    val (fill, iconTint) = MenuCellColors.of(on, dark, glass)
    Box(
        modifier
            .height(70.dp)
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(
                enabled = cell.enabled,
                role = if (kind is MenuCellKind.Toggle) Role.Switch else Role.Button,
                onClick = cell.onClick,
                onLongClick = cell.onLongClick,
            )
            .semantics {
                contentDescription = listOfNotNull(cell.label, cell.badge).joinToString(" ")
                if (kind is MenuCellKind.Toggle) stateDescription = if (kind.on) "已开启" else "已关闭"
            }
            .alpha(if (cell.enabled) 1f else 0.4f),
    ) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(8.dp))
            Box(Modifier.size(42.dp)) {
                Box(
                    Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(fill),
                    contentAlignment = Alignment.Center,
                ) { LyIcon(cell.icon, null, iconTint, size = 22.dp) }
                if (kind is MenuCellKind.Navigate && cell.badge.isNullOrBlank()) {
                    Box(Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-3).dp).size(6.dp).background(MenuCellColors.Dot, CircleShape))
                }
            }
            Spacer(Modifier.height(5.dp))
            Text(
                cell.label, color = LyText, fontSize = 11.sp, lineHeight = 13.sp, maxLines = 1,
                overflow = TextOverflow.Clip, textAlign = TextAlign.Center, softWrap = false,
            )
        }
        val badge = cell.badge
        if (!badge.isNullOrBlank()) {
            Text(
                badge,
                color = Color.White,
                fontSize = if (badge.length > 3) 8.sp else 9.sp,
                lineHeight = 10.sp,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 2.dp)
                    .widthIn(min = 16.dp)
                    .background(MenuCellColors.Accent, RoundedCornerShape(8.dp))
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            )
        }
    }
}
