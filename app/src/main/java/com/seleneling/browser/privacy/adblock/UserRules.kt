package com.seleneling.browser.privacy.adblock

/**
 * 自定义规则行的分类与导入（设计稿 52b）。
 * 类型文案与稿面一致：拦截域名 / 拦截地址 / 隐藏元素 / 白名单 / 第三方 / 正则 / 注释。
 */
enum class UserRuleKind(val label: String) {
    DOMAIN("拦截域名"),
    ADDRESS("拦截地址"),
    ELEMENT("隐藏元素"),
    EXCEPTION("白名单"),
    THIRD_PARTY("第三方"),
    REGEX("正则"),
    COMMENT("注释"),
    UNKNOWN("规则"),
}

data class UserRuleLine(
    val raw: String,
    val kind: UserRuleKind,
    val invalid: Boolean = false,
    val invalidReason: String? = if (invalid) UserRules.INVALID_REASON else null,
) {
    val isException: Boolean get() = kind == UserRuleKind.EXCEPTION
    val isComment: Boolean get() = kind == UserRuleKind.COMMENT
}

object UserRules {
    const val INVALID_REASON = "语法错误 · 不生效"
    const val IMPORT_MAX_BYTES = 2L * 1024 * 1024
    const val ADD_HINT = "添加规则，如 ||ads.example.com^"

    fun parse(text: String): List<UserRuleLine> =
        text.split('\n').map { it.trimEnd() }.filter { it.isNotBlank() }.map { classify(it) }

    fun classify(raw: String): UserRuleLine {
        val line = raw.trim()
        if (line.isEmpty()) return UserRuleLine(raw, UserRuleKind.UNKNOWN, invalid = true)
        if (line.startsWith("!") || line.startsWith("[")) {
            return UserRuleLine(line, UserRuleKind.COMMENT)
        }
        if ("#?#" in line || "#$#" in line) {
            return UserRuleLine(line, UserRuleKind.ELEMENT, invalid = true)
        }
        if ("#@#" in line || "##" in line) {
            val sel = line.substringAfter("#@#").substringAfter("##").trim()
            return UserRuleLine(line, UserRuleKind.ELEMENT, invalid = sel.isEmpty())
        }
        if (line.startsWith("@@")) {
            val body = line.removePrefix("@@").trim()
            return UserRuleLine(line, UserRuleKind.EXCEPTION, invalid = body.isEmpty())
        }
        if (isRegexRule(line)) {
            // 引擎跳过 /regex/ 网络规则，界面标成正则且不生效，但仍保存。
            return UserRuleLine(line, UserRuleKind.REGEX, invalid = true)
        }
        val options = optionsOf(line).map { it.lowercase() }
        if (options.any { it == "popup" || it.startsWith("csp") || it.startsWith("redirect") }) {
            return UserRuleLine(line, UserRuleKind.ADDRESS, invalid = true)
        }
        val pattern = patternOf(line)
        if (pattern.isBlank()) return UserRuleLine(line, UserRuleKind.UNKNOWN, invalid = true)
        val third = options.any { it == "third-party" || it == "3p" }
        if (third) return UserRuleLine(line, UserRuleKind.THIRD_PARTY)
        if (isDomainOnly(pattern)) return UserRuleLine(line, UserRuleKind.DOMAIN)
        return UserRuleLine(line, UserRuleKind.ADDRESS)
    }

    fun isRegexRule(line: String): Boolean {
        val p = patternOf(line)
        return p.length >= 2 && p.startsWith("/") && (p.endsWith("/") || p.drop(1).contains("/"))
    }

    fun toText(lines: List<UserRuleLine>): String =
        lines.joinToString("\n") { it.raw.trim() }.trim() + if (lines.isEmpty()) "" else "\n"

    fun add(existing: String, raw: String): Pair<String, String?> {
        val line = raw.trim()
        if (line.isEmpty()) return existing to "请输入规则"
        val parsed = parse(existing)
        if (parsed.any { it.raw.equals(line, ignoreCase = false) }) return existing to "已经有这条规则"
        return toText(parsed + classify(line)) to null
    }

    /** 导入 .txt：去空行、去重（与已有规则比），超出大小由调用方先拦截。 */
    fun mergeImport(existing: String, imported: String): Pair<String, Int> {
        val have = parse(existing)
        val seen = have.map { it.raw }.toMutableSet()
        val added = ArrayList<UserRuleLine>()
        for (line in parse(imported)) {
            if (line.raw in seen) continue
            seen += line.raw
            added += line
        }
        return toText(have + added) to added.size
    }

    fun removeAt(existing: String, raw: String): String {
        val keep = parse(existing).filterNot { it.raw == raw }
        return toText(keep)
    }

    fun removeAll(existing: String, raws: Set<String>): String =
        toText(parse(existing).filterNot { it.raw in raws })

    private fun patternOf(line: String): String {
        val d = unescapedDollar(line)
        return if (d > 0) line.substring(0, d) else line
    }

    private fun optionsOf(line: String): List<String> {
        val d = unescapedDollar(line)
        if (d <= 0) return emptyList()
        return line.substring(d + 1).split(',').map { it.trim() }.filter { it.isNotEmpty() }
    }

    private fun unescapedDollar(s: String): Int {
        var i = s.lastIndexOf('$')
        if (i <= 0) return -1
        val after = s.substring(i + 1)
        if (after.isEmpty()) return -1
        val name = after.substringBefore(',').removePrefix("~").substringBefore('=').lowercase()
        val known = name in setOf(
            "third-party", "3p", "first-party", "1p", "important", "domain", "match-case",
            "script", "image", "stylesheet", "font", "media", "xhr", "xmlhttprequest",
            "subdocument", "document", "websocket", "other", "popup", "csp", "redirect",
        ) || name.startsWith("redirect") || name.startsWith("rewrite") || name.startsWith("csp")
        return if (known) i else -1
    }

    private fun isDomainOnly(pattern: String): Boolean {
        if (!pattern.startsWith("||")) return false
        val body = pattern.removePrefix("||").removeSuffix("|")
        // ||host^ 或 ||host^| ，不含路径或 *
        val host = body.substringBefore('^')
        if (host.isEmpty() || '/' in host || '*' in host) return false
        val rest = body.substringAfter('^', missingDelimiterValue = "")
        return rest.isEmpty() || rest == "|"
    }
}
