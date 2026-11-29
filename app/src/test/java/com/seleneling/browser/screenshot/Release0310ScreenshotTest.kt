package com.seleneling.browser.screenshot

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.activity.ComponentActivity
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
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.github.takahirom.roborazzi.captureRoboImage
import com.seleneling.browser.contextmenu.ContextMenus
import com.seleneling.browser.contextmenu.HitKind
import com.seleneling.browser.contextmenu.JsHit
import com.seleneling.browser.contextmenu.PageHits
import com.seleneling.browser.data.FavoriteTiles
import com.seleneling.browser.download.DownloadItem
import com.seleneling.browser.download.DownloadStatus
import com.seleneling.browser.ui.contextmenu.ContextMenuOverlay
import com.seleneling.browser.ui.glass.ProvideGlass
import com.seleneling.browser.ui.glass.WallpaperLayer
import com.seleneling.browser.ui.glass.rememberWallpaperBackdrop
import com.seleneling.browser.ui.home.BookmarkEditorDialog
import com.seleneling.browser.ui.home.BookmarkEditorRequest
import com.seleneling.browser.ui.home.ExternalAppDialog
import com.seleneling.browser.ui.home.FavoritesHome
import com.seleneling.browser.ui.pages.DownloadsPage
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
import java.util.Calendar
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xxhdpi")
class Release0310ScreenshotTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val dir = File(System.getProperty("screenshot.dir") ?: "build/impl-screenshots").apply { mkdirs() }
    private val mist = WallpaperChoice.Preset(WallpaperPresets.all.first())
    private val zone: TimeZone = TimeZone.getTimeZone("Asia/Shanghai")

    private enum class Theme(val tag: String, val dark: Boolean, val glass: Boolean) {
        LIGHT("light", false, false), DARK("dark", true, false), GLASS("glass", false, true),
    }

    private fun applyInsets() {
        rule.activityRule.scenario.onActivity { a ->
            val d = a.resources.displayMetrics.density
            fun px(v: Float) = (v * d).toInt()
            val b = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, px(24f), 0, 0))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, px(20f)))
                .setInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, px(20f)))
                .setInsets(WindowInsetsCompat.Type.mandatorySystemGestures(), Insets.of(0, px(24f), 0, px(20f)))
                .setInsets(WindowInsetsCompat.Type.systemGestures(), Insets.of(px(16f), px(24f), px(16f), px(32f)))
            ViewCompat.dispatchApplyWindowInsets(a.window.decorView, b.build())
        }
    }

    private fun shot(name: String, theme: Theme, content: @Composable () -> Unit) {
        rule.activityRule.scenario.onActivity { WindowCompat.setDecorFitsSystemWindows(it.window, false) }
        rule.setContent {
            LuoyueTheme(dark = theme.dark) {
                var root by remember { mutableStateOf(Size.Zero) }
                val wallpaperGlass by rememberWallpaperBackdrop(mist, null, root)
                ProvideGlass(theme.glass, if (theme.glass) wallpaperGlass else null, root) {
                    Box(Modifier.fillMaxSize().background(LyBackground).onSizeChanged { root = it.toSize() }) {
                        if (theme.glass) WallpaperLayer(mist, null, Modifier.fillMaxSize())
                        content()
                        StatusBar(theme.dark)
                    }
                }
            }
        }
        applyInsets()
        repeat(3) { rule.waitForIdle(); Thread.sleep(250) }
        applyInsets()
        repeat(3) { rule.waitForIdle(); Thread.sleep(250) }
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

    @Composable
    private fun FakePage(dark: Boolean, glass: Boolean = false, barColor: Color? = null) {
        val bg = when {
            glass -> Color.White.copy(alpha = 0.28f)
            dark -> Color(0xFF16181E)
            else -> Color.White
        }
        val bar = barColor ?: if (dark) Color(0xFF2A2E38) else Color(0xFFE9EAEC).copy(alpha = if (glass) 0.7f else 1f)
        Column(Modifier.fillMaxSize().background(bg)) {
            Spacer(Modifier.height(72.dp))
            listOf(1f, 0.75f, 0.6f, 1f, 0.75f, 0.6f, 1f, 0.75f, 0.6f, 1f, 0.7f).forEach { f ->
                Box(Modifier.padding(horizontal = 20.dp, vertical = 10.dp).fillMaxWidth(f).height(16.dp).background(bar, RoundedCornerShape(8.dp)))
                Spacer(Modifier.height(10.dp))
            }
        }
    }

    private fun pageBackdrop(dark: Boolean): Bitmap {
        val w = 393 * 3
        val h = 852 * 3
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(if (dark) 0xFF16181E.toInt() else 0xFFFFFFFF.toInt())
        val p = Paint().apply { color = if (dark) 0xFF2A2E38.toInt() else 0xFFE9EAEC.toInt(); isAntiAlias = true }
        var y = 72 * 3
        for (f in listOf(1f, 0.75f, 0.6f, 1f, 0.75f, 0.6f, 1f, 0.75f, 0.6f, 1f, 0.7f)) {
            c.drawRoundRect(20f * 3, y.toFloat(), (20 + (393 - 40) * f) * 3, (y + 16 * 3).toFloat(), 16f, 16f, p)
            y += 26 * 3
        }
        return bmp
    }

    private fun nowMs(): Long {
        val cal = Calendar.getInstance(zone)
        cal.set(2026, Calendar.NOVEMBER, 29, 15, 0, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    private fun at(monthDay: Int, hour: Int, minute: Int): Long {
        val cal = Calendar.getInstance(zone)
        cal.set(2026, Calendar.NOVEMBER, monthDay, hour, minute, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    private fun dl(
        id: String,
        name: String,
        created: Long,
        bytes: Long,
        status: DownloadStatus,
        downloaded: Long = bytes,
    ) = DownloadItem(
        id = id,
        url = "https://cdn.test/$name",
        fileName = name,
        mimeType = "application/octet-stream",
        totalBytes = bytes,
        downloadedBytes = downloaded,
        status = status,
        createdAtEpochMs = created,
    )

    private fun downloadItems(): List<DownloadItem> = listOf(
        dl("1", "落月说明书.pdf", at(29, 14, 18), (11.4 * 1024 * 1024).toLong(), DownloadStatus.COMPLETED),
        dl("2", "课程录音.mp3", at(29, 11, 2), (8.2 * 1024 * 1024).toLong(), DownloadStatus.RUNNING, (3.1 * 1024 * 1024).toLong()),
        dl("3", "截图.png", at(28, 21, 40), (2.4 * 1024 * 1024).toLong(), DownloadStatus.COMPLETED),
        dl("4", "资料包.zip", at(20, 9, 15), (20.0 * 1024 * 1024).toLong(), DownloadStatus.FAILED, (4.0 * 1024 * 1024).toLong()),
    )

    private fun favorites() = FavoriteTiles.defaults.mapIndexed { i, b -> b.copy(favoriteOrder = i) }

    private fun imageHit() = PageHits.merge(
        PageHits.IMAGE_TYPE,
        "https://cdn.test/moon-poster.jpg",
        JsHit(image = "https://cdn.test/moon-poster.jpg", imageAlt = "moon-poster.jpg", imageWidth = 1080, imageHeight = 1620),
        "https://a.test/",
    )!!

    @Test fun s250a() = s56(Theme.LIGHT)
    @Test fun s250b() = s56(Theme.DARK)
    @Test fun s250c() = s56(Theme.GLASS)
    @Test fun s250d() = s57(Theme.LIGHT)
    @Test fun s250e() = s57(Theme.DARK)
    @Test fun s250f() = s57(Theme.GLASS)
    @Test fun s250g() = s58(Theme.LIGHT)
    @Test fun s250h() = s58(Theme.DARK)
    @Test fun s250i() = s58(Theme.GLASS)
    @Test fun s250j() = s59(Theme.LIGHT)
    @Test fun s250k() = s59(Theme.DARK)
    @Test fun s250l() = s59(Theme.GLASS)
    @Test fun s250m() = s60(Theme.LIGHT)
    @Test fun s250n() = s60(Theme.DARK)
    @Test fun s250o() = s60(Theme.GLASS)
    @Test fun s250p() = sPreviewFail(Theme.LIGHT)
    @Test fun s250q() = sPreviewFail(Theme.DARK)
    @Test fun s250r() = sPreviewFail(Theme.GLASS)

    private fun s56(theme: Theme) {
        shot("250-v0310-56-download-date-${theme.tag}-渲染截图", theme) {
            DownloadsPage(
                items = downloadItems(),
                onBack = {},
                autoRefresh = false,
                nowMs = nowMs(),
                timeZone = zone,
            )
        }
    }

    private fun s57(theme: Theme) {
        shot("250-v0310-57-external-app-dialog-${theme.tag}-渲染截图", theme) {
            Box(Modifier.fillMaxSize()) {
                FakePage(theme.dark, theme.glass)
                ExternalAppDialog(
                    appLabel = "哔哩哔哩",
                    url = "bilibili://video/123456789",
                    onCancel = {},
                    onOpen = {},
                )
            }
        }
    }

    private fun s58(theme: Theme) {
        shot("250-v0310-58-add-bookmark-dialog-${theme.tag}-渲染截图", theme) {
            Box(Modifier.fillMaxSize()) {
                FakePage(theme.dark, theme.glass)
                BookmarkEditorDialog(
                    request = BookmarkEditorRequest.add("知乎 - 有问题，就会有答案", "https://www.zhihu.com/", isFavorite = true),
                    onDismiss = {},
                    onSave = { _, _, _ -> },
                )
            }
        }
    }

    private fun s59(theme: Theme) {
        val favs = favorites()
        shot("250-v0310-59-home-bookmark-menu-${theme.tag}-渲染截图", theme) {
            FavoritesHome(
                favorites = favs,
                isIncognito = false,
                onWallpaper = theme.glass,
                onOpen = {},
                contentPadding = PaddingValues(bottom = 28.dp),
                previewMenuFor = favs[2],
            )
        }
    }

    private fun s60(theme: Theme) {
        val favs = favorites()
        shot("250-v0310-60-home-bookmark-sort-${theme.tag}-渲染截图", theme) {
            FavoritesHome(
                favorites = favs,
                isIncognito = false,
                onWallpaper = theme.glass,
                onOpen = {},
                contentPadding = PaddingValues(bottom = 28.dp),
                previewReorder = true,
                previewDraggingId = favs[2].id,
                previewDropIndex = 3,
            )
        }
    }

    private fun sPreviewFail(theme: Theme) {
        val model = ContextMenus.build(imageHit(), imageSearchAvailable = true, pipAvailable = true)
        val backdrop = pageBackdrop(theme.dark)
        shot("250-v0310-preview-fail-center-${theme.tag}-渲染截图", theme) {
            ContextMenuOverlay(
                model, {}, {},
                touchPx = Offset(80f, 900f),
                backdrop = backdrop,
                previewFailed = true,
                glass = theme.glass,
            )
        }
    }
}
