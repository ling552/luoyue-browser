package com.seleneling.browser.screenshot

import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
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
import com.seleneling.browser.data.Suggestion
import com.seleneling.browser.data.SuggestionKind
import com.seleneling.browser.scan.ScanClassifier
import com.seleneling.browser.search.QuickSwitch
import com.seleneling.browser.settings.BrowserSettings
import com.seleneling.browser.settings.SearchEngine
import com.seleneling.browser.settings.IslandTuning
import com.seleneling.browser.tab.PersistedTab
import com.seleneling.browser.tab.PersistedTabs
import com.seleneling.browser.tab.RestoreCountdown
import com.seleneling.browser.ui.chrome.CapsuleActions
import com.seleneling.browser.ui.chrome.CapsuleState
import com.seleneling.browser.ui.chrome.DynamicToolbarEditing
import com.seleneling.browser.ui.chrome.DynamicToolbarExpanded
import com.seleneling.browser.ui.chrome.EditingPanel
import com.seleneling.browser.ui.chrome.IslandLayout
import com.seleneling.browser.ui.chrome.IslandRect
import com.seleneling.browser.ui.chrome.Security
import com.seleneling.browser.ui.chrome.SuggestionCard
import com.seleneling.browser.ui.chrome.WebChromeScaffold
import com.seleneling.browser.ui.components.topBarInset
import com.seleneling.browser.ui.contextmenu.RestoreAskCard
import com.seleneling.browser.ui.glass.ProvideGlass
import com.seleneling.browser.ui.glass.WallpaperLayer
import com.seleneling.browser.ui.glass.rememberWallpaperBackdrop
import com.seleneling.browser.ui.home.FavoritesHome
import com.seleneling.browser.ui.scan.ScanScreen
import com.seleneling.browser.ui.settings.LocalPreviewCutouts
import com.seleneling.browser.ui.settings.SettingsActions
import com.seleneling.browser.ui.settings.SettingsScreen
import com.seleneling.browser.ui.settings.SettingsSubPage
import com.seleneling.browser.ui.theme.LuoyueTheme
import com.seleneling.browser.ui.theme.LyBackground
import com.seleneling.browser.ui.theme.LyWindowBackground
import com.seleneling.browser.wallpaper.WallpaperChoice
import com.seleneling.browser.wallpaper.WallpaperPresets
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * 0.3.8 设计稿 46 / 46b / 47 / 48 / 48b / 49，浅色 / 深色 / 玻璃各一张。
 * 写入 design-mocks/impl-screenshots/230-v038-*-渲染截图.png。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xxhdpi")
