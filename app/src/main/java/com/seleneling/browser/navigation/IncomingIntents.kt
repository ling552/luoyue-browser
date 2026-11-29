package com.seleneling.browser.navigation

import java.net.URLEncoder

/**
 * 0.3.3：其它应用 / 系统发来的 intent → 要打开的东西（纯函数，便于单测）。
 * - VIEW http/https → 新标签打开网址；VIEW content://（text/html、xhtml）→ 新标签打开本地网页；
 * - WEB_SEARCH / SEARCH（query）→ 用当前搜索引擎搜索（本身是网址就直接打开）；
 * - SEND text/plain → 文本里有 http(s) 网址就打开第一个，否则搜索整段文字；
 * - javascript:、data:、file:、intent: 等一律忽略（返回 null）。
 */
object IncomingIntents {
    const val ACTION_VIEW = "android.intent.action.VIEW"
    const val ACTION_WEB_SEARCH = "android.intent.action.WEB_SEARCH"
    const val ACTION_SEARCH = "android.intent.action.SEARCH"
    const val ACTION_SEND = "android.intent.action.SEND"
    const val MAX_QUERY = 2_000

    sealed class Incoming {
        data class Url(val url: String) : Incoming()
        data class Search(val query: String) : Incoming()
        data class LocalPage(val uri: String) : Incoming()
    }

    private val urlInText = Regex("""https?://[^\s<>"'，。）)\]]+""", RegexOption.IGNORE_CASE)

    fun isWebUrl(s: String?): Boolean {
        val t = s?.trim() ?: return false
        if (!(t.startsWith("http://", true) || t.startsWith("https://", true))) return false
        val host = t.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#').substringAfterLast('@')
        return host.isNotBlank() && host.none { it.isWhitespace() }
    }

    fun parse(action: String?, data: String?, mimeType: String?, query: String?, text: String?): Incoming? {
        return when (action) {
            ACTION_VIEW -> {
                val d = data?.trim().orEmpty()
                when {
                    isWebUrl(d) -> Incoming.Url(d)
                    d.startsWith("content://", true) && (mimeType == null || mimeType.lowercase() in setOf("text/html", "application/xhtml+xml")) -> Incoming.LocalPage(d)
                    else -> null
                }
            }
            ACTION_WEB_SEARCH, ACTION_SEARCH -> fromText(query ?: text, preferSearch = true)
            ACTION_SEND -> if (mimeType == null || mimeType.startsWith("text/", true)) fromText(text ?: query, preferSearch = false) else null
            else -> null
        }
    }

    private fun fromText(raw: String?, preferSearch: Boolean): Incoming? {
        val t = raw?.trim().orEmpty()
        if (t.isEmpty()) return null
        if (t.startsWith("javascript:", true)) return null
        if (isWebUrl(t) && t.none { it.isWhitespace() }) return Incoming.Url(t)
        if (!preferSearch) urlInText.find(t)?.value?.trimEnd('.', ',', ';', ':', '!', '?')?.takeIf { isWebUrl(it) }?.let { return Incoming.Url(it) }
        return Incoming.Search(t.take(MAX_QUERY))
    }

    /** 交给浏览器界面的地址：网址原样；搜索词按当前搜索引擎模板拼成搜索网址；本地网页原样（content://）。 */
    fun target(incoming: Incoming, searchTemplate: String): String = when (incoming) {
        is Incoming.Url -> incoming.url
        is Incoming.LocalPage -> incoming.uri
        is Incoming.Search -> {
            val template = if (searchTemplate.contains("%s")) searchTemplate else AddressInput.DEFAULT_SEARCH_TEMPLATE
            template.replace("%s", URLEncoder.encode(incoming.query, "UTF-8").replace("+", "%20"))
        }
    }
}
