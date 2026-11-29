package com.seleneling.browser

import com.seleneling.browser.settings.BrowsingDataSelection
import com.seleneling.browser.settings.BrowsingDataType
import com.seleneling.browser.settings.planBrowsingDataClear
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClearBrowsingDataTest {
    @Test fun defaultSelectsAllFourTypesInOrder() {
        val selection = BrowsingDataSelection.all
        assertEquals(
            listOf(
                BrowsingDataType.HISTORY,
                BrowsingDataType.CACHE,
                BrowsingDataType.COOKIES,
                BrowsingDataType.SITE_DATA,
            ),
            BrowsingDataType.entries,
        )
        assertTrue(selection.includesHistory)
        assertTrue(selection.includesCache)
        assertTrue(selection.includesCookies)
        assertTrue(selection.includesSiteData)
        assertFalse(selection.isEmpty)
    }

    @Test fun toggleRemovesAndAddsTypes() {
        val none = BrowsingDataSelection.all
            .toggle(BrowsingDataType.HISTORY)
            .toggle(BrowsingDataType.CACHE)
            .toggle(BrowsingDataType.COOKIES)
            .toggle(BrowsingDataType.SITE_DATA)
        assertTrue(none.isEmpty)
        assertFalse(none.includesHistory)
        assertFalse(none.includesCache)
        assertFalse(none.includesCookies)
        assertFalse(none.includesSiteData)

        val onlyHistory = none.toggle(BrowsingDataType.HISTORY)
        assertTrue(onlyHistory.includesHistory)
        assertFalse(onlyHistory.includesCache)
        assertFalse(onlyHistory.includesCookies)
        assertFalse(onlyHistory.includesSiteData)
    }

    @Test fun uncheckingOneKeepsTheOtherThree() {
        val withoutCookies = BrowsingDataSelection.all.toggle(BrowsingDataType.COOKIES)
        assertFalse(withoutCookies.includesCookies)
        assertTrue(withoutCookies.includesHistory)
        assertTrue(withoutCookies.includesCache)
        assertTrue(withoutCookies.includesSiteData)
    }

    @Test fun emptySelectionPlansNothing() {
        val empty = BrowsingDataSelection(emptySet())
        assertTrue(empty.isEmpty)
        assertTrue(planBrowsingDataClear(empty, isIncognito = false).isEmpty)
        assertTrue(planBrowsingDataClear(empty, isIncognito = true).isEmpty)
    }

    @Test fun normalProfilePlanCoversAllSelectedTypes() {
        val plan = planBrowsingDataClear(BrowsingDataSelection.all, isIncognito = false)
        assertTrue(plan.history)
        assertTrue(plan.cache)
        assertTrue(plan.cookies)
        assertTrue(plan.siteData)
        assertFalse(plan.isEmpty)
    }

    @Test fun incognitoNeverClearsCookiesOrSiteData() {
        // CookieManager 是进程级的：隐身侧只能靠独立 Profile / 独立进程关闭时丢弃。
        val plan = planBrowsingDataClear(BrowsingDataSelection.all, isIncognito = true)
        assertFalse(plan.cookies)
        assertFalse(plan.siteData)
        assertTrue(plan.history)
        assertTrue(plan.cache)
    }

    @Test fun incognitoStillHonoursUncheckedHistoryAndCache() {
        val onlyCookies = BrowsingDataSelection.all
            .toggle(BrowsingDataType.HISTORY)
            .toggle(BrowsingDataType.CACHE)
            .toggle(BrowsingDataType.SITE_DATA)
        val plan = planBrowsingDataClear(onlyCookies, isIncognito = true)
        assertTrue(plan.isEmpty)
    }
}
