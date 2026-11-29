package com.seleneling.browser.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seleneling.browser.settings.BrowserSettings
import com.seleneling.browser.settings.CapsuleAction
import com.seleneling.browser.settings.CapsuleActionPickerItems
import com.seleneling.browser.settings.CapsuleGesture
import com.seleneling.browser.settings.CapsuleGestureMap
import com.seleneling.browser.ui.chrome.IslandGestures
import com.seleneling.browser.ui.components.FullPage
import com.seleneling.browser.ui.components.LyBottomSheet
import com.seleneling.browser.ui.components.LyInsets
import com.seleneling.browser.ui.components.SettingsCard
import com.seleneling.browser.ui.components.SettingsDivider
import com.seleneling.browser.ui.icons.LyIcon
import com.seleneling.browser.ui.icons.LyIcons
import com.seleneling.browser.ui.theme.LyAccent
import com.seleneling.browser.ui.theme.LyField
import com.seleneling.browser.ui.theme.LyText
import com.seleneling.browser.ui.theme.LyTextSecondary
import com.seleneling.browser.ui.theme.LyTextTertiary
import androidx.compose.foundation.layout.windowInsetsPadding
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 设置 · 灵动工具栏 · 胶囊手势（设计稿 41）。 */
@Composable
fun CapsuleGesturePage(
    settings: BrowserSettings,
    onWallpaper: Boolean,
    onUpdate: ((BrowserSettings) -> BrowserSettings) -> Unit,
    onBack: () -> Unit,
    initialLastGesture: String? = null,
) {
    var picking by remember { mutableStateOf<CapsuleGesture?>(null) }
    var previewFlash by remember { mutableStateOf<String?>(null) }
    var lastGesture by remember { mutableStateOf(initialLastGesture) }
    val map = settings.capsuleGestures
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val mapState = rememberUpdatedState(map)
    var flashJob by remember { mutableStateOf<Job?>(null) }
    fun preview(gesture: CapsuleGesture) {
        val action = mapState.value.action(gesture)
        lastGesture = "刚才：${gesture.label} → ${action.label}"
        if (action == CapsuleAction.NONE) return
        flashJob?.cancel()
        previewFlash = action.doneFlash ?: action.label
        flashJob = scope.launch {
            delay(800)
            previewFlash = null
        }
    }
    FullPage("胶囊手势", onBack, onWallpaper) {
        Column(Modifier.verticalScroll(rememberScrollState()).windowInsetsPadding(LyInsets.bottomBars).padding(bottom = 28.dp)) {
            SettingsCard {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(36.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(LyField)
                            .pointerInput(map.waitForDoubleTap) {
                                val thresholdPx = IslandGestures.THRESHOLD_DP * density.density
                                var total = 0f to 0f
                                detectDragGestures(
                                    onDragStart = { total = 0f to 0f },
                                    onDragEnd = {
                                        IslandGestures.kind(total.first, total.second, thresholdPx, true, density.density)?.let { preview(it) }
                                    },
                                    onDragCancel = { total = 0f to 0f },
                                ) { change, d ->
                                    change.consume()
                                    total = (total.first + d.x) to (total.second + d.y)
                                }
                            }
                            .pointerInput(map.waitForDoubleTap, map.doubleTap) {
                                detectTapGestures(
                                    onDoubleTap = { preview(CapsuleGesture.DOUBLE_TAP) },
                                )
                            }
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LyIcon(LyIcons.Back, null, LyAccent.copy(alpha = 0.55f), size = 16.dp)
                        Text(
                            previewFlash ?: "在胶囊上试一下",
                            color = LyAccent,
                            fontSize = 13.sp,
                            modifier = Modifier.weight(1f),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                        LyIcon(LyIcons.Forward, null, LyAccent.copy(alpha = 0.55f), size = 16.dp)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        lastGesture ?: "点下面一行选动作；也可在上面的预览条上试手势。",
                        color = LyTextSecondary,
                        fontSize = 12.sp,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            SettingsCard {
                CapsuleGesture.entries.forEachIndexed { i, g ->
                    if (i > 0) SettingsDivider()
                    val action = map.action(g)
                    Row(
                        Modifier.fillMaxWidth().height(52.dp).clickable { picking = g }.padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(30.dp).clip(RoundedCornerShape(8.dp)).background(LyField),
                            contentAlignment = Alignment.Center,
                        ) {
                            LyIcon(iconForGesture(g), null, LyAccent, size = 16.dp)
                        }
                        Spacer(Modifier.size(12.dp))
                        Text(g.label, color = LyText, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, softWrap = false)
                        Text(
                            action.label, color = LyAccent, fontSize = 14.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End,
                            modifier = Modifier.weight(1f, fill = true).padding(start = 8.dp),
                        )
                        LyIcon(LyIcons.Chevron, null, LyTextTertiary, size = 18.dp)
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("单击胶囊固定为展开，不能改", color = LyTextSecondary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                Text(
                    "恢复默认",
                    color = LyAccent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable { onUpdate { it.copy(capsuleGestures = CapsuleGestureMap.DEFAULT) } },
                )
            }
        }
    }
    picking?.let { gesture ->
        CapsuleActionPickerSheet(
            gesture = gesture,
            current = map.action(gesture),
            onPick = { action ->
                onUpdate { it.copy(capsuleGestures = it.capsuleGestures.with(gesture, action)) }
                picking = null
            },
            onDismiss = { picking = null },
        )
    }
}

/** 设计稿 41b：5 列网格，同主菜单样式，点一下立即生效并关闭。 */
@Composable
fun CapsuleActionPickerSheet(
    gesture: CapsuleGesture,
    current: CapsuleAction,
    onPick: (CapsuleAction) -> Unit,
    onDismiss: () -> Unit,
) {
    LyBottomSheet(title = "${gesture.label}胶囊时", onDismiss = onDismiss, trailing = "当前：${current.label}") {
        val actions = CapsuleActionPickerItems
        val cols = 5
        val rows = (actions.size + cols - 1) / cols
        Column(Modifier.fillMaxWidth()) {
            repeat(rows) { r ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    repeat(cols) { c ->
                        val index = r * cols + c
                        if (index < actions.size) {
                            val action = actions[index]
                            val selected = action == current
                            Column(
                                Modifier.weight(1f).clickable { onPick(action) },
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Box(
                                    Modifier.size(42.dp).clip(RoundedCornerShape(13.dp))
                                        .background(if (selected) LyAccent else LyField),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    LyIcon(iconFor(action), action.label, if (selected) androidx.compose.ui.graphics.Color.White else LyAccent, size = 22.dp)
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(action.label, color = LyText, fontSize = if (action.label.length < 5) 11.sp else 10.sp, maxLines = 1)
                            }
                        } else {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

fun iconForGesture(gesture: CapsuleGesture): Int = when (gesture) {
    CapsuleGesture.LEFT -> LyIcons.Forward
    CapsuleGesture.RIGHT -> LyIcons.Back
    CapsuleGesture.DOWN -> LyIcons.Refresh
    CapsuleGesture.DOUBLE_TAP -> LyIcons.Tabs
}

fun iconFor(action: CapsuleAction): Int = when (action) {
    CapsuleAction.NONE -> LyIcons.Minus
    CapsuleAction.BACK -> LyIcons.Back
    CapsuleAction.FORWARD -> LyIcons.Forward
    CapsuleAction.REFRESH -> LyIcons.Refresh
    CapsuleAction.NEW_TAB -> LyIcons.NewTab
    CapsuleAction.TAB_OVERVIEW -> LyIcons.Tabs
    CapsuleAction.HISTORY -> LyIcons.History
    CapsuleAction.DOWNLOADS -> LyIcons.Download
    CapsuleAction.TRANSLATE -> LyIcons.Translate
    CapsuleAction.BOOKMARKS -> LyIcons.Star
    CapsuleAction.SHARE -> LyIcons.Share
    CapsuleAction.COPY_LINK -> LyIcons.Link
    CapsuleAction.SCROLL_TOP -> LyIcons.Up
    CapsuleAction.HOME -> LyIcons.Home
    CapsuleAction.CLOSE_TAB -> LyIcons.Close
    CapsuleAction.REOPEN -> LyIcons.Recent
    CapsuleAction.FIND_IN_PAGE -> LyIcons.FindInPage
    CapsuleAction.NEW_INCOGNITO -> LyIcons.Incognito
    CapsuleAction.MENU -> LyIcons.More
    CapsuleAction.NIGHT_MODE -> LyIcons.NightMode
}
