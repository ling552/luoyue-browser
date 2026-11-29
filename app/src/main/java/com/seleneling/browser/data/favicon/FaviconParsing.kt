package com.seleneling.browser.data.favicon

import java.net.URI
import java.util.Locale

/**
 * favicon 地址与页面声明的纯解析逻辑，不依赖 Android、网络或磁盘，便于单元测试。
 *
 * 安全约定：
 * - 只接受 http/https，拒绝 userinfo（`https://user:pass@host/`）等歧义地址；
 * - 任何用于抓取的地址都去掉 query 与 fragment；
 * - 站点身份只按主机名判断，`www.` 视为同一站点，其余跨站一律不访问。
 */
object FaviconUrls {
    fun normalizeHttpUrl(raw: String): String? {
        val value = raw.trim()
        if (value.isEmpty() || value.any { it.isWhitespace() || it.isISOControl() }) return null
        val parsed = try {
            URI(value)
        } catch (_: Exception) {
            return null
        }
        val scheme = parsed.scheme?.lowercase(Locale.ROOT) ?: return null
        if (scheme != "http" && scheme != "https") return null
        if (parsed.rawUserInfo != null) return null
        val host = parsed.host?.lowercase(Locale.ROOT)?.trimEnd('.') ?: return null
        if (host.isEmpty()) return null
        val port = if (parsed.port == defaultPort(scheme)) -1 else parsed.port
        if (port == 0 || port < -1 || port > 65535) return null
        val path = parsed.rawPath?.takeIf { it.isNotEmpty() } ?: "/"
        return buildHttpUrl(scheme, host, port, path)
    }

    fun pageOrigin(raw: String): String? {
        val normalized = normalizeHttpUrl(raw) ?: return null
        val uri = URI(normalized)
        val scheme = uri.scheme.lowercase(Locale.ROOT)
        val port = if (uri.port == defaultPort(scheme)) -1 else uri.port
        return buildHttpUrl(scheme, uri.host, port, "/")
    }


    /**
     * 用原始路径手工拼回地址。多参数 URI 构造器会把已编码的 `%20` 再编码成 `%2520`，
     * 这里保持调用方/页面给出的 percent-encoding 原样。
     */
    private fun buildHttpUrl(scheme: String, host: String, port: Int, rawPath: String): String? {
        val hostPart = if (host.startsWith("[") && host.endsWith("]")) host else host
        val portPart = if (port == -1) "" else ":$port"
        return try {
            URI("$scheme://$hostPart$portPart$rawPath").toASCIIString()
        } catch (_: Exception) {
            null
        }
    }

    /** 解析 link 的 href，保留其自身 query 也不能泄露；返回时统一去掉 query/fragment。 */
    fun resolveIconUrl(pageUrl: String, rawHref: String): String? {
        val page = normalizeHttpUrl(pageUrl) ?: return null
        val href = decodeHtmlEntities(rawHref.trim())
        if (href.isEmpty()) return null
        val resolved = try {
            URI(page).resolve(href).toString()
        } catch (_: Exception) {
            return null
        }
        val normalized = normalizeHttpUrl(resolved) ?: return null
        if (!isSameSite(page, normalized)) return null
        if (isHttps(page) && !isHttps(normalized)) return null
        return normalized
    }

    fun isSameSite(a: String, b: String): Boolean {
        val ua = runCatching { URI(normalizeHttpUrl(a)) }.getOrNull() ?: return false
        val ub = runCatching { URI(normalizeHttpUrl(b)) }.getOrNull() ?: return false
        if (ua.host == null || ub.host == null) return false
        if (canonicalHost(ua.host) != canonicalHost(ub.host)) return false
        return effectivePort(ua) == effectivePort(ub)
    }

    /** favicon.ico 永远从站点根路径取，绝不带 query/fragment。 */
    fun siteFaviconUrl(pageUrl: String): String? = pageOrigin(pageUrl)

    private fun canonicalHost(host: String): String = host.lowercase(Locale.ROOT).removePrefix("www.").trimEnd('.')

    private fun effectivePort(uri: URI): Int = if (uri.port == -1) defaultPort(uri.scheme.lowercase(Locale.ROOT)) else uri.port

    private fun defaultPort(scheme: String): Int = if (scheme == "https") 443 else 80

