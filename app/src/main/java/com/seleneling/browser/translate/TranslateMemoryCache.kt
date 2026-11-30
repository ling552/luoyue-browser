package com.seleneling.browser.translate

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.net.URI

/**
 * 0.3.14：按站点 + 目标语言持久化的翻译记忆 LRU 缓存。
 *
 * - 命中已翻译文本时直接回填，无需重复请求翻译接口；
 * - 带站点上限（40）与单站条目上限（400）的 LRU 淘汰；
 * - 无痕模式由调用方严格绕过，绝不读也不写本缓存。
 */
class TranslateMemoryCache internal constructor(
    private val file: File,
    private val maxSites: Int = MAX_SITES,
    private val maxEntriesPerSite: Int = MAX_ENTRIES_PER_SITE,
) {
    private val lock = Any()
    private val sites = LinkedHashMap<String, LinkedHashMap<String, String>>(16, 0.75f, true)
    private var loaded = false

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

    private fun persistLocked() {
        runCatching {
            val root = JSONObject()
            sites.forEach { (siteKey, map) ->
                val obj = JSONObject()
                map.forEach { (k, v) -> obj.put(k, v) }
                root.put(siteKey, obj)
            }
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(root.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(root.toString(), Charsets.UTF_8)
                tmp.delete()
            }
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
                persistLocked()
            }
        }
    }

    fun clearAll() {
        synchronized(lock) {
            loaded = true
            sites.clear()
            runCatching { if (file.exists()) file.delete() }
        }
    }

    /** 导入后重读磁盘文件（单例缓存不会自己感知磁盘变化）。 */
    fun reload() {
        synchronized(lock) {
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
