package com.seleneling.browser.privacy

enum class ProtectionLevel {
    OFF,
    STANDARD,
    STRICT,
}

/**
 * 第一版只做主机名拦截，并按拦截到的主机名计数。
 * 不解析 EasyList 的元素隐藏规则（那会拖慢 shouldInterceptRequest）。
 */
class HostBlocker(
    private val trackerHosts: Set<String>,
    private val extraStrictHosts: Set<String> = emptySet(),
) {
    data class Decision(val blocked: Boolean, val host: String?)

    fun shouldBlock(url: String, level: ProtectionLevel): Decision {
        if (level == ProtectionLevel.OFF) return Decision(false, null)
        val host = hostOf(url) ?: return Decision(false, null)
        if (matches(host, trackerHosts)) return Decision(true, host)
        if (level == ProtectionLevel.STRICT && matches(host, extraStrictHosts)) {
            return Decision(true, host)
        }
        return Decision(false, host)
    }

    companion object {
        fun hostOf(url: String): String? {
            val noFrag = url.substringBefore('#').substringBefore('?')
            val afterScheme = noFrag.substringAfter("://", missingDelimiterValue = "")
            if (afterScheme.isEmpty()) return null
            return afterScheme.substringBefore('/').substringBefore('@')
                .substringAfterLast('@').lowercase().trimEnd('.')
                .substringBefore('%')
                .let { if (it.contains(":")) it.substringBefore(':') else it }
                .takeIf { it.isNotBlank() }
        }

        fun matches(host: String, list: Set<String>): Boolean {
            if (host in list) return true
            return list.any { pattern ->
                host == pattern || host.endsWith(".$pattern")
            }
        }
    }
}

object BuiltInTrackerHosts {
    val standard: Set<String> = setOf(
        "google-analytics.com",
        "ssl.google-analytics.com",
        "www.google-analytics.com",
        "googletagmanager.com",
        "www.googletagmanager.com",
        "doubleclick.net",
        "googleadservices.com",
        "googlesyndication.com",
        "facebook.net",
        "connect.facebook.net",
        "pixel.facebook.com",
        "ads.twitter.com",
        "analytics.twitter.com",
        "hotjar.com",
        "static.hotjar.com",
        "scorecardresearch.com",
        "quantserve.com",
        "adservice.google.com",
        "pagead2.googlesyndication.com",
    )

    val strictExtras: Set<String> = setOf(
        "adnxs.com",
        "adsrvr.org",
        "advertising.com",
        "adsafeprotected.com",
        "criteo.com",
        "criteo.net",
        "taboola.com",
        "outbrain.com",
        "pubmatic.com",
        "rubiconproject.com",
        "casalemedia.com",
        "openx.net",
        "moatads.com",
    )
}
