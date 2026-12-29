package com.seleneling.browser.ui.chrome

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.height
import com.seleneling.browser.ui.glass.LocalGlass
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.material3.IconButton
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.clip
import androidx.compose.animation.core.keyframes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seleneling.browser.settings.IslandHeights
import com.seleneling.browser.settings.IslandPosition
import com.seleneling.browser.settings.IslandStyle
import com.seleneling.browser.settings.IslandTuning
import com.seleneling.browser.settings.CapsuleAction
import com.seleneling.browser.settings.CapsuleActionResult
import com.seleneling.browser.settings.CapsuleGestureMap
import com.seleneling.browser.ui.glass.GlassStyle
import com.seleneling.browser.ui.glass.GlassSurface
import com.seleneling.browser.ui.icons.LyIcon
import com.seleneling.browser.ui.icons.LyIcons
import kotlin.math.roundToInt

class IslandActions(
    val onExpand: () -> Unit,
    val onBack: () -> Unit,
    val onForward: () -> Unit,
    /** 下拉刷新（0.3.1 恢复：胶囊上或胶囊下方把手区下拉 ≥16dp）。 */
    val onRefresh: () -> Unit = {},
    val canPullRefresh: () -> Boolean = { true },
    /** 0.3.5：自定义手势映射；默认与 onBack / onForward / onRefresh 一致。 */
    val mapping: CapsuleGestureMap = CapsuleGestureMap.DEFAULT,
    val onPerform: (CapsuleAction) -> CapsuleActionResult = { CapsuleActionResult.OK },
    /** 动作完成后在胶囊里闪现的短句（0.8 秒）。 */
    val flash: String? = null,
)

/**
 * 0.3.20：胶囊手势执行门——下拉刷新要求页面在顶部，其余手势（后退 / 前进等）不受影响。
 * 纯函数，便于单测：页面不在顶部时下拉不刷新、在顶部时刷新。
 */
internal fun shouldPerformCapsuleAction(action: CapsuleAction, canPullRefresh: () -> Boolean): Boolean =
    action != CapsuleAction.REFRESH || canPullRefresh()

/**
 * 0.3.21：胶囊松手时的手势判定（onDragEnd 的调用点硬门）。
 * 净位移以上滑为主（dy < 0 且竖直分量不小于水平分量）时直接返回 null，不执行任何动作——
 * 快速上滑绝不走刷新。注意不是「dy < 0 就全拦」：横滑后退 / 前进时手指常带一点上漂，
 * 那种以水平为主的位移仍按原判定走，否则左右滑会被误杀。
 */
internal fun capsuleDragEndKind(total: Pair<Float, Float>, thresholdPx: Float, pullOk: Boolean, dp: Float): com.seleneling.browser.settings.CapsuleGesture? {
    if (total.second < 0f && -total.second >= kotlin.math.abs(total.first)) return null
    return IslandGestures.kind(total.first, total.second, thresholdPx, pullOk, dp)
}

/**
 * 灵动工具栏配色（收起胶囊和展开条共用）。零的定稿：跟随主题——浅色主题是浅色胶囊、深色主题是深色胶囊、
 * 玻璃开启时是玻璃；可在设置「灵动工具栏样式」里单独固定为浅色 / 深色。浅色主题下默认绝不出现深色胶囊。
 */
data class IslandPalette(
    val solid: Color,
    /** 玻璃时的底色；null = 主题玻璃色。 */
    val glassFill: Color?,
    val fallbackFill: Color?,
    val ink: Color,
    val muted: Color,
    val disabled: Color,
    val inset: Color,
    /** 外侧 1px 细线（浅色 = 黑 10%）。 */
    val ring: Color,
    /** 内侧 1px 高光线。 */
    val highlight: Color = Color(0x00FFFFFF),
    /** 玻璃开启时也画的 1dp 描边（浅色胶囊 #E2E8F2）；null = 玻璃默认描边。 */
    val glassEdge: Color? = null,
    /** 浅色胶囊（白底），用于把手 / 阴影等细节。 */
    val isLight: Boolean = false,
) {
    /** 胶囊下方小把手的颜色：主题蓝半透明（设计稿 28）。 */
    val handle: Color get() = if (isLight) Color(0xB30A84FF) else Color(0x995AA8FF)
}

/** 深色胶囊（零 / 设计复核：#1E2430）。 */
private val IslandDark = Color(0xFF1E2430)
/** 浅色胶囊（设计稿 28，0.3.0）：白色 94% 不透明，不再是灰白。 */
internal val IslandLightFill = Color(0xFFFFFFFF) // 0.3.3：条带透明后胶囊直接压在网页上 → 纯白不透明
/** 浅色胶囊 1dp 描边。 */
internal val IslandLightStroke = Color(0xFFE2E8F2)
/** 浅色主题灵动工具栏背后的顶部条带（安卓设计 0.3.0 复核）：与网页一样亮，不再淡染成蓝灰。玻璃开启时同样适用。 */
val IslandBandLight = Color(0xFFF6F8FC)
/** 浅色主题 + 液态玻璃的胶囊：白色约 70% 不透明（Issue #8：让模糊背景透出来，之前 90% 看不出玻璃）。 */
internal val IslandLightGlassFill = Color(0xB3FFFFFF)
/** 浅色胶囊文字。 */
internal val IslandLightInk = Color(0xFF1C1E24)

