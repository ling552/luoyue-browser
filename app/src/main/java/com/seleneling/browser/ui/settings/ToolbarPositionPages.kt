package com.seleneling.browser.ui.settings

import androidx.compose.foundation.Canvas
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.seleneling.browser.settings.IslandTuningDraft
import com.seleneling.browser.ui.glass.GlassStyle
import com.seleneling.browser.ui.glass.GlassSurface
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seleneling.browser.settings.BrowserSettings
import com.seleneling.browser.settings.IslandStyle
import com.seleneling.browser.settings.IslandTuning
import com.seleneling.browser.settings.IslandHeights
import com.seleneling.browser.settings.IslandHeightPreset
import androidx.compose.ui.semantics.stateDescription
import com.seleneling.browser.settings.ToolbarChoice
import com.seleneling.browser.settings.ToolbarChoices
import com.seleneling.browser.settings.ToolbarPosition
import com.seleneling.browser.ui.chrome.DynamicToolbarPill
import com.seleneling.browser.ui.chrome.IslandActions
import com.seleneling.browser.ui.chrome.IslandLayout
import com.seleneling.browser.ui.chrome.IslandRect
import com.seleneling.browser.ui.chrome.Security
import com.seleneling.browser.ui.chrome.rememberTopCutouts
import com.seleneling.browser.ui.components.FullPage
import com.seleneling.browser.ui.components.LyInsets
import com.seleneling.browser.ui.components.SectionLabel
import com.seleneling.browser.ui.components.SettingsCard
import com.seleneling.browser.ui.components.SettingsDivider
import com.seleneling.browser.ui.components.lySwitchColors
import com.seleneling.browser.ui.icons.LyIcon
import com.seleneling.browser.ui.icons.LyIcons
import com.seleneling.browser.ui.theme.LyAccent
import com.seleneling.browser.ui.theme.LyBackground
import com.seleneling.browser.ui.theme.LyDivider
import com.seleneling.browser.ui.theme.LyText
import com.seleneling.browser.ui.theme.LyTextSecondary
import com.seleneling.browser.ui.theme.LyTextTertiary
import kotlin.math.roundToInt

private typealias Update = ((BrowserSettings) -> BrowserSettings) -> Unit

/** 预览用的挖孔（窗口坐标，像素）。正常为 null = 读本机真实挖孔；截图测试里注入模拟值。 */
internal val LocalPreviewCutouts = compositionLocalOf<List<IslandRect>?> { null }

/** 自动中间留空（dp）= 本机挖孔宽 + 两边各 5dp；无挖孔 0。设置页和 24b 微调页都只用这一个算法。 */
internal fun autoGapDp(screenWidthPx: Float, cutouts: List<IslandRect>, density: Float): Int =
    (IslandLayout.autoGap(screenWidthPx, cutouts, density) / density).roundToInt()

/** 本机自动中间留空（dp）。 */
@Composable
private fun rememberAutoGapDp(): Int {
    val density = LocalDensity.current
    val screenW = LocalView.current.width.toFloat().takeIf { it > 0f } ?: with(density) { 393.dp.toPx() }
    val cutouts = LocalPreviewCutouts.current ?: rememberTopCutouts()
    return autoGapDp(screenW, cutouts, density.density)
}

/** 本机胶囊最低高度（挖孔直径 + 8dp；无挖孔 0）。 */
@Composable
private fun rememberCameraMinHeightDp(): Int {
    val density = LocalDensity.current
    val screenW = LocalView.current.width.toFloat().takeIf { it > 0f } ?: with(density) { 393.dp.toPx() }
    val cutouts = LocalPreviewCutouts.current ?: rememberTopCutouts()
    return IslandLayout.cameraMinHeightDp(screenW, cutouts, density.density)
}

/**
 * 设置 · 工具栏位置（设计稿 24，Sunny 终稿方案 A）：
 * 顶部（默认）/ 底部 → 顶部时开关「浏览网页时收成灵动工具栏」→ 灵动工具栏配色 → 位置微调入口与当前值。
 * 选项列表来自 [ToolbarChoices.OPTIONS]；加上 DYNAMIC 即方案 B（三选一，开关自动隐藏）。
 */
