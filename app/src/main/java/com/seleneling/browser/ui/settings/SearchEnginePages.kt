package com.seleneling.browser.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seleneling.browser.search.QuickSwitch
import com.seleneling.browser.search.SuggestionSetting
import com.seleneling.browser.settings.BrowserSettings
import com.seleneling.browser.settings.SearchEngine
import com.seleneling.browser.ui.chrome.rememberTopCutouts
import com.seleneling.browser.ui.components.FullPage
import com.seleneling.browser.ui.components.LyInsets
import com.seleneling.browser.ui.components.SettingsCard
import com.seleneling.browser.ui.components.SettingsDivider
import com.seleneling.browser.ui.components.SettingsSwitchRow
import com.seleneling.browser.ui.components.SettingsValueRow
import com.seleneling.browser.ui.icons.LyIcon
import com.seleneling.browser.ui.icons.LyIcons
import com.seleneling.browser.ui.search.EngineChipBand
import com.seleneling.browser.ui.search.EngineChipColors
import com.seleneling.browser.ui.search.engineDisabledArrowColor
import com.seleneling.browser.ui.theme.LyAccent
import com.seleneling.browser.ui.theme.LyBackground
import com.seleneling.browser.ui.theme.LyText
import com.seleneling.browser.ui.theme.LyTextSecondary
import com.seleneling.browser.ui.theme.LocalLyPalette
import androidx.compose.foundation.layout.windowInsetsPadding

/** 设置 > 搜索引擎（默认引擎、快捷切换、搜索联想）。 */
@Composable
fun SearchEnginePage(
    settings: BrowserSettings,
    onWallpaper: Boolean,
    onUpdate: ((BrowserSettings) -> BrowserSettings) -> Unit,
    onBack: () -> Unit,
    onPickDefault: () -> Unit,
    onQuickSwitch: () -> Unit,
) {
    FullPage("搜索引擎", onBack, onWallpaper) {
        Column(Modifier.verticalScroll(rememberScrollState()).windowInsetsPadding(LyInsets.bottomBars)) {
            SettingsCard {
                SettingsValueRow("默认搜索引擎", settings.searchEngineLabel(), onClick = onPickDefault)
                SettingsDivider()
                SettingsValueRow(QuickSwitch.LABEL, "${settings.quickSwitchEngines.size} 个", onClick = onQuickSwitch)
                SettingsDivider()
                SettingsSwitchRow(SuggestionSetting.LABEL, settings.onlineSuggestions) { on ->
                    onUpdate { it.copy(onlineSuggestions = on) }
                }
            }
            Text(
                SuggestionSetting.EXPLANATION,
                color = LyTextSecondary, fontSize = 13.sp,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 28.dp),
            )
        }
    }
}