@Composable
fun rememberIslandPalette(style: IslandStyle): IslandPalette {
    val glass = LocalGlass.current.enabled
    val dark = when (style) {
        IslandStyle.FOLLOW_THEME -> com.seleneling.browser.ui.theme.LocalLyPalette.current.isDark
        IslandStyle.LIGHT -> false
        IslandStyle.DARK -> true
    }
    val darkPalette = IslandPalette(
        solid = IslandDark, glassFill = Color(0xB31E2430), fallbackFill = Color(0xF21E2430),
        ink = Color(0xFFF4F5F7), muted = Color(0xFFAEB4BE), disabled = Color(0x66F4F5F7),
        inset = Color(0x24FFFFFF), ring = Color(0x33FFFFFF), highlight = Color(0x14FFFFFF),
    )
    // 设计稿 28：白色 94% 不透明 + 1dp 描边 #E2E8F2 + 柔和阴影，文字 #1C1E24；开不开玻璃都一样是白色，绝不发灰。
    val lightPalette = IslandPalette(
        solid = IslandLightFill, glassFill = IslandLightFill, fallbackFill = IslandLightFill,
        ink = IslandLightInk, muted = Color(0xFF6B7280), disabled = Color(0x661C1E24),
        inset = Color(0x0F000000), ring = IslandLightStroke, highlight = Color(0x00FFFFFF),
        glassEdge = IslandLightStroke, isLight = true,
    )
    return when {
        // 0.3.0（零 11-26）：浅色主题即使开着液态玻璃也必须是浅色（白），不再是深灰。
        // Issue #8：玻璃开启时浅色 = 白色约 70% 不透明（0xB3），无模糊背景源时仍用不透明白
        style == IslandStyle.FOLLOW_THEME && glass && !dark -> lightPalette.copy(glassFill = IslandLightGlassFill, fallbackFill = IslandLightFill)
        // 玻璃（深色主题）：深灰半透磨砂 + 白字白图标（稿 22 / 23 的 -glass）
        // 玻璃（深色主题）：#24283A 约 94% 不透明 + 浅色字（安卓设计补充 11-26）
        style == IslandStyle.FOLLOW_THEME && glass -> IslandPalette(
            solid = Color(0xFF24283A), glassFill = Color(0xCC24283A), fallbackFill = Color(0xF024283A),
            ink = Color(0xFFF4F5F7), muted = Color(0xFFAEB4BE), disabled = Color(0x66F4F5F7),
            inset = Color(0x24FFFFFF), ring = Color(0x33FFFFFF), highlight = Color(0x14FFFFFF),
        )
        dark -> darkPalette
        else -> lightPalette
    }
}

/**
 * 0.3.3：顶部条带透明（网页铺到状态栏下），胶囊本身不透明 / 玻璃、用主题文字颜色（0.3.2 的透明胶囊 + 亮度自适应文字已删除）。
 * 下面的亮度判断只用于系统状态栏图标颜色（条带透明，状态栏图标仍需跟随网页亮度）：
 *  - 亮度 > 0.5：深色状态栏图标；否则浅色图标；
 * 首次按 0.5 判断，之后加 ±0.04 滞回，亮度在 0.5 附近抖动时不来回闪。
 */
object IslandTransparent {
    /** 0.3.3（零真机反馈）：只有胶囊背后的顶部条带透明；胶囊本身恢复主题底色（见 [rememberIslandPalette]）。 */
    val BandFill = Color.Transparent
    /**
     * 0.3.5（设计稿 39）：静止时网页从胶囊下方开始（不压内容），不是一开始就铺到状态栏下。
     * 条带本身 0 模糊；空隙只用 html/body 的 CSS 纯色。滚动前 48dp 内网页顶边收到屏幕顶，之后内容从透明条带下经过。
     */
    const val EDGE_TO_EDGE = false
    /** 滚动前 48dp 内网页顶边收到屏幕顶（设计稿 39）。 */
    const val SCROLL_COLLAPSE_DP = 48f
    /** 取不到 CSS 背景时的浅色 / 深色网页兜底。 */
    val FallbackPageLight = Color(0xFFFFFFFF)
    val FallbackPageDark = Color(0xFF16181E)

    /** 条带区域显示的颜色（非灵动模式仍可能用到）。不要把顶边像素平均传入这里。 */
    fun bandColor(sampledTop: Color?, themeColor: Color?, base: Color): Color = sampledTop ?: themeColor ?: base
    /** 0.3.5：静止条带只用 CSS 纯色（不是像素平均），缺省按网页明暗用白 / #16181E。 */
    fun restBandColor(css: Color?, darkPage: Boolean): Color = css ?: if (darkPage) FallbackPageDark else FallbackPageLight
    fun scrollCollapse(scrollYPx: Float, density: Float): Float =
        if (density <= 0f) 0f else (scrollYPx / (SCROLL_COLLAPSE_DP * density)).coerceIn(0f, 1f)
    fun islandPageTop(reserve: androidx.compose.ui.unit.Dp, collapse: Float): androidx.compose.ui.unit.Dp =
        reserve * (1f - collapse.coerceIn(0f, 1f))

    /**
     * 8d7022e 曾用的连续位移：整屏 WebView 下移 max(0, band − scrollY)。
     * 静止时会把视口底部的 position:fixed 底栏推出可见区域，0.3.6 不再用于生产布局。
     */
    fun pageTranslationY(bandPx: Float, scrollYPx: Float): Float =
        (bandPx - scrollYPx.coerceAtLeast(0f)).coerceAtLeast(0f)

    /** 条带展开 / 收起。只由阈值和滚动方向翻转，不用每帧 scrollY 去改布局。 */
    enum class PageChrome { EXPANDED, COLLAPSED }

