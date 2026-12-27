package com.seleneling.browser.search

import com.seleneling.browser.data.Bookmark
import com.seleneling.browser.data.HistoryEntry
import com.seleneling.browser.data.PinyinMatcher
import com.seleneling.browser.data.Suggestion
import com.seleneling.browser.data.SuggestionKind
import com.seleneling.browser.navigation.AddressInput
import com.seleneling.browser.settings.SearchEngine
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import org.json.JSONArray
import org.json.JSONObject

/** 设置里「搜索联想」开关的文案（设计稿 49）。 */
object SuggestionSetting {
    const val LABEL = "搜索联想"
    const val EXPLANATION = "开启后，输入框里的文字会发送给当前搜索引擎以获取建议。隐身标签不会发送。"
}

fun interface SuggestFetcher {
    /** 取 https 正文；失败或超时返回 null。实现须遵守超时并从外部可取消（中断线程）。 */
    fun get(url: String, timeoutMs: Int): String?
}

/** 默认实现：HttpURLConnection，只允许 https。 */
object HttpsSuggestFetcher : SuggestFetcher {
    override fun get(url: String, timeoutMs: Int): String? {
        if (!url.startsWith("https://", true)) return null
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                requestMethod = "GET"
                useCaches = false
                setRequestProperty("Accept", "application/json, text/plain, */*")
            }
            if (conn.responseCode !in 200..299) return null
            val charset = charsetFromContentType(conn.contentType)
            conn.inputStream.use { readAtMost(it, charset, MAX_BODY) }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    internal const val MAX_BODY = 64 * 1024

    /** 从 Content-Type 取字符集，无法识别时用 UTF-8（支持 GBK 等）。 */
    fun charsetFromContentType(contentType: String?): java.nio.charset.Charset {
        if (contentType.isNullOrBlank()) return Charsets.UTF_8
        val match = Regex("""charset\s*=\s*([^;]+)""", RegexOption.IGNORE_CASE).find(contentType) ?: return Charsets.UTF_8
        val name = match.groupValues[1].trim().removeSurrounding("\"").removeSurrounding("'")
        return runCatching { java.nio.charset.Charset.forName(name) }.getOrDefault(Charsets.UTF_8)
    }

    /** 最多读 [maxBytes] 字节；超出则视为无效（先限额再解码，避免整包读进内存后再截）。 */
    fun readAtMost(stream: java.io.InputStream, charset: java.nio.charset.Charset, maxBytes: Int): String? {
        val buf = ByteArray(minOf(8 * 1024, maxBytes + 1).coerceAtLeast(1))
        val out = java.io.ByteArrayOutputStream()
        while (true) {
            val want = (maxBytes + 1 - out.size()).coerceAtMost(buf.size)
            if (want <= 0) break
            val n = stream.read(buf, 0, want)
            if (n <= 0) break
            out.write(buf, 0, n)
            if (out.size() > maxBytes) return null
        }
        return String(out.toByteArray(), charset)
    }
}

/**
 * 地址栏建议：第一行永远是原样搜索；然后最多 [MAX_ONLINE] 条引擎联想；
 * 再下面「历史与收藏」最多 [MAX_LOCAL] 条；像网址的输入多一行「打开网址」。
 * 隐身窗口、关闭开关、或输入像网址时不请求网络。
 */
object SearchSuggestions {
    const val DEBOUNCE_MS = 150L
    const val TIMEOUT_MS = 1_000
    const val MAX_ONLINE = 8
    const val MAX_LOCAL = 3
    const val OPEN_URL_LABEL = "打开网址"
    const val SECTION_LOCAL = "历史与收藏"

    fun looksLikeUrl(raw: String): Boolean {
        val q = raw.trim()
        if (q.isEmpty() || q.any { it.isWhitespace() }) return false
        val lower = q.lowercase()
        if (lower.startsWith("javascript:") || lower.startsWith("intent:") ||
            lower.startsWith("file:") || lower.startsWith("content:") ||
            lower.startsWith("data:") || lower.startsWith("about:")
        ) return false
        if (lower.startsWith("http://") || lower.startsWith("https://")) return true
        if (q.startsWith(".") || q.endsWith(".")) return false
        return q.contains('.')
    }

    fun canFetchOnline(
        query: String,
        engine: SearchEngine,
        onlineEnabled: Boolean,
        incognito: Boolean,
    ): Boolean {
        if (incognito || !onlineEnabled) return false
        val q = query.trim()
        if (q.isEmpty() || looksLikeUrl(q)) return false
        return engine.suggestUrl(q) != null
    }