/** 设置 > 搜索引擎 > 快捷切换引擎（设计稿 48b）。 */
@Composable
fun QuickSwitchPage(
    settings: BrowserSettings,
    onWallpaper: Boolean,
    onUpdate: ((BrowserSettings) -> BrowserSettings) -> Unit,
    onBack: () -> Unit,
) {
    val cutouts = rememberTopCutouts()
    val density = LocalDensity.current
    val view = LocalView.current
    val configuration = LocalConfiguration.current
    // 容量与芯片绘制必须跟真工具栏同一套：真实窗口宽 + 真实挖孔矩形；无挖孔就是 (3, 3)，中间留 12dp。
    // 预览条宽度刚好等于工具栏带宽（窗口宽 − 两侧各 8dp），不再用预览宽度或假挖孔去算，
    // 窄屏（如 360dp）上也不会比真工具栏多溢出几 dp。
    val windowWidthPx = view.rootView.width.takeIf { it > 0 }?.toFloat()
        ?: with(density) { configuration.screenWidthDp.dp.toPx() }
    val hole = cutouts.firstOrNull()
    // 预览的示意摄像头必须与芯片排除区同一套几何：有真实挖孔用它，没有就在正中放 12dp 圆点，
    // 排除区 = 摄像头宽 + 两侧各 5dp（容量和绘制一起算）。真工具栏无挖孔仍是正中 12dp 缝，不画摄像头。
    val (cutLeft, cutRight) = QuickSwitch.previewCutoutInWindow(
        windowWidthPx, density.density, hole?.left, hole?.right,
    )
    val sides = QuickSwitch.sideSlotsFromWindow(windowWidthPx, density.density, cutLeft, cutRight)
    val geometry = QuickSwitch.bandGeometry(windowWidthPx, density.density, cutLeft, cutRight)
    val editor = QuickSwitch.editor(settings.quickSwitchEngines, settings.searchEngine, sides)
    FullPage(QuickSwitch.LABEL, onBack, onWallpaper) {
        Column(Modifier.verticalScroll(rememberScrollState()).windowInsetsPadding(LyInsets.bottomBars).padding(bottom = 28.dp)) {
            // 实时预览（宽度 = 工具栏带宽）
            Box(
                Modifier
                    .padding(horizontal = QuickSwitch.BAND_INSET_DP.dp, vertical = 8.dp)
                    .fillMaxWidth()
                    .height(56.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(if (LocalLyPalette.current.isDark) Color(0xFF242834) else Color(0xFFFFFFFF)),
                contentAlignment = Alignment.Center,
            ) {
                val dotDp = with(density) { geometry.cutoutWidthPx.toDp() }
                val dotCenterPx = geometry.centerPx ?: (geometry.widthPx / 2f)
                Box(
                    Modifier.align(Alignment.CenterStart)
                        .offset(x = with(density) { dotCenterPx.toDp() } - dotDp / 2)
                        .size(dotDp).clip(CircleShape).background(Color.Black),
                )
                EngineChipBand(
                    layout = editor.layout,
                    bandWidthPx = geometry.widthPx,
                    cutoutCenterInBandPx = geometry.centerPx,
                    cutoutWidthPx = geometry.cutoutWidthPx,
                    inactiveColor = EngineChipColors.previewInactive(LocalLyPalette.current.isDark),
                )
            }
            // 说明：容量按「从前往后逐个放、放不下就跳过」的贪心方式填格，所以调整顺序后，
            // 实际显示出来的那几个引擎可能随之变化（藏起来的项仍留在列表里）。设计稿没有为此留文案位，这里只做注释。
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(QuickSwitch.USED_FORMAT.format(editor.used, editor.total), color = LyAccent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                Text(QuickSwitch.DRAG_HINT, color = LyTextSecondary, fontSize = 12.sp)
            }
            val draggable = QuickSwitch.draggable(editor.selected, settings.searchEngine)
            var dragging by remember { mutableStateOf<SearchEngine?>(null) }
            var dragOffset by remember { mutableStateOf(0f) }
            var rowHeightPx by remember { mutableStateOf(0f) }
            SettingsCard {
                editor.options.forEachIndexed { i, opt ->
                    val from = dragging?.let { draggable.indexOf(it) } ?: -1
                    val dest = if (from >= 0) QuickSwitch.dragDestination(from, dragOffset, rowHeightPx, draggable.size) else from
                    val my = draggable.indexOf(opt.engine)
                    val shift = when {
                        my < 0 || from < 0 -> 0f
                        opt.engine == dragging -> dragOffset
                        from < dest && my in (from + 1)..dest -> -rowHeightPx
                        dest < from && my in dest until from -> rowHeightPx
                        else -> 0f
                    }
                    QuickSwitchRow(
                        option = opt,
                        shiftY = shift,
                        raised = opt.engine == dragging,
                        onHeight = { if (it > 0f) rowHeightPx = it },
                        onToggle = {
                            if (!opt.enabled && !opt.selected) return@QuickSwitchRow
                            onUpdate { s ->
                                s.copy(quickSwitchEngines = QuickSwitch.toggle(s.quickSwitchEngines, opt.engine, s.searchEngine, sides))
                            }
                        },
                        onDragStart = if (!opt.isDefault && opt.selected) {
                            {
                                dragging = opt.engine
                                dragOffset = 0f
                            }
                        } else null,
                        onDrag = { dy -> dragOffset += dy },
                        onDragEnd = {
                            val start = dragging
                            val src = start?.let { draggable.indexOf(it) } ?: -1
                            val target = if (src >= 0) QuickSwitch.dragDestination(src, dragOffset, rowHeightPx, draggable.size) else src
                            dragging = null
                            dragOffset = 0f
                            if (start != null && src >= 0 && target != src) {
                                onUpdate { s ->
                                    s.copy(quickSwitchEngines = QuickSwitch.reorder(s.quickSwitchEngines, s.searchEngine, src, target, sides))
                                }
                            }
                        },
                    )
                    if (i < editor.options.lastIndex) SettingsDivider()
                }
            }
        }
    }
}

@Composable
private fun QuickSwitchRow(
    option: QuickSwitch.Option,
    shiftY: Float,
    raised: Boolean,
    onHeight: (Float) -> Unit,
    onToggle: () -> Unit,
    onDragStart: (() -> Unit)?,
    onDrag: (Float) -> Unit,
    onDragEnd: () -> Unit,
) {
    val disabledLook = !option.selected && !option.enabled
    // 默认引擎行按禁用行渲染：名字置灰、勾选框置灰、整行不可点；
    // detail 的 "N 格 · 当前默认" 不动，仍是蓝色，标出它是当前默认。
    val nameColor = if (disabledLook || option.isDefault) engineDisabledArrowColor() else LyText
    val tagColor = when {
        option.isDefault -> LyAccent
        disabledLook -> engineDisabledArrowColor()
        else -> LyTextSecondary
    }
    var dragged by remember { mutableStateOf(false) }
    val canDrag = onDragStart != null
    Row(
        Modifier
            .fillMaxWidth()
            .height(44.dp)
            .onGloballyPositioned { onHeight(it.size.height.toFloat()) }
            .zIndex(if (raised) 1f else 0f)
            .graphicsLayer {
                translationY = shiftY
                shadowElevation = if (raised) 8f else 0f
            }
            .then(
                if (canDrag) Modifier.pointerInput(option.engine) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { dragged = true; onDragStart!!() },
                        onDrag = { change, amount -> change.consume(); onDrag(amount.y) },
                        onDragEnd = { onDragEnd(); dragged = false },
                        onDragCancel = { onDragEnd(); dragged = false },
                    )
                } else Modifier,
            )
            .clickable(enabled = option.enabled && !option.isDefault, onClick = { if (dragged) return@clickable; onToggle() })
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val box = RoundedCornerShape(6.dp)
        Box(
            Modifier.size(20.dp).then(
                if (option.selected) Modifier.background(if (option.isDefault) engineDisabledArrowColor() else LyAccent, box)
                else Modifier.border(1.6.dp, if (disabledLook) engineDisabledArrowColor() else LyTextSecondary, box)
            ),
            contentAlignment = Alignment.Center,
        ) {
            if (option.selected) LyIcon(LyIcons.Check, null, Color.White, size = 14.dp)
        }
        Text(option.engine.label, color = nameColor, fontSize = 15.sp, modifier = Modifier.weight(1f).padding(start = 14.dp, end = 8.dp))
        Text(option.detail, color = tagColor, fontSize = 12.sp)
        if (!option.isDefault) {
            // 未勾选也画把手以贴设计稿；只有已选非默认引擎可以长按或拖把手跟手排序
            LyIcon(
                LyIcons.DragHandle,
                if (canDrag) "调整顺序" else null,
                if (canDrag) LyTextSecondary else engineDisabledArrowColor().copy(alpha = 0.55f),
                size = 20.dp,
                modifier = Modifier.padding(start = 8.dp).then(
                    if (canDrag) Modifier.pointerInput(option.engine) {
                        detectDragGestures(
                            onDragStart = { dragged = true; onDragStart!!() },
                            onDrag = { change, amount -> change.consume(); onDrag(amount.y) },
                            onDragEnd = { onDragEnd(); dragged = false },
                            onDragCancel = { onDragEnd(); dragged = false },
                        )
                    } else Modifier,
                ),
            )
        } else {
            Spacer(Modifier.width(28.dp))
        }
    }
}
