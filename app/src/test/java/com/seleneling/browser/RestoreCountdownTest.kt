package com.seleneling.browser

import com.seleneling.browser.tab.RestoreCountdown
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RestoreCountdownTest {
    @Test fun countsDownAndTimesOutAsDontRestore() {
        var now = 1_000L
        val c = RestoreCountdown(clock = { now })
        c.start()
        assertEquals(5, c.secondsLeft)
        assertEquals(RestoreCountdown.Status.RUNNING, c.status)
        now += 2_000
        assertFalse(c.tick())
        assertEquals(3, c.secondsLeft)
        now += 3_000
        assertTrue(c.tick())
        assertEquals(RestoreCountdown.Status.TIMED_OUT, c.status)
        assertEquals(0, c.secondsLeft)
        assertEquals(1f, c.progress, 0.001f)
    }

    @Test fun pressPausesAndReleaseResumesRemaining() {
        var now = 0L
        val c = RestoreCountdown(clock = { now })
        c.start()
        now = 2_000
        c.tick()
        assertEquals(3, c.secondsLeft)
        c.press()
        assertEquals(RestoreCountdown.Status.PAUSED, c.status)
        now = 8_000 // 按住期间时间流逝不得扣完
        assertFalse(c.tick())
        assertEquals(3, c.secondsLeft)
        c.release()
        assertEquals(RestoreCountdown.Status.RUNNING, c.status)
        now = 8_000 + 3_000
        assertTrue(c.tick())
        assertEquals(RestoreCountdown.Status.TIMED_OUT, c.status)
    }

    @Test fun interactCancelsAndTalkBackDisables() {
        var now = 0L
        val c = RestoreCountdown(clock = { now })
        c.start()
        c.cancel()
        now = 10_000
        assertFalse(c.tick())
        assertEquals(RestoreCountdown.Status.CANCELLED, c.status)
        val silent = RestoreCountdown(clock = { now })
        silent.start(talkBackOn = true)
        assertEquals(RestoreCountdown.Status.IDLE, silent.status)
        now += 10_000
        assertFalse(silent.tick())
        assertFalse(silent.timedOut)
    }

    @Test fun pressExactlyAtDeadlineTimesOutAndSignalsCaller() {
        var now = 0L
        val c = RestoreCountdown(clock = { now })
        c.start()
        now = 5_000
        // 尚未 tick，按下时刚好到期：必须进入 TIMED_OUT 并返回 true，不能只冻在超时态
        assertTrue(c.press())
        assertEquals(RestoreCountdown.Status.TIMED_OUT, c.status)
        assertEquals(0, c.secondsLeft)
        assertFalse(c.tick()) // 已经结束，tick 不再重复通知
        // 到期前按下仍是暂停
        var t = 0L
        val p = RestoreCountdown(clock = { t })
        p.start()
        t = 2_000
        p.tick()
        assertFalse(p.press())
        assertEquals(RestoreCountdown.Status.PAUSED, p.status)
    }
}
