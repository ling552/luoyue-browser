package com.seleneling.browser.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seleneling.browser.ui.glass.GlassStyle
import com.seleneling.browser.ui.glass.GlassSurface
import com.seleneling.browser.ui.theme.LyCellOff
import com.seleneling.browser.ui.theme.LyScrim
import com.seleneling.browser.ui.theme.LyText
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * 底部弹层（菜单、设置选项、拦截明细、下载等）。
 * 自绘在同一 Compose 树里（不是独立窗口），这样玻璃面能取到背后的背景源。
 * 高度贴合内容，只留底部安全区；超过 [maxHeightFraction] 时内部滚动。
 */
@Composable
fun LyBottomSheet(
    title: String,
    onDismiss: () -> Unit,
    maxHeightFraction: Float = 0.75f,
    /** 标题行右侧的灰色小字（菜单显示当前域名，设计稿 27）。 */
    trailing: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val enter = remember { Animatable(0f) }
    val drag = remember { Animatable(0f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, tween(220)) }
    fun close() {
        scope.launch { enter.animateTo(0f, tween(160)); onDismiss() }
    }
    BackHandler { close() }
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = enter.value }
                .background(LyScrim.copy(alpha = 0.32f))
                .clickable(remember { MutableInteractionSource() }, indication = null) { close() },
        )
        // 底部留白：系统栏/手势区安全区（至少 24dp）+ 36dp，最后一行不贴屏幕底边（Sunny 0.2.0 第 3 条，对照 02）。
        // 0.2.6：统一用 floatingBottomInset（导航栏 ∪ 可点区域 ∪ 手势区 ∪ 刘海，国产 ROM 不报 inset 时也有保底）。
        // 键盘弹出（弹层里有输入框）时整块弹层抬到键盘上方，底部只留 16dp。
        val navInset = floatingBottomInset()
        val ime = imeBottom()
        val lift = if (ime > navInset) ime else 0.dp
        val bottomGap = if (lift > 0.dp) 16.dp else maxOf(navInset, 24.dp) + 36.dp
        val screenH = LocalConfiguration.current.screenHeightDp.dp
        val top = topBarInset()
        // 内容最高 = 屏幕 × maxHeightFraction，但不超过「状态栏以下、键盘以上」的可用高度
        val maxH = minOf(screenH * maxHeightFraction, screenH - top - lift - bottomGap - 24.dp).coerceAtLeast(120.dp)
        GlassSurface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = lift)
                .fillMaxWidth()
                .offset {
                    val hidden = (1f - enter.value) * with(density) { 600.dp.toPx() }
                    IntOffset(0, (hidden + drag.value).roundToInt())
                }
                .draggable(
                    orientation = Orientation.Vertical,
                    state = rememberDraggableState { d -> scope.launch { drag.snapTo((drag.value + d).coerceAtLeast(0f)) } },
                    onDragStopped = {
                        if (drag.value > with(density) { 110.dp.toPx() }) close() else drag.animateTo(0f)
                    },
                ),
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            style = GlassStyle.Sheet,
            shadow = false,
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxH + bottomGap)
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = bottomGap),
            ) {
                Box(
                    Modifier
                        .align(Alignment.CenterHorizontally)
                        .size(width = 36.dp, height = 4.dp)
                        .background(LyCellOff, RoundedCornerShape(2.dp)),
                )
                Spacer(Modifier.height(14.dp))
                if (trailing.isNullOrEmpty()) {
                    Text(
                        title, color = LyText, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 6.dp, bottom = 12.dp),
                    )
                } else {
                    androidx.compose.foundation.layout.Row(
                        Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(title, color = LyText, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text(trailing, color = com.seleneling.browser.ui.theme.LyTextSecondary, fontSize = 13.sp, maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                }
                content()
            }
        }
    }
}