    /**
     * 0.3.6：条带收起的滞回状态机。
     * 收起：仅当页面向下滚动范围在收起后仍大于 [COLLAPSE_THRESHOLD_DP]（相对展开态范围：
     * (当前 range + 尚未增高的部分) − band > 48dp，尚未增高部分 = band × 展开进度；已收起时进度为 0，不再减 band），
     * 在加载/改尺寸时判定），且用户向上滚（内容上移）并使 scrollY > 48dp。不可滚或滚动范围不够的页面永不收起。
     * 展开：仅当用户拖动或甩动让 scrollY 回到 0（滚回顶部的过程中到达），不要在已位于顶部再下拉（那是下拉刷新），
     * 也不得把重排 / 钳位 / 动画引起的 scrollY=0 当成展开。
     * 动画中忽略 scrollY，结束后按状态落定布局。展开时 WebView 高度 = 屏幕 − band，收起时铺满（底边仍让出导航栏）。
     */
    data class PageSnap(
        val chrome: PageChrome = PageChrome.EXPANDED,
        val animating: Boolean = false,
        val suppressScrollTriggers: Boolean = false,
        val lastScrollY: Float = 0f,
    ) {
        companion object {
            const val ANIM_MS = 200
            const val COLLAPSE_THRESHOLD_DP = 48f

            /**
             * 相对展开态判断是否允许收起。[growthPx] 必须是「相对当前视口还要再增高」的量：
             * [remainingGrowthPx] = band × 展开进度（已收起为 0，不能再减一次 band）。
             * (当前 scrollRange − 剩余增高) > 48dp 才允许收起，否则钳位到 0 会马上再展开。
             */
            fun canCollapse(scrollRangePx: Float, growthPx: Float, density: Float): Boolean {
                if (density <= 0f) return false
                return (scrollRangePx - growthPx) > COLLAPSE_THRESHOLD_DP * density
            }

            /** 相对当前布局还要再增高的量。已收起时为 0，避免把已减少的 range 再减一次 band。 */
            fun remainingGrowthPx(bandPx: Float, expandProgress: Float): Float =
                bandPx * expandProgress.coerceIn(0f, 1f)

            /** WebView 可滚动范围（max scrollY），加载或改尺寸时读取。 */
            fun scrollRangePx(range: Int, extent: Int): Float =
                (range - extent).toFloat().coerceAtLeast(0f)
        }

        fun onScroll(
            scrollYPx: Float,
            density: Float,
            canCollapse: Boolean,
            userDriven: Boolean,
            fromRelayout: Boolean = false,
            updateScrollBaseline: Boolean = true,
            previousScrollYPx: Float = lastScrollY,
        ): PageSnap {
            if (animating || suppressScrollTriggers || fromRelayout) {
                val clear = !animating && (suppressScrollTriggers || fromRelayout)
                return copy(
                    lastScrollY = if (updateScrollBaseline) scrollYPx else lastScrollY,
                    suppressScrollTriggers = if (clear) false else suppressScrollTriggers,
                )
            }
            val thresholdPx = COLLAPSE_THRESHOLD_DP * density.coerceAtLeast(0f)
            val next = when (chrome) {
                PageChrome.EXPANDED -> {
                    val scrollingUp = scrollYPx > previousScrollYPx
                    if (userDriven && canCollapse && scrollingUp && scrollYPx > thresholdPx) PageChrome.COLLAPSED
                    else PageChrome.EXPANDED
                }
                PageChrome.COLLAPSED -> {
                    // 用户滚回顶部过程中到达 0；已在顶部的下拉（PTR）或钳位到 0 都不展开。
                    val reachedTop = scrollYPx <= 0f && previousScrollYPx > 0f
                    if (userDriven && reachedTop) PageChrome.EXPANDED else PageChrome.COLLAPSED
                }
            }
            return when {
                next != chrome -> copy(chrome = next, animating = true, suppressScrollTriggers = true, lastScrollY = scrollYPx)
                updateScrollBaseline && scrollYPx != lastScrollY -> copy(lastScrollY = scrollYPx)
                else -> this
            }
        }

        /** 布局尺寸变化后同步 scrollY 基线，不翻转状态。动画结束后借此消化一次重排 / 钳位。 */
        fun acknowledgeRelayout(scrollYPx: Float): PageSnap = copy(
            lastScrollY = scrollYPx,
            suppressScrollTriggers = if (animating) suppressScrollTriggers else false,
        )

        fun onAnimationFinished(): PageSnap = copy(animating = false, suppressScrollTriggers = true)

        /** 加载或改尺寸后发现滚动范围不够：已收起的页面回到展开，避免短页卡在收起态。 */
        fun onRangeChanged(canCollapse: Boolean): PageSnap {
            if (canCollapse || chrome == PageChrome.EXPANDED) return this
            return copy(chrome = PageChrome.EXPANDED, animating = true, suppressScrollTriggers = true)
        }
    }

    /** 布局顶边（px）= band × 展开进度（1 = 展开，0 = 收起）。 */
    fun pageLayoutTop(bandPx: Float, expandProgress: Float): Float =
        bandPx * expandProgress.coerceIn(0f, 1f)

    /** WebView 布局高度（px）= 屏幕 − 顶边 − 底边（导航栏 / IME）。 */
    fun pageLayoutHeight(screenPx: Float, bandPx: Float, bottomPx: Float, expandProgress: Float): Float =
        (screenPx - pageLayoutTop(bandPx, expandProgress) - bottomPx).coerceAtLeast(0f)
    const val THRESHOLD = 0.5f
    const val HYSTERESIS = 0.04f

