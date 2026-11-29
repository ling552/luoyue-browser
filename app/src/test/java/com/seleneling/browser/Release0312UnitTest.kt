package com.seleneling.browser

import com.seleneling.browser.script.InstalledScript
import com.seleneling.browser.script.RunAt
import com.seleneling.browser.script.UserScriptMeta
import com.seleneling.browser.settings.BrowserSettings
import com.seleneling.browser.settings.CapsuleAction
import com.seleneling.browser.settings.CapsuleActionPickerItems
import com.seleneling.browser.tab.TabBackAction
import com.seleneling.browser.tab.TabBackPolicy
import com.seleneling.browser.tab.TabRestorePolicy
import com.seleneling.browser.translate.FreeTranslateEngine
import com.seleneling.browser.translate.PresetAiProviders
import com.seleneling.browser.translate.TranslateClient
import com.seleneling.browser.translate.TranslateConfig
import com.seleneling.browser.translate.TranslateHttpResponse
import com.seleneling.browser.translate.TranslateHttpTransport
import com.seleneling.browser.translate.TranslateResult
import com.seleneling.browser.translate.TranslateTargetLang
import com.seleneling.browser.translate.TranslateUrlPolicy
import com.seleneling.browser.translate.UrlValidation
import com.seleneling.browser.ui.menu.MainMenuActions
import com.seleneling.browser.ui.menu.MainMenuState
import com.seleneling.browser.ui.menu.MenuCellKind
import com.seleneling.browser.ui.menu.mainMenuCells
import com.seleneling.browser.ui.scripts.collectScriptCorsEntries
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Release0312UnitTest {

    // --- 1. 返回键误跳主页修复 ---

    @Test
    fun startupPruneKeepsPendingRestoreIds() {
        val keep = TabRestorePolicy.liveIdsForStartupPrune(
            currentIds = setOf("fresh-1"),
            pendingRestoreIds = setOf("old-1", "old-2"),
        )
        assertEquals(setOf("fresh-1", "old-1", "old-2"), keep)
    }

    @Test
    fun decideWithNavigationStopsLoadingBeforeGoingHome() {
        val action = TabBackPolicy.decideWithNavigation(
            editing = false,
            showFind = false,
            showHome = false,
            canGoBack = false,
            openerStillOpen = false,
            loadingPendingNavigation = true,
        )
        assertEquals(TabBackAction.STOP_LOADING, action)
    }

    @Test
    fun decideWithNavigationStillPrefersGoBackWhenHistoryExists() {
        val action = TabBackPolicy.decideWithNavigation(
            editing = false,
            showFind = false,
            showHome = false,
            canGoBack = true,
            openerStillOpen = true,
            loadingPendingNavigation = true,
        )
        assertEquals(TabBackAction.GO_BACK_IN_PAGE, action)
    }

    @Test
    fun backStepsSkipsAboutBlankAndDuplicateRedirectEntries() {
        val urls = listOf(
            "https://example.com/list",
            "about:blank",
            "https://example.com/article",
            "https://example.com/article",
        )
        assertEquals(-3, TabBackPolicy.backStepsToPreviousEntry(urls, 3))
        assertEquals(0, TabBackPolicy.backStepsToPreviousEntry(listOf("about:blank", "https://a.com"), 1))
    }

    // --- 2. 菜单自动向前补位 + 网页翻译格 ---

    @Test
    fun mainMenuNeverContainsEmptyPlaceholderOnHomeOrHttpPage() {
        val onHome = mainMenuCells(
            MainMenuState(
                isIncognito = false,
                desktopMode = false,
                siteProtection = true,
                hasPage = false,
                include039Cells = true,
                httpPage = false,
                includeTranslateCell = true,
            ),
            MainMenuActions(),
        )
        assertTrue(onHome.none { it.kind is MenuCellKind.Empty })
        assertTrue(onHome.none { it.label == "网页源码" })
        assertTrue(onHome.none { it.label == "网页翻译" })

        val onHttp = mainMenuCells(
            MainMenuState(
                isIncognito = false,
                desktopMode = false,
                siteProtection = true,
                hasPage = true,
                include039Cells = true,
                httpPage = true,
                includeTranslateCell = true,
                translating = true,
            ),
            MainMenuActions(),
        )
        assertTrue(onHttp.none { it.kind is MenuCellKind.Empty })
        val translateCell = onHttp.first { it.label == "网页翻译" }
        assertEquals(MenuCellKind.Toggle(true), translateCell.kind)
        assertTrue(onHttp.any { it.label == "网页源码" })
    }

    // --- 3. 内置网页翻译（URL 安全、Key 脱敏、响应解析、手势注册） ---

    @Test
    fun translateUrlPolicyEnforcesHttpsExceptLocalLan() {
        assertTrue(TranslateUrlPolicy.validate("https://api.deepseek.com/v1") is UrlValidation.Valid)
        val local = TranslateUrlPolicy.validate("http://127.0.0.1:11434/v1")
        assertTrue(local is UrlValidation.Valid && local.localHttpWarning != null)
        val lan = TranslateUrlPolicy.validate("http://192.168.1.10:8080/v1")
        assertTrue(lan is UrlValidation.Valid && lan.localHttpWarning != null)
        assertTrue(TranslateUrlPolicy.validate("http://api.openai.com/v1") is UrlValidation.Invalid)
        assertTrue(TranslateUrlPolicy.validate("http://10.evil.com/v1") is UrlValidation.Invalid)
        assertTrue(TranslateUrlPolicy.validate("http://192.168.evil.com/v1") is UrlValidation.Invalid)
        assertTrue(TranslateUrlPolicy.validate("ftp://example.com") is UrlValidation.Invalid)
    }

    @Test
    fun maskApiKeyHidesSecretMiddle() {
        val masked = TranslateUrlPolicy.maskApiKey("sk-1234567890abcdef")
        assertFalse(masked.contains("567890"))
        assertTrue(masked.startsWith("sk-"))
        assertTrue(masked.endsWith("cdef"))
    }

    @Test
    fun translateClientParsesGoogleMyMemoryOpenAiAnthropicGeminiAndCaches() {
        var calls = 0
        val client = TranslateClient(
            transport = object : TranslateHttpTransport {
                override fun request(
                    url: String,
                    method: String,
                    headers: Map<String, String>,
                    body: String?,
                    timeoutMs: Int,
                ): TranslateHttpResponse {
                    calls++
                    return when {
                        url.contains("translate.googleapis.com") ->
                            TranslateHttpResponse(200, """[[["你好世界","Hello world",null,null,10]],null,"en"]""")
                        url.contains("mymemory") ->
                            TranslateHttpResponse(200, """{"responseData":{"translatedText":"早上好"},"responseStatus":200}""")
                        url.contains("deepseek.com") ->
                            TranslateHttpResponse(200, "{\"choices\":[{\"message\":{\"content\":\"[\\\"人工智能翻译\\\"]\"}}]}")
                        url.contains("anthropic.com") ->
                            TranslateHttpResponse(200, "{\"content\":[{\"type\":\"text\",\"text\":\"[\\\"克劳德翻译\\\"]\"}]}")
                        url.contains("generativelanguage.googleapis.com") ->
                            TranslateHttpResponse(200, """{"candidates":[{"content":{"parts":[{"text":"[\"双子座翻译\"]"}]}}]}""")
                        else -> TranslateHttpResponse(404, "")
                    }
                }
            },
        )

        val googleCfg = TranslateConfig(activeEngineId = FreeTranslateEngine.GOOGLE.id, targetLang = TranslateTargetLang.ZH_CN)
        val r1 = client.translateBatch(listOf("Hello world"), googleCfg, null)
        assertEquals(TranslateResult.Success(listOf("你好世界")), r1)
        // 缓存命中，不发二次请求
        val r1Cached = client.translateBatch(listOf("Hello world"), googleCfg, null)
        assertEquals(TranslateResult.Success(listOf("你好世界")), r1Cached)
        assertEquals(1, calls)

        val mmCfg = TranslateConfig(activeEngineId = FreeTranslateEngine.MYMEMORY.id, targetLang = TranslateTargetLang.ZH_CN)
        assertEquals(TranslateResult.Success(listOf("早上好")), client.translateBatch(listOf("Good morning"), mmCfg, null))

        val ds = PresetAiProviders.ALL.first { it.id == "ai_deepseek" }
        val dsCfg = TranslateConfig(activeEngineId = ds.id, targetLang = TranslateTargetLang.ZH_CN)
        assertEquals(TranslateResult.Success(listOf("人工智能翻译")), client.translateBatch(listOf("AI translate"), dsCfg, "sk-test"))

        val claude = PresetAiProviders.ALL.first { it.id == "ai_claude" }
        val claudeCfg = TranslateConfig(activeEngineId = claude.id, targetLang = TranslateTargetLang.ZH_CN)
        assertEquals(TranslateResult.Success(listOf("克劳德翻译")), client.translateBatch(listOf("Claude translate"), claudeCfg, "sk-ant"))

        val gemini = PresetAiProviders.ALL.first { it.id == "ai_gemini" }
        val geminiCfg = TranslateConfig(activeEngineId = gemini.id, targetLang = TranslateTargetLang.ZH_CN)
        assertEquals(TranslateResult.Success(listOf("双子座翻译")), client.translateBatch(listOf("Gemini translate"), geminiCfg, "AIza-test"))
    }

    @Test
    fun capsuleActionIncludesTranslate() {
        assertTrue(CapsuleAction.TRANSLATE in CapsuleActionPickerItems)
    }

    // --- 4. 脚本跨域默认开启 + 叠卡条目收集 ---

    @Test
    fun scriptCrossOriginDefaultsToAllowAndCollectsDeclaredHosts() {
        assertTrue(BrowserSettings().scriptCrossOriginDefaultAllow)
        val script = InstalledScript(
            id = "s1",
            source = "// ==UserScript==",
            meta = UserScriptMeta(
                name = "示例脚本",
                version = "1.0",
                description = "",
                matches = listOf("https://*/*"),
                excludes = emptyList(),
                runAt = RunAt.DOCUMENT_END,
                grants = setOf("GM_xmlhttpRequest"),
                connects = listOf("api.example.com", "cdn.example.com", "*"),
            ),
            enabled = true,
            grantedHosts = setOf("api.example.com"),
            sourceUrl = null,
            installedAt = 1L,
        )
        val entries = collectScriptCorsEntries(listOf(script))
        assertEquals(2, entries.size)
        assertTrue(entries.first { it.host == "api.example.com" }.granted)
        assertFalse(entries.first { it.host == "cdn.example.com" }.granted)
    }
}
