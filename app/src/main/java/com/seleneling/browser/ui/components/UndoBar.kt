package com.seleneling.browser.ui.components

import androidx.compose.foundation.layout.imePadding
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seleneling.browser.ui.glass.GlassStyle
import com.seleneling.browser.ui.glass.GlassSurface
import com.seleneling.browser.ui.glass.LocalGlass
import com.seleneling.browser.ui.theme.LocalLyPalette
import com.seleneling.browser.ui.theme.LyAccent
import com.seleneling.browser.ui.theme.LyText

/** 撤销条显示时长（毫秒）。 */
const val UNDO_DURATION_MS = 5_000

private val UndoBlue = Color(0xFF5898FF)
private val UndoShape = RoundedCornerShape(27.dp)

/**
 * 删除后的撤销条（设计稿 19 / 19b / 19c）：底部安全区上方的深色半透明胶囊，
 * 左「已删除「×××」」，右蓝色「撤销」，底部约 5 秒倒计时进度条。
 * 计时由组件自己跑：[key] 变化（新的删除）会重新开始；到时调用 [onTimeout]。
 * 浅色 = 深色半透明胶囊；深色主题 = 比卡片亮一级的实色 + 细高光边；液态玻璃 = 深色毛玻璃（不画阴影，描边用共享双线，贴近稿 19c）。
 * [progressOverride] 只给截图测试用，固定倒计时位置。
 */
@Composable
fun UndoBar(
    message: String,
    key: Any,
    onUndo: () -> Unit,
    onTimeout: () -> Unit,
    modifier: Modifier = Modifier,
    durationMs: Int = UNDO_DURATION_MS,
    progressOverride: Float? = null,
) {
    val remaining = remember(key) { Animatable(1f) }
    LaunchedEffect(key) {
        if (progressOverride != null) return@LaunchedEffect
        remaining.snapTo(1f)
        remaining.animateTo(0f, tween(durationMs, easing = LinearEasing))
        onTimeout()
    }
    val fraction = progressOverride ?: remaining.value
    val glass = LocalGlass.current.enabled
    val dark = LocalLyPalette.current.isDark
    // 0.2.6：底部净空用统一的 floatingBottomInset（含手势区/隐藏导航栏/保底），键盘弹出时停在键盘上方
    val nav = maxOf(floatingBottomInset(), 16.dp)
    val outer = modifier.fillMaxWidth()
        .imePadding()
        .padding(start = 16.dp, end = 16.dp, bottom = if (imeBottom() > 0.dp) 8.dp else nav + 8.dp)
        .height(54.dp)
    val content: @Composable () -> Unit = { UndoContent(message, fraction, onUndo) }
    when {
        glass -> GlassSurface(
            outer, UndoShape, GlassStyle.Bar,
            glassFill = Color(0xFF1C2028).copy(alpha = 0.65f),
            fallbackFill = Color(0xFF1C2028).copy(alpha = 0.90f),
            // 稿 19c：走共享玻璃的双线描边（外极淡黑发丝 + 内均匀亮白），不再额外加一圈，避免三层边
            edgeColor = Color.White.copy(alpha = 0.88f),
        ) { content() }
        dark -> Box(
            outer.shadow(10.dp, UndoShape, ambientColor = Color(0x55000000), spotColor = Color(0x55000000))
                .clip(UndoShape).background(Color(0xFF3A3E48))
                .border(1.dp, Color.White.copy(alpha = 0.85f), UndoShape),
        ) { content() }
        else -> Box(
            outer.shadow(10.dp, UndoShape, ambientColor = Color(0x33202838), spotColor = Color(0x33202838))
                .clip(UndoShape).background(Color(0xFF3E4147)),
        ) { content() }
    }
}