    fun local(
        query: String,
        history: List<HistoryEntry>,
        bookmarks: List<Bookmark>,
    ): List<Suggestion> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val out = mutableListOf<Suggestion>()
        out += Suggestion(SuggestionKind.SEARCH, q, q, completion = "")
        if (looksLikeUrl(q) && !q.startsWith("javascript:", true)) {
            val target = AddressInput.resolve(q) ?: q
            out += Suggestion(SuggestionKind.OPEN_URL, displayHost(q), target, subtitle = OPEN_URL_LABEL)
        }
        val local = mutableListOf<Suggestion>()
        history.asSequence()
            .filter { it.url.contains(q, true) || PinyinMatcher.matches(it.title, q) }
            .sortedByDescending { it.visitCount }
            .forEach { e ->
                if (local.any { it.target == e.url }) return@forEach
                val title = e.title.ifBlank { displayHost(e.url) }
                local += Suggestion(SuggestionKind.HISTORY, title, e.url, subtitle = displayHost(e.url))
            }
        bookmarks.asSequence()
            .filter { PinyinMatcher.matches(it.title, q) || it.url.contains(q, true) }
            .forEach { b ->
                if (local.any { it.target == b.url }) return@forEach
                local += Suggestion(SuggestionKind.BOOKMARK, b.title.ifBlank { displayHost(b.url) }, b.url, subtitle = "收藏")
            }
        out += local.take(MAX_LOCAL)
        return out
    }

    fun merge(query: String, localItems: List<Suggestion>, onlinePhrases: List<String>): List<Suggestion> {
        val q = query.trim()
        val raw = localItems.firstOrNull { it.kind == SuggestionKind.SEARCH }
        val open = localItems.filter { it.kind == SuggestionKind.OPEN_URL }
        val hist = localItems.filter { it.kind == SuggestionKind.HISTORY || it.kind == SuggestionKind.BOOKMARK }
        val seen = mutableSetOf<String>()
        if (raw != null) seen += raw.text.lowercase()
        val engine = mutableListOf<Suggestion>()
        for (phrase in onlinePhrases) {
            val t = phrase.trim()
            if (t.isEmpty()) continue
            val key = t.lowercase()
            if (!seen.add(key)) continue
            if (key == q.lowercase()) continue
            val completion = completionOf(q, t)
            engine += Suggestion(SuggestionKind.SEARCH, t, t, completion = completion)
            if (engine.size >= MAX_ONLINE) break
        }
        return buildList {
            if (raw != null) add(raw)
            addAll(engine)
            addAll(hist)
            addAll(open)
        }
    }

    /** 补全部分：建议以输入为前缀时，前缀之后的文字（用于加粗）。 */
    fun completionOf(query: String, suggestion: String): String {
        val q = query.trim()
        return if (q.isNotEmpty() && suggestion.startsWith(q, ignoreCase = true) && suggestion.length > q.length) {
            suggestion.substring(q.length)
        } else ""
    }

    fun parse(body: String?): List<String> {
        if (body.isNullOrBlank()) return emptyList()
        val text = stripJsonp(body.trim())
        return runCatching { parseBody(text) }.getOrDefault(emptyList())
    }

    fun fetch(engine: SearchEngine, query: String, fetcher: SuggestFetcher, timeoutMs: Int = TIMEOUT_MS): List<String> {
        val url = engine.suggestUrl(query.trim()) ?: return emptyList()
        return parse(fetcher.get(url, timeoutMs)).take(MAX_ONLINE)
    }

    private fun displayHost(url: String): String =
        url.removePrefix("https://").removePrefix("http://").removePrefix("www.").trimEnd('/')

    private fun stripJsonp(raw: String): String {
        val start = raw.indexOfFirst { it == '[' || it == '{' }
        if (start < 0) return raw
        val end = raw.indexOfLast { it == ']' || it == '}' }
        if (end < start) return raw.substring(start)
        return raw.substring(start, end + 1)
    }

    private fun parseBody(text: String): List<String> {
        val trimmed = text.trim()
        if (trimmed.startsWith("[")) {
            val arr = JSONArray(trimmed)
            // OpenSearch: ["q", ["a","b",...]]
            if (arr.length() >= 2) {
                val second = arr.optJSONArray(1)
                if (second != null) {
                    return buildList {
                        for (i in 0 until second.length()) {
                            when (val v = second.opt(i)) {
                                is String -> add(v)
                                is JSONArray -> v.optString(0).takeIf { it.isNotBlank() }?.let { add(it) }
                                is JSONObject -> firstString(v)?.let { add(it) }
                            }
                        }
                    }
                }
            }
            // DDG type=list is OpenSearch; without type: [{"phrase":"..."}]
            if (arr.length() > 0 && arr.optJSONObject(0) != null) {
                return buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        firstString(o)?.let { add(it) }
                    }
                }
            }
        }
        if (trimmed.startsWith("{")) {
            val o = JSONObject(trimmed)
            o.optJSONArray("suggestions")?.let { return stringList(it) }
            o.optJSONArray("s")?.let { return stringList(it) }
            o.optJSONObject("gossip")?.optJSONArray("results")?.let { arr ->
                return buildList {
                    for (i in 0 until arr.length()) {
                        arr.optJSONObject(i)?.optString("key")?.takeIf { it.isNotBlank() }?.let { add(it) }
                    }
                }
            }
            o.optJSONArray("result")?.let { arr ->
                return buildList {
                    for (i in 0 until arr.length()) {
                        val item = arr.opt(i)
                        when (item) {
                            is String -> add(item)
                            is JSONObject -> firstString(item)?.let { add(it) }
                        }
                    }
                }
            }
            // 神马 / 夸克等常见包装（有的版本把 item 直接放在 r 数组中）。
            o.optJSONArray("r")?.let { arr ->
                return buildList {
                    for (i in 0 until arr.length()) {
                        arr.optJSONObject(i)?.let { firstString(it) }?.let { add(it) }
                    }
                }
            }
            o.optJSONObject("r")?.let { result ->
                result.optJSONArray("item")?.let { arr ->
                    return buildList {
                        for (i in 0 until arr.length()) {
                            arr.optJSONObject(i)?.let { firstString(it) }?.let { add(it) }
                        }
                    }
                }
                result.optJSONArray("r")?.let { arr ->
                    return buildList {
                        for (i in 0 until arr.length()) {
                            arr.optJSONObject(i)?.let { firstString(it) }?.let { add(it) }
                        }
                    }
                }
            }
        }
        return emptyList()
    }

    private fun stringList(arr: JSONArray): List<String> = buildList {
        for (i in 0 until arr.length()) {
            when (val v = arr.opt(i)) {
                is String -> add(v)
                is JSONObject -> firstString(v)?.let { add(it) }
            }
        }
    }

    private fun firstString(o: JSONObject): String? {
        for (key in listOf("phrase", "word", "q", "key", "suggestion", "value", "name", "kw", "w", "k")) {
            val v = o.optString(key)
            if (v.isNotBlank()) return v
        }
        return null
    }
}

