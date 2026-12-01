package com.seleneling.browser.ui.pages

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToIndex
import com.seleneling.browser.data.HistoryEntry
import com.seleneling.browser.data.HistoryGrouping
import com.seleneling.browser.ui.theme.LuoyueTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * 0.3.21 问题 5：历史页悬浮日期——长列表滚动时左上角显示当前分组日期；
 * 短列表 / 空列表不显示；搜索过滤后跟随过滤结果。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xxhdpi")
class HistoryFloatingDateTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val zone = ZoneId.systemDefault()
    private val now = ZonedDateTime.of(LocalDate.now(zone), LocalTime.of(15, 30), zone).toInstant().toEpochMilli()

    /** 今天 15 条 / 昨天 25 条 / 3 天前 15 条；分组头下标：第 0 项今天、第 16 项昨天、第 42 项旧日期。昨天组用 20 分钟间距，25 条共 8 小时 20 分，全在昨天内。 */
    private fun entries(): List<HistoryEntry> {
        val today = (1..15).map { HistoryEntry("https://today$it.example.com/", "今天记录 $it", now - it * 40 * 60_000L, 1) }
        val yesterday = (1..25).map { HistoryEntry("https://yday$it.example.com/", "昨天记录 $it", now - (24 * 60 + it * 20) * 60_000L, 1) }
        val older = (1..15).map { HistoryEntry("https://old$it.example.com/", "旧记录 $it", now - (3 * 24 * 60 + it * 40) * 60_000L, 1) }
        return today + yesterday + older
    }

    private fun show(items: List<HistoryEntry>, initialQuery: String = "") {
        rule.setContent { LuoyueTheme { HistoryPage(items, {}, {}, {}, {}, now = now, initialQuery = initialQuery) } }
        rule.waitForIdle()
    }

    private fun floatingDate() = rule.onNodeWithTag(HISTORY_FLOATING_DATE_TAG)

    @Test fun floatingDateFollowsScroll() {
        val items = entries()
        show(items)
        val groups = HistoryGrouping.group(items, now)
        assertEquals(3, groups.size)
        floatingDate().assertTextEquals(groups[0].label)
        // 第 16 项是「昨天」分组头
        rule.onNodeWithTag(LIBRARY_LIST_TAG).performScrollToIndex(16)
        rule.waitForIdle()
        floatingDate().assertTextEquals(groups[1].label)
        // 第 42 项是第三组分组头
        rule.onNodeWithTag(LIBRARY_LIST_TAG).performScrollToIndex(42)
        rule.waitForIdle()
        floatingDate().assertTextEquals(groups[2].label)
    }

    @Test fun floatingDateHiddenForShortList() {
        show(entries().take(4))
        floatingDate().assertDoesNotExist()
    }

    @Test fun floatingDateHiddenForEmptyList() {
        show(emptyList())
        floatingDate().assertDoesNotExist()
    }

    @Test fun floatingDateFollowsSearchFilter() {
        show(entries(), initialQuery = "昨天记录")
        floatingDate().assertTextEquals("昨天")
    }
}
