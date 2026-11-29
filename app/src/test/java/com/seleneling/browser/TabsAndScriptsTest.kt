package com.seleneling.browser

import com.seleneling.browser.script.InstalledScript
import com.seleneling.browser.script.RunAt
import com.seleneling.browser.script.ScriptGrants
import com.seleneling.browser.script.ScriptInjector
import com.seleneling.browser.script.UserScriptParser
import com.seleneling.browser.settings.BrowserSettings
import com.seleneling.browser.settings.HomePageMode
import com.seleneling.browser.tab.PersistedTab
import com.seleneling.browser.tab.PersistedTabs
import com.seleneling.browser.tab.PersistedTabsCodec
import com.seleneling.browser.tab.TabSelection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TabsAndScriptsTest {
    @Test fun tabsCodecRoundTripsWithSpecialCharacters() {
        val state = PersistedTabs(
            listOf(
                PersistedTab("a", "https://example.com/?q=a\tb", "标题\n第二行 \\ 反斜杠"),
                PersistedTab("b", "", ""),
            ),
            activeIndex = 1,
        )
        assertEquals(state, PersistedTabsCodec.decode(PersistedTabsCodec.encode(state)))
    }

    @Test fun tabsCodecToleratesGarbage() {
        assertEquals(0, PersistedTabsCodec.decode(null).tabs.size)
        assertEquals(0, PersistedTabsCodec.decode("v9\t0\nx\ty\tz").tabs.size)
        val clamped = PersistedTabsCodec.decode("v1\t7\nid\thttps://a.test\tA")
        assertEquals(0, clamped.activeIndex)
    }

    @Test fun closingTabsPicksNeighbour() {
        assertEquals(2, TabSelection.afterClose(closedIndex = 2, activeIndex = 2, sizeBefore = 4)) // 右边一个顶上
        assertEquals(2, TabSelection.afterClose(closedIndex = 3, activeIndex = 3, sizeBefore = 4)) // 最后一个 → 左边
        assertEquals(1, TabSelection.afterClose(closedIndex = 0, activeIndex = 2, sizeBefore = 4))
        assertEquals(2, TabSelection.afterClose(closedIndex = 3, activeIndex = 2, sizeBefore = 4))
        assertEquals(-1, TabSelection.afterClose(0, 0, 1))
    }

    @Test fun parserReadsConnectAndDescription() {
        val meta = UserScriptParser.parse(
            """
            // ==UserScript==
            // @name  Demo
            // @description 隐藏广告
            // @match https://www.zhihu.com/*
            // @grant GM_xmlhttpRequest
            // @connect API.example.com
            // @connect *
            // @run-at document-start
            // ==/UserScript==
            """.trimIndent(),
        )
        assertEquals(listOf("api.example.com", "*"), meta.connects)
        assertEquals("隐藏广告", meta.description)
        assertEquals(RunAt.DOCUMENT_START, meta.runAt)
    }

    @Test fun crossOriginOnlyForGrantedDomains() {
        val grants = setOf("GM_xmlhttpRequest")
        val granted = setOf("example.com")
        assertTrue(ScriptGrants.crossOriginAllowed(grants, ScriptGrants.hostAuthorized("api.example.com", granted)))
        assertFalse(ScriptGrants.crossOriginAllowed(grants, ScriptGrants.hostAuthorized("evil-example.com", granted)))
        assertFalse(ScriptGrants.crossOriginAllowed(grants, ScriptGrants.hostAuthorized("example.org", granted)))
        assertFalse(ScriptGrants.hostAuthorized("anything.test", setOf("*")))
        assertFalse(ScriptGrants.crossOriginAllowed(emptySet(), true)) // 没声明 @grant 不给
    }

    @Test fun injectorWrapsAndEscapes() {
        val src = "// ==UserScript==\n// @name X\"</script>\n// @match https://a.test/*\n// ==/UserScript==\nconsole.log(1);"
        val js = ScriptInjector.payload(InstalledScript("id1", src, UserScriptParser.parse(src)), "tok")
        assertTrue(js.contains("console.log(1);"))
        assertFalse(js.contains("GM_xmlhttpRequest(")) // 没 @grant 就不暴露
        assertTrue(js.contains("\\u003c/script>")) // 名字里的 < 被转义
        assertEquals("^https?://", ScriptInjector.patternRegex("<all_urls>"))
        assertTrue(Regex(ScriptInjector.patternRegex("https://*.a.test/*")).containsMatchIn("https://m.a.test/x"))
    }

    @Test fun homePageModes() {
        assertNull(BrowserSettings(homePageMode = HomePageMode.FAVORITES).newTabUrl())
        assertNull(BrowserSettings(homePageMode = HomePageMode.BLANK).newTabUrl())
        assertEquals("https://a.test", BrowserSettings(homePageMode = HomePageMode.CUSTOM, customHomeUrl = "https://a.test").newTabUrl())
        assertFalse(BrowserSettings(allowUserScripts = true, runScriptsInIncognito = false).scriptsAllowed(isIncognito = true))
        assertTrue(BrowserSettings(allowUserScripts = true).scriptsAllowed(isIncognito = false))
    }
}
