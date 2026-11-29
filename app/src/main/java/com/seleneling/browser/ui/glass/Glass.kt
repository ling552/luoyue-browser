package com.seleneling.browser.ui.glass

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.seleneling.browser.ui.theme.LocalLyPalette
import com.seleneling.browser.ui.theme.LySurface

/*
 * 液态玻璃核心（修改前请先问 开发）。
 *
 * 做法（0.2.1）：背景源（[GlassBackdrop]）是一张**预先模糊好的小图**——壁纸按 1/8 尺寸渲染后做
 * 三次盒式模糊（[BoxBlur]），网页是 1/8 尺寸的快照同样模糊。每个玻璃面先按形状裁剪，
 * 再把这张图按根坐标平移贴进来，上面叠半透明底色、顶部高光和双线描边
 *    （外侧 1px 极淡黑发丝线 8–12%，内侧白色高光线，总粗细约 1dp，全部画在形状以内；
 *    底色从发丝线以内开始填，让外侧细线叠在背景上，浅色/深色网页上轮廓都分得开）。
 *  - 模糊只在背景源变化时算一次（壁纸更换、页面加载完、停止滚动 400ms、打开菜单/建议），
 *    绘制时只是贴图；从不逐帧实时模糊 WebView。
 *  - 贴图画在裁剪之后，所以边缘干净，不会有模糊光晕溢出圆角（Sunny 0.2.0 第 2 条）。
 *    玻璃态不画任何阴影/elevation（阴影会被背景染色成一圈青雾），也不用 RenderEffect
 *    （它的边缘模式会画到边界外）。截图测试 glassCheck 会比较有/无胶囊两张图，确认胶囊外像素完全不变。
 *  - API 26–30 不使用背景源，改用更不透明的底色（fallbackAlpha）。
 */

@Immutable
data class GlassConfig(val enabled: Boolean = false) {
    val blurSupported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
}

val LocalGlass = compositionLocalOf { GlassConfig() }

/** 背景源：在「根坐标」里绘制玻璃面背后的内容。 */
class GlassBackdrop(val draw: DrawScope.(rootSize: Size) -> Unit)

val LocalGlassBackdrop = compositionLocalOf<GlassBackdrop?> { null }
/** 根布局尺寸（像素），背景源按它铺满。 */
val LocalRootSize = compositionLocalOf { Size.Zero }

enum class GlassStyle(
    val glassAlpha: Float,
    val fallbackAlpha: Float,
    val blur: Dp,
    val elevation: Dp,
) {
    /** 底栏胶囊、建议卡片。 */
    Bar(0.50f, 0.86f, 22.dp, 10.dp),
    /** 设置分组卡、快捷中心卡片。 */
    Card(0.52f, 0.82f, 20.dp, 6.dp),
    /** 菜单 / 选项弹层：约 0.90 不透明 + 强模糊，背后网页文字不可读。 */
    Sheet(0.90f, 0.96f, 48.dp, 0.dp),
    /** 壁纸上文字/图块的浅色托底（0.55–0.65 白）。 */
    Backing(0.60f, 0.65f, 12.dp, 0.dp),
}

