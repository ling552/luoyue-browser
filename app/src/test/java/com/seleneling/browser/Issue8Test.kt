package com.seleneling.browser

import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.seleneling.browser.navigation.IncomingIntents
import com.seleneling.browser.settings.IslandStyle
import com.seleneling.browser.ui.chrome.IslandGestures
import com.seleneling.browser.ui.chrome.IslandLightGlassFill
import com.seleneling.browser.ui.chrome.IslandRect
import com.seleneling.browser.ui.glass.GlassConfig
import com.seleneling.browser.ui.glass.LocalGlass
import com.seleneling.browser.ui.home.FavoritesHome
import com.seleneling.browser.ui.theme.LuoyueTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Issue #8（0.3.27）：
 *  - 胶囊下方蓝色小把手不再绘制（[com.seleneling.browser.ui.chrome.DynamicToolbarPill] 的 showHandle = false），
 *    但下拉刷新的触摸区（44dp 把手区）几何不变；
 *  - 玻璃开启时折叠 / 展开工具栏的填充更透（模糊背景透出），无背景源时的 fallback 仍是不透明色；
 *  - 主页搜索栏在玻璃开启时走 GlassSurface，testTag 与 IME Go 提交不变；
 *  - 清单 http/https VIEW 过滤器补 host="*"，带路径 / 子域 / 端口的网址都能解析到本应用。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Issue8Test {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val dp = 3f

    // ---------------- 蓝色把手：关绘制不改触摸区 ----------------

    @Test fun handleZoneUnchangedWhenHandleHidden() {
        val pill = IslandRect(100f, 30f, 400f, 130f)
        // 网页层判定下拉刷新用的区域只看胶囊矩形，与 showHandle 无关
        val z = IslandGestures.handleZone(pill, dp)
        assertEquals(pill.bottom, z.top, 0.01f)
        assertEquals(pill.bottom + 44f * dp, z.bottom, 0.01f)
        // 把手条本身的位置/尺寸仍是设计值（只是不再画）
        val bar = IslandGestures.handleBar(pill, dp)
        assertEquals(40f * dp, bar.width, 0.01f)
        assertEquals(4f * dp, bar.height, 0.01f)
        assertEquals(pill.bottom + 5f * dp, bar.top, 0.01f)
    }

    // ---------------- 玻璃填充：更透但 fallback 不变 ----------------

    @Test fun glassFillIsTranslucentAndFallbackStaysOpaque() {
        var light: com.seleneling.browser.ui.chrome.IslandPalette? = null
        var dark: com.seleneling.browser.ui.chrome.IslandPalette? = null
        rule.setContent {
            CompositionLocalProvider(
                LocalGlass provides GlassConfig(enabled = true),
                com.seleneling.browser.ui.theme.LocalLyPalette provides com.seleneling.browser.ui.theme.LightPalette,
            ) {
                light = com.seleneling.browser.ui.chrome.rememberIslandPalette(IslandStyle.FOLLOW_THEME)
            }
            CompositionLocalProvider(
                LocalGlass provides GlassConfig(enabled = true),
                com.seleneling.browser.ui.theme.LocalLyPalette provides com.seleneling.browser.ui.theme.DarkPalette,
            ) {
                dark = com.seleneling.browser.ui.chrome.rememberIslandPalette(IslandStyle.FOLLOW_THEME)
            }
        }
        rule.waitForIdle()
        val l = light!!
        // 浅色 + 玻璃：白色 70%（0xB3）——之前 90%（0xE6）几乎看不出玻璃；无背景源时仍是不透明白
        assertTrue(l.isLight)
        assertEquals(0xB3, (l.glassFill!!.alpha * 255f + 0.5f).toInt())
        assertEquals(0xFF, (l.fallbackFill!!.alpha * 255f + 0.5f).toInt())
        // 深色 + 玻璃：#24283A 80%（0xCC），之前 94%；fallback 仍 94%
        val d = dark!!
        assertFalse(d.isLight)
        assertEquals(0xCC, (d.glassFill!!.alpha * 255f + 0.5f).toInt())
        assertEquals(0xF0, (d.fallbackFill!!.alpha * 255f + 0.5f).toInt())
    }

    @Test fun glassFillConstantIsTranslucent() {
        assertTrue(IslandLightGlassFill.alpha < 1f)
        assertTrue(IslandLightGlassFill.alpha >= 0.6f)
    }

    // ---------------- 主页搜索栏：玻璃开时 testTag / IME 仍可用 ----------------

    @Test fun homeSearchFieldStillWorksWhenGlassEnabled() {
        var submitted = ""
        rule.setContent {
            LuoyueTheme {
                CompositionLocalProvider(LocalGlass provides GlassConfig(enabled = true)) {
                    FavoritesHome(
                        favorites = emptyList(), isIncognito = false, onWallpaper = false,
                        onOpen = {}, onSearch = { submitted = it },
                    )
                }
            }
        }
        rule.onNodeWithTag("home-search-field").assertIsDisplayed().performTextInput("example.com")
        rule.onNodeWithTag("home-search-field").performImeAction()
        rule.waitForIdle()
        assertEquals("example.com", submitted)
    }

    @Test fun homeSearchFieldStillWorksWhenGlassDisabled() {
        var submitted = ""
        rule.setContent {
            LuoyueTheme {
                CompositionLocalProvider(LocalGlass provides GlassConfig(enabled = false)) {
                    FavoritesHome(
                        favorites = emptyList(), isIncognito = false, onWallpaper = false,
                        onOpen = {}, onSearch = { submitted = it },
                    )
                }
            }
        }
        rule.onNodeWithTag("home-search-field").assertIsDisplayed().performTextInput("example.org")
        rule.onNodeWithTag("home-search-field").performImeAction()
        rule.waitForIdle()
        assertEquals("example.org", submitted)
    }

    // ---------------- 清单：host="*" 让带路径 / 子域 / 端口的网址都能进来 ----------------

    private val app get() = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()

    private fun resolvesSelf(intent: Intent): Boolean =
        app.packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
            .any { it.activityInfo.packageName == app.packageName }

    @Test fun manifest_resolvesUrlsForAnyHostWithPathSubdomainAndPort() {
        for (url in listOf(
            "https://example.com/",
            "https://example.com/a/b?c=1#d",
            "https://sub.domain.example.co.uk/path",
            "http://192.168.1.2:8080/page",
            "http://例子.中国/",
        )) {
            val i = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
            assertTrue("VIEW+BROWSABLE $url 应解析到落月（host=*）", resolvesSelf(i))
        }
        // 不接其它 scheme
        assertFalse(resolvesSelf(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("javascript:alert(1)"))))
        assertFalse(resolvesSelf(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("about:blank"))))
    }

    @Test fun incoming_viewUrlsAreStillAccepted() {
        assertEquals(
            IncomingIntents.Incoming.Url("https://sub.example.com/p"),
            IncomingIntents.parse(IncomingIntents.ACTION_VIEW, "https://sub.example.com/p", null, null, null),
        )
        assertNull(IncomingIntents.parse(IncomingIntents.ACTION_VIEW, "javascript:alert(1)", null, null, null))
        assertNull(IncomingIntents.parse(IncomingIntents.ACTION_VIEW, "file:///sdcard/a.html", "text/html", null, null))
    }
}
