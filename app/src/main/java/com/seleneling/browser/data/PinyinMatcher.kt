package com.seleneling.browser.data

/**
 * 离线拼音匹配（不依赖 Android / 第三方库）。
 *
 * 数据来自 Unihan `kMandarin` 的第一个读音，见 [PinyinData]。
 * 匹配规则：先按原文子串（忽略大小写）匹配；否则从文本任一位置开始，
 * 每个汉字可以消费其拼音音节的任意非空前缀，非汉字逐字匹配，文本空白可跳过。
 */
object PinyinMatcher {
    /** 汉字的拼音音节（小写、无调、ü 写作 v）；非汉字或没有读音时返回 null。 */
    fun syllableOf(c: Char): String? {
        val code = c.code
        if (code < PinyinData.START || code > PinyinData.END) return null
        val index = PinyinData.INDEX[code - PinyinData.START].code - 0x100
        if (index <= 0 || index >= PinyinData.SYLLABLES.size) return null
        return PinyinData.SYLLABLES[index]
    }

    /**
     * [query] 去掉所有空白、转小写（ü → v）后匹配 [text]。
     * 空查询（或只有空白）返回 true，便于搜索框“清空即全部”的行为。
     */
    fun matches(text: String, query: String): Boolean {
        val q = normalizeQuery(query)
        if (q.isEmpty()) return true
        // 规则 a：保留原来的子串匹配。
        if (text.contains(q, ignoreCase = true)) return true

        // 规则 b/c：从每个位置开始做记忆化回溯，汉字只能从音节开头消费。
        val memo = HashMap<Long, Boolean>()
        fun solve(textIndex: Int, queryIndex: Int): Boolean {
            if (queryIndex == q.length) return true
            if (textIndex == text.length) return false
            val key = (textIndex.toLong() shl 32) or queryIndex.toLong()
            memo[key]?.let { return it }
            val c = text[textIndex]
            val result = if (c.isWhitespace()) {
                solve(textIndex + 1, queryIndex)
            } else {
                val syllable = syllableOf(c)
                if (syllable != null) {
                    val max = minOf(syllable.length, q.length - queryIndex)
                    var matched = false
                    var take = 1
                    while (take <= max) {
                        if (syllable.regionMatches(0, q, queryIndex, take) &&
                            solve(textIndex + 1, queryIndex + take)
                        ) {
                            matched = true
                            break
                        }
                        take++
                    }
                    matched
                } else {
                    q[queryIndex].equals(c, ignoreCase = true) && solve(textIndex + 1, queryIndex + 1)
                }
            }
            memo[key] = result
            return result
        }
        for (start in text.indices) {
            if (solve(start, 0)) return true
        }
        return false
    }

    /** 任一字段命中（null 按空串处理）；空查询仍返回 true。 */
    fun matchesAny(query: String, vararg fields: String?): Boolean =
        fields.any { matches(it.orEmpty(), query) }

    private fun normalizeQuery(query: String): String = buildString {
        for (ch in query) {
            if (ch.isWhitespace()) continue
            append(
                when (ch.lowercaseChar()) {
                    'ü', 'ǖ', 'ǘ', 'ǚ', 'ǜ' -> 'v'
                    else -> ch.lowercaseChar()
                },
            )
        }
    }
}
