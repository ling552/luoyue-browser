package com.seleneling.browser

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.seleneling.browser.ui.FullscreenBackPress
import com.seleneling.browser.ui.IslandAutoCollapseEffect
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 0.3.20：全屏双击返回、灵动工具栏自动收回。
 * 时钟全部可注入 / 虚拟时钟，不用真的等 5 秒、不用真的 sleep。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Release0320Test {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    // —— 全屏双击返回 ——
    @Test fun fullscreenFirstBackPressOnlyShowsHint() {
        var now = 1_000L
        val press = FullscreenBackPress { now }
        assertFalse("第一次按只提示，不退出", press.onBackPressed())
    }

    @Test fun fullscreenDoubleBackWithinTwoSecondsExits() {
        var now = 1_000L
        val press = FullscreenBackPress { now }
        assertFalse(press.onBackPressed())
        now = 1_500L
        assertTrue("2 秒内第二次按退出全屏", press.onBackPressed())
    }

    @Test fun fullscreenBackPressAfterWindowExpiryStays() {
        var now = 1_000L
        val press = FullscreenBackPress { now }
        assertFalse(press.onBackPressed())
        now = 1_000L + 2_001L
        assertFalse("超过 2 秒再按，仍是第一次（不退出）", press.onBackPressed())
        now += 1_000L
        assertTrue("过期后重新开始计，2 秒内再按退出", press.onBackPressed())
    }

    @Test fun fullscreenBackPressResetClearsPreviousPress() {
        var now = 1_000L
        val press = FullscreenBackPress { now }
        assertFalse(press.onBackPressed())
        press.reset()
        now = 1_500L
        assertFalse("reset 后上一次按键清零，这次按是第一次", press.onBackPressed())
    }

    // —— 灵动工具栏自动收回 ——
    @Test fun islandAutoCollapseFiresAfterIdleTimeout() {
        var collapsed = false
        rule.setContent {
            IslandAutoCollapseEffect(
                islandMode = true, collapseAllowed = true, collapsed = false,
                seconds = 5, interactionTick = 0, onCollapse = { collapsed = true },
            )
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(4_000)
        assertFalse("4 秒时还没收回", collapsed)
        rule.mainClock.advanceTimeBy(2_000)
        assertTrue("展开后空闲满 5 秒自动收回", collapsed)
    }

    @Test fun islandAutoCollapseResetsOnInteraction() {
        var collapsed = false
        var tick by mutableStateOf(0)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            IslandAutoCollapseEffect(
                islandMode = true, collapseAllowed = true, collapsed = false,
                seconds = 5, interactionTick = tick, onCollapse = { collapsed = true },
            )
        }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(4_000)
        assertFalse(collapsed)
        tick++ // 展开条上的一次触摸，重启计时
        // 直接改状态不会自动同步：先等重组跑完、LaunchedEffect 按新 tick 重启，再推进时间。
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(4_000)
        assertFalse("触摸后计时重启，4 秒时还没收回", collapsed)
        rule.mainClock.advanceTimeBy(2_000)
        assertTrue("触摸后满 5 秒收回", collapsed)
    }

    @Test fun islandAutoCollapseNeverWhenZero() {
        var collapsed = false
        rule.setContent {
            IslandAutoCollapseEffect(
                islandMode = true, collapseAllowed = true, collapsed = false,
                seconds = 0, interactionTick = 0, onCollapse = { collapsed = true },
            )
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(10_000)
        assertFalse("选“永不”后不收回", collapsed)
    }

    @Test fun islandAutoCollapseDoesNotFireWhenNotExpanded() {
        var collapsed = false
        rule.setContent {
            IslandAutoCollapseEffect(
                islandMode = true, collapseAllowed = true, collapsed = true,
                seconds = 5, interactionTick = 0, onCollapse = { collapsed = true },
            )
        }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(10_000)
        assertFalse("本来就收起时不重复收回", collapsed)
    }

    @Test fun islandAutoCollapseRestartsWhenDurationChanges() {
        var collapsed = false
        var seconds by mutableStateOf(5)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            IslandAutoCollapseEffect(
                islandMode = true, collapseAllowed = true, collapsed = false,
                seconds = seconds, interactionTick = 0, onCollapse = { collapsed = true },
            )
        }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(4_000)
        assertFalse(collapsed)
        seconds = 10 // 设置里把时长改成 10 秒，正在跑的计时按新时长重算
        // 直接改状态不会自动同步：先等重组跑完、LaunchedEffect 按新时长重启，再推进时间。
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(4_000)
        assertFalse("改成 10 秒后，4 秒时还没收回", collapsed)
        rule.mainClock.advanceTimeBy(7_000)
        assertTrue("改成 10 秒后，满 10 秒收回", collapsed)
    }
}
