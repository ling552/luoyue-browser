package com.seleneling.browser.screenshot

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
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
import com.seleneling.browser.data.FavoriteTiles
import com.seleneling.browser.ui.glass.ProvideGlass
import com.seleneling.browser.ui.glass.WallpaperLayer
import com.seleneling.browser.ui.glass.rememberWallpaperBackdrop
import com.seleneling.browser.ui.home.FavoritesHome
import com.seleneling.browser.ui.home.HomeIconShape
import com.seleneling.browser.ui.settings.HomeCustomizeScreen
import com.seleneling.browser.ui.theme.LuoyueTheme
import com.seleneling.browser.ui.theme.LyBackground
import com.seleneling.browser.ui.theme.LyField
import com.seleneling.browser.ui.theme.LyTextSecondary
import com.seleneling.browser.wallpaper.WallpaperChoice
import com.seleneling.browser.wallpaper.WallpaperPresets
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
class Release0311ScreenshotTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val dir = File(System.getProperty("screenshot.dir") ?: "build/impl-screenshots").apply { mkdirs() }
    private val mist = WallpaperChoice.Preset(WallpaperPresets.all.first())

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
    private fun HomeSearchPill(glass: Boolean) {
        val shape = RoundedCornerShape(23.dp)
        val fill = when {
            glass -> Color.Transparent
            else -> LyField
        }
        val outline = if (glass) Color.White.copy(alpha = 0.62f) else Color.Transparent
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .height(46.dp)
                .background(fill, shape)
                .border(if (glass) 1.2.dp else 0.dp, outline, shape)
                .padding(horizontal = 20.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text("搜索或输入网址", color = LyTextSecondary, fontSize = 14.sp)
        }
    }

    private fun favorites() = FavoriteTiles.defaults.mapIndexed { i, b -> b.copy(favoriteOrder = i) }

    @Test fun homeTransparentLight() = recordHome(Theme.LIGHT)
    @Test fun homeTransparentDark() = recordHome(Theme.DARK)
    @Test fun homeTransparentGlass() = recordHome(Theme.GLASS)

    private fun recordHome(theme: Theme) {
        val transparent = theme.glass
        shot("260-v0311-61-home-transparent-${theme.tag}-渲染截图", theme) {
            Box(Modifier.fillMaxSize()) {
                FavoritesHome(
                    favorites = favorites(),
                    isIncognito = false,
                    onWallpaper = theme.glass,
                    onOpen = {},
                    contentPadding = PaddingValues(top = 8.dp, bottom = 88.dp),
                    transparent = transparent,
                    logoCornerPercent = HomeIconShape.DEFAULT_LOGO,
                    favoriteCornerPercent = HomeIconShape.DEFAULT_FAVORITE,
                )
                Box(Modifier.fillMaxSize().padding(bottom = 36.dp), contentAlignment = Alignment.BottomCenter) {
                    HomeSearchPill(theme.glass)
                }
            }
        }
    }

    @Test fun homeCustomizeLight() = recordCustomize(Theme.LIGHT)
    @Test fun homeCustomizeDark() = recordCustomize(Theme.DARK)
    @Test fun homeCustomizeGlass() = recordCustomize(Theme.GLASS)

    private fun recordCustomize(theme: Theme) {
        shot("260-v0311-62-home-customize-${theme.tag}-渲染截图", theme) {
            HomeCustomizeScreen(
                logoPercent = HomeIconShape.DEFAULT_LOGO,
                favoritePercent = HomeIconShape.PRESET_CIRCLE,
                onLogoChange = {},
                onFavoriteChange = {},
                onReset = {},
                onBack = {},
                onWallpaper = theme.glass,
            )
        }
    }
}
