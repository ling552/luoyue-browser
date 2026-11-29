package com.seleneling.browser.ui.chrome

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.seleneling.browser.ui.components.bottomBarInset
import com.seleneling.browser.ui.components.floatingBottomInset
import com.seleneling.browser.ui.components.imeBottom
import com.seleneling.browser.ui.components.imeTargetBottom
import com.seleneling.browser.ui.components.topBarInset

/**
 * 网页层 + 工具栏的布局（0.2.6，「底部被遮挡」修复）。
 *
 * 规则：
 *  1. 网页（WebView）**永远不铺到工具栏和系统导航栏下面**——不管是否开启液态玻璃、工具栏在上还是在下。
 *     WebView 没有可靠的「内容内边距」能让网站的 position:fixed 底栏避开我们的胶囊，所以只能真的缩小网页区域。
 *     - 工具栏在底部：上边让出状态栏，下边让出「整个工具栏区域」（含导航栏）。
 *     - 工具栏在顶部：上边让出工具栏，下边仍让出导航栏/手势条。
 *     - 键盘弹出：下边至少让出键盘高度（取键盘动画终点，只重排一次）。网页输入框弹键盘时工具栏暂时让开。
 *  2. 让出来的条带由 [stripFill] 填充。0.3.5 起灵动工具栏条带不再画模糊快照：静止时用网页 CSS 背景色，滚动后网页铺到条带下（0 填充、0 模糊）。
 *  3. Safari 式收起：[collapse] 是 0→1 的动画值，完整工具栏淡出并向边缘滑走、迷你胶囊淡入；
 *     网页留白只在收起动画**结束后**缩小（[reserveCollapsed]），展开时**立即**恢复——任何时刻工具栏都不会压住网页内容，
 *     也不会每帧重排 WebView。
 *  4. 0.2.9「灵动工具栏」（[islandReserve] 非空，只在工具栏在顶部浏览网页时）：
 *     网页顶部固定只让出灵动岛那一条（[islandReserve]，状态栏已隐藏），收起/展开都不重排网页；
 *     展开的完整工具栏**浮在网页上**，下面铺一层透明点击层，点网页任意处 = [onDismissExpanded] 收回灵动岛。
 *     灵动岛胶囊（[collapsedChrome]）自己按窗口坐标定位（要对准摄像头），这里不加边距。
 *  5. 0.3.6：灵动条带的展开/收起由 [IslandTransparent.PageSnap] 滞回状态机决定（向上滚且 scrollY > 48dp
 *     才收起，且收起后滚动范围仍须大于 48dp；用户滚回顶部到 0 才展开）。200ms 动画期间才改
 *     [islandPageTop] / WebView 高度，滚动中尺寸不变；动画中的 scrollY 与重排钳位不回翻状态。
 *     展开时网页从胶囊下起、高度为屏幕 − band，保证 position:fixed 底栏落在视口内；收起时铺满
 *     （底边仍让出导航栏）。不要用连续 translationY：整屏下移会把底栏推出可见区域。
 */
