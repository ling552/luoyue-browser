package com.seleneling.browser.screenshot

import androidx.activity.ComponentActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.core.graphics.Insets
import androidx.core.view.DisplayCutoutCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.github.takahirom.roborazzi.captureRoboImage
import com.seleneling.browser.data.FavoriteTiles
import com.seleneling.browser.settings.BrowserSettings
import com.seleneling.browser.settings.IslandPosition
import com.seleneling.browser.settings.ToolbarPosition
import com.seleneling.browser.ui.chrome.BottomCapsule
import com.seleneling.browser.ui.chrome.CapsuleActions
import com.seleneling.browser.ui.chrome.CapsuleState
import com.seleneling.browser.ui.chrome.CollapsedCapsule
import com.seleneling.browser.ui.chrome.DynamicToolbarPill
import com.seleneling.browser.ui.chrome.DynamicToolbarExpanded
import com.seleneling.browser.ui.chrome.TopCompactToolbar
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.graphics.compositeOver
import com.seleneling.browser.ui.chrome.IslandActions
import com.seleneling.browser.ui.chrome.IslandLayout
import com.seleneling.browser.ui.chrome.IslandRect
import com.seleneling.browser.ui.chrome.IslandText
import com.seleneling.browser.settings.IslandStyle
import com.seleneling.browser.ui.chrome.Security
import com.seleneling.browser.ui.chrome.WebChromeScaffold
import com.seleneling.browser.ui.components.topBarInset
import com.seleneling.browser.ui.glass.BACKDROP_DOWNSCALE
import com.seleneling.browser.ui.glass.ProvideGlass
import com.seleneling.browser.ui.glass.WallpaperLayer
import com.seleneling.browser.ui.glass.WebSnapshot
import com.seleneling.browser.ui.glass.blurInPlace
import com.seleneling.browser.ui.glass.rememberWallpaperBackdrop
import com.seleneling.browser.ui.glass.webBackdrop
import com.seleneling.browser.ui.home.FavoritesHome
import com.seleneling.browser.ui.settings.SettingsActions
import com.seleneling.browser.ui.settings.SettingsOption
import com.seleneling.browser.ui.settings.SettingsOptionSheet
import com.seleneling.browser.ui.settings.SettingsScreen
import com.seleneling.browser.ui.theme.LuoyueTheme
import com.seleneling.browser.ui.theme.LyBackground
import com.seleneling.browser.wallpaper.WallpaperChoice
import com.seleneling.browser.wallpaper.WallpaperPresets
import org.junit.Rule
import androidx.compose.ui.test.performScrollTo
import org.junit.Test
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.border
import com.seleneling.browser.ui.settings.SettingsSubPage
import androidx.compose.runtime.CompositionLocalProvider
import com.seleneling.browser.ui.settings.LocalPreviewCutouts
import com.seleneling.browser.settings.IslandTuning
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import androidx.compose.ui.graphics.Canvas as GCanvas

