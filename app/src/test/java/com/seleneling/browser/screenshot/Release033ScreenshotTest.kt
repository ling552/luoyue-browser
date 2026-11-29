package com.seleneling.browser.screenshot

import androidx.activity.ComponentActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.core.graphics.Insets
import androidx.core.view.DisplayCutoutCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.github.takahirom.roborazzi.captureRoboImage
import com.seleneling.browser.download.DownloadItem
import com.seleneling.browser.download.DownloadStatus
import com.seleneling.browser.script.UserScriptParser
import com.seleneling.browser.settings.IslandPosition
import com.seleneling.browser.settings.IslandTuning
import com.seleneling.browser.ui.chrome.BottomCapsule
import com.seleneling.browser.ui.chrome.CapsuleActions
import com.seleneling.browser.ui.chrome.CapsuleState
import com.seleneling.browser.ui.chrome.DynamicToolbarExpanded
import com.seleneling.browser.ui.chrome.DynamicToolbarPill
import com.seleneling.browser.ui.chrome.IslandActions
import com.seleneling.browser.ui.chrome.IslandLayout
import com.seleneling.browser.ui.chrome.IslandRect
import com.seleneling.browser.ui.chrome.IslandTransparent
import com.seleneling.browser.ui.chrome.Security
import com.seleneling.browser.ui.chrome.WebChromeScaffold
import com.seleneling.browser.ui.components.LySheetColors
import com.seleneling.browser.ui.components.currentCardStyle
import com.seleneling.browser.ui.components.floatingBottomInset
import com.seleneling.browser.ui.components.topBarInset
import com.seleneling.browser.ui.downloads.DownloadPromptBar
import com.seleneling.browser.ui.downloads.DownloadPromptKind
import com.seleneling.browser.ui.downloads.DownloadPromptUi
import com.seleneling.browser.ui.glass.ProvideGlass
import com.seleneling.browser.ui.glass.WallpaperLayer
import com.seleneling.browser.ui.glass.rememberWallpaperBackdrop
import com.seleneling.browser.ui.pages.DownloadsPage
import com.seleneling.browser.ui.scripts.ScriptInstallPanelContent
import com.seleneling.browser.ui.scripts.ScriptInstallUi
import com.seleneling.browser.ui.theme.LuoyueTheme
import com.seleneling.browser.ui.theme.LyBackground
import com.seleneling.browser.wallpaper.WallpaperChoice
import com.seleneling.browser.wallpaper.WallpaperPresets
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import com.seleneling.browser.ui.downloads.DownloadConfirmSheetContent
import com.seleneling.browser.ui.downloads.DownloadSheetUi
import com.seleneling.browser.ui.settings.SettingsActions
import com.seleneling.browser.ui.settings.SettingsScreen
import com.seleneling.browser.settings.BrowserSettings