/** 0.3.20：灵动工具栏自动收回时长选项（秒；0 = 永不）。 */
private val IslandAutoCollapseOptions = listOf("3 秒" to 3, "5 秒" to 5, "10 秒" to 10, "30 秒" to 30, "永不" to 0)

@Composable
fun ToolbarPositionPage(settings: BrowserSettings, onWallpaper: Boolean, onUpdate: Update, onBack: () -> Unit, onTune: () -> Unit, onGestures: () -> Unit = {}) {
    FullPage("工具栏位置", onBack, onWallpaper) {
        Column(Modifier.verticalScroll(rememberScrollState()).windowInsetsPadding(LyInsets.bottomBars)) {
            Spacer(Modifier.height(4.dp))
            val default = BrowserSettings().toolbarChoice
            SettingsCard {
                ToolbarChoices.OPTIONS.forEachIndexed { i, c ->
                    if (i > 0) SettingsDivider()
                    CheckRow(c.label, settings.toolbarChoice == c, isDefault = c == default) { onUpdate { it.withToolbarChoice(c) } }
                }
            }
            if (!ToolbarChoices.dynamicIsOption && settings.toolbarPosition == ToolbarPosition.TOP) {
                Spacer(Modifier.height(12.dp))
                SettingsCard {
                    CaptionSwitchRow("浏览网页时收成灵动工具栏", "顶部模式下默认开启，浏览时收成顶部悬浮胶囊。", settings.dynamicToolbar) { on ->
                        onUpdate { it.copy(dynamicToolbar = on) }
                    }
                }
            }
            if (settings.dynamicToolbarActive) {
                SectionLabel("灵动工具栏配色", onWallpaper)
                SettingsCard {
                    IslandStyle.entries.forEachIndexed { i, st ->
                        if (i > 0) SettingsDivider()
                        CheckRow(st.label, settings.islandStyle == st, isDefault = st == IslandStyle.FOLLOW_THEME) { onUpdate { it.copy(islandStyle = st) } }
                    }
                }
                SectionLabel("灵动工具栏", onWallpaper)
                SettingsCard {
                    InfoRow("胶囊手势", gestureSummary(settings.capsuleGestures), chevron = true, stacked = true, onClick = onGestures)
                }
                // 0.3.20：展开后无操作自动收回的时长（默认 5 秒；“永不”则一直展开，直到点网页或滚动）。
                SectionLabel("自动收回", onWallpaper)
                SettingsCard {
                    IslandAutoCollapseOptions.forEachIndexed { i, (label, seconds) ->
                        if (i > 0) SettingsDivider()
                        CheckRow(label, settings.islandAutoCollapseSeconds == seconds, isDefault = seconds == 5) { onUpdate { it.copy(islandAutoCollapseSeconds = seconds) } }
                    }
                }
                SectionLabel("灵动工具栏位置微调", onWallpaper)
                val t = settings.islandTuning
                val autoGap = rememberAutoGapDp()
                SettingsCard {
                    InfoRow("调整位置（在真实屏幕上调）", null, chevron = true, onClick = onTune)
                    SettingsDivider()
                    InfoRow("水平偏移", "${t.offsetX} dp", onClick = onTune)
                    SettingsDivider()
                    InfoRow("垂直偏移", "${t.offsetY} dp", onClick = onTune)
                    SettingsDivider()
                    InfoRow("中间留空宽度", t.gap?.let { "$it dp" } ?: "自动 $autoGap dp", onClick = onTune)
                }
                // 0.3.1：高度直接在这里改、立即保存生效（真实浏览界面的胶囊、顶部条带、网页顶边一起变），不再只能进微调页改草稿
                val cameraMin = rememberCameraMinHeightDp()
                SettingsCard {
                    IslandHeightSection(t.height, cameraMin) { v -> onUpdate { it.copy(islandTuning = it.islandTuning.copy(height = v)) } }
                    Spacer(Modifier.height(8.dp))
                }
                Footnote("默认按系统挖孔位置自动对准。\n进入后在真实屏幕上对着摄像头调节。\n点胶囊展开；在胶囊或它下方的小把手处往下拉 = 刷新（从状态栏处下拉交给系统）。")
            } else if (ToolbarChoices.dynamicIsOption) {
                Footnote(ToolbarChoices.FOOTNOTE)
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}

/**
 * 设置 · 位置微调（设计稿 24b，Sunny 定稿）：整屏模拟浏览状态，**顶部是真药丸**（真实挖孔、真实坐标、隐藏状态栏），
 * 底部面板放在屏幕下半部、绝不挡住药丸：水平偏移 / 垂直偏移 / 中间留空宽度三个滑杆各带 −1dp / +1dp，
 * 按钮「恢复自动对准」「取消」「保存」。也可以直接拖动顶部药丸改水平 / 垂直偏移（按 dp 取整、限制范围，滑块数值同步）。
 * 改动先记在 [IslandTuningDraft]，药丸跟着草稿实时移动 / 变宽；
 * 取消 = 丢弃改动回到进入前的值并退出；保存 = 持久化并退出；返回键 = 取消。
 */
@Composable
fun IslandTuningPage(settings: BrowserSettings, onWallpaper: Boolean, onUpdate: Update, onBack: () -> Unit) {
    val draft = remember { IslandTuningDraft(settings.islandTuning) }
    var live by remember { mutableStateOf(draft.value) }
    var folded by remember { mutableStateOf(false) }
    var pillRect by remember { mutableStateOf<IslandRect?>(null) }
    fun edit(f: (IslandTuning) -> IslandTuning) { draft.update(f); live = draft.value }
    // 0.3.1：高度一改就保存（与设置页一致），取消只丢弃位置 / 留空的改动
    fun editHeight(v: Int) { edit { it.copy(height = v) }; val h = live.height; onUpdate { it.copy(islandTuning = it.islandTuning.copy(height = h)) } }
    val cancel = { draft.cancel(); live = draft.value; onBack() }
    val save = { val v = draft.save(); onUpdate { it.copy(islandTuning = v) }; onBack() }
    BackHandler(onBack = cancel)
    HideStatusBar()

    val density = LocalDensity.current
    val cutouts = LocalPreviewCutouts.current ?: rememberTopCutouts()
    val topInset = WindowInsets.displayCutout.getTop(density).toFloat()
    val autoGap = rememberAutoGapDp()
    val cameraMin = rememberCameraMinHeightDp()
    BoxWithConstraints(Modifier.fillMaxSize().background(LyBackground)) {
        val w = constraints.maxWidth.toFloat()
        val reserve = with(density) { IslandLayout.reserve(w, topInset, cutouts, density.density, live).toDp() }
        // 模拟网页（顶部让出条带，与浏览时一致），整体只轻微压暗；药丸不压暗
        TuningBackdropPage(reserve)
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.22f)))
        // 顶部真药丸：窗口坐标、真实挖孔，跟着草稿实时变
        DynamicToolbarPill(
            "https://example.com/articles/design-system", Security.SECURE, null, cutouts, topInset, settings.islandPosition,
            IslandActions(onExpand = {}, onBack = {}, onForward = {}, onRefresh = {}),
            style = settings.islandStyle, tuning = live, interactive = false, onPillRect = { pillRect = it },
        )
        // 药丸下方的提示小胶囊（白色；深色 / 玻璃相应适配）
        pillRect?.let { r ->
            val glass = com.seleneling.browser.ui.glass.LocalGlass.current.enabled
            val darkUi = LyBackground.luminance() < 0.3f
            val (fill, ink) = when {
                glass && darkUi -> Color(0xB33C414A) to Color.White
                darkUi -> Color(0xF21E2430) to Color(0xFFF4F5F7)
                else -> Color(0xF7FFFFFF) to Color(0xFF3A3F47)
            }
            Box(Modifier.fillMaxWidth().padding(top = with(density) { r.bottom.toDp() } + 8.dp), contentAlignment = Alignment.TopCenter) {
                Text(
                    "拖动滑块，让真实摄像头正好落在胶囊中间留空处", color = ink, fontSize = 12.sp,
                    modifier = Modifier.shadow(2.dp, CircleShape).clip(CircleShape).background(fill)
                        .border(0.5.dp, if (darkUi || glass) Color(0x33FFFFFF) else Color(0x1A000000), CircleShape)
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                )
            }
        }
        // 直接拖动药丸：在不随药丸移动的整屏层上量位移（药丸自己在动，不能在它身上量），只认从药丸附近开始的拖动
        val slop = with(density) { 16.dp.toPx() }
        Box(
            Modifier.fillMaxSize().semantics { contentDescription = "拖动药丸调整位置" }.pointerInput(Unit) {
                var active = false
                var total = Offset.Zero
                detectDragGestures(
                    onDragStart = { at ->
                        val r = pillRect
                        active = r != null && at.x in (r.left - slop)..(r.right + slop) && at.y in (r.top - slop)..(r.bottom + slop)
                        total = Offset.Zero
                        if (active) draft.beginDrag()
                    },
                    onDragEnd = { if (active) draft.endDrag(); active = false },
                    onDragCancel = { if (active) draft.endDrag(); active = false },
                ) { change, d ->
                    if (!active) return@detectDragGestures
                    change.consume()
                    total += d
                    draft.dragTo(total.x / density.density, total.y / density.density)
                    live = draft.value
                }
            },
        )
        // 底部面板：只占下半屏
        val maxPanel = with(density) { (constraints.maxHeight / 2f).toDp() }
        GlassSurface(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().heightIn(max = maxPanel)
                .semantics { contentDescription = "位置微调面板" },
            RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), GlassStyle.Card,
        ) {
            // 0.3.0：内容多了（高度设置），按钮行固定在面板底部，上面的内容单独滚动，保存 / 取消始终可见
            Column(Modifier.fillMaxWidth().windowInsetsPadding(LyInsets.bottomBars).padding(bottom = 10.dp)) {
            Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                Box(Modifier.padding(top = 8.dp).align(Alignment.CenterHorizontally).size(36.dp, 4.dp).background(LyDivider, CircleShape))
                Row(
                    Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp)
                        .clickable(onClickLabel = if (folded) "展开面板" else "收起面板") { folded = !folded },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LyIcon(if (folded) LyIcons.Up else LyIcons.Down, null, LyTextTertiary, size = 14.dp)
                    Text(if (folded) "展开面板" else "面板可收起", color = LyTextTertiary, fontSize = 11.sp)
                }
                Text("灵动工具栏位置", color = LyText, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp, bottom = 2.dp))
                if (!folded) {
                    TuningRow("水平偏移", live.offsetX, IslandTuning.OFFSET_X_RANGE) { v -> edit { it.copy(offsetX = v) } }
                    SettingsDivider()
                    TuningRow("垂直偏移", live.offsetY, IslandTuning.OFFSET_Y_RANGE) { v -> edit { it.copy(offsetY = v) } }
                    SettingsDivider()
                    TuningRow("中间留空宽度", live.gap ?: autoGap, IslandTuning.GAP_RANGE, fromStart = true) { v -> edit { it.copy(gap = v) } }
                    SettingsDivider()
                    IslandHeightSection(live.height, cameraMin) { v -> editHeight(v) }
                    Text("默认按系统挖孔位置自动对准", color = LyTextTertiary, fontSize = 12.sp,
                        modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp))
                }
            }
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PanelButton("恢复自动对准", Modifier.weight(1.2f), PanelButtonKind.OUTLINE, enabled = !live.isAuto) { draft.restoreAuto(); live = draft.value }
                    PanelButton("取消", Modifier.weight(0.82f), PanelButtonKind.OUTLINE, onClick = cancel)
                    PanelButton("保存", Modifier.weight(0.82f), PanelButtonKind.FILLED, onClick = save)
                }
            }
        }
    }
}

