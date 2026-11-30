package com.seleneling.browser

import com.seleneling.browser.vault.LoginFill
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 0.3.20：登录框探测脚本（[LoginFill.buildProbeScript]）单测，纯字符串判定。
 *
 * 探测脚本只检测不填值：页面有可见密码框才返回 true。Robolectric 里 WebView
 * 的 evaluateJavascript 不会真执行 JS，所以这里只断言脚本内容、
 * [LoginFill.parseProbeResult] 的解析与 [LoginFill.resolveProbeResult] 的
 * 采用判定（“有已保存账号但页面无登录框时不显示”的核心回归）；BrowserScreen
 * 侧只把判定结果接到 fillOffer 上，不再另测。
 * 用 Robolectric 跑：[LoginFill.buildScript] 用 JSONObject.quote，
 * [LoginFill.resolveProbeResult] 经 VaultOrigins.of 用 android.net.Uri，
 * 纯 JVM 单测里这两个 Android 框架方法都没 mock。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LoginFillProbeTest {

    /** 取脚本里 shown() 定义所在行（单行函数，buildScript 与探测脚本共用同一份）。 */
    private fun shownFn(script: String): String {
        val start = script.indexOf("function shown(el)")
        assertTrue("脚本里应有 shown() 定义", start >= 0)
        val end = script.indexOf('\n', start).takeIf { it >= 0 } ?: script.length
        return script.substring(start, end)
    }

    @Test fun probeDetectsVisiblePasswordField() {
        val script = LoginFill.buildProbeScript()
        // 找第一个可见的密码框：有 → true，没有 → false。
        assertTrue(script.contains("input[type=password]"))
        assertTrue(script.contains("shown(pws[i])"))
        assertTrue(script.contains("return true"))
        assertTrue(script.contains("return false"))
    }

    @Test fun probeGuardsHttpsAndTopFrame() {
        val script = LoginFill.buildProbeScript()
        // 非 https 或非顶层直接返回 false，与填充脚本同一道门。
        assertTrue(script.contains("location.protocol !== 'https:'"))
        assertTrue(script.contains("window.top !== window"))
    }

    @Test fun probeDoesNotFillOrReadCredentials() {
        val script = LoginFill.buildProbeScript()
        // 只检测：不设值、不读值、不聚焦、不提交，脚本里不带任何账号密码。
        assertFalse(script.contains("getOwnPropertyDescriptor"))
        assertFalse(script.contains("setVal"))
        assertFalse(script.contains(".focus()"))
        assertFalse(script.contains(".submit("))
        assertFalse(script.contains("requestSubmit"))
        assertFalse(script.contains(".value"))
    }

    @Test fun probeSharesShownLogicWithFillScript() {
        // shown() 是同一份共用 JS 片段：两处拷贝漂移时这里先失败。
        val fill = LoginFill.buildScript("u", "p")
        val probe = LoginFill.buildProbeScript()
        assertEquals(shownFn(fill), shownFn(probe))
        // 密码框选择器也一致：都是第一个可见的 input[type=password]。
        assertTrue(fill.contains("input[type=password]"))
        assertTrue(probe.contains("input[type=password]"))
    }

    @Test fun parseProbeResult() {
        assertTrue(LoginFill.parseProbeResult("true"))
        assertTrue(LoginFill.parseProbeResult("\"true\""))
        assertTrue(LoginFill.parseProbeResult("  true  "))
        assertFalse(LoginFill.parseProbeResult("false"))
        assertFalse(LoginFill.parseProbeResult("\"false\""))
        assertFalse(LoginFill.parseProbeResult(null))
        assertFalse(LoginFill.parseProbeResult(""))
    }

    private fun entry(username: String) = com.seleneling.browser.vault.VaultEntry(
        id = username,
        origin = "https://github.com",
        host = "github.com",
        url = "https://github.com/login",
        username = username,
        passwordBlob = byteArrayOf(),
        createdAt = 0L,
        updatedAt = 0L,
    )

    @Test fun resolveProbeResultFreshTrueShowsEntries() {
        val entries = listOf(entry("alice"))
        assertEquals(
            entries,
            LoginFill.resolveProbeResult(
                tabId = "t1", activeTabId = "t1",
                probedOrigin = "https://github.com",
                currentUrl = "https://github.com/login",
                probeResult = "true",
                entries = entries,
            ),
        )
    }

    @Test fun resolveProbeResultFreshFalseHidesCapsule() {
        // 核心回归：有已保存账号但页面无登录框 → 返回空列表，调用方隐藏胶囊。
        val entries = listOf(entry("alice"))
        assertEquals(
            emptyList<com.seleneling.browser.vault.VaultEntry>(),
            LoginFill.resolveProbeResult(
                tabId = "t1", activeTabId = "t1",
                probedOrigin = "https://github.com",
                currentUrl = "https://github.com/login",
                probeResult = "false",
                entries = entries,
            ),
        )
    }

    @Test fun resolveProbeResultNullResultHidesCapsule() {
        val entries = listOf(entry("alice"))
        assertEquals(
            emptyList<com.seleneling.browser.vault.VaultEntry>(),
            LoginFill.resolveProbeResult(
                tabId = "t1", activeTabId = "t1",
                probedOrigin = "https://github.com",
                currentUrl = "https://github.com/login",
                probeResult = null,
                entries = entries,
            ),
        )
    }

    @Test fun resolveProbeResultStaleTabDiscards() {
        val entries = listOf(entry("alice"))
        // 标签已切走：过期回调，返回 null，调用方不动 fillOffer。
        assertEquals(
            null,
            LoginFill.resolveProbeResult(
                tabId = "t1", activeTabId = "t2",
                probedOrigin = "https://github.com",
                currentUrl = "https://github.com/login",
                probeResult = "true",
                entries = entries,
            ),
        )
    }

    @Test fun resolveProbeResultOriginChangedDiscards() {
        val entries = listOf(entry("alice"))
        // 已导航到别的 origin：过期回调，返回 null，调用方不动 fillOffer。
        assertEquals(
            null,
            LoginFill.resolveProbeResult(
                tabId = "t1", activeTabId = "t1",
                probedOrigin = "https://github.com",
                currentUrl = "https://example.com/",
                probeResult = "true",
                entries = entries,
            ),
        )
    }
}
