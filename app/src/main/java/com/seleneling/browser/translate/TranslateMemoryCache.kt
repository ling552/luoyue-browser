package com.seleneling.browser.translate

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.net.URI
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 0.3.14：按站点 + 目标语言持久化的翻译记忆 LRU 缓存。
 *
 * - 命中已翻译文本时直接回填，无需重复请求翻译接口；
 * - 带站点上限（40）与单站条目上限（400）的 LRU 淘汰；
 * - 无痕模式由调用方严格绕过，绝不读也不写本缓存。
 *
 * 0.3.23：写盘节流——[putAll] 只改内存并记脏，空闲 [FLUSH_DELAY_MS] 后由
 * 后台线程写一次，[flush] 在页翻译结束时立即写；写盘在锁内做（频率已从
 * 每批一次降到空闲/页末一次），保证 reload/clearAll 后不再有陈旧写盘
 * 覆盖导入或清空后的数据。
 */
class TranslateMemoryCache internal constructor(
    private val file: File,
    private val maxSites: Int = MAX_SITES,
    private val maxEntriesPerSite: Int = MAX_ENTRIES_PER_SITE,
    private val flushDelayMs: Long = FLUSH_DELAY_MS,
) {
    private val lock = Any()
    private val sites = LinkedHashMap<String, LinkedHashMap<String, String>>(16, 0.75f, true)
    private var loaded = false

    @Volatile private var dirty = false
    private val flushScheduled = AtomicBoolean(false)
    private val flushExecutor = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "translate-memory-flush").apply { isDaemon = true }
    }

    private fun ensureLoadedLocked() {
        if (loaded) return
        loaded = true
        if (!file.exists()) return
        runCatching {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val keys = root.keys()
            while (keys.hasNext()) {
                val siteKey = keys.next()
                val obj = root.optJSONObject(siteKey) ?: continue
                val map = LinkedHashMap<String, String>(16, 0.75f, true)
                val tk = obj.keys()
                while (tk.hasNext()) {
                    val src = tk.next()
                    val dst = obj.optString(src)
                    if (src.isNotEmpty() && dst.isNotEmpty()) {
                        map[src] = dst
                    }
                }
                if (map.isNotEmpty()) sites[siteKey] = map
            }
            trimLocked()
        }
    }

    private fun trimLocked() {
        while (sites.size > maxSites) {
            val eldest = sites.keys.firstOrNull() ?: break
            sites.remove(eldest)
        }
        sites.values.forEach { map ->
            while (map.size > maxEntriesPerSite) {
                val eldest = map.keys.firstOrNull() ?: break
                map.remove(eldest)
            }
        }
    }

    /** 锁内取快照，锁外写盘。 */
    private fun buildJsonLocked(): String {
        val root = JSONObject()
        sites.forEach { (siteKey, map) ->
            val obj = JSONObject()
            map.forEach { (k, v) -> obj.put(k, v) }
            root.put(siteKey, obj)
        }
        return root.toString()
    }

    private fun writeJsonFile(json: String) {
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(json, Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(json, Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    /** 立即把脏数据写盘；无脏数据时不做任何事。页翻译结束时由调用方触发。 */
    fun flush() {
        synchronized(lock) {
            if (!dirty) {
                flushScheduled.set(false)
                return
            }
            dirty = false
            flushScheduled.set(false)
            // 写盘在锁内：避免已取快照的陈旧写盘在 reload/clearAll 之后落地、
            // 覆盖导入或清空后的数据。
            writeJsonFile(buildJsonLocked())
        }
    }

    private fun scheduleFlushLocked() {
        if (flushScheduled.compareAndSet(false, true)) {
            flushExecutor.schedule({ flush() }, flushDelayMs, TimeUnit.MILLISECONDS)
        }
    }

    fun lookup(host: String, lang: TranslateTargetLang, texts: List<String>): Map<Int, String> {
        val normHost = normalizeHost(host)
        if (normHost.isEmpty() || texts.isEmpty()) return emptyMap()
        val siteKey = siteKey(normHost, lang)
        synchronized(lock) {
            ensureLoadedLocked()
            val map = sites[siteKey] ?: return emptyMap()
            val hits = HashMap<Int, String>()
            texts.forEachIndexed { idx, src ->
                val tr = map[src]
                if (!tr.isNullOrEmpty()) hits[idx] = tr
            }
            return hits
        }
    }

    fun putAll(host: String, lang: TranslateTargetLang, pairs: List<Pair<String, String>>) {
        val normHost = normalizeHost(host)
        if (normHost.isEmpty() || pairs.isEmpty()) return
        val siteKey = siteKey(normHost, lang)
        synchronized(lock) {
            ensureLoadedLocked()
            val map = sites.getOrPut(siteKey) { LinkedHashMap(16, 0.75f, true) }
            var changed = false
            pairs.forEach { (src, dst) ->
                if (src.isNotBlank() && dst.isNotBlank() && src.length <= MAX_TEXT_LENGTH && dst.length <= MAX_TEXT_LENGTH * 2) {
                    if (map[src] != dst) {
                        map[src] = dst
                        changed = true
                    }
                }
            }
            if (changed) {
                trimLocked()
                dirty = true
                scheduleFlushLocked()
            }
        }
    }

    fun clearAll() {
        synchronized(lock) {
            loaded = true
            sites.clear()
            dirty = false
            flushScheduled.set(false)
            runCatching { if (file.exists()) file.delete() }
        }
    }

    /** 导入后重读磁盘文件（单例缓存不会自己感知磁盘变化）。丢弃脏数据，磁盘为准：
     * 若先落盘再重读，内存里的旧条目会盖掉刚导入的文件，导致导入静默丢失。 */
    fun reload() {
        synchronized(lock) {
            dirty = false
            flushScheduled.set(false)
            loaded = false
            sites.clear()
        }
    }

    fun stats(): Pair<Int, Int> = synchronized(lock) {
        ensureLoadedLocked()
        val entries = sites.values.sumOf { it.size }
        val uniqueHosts = sites.keys.map { it.substringBefore('|') }.toSet().size
        entries to uniqueHosts
    }

    companion object {
        const val MAX_SITES = 40
        const val MAX_ENTRIES_PER_SITE = 400
        const val MAX_TEXT_LENGTH = 2000
        /** putAll 后空闲多久写一次盘。 */
        const val FLUSH_DELAY_MS = 1500L

        private fun siteKey(normHost: String, lang: TranslateTargetLang): String = "$normHost|${lang.name}"

        fun normalizeHost(raw: String?): String {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty()) return ""
            val host = if (trimmed.contains("://")) {
                runCatching { URI(trimmed).host }.getOrNull().orEmpty()
            } else {
                trimmed.substringBefore('/').substringBefore(':')
            }
            return host.lowercase().trim()
        }

        @Volatile private var instance: TranslateMemoryCache? = null

        fun get(context: Context): TranslateMemoryCache = instance ?: synchronized(this) {
            instance ?: TranslateMemoryCache(
                File(context.applicationContext.filesDir, "luoyue_translate_memory.json"),
            ).also { instance = it }
        }
    }
}
