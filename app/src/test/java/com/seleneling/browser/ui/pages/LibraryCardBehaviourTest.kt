package com.seleneling.browser.ui.pages

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.seleneling.browser.data.Bookmark
import com.seleneling.browser.ui.theme.LuoyueTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 资料页卡片：短列表收在最后一行 + 16dp，长列表铺到底；删到变短时高度只减不跳。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xxhdpi")
class LibraryCardBehaviourTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun marks(n: Int) = (1..n).map { Bookmark(it.toLong(), "书签 %02d".format(it), "https://s$it.example.com") }

    private fun cardHeight(): Dp = rule.onNodeWithTag(LIBRARY_CARD_TAG).getBoundsInRoot().let { it.bottom - it.top }
    private fun rootHeight(): Dp = rule.onRoot().getBoundsInRoot().let { it.bottom - it.top }

    @Test fun shortListEndsAboveBottom_longListFillsAndShrinksWithoutJumping() {
        val items = mutableStateOf(marks(24))
        rule.setContent { LuoyueTheme { BookmarksPage(items.value, {}, {}, {}, {}) } }
        rule.waitForIdle()
        val longH = cardHeight()
        val root = rootHeight()
        // 长列表：卡片铺到屏幕底（卡片顶 + 高度 = 根高度）。
        val top = rule.onNodeWithTag(LIBRARY_CARD_TAG).getBoundsInRoot().top
        assertEquals(root.value, (top + longH).value, 1f)

        // 逐个删到 3 项，逐帧记录高度：不能出现先变小又变大的跳动。
        rule.mainClock.autoAdvance = false
        val heights = mutableListOf<Float>()
        for (n in 23 downTo 3) {
            items.value = marks(n)
            repeat(4) { rule.mainClock.advanceTimeByFrame(); heights += cardHeight().value }
        }
        repeat(40) { rule.mainClock.advanceTimeByFrame(); heights += cardHeight().value }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        for (i in 1 until heights.size) assertTrue("高度在第 $i 帧回弹：${heights[i - 1]} → ${heights[i]}", heights[i] <= heights[i - 1] + 0.5f)

        // 短列表：3 行 + 顶部 6dp + 底部 16dp，明显短于整卡。
        val shortH = cardHeight()
        assertTrue("短列表卡片应收起：$shortH vs $longH", shortH < longH - 200.dp)
        assertTrue("短列表卡片至少容得下 3 行：$shortH", shortH > 50.dp * 3)
    }

    @Test fun emptyListCardWrapsHint() {
        rule.setContent { LuoyueTheme { BookmarksPage(emptyList(), {}, {}, {}, {}) } }
        rule.waitForIdle()
        val h = cardHeight()
        assertTrue("空态卡片应只包住提示：$h", h > 40.dp && h < 160.dp)
    }
}