/** 微调页背后的示例网页（与截图里的 FakePage 同风格）。 */
@Composable
private fun TuningBackdropPage(reserve: androidx.compose.ui.unit.Dp) {
    val dark = LyBackground.luminance() < 0.3f
    val body = if (dark) Color(0xFF15171B) else Color.White
    val ink = if (dark) Color(0xFFE7E9EE) else Color(0xFF1F2430)
    val sub = if (dark) Color(0xFF9AA0AA) else Color(0xFF6B7280)
    val bar = if (dark) Color(0xFF2A2E35) else Color(0xFFE7E9EE)
    Column(Modifier.fillMaxSize().background(body)) {
        Spacer(Modifier.fillMaxWidth().height(reserve).background(if (dark) Color(0xFF1B2333) else com.seleneling.browser.ui.chrome.IslandBandLight))
        Row(Modifier.fillMaxWidth().height(56.dp).background(Color(0xFF2F5D99)).padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("EXAMPLE", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            listOf("文章", "归档", "关于").forEach { Text(it, color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp, modifier = Modifier.padding(start = 26.dp)) }
        }
        Column(Modifier.padding(horizontal = 24.dp)) {
            Text("页面标题示例", color = ink, fontSize = 28.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 26.dp))
            Text("示例站点 · 2026年11月12日", color = sub, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
            Text("正文从这里开始。底部的按钮、导航和加载更多都应该能完整露出，不被工具栏挡住。滚动时工具栏可收起，点一下或上滑再展开。",
                color = ink, fontSize = 16.sp, lineHeight = 26.sp, modifier = Modifier.padding(top = 14.dp))
            repeat(3) { Box(Modifier.padding(top = 12.dp).fillMaxWidth().height(14.dp).background(bar, RoundedCornerShape(6.dp))) }
            Box(Modifier.padding(top = 16.dp).fillMaxWidth().height(180.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xFF3D6E8A)))
        }
    }
}

