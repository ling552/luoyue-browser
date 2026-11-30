package com.seleneling.browser

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.seleneling.browser.settings.SettingsStore
import com.seleneling.browser.settings.TextZoom
import com.seleneling.browser.ui.PageActions
import com.seleneling.browser.ui.WebContentPrefsApplier
import com.seleneling.browser.ui.menu.MainMenuActions
import com.seleneling.browser.ui.menu.MainMenuSheet
import com.seleneling.browser.ui.menu.MainMenuState
import com.seleneling.browser.ui.menu.mainMenuCells
import com.seleneling.browser.ui.settings.IslandHeightSection
import com.seleneling.browser.ui.theme.LuoyueTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Date

/** 0.3.0：菜单 20 项的新功能、文字大小 / 夜间 / 无图持久化、高度设置四档。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xxhdpi")
class Release030Test {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun lightTopBandIsBrightNotBlueGrey() {
        assertEquals(androidx.compose.ui.graphics.Color(0xFFF6F8FC), com.seleneling.browser.ui.chrome.IslandBandLight)
    }

    @Test fun textZoomClampsAndSnapsTo10() {
        assertEquals(50, TextZoom.clamp(10))
        assertEquals(200, TextZoom.clamp(999))
        assertEquals(120, TextZoom.clamp(118))
        assertEquals(100, TextZoom.clamp(100))
    }

    @Test fun nightModeTextZoomAndNoImagesArePersisted() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val prefs = ctx.getSharedPreferences("luoyue_settings", Context.MODE_PRIVATE)
        // 0.3.20：不用进程单例 get()——Robolectric 每个测试换 Application，先跑的类会把
        // 单例绑到旧 prefs 上，这里读到的就是旧文件。用 createForTest 直接绑当前测试的 prefs。
        val store = SettingsStore.createForTest(prefs)
        store.update { it.copy(nightMode = true, noImages = true, textZoom = 130) }
        assertTrue(prefs.getBoolean("night_mode", false))
        assertTrue(prefs.getBoolean("no_images", false))
        assertEquals(130, prefs.getInt("text_zoom", 0))
        store.update { it.copy(nightMode = false, noImages = false, textZoom = TextZoom.DEFAULT) }
        assertFalse(prefs.getBoolean("night_mode", true))
        assertEquals(100, prefs.getInt("text_zoom", 0))
    }

    @Test fun nightScriptInjectsAndRemovesStyle() {
        val on = WebContentPrefsApplier.nightScript(true)
        assertTrue(on.contains("__luoyue_night__"))
        assertTrue(on.contains("invert"))
        assertFalse(on.contains("\n"))
        val off = WebContentPrefsApplier.nightScript(false)
        assertTrue(off.contains("remove()"))
        assertFalse(off.contains("invert"))
    }

    @Test fun pageActionHelpers() {
        assertTrue(PageActions.isOpenableUrl("https://github.com/x"))
        assertTrue(PageActions.isOpenableUrl("http://a.cn/"))
        assertFalse(PageActions.isOpenableUrl("javascript:alert(1)"))
        assertFalse(PageActions.isOpenableUrl("file:///sdcard/a"))
        assertFalse(PageActions.isOpenableUrl(null))
        assertEquals("G", PageActions.initialFor("github: luoyue", "https://github.com"))
        assertEquals("知", PageActions.initialFor("知乎 - 有问题", "https://zhihu.com"))
        assertEquals("E", PageActions.initialFor("", "https://www.example.com/a"))
        assertEquals(PageActions.shortcutId("https://a.cn"), PageActions.shortcutId("https://a.cn"))
        val name = PageActions.savedPageFileName("a/b:c*?\"<>|", "https://x.cn", Date(0))
        assertTrue(name, name.endsWith(".mht"))
        assertFalse(name, name.substringBeforeLast('-').any { it in "/:*?\"<>|\\" })
        assertTrue(PageActions.savedPageFileName("", "https://x.cn/p", Date(0)).startsWith("x.cn-"))
        assertTrue(PageActions.savedPageFileName("很".repeat(80), "https://x.cn", Date(0)).length < 70)
    }

    @Test fun menuSheetShowsAllTwentyItemsAndHost() {
        rule.setContent {
            LuoyueTheme {
                MainMenuSheet(
                    mainMenuCells(MainMenuState(false, false, true, true), MainMenuActions()),
                    onDismiss = {}, host = "github.com",
                )
            }
        }
        listOf("隐身窗口", "夜间模式", "无图模式", "复制链接", "全屏", "文字大小", "保存网页", "添加到主屏", "脚本管理", "退出", "设置")
            .forEach { rule.onNodeWithContentDescription(it).assertExists() }
        rule.onNodeWithText("github.com").assertExists()
    }

    @Test fun heightSectionPresetsAndCustom() {
        var height by mutableStateOf<Int?>(null)
        rule.setContent { LuoyueTheme { IslandHeightSection(height, cameraMin = 0) { height = it } } }
        rule.onNodeWithText("34dp").assertExists()
        rule.onNodeWithContentDescription("高度 紧凑").performClick()
        assertEquals(30, height)
        rule.onNodeWithContentDescription("高度 宽松").performClick()
        assertEquals(38, height)
        rule.onNodeWithText("38dp").assertExists()
        rule.onNodeWithContentDescription("高度 标准").performClick()
        assertEquals(34, height)
        rule.onNodeWithContentDescription("高度 自定义").performClick()
        assertEquals(34, height) // 自定义保留当前值，用滑块调
        rule.onNodeWithContentDescription("灵动工具栏高度滑块").assertExists()
    }

    @Test fun heightSectionShowsCameraMinimum() {
        rule.setContent { LuoyueTheme { IslandHeightSection(30, cameraMin = 36) {} } }
        rule.onNodeWithText("36dp").assertExists()
        // 0.3.1（Sunny）：改为「此设备最低 36dp」，低于它的紧凑 / 标准预设不可用
        rule.onNodeWithContentDescription("此设备最低 36dp").assertExists()
    }
}
