package com.seleneling.browser.screenshot

import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.github.takahirom.roborazzi.captureRoboImage
import com.seleneling.browser.settings.BrowserSettings
import com.seleneling.browser.settings.CapsuleAction
import com.seleneling.browser.settings.CapsuleGestureMap
import com.seleneling.browser.settings.IslandPosition
import com.seleneling.browser.ui.chrome.DynamicToolbarPill
import com.seleneling.browser.ui.chrome.IslandActions
import com.seleneling.browser.ui.chrome.IslandLayout
import com.seleneling.browser.ui.chrome.IslandTransparent
import com.seleneling.browser.ui.chrome.Security
import com.seleneling.browser.ui.glass.ProvideGlass
import com.seleneling.browser.ui.glass.WallpaperLayer
import com.seleneling.browser.ui.glass.rememberWallpaperBackdrop
import com.seleneling.browser.ui.settings.SettingsActions
import com.seleneling.browser.ui.settings.SettingsScreen
import com.seleneling.browser.ui.settings.ToolbarPositionPage
import com.seleneling.browser.ui.theme.LuoyueTheme
import com.seleneling.browser.ui.theme.LyBackground
import com.seleneling.browser.ui.theme.LyWindowBackground
import com.seleneling.browser.wallpaper.WallpaperChoice
import com.seleneling.browser.wallpaper.WallpaperPresets
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import com.seleneling.browser.export.ExportCategory
import com.seleneling.browser.export.ExportSummary
import com.seleneling.browser.ui.export.ExportDataScreen
import com.seleneling.browser.ui.vault.SavePasswordCard
import com.seleneling.browser.ui.vault.SavePromptUi
import com.seleneling.browser.ui.vault.VaultDetailScreen
import com.seleneling.browser.ui.vault.VaultListScreen
import com.seleneling.browser.ui.vault.VaultLockScreen
import com.seleneling.browser.vault.VaultCapability
import com.seleneling.browser.vault.VaultEntry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xxhdpi")
class Release037ScreenshotTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val dir = File(System.getProperty("screenshot.dir") ?: "build/impl-screenshots").apply { mkdirs() }
    private val mist = WallpaperChoice.Preset(WallpaperPresets.all.first())
    private val noop = SettingsActions({}, {}, {}, {}, {})

    private enum class Theme(val tag: String, val dark: Boolean, val glass: Boolean) {
        LIGHT("light", false, false), DARK("dark", true, false), GLASS("glass", false, true),
    }

    private fun applyInsets(dark: Boolean) {
        rule.activityRule.scenario.onActivity { a ->
            WindowCompat.setDecorFitsSystemWindows(a.window, false)
            LyWindowBackground.apply(a.window, dark)
            val d = a.resources.displayMetrics.density
            fun px(v: Float) = (v * d).toInt()
            val b = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, px(24f), 0, 0))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, px(20f)))
                .setInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, px(20f)))
                .setInsets(WindowInsetsCompat.Type.mandatorySystemGestures(), Insets.of(0, px(24f), 0, px(20f)))
                .setInsets(WindowInsetsCompat.Type.systemGestures(), Insets.of(px(16f), px(24f), px(16f), px(32f)))
            ViewCompat.dispatchApplyWindowInsets(a.window.decorView, b.build())
            a.findViewById<ViewGroup>(android.R.id.content)?.setPadding(0, 0, 0, 0)
        }
    }

    private fun shot(name: String, theme: Theme, fontScale: Float = 1f, after: () -> Unit = {}, content: @Composable () -> Unit) {
        rule.activityRule.scenario.onActivity { a ->
            WindowCompat.setDecorFitsSystemWindows(a.window, false)
            LyWindowBackground.apply(a.window, theme.dark)
            val cfg = a.resources.configuration
            if (cfg.fontScale != fontScale) {
                cfg.fontScale = fontScale
                @Suppress("DEPRECATION")
                a.resources.updateConfiguration(cfg, a.resources.displayMetrics)
            }
        }
        rule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(baseDensity.density, fontScale)) {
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
        }
        applyInsets(theme.dark)
        repeat(3) { rule.waitForIdle(); Thread.sleep(250) }
        applyInsets(theme.dark)
        repeat(3) { rule.waitForIdle(); Thread.sleep(250) }
        after()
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

    private val now = 1_795_872_000_000L  // 2026-11-28 18:40 +08:00
    private val sites = listOf(
        "github.com" to "ling55", "zhihu.com" to "138****6621", "bilibili.com" to "落月ling",
        "accounts.google.com" to "ling55@gmail.com", "weibo.com" to "ling_55", "taobao.com" to "tb_ling55",
    )
    private fun entry(i: Int, host: String, user: String, used: Long? = null) = VaultEntry(
        "id$i", "https://$host", host, if (host == "github.com") "https://github.com/login" else "https://$host/login",
        user, byteArrayOf(1), now - 3 * 3600_000L, now - 3 * 3600_000L, used,
    )
    private val entries = sites.mapIndexed { i, (h, u) -> entry(i, h, u) }

    /** 登录后跳转到的 GitHub 风格页面（保存卡片背景）。 */
    @Composable
    private fun LoginLandingPage(theme: Theme) {
        val bg = when {
            theme.glass -> Color.White.copy(alpha = 0.30f)
            theme.dark -> Color(0xFF16181E)
            else -> Color.White
        }
        val bar = if (theme.dark) Color(0xFF2A2E38) else Color(0xFFE9EAEC).copy(alpha = if (theme.glass) 0.7f else 1f)
        val ink = if (theme.dark) Color(0xFFE8EAEE) else Color(0xFF1F2430)
        Column(Modifier.fillMaxSize().background(bg)) {
            Spacer(Modifier.height(84.dp))
            Text("Dashboard", color = ink, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp))
            Spacer(Modifier.height(16.dp))
            listOf(1f, 0.75f, 0.6f, 1f, 0.75f, 0.6f, 1f, 0.75f).forEach { f ->
                Box(Modifier.padding(horizontal = 20.dp, vertical = 10.dp).fillMaxWidth(f).height(16.dp).background(bar, RoundedCornerShape(8.dp)))
                Spacer(Modifier.height(8.dp))
            }
        }
    }

    private fun saveShot(theme: Theme, update: Boolean = false, revealed: Boolean = false) =
        shot("220-v037-save-password${if (update) "-update" else ""}${if (revealed) "-revealed" else ""}-${theme.tag}-渲染截图", theme) {
            LoginLandingPage(theme)
            Box(Modifier.fillMaxSize().padding(bottom = 24.dp), contentAlignment = Alignment.BottomCenter) {
                SavePasswordCard(
                    SavePromptUi("github.com", "https://github.com/login", "ling55", "Tr0ub4dor&3", update),
                    onSave = {}, onDismiss = {}, onNever = {}, autoDismissMs = null, initiallyRevealed = revealed,
                )
            }
        }

    private fun listShot(theme: Theme) = shot("220-v037-vault-list-${theme.tag}-渲染截图", theme) {
        VaultListScreen(entries, entries.size, 2, "", {}, VaultCapability.BIOMETRIC_READY, true, true, {}, {}, {}, {}, {}, {}, onWallpaper = theme.glass)
    }

    private fun detailShot(theme: Theme, revealed: Boolean = false) =
        shot("220-v037-vault-detail${if (revealed) "-revealed" else ""}-${theme.tag}-渲染截图", theme) {
            VaultDetailScreen(entry(0, "github.com", "ling55", used = now - 600_000L), if (revealed) "Tr0ub4dor&3" else null, now,
                {}, {}, {}, {}, {}, {}, {}, onWallpaper = theme.glass)
        }

    private fun lockShot(theme: Theme, cap: VaultCapability = VaultCapability.BIOMETRIC_READY, suffix: String = "") =
        shot("220-v037-vault-lock$suffix-${theme.tag}-渲染截图", theme) {
            VaultLockScreen(cap, true, {}, {}, {}, {}, onWallpaper = theme.glass)
        }

    private val summary = ExportSummary(
        historyCount = 1284, favoriteCount = 12, bookmarkCount = 86, vaultCount = 6, scriptCount = 5,
        bytes = mapOf(
            ExportCategory.SETTINGS to 12L * 1024, ExportCategory.WALLPAPER to (2.4 * 1024 * 1024).toLong(),
            ExportCategory.HISTORY to 380L * 1024, ExportCategory.BOOKMARKS to 64L * 1024,
            ExportCategory.VAULT to 4L * 1024, ExportCategory.SCRIPTS to 28L * 1024,
        ),
    )

    private fun exportShot(theme: Theme, filled: Boolean = true, suffix: String = "") =
        shot("220-v037-export-data$suffix-${theme.tag}-渲染截图", theme) {
            ExportDataScreen(
                summary, ExportCategory.entries.toSet() - ExportCategory.SCRIPTS,
                if (filled) "luoyue2026" else "", if (filled) "luoyue2026" else "", false, false,
                {}, {}, {}, {}, {}, {}, onWallpaper = theme.glass,
            )
        }

    @Test fun s220a() = saveShot(Theme.LIGHT)
    @Test fun s220b() = saveShot(Theme.DARK)
    @Test fun s220c() = saveShot(Theme.GLASS)
    @Test fun s220d() = saveShot(Theme.LIGHT, update = true)
    @Test fun s220e() = saveShot(Theme.LIGHT, revealed = true)
    @Test fun s221a() = listShot(Theme.LIGHT)
    @Test fun s221b() = listShot(Theme.DARK)
    @Test fun s221c() = listShot(Theme.GLASS)
    @Test fun s221d() = shot("220-v037-vault-list-no-fingerprint-light-渲染截图", Theme.LIGHT) {
        VaultListScreen(entries, entries.size, 2, "", {}, VaultCapability.NO_BIOMETRIC_ENROLLED, true, true, {}, {}, {}, {}, {}, {}, onWallpaper = false)
    }
    @Test fun s222a() = detailShot(Theme.LIGHT)
    @Test fun s222b() = detailShot(Theme.DARK)
    @Test fun s222c() = detailShot(Theme.GLASS)
    @Test fun s222d() = detailShot(Theme.LIGHT, revealed = true)
    @Test fun s223a() = lockShot(Theme.LIGHT)
    @Test fun s223b() = lockShot(Theme.DARK)
    @Test fun s223c() = lockShot(Theme.GLASS)
    @Test fun s223d() = lockShot(Theme.LIGHT, VaultCapability.NO_SCREEN_LOCK, "-no-screen-lock")
    @Test fun s224a() = exportShot(Theme.LIGHT)
    @Test fun s224b() = exportShot(Theme.DARK)
    @Test fun s224c() = exportShot(Theme.GLASS)
    @Test fun s224d() = exportShot(Theme.LIGHT, filled = false, suffix = "-disabled")
    @Test fun s225a() = shot("220-v037-settings-entries-light-渲染截图", Theme.LIGHT, after = {
        rule.onNodeWithText("导出数据").performScrollTo()
    }) {
        SettingsScreen(BrowserSettings(), "晨雾", false, noop.let { SettingsActions({}, {}, {}, {}, {}, onVault = {}, onExport = {}) })
    }

    @Test fun s225b() = shot("220-v037-settings-switch-off-light-渲染截图", Theme.LIGHT, after = {
        rule.onNodeWithText("液态玻璃效果").performScrollTo()
    }) {
        SettingsScreen(BrowserSettings(liquidGlass = false), "晨雾", false, noop.let { SettingsActions({}, {}, {}, {}, {}, onVault = {}, onExport = {}) })
    }

    @Test fun s222e() = shot("220-v037-vault-detail-updated-light-渲染截图", Theme.LIGHT) {
        val e = entry(0, "github.com", "ling55").let {
            VaultEntry(it.id, it.origin, it.host, it.url, it.username, it.passwordBlob, it.createdAt, it.createdAt + 2 * 3600_000L, null)
        }
        VaultDetailScreen(e, null, now, {}, {}, {}, {}, {}, {}, {}, onWallpaper = false)
    }
}