@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape,
    style: GlassStyle = GlassStyle.Card,
    solidColor: Color = LySurface,
    /** 非玻璃时是否带阴影。 */
    shadow: Boolean = true,
    /** 网页 theme-color 淡染（只染色，不模糊网页）。 */
    tint: Color? = null,
    /** 自定义玻璃底色（如撤销条的深色毛玻璃）；null 用主题玻璃色 + [style] 的透明度。 */
    glassFill: Color? = null,
    /** API 26–30 无背景源时的自定义底色。 */
    fallbackFill: Color? = null,
    /** 自定义描边颜色（上亮下略暗）。 */
    edgeColor: Color? = null,
    /** 0.3.11：主页透明态只描边、不铺底。 */
    fillTransparent: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val glass = LocalGlass.current
    val palette = LocalLyPalette.current
    if (fillTransparent) {
        val outline = Color.White.copy(alpha = if (palette.isDark) 0.28f else 0.62f)
        Box(modifier.clip(shape).border(1.2.dp, outline, shape), content = content)
        return
    }
    if (!glass.enabled) {
        val base = tint?.copy(alpha = 0.10f)?.compositeOver(solidColor) ?: solidColor
        Box(
            modifier
                .then(if (shadow && style.elevation > 0.dp) Modifier.shadow(style.elevation, shape, ambientColor = ShadowColor, spotColor = ShadowColor) else Modifier)
                .clip(shape)
                .background(base),
            content = content,
        )
        return
    }
    val backdrop = LocalGlassBackdrop.current
    val rootSize = LocalRootSize.current
    val useBackdrop = glass.blurSupported && backdrop != null
    val origin = remember { OriginHolder() }
    val fillBase = (if (useBackdrop) glassFill else fallbackFill)
        ?: palette.glassFill.copy(alpha = if (useBackdrop) style.glassAlpha else style.fallbackAlpha)
    val fill = tint?.copy(alpha = 0.08f)?.compositeOver(fillBase)?.copy(alpha = fillBase.alpha) ?: fillBase
    val sheen = (edgeColor ?: Color.White).copy(alpha = if (edgeColor != null) 0.14f else if (palette.isDark) 0.10f else 0.40f)
    // 双线描边：外侧 1px 黑 8–12% 发丝线（叠在背景上），内侧白色高光线，总粗细约 1dp。
    // 深色主题外侧几乎看不见，内侧白线更淡，避免发亮。
    val outerEdge = Color.Black.copy(alpha = if (palette.isDark) 0.08f else 0.10f)
    val innerBrush = Brush.verticalGradient(
        if (edgeColor != null) listOf(edgeColor, edgeColor.copy(alpha = edgeColor.alpha * 0.85f))
        else if (palette.isDark) listOf(Color.White.copy(alpha = 0.28f), Color.White.copy(alpha = 0.18f))
        else listOf(Color.White.copy(alpha = 0.92f), Color.White.copy(alpha = 0.80f)),
    )
    Box(
        modifier
            .clip(shape)
            .onGloballyPositioned { origin.value = it.positionInRoot() }
            .drawBehind {
                if (useBackdrop) {
                    val o = origin.value
                    translate(-o.x, -o.y) { backdrop.draw(this, rootSize) }
                }
                drawGlassFillAndEdge(shape, fill, sheen, outerEdge, innerBrush)
            }
            // 与原先 0.5.dp padding 一致：wrap-content 的胶囊/卡片高度不变（0.5.dp×2 ≈ 4px @ xxhdpi）
            .padding(0.5.dp),
        content = content,
    )
}

private fun DrawScope.drawGlassFillAndEdge(
    shape: Shape,
    fill: Color,
    sheen: Color,
    outer: Color,
    inner: Brush,
) {
    val outline = shape.createOutline(size, layoutDirection, this)
    val hairline = 1f
    val innerWidth = (1.dp.toPx() - hairline).coerceAtLeast(1f)
    val fillOutline = insetOutline(outline, hairline) ?: outline
    drawOutline(fillOutline, fill)
    drawOutline(fillOutline, Brush.verticalGradient(0f to sheen, 1f to Color.Transparent, endY = 22.dp.toPx()))
    // 中心对齐、外侧一半被形状 clip 掉：可见宽度 = hairline，外沿贴着形状边界、叠在背景上
    drawOutline(outline, outer, style = Stroke(width = hairline * 2f))
    // 高光线紧贴发丝线内侧：把描边中线再内缩 innerWidth/2，整根线都落在发丝线以内
    val innerOutline = insetOutline(outline, hairline + innerWidth / 2f)
    if (innerOutline != null) {
        drawOutline(innerOutline, inner, style = Stroke(width = innerWidth))
    }
}

/** 把矩形/圆角轮廓向内缩 [inset] 像素；缩完半径至少为 0。不规则轮廓返回 null。 */
private fun insetOutline(outline: Outline, inset: Float): Outline? {
    if (inset <= 0f) return outline
    return when (outline) {
        is Outline.Rectangle -> {
            val r = outline.rect.deflate(inset)
            if (r.width <= 0f || r.height <= 0f) null else Outline.Rectangle(r)
        }
        is Outline.Rounded -> {
            val rr = outline.roundRect
            val rect = Rect(rr.left + inset, rr.top + inset, rr.right - inset, rr.bottom - inset)
            if (rect.width <= 0f || rect.height <= 0f) return null
            fun cr(c: CornerRadius) = CornerRadius((c.x - inset).coerceAtLeast(0f), (c.y - inset).coerceAtLeast(0f))
            Outline.Rounded(RoundRect(rect, cr(rr.topLeftCornerRadius), cr(rr.topRightCornerRadius), cr(rr.bottomRightCornerRadius), cr(rr.bottomLeftCornerRadius)))
        }
        is Outline.Generic -> null
    }
}

private val ShadowColor = Color(0x33202838)

/** 用 snapshot state 存放位置，只触发重绘、不触发重组。 */
private class OriginHolder {
    var value by mutableStateOf(Offset.Zero)
}

@Composable
fun ProvideGlass(
    enabled: Boolean,
    backdrop: GlassBackdrop?,
    rootSize: Size,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(
        LocalGlass provides GlassConfig(enabled),
        LocalGlassBackdrop provides backdrop,
        LocalRootSize provides rootSize,
        content = content,
    )
}

@Composable
fun ProvideBackdrop(backdrop: GlassBackdrop?, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalGlassBackdrop provides backdrop, content = content)
}