    private fun isHttps(url: String): Boolean = url.startsWith("https://", ignoreCase = true)

    internal fun decodeHtmlEntities(value: String): String = value
        .replace("&amp;", "&", ignoreCase = true)
        .replace("&quot;", "\"", ignoreCase = true)
        .replace("&#39;", "'", ignoreCase = true)
        .replace("&apos;", "'", ignoreCase = true)
        .replace("&lt;", "<", ignoreCase = true)
        .replace("&gt;", ">", ignoreCase = true)
}

/** 页面声明的图标候选，只保留本站 http/https 地址。 */
object FaviconHtml {
    private val linkTag = Regex("""(?is)<link\b([^>]*)>""")
    private val baseTag = Regex("""(?is)<base\b([^>]*)>""")
    private val attribute = Regex("""(?is)([a-zA-Z_:][-a-zA-Z0-9_:.]*)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'=<>`]+))""")
    private val comments = Regex("""(?is)<!--.*?-->""")

    data class Candidate(val url: String, val priority: Int)

    /**
     * 按页面声明顺序解析，icon/shortcut icon 优先于 apple-touch-icon；
     * 最后始终追加站点根 `/favicon.ico` 作为回退。地址已去重并过滤跨站。
     */
    fun iconCandidates(pageUrl: String, html: String, maxDeclared: Int = 3): List<String> {
        val page = FaviconUrls.normalizeHttpUrl(pageUrl) ?: return emptyList()
        val clean = comments.replace(html, "")
        val baseHref = baseTag.find(clean)?.let { parseAttributes(it.groupValues[1])["href"] }
        val resolutionBase = baseHref?.let { FaviconUrls.resolveIconUrl(page, it) } ?: page
        val parsed = ArrayList<Candidate>()
        linkTag.findAll(clean).forEach { match ->
            val attrs = parseAttributes(match.groupValues[1])
            val rel = attrs["rel"]?.lowercase(Locale.ROOT)?.split(Regex("""\s+""")) ?: return@forEach
            val kind = when {
                rel.contains("apple-touch-icon") || rel.contains("apple-touch-icon-precomposed") -> 2
                rel.contains("icon") -> 0
                else -> return@forEach
            }
            val href = attrs["href"]?.takeIf { it.isNotBlank() } ?: return@forEach
            val resolved = FaviconUrls.resolveIconUrl(resolutionBase, href) ?: return@forEach
            parsed += Candidate(resolved, kind)
        }
        val declared = parsed.sortedBy { it.priority }.map { it.url }.distinct().take(maxDeclared.coerceAtLeast(0))
        val fallback = FaviconUrls.siteFaviconUrl(page)?.plus("favicon.ico") ?: return declared
        return (declared + fallback).distinct()
    }

    private fun parseAttributes(raw: String): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        attribute.findAll(raw).forEach { m ->
            val name = m.groupValues[1].lowercase(Locale.ROOT)
            val value = m.groups[2]?.value ?: m.groups[3]?.value ?: m.groups[4]?.value ?: ""
            result[name] = FaviconUrls.decodeHtmlEntities(value)
        }
        return result
    }
}

/** 首字兜底：拉丁字符大写；标题为空时取 host 首字符；都不存在时用 `?`。 */
fun faviconFallbackLetter(title: String, url: String): String {
    val cleaned = title.trim()
    if (cleaned.isNotEmpty()) return firstUppercase(cleaned)
    val host = runCatching { URI(FaviconUrls.normalizeHttpUrl(url)) }.getOrNull()?.host
        ?: runCatching { URI(url.trim()).host }.getOrNull()
    if (!host.isNullOrBlank()) return firstUppercase(host)
    return "?"
}

private fun firstUppercase(value: String): String {
    val first = value.codePointAt(0)
    val text = String(Character.toChars(first))
    return text.uppercase(Locale.ROOT)
}

/** 位图边界检查：在真正解码前限制边长与总像素，防止图片炸弹。 */
fun faviconImageWithinLimits(width: Int, height: Int, maxEdge: Int = 512, maxPixels: Long = 512L * 512L): Boolean =
    width in 1..maxEdge && height in 1..maxEdge && width.toLong() * height.toLong() <= maxPixels