private enum class PanelButtonKind { TEXT, OUTLINE, FILLED }

@Composable
private fun PanelButton(text: String, modifier: Modifier, kind: PanelButtonKind, enabled: Boolean = true, onClick: () -> Unit) {
    val shape = CircleShape
    var m = modifier.height(44.dp).clip(shape)
    m = when (kind) {
        PanelButtonKind.FILLED -> m.background(LyAccent)
        // 描边加强（玻璃上也要看得清）
        PanelButtonKind.OUTLINE -> m.background(LyBackground.copy(alpha = 0.55f)).border(1.25.dp, LyText.copy(alpha = 0.32f), shape)
        PanelButtonKind.TEXT -> m.background(LyAccent.copy(alpha = 0.10f))
    }
    Box(m.clickable(enabled = enabled, role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Text(
            text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
            color = when {
                kind == PanelButtonKind.FILLED -> Color.White
                !enabled -> LyTextTertiary
                kind == PanelButtonKind.TEXT -> LyAccent
                else -> LyText
            },
        )
    }
}

/** 微调页隐藏状态栏（与浏览时灵动工具栏一致），退出时恢复。 */
@Composable
private fun HideStatusBar() {
    val view = LocalView.current
    DisposableEffect(view) {
        val activity = view.context.findActivity()
        val controller = activity?.window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.statusBars())
        onDispose { controller?.show(WindowInsetsCompat.Type.statusBars()) }
    }
}

