package com.seleneling.browser.screenshot

import androidx.activity.ComponentActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.github.takahirom.roborazzi.captureRoboImage
import com.seleneling.browser.data.Bookmark
import com.seleneling.browser.data.FavoriteTiles
import com.seleneling.browser.data.HistoryEntry
import com.seleneling.browser.data.SuggestionEngine
import com.seleneling.browser.script.InstalledScript
import com.seleneling.browser.script.UserScriptParser
import com.seleneling.browser.settings.BrowserSettings
import com.seleneling.browser.tab.BrowserTab
import com.seleneling.browser.ui.chrome.BottomCapsule
import com.seleneling.browser.ui.chrome.CapsuleActions
import com.seleneling.browser.ui.chrome.CapsuleState
import com.seleneling.browser.ui.chrome.CollapsedCapsule
import com.seleneling.browser.ui.chrome.EditingCapsule
import com.seleneling.browser.ui.chrome.EditingPanel
import com.seleneling.browser.ui.chrome.FindBar
import com.seleneling.browser.ui.chrome.Security
import com.seleneling.browser.ui.chrome.SuggestionCard
import com.seleneling.browser.ui.chrome.WebChromeScaffold
import com.seleneling.browser.ui.components.UndoBar
import com.seleneling.browser.ui.glass.BACKDROP_DOWNSCALE
import com.seleneling.browser.ui.glass.ProvideGlass
import com.seleneling.browser.ui.glass.WallpaperLayer
import com.seleneling.browser.ui.glass.WebSnapshot
import com.seleneling.browser.ui.glass.blurInPlace
import com.seleneling.browser.ui.glass.rememberWallpaperBackdrop
import com.seleneling.browser.ui.glass.webBackdrop
import com.seleneling.browser.ui.hub.QuickHubScreen
import com.seleneling.browser.ui.menu.MainMenuActions
import com.seleneling.browser.ui.menu.MainMenuSheet
import com.seleneling.browser.ui.menu.MainMenuState
import com.seleneling.browser.ui.menu.mainMenuCells
import com.seleneling.browser.ui.pages.BookmarksPage
import com.seleneling.browser.ui.scripts.ScriptListScreen
import com.seleneling.browser.ui.settings.SettingsActions
import com.seleneling.browser.ui.settings.SettingsScreen
import com.seleneling.browser.ui.tabs.TabOverview
import com.seleneling.browser.ui.theme.LuoyueTheme
import com.seleneling.browser.ui.theme.LyBackground
import com.seleneling.browser.ui.wallpaper.WallpaperPreviewScreen
import com.seleneling.browser.wallpaper.WallpaperChoice
import com.seleneling.browser.wallpaper.WallpaperPresets
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import androidx.compose.ui.graphics.Canvas as GCanvas

