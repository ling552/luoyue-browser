package com.seleneling.browser.navigation

import com.seleneling.browser.settings.SearchEngine
import java.net.URLEncoder

object AddressInput {
    val DEFAULT_SEARCH_TEMPLATE: String = SearchEngine.FALLBACK.template

    fun resolve(raw: String, searchTemplate: String = DEFAULT_SEARCH_TEMPLATE): String? {
        val query = raw.trim()
        if (query.isEmpty()) return null
        if (query.startsWith("javascript:", ignoreCase = true)) return null
        if (query.startsWith("http://", ignoreCase = true) ||
            query.startsWith("https://", ignoreCase = true)
        ) {
            return query
        }
        if (looksLikeHost(query)) return "https://$query"
        val template = if (searchTemplate.contains("%s")) searchTemplate else DEFAULT_SEARCH_TEMPLATE
        return search(query, template)
    }

    /**
     * 地址栏提交：仅含显式 http(s) URL 时导航；其余输入（包括域名形态文本）执行搜索。
     */
    fun submit(raw: String, searchTemplate: String = DEFAULT_SEARCH_TEMPLATE): String? {
        val query = raw.trim()
        if (query.isEmpty() || query.startsWith("javascript:", ignoreCase = true)) return null
        return if (query.startsWith("http://", ignoreCase = true) || query.startsWith("https://", ignoreCase = true)) {
            query
        } else {
            search(query, searchTemplate)
        }
    }

    /**
     * 明确的「搜索」：始终按模板拼搜索网址，不把关键词当成网址打开。
     * 关键词按 UTF-8 编码，空格写成 %20。
     */
    fun search(raw: String, searchTemplate: String = DEFAULT_SEARCH_TEMPLATE): String? {
        val query = raw.trim()
        if (query.isEmpty()) return null
        val template = if (searchTemplate.contains("%s")) searchTemplate else DEFAULT_SEARCH_TEMPLATE
        return template.replace("%s", URLEncoder.encode(query, "UTF-8").replace("+", "%20"))
    }

    /** 地址栏收起态显示的可读域名。 */
    fun displayHost(url: String): String =
        url.substringAfter("://", url).substringBefore('/').substringBefore('?').substringBefore('#')
            .substringAfterLast('@').substringBefore(':').removePrefix("www.")

    fun hostOf(url: String?): String? {
        if (url.isNullOrBlank() || !url.contains("://")) return null
        return url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
            .substringAfterLast('@').substringBefore(':').lowercase().ifBlank { null }
    }

    private fun looksLikeHost(query: String): Boolean {
        if (query.any { it.isWhitespace() }) return false
        if (query.startsWith(".") || query.endsWith(".")) return false
        return query.contains('.')
    }
}
