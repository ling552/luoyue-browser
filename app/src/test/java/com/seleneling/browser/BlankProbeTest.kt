package com.seleneling.browser

import com.seleneling.browser.ui.BlankProbe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.3.22：空白探针（BlankProbe）——纯函数单测；evaluateJavascript 本身在 Robolectric 下测不到。 */
class BlankProbeTest {

    @Test fun parseProbeResult() {
        assertEquals(
            BlankProbe.Signals(42, 1200, 800, 3, 0, 0),
            BlankProbe.parse("42,1200,800,3,0,0"),
        )
        // evaluateJavascript 的返回值包在引号里
        assertEquals(
            BlankProbe.Signals(42, 1200, 800, 3, 0, 0),
            BlankProbe.parse("\"42,1200,800,3,0,0\""),
        )
        assertNull(BlankProbe.parse(null))
        assertNull(BlankProbe.parse(""))
        assertNull(BlankProbe.parse("not-a-probe"))
        assertNull(BlankProbe.parse("1,2,3"))
        assertNull(BlankProbe.parse("a,b,c,d,e,f"))
    }

    @Test fun emptyBodyIsBlank() {
        assertTrue(BlankProbe.isBlank(BlankProbe.Signals(0, 800, 800, 0, 0, 0)))
        // 只有 skeleton / loading 短文案也算空白
        assertTrue(BlankProbe.isBlank(BlankProbe.Signals(9, 800, 800, 0, 0, 0)))
        // 滚动高度恰好等于视口、又没别的信号时仍算空白
        assertTrue(BlankProbe.isBlank(BlankProbe.Signals(0, 800, 800, 0, 0, 0)))
    }

    @Test fun visibleTextCountsAsContent() {
        assertFalse(BlankProbe.isBlank(BlankProbe.Signals(30, 800, 800, 0, 0, 0)))
        assertFalse(BlankProbe.isBlank(BlankProbe.Signals(500, 800, 800, 0, 0, 0)))
        assertTrue("29 字仍低于阈值", BlankProbe.isBlank(BlankProbe.Signals(29, 800, 800, 0, 0, 0)))
    }

    @Test fun scrollableContentCountsAsContent() {
        // 文本很少，但页面能滚动 = 有内容
        assertFalse(BlankProbe.isBlank(BlankProbe.Signals(0, 2000, 800, 0, 0, 0)))
    }

    @Test fun loadedImageCountsAsContent() {
        assertFalse(BlankProbe.isBlank(BlankProbe.Signals(0, 800, 800, 1, 0, 0)))
    }

    @Test fun canvasOrVideoCountsAsContent() {
        // canvas / WebGL 全屏应用：body 文本为空但有画面
        assertFalse(BlankProbe.isBlank(BlankProbe.Signals(0, 800, 800, 0, 1, 0)))
        assertFalse(BlankProbe.isBlank(BlankProbe.Signals(0, 800, 800, 0, 0, 1)))
    }

    @Test fun probeScriptReadsDomWithoutMutating() {
        val js = BlankProbe.PROBE_JS
        assertTrue(js.contains("document.body"))
        assertTrue(js.contains("innerText"))
        assertTrue(js.contains("scrollHeight"))
        assertTrue(js.contains("naturalWidth"))
        assertTrue(js.contains("canvas"))
        assertTrue(js.contains("video"))
    }
}
