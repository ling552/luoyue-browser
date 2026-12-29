package com.seleneling.browser.ui.chrome

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seleneling.browser.ui.glass.GlassStyle
import com.seleneling.browser.ui.glass.GlassSurface
import com.seleneling.browser.ui.glass.LocalGlass
import com.seleneling.browser.ui.icons.LyIcon
import com.seleneling.browser.ui.icons.LyIcons
import com.seleneling.browser.ui.search.engineDisabledArrowColor
import com.seleneling.browser.ui.theme.LyAccent
import com.seleneling.browser.ui.theme.LyDisabled
import com.seleneling.browser.ui.theme.LyField
import com.seleneling.browser.ui.theme.LyText
import com.seleneling.browser.ui.theme.LyTextTertiary

enum class Security { NONE, SECURE, INSECURE }

data class CapsuleState(
    /** 收起态显示的域名；空字符串表示空白页（显示占位文案）。 */
    val host: String,
    val security: Security,
    val loading: Boolean,
    val canBack: Boolean,
    val canForward: Boolean,
    val canShare: Boolean,
    val tabCount: Int,
    /** 0.2.9：正在显示主页（收藏页）时主页图标为选中态（强调蓝）。快捷中心改由主页的落月图标进入。 */
    val homeSelected: Boolean,
    val isIncognito: Boolean,
    /** 0.3.11：主页透明 / 玻璃 / 壁纸时胶囊底板纯透明。 */
    val transparentBacking: Boolean = false,
)

class CapsuleActions(
    /** 回到主页（0.2.9 起不再进入快捷中心）。 */
    val onHome: () -> Unit,
    val onStartEdit: () -> Unit,
    val onSecurity: () -> Unit,
    val onReload: () -> Unit,
    val onBack: () -> Unit,
    val onForward: () -> Unit,
    val onShare: () -> Unit,
    val onTabs: () -> Unit,
    val onMenu: () -> Unit,
)

/** 浏览态底栏胶囊（设计稿 01 / 06 / 07 / 09 / 11）。 */
@Composable
fun BottomCapsule(
    state: CapsuleState,
    actions: CapsuleActions,
    tint: Color?,
    modifier: Modifier = Modifier,
    /** 工具栏在顶部时，下滑胶囊打开标签总览；在底部时上滑。 */
    atTop: Boolean = false,
) {
    val density = LocalDensity.current
    val swipe = Modifier.pointerInput(atTop) {
        var total = 0f
        detectVerticalDragGestures(
            onDragStart = { total = 0f },
            onDragEnd = { if (with(density) { (if (atTop) total else -total).toDp() } > 48.dp) actions.onTabs() },
        ) { _, dy -> total += dy }
    }
    // 0.2.9：整体变薄（两行各 40dp，原来 48dp）；第一行 = 主页 · 地址 · 刷新（刷新从地址框里挪到最右，原快捷中心按钮删除）
    GlassSurface(modifier.fillMaxWidth().padding(horizontal = 12.dp).then(swipe), RoundedCornerShape(26.dp), GlassStyle.Bar, tint = tint, fillTransparent = state.transparentBacking) {
        Column(Modifier.padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 2.dp)) {
            Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
                // 0.4.0（Issue #19）：主页状态下隐藏主页按钮且不占位，搜索框获得更多空间。
                if (!state.homeSelected) {
                    IconButton(onClick = actions.onHome, modifier = Modifier.size(40.dp)) {
                        LyIcon(LyIcons.Home, "主页", LyText, size = 23.dp)
                    }
                    Spacer(Modifier.width(2.dp))
                }
                FieldPill(Modifier.weight(1f).clickable(onClick = actions.onStartEdit)) {
                    val empty = state.host.isEmpty()
                    val leading = when {
                        empty -> LyIcons.Search
                        state.security == Security.SECURE -> LyIcons.Lock
                        state.security == Security.INSECURE -> LyIcons.Warning
                        else -> LyIcons.Search
                    }
                    Box(Modifier.size(30.dp).clickable(enabled = !empty, onClick = actions.onSecurity), contentAlignment = Alignment.Center) {
                        LyIcon(leading, if (empty) null else "连接与拦截明细", if (empty) searchHint() else LyText, size = 17.dp)
                    }
                    Text(
                        if (empty) (if (state.isIncognito) "隐身搜索或输入网址" else "搜索或输入网址") else state.host,
                        color = if (empty) searchHint() else LyText,
                        fontSize = 16.sp, fontWeight = if (empty) FontWeight.Normal else FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.width(2.dp))
                val canReload = state.host.isNotEmpty()
                IconButton(onClick = actions.onReload, enabled = canReload, modifier = Modifier.size(40.dp)) {
                    LyIcon(if (state.loading) LyIcons.Close else LyIcons.Refresh,
                        if (state.loading) "停止加载" else "刷新", if (canReload) LyText else LyDisabled, size = 22.dp)
                }
            }
            Row(
                Modifier.fillMaxWidth().height(40.dp).padding(start = 4.dp, end = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ToolbarButton(LyIcons.Back, "后退", state.canBack, actions.onBack, 44.dp, 24.dp, disabledTint = engineDisabledArrowColor())
                ToolbarButton(LyIcons.Forward, "前进", state.canForward, actions.onForward, 44.dp, 24.dp, disabledTint = engineDisabledArrowColor())
                ToolbarButton(LyIcons.Share, "分享", state.canShare, actions.onShare, 44.dp, 24.dp)
                TabsButton(state.tabCount, actions.onTabs)
                ToolbarButton(LyIcons.More, "菜单", true, actions.onMenu, 44.dp, 24.dp)
            }
        }
    }
}