    /** 系统状态栏是否用深色图标。[previous] = 上一次的结果（null = 第一次，不加滞回）。 */
    fun darkInk(luminance: Float, previous: Boolean? = null): Boolean = when (previous) {
        null -> luminance > THRESHOLD
        true -> luminance > THRESHOLD - HYSTERESIS
        false -> luminance > THRESHOLD + HYSTERESIS
    }

    /** 没有采样结果时的兜底亮度：网页 theme-color，否则按主题猜网页底色（浅色主题 = 白页，深色 = 深页）。 */
    fun fallbackLuminance(themeColor: Color?, darkTheme: Boolean): Float =
        themeColor?.let { relativeLuminance(it) } ?: if (darkTheme) 0.1f else 1f

    /** 感知亮度（0..1，Rec.709 系数，sRGB 直接加权，与设计稿脚本的灰度平均一致）。 */
    fun relativeLuminance(c: Color): Float = (0.2126f * c.red + 0.7152f * c.green + 0.0722f * c.blue).coerceIn(0f, 1f)

    /** 位图区域平均亮度（采样器缩小后的小图，逐像素算）。 */
    fun averageLuminance(pixels: IntArray): Float {
        if (pixels.isEmpty()) return 1f
        var sum = 0.0
        for (p in pixels) {
            val r = (p shr 16 and 0xFF) / 255.0
            val g = (p shr 8 and 0xFF) / 255.0
            val b = (p and 0xFF) / 255.0
            sum += 0.2126 * r + 0.7152 * g + 0.0722 * b
        }
        return (sum / pixels.size).toFloat()
    }
}

@Composable
private fun IslandSurface(
    palette: IslandPalette,
    modifier: Modifier,
    shape: androidx.compose.ui.graphics.Shape,
    translateProgress: Float? = null,
    translateColor: Color? = null,
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit,
) {
    val glass = LocalGlass.current.enabled
    val hasTranslate = translateProgress != null && translateColor != null
    val doneRing = if (hasTranslate && (translateProgress ?: 0f) >= 0.999f) {
        translateColor.copy(alpha = if (palette.isLight) 0.58f else 0.68f)
    } else null
    // 双描边：外侧 1px 深色细线 + 内侧 1px 白色高光（与玻璃描边同一风格）；玻璃时 GlassSurface 自己画边
    val edges = if (doneRing != null) Modifier.drawWithContent {
        drawContent()
        drawOutline(shape.createOutline(size, layoutDirection, this), doneRing, style = Stroke(1.25f * density))
    } else if (glass && palette.glassEdge != null) Modifier.drawWithContent {
        drawContent()
        drawOutline(shape.createOutline(size, layoutDirection, this), palette.glassEdge, style = Stroke(1f * density))
    } else if (glass) Modifier else Modifier.drawWithContent {
        drawContent()
        val px = if (palette.isLight) 1f * density else 1f
        drawOutline(shape.createOutline(size, layoutDirection, this), palette.ring, style = Stroke(px))
        translate(px, px) {
            val inner = androidx.compose.ui.geometry.Size(size.width - 2 * px, size.height - 2 * px)
            drawOutline(shape.createOutline(inner, layoutDirection, this), palette.highlight, style = Stroke(px))
        }
    }
    // 浅色胶囊：柔和阴影（玻璃开启时 GlassSurface 不画阴影，这里补一层淡阴影）
    val soft = if (palette.isLight && glass) Modifier.shadow(6.dp, shape, ambientColor = Color(0x1F0B1B33), spotColor = Color(0x290B1B33)) else Modifier
    val animatedFrac by animateFloatAsState(
        targetValue = (translateProgress ?: 0f).coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 220),
        label = "islandTranslateProgress",
    )
    GlassSurface(
        modifier.then(soft).then(edges),
        shape, GlassStyle.Bar,
        solidColor = palette.solid, glassFill = palette.glassFill, fallbackFill = palette.fallbackFill,
    ) {
        if (hasTranslate) {
            val fillAlpha = if (palette.isLight) 0.16f else 0.28f
            Box(
                Modifier
                    .matchParentSize()
                    .clip(shape),
                contentAlignment = Alignment.CenterStart,
            ) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(animatedFrac)
                        .background(translateColor.copy(alpha = fillAlpha)),
                )
            }
        }
        content()
    }
}