/** 从当前页网址抽出搜索关键词；对不上任何引擎模板则视为没有关键词。 */
object SearchKeyword {
    /**
     * 0.3.28（issue #16）：灵动工具栏点其它引擎时的搜索词。
     * 输入框里有字优先用输入的字；否则从当前页网址里提取。只用于这一次搜索，不写入默认搜索引擎设置。
     */
    fun quickEngineQuery(fieldText: String, pageUrl: String?, customTemplate: String = ""): String? =
        fieldText.trim().takeIf { it.isNotEmpty() } ?: extract(pageUrl, customTemplate = customTemplate)

    fun extract(pageUrl: String?, engines: List<SearchEngine> = SearchEngine.entries.filter { it.quickSwitchable }, customTemplate: String = ""): String? {
        val url = pageUrl?.trim().orEmpty()
        if (url.isEmpty() || !url.contains("://")) return null
        val templates = buildList {
            engines.forEach { if (it.template.contains("%s")) add(it.template) }
            if (customTemplate.contains("%s")) add(customTemplate)
        }
        for (t in templates) {
            extractWith(url, t)?.let { return it }
        }
        return null
    }

    private fun extractWith(pageUrl: String, template: String): String? {
        return runCatching {
            val page = URI(pageUrl)
            val tpl = URI(template.replace("%s", "KEYWORD_PLACEHOLDER"))
            if (!hostMatches(page.host, tpl.host)) return@runCatching null
            val key = paramName(template) ?: return@runCatching null
            val raw = queryMap(page.rawQuery)[key] ?: return@runCatching null
            java.net.URLDecoder.decode(raw.replace("+", "%20"), "UTF-8").trim().ifEmpty { null }
        }.getOrNull()
    }

    private fun hostMatches(a: String?, b: String?): Boolean {
        if (a.isNullOrBlank() || b.isNullOrBlank()) return false
        fun n(h: String) = h.lowercase().removePrefix("www.")
        return n(a) == n(b) || n(a).endsWith("." + n(b)) || n(b).endsWith("." + n(a))
    }

    private fun paramName(template: String): String? {
        val i = template.indexOf("%s")
        if (i <= 0) return null
        val before = template.substring(0, i)
        val eq = before.lastIndexOf('=')
        if (eq < 0) return null
        val amp = before.lastIndexOf('&', eq)
        val q = before.lastIndexOf('?', eq)
        val start = maxOf(amp, q) + 1
        return before.substring(start, eq).ifBlank { null }
    }

    private fun queryMap(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return raw.split('&').mapNotNull { part ->
            val i = part.indexOf('=')
            if (i <= 0) null else part.substring(0, i) to part.substring(i + 1)
        }.toMap()
    }
}