class Release038ScreenshotTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val dir = File(System.getProperty("screenshot.dir") ?: "build/impl-screenshots").apply { mkdirs() }
    private val mist = WallpaperChoice.Preset(WallpaperPresets.all.first())
    private val noopSettings = SettingsActions({}, {}, {}, {}, {})
    private val noop = {}
    private val actions = CapsuleActions(noop, noop, noop, noop, noop, noop, noop, noop, noop)
    // 设计稿 46/48/49 以百度为当前引擎、出厂列表百度在前；显式指定，不依赖 BrowserSettings() 现已改为必应缺省。
    private val settings = BrowserSettings(
        searchEngine = SearchEngine.BAIDU,
        quickSwitchEngines = QuickSwitch.FACTORY,
    )
    @Composable
    private fun chipLayoutFor(root: Size, cutout: IslandRect?): QuickSwitch.Layout {
        val density = LocalDensity.current
        val sides = if (root.width <= 0f) QuickSwitch.SideSlots(3, 3)
        else QuickSwitch.sideSlotsFromWindow(root.width, density.density, cutout?.left, cutout?.right)
        return QuickSwitch.layout(settings.quickSwitchEngines, settings.searchEngine, sides)
    }
    /** 居中 20dp 圆孔，与既有灵动工具栏截图一致。 */
    private val holeDp = IslandRect(393f / 2 - 10, 8f, 393f / 2 + 10, 28f)

    private enum class Theme(val tag: String, val dark: Boolean, val glass: Boolean) {
        LIGHT("light", false, false), DARK("dark", true, false), GLASS("glass", false, true),
    }

    private fun applyInsets(statusHidden: Boolean, withHole: Boolean) {
        rule.activityRule.scenario.onActivity { a ->
            WindowCompat.setDecorFitsSystemWindows(a.window, false)
            val d = a.resources.displayMetrics.density
            fun px(v: Float) = (v * d).toInt()
            val status = if (statusHidden) 0 else 24
            val b = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, px(status.toFloat()), 0, 0))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, px(20f)))
                .setInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, px(20f)))
                .setInsets(WindowInsetsCompat.Type.mandatorySystemGestures(), Insets.of(0, px(status.toFloat()), 0, px(20f)))
                .setInsets(WindowInsetsCompat.Type.systemGestures(), Insets.of(px(16f), px(status.toFloat()), px(16f), px(32f)))
            if (withHole) {
                val r = holeDp
                val rect = android.graphics.Rect(px(r.left), px(r.top), px(r.right), px(r.bottom))
                b.setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.of(0, px(38f), 0, 0))
                b.setDisplayCutout(DisplayCutoutCompat(android.graphics.Rect(0, px(38f), 0, 0), listOf(rect)))
            }
            ViewCompat.dispatchApplyWindowInsets(a.window.decorView, b.build())
            a.findViewById<ViewGroup>(android.R.id.content)?.setPadding(0, 0, 0, 0)
        }
    }

    private fun shot(
        name: String,
        theme: Theme,
        statusHidden: Boolean = false,
        withHole: Boolean = false,
        content: @Composable (holesPx: List<IslandRect>) -> Unit,
    ) {
        rule.activityRule.scenario.onActivity { a ->
            WindowCompat.setDecorFitsSystemWindows(a.window, false)
            LyWindowBackground.apply(a.window, theme.dark)
        }
        rule.setContent {
            val d = LocalDensity.current.density
            val holes = if (withHole) listOf(IslandRect(holeDp.left * d, holeDp.top * d, holeDp.right * d, holeDp.bottom * d)) else emptyList()
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(baseDensity.density, 1f)) {
                LuoyueTheme(dark = theme.dark) {
                    var root by remember { mutableStateOf(Size.Zero) }
                    val wallpaperGlass by rememberWallpaperBackdrop(mist, null, root)
                    ProvideGlass(theme.glass, if (theme.glass) wallpaperGlass else null, root) {
                        Box(Modifier.fillMaxSize().background(LyBackground).onSizeChanged { root = it.toSize() }) {
                            if (theme.glass) WallpaperLayer(mist, null, Modifier.fillMaxSize())
                            content(holes)
                            if (!statusHidden) StatusBar(theme.dark)
                            if (withHole) {
                                Canvas(Modifier.fillMaxSize()) {
                                    holes.map { IslandLayout.normalizeHole(it, d) }.forEach {
                                        drawCircle(Color.Black, it.width / 2, Offset(it.centerX, it.centerY))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        applyInsets(statusHidden, withHole)
        repeat(3) { rule.waitForIdle(); Thread.sleep(250) }
        applyInsets(statusHidden, withHole)
        repeat(3) { rule.waitForIdle(); Thread.sleep(250) }
        rule.waitForIdle()
        rule.onRoot().captureRoboImage(File(dir, "$name.png").absolutePath)
    }

    @Composable
    private fun StatusBar(dark: Boolean) {
        val ink = if (dark) Color(0xFFE8EAEE) else Color(0xFF1F2430)
        Box(Modifier.fillMaxWidth().height(24.dp).padding(horizontal = 18.dp)) {
            Text("9:41", color = ink, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterStart))
            Text("5G 100%", color = ink, fontSize = 12.sp, modifier = Modifier.align(Alignment.CenterEnd))
        }
    }

    private fun homeState() = CapsuleState(
        host = "", security = Security.NONE, loading = false,
        canBack = false, canForward = false, canShare = false,
        tabCount = 2, homeSelected = true, isIncognito = false,
    )

    private fun pageState() = CapsuleState(
        host = "baidu.com", security = Security.SECURE, loading = false,
        canBack = true, canForward = false, canShare = true,
        tabCount = 2, homeSelected = false, isIncognito = false,
    )

    @Composable
    private fun HomeIsland(theme: Theme, holes: List<IslandRect>, home: Boolean = true, pageHost: String? = null, page: @Composable () -> Unit = {}) {
        var root by remember { mutableStateOf(Size.Zero) }
        val density = LocalDensity.current
        val topInset = with(density) { topBarInset().toPx() }
        val reserve = if (root.width > 0f) with(density) {
            IslandLayout.reserve(root.width, topInset, holes, density.density, IslandTuning.AUTO).toDp()
        } else 0.dp
        val cutout = holes.firstOrNull()
        val statusDp = topBarInset()
        val st = if (home) homeState() else pageState()
        val base = LyBackground
        Box(Modifier.fillMaxSize().onSizeChanged { root = it.toSize() }) {
            WebChromeScaffold(
                atTop = true,
                webVisible = !home,
                collapse = 0f,
                reserveCollapsed = false,
                pageKeyboard = false,
                showChrome = true,
                stripFill = { r, top, _ ->
                    drawRect(base, size = r)
                    if (!theme.dark && !theme.glass) {
                        drawRect(com.seleneling.browser.ui.chrome.IslandBandLight, size = Size(r.width, top))
                    }
                },
                page = { if (!home) page() },
                middle = { chromeTop, _ ->
                    if (home) {
                        FavoritesHome(
                            FavoriteTiles.defaults, false, theme.glass, {},
                            PaddingValues(top = (chromeTop - statusDp).coerceAtLeast(0.dp) + 8.dp, bottom = 28.dp),
                        )
                    }
                },
                chrome = {
                    DynamicToolbarExpanded(
                        st, actions, cameraBand = reserve,
                        isHome = home,
                        onScan = {},
                        chipLayout = chipLayoutFor(root, cutout),
                        cutoutCenterWindowPx = cutout?.let { (it.left + it.right) / 2f },
                        cutoutWidthPx = cutout?.let { it.right - it.left } ?: 0f,
                    )
                },
                islandReserve = reserve,
            )
        }
    }

    @Composable
    private fun BaiduResults(dark: Boolean) {
        val ink = if (dark) Color(0xFFE8EAEE) else Color(0xFF1F2430)
        val bar = if (dark) Color(0xFF2A2E38) else Color(0xFFE9EAEC)
        val blue = Color(0xFFB5D4FF).copy(alpha = if (dark) 0.35f else 1f)
        Column(Modifier.fillMaxSize().background(if (dark) Color(0xFF16181E) else Color.White).padding(top = 100.dp)) {
            Box(
                Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(40.dp)
                    .background(if (dark) Color(0xFF1E2C42) else Color(0xFFF3F6FB), RoundedCornerShape(20.dp))
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text("落月浏览器 下载", color = ink, fontSize = 15.sp)
            }
            Spacer(Modifier.height(16.dp))
            repeat(5) { i ->
                Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(0.72f).height(14.dp).background(blue, RoundedCornerShape(7.dp)))
                Box(Modifier.padding(horizontal = 16.dp).fillMaxWidth(0.92f).height(10.dp).background(bar, RoundedCornerShape(5.dp)))
                Spacer(Modifier.height(6.dp))
                Box(Modifier.padding(horizontal = 16.dp).fillMaxWidth(0.64f).height(10.dp).background(bar, RoundedCornerShape(5.dp)))
                Spacer(Modifier.height(14.dp))
            }
        }
    }

    private val restoreNow = 1_795_852_800_000L
    private fun restoreState() = PersistedTabs(
        listOf(
            PersistedTab("1", "https://github.com/ling552", "GitHub"),
            PersistedTab("2", "https://www.zhihu.com/", "知乎"),
            PersistedTab("3", "https://www.bilibili.com/", "哔哩哔哩"),
            PersistedTab("4", "https://a.test/4", "四"),
            PersistedTab("5", "https://a.test/5", "五"),
            PersistedTab("6", "https://a.test/6", "六"),
        ),
        0, savedAt = 1_795_794_060_000L,
    )

    private fun countdownAt3(): RestoreCountdown {
        var now = 0L
        val c = RestoreCountdown(clock = { now })
        c.start()
        now = 2_000L
        c.tick()
        return c
    }

    private fun suggestions(): List<Suggestion> {
        val q = "落月浏览"
        fun search(full: String) = Suggestion(
            SuggestionKind.SEARCH, full, full, completion = if (full.startsWith(q) && full.length > q.length) full.substring(q.length) else "",
        )
        return listOf(
            search("落月浏览"),
            search("落月浏览器"),
            search("落月浏览器 下载"),
            search("落月浏览器 安卓"),
            search("落月浏览器 插件脚本"),
            Suggestion(SuggestionKind.HISTORY, "落月浏览器 0.3.7 更新说明", "https://github.com/luoyue", subtitle = "github.com"),
            Suggestion(SuggestionKind.BOOKMARK, "落月浏览器 · 项目主页", "https://dev.example.com", subtitle = "收藏"),
            Suggestion(SuggestionKind.OPEN_URL, "luoyue.app", "https://luoyue.app", subtitle = "打开网址"),
        )
    }

    private fun s46(theme: Theme) = shot("230-v038-46-home-scan-${theme.tag}-渲染截图", theme, statusHidden = true, withHole = true) { holes ->
        HomeIsland(theme, holes, home = true)
    }

    private fun s46b(theme: Theme) = shot("230-v038-46b-scanner-${theme.tag}-渲染截图", theme, statusHidden = false, withHole = false) {
        ScanScreen(
            hasCamera = true,
            onClose = {},
            onOpenUrl = {},
            onSearch = {},
            onCopy = {},
            preview = {
                Canvas(Modifier.fillMaxSize()) {
                    if (theme.glass) {
                        drawRect(Color(0x66000000))
                        var y = 0f
                        val h = 16.dp.toPx()
                        while (y < size.height) {
                            drawRect(Color(0x22000000), Offset(0f, y), Size(size.width, h))
                            y += h * 2
                        }
                    } else {
                        drawRect(Color(0xFF1A1C22))
                        var y = 0f
                        val h = 16.dp.toPx()
                        while (y < size.height) {
                            drawRect(Color(0xFF15171C), Offset(0f, y), Size(size.width, h))
                            y += h * 2
                        }
                    }
                }
            },
            initialVerdict = ScanClassifier.classify("https://seleneling.app/download"),
        )
    }

    private fun s47(theme: Theme) = shot("230-v038-47-restore-countdown-${theme.tag}-渲染截图", theme, statusHidden = false, withHole = false) {
        FavoritesHome(FavoriteTiles.defaults, false, theme.glass, {}, PaddingValues(bottom = 160.dp, top = 8.dp))
        Box(Modifier.fillMaxSize().padding(bottom = 24.dp), contentAlignment = Alignment.BottomCenter) {
            RestoreAskCard(
                state = restoreState(),
                rememberChoice = false,
                onRememberChange = {},
                onRestore = {},
                onSkip = {},
                now = restoreNow,
                countdown = countdownAt3(),
                autoStart = false,
            )
        }
    }

    private fun s48(theme: Theme) = shot("230-v038-48-engine-chips-${theme.tag}-渲染截图", theme, statusHidden = true, withHole = true) { holes ->
        HomeIsland(theme, holes, home = false) { BaiduResults(theme.dark) }
    }

    private fun s48b(theme: Theme) = shot("230-v038-48b-quick-engines-${theme.tag}-渲染截图", theme, statusHidden = false, withHole = false) { holes ->
        CompositionLocalProvider(LocalPreviewCutouts provides holes) {
            SettingsScreen(
                settings = settings,
                wallpaperName = "默认",
                onWallpaper = theme.glass,
                actions = noopSettings,
                initialSubPage = SettingsSubPage.QUICK_SWITCH,
            )
        }
    }

    private fun s49(theme: Theme) = shot("230-v038-49-suggestions-${theme.tag}-渲染截图", theme, statusHidden = true, withHole = true) { holes ->
        val field = TextFieldValue("落月浏览", TextRange(4))
        val density = LocalDensity.current
        var root by remember { mutableStateOf(Size.Zero) }
        val topInset = with(density) { topBarInset().toPx() }
        val reserve = if (root.width > 0f) with(density) {
            IslandLayout.reserve(root.width, topInset, holes, density.density, IslandTuning.AUTO).toDp()
        } else 0.dp
        val cutout = holes.firstOrNull()
        Box(Modifier.fillMaxSize().onSizeChanged { root = it.toSize() }) {
            FavoritesHome(FavoriteTiles.defaults, false, theme.glass, {}, PaddingValues(top = 72.dp, bottom = 28.dp))
            EditingPanel(
                atTop = true,
                baseColor = androidx.compose.ui.graphics.Color.Transparent,
                modifier = Modifier.fillMaxWidth(),
                flushTop = true,
                suggestions = { SuggestionCard("落月浏览", suggestions(), onPick = {}, onFill = {}) },
                capsule = {
                    DynamicToolbarEditing(
                        field = field, isIncognito = false,
                        onFieldChange = {}, onGo = {}, onCancel = {},
                        cameraBand = reserve,
                        chipLayout = chipLayoutFor(root, cutout),
                        cutoutCenterWindowPx = cutout?.let { (it.left + it.right) / 2f },
                        cutoutWidthPx = cutout?.let { it.right - it.left } ?: 0f,
                    )
                },
            )
        }
    }

    @Test fun s230a() = s46(Theme.LIGHT)
    @Test fun s230b() = s46(Theme.DARK)
    @Test fun s230c() = s46(Theme.GLASS)
    @Test fun s230d() = s46b(Theme.LIGHT)
    @Test fun s230e() = s46b(Theme.DARK)
    @Test fun s230f() = s46b(Theme.GLASS)
    @Test fun s230g() = s47(Theme.LIGHT)
    @Test fun s230h() = s47(Theme.DARK)
    @Test fun s230i() = s47(Theme.GLASS)
    @Test fun s230j() = s48(Theme.LIGHT)
    @Test fun s230k() = s48(Theme.DARK)
    @Test fun s230l() = s48(Theme.GLASS)
    @Test fun s230m() = s48b(Theme.LIGHT)
    @Test fun s230n() = s48b(Theme.DARK)
    @Test fun s230o() = s48b(Theme.GLASS)
    @Test fun s230p() = s49(Theme.LIGHT)
    @Test fun s230q() = s49(Theme.DARK)
    @Test fun s230r() = s49(Theme.GLASS)

    @Test fun albumGlassLetterboxIsOpaque() {
        val bmp = android.graphics.Bitmap.createBitmap(80, 80, android.graphics.Bitmap.Config.ARGB_8888)
        bmp.eraseColor(android.graphics.Color.WHITE)
        shot("check-album-glass-letterbox", Theme.GLASS, statusHidden = true, withHole = false) {
            ScanScreen(
                hasCamera = false,
                onClose = {},
                onOpenUrl = {},
                onSearch = {},
                onCopy = {},
                initialImage = bmp,
            )
        }
        val file = File(dir, "check-album-glass-letterbox.png")
        val out = android.graphics.BitmapFactory.decodeFile(file.absolutePath)
        org.junit.Assert.assertNotNull(out)
        // 取景框遮罩会在画面上叠 60% 黑，信箱在上下两端。#12141A 经遮罩后约为 (7,8,10)。
        // 若仍透出玻璃壁纸，这里会是浅色而不是近黑。
        fun channel(c: Int, shift: Int) = (c shr shift) and 0xFF
        val samples = listOf(
            out.getPixel(out.width / 2, 8),
            out.getPixel(out.width / 2, out.height - 8),
        )
        samples.forEach { c ->
            val r = channel(c, 16)
            val g = channel(c, 8)
            val b = channel(c, 0)
            org.junit.Assert.assertTrue("letterbox 0x${Integer.toHexString(c)} r=$r g=$g b=$b", r in 5..12 && g in 5..12 && b in 6..14)
        }
        file.delete()
    }

}
