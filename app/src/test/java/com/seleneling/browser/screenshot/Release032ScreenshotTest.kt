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

/**
 * 0.3.2 渲染截图（170+）：透明灵动工具栏 / 脚本安装面板 / 下载提示 / 下载列表 / 大脚本进度。
 * 「玻璃」= 浅色主题 + 液态玻璃（壁纸背景源），与设计稿 v4 的 -glass 对照。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xxhdpi")
class Release032ScreenshotTest {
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

    // ======================= 170：透明灵动工具栏 =======================

    @Composable
    private fun TransparentToolbarScene(theme: Theme, header: Color) {
        var root by remember { mutableStateOf(Size.Zero) }
        val density = LocalDensity.current
        val holes = listOf(IslandRect(hole.left * density.density, hole.top * density.density, hole.right * density.density, hole.bottom * density.density))
        val topInset = with(density) { topBarInset().toPx() }
        val reserve = if (root.width > 0f) with(density) { IslandLayout.reserve(root.width, topInset, holes, density.density, IslandTuning.AUTO).toDp() } else 0.dp
        // 截图里网站头部是纯色：采样结果 = 头部颜色的亮度（真机由 IslandLuminanceSampler 从 WebView 采）
        val lum = IslandTransparent.relativeLuminance(header)
        Box(Modifier.fillMaxSize().onSizeChanged { root = it.toSize() }) {
            WebChromeScaffold(
                atTop = true, webVisible = true, collapse = 1f, reserveCollapsed = true, pageKeyboard = false, showChrome = true,
                stripFill = { r, top, _ -> drawRect(if (theme.dark) Color(0xFF16181E) else Color.White, size = r); drawRect(IslandTransparent.BandFill, size = Size(r.width, top)) },
                page = { FakePage(theme.dark, header) },
                chrome = { DynamicToolbarExpanded(state("github.com"), actions, cameraBand = reserve) },
                collapsedChrome = {
                    DynamicToolbarPill("https://github.com/luoyue", Security.SECURE, null, holes, topInset, IslandPosition.FOLLOW_CAMERA,
                        IslandActions(noop, noop, noop, noop))
                },
                islandReserve = reserve,
                islandEdgeToEdge = true,
            )
        }
    }

    private val headers = mapOf(
        Theme.LIGHT to listOf(Color(0xFFFFFFFF), Color(0xFF2D5FA0)),
        Theme.DARK to listOf(Color(0xFFE8ECF2), Color(0xFF16181E)),
        Theme.GLASS to listOf(Color(0xFFFAF0EC), Color(0xFF3C2850)),
    )

    private fun toolbarShot(theme: Theme, lightHeader: Boolean) {
        val color = headers.getValue(theme)[if (lightHeader) 0 else 1]
        shot("170-v032-toolbar-transparent-${theme.tag}-${if (lightHeader) "light-page" else "dark-page"}-渲染截图", theme, statusHidden = true, withHole = true) {
            TransparentToolbarScene(theme, color)
        }
    }
    @Test fun t170a() = toolbarShot(Theme.LIGHT, true)
    @Test fun t170b() = toolbarShot(Theme.LIGHT, false)
    @Test fun t170c() = toolbarShot(Theme.DARK, true)
    @Test fun t170d() = toolbarShot(Theme.DARK, false)
    @Test fun t170e() = toolbarShot(Theme.GLASS, true)
    @Test fun t170f() = toolbarShot(Theme.GLASS, false)

    // ======================= 171：脚本安装面板 =======================

    private val metaSrc = "// ==UserScript==\n// @name 网页净化助手\n// @namespace https://moonlight.dev\n// @version 2.5.1\n// @author moonlight-dev\n" +
        "// @description 去除广告与悬浮窗，优化阅读排版\n// @match https://*.zhihu.com/*\n// @match https://*.bilibili.com/*\n// @match https://github.com/*\n" +
        "// @match https://www.douban.com/*\n// @match https://weibo.com/*\n// @match https://www.jianshu.com/*\n// @grant GM_xmlhttpRequest\n// @grant GM_setValue\n// ==/UserScript==\n"
    private val meta = UserScriptParser.parse(metaSrc)

    /** 与 ModalBottomSheet 同样的外观（同一个内容组件、同样的底色 / 圆角 / 把手），画在同一张图里便于截图。 */
    @Composable
    private fun SheetScene(theme: Theme, ui: ScriptInstallUi) {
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
                Box(Modifier.padding(top = 8.dp, bottom = 14.dp).size(width = 40.dp, height = 4.dp).background(LySheetColors.stroke(style), RoundedCornerShape(2.dp)))
                ScriptInstallPanelContent(ui, {}, {})
            }
        }
    }

    private val url = "https://greasyfork.org/scripts/2026/code/web-cleaner.user.js"
    private val newUi = ScriptInstallUi(url, meta, 1_887_437, 1_887_437, ready = true)
    private val updateUi = newUi.copy(existingVersion = "2.4.0", isUpdate = true)
    private val parsingUi = ScriptInstallUi("https://greasyfork.org/scripts/9/code/big-userscript.user.js", null, (3.2 * 1048576).toLong(), (7.6 * 1048576).toLong())

    private val httpUi = ScriptInstallUi("http://scripts.example.org/web-cleaner.user.js", meta, 1_887_437, 1_887_437, ready = true)

    @Test fun s171j() = shot("171-v032-script-install-http-warning-light-渲染截图", Theme.LIGHT) { SheetScene(Theme.LIGHT, httpUi) }
    @Test fun s171k() = shot("171-v032-script-install-http-warning-dark-渲染截图", Theme.DARK) { SheetScene(Theme.DARK, httpUi) }
    @Test fun s171l() = shot("171-v032-script-install-http-warning-glass-渲染截图", Theme.GLASS) { SheetScene(Theme.GLASS, httpUi) }

    private val homeFavorites = listOf(
        com.seleneling.browser.data.Bookmark(1, "知乎", "https://www.zhihu.com/", isFavorite = true, tileColor = 0xFF0A84D0),
        com.seleneling.browser.data.Bookmark(2, "GitHub", "https://github.com/", isFavorite = true, tileColor = 0xFF24292F),
        com.seleneling.browser.data.Bookmark(3, "哔哩哔哩", "https://www.bilibili.com/", isFavorite = true, tileColor = 0xFFFB7299),
        com.seleneling.browser.data.Bookmark(4, "微博", "https://weibo.com/", isFavorite = true, tileColor = 0xFFE6312E),
    )

    /** 175：深色玻璃主题 + 浅色壁纸（晨雾）主页，搜索框 #1C1F28 80% 底 + 白 72% 提示字。 */
    @Test fun h175() = shot("175-v032-home-darkglass-light-wallpaper-渲染截图", Theme.DARK_GLASS) {
        Box(Modifier.fillMaxSize()) {
            com.seleneling.browser.ui.home.FavoritesHome(
                homeFavorites, false, true, {},
                androidx.compose.foundation.layout.PaddingValues(top = 40.dp, bottom = 120.dp),
            )
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = floatingBottomInset() + 8.dp)) {
                BottomCapsule(
                    CapsuleState("", Security.NONE, false, canBack = false, canForward = false, canShare = false, tabCount = 4, homeSelected = true, isIncognito = false),
                    actions, tint = null, atTop = false,
                )
            }
        }
    }

    @Test fun s171a() = shot("171-v032-script-install-new-light-渲染截图", Theme.LIGHT) { SheetScene(Theme.LIGHT, newUi) }
    @Test fun s171b() = shot("171-v032-script-install-new-dark-渲染截图", Theme.DARK) { SheetScene(Theme.DARK, newUi) }
    @Test fun s171c() = shot("171-v032-script-install-new-glass-渲染截图", Theme.GLASS) { SheetScene(Theme.GLASS, newUi) }
    @Test fun s171d() = shot("171-v032-script-install-update-light-渲染截图", Theme.LIGHT) { SheetScene(Theme.LIGHT, updateUi) }
    @Test fun s171e() = shot("171-v032-script-install-update-dark-渲染截图", Theme.DARK) { SheetScene(Theme.DARK, updateUi) }
    @Test fun s171f() = shot("171-v032-script-install-update-glass-渲染截图", Theme.GLASS) { SheetScene(Theme.GLASS, updateUi) }
    @Test fun s171g() = shot("171-v032-script-parsing-large-light-渲染截图", Theme.LIGHT) { SheetScene(Theme.LIGHT, parsingUi) }
    @Test fun s171h() = shot("171-v032-script-parsing-large-dark-渲染截图", Theme.DARK) { SheetScene(Theme.DARK, parsingUi) }
    @Test fun s171i() = shot("171-v032-script-parsing-large-glass-渲染截图", Theme.GLASS) { SheetScene(Theme.GLASS, parsingUi) }

    // ======================= 172：下载提示 =======================

    private fun state(host: String) = CapsuleState(host, Security.SECURE, false, canBack = true, canForward = false, canShare = true, tabCount = 4, homeSelected = false, isIncognito = false)
    private val actions = CapsuleActions(noop, noop, noop, noop, noop, noop, noop, noop, noop)

    private val zip = DownloadItem("d1", "https://github.com/luoyue/releases/v0.3.2.zip", "落月浏览器-v0.3.2-源码-full-package.zip", "application/zip",
        totalBytes = 13_002_342, createdAtEpochMs = 0)

    @Composable
    private fun PromptScene(theme: Theme, ui: DownloadPromptUi) {
        Box(Modifier.fillMaxSize()) {
            FakePage(theme.dark, translucent = theme.glass)
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = floatingBottomInset() + 8.dp)) {
                DownloadPromptBar(ui, {}, {}, Modifier.padding(horizontal = 12.dp))
                Spacer(Modifier.height(12.dp))
                BottomCapsule(state("github.com"), actions, tint = null, atTop = false)
            }
        }
    }

    private fun promptShot(theme: Theme, kind: DownloadPromptKind) {
        val item = when (kind) {
            DownloadPromptKind.STARTED -> zip
            DownloadPromptKind.COMPLETED -> zip.copy(status = DownloadStatus.COMPLETED, downloadedBytes = 13_002_342)
            DownloadPromptKind.FAILED -> zip.copy(fileName = "report-2026-11.pdf", status = DownloadStatus.FAILED, httpStatus = 403, failureReason = "服务器返回 403 · 服务器拒绝访问")
        }
        shot("172-v032-download-prompt-${kind.name.lowercase()}-${theme.tag}-渲染截图", theme) { PromptScene(theme, DownloadPromptUi.from(kind, item)) }
    }
    @Test fun p172a() = promptShot(Theme.LIGHT, DownloadPromptKind.STARTED)
    @Test fun p172b() = promptShot(Theme.LIGHT, DownloadPromptKind.COMPLETED)
    @Test fun p172c() = promptShot(Theme.LIGHT, DownloadPromptKind.FAILED)
    @Test fun p172d() = promptShot(Theme.DARK, DownloadPromptKind.STARTED)
    @Test fun p172e() = promptShot(Theme.DARK, DownloadPromptKind.COMPLETED)
    @Test fun p172f() = promptShot(Theme.DARK, DownloadPromptKind.FAILED)
    @Test fun p172g() = promptShot(Theme.GLASS, DownloadPromptKind.STARTED)
    @Test fun p172h() = promptShot(Theme.GLASS, DownloadPromptKind.COMPLETED)
    @Test fun p172i() = promptShot(Theme.GLASS, DownloadPromptKind.FAILED)
    /** 未知大小：「大小未知 · 点击查看下载」。 */
    @Test fun p172j() = shot("172-v032-download-prompt-started-unknown-size-light-渲染截图", Theme.LIGHT) {
        PromptScene(Theme.LIGHT, DownloadPromptUi.from(DownloadPromptKind.STARTED, zip.copy(fileName = "dataset-export.csv", totalBytes = null)))
    }

    // ======================= 173：下载列表 =======================

    private val list = listOf(
        DownloadItem("a", "https://x.test/a", "落月浏览器-v0.3.2.apk", "application/vnd.android.package-archive", totalBytes = 21_000_000,
            downloadedBytes = 8_600_000, status = DownloadStatus.RUNNING, createdAtEpochMs = 5),
        DownloadItem("b", "https://x.test/b", "dataset-export.csv", "text/csv", totalBytes = null, downloadedBytes = 3_400_000,
            status = DownloadStatus.RUNNING, createdAtEpochMs = 4),
        DownloadItem("c", "https://x.test/c", "落月浏览器-v0.3.2-源码.zip", "application/zip", totalBytes = 13_002_342, downloadedBytes = 13_002_342,
            status = DownloadStatus.COMPLETED, localUri = "content://media/external/downloads/12", createdAtEpochMs = 3),
        DownloadItem("d", "https://x.test/d", "report-2026-11.pdf", "application/pdf", totalBytes = 880_000, downloadedBytes = 0,
            status = DownloadStatus.FAILED, failureReason = "服务器返回 403 · 服务器拒绝访问（可能需要登录或防盗链）", httpStatus = 403, createdAtEpochMs = 2),
        DownloadItem("e", "https://x.test/e", "video-1080p.mp4", "video/mp4", totalBytes = 300_000_000, downloadedBytes = 41_000_000,
            status = DownloadStatus.FAILED, failureReason = "连接超时（SocketTimeoutException）", createdAtEpochMs = 1),
    )
    @Test fun l173a() = shot("173-v032-downloads-list-light-渲染截图", Theme.LIGHT) { DownloadsPage(list, {}, autoRefresh = false) }
    @Test fun l173b() = shot("173-v032-downloads-list-dark-渲染截图", Theme.DARK) { DownloadsPage(list, {}, autoRefresh = false) }

    // ======================= 174：大脚本下载中（元数据已到、正文还在下） =======================

    private val bigUi = ScriptInstallUi("https://greasyfork.org/scripts/9/code/big-userscript.user.js",
        UserScriptParser.parse(metaSrc.replace("网页净化助手", "超大离线词典脚本").replace("2.5.1", "3.0.0")),
        (8.4 * 1048576).toLong(), (20.0 * 1048576).toLong())
    @Test fun b174a() = shot("174-v032-large-script-downloading-light-渲染截图", Theme.LIGHT) { SheetScene(Theme.LIGHT, bigUi) }
    @Test fun b174b() = shot("174-v032-large-script-downloading-dark-渲染截图", Theme.DARK) { SheetScene(Theme.DARK, bigUi) }
    @Test fun b174c() = shot("174-v032-large-script-ready-20mb-light-渲染截图", Theme.LIGHT) {
        SheetScene(Theme.LIGHT, bigUi.copy(readBytes = (20.0 * 1048576).toLong(), ready = true))
    }
}

@Suppress("unused") private val keepArrangement = Arrangement.Center
@Suppress("unused") private val keepRow: @Composable () -> Unit = { Row {} }
@Suppress("unused") private val keepWidth = Modifier.width(1.dp)
