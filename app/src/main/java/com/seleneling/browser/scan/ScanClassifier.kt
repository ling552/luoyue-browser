package com.seleneling.browser.scan

/**
 * 扫码结果分类。识别成功后必须先停在结果卡，由用户点按钮，绝不自动打开。
 * http/https 网址 → 打开 / 复制；普通文本 → 搜索 / 复制；其它协议（intent / javascript / file 等）→ 只复制；
 * Wi‑Fi → 复制密码。
 */
enum class ScanAction { OPEN, SEARCH, COPY }

enum class ScanKind { URL, TEXT, WIFI, OTHER }

data class ScanVerdict(
    val raw: String,
    val kind: ScanKind,
    val title: String,
    val display: String,
    val actions: List<ScanAction>,
    val openUrl: String? = null,
    val searchQuery: String? = null,
    val copyText: String,
)

object ScanClassifier {
    const val TITLE_URL = "识别到网址"
    const val TITLE_TEXT = "识别到文本"
    const val TITLE_WIFI = "识别到 Wi‑Fi"
    const val TITLE_OTHER = "识别到内容"
    const val OPEN = "打开"
    const val SEARCH = "搜索"
    const val COPY = "复制"
    const val COPY_PASSWORD = "复制密码"


    /**
     * 不可见 / 空白类码点都不能出现在可打开的网址里。必须按 code point 判断：
     * 国旗等序列里的标签字符（如 U+E0067）是代理对，按 Char 迭代会落在 Cs 而不是 Cf，从而漏掉。
     * 类别：Cc、Cf（零宽 / 软连字符 / 双向控制 / 标签符 / BOM）、Zs、Zl、Zp，以及未成对的代理、Java 空白。
     * 普通 emoji（So，如 😀）不算，网址里可以保留「打开」。
     */
    fun isDisqualifyingCodePoint(cp: Int): Boolean {
        if (cp <= 0xFFFF && cp.toChar().isWhitespace()) return true
        return when (Character.getType(cp)) {
            Character.CONTROL.toInt(),
            Character.FORMAT.toInt(),
            Character.SPACE_SEPARATOR.toInt(),
            Character.LINE_SEPARATOR.toInt(),
            Character.PARAGRAPH_SEPARATOR.toInt(),
            Character.SURROGATE.toInt(),
            -> true
            else -> false
        }
    }

    fun isDisqualifyingChar(c: Char): Boolean = isDisqualifyingCodePoint(c.code)

    fun hasDisqualifyingCodePoint(text: String): Boolean {
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            if (isDisqualifyingCodePoint(cp)) return true
            i += Character.charCount(cp)
        }
        return false
    }

    fun classify(raw: String): ScanVerdict {
        val text = raw.trim()
        if (text.isEmpty()) {
            return ScanVerdict(raw, ScanKind.TEXT, TITLE_TEXT, raw, listOf(ScanAction.COPY), copyText = raw)
        }
        parseWifi(text)?.let { (display, password) ->
            val copy = password.ifBlank { display }
            return ScanVerdict(
                raw = text, kind = ScanKind.WIFI, title = TITLE_WIFI, display = display,
                actions = listOf(ScanAction.COPY), copyText = copy,
            )
        }
        val scheme = schemeOf(text)
        val http = scheme.equals("http", true) || scheme.equals("https", true)
        if (http && !hasDisqualifyingCodePoint(text)) {
            val url = text
            return ScanVerdict(
                raw = text, kind = ScanKind.URL, title = TITLE_URL,
                display = displayUrl(url),
                actions = listOf(ScanAction.COPY, ScanAction.OPEN),
                openUrl = url, copyText = url,
            )
        }
        // 含空白或零宽 / 格式 / 双向控制字符的 http(s) 按文本处理（搜索/复制），不提供「打开」。
        if (scheme != null && !http) {
            return ScanVerdict(
                raw = text, kind = ScanKind.OTHER, title = TITLE_OTHER, display = text,
                actions = listOf(ScanAction.COPY), copyText = text,
            )
        }
        return ScanVerdict(
            raw = text, kind = ScanKind.TEXT, title = TITLE_TEXT, display = text,
            actions = listOf(ScanAction.COPY, ScanAction.SEARCH),
            searchQuery = text, copyText = text,
        )
    }

    fun actionLabel(action: ScanAction, kind: ScanKind): String = when (action) {
        ScanAction.OPEN -> OPEN
        ScanAction.SEARCH -> SEARCH
        ScanAction.COPY -> if (kind == ScanKind.WIFI) COPY_PASSWORD else COPY
    }

    private val knownSchemes = setOf(
        "javascript", "mailto", "intent", "file", "content", "data",
        "about", "blob", "ftp", "ws", "wss", "view-source", "market", "smb", "tel", "sms",
    )

    internal fun schemeOf(text: String): String? {
        val i = text.indexOf(':')
        if (i <= 0) return null
        val s = text.substring(0, i)
        // 只认 ASCII 方案名，避免把「姓名:张三」当成协议。
        if (s.isEmpty() || s.first() !in 'A'..'Z' && s.first() !in 'a'..'z') return null
        if (s.any { c -> c !in 'A'..'Z' && c !in 'a'..'z' && c !in '0'..'9' && c != '+' && c != '.' && c != '-' }) return null
        if (s.length > 24) return null
        val rest = text.substring(i + 1)
        // 无 "://" 的「localhost:3000」不是协议。
        if (!rest.startsWith("//") && s.lowercase() !in knownSchemes) return null
        return s
    }

    private fun displayUrl(url: String): String =
        url.removePrefix("https://").removePrefix("http://")

    /**
     * WIFI:S:<ssid>;T:<type>;P:<password>;;  （字段顺序不固定）
     */
    fun parseWifi(raw: String): Pair<String, String>? {
        val t = raw.trim()
        if (!t.startsWith("WIFI:", ignoreCase = true)) return null
        val body = t.substring(5)
        val fields = linkedMapOf<String, String>()
        var i = 0
        while (i < body.length) {
            val sep = body.indexOf(':', i)
            if (sep < 0) break
            val key = body.substring(i, sep)
            var j = sep + 1
            val value = StringBuilder()
            while (j < body.length) {
                val c = body[j]
                if (c == '\\' && j + 1 < body.length) {
                    value.append(body[j + 1]); j += 2; continue
                }
                if (c == ';') break
                value.append(c); j++
            }
            if (key.isNotBlank()) fields[key.uppercase()] = value.toString()
            i = (if (j < body.length && body[j] == ';') j + 1 else j)
        }
        val ssid = fields["S"].orEmpty()
        val password = fields["P"].orEmpty()
        val type = fields["T"].orEmpty()
        val display = buildString {
            append(if (ssid.isNotBlank()) ssid else t)
            if (type.isNotBlank()) append(" · ").append(type)
            if (password.isNotBlank()) append("\n密码 ").append(password)
        }
        return display to password
    }
}