/**
 * 0.2.6「底部被遮挡」回归截图：模拟真实系统栏 inset（之前的截图 inset 全是 0，从没验证过导航栏）。
 *  - 三键导航：状态栏 24dp + 底部导航栏 48dp（可点区域、手势区同 48dp）。
 *  - 手势导航：状态栏 24dp + 手势条 20dp（可点区域 0，系统手势区 32dp）。
 * 半透明红带 = 导航栏位置（按 Compose 实际读到的 WindowInsets.navigationBars 画，证明 inset 真的生效）；
 * 半透明蓝带 = 状态栏；半透明紫带 = 键盘。任何按钮、网站底栏、列表最后一行都不应压在红带/紫带上。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xxhdpi")
class InsetsScreenshotTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val dir = File(System.getProperty("screenshot.dir") ?: "build/impl-screenshots").apply { mkdirs() }
    private val mist = WallpaperChoice.Preset(WallpaperPresets.all.first())
    private val favorites = FavoriteTiles.defaults
    private val noop = {}

    private enum class Nav(val label: String, val status: Int, val nav: Int, val tappable: Int, val mandatory: Int, val gestures: Int) {
        THREE_BUTTON("三键导航 48dp", 24, 48, 48, 48, 48),
        GESTURE("手势导航 20dp", 24, 20, 0, 20, 32),
    }

    private fun applyInsets(nav: Nav, imeDp: Int) {
        rule.activityRule.scenario.onActivity { a ->
            val d = a.resources.displayMetrics.density
            fun px(v: Int) = (v * d).toInt()
            val b = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, px(nav.status), 0, 0))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, px(nav.nav)))
                .setInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, px(nav.nav)))
                .setInsets(WindowInsetsCompat.Type.tappableElement(), Insets.of(0, px(nav.status), 0, px(nav.tappable)))
                .setInsets(WindowInsetsCompat.Type.mandatorySystemGestures(), Insets.of(0, px(nav.status), 0, px(nav.mandatory)))
                .setInsets(WindowInsetsCompat.Type.systemGestures(), Insets.of(px(16), px(nav.status), px(16), px(nav.gestures)))
            if (imeDp > 0) {
                b.setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, px(imeDp)))
                b.setVisible(WindowInsetsCompat.Type.ime(), true)
            }
            ViewCompat.dispatchApplyWindowInsets(a.window.decorView, b.build())
        }
    }

    private fun insetShot(
        name: String, nav: Nav, imeDp: Int = 0, dark: Boolean = false, scroll: Int = 0,
        content: @Composable () -> Unit,
    ) {
        rule.activityRule.scenario.onActivity { WindowCompat.setDecorFitsSystemWindows(it.window, false) }
        rule.setContent { LuoyueTheme(dark = dark) { Box(Modifier.fillMaxSize()) { content(); BarsOverlay(nav) } } }
        applyInsets(nav, imeDp)
        repeat(3) { rule.waitForIdle(); Thread.sleep(300) }
        applyInsets(nav, imeDp) // 再发一次：确保首帧后组合出来的子树也收到
        repeat(scroll) { rule.onRoot().performTouchInput { swipeUp() }; rule.waitForIdle() }
        repeat(3) { rule.waitForIdle(); Thread.sleep(300) }
        rule.onRoot().captureRoboImage(File(dir, "$name.png").absolutePath)
    }

    /** 系统栏位置的半透明色带（只画、不拦截点击）。 */
    @Composable
    private fun BarsOverlay(nav: Nav) {
        val navH = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val statusH = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val imeH = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
        val d = LocalDensity.current
        Canvas(Modifier.fillMaxSize()) {
            if (imeH > navH) {
                val h = with(d) { imeH.toPx() }
                drawRect(Color(0x597B3FE4), Offset(0f, size.height - h), Size(size.width, h))
            }
            val n = with(d) { navH.toPx() }
            drawRect(Color(0x66FF1E1E), Offset(0f, size.height - n), Size(size.width, n))
            drawRect(Color(0x4D1E64FF), size = Size(size.width, with(d) { statusH.toPx() }))
        }
        Box(Modifier.fillMaxSize()) {
            Text(
                "${nav.label} · 读到 nav=${navH.value.toInt()}dp status=${statusH.value.toInt()}dp" +
                    if (imeH > 0.dp) " ime=${imeH.value.toInt()}dp" else "",
                color = Color(0xFFB00020), fontSize = 9.sp,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 2.dp, end = 6.dp),
            )
        }
    }

    // —— 假网页：白底 + 内容块 + 网站自己的 position:fixed 底栏（橙色「加入购物车 / 立即购买」） ——
    private fun DrawScope.drawPage(r: Size, withFixedBar: Boolean) {
        val d = density
        drawRect(Color.White, size = r)
        drawRect(Color(0xFF24292E), size = Size(r.width, 52 * d))
        for (i in 0 until 6) {
            drawRoundRect(Color(0xFFECEFF4), Offset(20 * d, (150 + i * 44) * d), Size(r.width - 40 * d, 30 * d), CornerRadius(8 * d))
        }
        drawRoundRect(
            Brush.linearGradient(listOf(Color(0xFF2E5C78), Color(0xFF7DB9B0))),
            Offset(20 * d, r.height - 330 * d), Size(r.width - 40 * d, 230 * d), CornerRadius(14 * d),
        )
        if (withFixedBar) drawRect(Color(0xFFFF7A1A), Offset(0f, r.height - 60 * d), Size(r.width, 60 * d))
    }

    private fun blurredPage(w: Int, h: Int, density: Float): ImageBitmap {
        val img = ImageBitmap((w / BACKDROP_DOWNSCALE).coerceAtLeast(1), (h / BACKDROP_DOWNSCALE).coerceAtLeast(1))
        CanvasDrawScope().draw(Density(density / BACKDROP_DOWNSCALE), LayoutDirection.Ltr, GCanvas(img),
            Size(img.width.toFloat(), img.height.toFloat())) { drawPage(size, withFixedBar = true) }
        return blurInPlace(img)
    }

    @Composable
    private fun BoxScope.FakePage(input: Boolean = false) {
        Canvas(Modifier.fillMaxSize()) { drawPage(size, withFixedBar = false) }
        Column(Modifier.padding(start = 20.dp, top = 70.dp)) {
            Text("商品详情示例页", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1F2430))
            Text("底部橙色条 = 网站自己的 position:fixed 底栏", fontSize = 13.sp, color = Color(0xFF4B5563))
        }
        // 网站的固定底栏：必须完整显示在我们的工具栏上方，按钮可点
        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(60.dp).background(Color(0xFFFF7A1A))
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (input) {
                Box(Modifier.weight(1f).height(40.dp).background(Color.White, RoundedCornerShape(10.dp)).padding(start = 12.dp),
                    contentAlignment = Alignment.CenterStart) { Text("网页里的输入框（键盘已弹出）", color = Color(0xFF6B7280), fontSize = 14.sp) }
                PageButton("发送")
            } else {
                PageButton("加入购物车", Modifier.weight(1f))
                PageButton("立即购买", Modifier.weight(1f))
            }
        }
    }

    @Composable
    private fun PageButton(text: String, modifier: Modifier = Modifier) {
        Box(modifier.height(40.dp).background(Color(0xFFB34700), RoundedCornerShape(20.dp)).padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center) { Text(text, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
    }

    @Composable
    private fun Capsule(atTop: Boolean = false) {
        val st = CapsuleState("example.com", Security.SECURE, false, canBack = true, canForward = true, canShare = true,
            tabCount = 4, homeSelected = false, isIncognito = false)
        val ac = CapsuleActions(noop, noop, noop, noop, noop, noop, noop, noop, noop)
        // 0.2.9：工具栏在顶部时是一行的紧凑工具栏
        if (atTop) com.seleneling.browser.ui.chrome.TopCompactToolbar(st, ac, tint = null)
        else BottomCapsule(st, ac, tint = null, atTop = false)
    }

    /** 与 BrowserScreen 相同的 WebChromeScaffold 用法，只是网页换成 Compose 画的假页面。 */
    @Composable
    private fun WebScene(
        glass: Boolean,
        atTop: Boolean = false,
        collapsed: Boolean = false,
        pageKeyboard: Boolean = false,
        find: Boolean = false,
        editing: Boolean = false,
        menu: Boolean = false,
    ) {
        var root by remember { mutableStateOf(Size.Zero) }
        var pageRect by remember { mutableStateOf<Rect?>(null) }
        val density = LocalDensity.current.density
        val snapshot = remember(pageRect) {
            pageRect?.takeIf { it.width > 0f }?.let { r -> WebSnapshot(blurredPage(r.width.toInt(), r.height.toInt(), density), r.topLeft, r.size) }
        }
        val base = LyBackground
        val backdrop = if (glass && snapshot != null) webBackdrop(snapshot, base) else null
        ProvideGlass(glass, backdrop, root) {
            Box(Modifier.fillMaxSize().background(base).onSizeChanged { root = it.toSize() }) {
                WebChromeScaffold(
                    atTop = atTop, webVisible = true,
                    collapse = if (collapsed) 1f else 0f, reserveCollapsed = collapsed,
                    pageKeyboard = pageKeyboard, showChrome = !editing,
                    stripFill = { r, _, _ -> if (backdrop != null) backdrop.draw(this, r) else drawRect(base, size = r) },
                    onPagePositioned = { pageRect = it.boundsInRoot() },
                    page = { FakePage(input = pageKeyboard) },
                    chrome = { Capsule(atTop) },
                    collapsedChrome = { CollapsedCapsule("example.com", Security.SECURE, {}) },
                    bottomAccessory = if (find) {
                        { FindBar("落月", 3, 1, {}, {}, {}, {}) }
                    } else {
                        null
                    },
                    overlay = {
                        if (editing) {
                            val history = listOf(HistoryEntry("https://example.com/docs", "落月 docs", 1, 2))
                            val bm = listOf(Bookmark(9, "落月开发文档", "https://dev.example.com"))
                            EditingPanel(
                                atTop = atTop, baseColor = base,
                                modifier = Modifier.align(if (atTop) Alignment.TopCenter else Alignment.BottomCenter),
                                suggestions = { SuggestionCard("落月", SuggestionEngine.suggest("落月", history, bm), onPick = {}) },
                                capsule = { EditingCapsule(TextFieldValue("落月"), false, {}, {}, {}) },
                            )
                        }
                    },
                )
                if (menu) MainMenuSheet(
                    mainMenuCells(
                        MainMenuState(isIncognito = false, desktopMode = true, siteProtection = true, hasPage = true),
                        MainMenuActions(noop, noop, noop, noop, noop, noop, noop, noop, noop),
                    ),
                    onDismiss = {},
                )
            }
        }
    }

    @Composable
    private fun WallpaperFrame(glass: Boolean, content: @Composable BoxScope.() -> Unit) {
        var root by remember { mutableStateOf(Size.Zero) }
        val wallpaperGlass by rememberWallpaperBackdrop(mist, null, root)
        ProvideGlass(glass, wallpaperGlass, root) {
            Box(Modifier.fillMaxSize().background(LyBackground).onSizeChanged { root = it.toSize() }) {
                WallpaperLayer(mist, null, Modifier.fillMaxSize())
                content()
            }
        }
    }

    private fun demoTabs(): List<BrowserTab> = listOf(
        BrowserTab("t1", "https://example.com/", "页面标题示例", false).apply { showHome = false },
        BrowserTab("t2", "https://www.zhihu.com/", "知乎", false).apply { showHome = false },
        BrowserTab("t3", "https://github.com/luoyue/browser", "GitHub", false).apply { showHome = false },
        BrowserTab("t4", "", "", false),
        BrowserTab("t5", "https://sspai.com/", "少数派", false).apply { showHome = false },
    )

    private fun demoScripts(): List<InstalledScript> = (1..7).map { i ->
        val src = "// ==UserScript==\n// @name 示例脚本 $i\n// @match https://site$i.example/*\n// @description 第 $i 个脚本\n// ==/UserScript==\n"
        InstalledScript("s$i", src, UserScriptParser.parse(src), enabled = i % 2 == 1)
    }

    private val bookmarks = favorites + (1..14).map { Bookmark(200L + it, "书签示例 $it", "https://site$it.example.com") }

    // ——————————————————— 网页 + 工具栏 ———————————————————
    @Test fun s80() = insetShot("80-insets-3button-browse", Nav.THREE_BUTTON) { WebScene(glass = false) }
    @Test fun s81() = insetShot("81-insets-3button-glass-browse", Nav.THREE_BUTTON) { WebScene(glass = true) }
    @Test fun s82() = insetShot("82-insets-gesture-browse", Nav.GESTURE) { WebScene(glass = false) }
    @Test fun s83() = insetShot("83-insets-gesture-glass-browse", Nav.GESTURE) { WebScene(glass = true) }
    @Test fun s84() = insetShot("84-insets-3button-collapsed", Nav.THREE_BUTTON) { WebScene(glass = false, collapsed = true) }
    @Test fun s85() = insetShot("85-insets-gesture-glass-collapsed", Nav.GESTURE) { WebScene(glass = true, collapsed = true) }
    @Test fun s86() = insetShot("86-insets-3button-top-toolbar", Nav.THREE_BUTTON) { WebScene(glass = false, atTop = true) }
    @Test fun s87() = insetShot("87-insets-3button-glass-top-toolbar", Nav.THREE_BUTTON) { WebScene(glass = true, atTop = true) }
    @Test fun s88() = insetShot("88-insets-3button-find", Nav.THREE_BUTTON, imeDp = 300) { WebScene(glass = false, find = true) }
    @Test fun s89() = insetShot("89-insets-3button-page-keyboard", Nav.THREE_BUTTON, imeDp = 300) { WebScene(glass = false, pageKeyboard = true) }
    @Test fun s90() = insetShot("90-insets-3button-editing", Nav.THREE_BUTTON, imeDp = 300) { WebScene(glass = true, editing = true) }
    @Test fun s91() = insetShot("91-insets-3button-menu", Nav.THREE_BUTTON) { WebScene(glass = false, menu = true) }
    @Test fun s92() = insetShot("92-insets-gesture-glass-menu", Nav.GESTURE) { WebScene(glass = true, menu = true) }

    // ——————————————————— 其它页面 ———————————————————
    @Test fun s93() = insetShot("93-insets-3button-hub", Nav.THREE_BUTTON) {
        // 快捷中心：卡片区的底部留白 = 工具栏实际占位（与 BrowserScreen 一致，由 WebChromeScaffold 量出来）
        WallpaperFrame(glass = true) {
            WebChromeScaffold(
                atTop = false, webVisible = false, collapse = 0f, reserveCollapsed = false, pageKeyboard = false, showChrome = true,
                stripFill = { _, _, _ -> }, page = {},
                middle = { _, chromeBottom -> QuickHubScreen(true, {}, {}, PaddingValues(bottom = chromeBottom + 8.dp)) },
                chrome = {
                    BottomCapsule(
                        CapsuleState("", Security.NONE, false, false, false, false, 4, homeSelected = true, isIncognito = false),
                        CapsuleActions(noop, noop, noop, noop, noop, noop, noop, noop, noop), tint = null,
                    )
                },
            )
        }
    }
    @Test fun s94() = insetShot("94-insets-3button-bookmarks", Nav.THREE_BUTTON, scroll = 3) {
        Box(Modifier.fillMaxSize().background(LyBackground)) { BookmarksPage(bookmarks, {}, {}, {}, {}) }
    }
    @Test fun s95() = insetShot("95-insets-3button-settings", Nav.THREE_BUTTON, scroll = 3) {
        Box(Modifier.fillMaxSize().background(LyBackground)) {
            SettingsScreen(BrowserSettings(), "晨雾", false, SettingsActions({}, {}, {}, {}, {}))
        }
    }
    @Test fun s96() = insetShot("96-insets-3button-tab-overview", Nav.THREE_BUTTON) {
        Box(Modifier.fillMaxSize().background(LyBackground)) { TabOverview(demoTabs(), "t1", false, {}, {}, {}, {}, {}) }
    }
    @Test fun s97() = insetShot("97-insets-3button-script-manager-undo", Nav.THREE_BUTTON, scroll = 3) {
        Box(Modifier.fillMaxSize().background(LyBackground)) {
            ScriptListScreen(demoScripts(), BrowserSettings(), true, {}, {}, { _, _ -> }, {}, {}, {}, {})
            UndoBar("已删除「示例脚本 8」", key = 1, onUndo = {}, onTimeout = {},
                modifier = Modifier.align(Alignment.BottomCenter), progressOverride = 0.6f)
        }
    }
    @Test fun s98() = insetShot("98-insets-3button-wallpaper-preview", Nav.THREE_BUTTON) {
        WallpaperFrame(glass = false) { WallpaperPreviewScreen(mist, favorites, {}, {}) }
    }
    @Test fun s99() = insetShot("99-insets-gesture-glass-undo", Nav.GESTURE) {
        WallpaperFrame(glass = true) {
            ScriptListScreen(demoScripts(), BrowserSettings(liquidGlass = true), true, {}, {}, { _, _ -> }, {}, {}, {}, {})
            UndoBar("已删除「示例脚本 8」", key = 1, onUndo = {}, onTimeout = {},
                modifier = Modifier.align(Alignment.BottomCenter), progressOverride = 0.6f)
        }
    }
}
