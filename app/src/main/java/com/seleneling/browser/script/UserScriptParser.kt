package com.seleneling.browser.script

data class UserScriptMeta(
    val name: String,
    val namespace: String? = null,
    val version: String? = null,
    val matches: List<String> = emptyList(),
    val includes: List<String> = emptyList(),
    val excludes: List<String> = emptyList(),
    val runAt: RunAt = RunAt.DOCUMENT_IDLE,
    val grants: Set<String> = emptySet(),
    /** `@connect`：脚本声明要跨域访问的域名（仅作安装时的授权候选，默认不授权）。 */
    val connects: List<String> = emptyList(),
    val description: String? = null,
    /** `@author`（0.3.2 安装面板显示）。 */
    val author: String? = null,
)

enum class RunAt {
    DOCUMENT_START,
    DOCUMENT_END,
    DOCUMENT_IDLE,
}

object UserScriptParser {
    private val header = Regex(
        """//\s*==UserScript==\s*(.*?)\s*//\s*==/UserScript==""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
    )
    private val line = Regex("""^//\s*@([A-Za-z0-9_-]+)\s+(.*)$""")

    fun parse(source: String): UserScriptMeta = runCatching { parseUnchecked(source) }.getOrElse {
        UserScriptMeta(name = "未命名脚本")
    }

    internal fun parseUnchecked(source: String): UserScriptMeta {
        val block = header.find(source)?.groupValues?.get(1) ?: ""
        val values = linkedMapOf<String, MutableList<String>>()
        block.lineSequence().forEach { raw ->
            val match = line.find(raw.trim()) ?: return@forEach
            values.getOrPut(match.groupValues[1].lowercase()) { mutableListOf() }
                .add(match.groupValues[2].trim())
        }
        val runAt = when (values["run-at"]?.firstOrNull()?.lowercase()) {
            "document-start" -> RunAt.DOCUMENT_START
            "document-end" -> RunAt.DOCUMENT_END
            else -> RunAt.DOCUMENT_IDLE
        }
        return UserScriptMeta(
            name = values["name"]?.firstOrNull().orEmpty().ifBlank { "未命名脚本" },
            namespace = values["namespace"]?.firstOrNull(),
            version = values["version"]?.firstOrNull(),
            matches = values["match"].orEmpty(),
            includes = values["include"].orEmpty(),
            excludes = values["exclude"].orEmpty(),
            runAt = runAt,
            grants = values["grant"].orEmpty().toSet(),
            connects = values["connect"].orEmpty().map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct(),
            description = values["description"]?.firstOrNull(),
            author = values["author"]?.firstOrNull(),
        )
    }
}

object UserScriptMatcher {
    fun matches(url: String, meta: UserScriptMeta): Boolean {
        if (meta.excludes.any { matchPattern(url, it) }) return false
        val positives = meta.matches + meta.includes
        if (positives.isEmpty()) return false
        return positives.any { matchPattern(url, it) }
    }

    fun matchPattern(url: String, pattern: String): Boolean {
        val p = pattern.trim()
        if (p.isEmpty()) return false
        if (p == "<all_urls>" || p == "*") {
            return url.startsWith("http://") || url.startsWith("https://")
        }
        return runCatching { globToRegex(p).matches(url) }.getOrDefault(false)
    }

    // Supports common @match globs such as star-colon-slash-slash host patterns.
    fun globToRegex(pattern: String): Regex {
        val out = StringBuilder("^")
        var i = 0
        while (i < pattern.length) {
            val c = pattern[i]
            when {
                pattern.startsWith("*://", i) -> {
                    out.append("https?://")
                    i += 4
                }
                c == '*' -> {
                    out.append(".*")
                    i += 1
                }
                c == '?' -> {
                    out.append('.')
                    i += 1
                }
                else -> {
                    if ("\\.[]{}()+-^$|".contains(c)) out.append('\\')
                    out.append(c)
                    i += 1
                }
            }
        }
        out.append('$')
        return Regex(out.toString())
    }
}

object ScriptGrants {
    const val GM_XML_HTTP_REQUEST = "GM_xmlhttpRequest"
    const val GM_NOTIFICATION = "GM_notification"
    const val GM_SET_VALUE = "GM_setValue"
    const val GM_GET_VALUE = "GM_getValue"

    // Cross-origin is denied by default; enable only after per-host authorization.
    fun crossOriginAllowed(grants: Set<String>, userAuthorized: Boolean): Boolean {
        val wants = grants.any { it.equals(GM_XML_HTTP_REQUEST, ignoreCase = true) }
        return wants && userAuthorized
    }

    fun wants(grants: Set<String>, grant: String): Boolean = grants.any { it.equals(grant, ignoreCase = true) }

    /** 目标主机是否在用户授权的域名里（授权 example.com 同时覆盖其子域名）。`*` 不会被当作通配授权。 */
    fun hostAuthorized(host: String, grantedHosts: Set<String>): Boolean {
        val h = host.lowercase().trimEnd('.')
        if (h.isEmpty()) return false
        return grantedHosts.any { g ->
            val d = g.lowercase().trim().removePrefix("*.").trimEnd('.')
            d.isNotEmpty() && d != "*" && (h == d || h.endsWith(".$d"))
        }
    }
}