/**
 * 「灵动工具栏」收起态（0.2.9，零的定稿）：顶部条带里的悬浮胶囊，配色跟随主题（[IslandStyle]）。
 *  - 一整条胶囊：有挖孔时（不论在哪）按挖孔中心定位、中间空白落在摄像头上；左半 = 锁 + 根域名，右半 = 路径，
 *    空间够时两半等宽，靠边时两半按可用空间算（规则见 [IslandLayout] / [IslandText]）。无挖孔：屏幕居中，空白 = 0，无分隔线。
 *  - 点胶囊：展开完整工具栏。加载中锁图标换成进度环。
 *  - 在胶囊上：右滑后退、左滑前进、下拉刷新（网页在顶部时）。网页内容上的滑动不受影响。
 *
 * 位置用窗口坐标绘制，必须放在铺满窗口、左上角对齐窗口的容器里（WebChromeScaffold 就是）。
 *
 * @param url 当前网址；空 = 空白页（显示「搜索或输入网址」）
 * @param cutouts 顶部挖孔/刘海的外接矩形（窗口像素），见 [rememberTopCutouts]
 * @param topInset 系统顶部 inset（像素）
 * @param progress 0..1 加载进度；null = 没在加载
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun DynamicToolbarPill(
    url: String,
    security: Security,
    progress: Float?,
    cutouts: List<IslandRect>,
    topInset: Float,
    position: IslandPosition,
    actions: IslandActions,
    modifier: Modifier = Modifier,
    style: IslandStyle = IslandStyle.FOLLOW_THEME,
    hostStrategy: IslandText.HostStrategy = IslandText.HOST_STRATEGY,
    tuning: IslandTuning = IslandTuning.AUTO,
    /** false = 只显示（位置微调页里由外层接管拖动）：不响应点按和导航手势。 */
    interactive: Boolean = true,
    /** 每次布局后回调胶囊矩形（像素，相对本组件左上角），微调页用来判断拖动是否从药丸上开始。 */
    onPillRect: ((IslandRect) -> Unit)? = null,
    /** 设计稿 28：胶囊下方显示 40×4dp 小把手，提示从那里下拉展开（只画不拦触摸，触摸由网页层的把手区判断）。 */
    showHandle: Boolean = interactive,
    /** 下拉刷新后显示的转圈（取代小把手的位置），直到页面加载完。 */
    refreshing: Boolean = false,
    /** 0.3.14（设计稿 70）：翻译进度（0..1，译完常显 1f，取消/未译为 null）。 */
    translateProgress: Float? = null,
    /** 0.3.14：当前标识颜色，胶囊内取浅色作为翻译进度填充色。 */
    translateColor: Color? = null,
) {
    val density = LocalDensity.current
    val dp = density.density
    val palette = rememberIslandPalette(style)
    val parts = remember(url) { IslandText.parts(url).let { if (it.host.isEmpty()) IslandText.Parts("搜索或输入网址", "") else it } }
    val measurer = rememberTextMeasurer()
    val current by rememberUpdatedState(actions)
    val scope = rememberCoroutineScope()
    val shake = remember { Animatable(0f) }
    fun perform(action: CapsuleAction) {
        if (action == CapsuleAction.NONE) return
        val result = current.onPerform(action)
        if (result == CapsuleActionResult.UNAVAILABLE) {
            scope.launch {
                shake.snapTo(0f)
                shake.animateTo(0f, keyframes {
                    durationMillis = 200
                    8f at 40
                    -8f at 80
                    6f at 120
                    -4f at 160
                    0f at 200
                })
            }
        }
    }
    var drag by remember { mutableStateOf(0f to 0f) }
    var pullOk by remember { mutableStateOf(true) }
    val thresholdPx = IslandGestures.THRESHOLD_DP * dp
    // 系统「从顶边下滑呼出状态栏」的区域：max(24dp, 状态栏原高度)（设计稿 28 红色区）。应用无法屏蔽这个系统手势，
    // 所以从这一条里开始的下拉一律交给系统，胶囊不响应（避免一拉两个动作）。
    val systemZonePx = IslandGestures.systemZoneBottom(WindowInsets.statusBarsIgnoringVisibility.getTop(density).toFloat(), dp)
    val hitTopRef = remember { floatArrayOf(0f) }

    val gestures = Modifier.pointerInput(Unit) {
        var total = 0f to 0f
        detectDragGestures(
            onDragStart = { at ->
                total = 0f to 0f
                pullOk = IslandGestures.pullAllowedFrom(hitTopRef[0] + at.y, systemZonePx)
            },
            onDragEnd = {
                // 0.3.21：上滑硬门（见 capsuleDragEndKind）——净位移向上时不执行任何动作。
                val kind = capsuleDragEndKind(total, thresholdPx, pullOk, dp)
                if (kind != null) {
                    val action = current.mapping.action(kind)
                    // 0.3.20：胶囊下拉刷新也要页面在顶部（与把手区同门）；页面不在顶部时
                    // 不执行刷新——滑动中手指落在胶囊上往下划不再误刷新。横滑后退 / 前进不受影响。
                    if (shouldPerformCapsuleAction(action, current.canPullRefresh)) perform(action)
                }
                drag = 0f to 0f
            },
            onDragCancel = { drag = 0f to 0f },
        ) { change, d ->
            change.consume()
            total = (total.first + d.x) to (total.second + d.y)
            drag = total
        }
    }

    BoxWithConstraints(modifier.fillMaxWidth()) {
        val screenW = constraints.maxWidth.toFloat()
        // 设计稿 29：字号随高度，≤31dp 用 12sp，≥32dp 用 13sp
        val effH = IslandHeights.effective(tuning.height, IslandLayout.topCamera(screenW, cutouts, dp)?.let { it.height / dp })
        val textStyle = TextStyle(fontSize = IslandHeights.fontSp(effH).sp, fontWeight = FontWeight.SemiBold)
        val measure: (String) -> Float = { t -> measurer.measure(t, textStyle, maxLines = 1, softWrap = false).size.width.toFloat() }
        val g = remember(screenW, topInset, cutouts, position, parts, textStyle, hostStrategy, tuning) {
            IslandLayout.compute(screenW, topInset, cutouts, position, parts, measure, dp, hostStrategy, tuning)
        }
        val (fx, fy) = IslandGestures.feedback(drag.first, drag.second, 8f * dp)
        val hint = IslandGestures.kind(drag.first, drag.second, thresholdPx, pullOk, dp)?.let { g ->
            val action = current.mapping.action(g)
            // 0.3.20：页面不在顶部时不显示刷新提示（下拉不会刷新）。
            if (action == CapsuleAction.REFRESH && !current.canPullRefresh()) null
            else com.seleneling.browser.ui.settings.iconFor(action)
        }
        val pillShape = RoundedCornerShape(50)
        fun Modifier.at(r: IslandRect) = this
            .offset { IntOffset((r.left + fx + shake.value).roundToInt(), (r.top + fy).roundToInt()) }
            .size(with(density) { r.width.toDp() }, with(density) { r.height.toDp() })
        if (onPillRect != null) androidx.compose.runtime.SideEffect { onPillRect(g.main) }
        val hit = IslandGestures.hitRect(g.main, dp)
        hitTopRef[0] = hit.top
        // 让本容器高度包住触控区和把手（偏移不影响布局，越出父容器的部分收不到触摸）
        val bar = IslandGestures.handleBar(g.main, dp)
        Spacer(Modifier.width(1.dp).height(with(density) { maxOf(hit.bottom, if (showHandle) bar.bottom else 0f, if (refreshing) g.main.bottom + 34f * dp else 0f).toDp() }))
        val tap = Modifier

        @Composable
        fun LeadIcon() {
            if (progress != null && hint == null) {
                IslandProgress(progress)
            } else {
                val icon = hint ?: when (security) {
                    Security.SECURE -> LyIcons.Lock
                    Security.INSECURE -> LyIcons.Warning
                    Security.NONE -> LyIcons.Search
                }
                LyIcon(icon, null, if (hint != null) com.seleneling.browser.ui.theme.LyAccent else palette.ink, size = 14.dp)
            }
            Spacer(Modifier.width(6.dp))
        }

        val description = "灵动工具栏：${parts.host}${parts.rest}。点按展开，右滑后退，左滑前进，下拉刷新"
        // 一整条连续胶囊：左半 + 空白（摄像头）+ 右半，没有分隔线；各半文字居中
        // 0.3.3：胶囊恢复主题底色 + 描边（浅色白底、深色 #1E2430、玻璃磨砂），只有背后的条带透明
        IslandSurface(palette, Modifier.at(g.main).then(tap).semantics { contentDescription = description }, pillShape, translateProgress = translateProgress, translateColor = translateColor) {
            if (!actions.flash.isNullOrBlank()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(actions.flash, style = textStyle, color = palette.ink, maxLines = 1, softWrap = false)
                }
            } else Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.width(with(density) { g.leftWidth.toDp() }).fillMaxHeight(),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
                ) {
                    if (g.lockOnLeft) LeadIcon()
                    if (g.leftLabel.isNotEmpty()) Text(g.leftLabel, style = textStyle, color = palette.ink, maxLines = 1, softWrap = false)
                }
                Spacer(Modifier.width(with(density) { g.gap.toDp() }))
                Row(
                    Modifier.width(with(density) { g.rightWidth.toDp() }).fillMaxHeight(),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
                ) {
                    if (!g.lockOnLeft) LeadIcon()
                    if (g.rightLabel.isNotEmpty()) RightText(g.rightLabel, textStyle, palette)
                }
            }
        }
        // 胶囊下方 40×4dp 小把手 = 下拉刷新提示（只画，不拦触摸；把手区的下拉由网页层 HandleZoneFrame 判断）
        if (refreshing) {
            // 下拉刷新转圈：胶囊正下方居中，白色（深色主题深色）小圆底 + 主题蓝进度环
            val d = 28f * dp
            val cx = g.main.centerX - d / 2f + fx
            val cy = g.main.bottom + 6f * dp + fy
            Box(
                Modifier
                    .offset { IntOffset(cx.roundToInt(), cy.roundToInt()) }
                    .size(28.dp)
                    .shadow(3.dp, androidx.compose.foundation.shape.CircleShape)
                    .background(if (palette.isLight) Color.White else Color(0xFF2A2F3C), androidx.compose.foundation.shape.CircleShape)
                    .semantics { contentDescription = "正在刷新" },
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(Modifier.size(18.dp), color = Color(0xFF0A84FF), strokeWidth = 2.dp)
            }
        } else if (showHandle) {
            Box(
                Modifier
                    .offset { IntOffset((bar.left + fx).roundToInt(), (bar.top + fy).roundToInt()) }
                    .size(with(density) { bar.width.toDp() }, with(density) { bar.height.toDp() })
                    .background(palette.handle, RoundedCornerShape(50)),
            )
        }
        // 透明触控层：与胶囊同高、左右略宽（不向下延伸，不挡网页点按），点按展开 + 左右滑 / 下拉手势都在这里
        if (interactive) {
            Box(
                Modifier
                    .offset { IntOffset(hit.left.roundToInt(), hit.top.roundToInt()) }
                    .size(with(density) { hit.width.toDp() }, with(density) { hit.height.toDp() })
                    .then(gestures)
                    .pointerInput(current.mapping.waitForDoubleTap, current.mapping.doubleTap) {
                        if (!current.mapping.waitForDoubleTap) {
                            detectTapGestures(onTap = { current.onExpand() })
                        } else {
                            detectTapGestures(
                                onDoubleTap = { perform(current.mapping.doubleTap) },
                                onTap = { current.onExpand() },
                            )
                        }
                    },
            )
        }
    }
}