/**
 * 0.3.2 渲染截图（170+）：透明灵动工具栏 / 脚本安装面板 / 下载提示 / 下载列表 / 大脚本进度。
 * 「玻璃」= 浅色主题 + 液态玻璃（壁纸背景源），与设计稿 v4 的 -glass 对照。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xxhdpi")
class Release033ScreenshotTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val dir = File(System.getProperty("screenshot.dir") ?: "build/impl-screenshots").apply { mkdirs() }
    private val mist = WallpaperChoice.Preset(WallpaperPresets.all.first())
    private val noop = {}
    private val hole = IslandRect(393f / 2 - 10, 8f, 393f / 2 + 10, 28f)

    private enum class Theme(val tag: String, val dark: Boolean, val glass: Boolean) {
        LIGHT("light", false, false), DARK("dark", true, false), GLASS("glass", false, true),
        DARK_GLASS("dark-glass", true, true)
    }

    private fun applyInsets(statusHidden: Boolean, withHole: Boolean) {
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
            if (withHole) {
                val rect = android.graphics.Rect(px(hole.left), px(hole.top), px(hole.right), px(hole.bottom))
                b.setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.of(0, px(38f), 0, 0))
                b.setDisplayCutout(DisplayCutoutCompat(android.graphics.Rect(0, px(38f), 0, 0), listOf(rect)))
            }
            ViewCompat.dispatchApplyWindowInsets(a.window.decorView, b.build())
        }
    }

    private fun shot(name: String, theme: Theme, statusHidden: Boolean = false, withHole: Boolean = false, content: @Composable () -> Unit) {
        rule.activityRule.scenario.onActivity { WindowCompat.setDecorFitsSystemWindows(it.window, false) }
        rule.setContent {
            LuoyueTheme(dark = theme.dark) {
                var root by remember { mutableStateOf(Size.Zero) }
                val wallpaperGlass by rememberWallpaperBackdrop(mist, null, root)
                ProvideGlass(theme.glass, if (theme.glass) wallpaperGlass else null, root) {
                    Box(Modifier.fillMaxSize().background(LyBackground).onSizeChanged { root = it.toSize() }) {
                        if (theme.glass) WallpaperLayer(mist, null, Modifier.fillMaxSize())
                        content()
                        if (!statusHidden) StatusBarMock(theme.dark)
                        if (withHole) {
                            val d = LocalDensity.current.density
                            Canvas(Modifier.fillMaxSize()) {
                                val h = IslandLayout.normalizeHole(IslandRect(hole.left * d, hole.top * d, hole.right * d, hole.bottom * d), d)
                                drawCircle(Color.Black, h.width / 2, Offset(h.centerX, h.centerY))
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
        rule.onRoot().captureRoboImage(File(dir, "$name.png").absolutePath)
    }

    @Composable
    private fun StatusBarMock(dark: Boolean) {
        val ink = if (dark) Color(0xFFE8EAEE) else Color(0xFF1F2430)
        Box(Modifier.fillMaxWidth().height(24.dp).padding(horizontal = 18.dp)) {
            Text("9:41", color = ink, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterStart))
            Text("5G 100%", color = ink, fontSize = 12.sp, modifier = Modifier.align(Alignment.CenterEnd))
        }
    }

    /** 网页骨架（灰条），可带一个铺到顶边的网站头部。 */
    @Composable
    private fun FakePage(dark: Boolean, header: Color? = null, headerTitle: String = "EXAMPLE   文章   归档   关于", translucent: Boolean = false) {
        val bg = when {
            translucent -> Color.White.copy(alpha = 0.55f)
            dark -> Color(0xFF16181E)
            else -> Color.White
        }
        val bar = if (dark) Color(0xFF2A2E38) else Color(0xFFE9EAEC)
        Column(Modifier.fillMaxSize().background(bg)) {
            if (header != null) {
                val ink = if (IslandTransparent.relativeLuminance(header) > 0.5f) Color(0xFF1C1E24) else Color.White
                Box(Modifier.fillMaxWidth().height(120.dp).background(header)) {
                    Text(headerTitle, color = ink, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.BottomStart).padding(start = 20.dp, bottom = 18.dp))
                }
                Spacer(Modifier.height(20.dp))
            } else Spacer(Modifier.height(72.dp))
            listOf(1f, 0.75f, 0.6f, 1f, 0.75f, 0.6f, 1f, 0.75f, 0.6f).forEach { f ->
                Box(Modifier.padding(horizontal = 20.dp, vertical = 10.dp).fillMaxWidth(f).height(16.dp).background(bar, RoundedCornerShape(8.dp)))
                Spacer(Modifier.height(10.dp))
            }
        }
    }


    // ======================= 180a：胶囊恢复底色，条带透明（露出网页顶边颜色） =======================

    @Composable
    private fun SolidPillScene(theme: Theme, header: Color) {
        var root by remember { mutableStateOf(Size.Zero) }
        val density = LocalDensity.current
        val holes = listOf(IslandRect(hole.left * density.density, hole.top * density.density, hole.right * density.density, hole.bottom * density.density))
        val topInset = with(density) { topBarInset().toPx() }
        val reserve = if (root.width > 0f) with(density) { IslandLayout.reserve(root.width, topInset, holes, density.density, IslandTuning.AUTO).toDp() } else 0.dp
        val base = if (theme.dark) Color(0xFF16181E) else Color.White
        Box(Modifier.fillMaxSize().onSizeChanged { root = it.toSize() }) {
            WebChromeScaffold(
                atTop = true, webVisible = true, collapse = 1f, reserveCollapsed = true, pageKeyboard = false, showChrome = true,
                // 真机：条带 = 网页顶边采样色（sampleTopEdgeColor）；截图里网页头部是纯色，采样结果就是头部颜色
                stripFill = { r, top, _ ->
                    drawRect(base, size = r)
                    drawRect(IslandTransparent.bandColor(header, null, base), size = Size(r.width, top))
                    drawRect(IslandTransparent.BandFill, size = Size(r.width, top))
                },
                page = { FakePage(theme.dark, header) },
                chrome = { DynamicToolbarExpanded(state("github.com"), actions, cameraBand = reserve) },
                collapsedChrome = {
                    DynamicToolbarPill("https://github.com/explore", Security.SECURE, null, holes, topInset, IslandPosition.FOLLOW_CAMERA,
                        IslandActions(noop, noop, noop, noop))
                },
                islandReserve = reserve,
                islandEdgeToEdge = IslandTransparent.EDGE_TO_EDGE,
            )
        }
    }

    private val headers = mapOf(
        Theme.LIGHT to listOf(Color(0xFFFFFFFF), Color(0xFF24292F)),
        Theme.DARK to listOf(Color(0xFFE8ECF2), Color(0xFF0D1117)),
        Theme.GLASS to listOf(Color(0xFFF6F8FA), Color(0xFF24292F)),
    )

    private fun toolbarShot(theme: Theme, lightPage: Boolean) {
        val color = headers.getValue(theme)[if (lightPage) 0 else 1]
        shot("180-v033-toolbar-pill-solid-${theme.tag}-${if (lightPage) "light-page" else "dark-page"}-渲染截图", theme, statusHidden = true, withHole = true) {
            SolidPillScene(theme, color)
        }
    }
    @Test fun t180a() = toolbarShot(Theme.LIGHT, true)
    @Test fun t180b() = toolbarShot(Theme.LIGHT, false)
    @Test fun t180c() = toolbarShot(Theme.DARK, true)
    @Test fun t180d() = toolbarShot(Theme.DARK, false)
    @Test fun t180e() = toolbarShot(Theme.GLASS, true)
    @Test fun t180f() = toolbarShot(Theme.GLASS, false)

    private fun state(host: String) = CapsuleState(host, Security.SECURE, false, canBack = true, canForward = false, canShare = true, tabCount = 4, homeSelected = false, isIncognito = false)
    private val actions = CapsuleActions(noop, noop, noop, noop, noop, noop, noop, noop, noop)

    // ======================= 180b：「下载文件？」面板 =======================

    @Composable
    private fun DownloadSheetScene(theme: Theme, ui: DownloadSheetUi, editing: Boolean = false) {
        Box(Modifier.fillMaxSize()) {
            FakePage(theme.dark, translucent = theme.glass)
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (theme.glass) 0.16f else 0.32f)))
            val style = currentCardStyle()
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(LySheetColors.container(style), RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                    .padding(bottom = floatingBottomInset()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.padding(top = 8.dp, bottom = 10.dp).size(width = 40.dp, height = 4.dp).background(LySheetColors.stroke(style), RoundedCornerShape(2.dp)))
                DownloadConfirmSheetContent(ui, {}, {}, startEditing = editing)
            }
        }
    }

    private val apk = DownloadSheetUi("OX-2.0.1-release (1).apk", "application/vnd.android.package-archive", (13.2 * 1048576).toLong(),
        "https://objects.githubusercontent.com/github-production-release-asset/OX-2.0.1-release.apk", "https://github.com/ling552/OX/releases/tag/2.0.1")
    private val apkUnknown = apk.copy(sizeBytes = null)

    @Test fun d180a() = shot("180-v033-download-sheet-apk-light-渲染截图", Theme.LIGHT) { DownloadSheetScene(Theme.LIGHT, apk) }
    @Test fun d180b() = shot("180-v033-download-sheet-apk-dark-渲染截图", Theme.DARK) { DownloadSheetScene(Theme.DARK, apk) }
    @Test fun d180c() = shot("180-v033-download-sheet-apk-glass-渲染截图", Theme.GLASS) { DownloadSheetScene(Theme.GLASS, apk) }
    @Test fun d180d() = shot("180-v033-download-sheet-unknown-size-light-渲染截图", Theme.LIGHT) { DownloadSheetScene(Theme.LIGHT, apkUnknown) }
    @Test fun d180e() = shot("180-v033-download-sheet-unknown-size-dark-渲染截图", Theme.DARK) { DownloadSheetScene(Theme.DARK, apkUnknown) }
    /** 改名状态：点文件名后变成输入框，只选中扩展名前面的部分。 */
    @Test fun d180g() = shot("180-v033-download-sheet-rename-light-渲染截图", Theme.LIGHT) { DownloadSheetScene(Theme.LIGHT, apk, editing = true) }
    @Test fun d180f() = shot("180-v033-download-sheet-unknown-size-glass-渲染截图", Theme.GLASS) { DownloadSheetScene(Theme.GLASS, apkUnknown) }

    // ======================= 180c：紧凑下载列表 =======================

    private val list = listOf(
        DownloadItem("a", "https://x.test/a", "落月浏览器-v0.3.2.apk", "application/vnd.android.package-archive", totalBytes = 21_000_000,
            downloadedBytes = 8_600_000, status = DownloadStatus.RUNNING, createdAtEpochMs = 7),
        DownloadItem("b", "https://x.test/b", "dataset-export.csv", "text/csv", totalBytes = null, downloadedBytes = 3_400_000,
            status = DownloadStatus.RUNNING, createdAtEpochMs = 6),
        DownloadItem("c", "https://x.test/c", "落月浏览器-v0.3.2-源码.zip", "application/zip", totalBytes = 13_002_342, downloadedBytes = 13_002_342,
            status = DownloadStatus.COMPLETED, localUri = "content://media/external/downloads/12", createdAtEpochMs = 5),
        DownloadItem("d", "https://x.test/d", "report-2026-11.pdf", "application/pdf", totalBytes = 880_000, downloadedBytes = 0,
            status = DownloadStatus.FAILED, failureReason = "服务器返回 403 · 服务器拒绝访问（可能需要登录或防盗链）", httpStatus = 403, createdAtEpochMs = 4),
        DownloadItem("e", "https://x.test/e", "video-1080p.mp4", "video/mp4", totalBytes = 300_000_000, downloadedBytes = 41_000_000,
            status = DownloadStatus.FAILED, failureReason = "连接超时（SocketTimeoutException）", createdAtEpochMs = 3),
        DownloadItem("f", "https://x.test/f", "OX-2.0.1-release-very-long-file-name-for-ellipsis-check.apk", "application/vnd.android.package-archive",
            totalBytes = 13_841_203, downloadedBytes = 13_841_203, status = DownloadStatus.COMPLETED, localUri = "content://media/external/downloads/13", createdAtEpochMs = 2),
        DownloadItem("g", "https://x.test/g", "wallpaper-moon.png", "image/png", totalBytes = 2_202_009, downloadedBytes = 2_202_009,
            status = DownloadStatus.COMPLETED, localUri = "content://media/external/downloads/14", createdAtEpochMs = 1),
    )
    @Test fun l180a() = shot("180-v033-downloads-compact-light-渲染截图", Theme.LIGHT) { DownloadsPage(list, {}, autoRefresh = false) }
    @Test fun l180b() = shot("180-v033-downloads-compact-dark-渲染截图", Theme.DARK) { DownloadsPage(list, {}, autoRefresh = false) }

    // ======================= 180d：设置 · 设为默认浏览器 =======================

    @Test fun s180a() = shot("180-v033-settings-default-browser-light-渲染截图", Theme.LIGHT) {
        SettingsScreen(BrowserSettings(), "无", false, SettingsActions({}, {}, {}, {}, {}), isDefaultBrowser = false)
    }
    @Test fun s180b() = shot("180-v033-settings-default-browser-held-light-渲染截图", Theme.LIGHT) {
        SettingsScreen(BrowserSettings(), "无", false, SettingsActions({}, {}, {}, {}, {}), isDefaultBrowser = true)
    }
}

@Suppress("unused") private val keepArrangement033 = Arrangement.Center
@Suppress("unused") private val keepRow033: @Composable () -> Unit = { Row {} }
@Suppress("unused") private val keepWidth033 = Modifier.width(1.dp)
