package com.seleneling.browser

import com.seleneling.browser.translate.TranslateMemoryCache
import com.seleneling.browser.translate.TranslateTargetLang
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

/**
 * 0.3.23：翻译记忆写盘节流——putAll 只改内存记脏，flush 时才写盘。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TranslateMemoryCacheTest {

    private fun newCache(dir: File) =
        TranslateMemoryCache(File(dir, "mem.json"), flushDelayMs = 60_000L)

    @Test
    fun putAllDoesNotWriteImmediately() {
        val dir = Files.createTempDirectory("trmem").toFile()
        val file = File(dir, "mem.json")
        val cache = newCache(dir)
        cache.putAll("example.com", TranslateTargetLang.ZH_CN, listOf("Hello" to "你好"))
        assertFalse("putAll 不应立即写盘", file.exists())
        assertEquals("内存里已可命中", mapOf(0 to "你好"), cache.lookup("example.com", TranslateTargetLang.ZH_CN, listOf("Hello")))
        cache.flush()
        assertTrue("flush 后才写盘", file.exists())
        assertTrue(file.readText(Charsets.UTF_8).contains("你好"))
    }

    @Test
    fun flushCoalescesMultiplePutAll() {
        val dir = Files.createTempDirectory("trmem").toFile()
        val file = File(dir, "mem.json")
        val cache = newCache(dir)
        cache.putAll("example.com", TranslateTargetLang.ZH_CN, listOf("Hello" to "你好"))
        cache.putAll("example.com", TranslateTargetLang.ZH_CN, listOf("World" to "世界"))
        assertFalse(file.exists())
        cache.flush()
        val text = file.readText(Charsets.UTF_8)
        assertTrue(text.contains("你好"))
        assertTrue(text.contains("世界"))
        // 无脏数据时 flush 不再写盘。
        val lastModified = file.lastModified()
        Thread.sleep(10)
        cache.flush()
        assertEquals(lastModified, file.lastModified())
    }

    @Test
    fun reloadDiscardsDirtyDataAndLoadsDisk() {
        val dir = Files.createTempDirectory("trmem").toFile()
        val file = File(dir, "mem.json")
        val cache = newCache(dir)
        cache.putAll("example.com", TranslateTargetLang.ZH_CN, listOf("Hello" to "你好"))
        // 模拟导入：外部直接换掉磁盘文件（reload 唯一的生产调用方就是导入路径）。
        file.writeText("""{"other.com|ZH_CN":{"bye":"再见"}}""", Charsets.UTF_8)
        cache.reload()
        // 脏数据被丢弃、磁盘为准：旧条目消失，导入内容生效，文件未被脏数据盖掉。
        assertEquals(emptyMap<Int, String>(), cache.lookup("example.com", TranslateTargetLang.ZH_CN, listOf("Hello")))
        assertEquals(mapOf(0 to "再见"), cache.lookup("other.com", TranslateTargetLang.ZH_CN, listOf("bye")))
        assertTrue(file.readText(Charsets.UTF_8).contains("再见"))
        assertFalse(file.readText(Charsets.UTF_8).contains("你好"))
    }

    @Test
    fun clearAllDeletesFile() {
        val dir = Files.createTempDirectory("trmem").toFile()
        val file = File(dir, "mem.json")
        val cache = newCache(dir)
        cache.putAll("example.com", TranslateTargetLang.ZH_CN, listOf("Hello" to "你好"))
        cache.flush()
        assertTrue(file.exists())
        cache.clearAll()
        assertFalse(file.exists())
        assertEquals(0 to 0, cache.stats())
    }
}
