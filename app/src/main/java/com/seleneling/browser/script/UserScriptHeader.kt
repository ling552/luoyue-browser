package com.seleneling.browser.script

import java.io.File
import java.io.InputStream

/**
 * 只读脚本开头的元数据头（不把整份脚本读进内存）。
 * 0.3.2：大脚本（几十 MB）的列表、迁移、更新判断都只靠这里。
 */
object UserScriptHeader {
    const val START = "==UserScript=="
    const val END = "==/UserScript=="
    /** 普通 .js 只在开头这么多字节里找 `// ==UserScript==`。 */
    const val SNIFF_BYTES = 64 * 1024
    /** 元数据头最长读这么多（超出就当头不完整）。 */
    const val MAX_HEADER_BYTES = 256 * 1024

    private val startLine = Regex("""//\s*==UserScript==""", RegexOption.IGNORE_CASE)
    private val endLine = Regex("""//\s*==/UserScript==""", RegexOption.IGNORE_CASE)

    /** 文本里有没有用户脚本头的开头标记。 */
    fun hasStart(text: CharSequence): Boolean = startLine.containsMatchIn(text)
    fun hasEnd(text: CharSequence): Boolean = endLine.containsMatchIn(text)

    /** 从流里只读到 `==/UserScript==` 为止并解析；没有头返回 null。 */
    fun read(input: InputStream): UserScriptMeta? {
        val head = StringBuilder()
        val buf = ByteArray(8 * 1024)
        val bytes = java.io.ByteArrayOutputStream()
        while (bytes.size() < MAX_HEADER_BYTES) {
            val n = input.read(buf)
            if (n < 0) break
            bytes.write(buf, 0, n)
            head.setLength(0)
            head.append(String(bytes.toByteArray(), Charsets.UTF_8))
            if (hasEnd(head)) break
            if (bytes.size() >= SNIFF_BYTES && !hasStart(head)) return null
        }
        if (!hasStart(head)) return null
        return UserScriptParser.parse(head.toString())
    }

    fun read(file: File): UserScriptMeta? = runCatching { file.inputStream().buffered().use { read(it) } }.getOrNull()
}