/**
 * 0.2.9「灵动工具栏」截图（120+）。
 * 模拟：浏览网页时状态栏已隐藏（statusBars = 0），只剩挖孔安全区 38dp；手势导航条 20dp。
 * 黑色圆 = 模拟的前置摄像头挖孔（按 boundingRect 画）；胶囊中间必须留空、不能有文字压在黑圆上。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xxhdpi")
class DynamicToolbarScreenshotTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val dir = File(System.getProperty("screenshot.dir") ?: "build/impl-screenshots").apply { mkdirs() }
    private val mist = WallpaperChoice.Preset(WallpaperPresets.all.first())
    private val noop = {}
    private val LONG = "https://www.github.com/openai/openai-cookbook/blob/main/examples/README.md?plain=1#L20"
    private val CJK = "https://www.xn--fsqu00a.xn--fiqs8s/%E6%96%87%E7%AB%A0/2026/%E8%90%BD%E6%9C%88"

    /** 挖孔（dp）：居中 20dp 圆孔 / 偏左 / 偏右 / 左上角 26dp 圆孔。 */
    private enum class Hole(val rectDp: IslandRect?) {
        NONE(null),
        CENTER(IslandRect(393f / 2 - 10, 8f, 393f / 2 + 10, 28f)),
        LEFT(IslandRect(86f, 12f, 106f, 32f)),
        RIGHT(IslandRect(287f, 12f, 307f, 32f)),
        CORNER(IslandRect(22f, 10f, 48f, 36f)),
        /** 0.3.1：Pixel 一类机型的报法——圆孔（直径 20dp，8–28dp）的 boundingRect 从顶边 0 一直到孔底。 */
        TALL(IslandRect(393f / 2 - 10, 0f, 393f / 2 + 10, 28f)),
        /** 0.3.1：宽刘海 120×32dp → 本机最低 40dp（紧凑 / 标准 / 宽松都不可用）。 */
        NOTCH32(IslandRect(393f / 2 - 60, 0f, 393f / 2 + 60, 32f)),
    }

    private fun applyInsets(hole: Hole, statusHidden: Boolean, imeDp: Int) {
        rule.activityRule.scenario.onActivity { a ->
            val d = a.resources.displayMetrics.density
            fun px(v: Float) = (v * d).toInt()
            val status = if (statusHidden) 0 else 24
            val b = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, px(status.toFloat()), 0, 0))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, px(20f)))
                .setInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, px(20f)))
                .setInsets(WindowInsetsCompat.Type.mandatorySystemGestures(), Insets.of(0, px(status.toFloat()), 0, px(20f)))
                .setInsets(WindowInsetsCompat.Type.systemGestures(), Insets.of(px(16f), px(status.toFloat()), px(16f), px(32f)))
            hole.rectDp?.let { r ->
                val rect = android.graphics.Rect(px(r.left), px(r.top), px(r.right), px(r.bottom))
                b.setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.of(0, px(38f), 0, 0))
                b.setDisplayCutout(DisplayCutoutCompat(android.graphics.Rect(0, px(38f), 0, 0), listOf(rect)))
            }
            if (imeDp > 0) {
                b.setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, px(imeDp.toFloat())))
                b.setVisible(WindowInsetsCompat.Type.ime(), true)
            }
            ViewCompat.dispatchApplyWindowInsets(a.window.decorView, b.build())
        }
    }

    private fun shot(
        name: String, hole: Hole = Hole.CENTER, statusHidden: Boolean = true, dark: Boolean = false, imeDp: Int = 0,
        gesture: (() -> Unit)? = null,
        content: @Composable (holesPx: List<IslandRect>) -> Unit,
    ) {
        rule.activityRule.scenario.onActivity { WindowCompat.setDecorFitsSystemWindows(it.window, false) }
        rule.setContent {
            val d = LocalDensity.current.density
            val holes = listOfNotNull(hole.rectDp?.let { IslandRect(it.left * d, it.top * d, it.right * d, it.bottom * d) })
            LuoyueTheme(dark = dark) {
                Box(Modifier.fillMaxSize()) {
                    content(holes)
                    if (!statusHidden) StatusBarMock(dark)
                    if (imeDp > 0) KeyboardMock(imeDp, dark, Modifier.align(Alignment.BottomCenter))
                    Canvas(Modifier.fillMaxSize()) { holes.map { IslandLayout.normalizeHole(it, d) }.forEach { drawCircle(Color.Black, it.width / 2, Offset(it.centerX, it.centerY)) } }
                }
            }
        }
        applyInsets(hole, statusHidden, imeDp)
        repeat(3) { rule.waitForIdle(); Thread.sleep(300) }
        applyInsets(hole, statusHidden, imeDp)
        repeat(3) { rule.waitForIdle(); Thread.sleep(300) }
        gesture?.let { it(); rule.waitForIdle() }
        rule.onRoot().captureRoboImage(File(dir, "$name.png").absolutePath)
    }

    /** 模拟系统状态栏（24dp）：时间居中、左右小图标。只在状态栏显示的截图里画。 */
    @Composable
    private fun StatusBarMock(dark: Boolean) {
        val ink = if (dark) Color(0xFFE8EAEE) else Color(0xFF1F2430)
        Box(Modifier.fillMaxWidth().height(24.dp).padding(horizontal = 18.dp)) {
            Box(Modifier.align(Alignment.CenterStart).size(30.dp, 8.dp).background(ink.copy(alpha = 0.35f), RoundedCornerShape(4.dp)))
            Text("9:41", color = ink, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Center))
            androidx.compose.foundation.layout.Row(Modifier.align(Alignment.CenterEnd), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(12.dp, 9.dp).background(ink.copy(alpha = 0.7f), RoundedCornerShape(2.dp)))
                Spacer(Modifier.width(5.dp))
                Box(Modifier.size(20.dp, 10.dp).border(1.dp, ink.copy(alpha = 0.7f), RoundedCornerShape(3.dp)).padding(2.dp)) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(0.7f).background(ink.copy(alpha = 0.7f), RoundedCornerShape(1.dp)))
                }
            }
        }
    }

    /** 模拟输入法面板（高度 = ime inset），候选栏 + 四排按键。 */
    @Composable
    private fun KeyboardMock(heightDp: Int, dark: Boolean, modifier: Modifier) {
        val panel = if (dark) Color(0xFF262A31) else Color(0xFFD5D8DE)
        val key = if (dark) Color(0xFF41464F) else Color.White
        val fn = if (dark) Color(0xFF33373E) else Color(0xFFB8BDC6)
        val ink = if (dark) Color(0xFFEDEFF2) else Color(0xFF1F2430)
        Column(modifier.fillMaxWidth().height(heightDp.dp).background(panel).padding(horizontal = 4.dp)) {
            androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
                listOf("文章", "落月", "设计", "工具栏", "灵动").forEach {
                    Text(it, color = ink, fontSize = 15.sp, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
            val rows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
            rows.forEachIndexed { i, r ->
                androidx.compose.foundation.layout.Row(
                    Modifier.fillMaxWidth().height(52.dp).padding(horizontal = if (i == 1) 18.dp else 0.dp),
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (i == 2) Box(Modifier.weight(1.4f).height(42.dp).background(fn, RoundedCornerShape(6.dp)))
                    r.forEach { c ->
                        Box(Modifier.weight(1f).height(42.dp).background(key, RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
                            Text(c.toString(), color = ink, fontSize = 17.sp)
                        }
                    }
                    if (i == 2) Box(Modifier.weight(1.4f).height(42.dp).background(fn, RoundedCornerShape(6.dp)))
                }
            }
            androidx.compose.foundation.layout.Row(
                Modifier.fillMaxWidth().height(52.dp), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1.5f).height(42.dp).background(fn, RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) { Text("123", color = ink, fontSize = 14.sp) }
                Box(Modifier.weight(1f).height(42.dp).background(fn, RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) { Text("中", color = ink, fontSize = 14.sp) }
                Box(Modifier.weight(5f).height(42.dp).background(key, RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) { Text("空格", color = ink.copy(alpha = 0.6f), fontSize = 13.sp) }
                Box(Modifier.weight(2f).height(42.dp).background(Color(0xFF2F6BD8), RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) { Text("搜索", color = Color.White, fontSize = 14.sp) }
            }
        }
    }

    // —— 假网页（接近设计稿 21–25 的示例页：蓝色站点头 + 标题 + 正文灰条 + 图） ——
    private val siteBlue = Color(0xFF2E5C9A)

    private fun DrawScope.drawPage(r: Size, dark: Boolean) {
        val d = density
        drawRect(if (dark) Color(0xFF15171B) else Color.White, size = r)
        drawRect(if (dark) Color(0xFF1F2A44) else siteBlue, size = Size(r.width, 64 * d))
        for (i in 0 until 3) {
            drawRoundRect(if (dark) Color(0xFF2A2D33) else Color(0xFFECEFF4), Offset(18 * d, (222 + i * 18) * d),
                Size(r.width - 36 * d, 10 * d), CornerRadius(5 * d))
        }
        drawRoundRect(
            Brush.linearGradient(listOf(Color(0xFF2E5C78), Color(0xFF7DB9B0))),
            Offset(18 * d, 282 * d), Size(r.width - 36 * d, 118 * d), CornerRadius(12 * d),
        )
    }

    private fun blurredPage(w: Int, h: Int, density: Float): ImageBitmap {
        val img = ImageBitmap((w / BACKDROP_DOWNSCALE).coerceAtLeast(1), (h / BACKDROP_DOWNSCALE).coerceAtLeast(1))
        CanvasDrawScope().draw(Density(density / BACKDROP_DOWNSCALE), LayoutDirection.Ltr, GCanvas(img),
            Size(img.width.toFloat(), img.height.toFloat())) { drawPage(size, false) }
        return blurInPlace(img)
    }

    @Composable
    private fun BoxScope.FakePage(dark: Boolean = false, input: Boolean = false) {
        Canvas(Modifier.fillMaxSize()) { drawPage(size, dark) }
        androidx.compose.foundation.layout.Row(Modifier.padding(start = 16.dp, top = 22.dp)) {
            Text("EXAMPLE", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Text("      文章      归档      关于", fontSize = 12.sp, color = Color(0xE6FFFFFF))
        }
        Column(Modifier.padding(start = 18.dp, end = 18.dp, top = 84.dp)) {
            Text("页面标题示例", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = if (dark) Color(0xFFF2F3F5) else Color(0xFF1F2430))
            Text("示例站点 · 2026年11月12日", fontSize = 12.sp, color = Color(0xFF8A9099))
            Text("正文从这里开始。网站顶部导航（蓝色条）必须完整露出，不被灵动工具栏挡住。", fontSize = 13.sp, lineHeight = 18.sp,
                color = if (dark) Color(0xFFC9CDD3) else Color(0xFF4B5563), maxLines = 2)
        }
        if (input) {
            // 页面里获得焦点的搜索框（键盘态截图用）：在可见区域底部，键盘上方
            Box(
                Modifier.align(Alignment.BottomCenter).padding(start = 18.dp, end = 18.dp, bottom = 16.dp).fillMaxWidth().height(44.dp)
                    .background(if (dark) Color(0xFF22252B) else Color.White, RoundedCornerShape(12.dp))
                    .border(1.5.dp, Color(0xFF2F6BD8), RoundedCornerShape(12.dp)).padding(horizontal = 14.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("灵动工具", fontSize = 15.sp, color = if (dark) Color(0xFFF2F3F5) else Color(0xFF1F2430))
                    Box(Modifier.padding(start = 1.dp).size(1.5.dp, 18.dp).background(Color(0xFF2F6BD8)))
                }
            }
        }
    }

    private fun state(host: String = "example.com", homeSelected: Boolean = false) =
        CapsuleState(host, if (host.isEmpty()) Security.NONE else Security.SECURE, false, canBack = host.isNotEmpty(),
            canForward = false, canShare = host.isNotEmpty(), tabCount = 4, homeSelected = homeSelected, isIncognito = false)
    private val actions = CapsuleActions(noop, noop, noop, noop, noop, noop, noop, noop, noop)

    @Composable
    private fun Capsule(atTop: Boolean, host: String = "example.com", homeSelected: Boolean = false) =
        if (atTop) TopCompactToolbar(state(host, homeSelected), actions, tint = null)
        else BottomCapsule(state(host, homeSelected), actions, tint = null, atTop = false)

    /** 与 BrowserScreen 一样的灵动工具栏用法（工具栏在顶部、浏览网页）。 */
    @Composable
    private fun IslandScene(
        holes: List<IslandRect>,
        glass: Boolean = false,
        expanded: Boolean = false,
        position: IslandPosition = IslandPosition.FOLLOW_CAMERA,
        url: String = "https://www.example.com/",
        progress: Float? = null,
        style: IslandStyle = IslandStyle.FOLLOW_THEME,
        pageKeyboard: Boolean = false,
        dark: Boolean = false,
        tuning: IslandTuning = IslandTuning.AUTO,
        tabs: Int = 4,
        refreshing: Boolean = false,
    ) {
        var root by remember { mutableStateOf(Size.Zero) }
        var pageRect by remember { mutableStateOf<Rect?>(null) }
        val density = LocalDensity.current
        val snapshot = remember(pageRect) {
            pageRect?.takeIf { it.width > 0f }?.let { r -> WebSnapshot(blurredPage(r.width.toInt(), r.height.toInt(), density.density), r.topLeft, r.size) }
        }
        val base = LyBackground
        val backdrop = if (glass && snapshot != null) webBackdrop(snapshot, base) else null
        val topInset = with(density) { topBarInset().toPx() }
        val reserve = if (root.width > 0f) with(density) { IslandLayout.reserve(root.width, topInset, holes, density.density, tuning).toDp() } else 0.dp
        ProvideGlass(glass, backdrop, root) {
            Box(Modifier.fillMaxSize().background(base).onSizeChanged { root = it.toSize() }) {
                WebChromeScaffold(
                    atTop = true, webVisible = true,
                    collapse = if (expanded) 0f else 1f, reserveCollapsed = !expanded,
                    pageKeyboard = pageKeyboard, showChrome = true,
                    // 与 BrowserScreen 一致：条带 = 底色 + 网页主题色 18% 淡染（玻璃时 = 模糊网页快照）
                    stripFill = { r, top, _ ->
                        if (!dark) { // 与 BrowserScreen 一致：浅色主题顶部条带 = #F6F8FC（玻璃时同样）
                            if (backdrop != null) backdrop.draw(this, r) else drawRect(base, size = r)
                            drawRect(com.seleneling.browser.ui.chrome.IslandBandLight, size = Size(r.width, top))
                        } else if (backdrop != null) backdrop.draw(this, r) else {
                            drawRect(base, size = r)
                            drawRect((if (dark) Color(0xFF1F2A44) else siteBlue).copy(alpha = 0.18f).compositeOver(base), size = Size(r.width, top))
                        }
                    },
                    onPagePositioned = { pageRect = it.boundsInRoot() },
                    page = { FakePage(dark, input = pageKeyboard) },
                    chrome = { DynamicToolbarExpanded(state(IslandText.parts(url).host).copy(tabCount = tabs), actions, cameraBand = reserve, style = style) },
                    collapsedChrome = {
                        DynamicToolbarPill(url, Security.SECURE, progress, holes, topInset, position, IslandActions(noop, noop, noop, noop), style = style, tuning = tuning, refreshing = refreshing)
                    },
                    islandReserve = reserve,
                    onDismissExpanded = if (expanded) noop else null,
                )
            }
        }
    }

    /** 普通（非灵动）网页场景：工具栏在底部 / 「顶部」紧凑工具栏。 */
    @Composable
    private fun BottomScene(collapsed: Boolean, atTop: Boolean = false) {
        val base = LyBackground
        Box(Modifier.fillMaxSize().background(base)) {
            WebChromeScaffold(
                atTop = atTop, webVisible = true, collapse = if (collapsed) 1f else 0f, reserveCollapsed = collapsed,
                pageKeyboard = false, showChrome = true,
                stripFill = { r, _, _ -> drawRect(base, size = r) },
                page = { FakePage() },
                chrome = { Capsule(atTop = atTop) },
                collapsedChrome = { CollapsedCapsule("example.com", Security.SECURE, {}) },
            )
        }
    }

    @Composable
    private fun HomeScene(glass: Boolean, favorites: List<com.seleneling.browser.data.Bookmark> = FavoriteTiles.defaults) {
        var root by remember { mutableStateOf(Size.Zero) }
        val wallpaperGlass by rememberWallpaperBackdrop(mist, null, root)
        val statusDp = topBarInset()
        ProvideGlass(glass, if (glass) wallpaperGlass else null, root) {
            Box(Modifier.fillMaxSize().background(LyBackground).onSizeChanged { root = it.toSize() }) {
                if (glass) WallpaperLayer(mist, null, Modifier.fillMaxSize())
                WebChromeScaffold(
                    atTop = true, webVisible = false, collapse = 0f, reserveCollapsed = false, pageKeyboard = false, showChrome = true,
                    stripFill = { _, _, _ -> }, page = {},
                    middle = { chromeTop, _ ->
                        FavoritesHome(favorites, false, glass, {},
                            PaddingValues(top = (chromeTop - statusDp).coerceAtLeast(0.dp) + 8.dp, bottom = 28.dp))
                    },
                    chrome = { Capsule(atTop = true, host = "", homeSelected = true) },
                )
            }
        }
    }

    private fun dragPill(dxDp: Float, dyDp: Float) {
        rule.onNodeWithContentDescription("灵动工具栏", substring = true).performTouchInput {
            down(center)
            val step = Offset(dxDp * density / 4f, dyDp * density / 4f)
            repeat(4) { moveBy(step) }
        }
    }

    // 编号与设计稿对应：impl 120 ↔ 稿 20，121 ↔ 21 …（同号后缀 -dark / -glass 对应稿里同名）
    // ——————————————————— 20 主页：真图标（收藏网格由 DSH 改，这里只看顶部图标） ———————————————————
    @Test fun s120() = shot("120-home-real-logo", hole = Hole.NONE, statusHidden = false) { HomeScene(glass = false) }
    @Test fun s120d() = shot("120-home-real-logo-dark", hole = Hole.NONE, statusHidden = false, dark = true) { HomeScene(glass = false) }
    @Test fun s120g() = shot("120-home-real-logo-glass", hole = Hole.NONE, statusHidden = false) { HomeScene(glass = true) }

    // ——————————————————— 21 顶部紧凑工具栏（「顶部」模式浏览） ———————————————————
    @Test fun s121() = shot("121-top-toolbar-compact", hole = Hole.NONE, statusHidden = false) { BottomScene(collapsed = false, atTop = true) }

    // ——————————————————— 22 灵动工具栏收起 ———————————————————
    @Test fun s122() = shot("122-dynamic-toolbar-collapsed") { IslandScene(it) }
    @Test fun s122d() = shot("122-dynamic-toolbar-collapsed-dark", dark = true) { IslandScene(it, dark = true) }
    @Test fun s122g() = shot("122-dynamic-toolbar-collapsed-glass") { IslandScene(it, glass = true) }
    // 长路径：左 = 锁 + 根域名，右 = 路径（≤ 1.5 × 左文字宽，中间用 .. 截断），两半等宽对称
    @Test fun s122p() = shot("122p-dynamic-toolbar-long-path") { IslandScene(it, url = LONG) }
    @Test fun s122pd() = shot("122p-dynamic-toolbar-long-path-dark", dark = true) { IslandScene(it, url = LONG, dark = true) }
    @Test fun s122pg() = shot("122p-dynamic-toolbar-long-path-glass") { IslandScene(it, url = LONG, glass = true) }
    @Test fun s122pb() = shot("122p-dynamic-toolbar-long-path-no-notch", hole = Hole.NONE) { IslandScene(it, url = LONG) }
    @Test fun s122pc() = shot("122p-dynamic-toolbar-cjk-idn") { IslandScene(it, url = CJK) }
    @Test fun s122s() = shot("122s-dynamic-toolbar-style-dark-on-light-theme") { IslandScene(it, url = LONG, style = IslandStyle.DARK) }
    @Test fun s122sl() = shot("122s-dynamic-toolbar-style-light-on-dark-theme", dark = true) {
        IslandScene(it, url = LONG, dark = true, style = IslandStyle.LIGHT)
    }
    @Test fun s123p() = shot("123p-dynamic-toolbar-expanded-style-dark") { IslandScene(it, url = LONG, expanded = true, style = IslandStyle.DARK) }
    @Test fun s122t() = shot("122t-dynamic-toolbar-tuned-offset-gap") {
        IslandScene(it, url = "https://github.com/openai/repo", tuning = IslandTuning(offsetX = 6, offsetY = 2, gap = 44))
    }
    @Test fun s122u() = shot("122u-dynamic-toolbar-no-notch-manual-gap", hole = Hole.NONE) {
        IslandScene(it, url = "https://github.com/openai/repo", tuning = IslandTuning(gap = 24))
    }
    @Test fun s122b() = shot("122b-dynamic-toolbar-collapsed-no-notch", hole = Hole.NONE) { IslandScene(it) }
    @Test fun s122c() = shot("122c-dynamic-toolbar-corner-hole", hole = Hole.CORNER) { IslandScene(it) }
    @Test fun s122e() = shot("122e-dynamic-toolbar-long-host-loading") {
        IslandScene(it, url = "https://www.very-long-subdomain.example-shop.com.cn/a", progress = 0.45f)
    }
    // 挖孔不在中间：药丸按挖孔中心定位、包住摄像头（偏左 / 偏右 / 角落），两半按可用空间
    @Test fun s122f() = shot("122f-dynamic-toolbar-hole-left", hole = Hole.LEFT) { IslandScene(it) }
    @Test fun s122h() = shot("122h-dynamic-toolbar-hole-right", hole = Hole.RIGHT) { IslandScene(it) }
    @Test fun s122hp() = shot("122h2-dynamic-toolbar-hole-right-long-path", hole = Hole.RIGHT) { IslandScene(it, url = LONG) }
    @Test fun s122cp() = shot("122c2-dynamic-toolbar-corner-hole-long-path", hole = Hole.CORNER) { IslandScene(it, url = LONG) }

    // ——————————————————— 23 灵动工具栏展开 ———————————————————
    @Test fun s123() = shot("123-dynamic-toolbar-expanded") { IslandScene(it, expanded = true) }
    @Test fun s123d() = shot("123-dynamic-toolbar-expanded-dark", dark = true) { IslandScene(it, expanded = true, dark = true) }
    @Test fun s123g() = shot("123-dynamic-toolbar-expanded-glass") { IslandScene(it, glass = true, expanded = true) }
    @Test fun s123b() = shot("123b-dynamic-toolbar-expanded-no-notch", hole = Hole.NONE) { IslandScene(it, expanded = true) }
    @Test fun s123c() = shot("123c-dynamic-toolbar-expanded-12-tabs") { IslandScene(it, expanded = true, tabs = 12) }

    // ——————————————————— 24 设置 · 工具栏位置（方案 A）/ 24b 位置微调 ———————————————————
    @Composable
    private fun SettingsPage(
        holes: List<IslandRect>, sub: SettingsSubPage?, s: BrowserSettings = BrowserSettings(), glass: Boolean = false,
        /** 状态栏显示的设置页不画挖孔，但本机仍有挖孔：自动留空按这个挖孔算。 */
        deviceHole: Hole? = null,
    ) {
        val d = LocalDensity.current.density
        val cutouts = deviceHole?.rectDp?.let { listOf(IslandRect(it.left * d, it.top * d, it.right * d, it.bottom * d)) } ?: holes
        CompositionLocalProvider(LocalPreviewCutouts provides cutouts) {
            if (glass) WallpaperBox { SettingsScreen(s.copy(liquidGlass = true), "晨雾", true, SettingsActions({}, {}, {}, {}, {}), sub) }
            else Box(Modifier.fillMaxSize().background(LyBackground)) { SettingsScreen(s, "晨雾", false, SettingsActions({}, {}, {}, {}, {}), sub) }
        }
    }
    @Test fun s124() = shot("124-settings-toolbar-position", hole = Hole.NONE, statusHidden = false) { SettingsPage(it, SettingsSubPage.TOOLBAR_POSITION, deviceHole = Hole.CENTER) }
    @Test fun s124d() = shot("124-settings-toolbar-position-dark", hole = Hole.NONE, statusHidden = false, dark = true) { SettingsPage(it, SettingsSubPage.TOOLBAR_POSITION, deviceHole = Hole.CENTER) }
    @Test fun s124g() = shot("124-settings-toolbar-position-glass", hole = Hole.NONE, statusHidden = false) { SettingsPage(it, SettingsSubPage.TOOLBAR_POSITION, glass = true, deviceHole = Hole.CENTER) }
    @Test fun s124o() = shot("124c-settings-toolbar-position-dynamic-off", hole = Hole.NONE, statusHidden = false) {
        SettingsPage(it, SettingsSubPage.TOOLBAR_POSITION, BrowserSettings(dynamicToolbar = false), deviceHole = Hole.CENTER)
    }
    @Test fun s124m() = shot("124m-settings-main-appearance", hole = Hole.NONE, statusHidden = false) { SettingsPage(it, null) }
    @Test fun s124b() = shot("124b-dynamic-toolbar-position-adjust") { SettingsPage(it, SettingsSubPage.ISLAND_TUNING) }
    @Test fun s124bd() = shot("124b-dynamic-toolbar-position-adjust-dark", dark = true) { SettingsPage(it, SettingsSubPage.ISLAND_TUNING) }
    @Test fun s124bg() = shot("124b-dynamic-toolbar-position-adjust-glass") { SettingsPage(it, SettingsSubPage.ISLAND_TUNING, glass = true) }
    @Test fun s124bt() = shot("124b2-dynamic-toolbar-position-adjust-tuned") {
        SettingsPage(it, SettingsSubPage.ISLAND_TUNING, BrowserSettings(islandTuning = IslandTuning(offsetX = 6, offsetY = 2, gap = 44)))
    }
    @Test fun s124bn() = shot("124b3-dynamic-toolbar-position-adjust-no-notch", hole = Hole.NONE) { SettingsPage(it, SettingsSubPage.ISLAND_TUNING) }

    // ——————————————————— 25 手势（拖动中截图：胶囊跟手 + 图标提示） ———————————————————
    @Test fun s125() = shot("125-dynamic-gesture-swipe-right-back", gesture = { dragPill(60f, 0f) }) { IslandScene(it) }
    @Test fun s125b() = shot("125b-dynamic-gesture-swipe-left-forward", gesture = { dragPill(-60f, 0f) }) { IslandScene(it) }
    @Test fun s125c() = shot("125c-dynamic-gesture-pull-refresh", gesture = { dragPill(0f, 70f) }) { IslandScene(it) }

    // ——————————————————— 26 网址显示规则（与稿 26 同样的 5 个例子 + 深色 + 无挖孔） ———————————————————
    @Composable
    private fun RuleRow(
        title: String, note: String, url: String, hole: Boolean = true, dark: Boolean = false,
        host: IslandText.HostStrategy = IslandText.HOST_STRATEGY,
    ) {
        val d = LocalDensity.current.density
        val holeRect = IslandRect(393f / 2 - 10, 8f, 393f / 2 + 10, 28f)
        val holes = if (hole) listOf(IslandRect(holeRect.left * d, holeRect.top * d, holeRect.right * d, holeRect.bottom * d)) else emptyList()
        Column {
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1F2430), modifier = Modifier.padding(start = 16.dp))
            LuoyueTheme(dark = dark) {
                Box(Modifier.fillMaxWidth().height(36.dp).background(if (dark) Color(0xFF15171B) else Color(0xFFF2F3F5))) {
                    DynamicToolbarPill(url, Security.SECURE, null, holes, 38 * d, IslandPosition.FOLLOW_CAMERA, IslandActions(noop, noop, noop, noop), hostStrategy = host)
                    Canvas(Modifier.fillMaxSize()) { holes.map { IslandLayout.normalizeHole(it, d) }.forEach { drawCircle(Color.Black, it.width / 2, Offset(it.centerX, it.centerY)) } }
                }
            }
            Text(note, fontSize = 11.sp, color = Color(0xFF6B7280), modifier = Modifier.padding(start = 16.dp))
        }
    }

    @Test fun s126() = shot("126-dynamic-toolbar-url-rules", hole = Hole.NONE, statusHidden = false) {
        Column(Modifier.fillMaxSize().background(Color.White).padding(top = 30.dp)) {
            Text("灵动工具栏 · 网址显示规则", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1F2430),
                modifier = Modifier.padding(start = 16.dp))
            RuleRow("a 右段较短", "两段同宽（按左段宽），右段文字居中", "https://github.com/luoyue")
            RuleRow("b 右段在 1.5 倍以内", "不截断，两段同宽（按较长一侧）", "https://www.example.com/blog/2026/11")
            RuleRow("c 右段超长", "截到左段文字（不含锁）宽的 1.5 倍，中间用两个英文句点「..」省略", "https://example.com/articles/design-system/tokens?x=1#a")
            RuleRow("d 无路径", "路径为空或只有「/」时右段显示「/」", "https://www.bilibili.com/")
            RuleRow("e 根地址超长 · MIDDLE_DOT（默认）", "左段达到单段上限后中间省略，省略符同样是「..」", "https://docs.verylongsubdomain.example.com/guide")
            RuleRow("e′ 根地址超长 · REGISTRABLE_DOMAIN（待零定）", "只留可注册域名，仍放不下再中间省略", "https://docs.verylongsubdomain.example.com/guide",
                host = IslandText.HostStrategy.REGISTRABLE_DOMAIN)
            RuleRow("深色主题", "深色主题配深色岛；浅色主题配浅色岛；可在设置里单独改", "https://example.com/articles/design-system/tokens", dark = true)
            RuleRow("无挖孔机型", "一条药丸，中间不留空；左根地址、右路径，两边等宽", "https://example.com/articles/design-system/tokens", hole = false)
            RuleRow("中文域名（IDN）", "punycode 显示为原文，路径百分号解码", CJK)
        }
    }

    // ——————————————————— 其它 ———————————————————
    @Test fun s128() = shot("128-dynamic-toolbar-page-keyboard", imeDp = 300) { IslandScene(it, pageKeyboard = true) }
    @Test fun s127() = shot("127-toolbar-bottom-compact", hole = Hole.NONE, statusHidden = false) { BottomScene(collapsed = false) }
    @Test fun s127b() = shot("127b-toolbar-bottom-collapsed", hole = Hole.NONE, statusHidden = false) { BottomScene(collapsed = true) }
    @Test fun s127c() = shot("127c-top-toolbar-scroll-collapsed", hole = Hole.NONE, statusHidden = false) { BottomScene(collapsed = true, atTop = true) }

    @Composable
    private fun WallpaperBox(content: @Composable BoxScope.() -> Unit) {
        var root by remember { mutableStateOf(Size.Zero) }
        val wallpaperGlass by rememberWallpaperBackdrop(mist, null, root)
        ProvideGlass(true, wallpaperGlass, root) {
            Box(Modifier.fillMaxSize().background(LyBackground).onSizeChanged { root = it.toSize() }) {
                WallpaperLayer(mist, null, Modifier.fillMaxSize())
                content()
            }
        }
    }

    // ——————————————————— 0.3.0：设计稿 27 菜单 / 28 浅色工具栏与把手 / 29 高度（均为 Robolectric「渲染截图」，非真机） ———————————————————
    @Composable
    private fun MenuScene(holes: List<IslandRect>, glass: Boolean, dark: Boolean) {
        IslandScene(holes, glass = glass, dark = dark, url = "https://github.com/luoyue")
        ProvideGlass(glass, null, Size(1179f, 2556f)) {
            com.seleneling.browser.ui.menu.MainMenuSheet(
                com.seleneling.browser.ui.menu.mainMenuCells(
                    com.seleneling.browser.ui.menu.MainMenuState(isIncognito = false, desktopMode = false, siteProtection = true, hasPage = true),
                    com.seleneling.browser.ui.menu.MainMenuActions(),
                ),
                onDismiss = {}, host = "github.com",
            )
        }
    }
    @Test fun v030menuL() = shot("150-v030-menu-5col-light-渲染截图") { MenuScene(it, glass = false, dark = false) }
    @Test fun v030menuD() = shot("150-v030-menu-5col-dark-渲染截图", dark = true) { MenuScene(it, glass = false, dark = true) }
    @Test fun v030menuG() = shot("150-v030-menu-5col-glass-渲染截图") { MenuScene(it, glass = true, dark = false) }

    @Test fun v030barL() = shot("151-v030-toolbar-light-handle-渲染截图") { IslandScene(it, url = "https://github.com/luoyue") }
    @Test fun v030barD() = shot("151-v030-toolbar-dark-handle-渲染截图", dark = true) { IslandScene(it, dark = true, url = "https://github.com/luoyue") }
    @Test fun v030barG() = shot("151-v030-toolbar-glass-light-handle-渲染截图") { IslandScene(it, glass = true, url = "https://github.com/luoyue") }
    @Test fun v030barGD() = shot("151-v030-toolbar-glass-dark-handle-渲染截图", dark = true) { IslandScene(it, glass = true, dark = true, url = "https://github.com/luoyue") }
    /** 深色主题 + 「灵动工具栏样式 = 浅色」强制：白色胶囊压在深色条带上。 */
    @Test fun v030barLS() = shot("151-v030-toolbar-dark-theme-light-style-渲染截图", dark = true) { IslandScene(it, dark = true, style = IslandStyle.LIGHT, url = "https://github.com/luoyue") }

    @Composable
    private fun HeightScene(holes: List<IslandRect>, glass: Boolean, dark: Boolean, height: Int?) {
        IslandScene(holes, glass = glass, dark = dark, url = "https://github.com/luoyue", tuning = IslandTuning(height = height))
        ProvideGlass(glass, null, Size(1179f, 2556f)) {
            Box(Modifier.fillMaxSize().padding(top = 180.dp, start = 16.dp, end = 16.dp)) {
                com.seleneling.browser.ui.glass.GlassSurface(Modifier.fillMaxWidth(), RoundedCornerShape(20.dp)) {
                    Column(Modifier.padding(bottom = 16.dp)) {
                        CompositionLocalProvider(LocalPreviewCutouts provides holes) {
                            com.seleneling.browser.ui.settings.IslandHeightSection(height, cameraMin = 28) {}
                        }
                    }
                }
            }
        }
    }
    @Test fun v030hL() = shot("152-v030-toolbar-height-38-light-渲染截图") { HeightScene(it, false, false, 38) }
    @Test fun v030hD() = shot("152-v030-toolbar-height-38-dark-渲染截图", dark = true) { HeightScene(it, false, true, 38) }
    @Test fun v030hG() = shot("152-v030-toolbar-height-38-glass-渲染截图") { HeightScene(it, true, false, 38) }
    @Test fun v030hC() = shot("152-v030-toolbar-height-30-compact-light-渲染截图") { HeightScene(it, false, false, 30) }
    @Test fun v030hX() = shot("152-v030-toolbar-height-44-custom-light-渲染截图") { HeightScene(it, false, false, 44) }

    // ——————————————————— 0.3.1（零 11-26 反馈 + 安卓设计新稿） ———————————————————
    // 真实浏览界面（与 BrowserScreen 同一套 WebChromeScaffold + DynamicToolbarPill + IslandLayout.reserve）在不同高度下：
    // 胶囊高度、顶部条带、网页顶边一起变。（Pixel 式从顶边 0 开始的竖条报法 Hole.TALL 经还原后与贴合圆孔逐像素相同，由 Release031Test 覆盖，不再重复出图。）
    @Test fun v031h30() = shot("160-v031-real-toolbar-height-30dp-渲染截图") { IslandScene(it, url = "https://github.com/luoyue", tuning = IslandTuning(height = 30)) }
    @Test fun v031h38() = shot("160-v031-real-toolbar-height-38dp-渲染截图") { IslandScene(it, url = "https://github.com/luoyue", tuning = IslandTuning(height = 38)) }
    @Test fun v031h44() = shot("160-v031-real-toolbar-height-44dp-渲染截图") { IslandScene(it, url = "https://github.com/luoyue", tuning = IslandTuning(height = 44)) }

    // 下拉刷新：转圈出现在胶囊正下方（取代小把手）；拖动中的胶囊提示刷新图标
    @Test fun v031refresh() = shot("161-v031-pull-refresh-spinner-light-渲染截图") { IslandScene(it, url = "https://github.com/luoyue", refreshing = true, progress = 0.35f) }
    @Test fun v031refreshD() = shot("161-v031-pull-refresh-spinner-dark-渲染截图", dark = true) { IslandScene(it, dark = true, url = "https://github.com/luoyue", refreshing = true, progress = 0.35f) }
    @Test fun v031pull() = shot("161-v031-pull-on-pill-refresh-hint-渲染截图", gesture = { dragPill(0f, 40f) }) { IslandScene(it, url = "https://github.com/luoyue") }

    // 主页收藏卡片：无标题、一张连续卡片、每行最多 5 个且每行居中、高度随行数增长
    private fun favs(n: Int) = (FavoriteTiles.defaults + FavoriteTiles.defaults).take(n)
    @Test fun v031fav1() = shot("162-v031-home-favorites-1-light-渲染截图", hole = Hole.NONE, statusHidden = false) { HomeScene(glass = false, favorites = favs(1)) }
    @Test fun v031fav3() = shot("162-v031-home-favorites-3-light-渲染截图", hole = Hole.NONE, statusHidden = false) { HomeScene(glass = false, favorites = favs(3)) }
    @Test fun v031fav7() = shot("162-v031-home-favorites-7-light-渲染截图", hole = Hole.NONE, statusHidden = false) { HomeScene(glass = false, favorites = favs(7)) }
    @Test fun v031fav3d() = shot("162-v031-home-favorites-3-dark-渲染截图", hole = Hole.NONE, statusHidden = false, dark = true) { HomeScene(glass = false, favorites = favs(3)) }
    @Test fun v031fav7d() = shot("162-v031-home-favorites-7-dark-渲染截图", hole = Hole.NONE, statusHidden = false, dark = true) { HomeScene(glass = false, favorites = favs(7)) }
    @Test fun v031fav3g() = shot("162-v031-home-favorites-3-glass-渲染截图", hole = Hole.NONE, statusHidden = false) { HomeScene(glass = true, favorites = favs(3)) }
    @Test fun v031fav7g() = shot("162-v031-home-favorites-7-glass-渲染截图", hole = Hole.NONE, statusHidden = false) { HomeScene(glass = true, favorites = favs(7)) }
    @Test fun v031fav7dg() = shot("162-v031-home-favorites-7-dark-glass-渲染截图", hole = Hole.NONE, statusHidden = false, dark = true) { HomeScene(glass = true, favorites = favs(7)) }
    @Test fun v031fav0() = shot("162-v031-home-favorites-0-light-card-hidden-渲染截图", hole = Hole.NONE, statusHidden = false) { HomeScene(glass = false, favorites = emptyList()) }

    // 设置 · 工具栏位置：高度预设 / 滑块直接在设置页，立即生效
    @Test fun v031settingsMin() = shot("163-v031-settings-toolbar-height-min-locked-渲染截图", hole = Hole.NONE, statusHidden = false,
        gesture = { rule.onNodeWithContentDescription("灵动工具栏高度滑块").performScrollTo() }) { SettingsPage(it, SettingsSubPage.TOOLBAR_POSITION, deviceHole = Hole.NOTCH32) }
    @Test fun v031settings() = shot("163-v031-settings-toolbar-height-渲染截图", hole = Hole.NONE, statusHidden = false) { SettingsPage(it, SettingsSubPage.TOOLBAR_POSITION, deviceHole = Hole.CENTER) }
}
