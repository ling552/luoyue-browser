package com.seleneling.browser

import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import com.seleneling.browser.contextmenu.HitBridge
import com.seleneling.browser.ui.chrome.HandleZoneFrame
import com.seleneling.browser.ui.chrome.IslandRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 0.3.15：滑动时网页自动刷新 / 重载。
 * 根因（把手区下拉刷新）：[HitBridge.touchScrollAtTop] 在每次按下时复位为 true，
 * 而内嵌滚动容器 / iframe 的「是否在顶部」要靠 JS touchstart 报告才知道；
 * 报告到达前 [HandleZoneFrame] 就按复位默认值把刷新锁死，松手即误刷新——滚动位置与表单数据随重载清空。
 * 修复：下拉刷新只能用本次触点已收到的 JS 报告（[HitBridge.atTopForPull]），
 * 未收到报告时 [HandleZoneFrame.pullReady] 为 false，ACTION_MOVE 不判断、不取消，等下一帧。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Release0315Test {

    @Test fun hitBridgeVerdictIsFailClosedUntilJsReports() {
        val hb = HitBridge()
        // 初始：没有任何报告，拉取判定一律为假
        assertFalse(hb.pullVerdictReady())
        assertFalse(hb.atTopForPull())
        // JS 报告顶部
        hb.reportTouchAtTop(true)
        assertTrue(hb.pullVerdictReady())
        assertTrue(hb.atTopForPull())
        // 新一次按下：复位，等本次触点的报告
        hb.onTouchDown(10f, 10f)
        assertFalse(hb.pullVerdictReady())
        assertFalse(hb.atTopForPull())
        // 原始字段仍复位为 true（兼容旧逻辑），但拉取判定只看 fail-closed 的 helper
        assertTrue(hb.touchScrollAtTop)
        // JS 报告内嵌容器不在顶部
        hb.reportTouchAtTop(false)
        assertTrue(hb.pullVerdictReady())
        assertFalse(hb.atTopForPull())
        // 导航后复位
        hb.onNavigation()
        assertFalse(hb.pullVerdictReady())
        assertFalse(hb.atTopForPull())
    }

    /** 按 BrowserScreen 的真实接线搭一个把手区：根 WebView 已在顶部，顶部判定只看桥的报告。 */
    private class PullRig(ctx: android.content.Context, val hb: HitBridge) {
        val d = ctx.resources.displayMetrics.density
        val frame = HandleZoneFrame(ctx)
        var pulls = 0

        init {
            val child = View(ctx)
            // 模拟 WebView 的 onTouchListener：ACTION_DOWN 到达时调用 bridge.onTouchDown 复位
            child.setOnTouchListener { _, ev ->
                if (ev.actionMasked == MotionEvent.ACTION_DOWN) hb.onTouchDown(ev.x, ev.y)
                false
            }
            frame.addView(child, FrameLayout.LayoutParams(400, 800))
            frame.measure(
                View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
            )
            frame.layout(0, 0, 400, 800)
            frame.zone = IslandRect(0f, 0f, 400f, 44f * d)
            frame.canPullOnDown = { true } // 根 WebView 已回顶
            frame.canPull = { hb.atTopForPull() }
            frame.pullReady = { hb.pullVerdictReady() }
            frame.onPull = { pulls++ }
        }

        fun send(action: Int, xDp: Float, yDp: Float) {
            val ev = MotionEvent.obtain(0L, 0L, action, xDp * d, yDp * d, 0)
            frame.dispatchTouchEvent(ev)
            ev.recycle()
        }
    }

    private fun rig(): PullRig {
        val ctx = RuntimeEnvironment.getApplication()
        return PullRig(ctx, HitBridge())
    }

    // 回归：JS 报告没到就下拉 80dp 再松手，不应刷新（0.3.14 及之前会用复位默认值误触发）。
    @Test fun pullDoesNotFireBeforeJsVerdictArrives() {
        val r = rig()
        r.send(MotionEvent.ACTION_DOWN, 100f, 10f)
        r.send(MotionEvent.ACTION_MOVE, 100f, 90f)
        r.send(MotionEvent.ACTION_UP, 100f, 90f)
        assertEquals("未收到 JS 报告时不应触发刷新", 0, r.pulls)
    }

    // JS 报告顶部后下拉，正常触发（功能保留）。
    @Test fun pullFiresAfterFreshPositiveVerdict() {
        val r = rig()
        r.send(MotionEvent.ACTION_DOWN, 100f, 10f)
        r.hb.reportTouchAtTop(true)
        r.send(MotionEvent.ACTION_MOVE, 100f, 90f)
        r.send(MotionEvent.ACTION_UP, 100f, 90f)
        assertEquals(1, r.pulls)
    }

    // 报告来得晚：第一帧 MOVE 不判断、不取消，等报告到后再算，仍能触发。
    @Test fun pullWaitsForLateVerdictThenFires() {
        val r = rig()
        r.send(MotionEvent.ACTION_DOWN, 100f, 10f)
        r.send(MotionEvent.ACTION_MOVE, 100f, 40f)
        r.hb.reportTouchAtTop(true)
        r.send(MotionEvent.ACTION_MOVE, 100f, 90f)
        r.send(MotionEvent.ACTION_UP, 100f, 90f)
        assertEquals("报告迟到也不应把手势取消掉", 1, r.pulls)
    }

    // JS 报告内嵌容器不在顶部：下拉应取消。
    @Test fun pullCancelledByFreshNegativeVerdict() {
        val r = rig()
        r.send(MotionEvent.ACTION_DOWN, 100f, 10f)
        r.hb.reportTouchAtTop(false)
        r.send(MotionEvent.ACTION_MOVE, 100f, 90f)
        r.send(MotionEvent.ACTION_UP, 100f, 90f)
        assertEquals("内嵌容器未回顶不应触发刷新", 0, r.pulls)
    }
}