/**
 * 顶部紧凑工具栏（0.2.9，定稿 21）：一行 = 主页（msr_home，不是落月图标）· 地址（锁 + 域名）· 标签数 · 菜单 · 刷新；状态栏保留。
 * 快捷中心按钮已删除（改为主页上点落月图标进入）；后退用系统返回键，前进在灵动工具栏展开态 / 底部工具栏里。
 * 工具栏在顶部时用于：主页、快捷中心，以及「顶部」模式下浏览网页。下滑打开标签总览。
 */
@Composable
fun TopCompactToolbar(
    state: CapsuleState,
    actions: CapsuleActions,
    tint: Color?,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val swipe = Modifier.pointerInput(Unit) {
        var total = 0f
        detectVerticalDragGestures(
            onDragStart = { total = 0f },
            onDragEnd = { if (with(density) { total.toDp() } > 48.dp) actions.onTabs() },
        ) { _, dy -> total += dy }
    }
    GlassSurface(modifier.fillMaxWidth().padding(horizontal = 10.dp).then(swipe), RoundedCornerShape(26.dp), GlassStyle.Bar, tint = tint, fillTransparent = state.transparentBacking) {
        Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!state.homeSelected) {
                IconButton(onClick = actions.onHome, modifier = Modifier.size(40.dp)) {
                    LyIcon(LyIcons.Home, "主页", LyText, size = 23.dp)
                }
            }
            FieldPill(Modifier.weight(1f).clickable(onClick = actions.onStartEdit)) {
                val empty = state.host.isEmpty()
                val leading = when {
                    empty -> LyIcons.Search
                    state.security == Security.SECURE -> LyIcons.Lock
                    state.security == Security.INSECURE -> LyIcons.Warning
                    else -> LyIcons.Search
                }
                Box(Modifier.size(30.dp).clickable(enabled = !empty, onClick = actions.onSecurity), contentAlignment = Alignment.Center) {
                    LyIcon(leading, if (empty) null else "连接与拦截明细", if (empty) searchHint() else LyText, size = 17.dp)
                }
                Text(
                    if (empty) (if (state.isIncognito) "隐身搜索或输入网址" else "搜索或输入网址") else state.host,
                    color = if (empty) searchHint() else LyText,
                    fontSize = 16.sp, fontWeight = if (empty) FontWeight.Normal else FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
            }
            TabsButton(state.tabCount, actions.onTabs, box = 40.dp, iconSize = 22.dp)
            IconButton(onClick = actions.onMenu, modifier = Modifier.size(40.dp)) {
                LyIcon(LyIcons.More, "菜单", LyText, size = 23.dp)
            }
            val canReload = state.host.isNotEmpty()
            IconButton(onClick = actions.onReload, enabled = canReload, modifier = Modifier.size(40.dp)) {
                LyIcon(if (state.loading) LyIcons.Close else LyIcons.Refresh,
                    if (state.loading) "停止加载" else "刷新", if (canReload) LyText else LyDisabled, size = 22.dp)
            }
        }
    }
}

/**
 * 滚动收起后的迷你胶囊（Safari 式）：只显示锁/域名，点一下展开完整工具栏。
 * 高度 36dp，居中；玻璃开启时同样是玻璃面。
 */