@Composable
fun WebChromeScaffold(
    atTop: Boolean,
    webVisible: Boolean,
    collapse: Float,
    reserveCollapsed: Boolean,
    /** 网页里的输入框弹出了键盘：工具栏让开，网页只给键盘留位。 */
    pageKeyboard: Boolean,
    /** false：工具栏暂不显示（例如编辑地址时由 [overlay] 里的编辑面板代替），网页留白保持不变。 */
    showChrome: Boolean,
    stripFill: DrawScope.(root: Size, pageTopPx: Float, pageBottomPx: Float) -> Unit,
    page: @Composable BoxScope.() -> Unit,
    chrome: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    collapsedChrome: (@Composable () -> Unit)? = null,
    onPagePositioned: (LayoutCoordinates) -> Unit = {},
    /** 夹在网页和工具栏之间的内容（主页、快捷中心）；参数是工具栏占掉的上/下高度。 */
    middle: @Composable BoxScope.(chromeTop: Dp, chromeBottom: Dp) -> Unit = { _, _ -> },
    /** 贴底、跟随键盘的附加条（页内查找条）。会被量高并给网页留出位置；有它时底部工具栏不显示。 */
    bottomAccessory: (@Composable () -> Unit)? = null,
    /** 叠在最上面、跟随键盘的内容（编辑面板）。 */
    overlay: @Composable BoxScope.() -> Unit = {},
    /** 灵动工具栏模式下网页顶部的固定留白；null = 普通模式。 */
    islandReserve: Dp? = null,
    /**
     * 0.3.2：灵动工具栏透明后网页铺到状态栏下面（网页顶边 = 0，网站头部在透明胶囊后面）。
     * [islandReserve] 仍按 0.3.1 计算（展开态的摄像头条带、把手区都沿用），只是不再推开网页。
     */
    islandEdgeToEdge: Boolean = false,
    /**
     * 0.3.6：灵动模式下网页布局顶边（展开 = [islandReserve]，收起 = 0，动画中取中间值）。
     * 只在状态切换的 200ms 动画里变化，不跟每帧 scrollY 走。
     */
    islandPageTop: Dp? = null,
    /** 灵动工具栏展开时点网页（透明点击层）的回调；null = 不铺点击层（例如查找中）。 */
    onDismissExpanded: (() -> Unit)? = null,
    /** 0.3.0 菜单「全屏」：网页铺满整个窗口（系统栏已隐藏），不显示工具栏。 */
    fullscreen: Boolean = false,
) {
    val island = atTop && islandReserve != null
    val density = LocalDensity.current
    var rootH by remember { mutableIntStateOf(0) }
    // 量出来的工具栏占位（像素）：底部模式 = 屏幕底边到工具栏顶边；顶部模式 = 屏幕顶边到工具栏底边
    var expandedPx by remember { mutableFloatStateOf(0f) }
    var collapsedPx by remember { mutableFloatStateOf(0f) }
    var accessoryPx by remember { mutableFloatStateOf(0f) }

    val barsTop = topBarInset()
    val barsBottom = bottomBarInset()
    val imeTarget = imeTargetBottom()
    val expandedDp = with(density) { expandedPx.toDp() }
    val collapsedDp = with(density) { collapsedPx.toDp() }
    val chromeReserve = if (reserveCollapsed && collapsedPx > 0f) collapsedDp else expandedDp

    val accessoryDp = if (bottomAccessory != null) with(density) { accessoryPx.toDp() } else 0.dp
    val pageTop: Dp
    val pageBottom: Dp
    if (fullscreen) {
        pageTop = 0.dp
        pageBottom = imeTarget
    } else if (island) {
        // 0.3.6：顶边由滞回状态的 [islandPageTop] 决定（展开让出 band，收起为 0），滚动中不变。
        pageTop = islandPageTop ?: 0.dp
        pageBottom = maxOf(barsBottom, imeTarget, accessoryDp)
    } else if (atTop) {
        pageTop = if (pageKeyboard) maxOf(expandedDp, barsTop) else maxOf(chromeReserve, barsTop)
        pageBottom = maxOf(barsBottom, imeTarget, accessoryDp)
    } else {
        pageTop = barsTop
        pageBottom = when {
            bottomAccessory != null -> maxOf(barsBottom, imeTarget, accessoryDp)
            pageKeyboard -> maxOf(barsBottom, imeTarget)
            else -> maxOf(chromeReserve, barsBottom, imeTarget)
        }
    }

    Box(modifier.fillMaxSize().onSizeChanged { rootH = it.height }) {
        if (webVisible) {
            val topPx = with(density) { pageTop.toPx() }
            val bottomPx = with(density) { pageBottom.toPx() }
            Canvas(Modifier.fillMaxSize()) { stripFill(size, topPx, size.height - bottomPx) }
        }
        Box(
            Modifier
                .fillMaxSize()
                .padding(top = pageTop, bottom = pageBottom)
                .onGloballyPositioned(onPagePositioned),
            content = page,
        )
        middle(if (atTop) expandedDp else 0.dp, if (atTop) 0.dp else expandedDp)

        val floatBottom = floatingBottomInset()
        val imeNow = imeBottom()
        Box(Modifier.fillMaxSize().imePadding()) {
            val edge = if (atTop) Alignment.TopCenter else Alignment.BottomCenter
            // 灵动工具栏展开态自己把摄像头条带留在顶部，只贴顶 4dp
            val edgePad = if (island) Modifier.padding(top = 4.dp) else if (atTop) Modifier.padding(top = barsTop + 6.dp)
            else Modifier.padding(bottom = if (imeNow > 0.dp) 8.dp else floatBottom + 8.dp)
            fun measure(c: LayoutCoordinates): Float {
                val y = c.positionInRoot().y
                return if (atTop) y + c.size.height else (rootH - y).coerceAtLeast(0f)
            }
            if (bottomAccessory != null) {
                Box(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .onGloballyPositioned { if (rootH > 0) accessoryPx = (rootH - it.positionInRoot().y).coerceAtLeast(0f) }
                        .padding(bottom = if (imeNow > 0.dp) 4.dp else floatBottom + 4.dp),
                ) { bottomAccessory() }
            }
            // 灵动工具栏在顶部、不占键盘位置：网页弹键盘时照常显示
            val chromeShown = showChrome && (!pageKeyboard || island) && (atTop || bottomAccessory == null)
            if (chromeShown) {
                val travel = with(density) { 28.dp.toPx() } * (if (atTop) -1f else 1f)
                if (island && onDismissExpanded != null && collapse < 0.5f) {
                    Box(
                        Modifier.fillMaxSize().pointerInput(onDismissExpanded) {
                            detectTapGestures { onDismissExpanded() }
                        },
                    )
                }
                if (collapse < 0.999f || collapsedChrome == null) {
                    Box(
                        Modifier.align(edge).fillMaxWidth()
                            .onGloballyPositioned { if (rootH > 0) expandedPx = measure(it) }
                            .then(edgePad),
                    ) {
                        Box(
                            Modifier.graphicsLayer {
                                alpha = 1f - collapse
                                translationY = travel * collapse
                                val s = 1f - 0.06f * collapse
                                scaleX = s; scaleY = s
                            },
                        ) { chrome() }
                    }
                }
                if (collapsedChrome != null && collapse > 0.001f) {
                    Box(
                        if (island) {
                            Modifier.align(Alignment.TopStart).fillMaxWidth()
                        } else {
                            Modifier.align(edge).fillMaxWidth()
                                .onGloballyPositioned { if (rootH > 0) collapsedPx = measure(it) }
                                .then(edgePad)
                        },
                    ) {
                        Box(
                            Modifier.graphicsLayer {
                                alpha = collapse
                                if (island) {
                                    val s = 0.85f + 0.15f * collapse
                                    scaleX = s; scaleY = s
                                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)
                                } else {
                                    translationY = -travel * 0.5f * (1f - collapse)
                                }
                            },
                        ) { collapsedChrome() }
                    }
                }
            }
            overlay()
        }
    }
}
