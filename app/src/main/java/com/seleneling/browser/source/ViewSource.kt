package com.seleneling.browser.source

/**
 * 0.3.9：查看当前页面源码。只取当前 DOM（document.documentElement.outerHTML），
 * 不重新请求网址（避免再次带上 Cookie / 改写服务端状态）。隐身窗口同样只读 DOM、不额外联网。
 * 标题：「当前页面源码（含脚本修改）」。入口在主菜单「网页源码」（仅 http/https）；超过 2MB 只显示前 2MB。
 */
data class PageSource(
    val url: String,
    val title: String,
    val html: String,
    val capturedAt: Long,
    val truncated: Boolean,
) {
    val lineCount: Int get() = if (html.isEmpty()) 1 else 1 + html.count { it == '\n' }
}

object ViewSource {
    const val TITLE = "当前页面源码（含脚本修改）"
    const val MENU_LABEL = "网页源码"
    const val PAGE_TITLE = "网页源代码"
    const val TRUNCATED_HINT = "超过 2MB，只显示前 2MB"
    const val CAP_CHARS = 2_000_000

    /** evaluateJavascript 用：优先 outerHTML，失败再退 innerHTML。 */
    const val CAPTURE_JS: String =
        """(function(){try{var e=document.documentElement;if(!e)return '';return e.outerHTML||e.innerHTML||'';}catch(ex){try{return document.documentElement.innerHTML||'';}catch(e){return '';}}})()"""

    fun fromJsResult(raw: String?, url: String, title: String, now: Long = System.currentTimeMillis()): PageSource {
        val html = unescapeJsString(raw).let { if (it.length > CAP_CHARS) it.substring(0, CAP_CHARS) to true else it to false }
        return PageSource(url = url, title = title, html = html.first, capturedAt = now, truncated = html.second)
    }

    fun lines(html: String): List<String> = html.split('\n')

    fun searchLineIndexes(html: String, query: String, ignoreCase: Boolean = true): List<Int> {
        if (query.isEmpty()) return emptyList()
        val q = if (ignoreCase) query.lowercase() else query
        return lines(html).mapIndexedNotNull { i, line ->
            val hay = if (ignoreCase) line.lowercase() else line
            if (hay.contains(q)) i else null
        }
    }

    fun isHttpPage(url: String?): Boolean {
        val u = url?.trim().orEmpty()
        return u.startsWith("http://", ignoreCase = true) || u.startsWith("https://", ignoreCase = true)
    }

    fun sizeFooter(html: String, truncated: Boolean): String {
        val n = lines(html).size
        val bytes = html.length // 以字符近似显示大小
        val size = when {
            bytes < 1024 -> "$bytes B"
            bytes < 1024 * 1024 -> "%.1f KB".format(bytes / 1024.0)
            else -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
        }
        return if (truncated) "$TRUNCATED_HINT · $n 行" else "$n 行 · $size"
    }

    /** evaluateJavascript 回调是 JSON 字符串（带引号和转义）。 */
    fun unescapeJsString(raw: String?): String {
        val t = raw?.trim().orEmpty()
        if (t.isEmpty() || t == "null") return ""
        val inner = if (t.length >= 2 && t.startsWith("\"") && t.endsWith("\"")) t.substring(1, t.length - 1) else t
        val out = StringBuilder(inner.length)
        var i = 0
        while (i < inner.length) {
            val c = inner[i]
            if (c == '\\' && i + 1 < inner.length) {
                when (val n = inner[i + 1]) {
                    'n' -> { out.append('\n'); i += 2 }
                    'r' -> { out.append('\r'); i += 2 }
                    't' -> { out.append('\t'); i += 2 }
                    'u' -> {
                        if (i + 5 < inner.length) {
                            val hex = inner.substring(i + 2, i + 6)
                            out.append(hex.toIntOrNull(16)?.toChar() ?: n)
                            i += 6
                        } else { out.append(n); i += 2 }
                    }
                    else -> { out.append(n); i += 2 }
                }
            } else { out.append(c); i++ }
        }
        return out.toString()
    }
}
