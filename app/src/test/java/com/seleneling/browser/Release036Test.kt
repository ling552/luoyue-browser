package com.seleneling.browser

import com.seleneling.browser.settings.CapsuleAction
import com.seleneling.browser.settings.CapsuleGestureMap
import com.seleneling.browser.ui.chrome.IslandTransparent
import com.seleneling.browser.ui.chrome.IslandTransparent.PageChrome
import com.seleneling.browser.ui.chrome.IslandTransparent.PageSnap
import com.seleneling.browser.ui.settings.gestureSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Release036Test {

    private val density = 3f
    private val band = 48f * density
    private val screen = 852f * density
    private val nav = 20f * density
    private val bar = 56f * density
    private val threshold = PageSnap.COLLAPSE_THRESHOLD_DP * density

    private data class Viewport(val top: Float, val height: Float) {
        val bottom: Float get() = top + height
        fun barInside(barH: Float, viewportBottom: Float): Boolean =
            bottom - barH >= top - 0.01f && bottom <= viewportBottom + 0.01f
    }

    private fun viewport(progress: Float) = Viewport(
        top = IslandTransparent.pageLayoutTop(band, progress),
        height = IslandTransparent.pageLayoutHeight(screen, band, nav, progress),
    )

    private fun step(
        s: PageSnap,
        scrollY: Float,
        canCollapse: Boolean = true,
        userDriven: Boolean = true,
        fromRelayout: Boolean = false,
    ) = s.onScroll(scrollY, density, canCollapse, userDriven, fromRelayout)

    /** 8d7022e 连续位移在 scrollY=0 时会把 56dp 底栏推出视口。 */
    @Test fun pageSnap_hotScrollDoesNotCreateComposeStateForEveryDelta() {
        val initial = PageSnap()
        val first = initial.onScroll(12f, density, canCollapse = true, userDriven = true,
            updateScrollBaseline = false, previousScrollYPx = 0f)
        assertEquals(initial, first)
        val second = first.onScroll(threshold + 1f, density, canCollapse = true, userDriven = true,
            updateScrollBaseline = false, previousScrollYPx = 12f)
        assertEquals(PageChrome.COLLAPSED, second.chrome)
        assertTrue(second.animating)
    }

    @Test fun translationLayout_clipsFixedBottomBarAtRest() {
        val webH = screen - nav
        val translation = IslandTransparent.pageTranslationY(band, 0f)
        assertEquals(band, translation)
        val barBottom = translation + webH
        val viewportBottom = screen - nav
        val clipped = barBottom - viewportBottom
        val visible = (viewportBottom - (translation + webH - bar)).coerceAtLeast(0f)
        assertTrue("fixed bar must be clipped at rest under 8d7022e translation", clipped > 0f)
        assertEquals(band, clipped, 0.01f)
        assertTrue("only a sliver of the 56dp bar remains visible", visible < bar)
        assertEquals(bar - band, visible, 0.01f)
    }

    @Test fun canCollapse_requiresRangeAfterGrowthStillAboveThreshold() {
        val growth = band
        // (range − growth) 必须 > 48dp；等于不够
        assertFalse(PageSnap.canCollapse(threshold + growth, growth, density))
        assertFalse(PageSnap.canCollapse(threshold + growth - 4f, growth, density))
        assertTrue(PageSnap.canCollapse(threshold + growth + 4f, growth, density))
        assertFalse(PageSnap.canCollapse(threshold, growth, density))
        assertFalse(PageSnap.canCollapse(0f, growth, density))
        assertFalse(PageSnap.canCollapse(threshold + 1f, growth, density)) // 刚超过旧的 48dp 阈值，收起后会被钳到 0
        assertEquals(0f, PageSnap.scrollRangePx(100, 100))
        assertEquals(40f, PageSnap.scrollRangePx(140, 100))
        assertEquals(band, PageSnap.remainingGrowthPx(band, 1f), 0.01f)
        assertEquals(0f, PageSnap.remainingGrowthPx(band, 0f), 0.01f)
        assertEquals(band / 2f, PageSnap.remainingGrowthPx(band, 0.5f), 0.01f)
    }

    /**
     * 原范围约 120dp（96–144dp 危险区）：收起后 WebView 已增高，测得的 range 少了 band。
     * 再按 band 减一次会误判不可收起，onRangeChanged 会立刻展开。尺寸变化和滚动停住都必须保持收起。
     */
    @Test fun pageSnap_collapsedRangeRefreshDoesNotDoubleSubtractBand() {
        val growth = band
        val originalRange = 120f * density
        val collapsedRange = originalRange - growth
        assertTrue(PageSnap.canCollapse(originalRange, PageSnap.remainingGrowthPx(growth, 1f), density))
        // 若错误地在已收起的 range 上再减 band，会判为不可收起
        assertFalse(PageSnap.canCollapse(collapsedRange, growth, density))
        assertTrue(PageSnap.canCollapse(collapsedRange, PageSnap.remainingGrowthPx(growth, 0f), density))

        var s = PageSnap()
        s = step(s, 10f, canCollapse = true)
        s = step(s, threshold + 1f, canCollapse = true)
        assertEquals(PageChrome.COLLAPSED, s.chrome)
        s = s.onAnimationFinished()
        s = s.acknowledgeRelayout((threshold + 1f).coerceAtMost(collapsedRange))
        assertEquals(PageChrome.COLLAPSED, s.chrome)

        // 一次改尺寸（onPagePositioned / resize）
        val canAfterSize = PageSnap.canCollapse(collapsedRange, PageSnap.remainingGrowthPx(growth, 0f), density)
        assertTrue(canAfterSize)
        s = s.onRangeChanged(canAfterSize)
        assertEquals(PageChrome.COLLAPSED, s.chrome)
        assertFalse(s.animating)

        // 一次滚动停住（onScrollSettled）
        val canAfterSettle = PageSnap.canCollapse(collapsedRange, PageSnap.remainingGrowthPx(growth, 0f), density)
        s = s.onRangeChanged(canAfterSettle)
        assertEquals("must stay collapsed after size change and scroll settled", PageChrome.COLLAPSED, s.chrome)
        assertFalse(s.animating)
    }

    @Test fun pageSnap_shortOrBarelyScrollableNeverCollapses() {
        var s = PageSnap()
        s = step(s, 10f)
        s = step(s, threshold + 20f, canCollapse = false)
        assertEquals(PageChrome.EXPANDED, s.chrome)
        assertFalse(s.animating)
        // 不可滚
        s = step(s, 0f, canCollapse = false)
        s = step(s, threshold + 1f, canCollapse = false)
        assertEquals(PageChrome.EXPANDED, s.chrome)
    }

    @Test fun pageSnap_collapsesWhenScrollingUpPast48dp_expandsWhenUserReturnsToTop() {
        var s = PageSnap()
        s = step(s, 20f)
        assertEquals(PageChrome.EXPANDED, s.chrome)
        s = step(s, threshold) // 等于 48dp，不收起
        assertEquals(PageChrome.EXPANDED, s.chrome)
        s = step(s, threshold + 1f)
        assertEquals(PageChrome.COLLAPSED, s.chrome)
        assertTrue(s.animating)

        // 动画中忽略 scrollY（含回到 0）
        s = step(s, 0f)
        assertEquals(PageChrome.COLLAPSED, s.chrome)
        s = s.onAnimationFinished()
        s = s.acknowledgeRelayout(threshold + 1f)
        assertEquals(PageChrome.COLLAPSED, s.chrome)
        assertFalse(s.animating)

        // 用户向下滚再回到 0 → 展开；不要额外下拉
        s = step(s, 80f)
        assertEquals(PageChrome.COLLAPSED, s.chrome)
        s = step(s, 30f)
        assertEquals(PageChrome.COLLAPSED, s.chrome)
        s = step(s, 0f)
        assertEquals(PageChrome.EXPANDED, s.chrome)
        assertTrue(s.animating)
        s = s.onAnimationFinished()
        s = s.acknowledgeRelayout(0f)
        assertEquals(PageChrome.EXPANDED, s.chrome)

        // 已在顶部再下拉（下拉刷新）不改变状态
        s = step(s, -20f)
        assertEquals(PageChrome.EXPANDED, s.chrome)
    }

    @Test fun pageSnap_rangeAroundThresholdPlusGrowth_noCollapseExpandCycle() {
        val growth = band
        val ranges = listOf(threshold + growth - 4f, threshold + growth, threshold + growth + 4f)
        for (range in ranges) {
            val can = PageSnap.canCollapse(range, growth, density)
            var s = PageSnap()
            s = step(s, 10f, canCollapse = can)
            s = step(s, threshold + 1f, canCollapse = can)
            if (range > threshold + growth) {
                assertTrue("range=$range should allow collapse", can)
                assertEquals("range=$range", PageChrome.COLLAPSED, s.chrome)
                s = s.onAnimationFinished()
                // 收起后范围 = range − growth，仍大于阈值；即便钳位到 0 也不得展开
                s = s.acknowledgeRelayout(0f)
                assertEquals(PageChrome.COLLAPSED, s.chrome)
                s = step(s, 0f, canCollapse = can, fromRelayout = true)
                assertEquals(PageChrome.COLLAPSED, s.chrome)
                s = step(s, 0f, canCollapse = can, userDriven = true)
                assertEquals("sitting at 0 after clamp must not expand, range=$range", PageChrome.COLLAPSED, s.chrome)
            } else {
                assertFalse("range=$range must not collapse (would loop)", can)
                assertEquals("range=$range must stay expanded", PageChrome.EXPANDED, s.chrome)
                // 即使随后出现钳位到 0，也保持展开、不抖动
                s = s.acknowledgeRelayout(0f)
                s = step(s, 0f, canCollapse = can, fromRelayout = true)
                assertEquals(PageChrome.EXPANDED, s.chrome)
            }
        }
    }

    @Test fun pageSnap_relayoutClampTo0DoesNotExpand() {
        var s = PageSnap()
        s = step(s, threshold + 8f)
        assertEquals(PageChrome.COLLAPSED, s.chrome)
        s = s.onAnimationFinished()
        // 视口变高，scrollY 被钳到 0
        s = s.acknowledgeRelayout(0f)
        assertEquals(PageChrome.COLLAPSED, s.chrome)
        s = step(s, 0f, userDriven = true, fromRelayout = true)
        assertEquals(PageChrome.COLLAPSED, s.chrome)
        s = step(s, 0f, userDriven = true)
        assertEquals(PageChrome.COLLAPSED, s.chrome)
        s = step(s, 0f, userDriven = false)
        assertEquals(PageChrome.COLLAPSED, s.chrome)
        // 非用户驱动即使从 80 跳到 0 也不展开
        s = s.copy(lastScrollY = 80f)
        s = step(s, 0f, userDriven = false)
        assertEquals(PageChrome.COLLAPSED, s.chrome)
    }

    @Test fun pageSnap_noFlipFlopUnderRelayoutInducedScrollY() {
        var s = PageSnap()
        val heights = mutableListOf<Float>()
        var progress = 1f
        fun record() {
            heights += IslandTransparent.pageLayoutHeight(screen, band, nav, progress)
        }
        record()

        s = step(s, threshold + 4f)
        assertEquals(PageChrome.COLLAPSED, s.chrome)
        progress = 0f
        record()

        val relayoutSeq = listOf(threshold + 4f, 12f, 0f, band - 6f, 30f, 0f, -8f, 48f)
        for (y in relayoutSeq) {
            s = step(s, y, fromRelayout = true)
            assertEquals("relayout scrollY=$y must not flip during animation", PageChrome.COLLAPSED, s.chrome)
            s = step(s, y, userDriven = true)
            assertEquals("animating scrollY=$y must not flip", PageChrome.COLLAPSED, s.chrome)
        }
        s = s.onAnimationFinished()
        s = s.acknowledgeRelayout(0f)
        assertEquals(PageChrome.COLLAPSED, s.chrome)
        s = step(s, 0f, fromRelayout = true)
        assertEquals(PageChrome.COLLAPSED, s.chrome)

        // 用户从中间滚回 0 才展开
        s = step(s, 60f)
        s = step(s, 0f)
        assertEquals(PageChrome.EXPANDED, s.chrome)
        progress = 1f
        record()
        s = s.onAnimationFinished()
        s = s.acknowledgeRelayout(0f)
        s = step(s, threshold + 20f, fromRelayout = true)
        assertEquals(PageChrome.EXPANDED, s.chrome)

        s = step(s, 0f)
        s = step(s, threshold)
        assertEquals(PageChrome.EXPANDED, s.chrome)
        record()
        record()
        assertEquals(
            "layout height may change only at state transitions",
            setOf(
                IslandTransparent.pageLayoutHeight(screen, band, nav, 1f),
                IslandTransparent.pageLayoutHeight(screen, band, nav, 0f),
            ),
            heights.toSet(),
        )
        assertEquals(heights[heights.lastIndex], heights[heights.lastIndex - 1])
        assertTrue(abs(heights[0] - heights[1]) > 1f)
    }

    @Test fun pageLayout_bottomBarFullyInsideViewportInBothStates() {
        val viewportBottom = screen - nav
        for (progress in listOf(1f, 0.5f, 0f)) {
            val v = viewport(progress)
            assertEquals(screen - v.top - nav, v.height, 0.01f)
            assertTrue("bar must fit in viewport at progress=$progress", v.barInside(bar, viewportBottom))
            assertEquals(viewportBottom, v.bottom, 0.01f)
            assertTrue(v.bottom - bar >= v.top)
        }
        val expanded = viewport(1f)
        val collapsed = viewport(0f)
        assertEquals(band, expanded.top, 0.01f)
        assertEquals(0f, collapsed.top, 0.01f)
        assertEquals(screen - band - nav, expanded.height, 0.01f)
        assertEquals(screen - nav, collapsed.height, 0.01f)
        assertTrue(expanded.height < collapsed.height)
    }

    @Test fun gestureSummary_listsGestureThenAction() {
        assertEquals(
            "左滑 前进 · 右滑 后退 · 下滑 刷新 · 双击 标签页",
            gestureSummary(CapsuleGestureMap.DEFAULT),
        )
        val custom = CapsuleGestureMap(
            left = CapsuleAction.BACK,
            right = CapsuleAction.FORWARD,
            down = CapsuleAction.NEW_TAB,
            doubleTap = CapsuleAction.REFRESH,
        )
        assertEquals(
            "左滑 后退 · 右滑 前进 · 下滑 新标签页 · 双击 刷新",
            gestureSummary(custom),
        )
    }
}