private tailrec fun android.content.Context.findActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun CheckRow(label: String, checked: Boolean, isDefault: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 54.dp).clickable(role = Role.RadioButton, onClick = onClick).padding(start = 20.dp, end = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = LyText, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, softWrap = false)
        if (isDefault) Text("默认", color = LyTextTertiary, fontSize = 12.sp, modifier = Modifier.padding(start = 8.dp))
        Spacer(Modifier.weight(1f))
        if (checked) LyIcon(LyIcons.Check, "已选", LyAccent, size = 20.dp)
    }
}

@Composable
private fun CaptionSwitchRow(label: String, caption: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable { onChange(!checked) }.padding(start = 20.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, color = LyText, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, softWrap = false)
            Text(caption, color = LyTextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
        }
        Switch(checked = checked, onCheckedChange = onChange, colors = lySwitchColors())
    }
}

@Composable
private fun InfoRow(label: String, value: String?, chevron: Boolean = false, stacked: Boolean = false, onClick: () -> Unit) {
    val endPad = if (chevron) 14.dp else 22.dp
    if (stacked && value != null) {
        // 64dp 两行：标题不可压缩；摘要在第二行单行省略；右侧只留 Chevron。
        Row(
            Modifier.fillMaxWidth().height(64.dp).clickable(onClick = onClick).padding(start = 20.dp, end = endPad),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(label, color = LyText, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, softWrap = false)
                Text(value, color = LyTextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (chevron) LyIcon(LyIcons.Chevron, null, LyTextTertiary, Modifier.padding(start = 2.dp), size = 20.dp)
        }
    } else {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 50.dp).clickable(onClick = onClick).padding(start = 20.dp, end = endPad),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, color = LyText, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, softWrap = false)
            if (value != null) {
                Text(
                    value, color = LyTextTertiary, fontSize = 15.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End,
                    modifier = Modifier.weight(1f, fill = true).padding(start = 12.dp),
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            if (chevron) LyIcon(LyIcons.Chevron, null, LyTextTertiary, Modifier.padding(start = 2.dp), size = 20.dp)
        }
    }
}

