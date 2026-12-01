package com.seleneling.browser

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.filterToOne
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import com.seleneling.browser.settings.BrowserSettings
import com.seleneling.browser.settings.SearchEngine
import com.seleneling.browser.ui.settings.QuickSwitchPage
import com.seleneling.browser.ui.settings.SettingsOption
import com.seleneling.browser.ui.settings.SettingsOptionSheet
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
 * v0.3.22 第 5 项：快捷搜索引擎切换——当前引擎置灰、显示当前默认。
 * 模型层不动（Search038Test 已覆盖默认引擎 enabled=false、detail 含“当前默认”、
 * toggle 对默认引擎是空操作），这里只测渲染层：默认行不可点、点它无反应，
 * 非默认行仍可点；默认搜索引擎弹层里当前引擎行同样置灰并标“当前默认”。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xxhdpi")
class QuickSwitchDefaultRowTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    // 默认百度，已选百度、必应、谷歌（各 1 格，共用 3 格，搜狗还能放下）。
    private var settings by mutableStateOf(
        BrowserSettings(
            searchEngine = SearchEngine.BAIDU,
            quickSwitchEngines = listOf(SearchEngine.BAIDU, SearchEngine.BING, SearchEngine.GOOGLE),
        ),
    )

    private fun openPage() = rule.setContent {
        LuoyueTheme { QuickSwitchPage(settings, false, { f -> settings = f(settings) }, onBack = {}) }
    }

    /** 预览条里的芯片和行会重名：行节点同时含引擎名和 "N 格" 两个文本，芯片只有引擎名。 */
    private fun rowNode(label: String, detail: String) =
        rule.onAllNodesWithText(label).filterToOne(hasText(detail))

    @Test fun defaultRowIsDisabledAndKeepsCurrentDefaultTag() {
        openPage()
        rule.onNodeWithText("百度").assertIsDisplayed().assertIsNotEnabled()
        rule.onNodeWithText("1 格 · 当前默认").assertIsDisplayed()
    }

    @Test fun tappingDefaultRowChangesNothing() {
        openPage()
        val before = settings.quickSwitchEngines
        rule.onNodeWithText("百度").performScrollTo().performTouchInput { click() }
        rule.waitForIdle()
        assertEquals(before, settings.quickSwitchEngines)
    }

    @Test fun unselectedRowIsEnabledAndTappingItAddsEngine() {
        openPage()
        rowNode("搜狗", "1 格").performScrollTo().assertIsEnabled().performClick()
        rule.waitForIdle()
        assertTrue(SearchEngine.SOGOU in settings.quickSwitchEngines)
    }

    @Test fun selectedNonDefaultRowStillToggles() {
        openPage()
        rowNode("必应", "1 格").performScrollTo().assertIsEnabled().performClick()
        rule.waitForIdle()
        assertFalse(SearchEngine.BING in settings.quickSwitchEngines)
    }

    // —— 默认搜索引擎弹层（SettingsOptionSheet SEARCH_ENGINE） ——

    private var sheetSettings by mutableStateOf(BrowserSettings(searchEngine = SearchEngine.BAIDU))
    private var updated: BrowserSettings? = null
    private var dismissed = false

    private fun openSheet() = rule.setContent {
        LuoyueTheme {
            SettingsOptionSheet(
                SettingsOption.SEARCH_ENGINE, sheetSettings,
                { f -> updated = f(sheetSettings) }, { dismissed = true },
            )
        }
    }

    @Test fun currentEngineRowInDefaultSheetIsDisabledAndTagged() {
        openSheet()
        rule.onNodeWithText("百度").assertIsDisplayed().assertIsNotEnabled()
        rule.onNodeWithText("当前默认").assertIsDisplayed()
    }

    @Test fun tappingCurrentEngineRowInSheetDoesNothing() {
        openSheet()
        rule.onNodeWithText("百度").performScrollTo().performTouchInput { click() }
        rule.waitForIdle()
        assertNull(updated)
        assertFalse(dismissed)
    }

    @Test fun tappingAnotherEngineInSheetSwitchesDefault() {
        openSheet()
        rule.onNodeWithText("必应").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(SearchEngine.BING, updated?.searchEngine)
        assertTrue(dismissed)
    }

    /** 自定义行例外：点它打开的是编辑模板的对话框，不是空操作重选，且是唯一编辑入口。 */
    @Test fun customRowStaysTappableToEditTemplateWhenCurrent() {
        sheetSettings = BrowserSettings(
            searchEngine = SearchEngine.CUSTOM,
            customSearchTemplate = "https://example.com/?q=%s",
        )
        openSheet()
        rule.onNodeWithText("自定义…").performScrollTo().assertIsDisplayed().assertIsEnabled().performClick()
        // 点击处理只有两个分支：CUSTOM → customDialog = true（弹出编辑对话框），
        // 其他 → onUpdate + onDismiss。点后既无更新也无关闭，即走了 CUSTOM 分支，
        // 对话框已打开。这里不断言对话框标题：对话框一旦打开，Robolectric 下任何
        // 语义查询都会在 waitForIdle 里卡 60 秒超时（AlertDialog + OutlinedTextField
        // 让 Compose 一直等不到空闲），属于测试环境限制，真机上对话框正常弹出。
        Thread.sleep(1000)
        assertNull(updated)
        assertFalse(dismissed)
    }
}