@Composable
private fun RightText(text: String, style: TextStyle, palette: IslandPalette) {
    // 设计稿 26：右段与左段同字重同墨色（路径不再弱化成灰字）
    Text(text, style = style, color = palette.ink, maxLines = 1, softWrap = false)
}

@Composable
private fun IslandProgress(progress: Float) {
    CircularProgressIndicator(
        progress = { progress.coerceIn(0f, 1f) }, modifier = Modifier.size(13.dp),
        color = com.seleneling.browser.ui.theme.LyAccent, strokeWidth = 1.75.dp,
        trackColor = com.seleneling.browser.ui.theme.LyAccent.copy(alpha = 0.18f),
    )
}

/**
 * 「灵动工具栏」展开态（设计稿 23，按 Sunny 审核调整）：从顶部条带长出来的整条（配色同收起胶囊，[IslandStyle]），
 * 顶部中间是摄像头的位置（只留空，不挖洞），控件在下面一行：
 * 后退 · 前进 · 主页 · 地址（锁 + 域名）· 标签数 · 菜单 · 刷新（定稿 23）。不放落月图标（图标在主页，点它进快捷中心）。
 * 临时浮在网页上（不推开网页）；点网页任意处收回（WebChromeScaffold 的透明点击层）。
 *
 * @param cameraBand 顶部条带高度（= 网页顶部留白），这段只留给摄像头
 */
