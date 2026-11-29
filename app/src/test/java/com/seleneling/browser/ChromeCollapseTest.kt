package com.seleneling.browser

import com.seleneling.browser.ui.chrome.ChromeCollapseController
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChromeCollapseTest {
    private var now = 1_000L
    private fun controller() = ChromeCollapseController(thresholdPx = 100f, cooldownMs = 300L, clock = { now })

    @Test fun scrollDownPastThresholdCollapses() {
        val c = controller()
        c.onScroll(60, atTop = false, atBottom = false)
        assertFalse(c.collapsed)
        c.onScroll(60, atTop = false, atBottom = false)
        assertTrue(c.collapsed)
    }

    @Test fun scrollUpExpandsAfterHalfThreshold() {
        val c = controller()
        c.onScroll(150, false, false)
        assertTrue(c.collapsed)
        now += 400
        c.onScroll(-30, false, false)
        assertTrue(c.collapsed)
        c.onScroll(-30, false, false)
        assertFalse(c.collapsed)
    }

    @Test fun reachingBottomExpandsSoFixedBarsStayAboveChrome() {
        val c = controller()
        c.onScroll(150, false, false)
        now += 400
        c.onScroll(20, atTop = false, atBottom = true)
        assertFalse(c.collapsed)
    }

    @Test fun reachingTopExpands() {
        val c = controller()
        c.onScroll(150, false, false)
        now += 400
        c.onScroll(-5, atTop = true, atBottom = false)
        assertFalse(c.collapsed)
    }

    @Test fun scrollsDuringCooldownAreIgnored() {
        val c = controller()
        c.onScroll(150, false, false)
        assertTrue(c.collapsed)
        // 收起后网页变高，WebView 自己产生的滚动（含到底）不应立刻又展开
        c.onScroll(-200, atTop = false, atBottom = true)
        assertTrue(c.collapsed)
        now += 400
        c.onScroll(-200, false, false)
        assertFalse(c.collapsed)
    }

    @Test fun directionChangeResetsAccumulation() {
        val c = controller()
        c.onScroll(90, false, false)
        c.onScroll(-10, false, false)
        c.onScroll(90, false, false)
        assertFalse(c.collapsed)
    }

    @Test fun disablingForcesExpandedAndIgnoresScroll() {
        val c = controller()
        c.onScroll(150, false, false)
        assertTrue(c.collapsed)
        c.enabled = false
        assertFalse(c.collapsed)
        now += 400
        c.onScroll(500, false, false)
        assertFalse(c.collapsed)
        c.collapse()
        assertFalse(c.collapsed)
    }
}