/**
 * 设计稿 29「灵动工具栏高度」：紧凑 30 / 标准 34（默认）/ 宽松 38 / 自定义（滑块 28–44dp，步进 1dp）。
 * 0.3.1：[onChange] 立即持久化（设置页 / 微调页都是），真实浏览界面的胶囊、条带、网页顶边一起变。实际高度不低于挖孔直径 + 8dp（[cameraMin]），不足时自动抬到最小值。
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun IslandHeightSection(height: Int?, cameraMin: Int, onChange: (Int) -> Unit) {
    val chosen = IslandHeights.chosen(height)
    var customMode by remember { mutableStateOf(IslandHeights.presetOf(height) == IslandHeightPreset.CUSTOM) }
    val selected = if (customMode && height != null) IslandHeightPreset.CUSTOM else IslandHeights.presetOf(height)
    val effective = maxOf(chosen, cameraMin)
    val range = IslandTuning.HEIGHT_RANGE
    // Sunny：硬件最低值（宽刘海 / 挖孔 + 8dp）高于部分预设或滑块值时，在设置页写明「此设备最低 XXdp」，
    // 低于它的预设显示为不可用（不能点、不会被当成生效值），滑块夹到最低值。0.2.9 的宽刘海逻辑不变（胶囊必须盖住刘海）。
    val minLocked = cameraMin > range.first
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 18.dp, top = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("灵动工具栏高度", color = LyText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text("${effective}dp", color = LyAccent, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
        // 硬件最低值写在标题下方，预设之前，一眼可见
        if (minLocked) {
            Text(
                "此设备最低 ${cameraMin}dp，更低的高度不可用",
                color = LyTextSecondary, fontSize = 12.sp,
                modifier = Modifier.padding(top = 2.dp).semantics { contentDescription = "此设备最低 ${cameraMin}dp" },
            )
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IslandHeightPreset.entries.forEach { p ->
                val available = IslandHeights.presetAvailable(p, cameraMin)
                // 低于硬件最低值的预设即使存的就是它，也不显示为「已选」（实际生效的是最低值，归到自定义）
                val on = available && p == (if (selected.dp != null && selected.dp < cameraMin) IslandHeightPreset.CUSTOM else selected)
                Box(
                    Modifier.weight(1f).height(34.dp).clip(CircleShape)
                        .background(
                            when {
                                !available -> LyTextTertiary.copy(alpha = 0.10f)
                                on -> Color(0xFF0A84FF)
                                else -> Color(0xFF0A84FF).copy(alpha = 0.10f)
                            },
                        )
                        .clickable(enabled = available, role = Role.RadioButton, onClickLabel = p.label) {
                            customMode = p == IslandHeightPreset.CUSTOM
                            val v = p.dp
                            if (v != null) onChange(v) else if (chosen < cameraMin) onChange(cameraMin.coerceIn(range))
                        }
                        .semantics {
                            contentDescription = "高度 ${p.label}"
                            stateDescription = when { !available -> "此设备不可用"; on -> "已选"; else -> "未选" }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        p.label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        color = when { !available -> LyTextTertiary.copy(alpha = 0.55f); on -> Color.White; else -> Color(0xFF0A84FF) },
                        textDecoration = if (available) null else androidx.compose.ui.text.style.TextDecoration.LineThrough,
                    )
                }
            }
        }
        Slider(
            value = IslandHeights.sliderValue(chosen, cameraMin).toFloat(),
            onValueChange = { v ->
                val n = IslandHeights.sliderValue(v.roundToInt(), cameraMin)
                customMode = IslandHeights.presetOf(n) == IslandHeightPreset.CUSTOM
                onChange(n)
            },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = range.last - range.first - 1,
            modifier = Modifier.fillMaxWidth().height(36.dp).padding(top = 4.dp).semantics { contentDescription = "灵动工具栏高度滑块" },
            thumb = {
                Box(Modifier.size(24.dp).shadow(2.dp, CircleShape).background(Color.White, CircleShape).border(0.5.dp, LyDivider, CircleShape))
            },
            track = { st ->
                val active = LyAccent
                val inactive = LyAccent.copy(alpha = 0.12f)
                Canvas(Modifier.fillMaxWidth().height(4.dp)) {
                    val span = st.valueRange.endInclusive - st.valueRange.start
                    val f = if (span <= 0f) 0f else ((st.value - st.valueRange.start) / span).coerceIn(0f, 1f)
                    val y = size.height / 2f
                    drawLine(inactive, Offset(0f, y), Offset(size.width, y), size.height, androidx.compose.ui.graphics.StrokeCap.Round)
                    drawLine(active, Offset(0f, y), Offset(size.width * f, y), size.height, androidx.compose.ui.graphics.StrokeCap.Round)
                }
            },
        )
        Row(Modifier.fillMaxWidth()) {
            Text("${range.first}dp", color = LyTextTertiary, fontSize = 11.sp, modifier = Modifier.weight(1f))
            Text("${range.last}dp", color = LyTextTertiary, fontSize = 11.sp)
        }

    }
}

@Composable
private fun Footnote(text: String) {
    Text(text, color = LyTextSecondary, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(start = 28.dp, end = 20.dp, top = 8.dp))
}

/** 一行：标题 + 当前值；下面「−  滑杆  +」，±1dp。[fromStart] = 滑杆从最左起算的已填充轨道（宽度类），否则居中为 0。 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun TuningRow(label: String, value: Int, range: IntRange, fromStart: Boolean = false, suffix: String = "", onChange: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 18.dp, top = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = LyText, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, softWrap = false)
            Text("$value dp$suffix", color = LyTextTertiary, fontSize = 14.sp, maxLines = 1, modifier = Modifier.padding(start = 12.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StepButton("−", "$label 减 1dp", value > range.first) { onChange((value - 1).coerceIn(range)) }
            val active = if (fromStart) LyAccent else LyDivider
            val inactive = LyDivider
            Slider(
                value = value.toFloat(),
                onValueChange = { onChange(it.roundToInt().coerceIn(range)) },
                valueRange = range.first.toFloat()..range.last.toFloat(),
                modifier = Modifier.weight(1f).height(36.dp).semantics { contentDescription = label },
                thumb = {
                    Box(Modifier.size(24.dp).shadow(2.dp, CircleShape).background(Color.White, CircleShape).border(0.5.dp, LyDivider, CircleShape))
                },
                track = { st ->
                    Canvas(Modifier.fillMaxWidth().height(4.dp)) {
                        val span = st.valueRange.endInclusive - st.valueRange.start
                        val f = if (span <= 0f) 0f else ((st.value - st.valueRange.start) / span).coerceIn(0f, 1f)
                        val y = size.height / 2f
                        drawLine(inactive, Offset(0f, y), Offset(size.width, y), size.height, androidx.compose.ui.graphics.StrokeCap.Round)
                        drawLine(active, Offset(0f, y), Offset(size.width * f, y), size.height, androidx.compose.ui.graphics.StrokeCap.Round)
                    }
                },
            )
            StepButton("+", "$label 加 1dp", value < range.last) { onChange((value + 1).coerceIn(range)) }
        }
    }
}

@Composable
private fun StepButton(text: String, description: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(34.dp).clip(CircleShape).border(1.dp, LyDivider, CircleShape).background(LyBackground)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { Text(text, fontSize = 20.sp, fontWeight = FontWeight.Medium, color = if (enabled) LyText else LyTextTertiary) }
}


fun gestureSummary(map: com.seleneling.browser.settings.CapsuleGestureMap): String =
    "左滑 ${map.left.label} · 右滑 ${map.right.label} · 下滑 ${map.down.label} · 双击 ${map.doubleTap.label}"