@Composable
fun DynamicToolbarExpanded(
    state: CapsuleState,
    actions: CapsuleActions,
    cameraBand: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
    style: IslandStyle = IslandStyle.FOLLOW_THEME,
    /** 主页时最右侧换成扫码；不可点的后退 / 前进在任意页面都用浅蓝。 */
    isHome: Boolean = false,
    onScan: (() -> Unit)? = null,
    chipLayout: com.seleneling.browser.search.QuickSwitch.Layout? = null,
    onEngineTap: (com.seleneling.browser.settings.SearchEngine) -> Unit = {},
    onEngineLongPress: (com.seleneling.browser.settings.SearchEngine) -> Unit = {},
    /** 窗口坐标下的挖孔中心 x / 宽（px）；null = 按正中分。若同时传入 [bandGeometry] 则优先用它（与设置预览同一套）。 */
    cutoutCenterWindowPx: Float? = null,
    cutoutWidthPx: Float = 0f,
    bandGeometry: com.seleneling.browser.search.QuickSwitch.BandGeometry? = null,
    /** 0.3.14（设计稿 70）：翻译进度（0..1，译完常显 1f，取消/未译为 null）。 */
    translateProgress: Float? = null,
    /** 0.3.14：当前标识颜色，展开条内取浅色作为翻译进度填充色。 */
    translateColor: Color? = null,
    /** 0.3.20：展开条上的任何触摸（包括点空白处）都回调一次，用于自动收回计时重置。 */
    onInteract: () -> Unit = {},
) {
    val palette = rememberIslandPalette(style)
    var bandLeftInWindow by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(0f) }
    var bandWidthPx by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(0f) }
    // 0.3.20：只观察触摸、不消费事件——按钮的点按照常响应，空白处点按也能重置计时。
    val currentOnInteract by rememberUpdatedState(onInteract)
    val interactModifier = Modifier.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent()
                if (event.type == PointerEventType.Press) currentOnInteract()
            }
        }
    }
    IslandSurface(palette, modifier.fillMaxWidth().padding(horizontal = 8.dp).then(interactModifier), RoundedCornerShape(28.dp), translateProgress = translateProgress, translateColor = translateColor) {
        androidx.compose.foundation.layout.Column {
            val bandH = (cameraBand - 4.dp).coerceAtLeast(20.dp)
            Box(
                Modifier.fillMaxWidth().height(bandH)
                    .onGloballyPositioned {
                        bandLeftInWindow = it.positionInWindow().x
                        bandWidthPx = it.size.width.toFloat()
                    },
                contentAlignment = Alignment.Center,
            ) {
                val geo = bandGeometry
                val width = geo?.widthPx ?: bandWidthPx
                if (chipLayout != null && width > 0f) {
                    val centerInBand = geo?.centerPx ?: cutoutCenterWindowPx?.let { it - bandLeftInWindow }
                    com.seleneling.browser.ui.search.EngineChipBand(
                        layout = chipLayout,
                        bandWidthPx = width,
                        cutoutCenterInBandPx = centerInBand,
                        cutoutWidthPx = geo?.cutoutWidthPx ?: cutoutWidthPx,
                        onTap = onEngineTap,
                        onLongPress = onEngineLongPress,
                    )
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 6.dp).height(44.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val disabledTint = com.seleneling.browser.ui.search.engineDisabledArrowColor()
                IslandButton(palette, LyIcons.Back, "后退", state.canBack, actions.onBack, disabledTint)
                IslandButton(palette, LyIcons.Forward, "前进", state.canForward, actions.onForward, disabledTint)
                if (!state.homeSelected) IslandButton(palette, LyIcons.Home, "主页", true, actions.onHome)
                val fieldBg = com.seleneling.browser.ui.search.engineFieldColor()
                val empty = state.host.isEmpty()
                Row(
                    Modifier.weight(1f).height(36.dp)
                        .background(fieldBg, RoundedCornerShape(18.dp))
                        .clickable(onClick = actions.onStartEdit)
                        .padding(start = if (empty) 14.dp else 4.dp, end = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!empty) {
                        val icon = when (state.security) {
                            Security.SECURE -> LyIcons.Lock
                            Security.INSECURE -> LyIcons.Warning
                            Security.NONE -> LyIcons.Search
                        }
                        Box(Modifier.size(28.dp).clickable(onClick = actions.onSecurity),
                            contentAlignment = Alignment.Center) {
                            LyIcon(icon, "连接与拦截明细", palette.ink, size = 15.dp)
                        }
                    }
                    Text(state.host.ifEmpty { "搜索或输入网址" }, color = if (empty) palette.muted else palette.ink, fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                TabsButton(state.tabCount, actions.onTabs, tint = palette.ink, box = 38.dp, iconSize = 22.dp)
                IslandButton(palette, LyIcons.More, "菜单", true, actions.onMenu)
                val scan = isHome && onScan != null && !state.loading
                if (scan) {
                    androidx.compose.material3.IconButton(onClick = onScan, modifier = Modifier.size(38.dp)) {
                        LyIcon(LyIcons.QrScanner, "扫码", com.seleneling.browser.ui.theme.LyAccent, size = 22.dp)
                    }
                } else {
                    IslandButton(palette, if (state.loading) LyIcons.Close else LyIcons.Refresh, if (state.loading) "停止加载" else "刷新",
                        state.host.isNotEmpty(), actions.onReload)
                }
            }
        }
    }
}


/**
 * 灵动工具栏编辑态（设计稿 49）：摄像头两侧保留快捷引擎，下面只留输入框和清除，没有「取消」。
 * 退出编辑靠返回手势或 Escape（由 [onCancel] 处理）。
 */
@Composable
fun DynamicToolbarEditing(
    field: TextFieldValue,
    isIncognito: Boolean,
    onFieldChange: (TextFieldValue) -> Unit,
    onGo: () -> Unit,
    onCancel: () -> Unit,
    cameraBand: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier,
    style: com.seleneling.browser.settings.IslandStyle = com.seleneling.browser.settings.IslandStyle.FOLLOW_THEME,
    chipLayout: com.seleneling.browser.search.QuickSwitch.Layout? = null,
    onEngineTap: (com.seleneling.browser.settings.SearchEngine) -> Unit = {},
    onEngineLongPress: (com.seleneling.browser.settings.SearchEngine) -> Unit = {},
    cutoutCenterWindowPx: Float? = null,
    cutoutWidthPx: Float = 0f,
    bandGeometry: com.seleneling.browser.search.QuickSwitch.BandGeometry? = null,
) {
    val palette = rememberIslandPalette(style)
    val requester = remember { FocusRequester() }
    LaunchedEffect(Unit) { requester.requestFocus() }
    var bandLeftInWindow by remember { mutableStateOf(0f) }
    var bandWidthPx by remember { mutableStateOf(0f) }
    val fieldBg = com.seleneling.browser.ui.search.engineFieldColor()
    val ink = palette.ink
    IslandSurface(palette, modifier.fillMaxWidth().padding(horizontal = 8.dp), RoundedCornerShape(28.dp)) {
        Column {
            val bandH = (cameraBand - 4.dp).coerceAtLeast(20.dp)
            Box(
                Modifier.fillMaxWidth().height(bandH)
                    .onGloballyPositioned {
                        bandLeftInWindow = it.positionInWindow().x
                        bandWidthPx = it.size.width.toFloat()
                    },
                contentAlignment = Alignment.Center,
            ) {
                val geo = bandGeometry
                val width = geo?.widthPx ?: bandWidthPx
                if (chipLayout != null && width > 0f) {
                    val centerInBand = geo?.centerPx ?: cutoutCenterWindowPx?.let { it - bandLeftInWindow }
                    com.seleneling.browser.ui.search.EngineChipBand(
                        layout = chipLayout,
                        bandWidthPx = width,
                        cutoutCenterInBandPx = centerInBand,
                        cutoutWidthPx = geo?.cutoutWidthPx ?: cutoutWidthPx,
                        onTap = onEngineTap,
                        onLongPress = onEngineLongPress,
                    )
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 10.dp).height(40.dp)
                    .background(fieldBg, RoundedCornerShape(20.dp))
                    .padding(start = 16.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (field.text.isEmpty()) {
                        Text(
                            if (isIncognito) "隐身搜索或输入网址" else "搜索或输入网址",
                            color = palette.muted, fontSize = 16.sp, maxLines = 1,
                        )
                    }
                    BasicTextField(
                        value = field, onValueChange = onFieldChange, singleLine = true,
                        textStyle = TextStyle(color = ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                        cursorBrush = SolidColor(com.seleneling.browser.ui.theme.LyAccent),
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
                    IconButton(onClick = { onFieldChange(TextFieldValue("")) }, modifier = Modifier.size(36.dp)) {
                        com.seleneling.browser.ui.icons.LyIcon(com.seleneling.browser.ui.icons.LyIcons.Clear, "清除", palette.muted, size = 18.dp)
                    }
                }
            }
        }
    }
}

@Composable
private fun IslandButton(palette: IslandPalette, icon: Int, description: String, enabled: Boolean, onClick: () -> Unit, disabledTint: androidx.compose.ui.graphics.Color = palette.disabled) {
    androidx.compose.material3.IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(38.dp)) {
        LyIcon(icon, description, if (enabled) palette.ink else disabledTint, size = 22.dp)
    }
}

/**
 * 顶部挖孔/刘海的外接矩形（窗口像素）。API 28+ 从 rootWindowInsets.displayCutout.boundingRects 读；
 * 以 Compose 的 displayCutout inset 作为重算的 key（旋转、切窗口时会变）。
 */
@Composable
fun rememberTopCutouts(): List<IslandRect> {
    val view = androidx.compose.ui.platform.LocalView.current
    val density = LocalDensity.current
    val cut = WindowInsets.displayCutout
    val key = listOf(cut.getTop(density), cut.getLeft(density, androidx.compose.ui.unit.LayoutDirection.Ltr),
        cut.getRight(density, androidx.compose.ui.unit.LayoutDirection.Ltr), view.width)
    return remember(key) {
        androidx.core.view.ViewCompat.getRootWindowInsets(view)?.displayCutout?.boundingRects.orEmpty()
            .map { IslandRect(it.left.toFloat(), it.top.toFloat(), it.right.toFloat(), it.bottom.toFloat()) }
    }
}
