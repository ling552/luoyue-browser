package com.seleneling.browser

import com.seleneling.browser.translate.WebPageTranslator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 0.3.23：多并发翻译——线程池常量、批上限、JS 端失败重置（markFailed）。
 *
 * Bridge 本身依赖 WebView / Handler 主线程，Robolectric 下测不到真实 evaluateJavascript，
 * 这里覆盖可纯测的部分：常量与注入脚本里的失败处理逻辑。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class WebPageTranslatorTest {

    @Test
    fun poolSizeIsFour() {
        assertEquals(4, WebPageTranslator.TRANSLATE_POOL_SIZE)
    }

    @Test
    fun maxBatchesPerGenRaisedTo200() {
        assertEquals(200, WebPageTranslator.MAX_BATCHES_PER_GEN)
    }

    @Test
    fun startScriptHasMarkFailed() {
        val js = WebPageTranslator.buildStartScript("token", "bilingual", 1)
        assertTrue(js.contains("markFailed: function(bid)"))
        // 整批失败：已发送（state=1）的节点置回未发送，3 秒后重发。
        assertTrue(js.contains("item.state !== 1"))
        assertTrue(js.contains("setTimeout(flushVisible, 3000)"))
        // 失败满 2 次放弃，避免无限重发。
        assertTrue(js.contains("item.state = item.fails >= 2 ? 3 : 0"))
        assertTrue(js.contains("fails: 0"))
    }

    @Test
    fun applyBatchResetsEmptyTranslationsToUnsent() {
        val js = WebPageTranslator.buildStartScript("token", "bilingual", 1)
        // 批内单条失败以空串占位：不再直接跳过，而是记失败并置回未发送。
        assertTrue(js.contains("if (!tr) {"))
        assertTrue(js.contains("item.fails = (item.fails || 0) + 1;"))
        // restore 时失败计数一并清零。
        assertTrue(js.contains("item.fails = 0;"))
    }
}