@Composable
fun CollapsedCapsule(
    host: String,
    security: Security,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color? = null,
) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        GlassSurface(
            Modifier.widthIn(min = 120.dp, max = 280.dp).height(36.dp).clickable(onClickLabel = "展开工具栏", onClick = onExpand),
            RoundedCornerShape(18.dp), GlassStyle.Bar, tint = tint,
        ) {
            Row(
                Modifier.height(36.dp).padding(horizontal = 14.dp).align(Alignment.Center),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                val icon = when (security) {
                    Security.SECURE -> LyIcons.Lock
                    Security.INSECURE -> LyIcons.Warning
                    Security.NONE -> LyIcons.Search
                }
                LyIcon(icon, null, LyText, size = 14.dp)
                Spacer(Modifier.width(6.dp))
                Text(
                    host.ifEmpty { "搜索或输入网址" }, color = LyText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * 0.3.2（安卓设计复核）：深色玻璃主题配浅色壁纸时，原来的白 8% 底 + 灰提示字几乎看不清。
 * 只改深色玻璃：搜索框底 = #1C1F28 80% 不透明，提示字（含放大镜）= 白 72%。其它主题不变。
 */
object SearchFieldColors {
    val DarkGlassFill = Color(0xCC1C1F28)
    val DarkGlassHint = Color.White.copy(alpha = 0.72f)

    /** null = 沿用原来的配色。 */
    fun fill(dark: Boolean, glass: Boolean): Color? = if (dark && glass) DarkGlassFill else null
    fun hint(dark: Boolean, glass: Boolean): Color? = if (dark && glass) DarkGlassHint else null
}

@Composable
private fun searchHint(): Color =
    SearchFieldColors.hint(com.seleneling.browser.ui.theme.LocalLyPalette.current.isDark, LocalGlass.current.enabled) ?: LyTextTertiary

@Composable
private fun FieldPill(modifier: Modifier, content: @Composable () -> Unit) {
    val glass = LocalGlass.current.enabled
    val darkGlassFill = SearchFieldColors.fill(com.seleneling.browser.ui.theme.LocalLyPalette.current.isDark, glass)
    Row(
        modifier
            .height(36.dp)
            .background(darkGlassFill ?: if (glass) com.seleneling.browser.ui.theme.glassWhite(0.45f) else LyField, RoundedCornerShape(14.dp))
            .then(if (glass) Modifier.border(0.75.dp, com.seleneling.browser.ui.theme.glassWhite(0.85f), RoundedCornerShape(14.dp)) else Modifier)
            .padding(start = 6.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

/** 标签按钮：官方 filter_none 图标，前景方块里写当前标签数（超过 99 显示 ∞，同 Safari 习惯）。 */
@Composable
internal fun TabsButton(
    count: Int, onClick: () -> Unit, tint: Color = LyText,
    box: androidx.compose.ui.unit.Dp = 44.dp, iconSize: androidx.compose.ui.unit.Dp = 24.dp,
) {
    IconButton(onClick = onClick, modifier = Modifier.size(box)) {
        Box(contentAlignment = Alignment.Center) {
            LyIcon(LyIcons.Tabs, "标签页，当前 $count 个", tint, size = iconSize)
            // filter_none 前景方块中心约在 (560, 400)/960 → 相对图标中心偏移 (+2.2dp, -2.2dp)
            Text(
                if (count > 99) "∞" else count.toString(),
                color = tint, fontSize = if (count > 9) 8.sp else 10.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.offset(x = 2.2.dp, y = (-2.4).dp),
            )
        }
    }
}

@Composable
fun ToolbarButton(
    @DrawableRes icon: Int, description: String, enabled: Boolean, onClick: () -> Unit,
    box: androidx.compose.ui.unit.Dp = 48.dp, iconSize: androidx.compose.ui.unit.Dp = 26.dp,
    disabledTint: Color = LyDisabled,
) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(box)) {
        LyIcon(icon, description, if (enabled) LyText else disabledTint, size = iconSize)
    }
}

/**
 * 编辑态（设计稿 03 / 12）：隐藏后退/前进/分享这一行，只留输入胶囊贴在键盘上方，右侧「取消」。
 */
@Composable
fun EditingCapsule(
    field: TextFieldValue,
    isIncognito: Boolean,
    onFieldChange: (TextFieldValue) -> Unit,
    onGo: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val requester = remember { FocusRequester() }
    LaunchedEffect(Unit) { requester.requestFocus() }
    Row(modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        GlassSurface(Modifier.weight(1f).height(54.dp), RoundedCornerShape(18.dp), GlassStyle.Bar) {
            Row(Modifier.fillMaxWidth().height(54.dp).padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                LyIcon(LyIcons.Search, null, LyTextTertiary, size = 20.dp)
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f)) {
                    if (field.text.isEmpty()) {
                        Text(if (isIncognito) "隐身搜索或输入网址" else "搜索或输入网址", color = LyTextTertiary, fontSize = 18.sp, maxLines = 1)
                    }
                    BasicTextField(
                        value = field, onValueChange = onFieldChange, singleLine = true,
                        textStyle = TextStyle(color = LyText, fontSize = 18.sp),
                        cursorBrush = SolidColor(LyAccent),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go, autoCorrectEnabled = false),
                        keyboardActions = KeyboardActions(onGo = { onGo() }),
                        modifier = Modifier.fillMaxWidth().focusRequester(requester).onPreviewKeyEvent { ev ->
                            if (ev.type == KeyEventType.KeyUp && ev.key == Key.Escape) {
                                onCancel(); true
                            } else false
                        },
                    )
                }
                if (field.text.isNotEmpty()) {
                    IconButton(onClick = { onFieldChange(TextFieldValue("")) }, modifier = Modifier.size(40.dp)) {
                        LyIcon(LyIcons.Clear, "清除", LyTextTertiary, size = 20.dp)
                    }
                }
            }
        }
        TextButton(onClick = onCancel) { Text("取消", color = LyAccent, fontSize = 17.sp) }
    }
}
