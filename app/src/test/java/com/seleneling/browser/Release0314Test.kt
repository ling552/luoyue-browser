package com.seleneling.browser

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.seleneling.browser.translate.PageTranslateState
import com.seleneling.browser.translate.TranslateAccentColor
import com.seleneling.browser.translate.TranslateConfig
import com.seleneling.browser.translate.TranslateKeyStore
import com.seleneling.browser.translate.TranslateMarkColor
import com.seleneling.browser.translate.TranslateMemoryCache
import com.seleneling.browser.translate.TranslateStore
import com.seleneling.browser.translate.TranslateTargetLang
import com.seleneling.browser.translate.TranslateTextStyle
import com.seleneling.browser.translate.WebPageTranslator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class Release0314Test {

    @Test
    fun styleCssKeepsOriginalTextColorAndHuggingUnderlineWithinHalfPx() {
        for (style in listOf(TranslateTextStyle.DASHED, TranslateTextStyle.SOLID, TranslateTextStyle.DOTTED)) {
            val css = WebPageTranslator.buildStyleCss(style, TranslateAccentColor.CORAL)
            assertTrue("Expected inline display for $style", css.contains(".ly-tr-text{display:inline;color:inherit;"))
            assertTrue("Expected <=0.5px offset for $style", css.contains("text-underline-offset:0.5px"))
            assertFalse("Must not override text color with accent for $style", css.contains(TranslateAccentColor.CORAL.textLightCss))
            assertFalse("Must not override dark text color with accent for $style", css.contains(TranslateAccentColor.CORAL.textDarkCss))
            assertFalse("Must not use full-width block border-bottom for $style", css.contains("border-bottom:"))
        }
        val bgCss = WebPageTranslator.buildStyleCss(TranslateTextStyle.BACKGROUND, TranslateAccentColor.BLUE, "#FF5722")
        assertTrue(bgCss.contains("color:inherit"))
        assertTrue(bgCss.contains("rgba(255,87,34,0.15)"))
    }

    @Test
    fun startScriptUsesTextNodeTreeWalkerAndMutationObserver() {
        val jsOn = WebPageTranslator.buildStartScript(
            token = "tok",
            mode = "translated_only",
            gen = 1,
            textStyle = TranslateTextStyle.DOTTED,
            accentColor = TranslateAccentColor.CORAL,
            customMarkHex = "#E11D48",
            autoObserveDynamic = true,
        )
        assertTrue("Must walk Text nodes to preserve sibling svg/img icons", jsOn.contains("createTreeWalker"))
        assertTrue("Must target NodeFilter.SHOW_TEXT", jsOn.contains("NodeFilter.SHOW_TEXT"))
        assertTrue("Must observe dynamic text via MutationObserver", jsOn.contains("MutationObserver"))
        assertTrue("Must enable AUTO_OBSERVE when flag is true", jsOn.contains("var AUTO_OBSERVE = true;"))
        assertFalse("Must not swallow whole li children via innerHTML", jsOn.contains("item.el.firstChild"))

        val jsOff = WebPageTranslator.buildStartScript(
            token = "tok",
            mode = "bilingual",
            gen = 2,
            autoObserveDynamic = false,
        )
        assertTrue("Must disable AUTO_OBSERVE when flag is false", jsOff.contains("var AUTO_OBSERVE = false;"))
    }

    @Test
    fun customMarkColorHexNormalizationAndFallback() {
        assertEquals("#FF6B35", TranslateMarkColor.normalizeHex("ff6b35"))
        assertEquals("#0A84FF", TranslateMarkColor.normalizeHex(" #0a84ff "))
        assertNull(TranslateMarkColor.normalizeHex("#12345"))
        assertNull(TranslateMarkColor.normalizeHex("not-a-color"))

        val custom = TranslateMarkColor.resolve(TranslateAccentColor.BLUE, "#12AB34")
        assertTrue(custom.isCustom)
        assertEquals("#12AB34", custom.lightCss)
        assertEquals(0xFF12AB34L, custom.swatchArgb)

        val fallback = TranslateMarkColor.resolve(TranslateAccentColor.CORAL, "bad")
        assertFalse(fallback.isCustom)
        assertEquals(TranslateAccentColor.CORAL.lightCss, fallback.lightCss)
    }

    @Test
    fun pageTranslateProgressFractionSemantics() {
        assertNull(PageTranslateState(active = false).progressFraction)
        assertEquals(1f, PageTranslateState(active = true, translating = false, translatedCount = 50, totalCount = 50).progressFraction)
        val mid = PageTranslateState(active = true, translating = true, translatedCount = 32, totalCount = 64).progressFraction!!
        assertEquals(0.5f, mid, 0.001f)
        val start = PageTranslateState(active = true, translating = true, translatedCount = 0, totalCount = 64).progressFraction!!
        assertTrue("Starting progress should be visible (>=0.08)", start >= 0.08f)
    }

    @Test
    fun translateMemoryCachePersistsAndEvictsLru() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val file = File(ctx.cacheDir, "test_tr_memory_${System.nanoTime()}.json")
        try {
            val cache = TranslateMemoryCache(file, maxSites = 2, maxEntriesPerSite = 2)
            cache.putAll("https://github.com/ling552", TranslateTargetLang.ZH_CN, listOf("Home" to "首页", "Feed" to "订阅"))
            val hits = cache.lookup("github.com", TranslateTargetLang.ZH_CN, listOf("Home", "Projects", "Feed"))
            assertEquals(mapOf(0 to "首页", 2 to "订阅"), hits)

            // Reload from disk verifies persistence（0.3.23 起 putAll 只记脏、
            // 需显式 flush 才落盘，页翻译结束时由调用方 flush）。
            cache.flush()
            val reloaded = TranslateMemoryCache(file, maxSites = 2, maxEntriesPerSite = 2)
            assertEquals(mapOf(0 to "首页"), reloaded.lookup("github.com", TranslateTargetLang.ZH_CN, listOf("Home")))

            // LRU eviction beyond maxEntriesPerSite=2
            reloaded.putAll("github.com", TranslateTargetLang.ZH_CN, listOf("Issues" to "问题"))
            val afterEvict = reloaded.lookup("github.com", TranslateTargetLang.ZH_CN, listOf("Home", "Feed", "Issues"))
            assertEquals(2, afterEvict.size)
            assertEquals("问题", afterEvict[2])

            reloaded.clearAll()
            assertEquals(0 to 0, reloaded.stats())
            assertTrue(reloaded.lookup("github.com", TranslateTargetLang.ZH_CN, listOf("Issues")).isEmpty())
        } finally {
            file.delete()
        }
    }

    @Test
    fun translateStorePersistsAutoTranslateMemoryAndCustomColor() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val prefs = ctx.getSharedPreferences("tr_store_0314_${System.nanoTime()}", Context.MODE_PRIVATE)
        val store = TranslateStore(prefs, TranslateKeyStore.of(ctx))
        // Default autoTranslateDynamic is true per 0.3.14 requirement
        assertTrue(store.current.autoTranslateDynamic)
        assertTrue(store.current.rememberSiteTranslations)
        assertNull(store.current.customMarkColorHex)

        store.setAutoTranslateDynamic(false)
        store.setRememberSiteTranslations(false)
        store.setCustomMarkColor("#e11d48")
        assertFalse(store.current.autoTranslateDynamic)
        assertFalse(store.current.rememberSiteTranslations)
        assertEquals("#E11D48", store.current.customMarkColorHex)

        // Selecting a preset accent clears custom hex
        store.setAccentColor(TranslateAccentColor.TEAL)
        assertNull(store.current.customMarkColorHex)
        assertEquals(TranslateAccentColor.TEAL, store.current.accentColor)
    }
}