@Composable
private fun UndoContent(message: String, remaining: Float, onUndo: () -> Unit) {
    Box(Modifier.fillMaxWidth().fillMaxHeight()) {
        Row(
            Modifier.fillMaxWidth().fillMaxHeight().padding(start = 18.dp, end = 6.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(message, color = Color(0xFFF5F6F8), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f))
            Text(
                "撤销", color = UndoBlue, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onUndo)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            )
        }
        // 5 秒倒计时（稿 19：浅色轨道 + 蓝色剩余，1.5dp，距底 4dp，两端圆头，与胶囊一致）：剩余部分从右往左缩短
        Box(
            Modifier.align(Alignment.BottomStart).padding(start = 14.dp, end = 14.dp, bottom = 4.dp)
                .fillMaxWidth().height(1.5.dp).clip(CircleShape).background(Color(0xFFF7F8FB)),
        ) {
            Box(Modifier.fillMaxWidth(remaining.coerceIn(0f, 1f)).fillMaxHeight().clip(CircleShape).background(UndoBlue))
        }
    }
}


/**
 * 关闭标签的撤销浮条（设计稿 54）：左侧站点图标、文案「已关闭「标题…」」、
 * 倒计时圆环、蓝色「撤销」按钮。浅色/深色/玻璃都走卡片色，不再用旧的深色胶囊。
 */
@Composable
fun TabUndoBar(
    message: String,
    key: Any,
    onUndo: () -> Unit,
    onTimeout: () -> Unit,
    modifier: Modifier = Modifier,
    url: String = "",
    title: String = "",
    durationMs: Int = UNDO_DURATION_MS,
    progressOverride: Float? = null,
    /** 设置页预览时不贴底部安全区。 */
    floating: Boolean = true,
) {
    val remaining = remember(key) { Animatable(1f) }
    LaunchedEffect(key) {
        if (progressOverride != null) return@LaunchedEffect
        remaining.snapTo(1f)
        remaining.animateTo(0f, tween(durationMs, easing = LinearEasing))
        onTimeout()
    }
    val fraction = progressOverride ?: remaining.value
    val nav = if (floating) maxOf(floatingBottomInset(), 16.dp) else 0.dp
    val outer = modifier
        .then(if (floating) Modifier.fillMaxWidth().imePadding().padding(start = 16.dp, end = 16.dp, bottom = if (imeBottom() > 0.dp) 8.dp else nav + 8.dp) else Modifier.fillMaxWidth())
        .height(48.dp)
    val shape = RoundedCornerShape(24.dp)
    GlassSurface(outer, shape, GlassStyle.Card, shadow = true) {
        Row(
            Modifier.fillMaxWidth().fillMaxHeight().padding(start = 10.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(28.dp).clip(CircleShape).background(Color(0xFF1772F6)),
                contentAlignment = Alignment.Center,
            ) {
                SiteIcon(url, title.ifBlank { message }, 28.dp)
            }
            Text(
                message,
                color = LyText,
                fontSize = 13.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(start = 8.dp, end = 8.dp),
            )
            CountdownRing(fraction, Modifier.size(22.dp), stroke = 2.5.dp)
            Spacer(Modifier.size(8.dp))
            Text(
                "撤销",
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(LyAccent)
                    .clickable(onClick = onUndo)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
fun CountdownRing(remaining: Float, modifier: Modifier = Modifier, stroke: Dp = 2.dp) {
    val accent = LyAccent
    val track = accent.copy(alpha = 0.22f)
    Canvas(modifier) {
        val w = stroke.toPx()
        val diameter = (size.minDimension - w).coerceAtLeast(0f)
        val topLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f)
        val arcSize = Size(diameter, diameter)
        drawArc(
            color = track,
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(w),
        )
        val sweep = remaining.coerceIn(0f, 1f) * 360f
        if (sweep > 0f) {
            drawArc(
                color = accent,
                startAngle = -90f,
                sweepAngle = sweep,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(w, cap = if (sweep < 360f) StrokeCap.Round else StrokeCap.Butt),
            )
        }
    }
}
