package com.seleneling.browser.translate

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 0.3.27：翻译并发/多供应商回退设置持久化，且不把未配置 Key 的 AI 放进回退链。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TranslateStoreConfigTest {
    private class PlainCipher : TranslateKeyCipher {
        override fun encrypt(plain: String): String = plain
        override fun decrypt(encoded: String): String = encoded
    }

    @Test fun concurrencyAndFallbackPersist() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val prefs = ctx.getSharedPreferences("translate_cfg_test", Context.MODE_PRIVATE)
        val keyPrefs = ctx.getSharedPreferences("translate_cfg_keys_test", Context.MODE_PRIVATE)
        val store = TranslateStore(prefs, TranslateKeyStore(keyPrefs, PlainCipher()))
        assertTrue(store.keyStore.saveKey("ai_deepseek", "sk-test"))
        store.setConcurrency(2)
        store.setFallbackEngines(
            listOf(FreeTranslateEngine.MYMEMORY.id, "ai_deepseek", "ai_openai", "ai_deepseek"),
        )
        assertEquals(2, store.current.concurrency)
        assertEquals(
            listOf(FreeTranslateEngine.MYMEMORY.id, "ai_deepseek"),
            store.current.fallbackEngineIds,
        )
        assertTrue(store.current.availableFallbackEngineIds().size <= TranslateLimits.MAX_FALLBACKS)

        // 新实例必须从同一份 prefs 恢复，而不是只改内存 StateFlow。
        val reloaded = TranslateStore(prefs, TranslateKeyStore(keyPrefs, PlainCipher()))
        assertEquals(2, reloaded.current.concurrency)
        assertEquals(
            listOf(FreeTranslateEngine.MYMEMORY.id, "ai_deepseek"),
            reloaded.current.fallbackEngineIds,
        )
    }

    @Test fun unconfiguredAiAndActiveEngineAreFiltered() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val prefs = ctx.getSharedPreferences("translate_cfg_test2", Context.MODE_PRIVATE)
        val keyPrefs = ctx.getSharedPreferences("translate_cfg_keys_test2", Context.MODE_PRIVATE)
        val store = TranslateStore(prefs, TranslateKeyStore(keyPrefs, PlainCipher()))
        store.setFallbackEngines(listOf("ai_openai", FreeTranslateEngine.MYMEMORY.id))
        assertFalse("未填 Key 的 AI 不得回退", store.current.fallbackEngineIds.contains("ai_openai"))
        val active = store.current.activeEngineId
        store.setFallbackEngines(listOf(active, FreeTranslateEngine.MYMEMORY.id))
        assertFalse("主引擎不重复进回退链", store.current.fallbackEngineIds.contains(active))
        store.setConcurrency(99)
        assertEquals(TranslateLimits.MAX_CONCURRENCY, store.current.concurrency)
    }
}
