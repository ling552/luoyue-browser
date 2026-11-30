package com.seleneling.browser

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import kotlin.math.roundToInt
import com.seleneling.browser.settings.BrowserSettings
import com.seleneling.browser.settings.IslandTuning
import com.seleneling.browser.settings.IslandTuningDraft
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.onAllNodesWithText
import com.seleneling.browser.ui.chrome.IslandRect
import com.seleneling.browser.ui.settings.LocalPreviewCutouts
import com.seleneling.browser.ui.settings.autoGapDp
import com.seleneling.browser.ui.settings.SettingsActions
import com.seleneling.browser.ui.settings.SettingsScreen
import com.seleneling.browser.ui.settings.SettingsSubPage
import com.seleneling.browser.ui.theme.LuoyueTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 设计稿 24b 位置微调：取消 = 丢弃改动、回到进入前的值并退出；保存 = 持久化并退出。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xxhdpi")
class IslandTuningPageTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    // —— 纯逻辑 ——
    @Test fun draftCancelReturnsOriginalAndDropsEdits() {
        val start = IslandTuning(offsetX = 4, offsetY = 0, gap = 30)
        val d = IslandTuningDraft(start)
        d.update { it.copy(offsetX = it.offsetX + 1) }
        d.update { it.copy(offsetY = -3, gap = 50) }
        assertTrue(d.changed)
        assertEquals(IslandTuning(5, -3, 50), d.value)
        assertEquals(start, d.cancel())
        assertEquals(start, d.value)
        assertFalse(d.changed)
    }

    @Test fun draftCancelAfterRestoreAutoStillReturnsOriginal() {
        val start = IslandTuning(offsetX = -7, gap = 12)
        val d = IslandTuningDraft(start)
        d.restoreAuto()
        assertEquals(IslandTuning.AUTO, d.value)
        assertEquals(start, d.cancel())
    }

    @Test fun draftSaveReturnsEditsAndClamps() {
        val d = IslandTuningDraft(IslandTuning.AUTO)
        d.update { it.copy(offsetX = 999, offsetY = -999, gap = 500) }
        assertEquals(IslandTuning(IslandTuning.OFFSET_X_RANGE.last, IslandTuning.OFFSET_Y_RANGE.first, IslandTuning.GAP_RANGE.last), d.save())
        d.restoreAuto()
        assertEquals(IslandTuning.AUTO, d.save())
    }

    @Test fun dragUpdatesOffsetsRoundedAndClamped() {
        val d = IslandTuningDraft(IslandTuning(offsetX = 3, offsetY = 1, gap = 20))
        d.beginDrag()
        d.dragTo(4.4f, -0.6f)
        assertEquals(IslandTuning(7, 0, 20), d.value) // 四舍五入到 dp，留空不变
        d.dragTo(10.5f, 2.5f) // 累计位移，不是增量
        assertEquals(IslandTuning(14, 4, 20), d.value)
        d.dragTo(1000f, -1000f)
        assertEquals(IslandTuning(IslandTuning.OFFSET_X_RANGE.last, IslandTuning.OFFSET_Y_RANGE.first, 20), d.value)
        d.endDrag()
        // 第二次拖动从当前值起算
        d.beginDrag(); d.dragTo(-5f, 3f); d.endDrag()
        assertEquals(IslandTuning(IslandTuning.OFFSET_X_RANGE.last - 5, IslandTuning.OFFSET_Y_RANGE.first + 3, 20), d.value)
    }

    @Test fun dragThenCancelRestoresOriginal() {
        val start = IslandTuning(offsetX = -2, offsetY = 5)
        val d = IslandTuningDraft(start)
        d.beginDrag(); d.dragTo(12f, -3f); d.endDrag()
        assertTrue(d.changed)
        assertEquals(start, d.cancel())
        assertEquals(start, d.value)
    }

    @Test fun dragThenSaveReturnsDraggedValue() {
        val d = IslandTuningDraft(IslandTuning.AUTO)
        d.beginDrag(); d.dragTo(-8.2f, 2.9f); d.endDrag()
        d.update { it.copy(offsetX = it.offsetX + 1) } // ±1dp 与拖动共用同一份草稿
        assertEquals(IslandTuning(offsetX = -7, offsetY = 3), d.save())
    }

    // —— 界面 ——
    private var settings by mutableStateOf(BrowserSettings(islandTuning = IslandTuning(offsetX = 2)))
    private var updates = 0

    private fun open() = rule.setContent {
        LuoyueTheme {
            SettingsScreen(settings, "晨雾", false, SettingsActions({}, {}, { f -> updates++; settings = f(settings) }, {}, {}), SettingsSubPage.ISLAND_TUNING)
        }
    }

    /** 设置页「中间留空宽度」的自动值与 24b 微调页的自动值来自同一个计算（挖孔宽 + 两边各 5dp）。 */
    private fun autoGapOnBothPages(holeDp: Float?): Int {
        var expected = -1
        settings = BrowserSettings()
        rule.setContent {
            val d = LocalDensity.current.density
            val holes = listOfNotNull(holeDp?.let { IslandRect((196.5f - it / 2) * d, 10 * d, (196.5f + it / 2) * d, (10 + it) * d) })
            expected = autoGapDp(393 * d, holes, d)
            CompositionLocalProvider(LocalPreviewCutouts provides holes) {
                LuoyueTheme {
                    SettingsScreen(settings, "晨雾", false, SettingsActions({}, {}, { f -> settings = f(settings) }, {}, {}), SettingsSubPage.TOOLBAR_POSITION)
                }
            }
        }
        rule.waitForIdle()
        // 0.3.20：页里多了“自动收回”分区，“中间留空宽度”行可能被顶出可视区，先滚到它再断言。
        rule.onNodeWithText("自动 $expected dp").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("调整位置（在真实屏幕上调）").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("中间留空宽度").assertIsDisplayed()
        assertTrue(rule.onAllNodesWithText("$expected dp", substring = true).fetchSemanticsNodes().isNotEmpty())
        val slider = rule.onNodeWithContentDescription("中间留空宽度").fetchSemanticsNode()
        assertEquals(expected.toFloat(), slider.config[SemanticsProperties.ProgressBarRangeInfo].current, 0.01f)
        return expected
    }

    @Test fun autoGapIsTheSameOnSettingsAndTuningPages() {
        assertEquals(30, autoGapOnBothPages(20f))
    }

    @Test fun autoGapFollowsTheCutoutWidth() {
        assertEquals(42, autoGapOnBothPages(32f))
    }

    @Test fun autoGapIsZeroWithoutCutout() {
        assertEquals(0, autoGapOnBothPages(null))
    }

    @Test fun cancelButtonDiscardsStepEditsAndLeaves() {
        open()
        repeat(3) { rule.onNodeWithContentDescription("水平偏移 加 1dp").performClick() }
        rule.onNodeWithContentDescription("垂直偏移 减 1dp").performClick()
        rule.onNodeWithText("5 dp").assertIsDisplayed() // 草稿实时生效
        rule.onNodeWithText("取消").performClick()
        assertEquals(0, updates)
        assertEquals(IslandTuning(offsetX = 2), settings.islandTuning)
        rule.onNodeWithText("浏览网页时收成灵动工具栏").assertIsDisplayed() // 已退回工具栏位置页
    }

    @Test fun cancelAfterRestoreAutoKeepsPreviousValue() {
        open()
        rule.onNodeWithText("恢复自动对准").performClick()
        rule.onNodeWithText("取消").performClick()
        assertEquals(IslandTuning(offsetX = 2), settings.islandTuning)
    }

    private fun sliderValue(label: String): Int =
        rule.onNodeWithContentDescription(label).fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current.roundToInt()

    /** 从药丸中心按住拖动 [dxDp]/[dyDp]（超过触摸阈值后才算拖动）。 */
    private fun dragPill(dxDp: Float, dyDp: Float) {
        val d = rule.density.density
        rule.onNodeWithContentDescription("拖动药丸调整位置").performTouchInput {
            val start = Offset(width / 2f, 22f * d) // 药丸大致在顶部、屏幕中间
            down(start)
            repeat(10) { i -> moveTo(start + Offset(dxDp * d * (i + 1) / 10f, dyDp * d * (i + 1) / 10f)) }
            up()
        }
        rule.waitForIdle()
    }

    @Test fun draggingThePillUpdatesOffsetsAndSliders() {
        open()
        dragPill(40f, 8f)
        val x = sliderValue("水平偏移")
        val y = sliderValue("垂直偏移")
        assertTrue("x=$x", x in 2 + 20..2 + 40) // 减去触摸阈值后的位移
        assertTrue("y=$y", y in 1..8)
        rule.onNodeWithText("$x dp").assertIsDisplayed() // 数值同步显示
        assertEquals(0, updates)
    }

    @Test fun dragThenCancelKeepsPreviousValue() {
        open()
        dragPill(-30f, 5f)
        assertTrue(sliderValue("水平偏移") < 2)
        rule.onNodeWithText("取消").performClick()
        assertEquals(0, updates)
        assertEquals(IslandTuning(offsetX = 2), settings.islandTuning)
    }

    @Test fun dragThenSavePersistsDraggedOffsets() {
        open()
        dragPill(40f, 6f)
        val x = sliderValue("水平偏移")
        val y = sliderValue("垂直偏移")
        rule.onNodeWithText("保存").performClick()
        assertEquals(1, updates)
        assertEquals(IslandTuning(offsetX = x, offsetY = y), settings.islandTuning)
        assertTrue(x > 2 && y > 0)
    }

    @Test fun dragStartingAwayFromThePillDoesNothing() {
        open()
        val d = rule.density.density
        rule.onNodeWithContentDescription("拖动药丸调整位置").performTouchInput {
            val start = Offset(width / 2f, 300f * d) // 网页中部
            down(start); repeat(10) { i -> moveTo(start + Offset(4f * d * (i + 1), 0f)) }; up()
        }
        assertEquals(2, sliderValue("水平偏移"))
    }

    @Test fun saveButtonPersistsAndLeaves() {
        open()
        rule.onNodeWithContentDescription("中间留空宽度 加 1dp").performClick()
        rule.onNodeWithContentDescription("水平偏移 减 1dp").performClick()
        rule.onNodeWithText("保存").performClick()
        assertEquals(1, updates)
        assertEquals(1, settings.islandTuning.offsetX)
        assertTrue(settings.islandTuning.gap != null)
        rule.onNodeWithText("浏览网页时收成灵动工具栏").assertIsDisplayed()
    }

    // —— 0.3.20：灵动工具栏自动收回时长 ——
    @Test fun autoCollapseDefaultIsFiveSeconds() {
        assertEquals(5, BrowserSettings().islandAutoCollapseSeconds)
    }

    @Test fun autoCollapseRowShowsOnlyWhenDynamicToolbarActive() {
        // 灵动工具栏开启时显示“自动收回”选项，默认 5 秒；点选 10 秒写入设置
        settings = BrowserSettings()
        rule.setContent {
            LuoyueTheme {
                SettingsScreen(settings, "晨雾", false, SettingsActions({}, {}, { f -> settings = f(settings) }, {}, {}), SettingsSubPage.TOOLBAR_POSITION)
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("自动收回").assertIsDisplayed()
        rule.onNodeWithText("5 秒").assertIsDisplayed()
        rule.onNodeWithText("10 秒").performClick()
        rule.waitForIdle()
        assertEquals(10, settings.islandAutoCollapseSeconds)
        // 灵动工具栏关掉后不再显示
        settings = BrowserSettings(dynamicToolbar = false)
        rule.waitForIdle()
        rule.onAllNodesWithText("自动收回").assertCountEquals(0)
    }
}
