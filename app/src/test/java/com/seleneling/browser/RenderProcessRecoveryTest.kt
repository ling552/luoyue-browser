package com.seleneling.browser

import com.seleneling.browser.crash.RenderProcessRecovery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 0.3.21：区分「真崩溃」与「被系统杀掉」。
 * didCrash()==false 是系统因内存不足杀掉渲染进程（快速上滑时最容易发生）——
 * 不自动重载，显示恢复界面、等用户点重新加载；否则自动重载会让页面回到顶部、
 * 表单丢失，看起来就像「上滑自动重新加载」。
 */
class RenderProcessRecoveryTest {
    private val now = 100_000L
    private fun tab(url: String = "https://a.test/page", current: Boolean = true) =
        RenderProcessRecovery.MatchedTab("t1", current, url, "A")

    @Test fun realCrashFirstTimeAutoReloads() {
        val plan = RenderProcessRecovery.plan("https://a.test/page", "A", now = now, lastCrashAtMs = null, didCrash = true)
        assertTrue(plan.autoReload)
        assertTrue(plan.showRecovery)
        val d = RenderProcessRecovery.decide(tab(), now = now, lastCrashAtMs = null, didCrash = true)
        assertTrue(d.autoReload)
        assertFalse(d.showRecovery)
        assertNull(d.pendingUrl)
        assertEquals("https://a.test/page", d.recoveryUrl)
    }

    @Test fun killedBySystemDoesNotAutoReloadAndShowsRecovery() {
        val plan = RenderProcessRecovery.plan("https://a.test/page", "A", now = now, lastCrashAtMs = null, didCrash = false)
        assertFalse("被系统杀掉不自动重载", plan.autoReload)
        assertTrue(plan.showRecovery)
        val d = RenderProcessRecovery.decide(tab(), now = now, lastCrashAtMs = null, didCrash = false)
        assertFalse(d.autoReload)
        assertTrue("被杀时显示「页面已崩溃」恢复界面", d.showRecovery)
        assertEquals("https://a.test/page", d.pendingUrl)
        assertEquals("https://a.test/page", d.recoveryUrl)
    }

    @Test fun secondCrashWithinEightSecondsDoesNotAutoReload() {
        val first = now - RenderProcessRecovery.LOOP_WINDOW_MS + 1
        val d = RenderProcessRecovery.decide(tab(), now = now, lastCrashAtMs = first, didCrash = true)
        assertFalse("8 秒内二次崩溃不自动重载（现有 LOOP_WINDOW_MS 语义保持）", d.autoReload)
        assertTrue(d.showRecovery)
    }

    @Test fun crashAfterWindowAutoReloadsAgain() {
        val first = now - RenderProcessRecovery.LOOP_WINDOW_MS - 1
        val d = RenderProcessRecovery.decide(tab(), now = now, lastCrashAtMs = first, didCrash = true)
        assertTrue(d.autoReload)
    }

    @Test fun killedBackgroundTabOnlyRecordsPendingUrl() {
        val d = RenderProcessRecovery.decide(tab(current = false), now = now, lastCrashAtMs = null, didCrash = false)
        assertFalse(d.autoReload)
        assertFalse(d.showRecovery)
        assertEquals("https://a.test/page", d.pendingUrl)
    }

    @Test fun killedBlankUrlHasNoRecoveryPage() {
        val d = RenderProcessRecovery.decide(tab(url = "about:blank"), now = now, lastCrashAtMs = null, didCrash = false)
        assertFalse(d.autoReload)
        assertTrue(d.showRecovery)
        assertEquals("", d.recoveryUrl)
        assertNull(d.pendingUrl)
    }
}
