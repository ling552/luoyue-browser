package com.seleneling.browser

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.seleneling.browser.script.InstalledScript
import com.seleneling.browser.script.RunAt
import com.seleneling.browser.script.UserScriptMeta
import com.seleneling.browser.ui.scripts.ScriptDetailScreen
import com.seleneling.browser.ui.theme.LuoyueTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 0.3.22 第 4 项：跨域授权折叠从列表页移到详情页内部。
 * 详情页默认折叠，点折叠头展开/收起；开关与加域名只在展开时出现。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ScriptDetailCorsTest {
    @get:Rule val composeRule = createComposeRule()

    private fun xhrScript(granted: Set<String> = setOf("api.example.com")) = InstalledScript(
        id = "s1",
        source = "// ==UserScript==",
        meta = UserScriptMeta(
            name = "测试脚本",
            version = "1.0",
            description = "跨域测试",
            matches = listOf("https://example.com/*"),
            runAt = RunAt.DOCUMENT_END,
            grants = setOf("GM_xmlhttpRequest"),
            connects = listOf("api.example.com", "cdn.test.org"),
        ),
        enabled = true,
        grantedHosts = granted,
    )

    private fun setDetail(script: InstalledScript, onGrant: (String, Boolean) -> Unit = { _, _ -> }) {
        composeRule.setContent {
            LuoyueTheme(dark = false) {
                ScriptDetailScreen(script = script, onBack = {}, onToggle = {}, onGrant = onGrant, onDelete = {})
            }
        }
    }

    @Test fun corsFoldedByDefault() {
        setDetail(xhrScript())
        composeRule.onNodeWithText("跨域授权（GM_xmlhttpRequest）").assertExists()
        composeRule.onNodeWithText("已授权 1/2 个域名 · 点击展开").assertExists()
        composeRule.onNodeWithText("api.example.com").assertDoesNotExist()
        composeRule.onNodeWithText("cdn.test.org").assertDoesNotExist()
        composeRule.onNodeWithText("添加授权域名").assertDoesNotExist()
    }

    @Test fun corsHeaderExpandsAndCollapses() {
        setDetail(xhrScript())
        composeRule.onNodeWithText("展开").performScrollTo().performClick()
        composeRule.onNodeWithText("跨域授权（2 条）").assertExists()
        composeRule.onNodeWithText("api.example.com").assertExists()
        composeRule.onNodeWithText("cdn.test.org").assertExists()
        composeRule.onNodeWithText("添加授权域名").assertExists()
        composeRule.onNodeWithText("收拢").performScrollTo().performClick()
        composeRule.onNodeWithText("api.example.com").assertDoesNotExist()
        composeRule.onNodeWithText("添加授权域名").assertDoesNotExist()
        composeRule.onNodeWithText("已授权 1/2 个域名 · 点击展开").assertExists()
    }

    @Test fun corsSwitchesStillCallOnGrantWhenExpanded() {
        val calls = mutableListOf<Pair<String, Boolean>>()
        setDetail(xhrScript()) { host, on -> calls += host to on }
        composeRule.onNodeWithText("展开").performScrollTo().performClick()
        composeRule.onNodeWithText("cdn.test.org").performScrollTo().performClick()
        composeRule.onNodeWithText("api.example.com").performScrollTo().performClick()
        assertEquals(listOf("cdn.test.org" to true, "api.example.com" to false), calls)
    }

    @Test fun corsEmptyHostsShowsHintAndAddRow() {
        val noHosts = xhrScript(granted = emptySet()).copy(
            meta = xhrScript().meta.copy(connects = emptyList()),
        )
        setDetail(noHosts)
        composeRule.onNodeWithText("跨域授权（GM_xmlhttpRequest）").assertExists()
        composeRule.onNodeWithText("脚本没有声明 @connect 域名").assertExists()
        composeRule.onNodeWithText("添加授权域名").assertExists()
        composeRule.onNodeWithText("展开").assertDoesNotExist()
    }

    @Test fun corsSectionHiddenWithoutXhrGrant() {
        val noXhr = xhrScript().copy(meta = xhrScript().meta.copy(grants = emptySet()))
        setDetail(noXhr)
        composeRule.onNodeWithText("跨域授权（GM_xmlhttpRequest）").assertDoesNotExist()
    }
}
