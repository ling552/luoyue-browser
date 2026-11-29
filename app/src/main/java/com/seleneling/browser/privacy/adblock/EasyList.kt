package com.seleneling.browser.privacy.adblock

/**
 * 0.3.9：ABP / EasyList 语法子集。
 * 支持：注释、网络过滤（||、|、*、^、@@ 例外、$third-party、~$third-party、$domain=a|~b、
 * 资源类型 script/image/stylesheet/xmlhttprequest/subdocument/media/font/other、$important）。
 * 不支持的选项（popup、csp、redirect、rewrite、elemhide 等）整条跳过。
 * 正则 `/.../` 跳过。元素隐藏 `##` / `#@#`（通用与按域名）；`#?#` / `$#` 等扩展语法跳过。
 */
enum class RequestType {
    SCRIPT, IMAGE, STYLESHEET, XHR, SUBDOCUMENT, MEDIA, FONT, OTHER, DOCUMENT;

    companion object {
        fun fromName(raw: String): RequestType? = when (raw.lowercase()) {
            "script" -> SCRIPT
            "image" -> IMAGE
            "stylesheet" -> STYLESHEET
            "xmlhttprequest", "xhr" -> XHR
            "subdocument" -> SUBDOCUMENT
            "media" -> MEDIA
            "font" -> FONT
            "other" -> OTHER
            "document" -> DOCUMENT
            else -> null
        }

        fun guess(url: String, isMainFrame: Boolean, accept: String? = null): RequestType {
            if (isMainFrame) return DOCUMENT
            val path = url.substringBefore('#').substringBefore('?').lowercase()
            val ext = path.substringAfterLast('.', missingDelimiterValue = "")
            return when (ext) {
                "js", "mjs" -> SCRIPT
                "css" -> STYLESHEET
                "png", "jpg", "jpeg", "gif", "webp", "svg", "ico", "bmp", "avif" -> IMAGE
                "woff", "woff2", "ttf", "otf", "eot" -> FONT
                "mp4", "webm", "mkv", "m4v", "mp3", "m4a", "aac", "wav", "ogg" -> MEDIA
                "html", "htm", "shtml" -> SUBDOCUMENT
                else -> {
                    val a = accept?.lowercase().orEmpty()
                    when {
                        "javascript" in a -> SCRIPT
                        "text/css" in a -> STYLESHEET
                        a.startsWith("image/") -> IMAGE
                        a.startsWith("font/") || "font-woff" in a -> FONT
                        a.startsWith("video/") || a.startsWith("audio/") -> MEDIA
                        "text/html" in a -> SUBDOCUMENT
                        else -> OTHER
                    }
                }
            }
        }
    }
}

enum class FilterKind { BLOCK, EXCEPTION }

data class DomainOption(val include: List<String>, val exclude: List<String>) {
    fun allows(pageHost: String?): Boolean {
        val host = pageHost?.lowercase()?.trimEnd('.') ?: return include.isEmpty()
        if (exclude.any { hostMatches(host, it) }) return false
        if (include.isEmpty()) return true
        return include.any { hostMatches(host, it) }
    }

    companion object {
        fun parse(raw: String): DomainOption {
            val inc = mutableListOf<String>()
            val exc = mutableListOf<String>()
            raw.split('|').map { it.trim().lowercase() }.filter { it.isNotEmpty() }.forEach { p ->
                if (p.startsWith("~")) exc += p.substring(1) else inc += p
            }
            return DomainOption(inc, exc)
        }

        fun hostMatches(host: String, pattern: String): Boolean =
            host == pattern || host.endsWith(".$pattern")
    }
}

/**
 * 网络规则的无正则匹配：按 `*` 切成字面片段，`^` 是分隔符（非 [A-Za-z0-9._%-]，或串尾），
 * `|` 锚定首尾，`||` 按主机标签边界锚定。默认大小写不敏感；`$match-case` 除外。
 * `/regex/` 规则在解析时已跳过。无需正则的规则不编译 Regex。
 */
sealed class PatternPart {
    data class Lit(val text: String) : PatternPart()
    data object Sep : PatternPart()
}

data class AbpPattern(
    val raw: String,
    val domainAnchor: Boolean,
    val startAnchor: Boolean,
    val endAnchor: Boolean,
    val chunks: List<List<PatternPart>>,
    val matchCase: Boolean,
) {
    fun matches(url: String): Boolean {
        val hay = if (matchCase) url else url.lowercase()
        if (domainAnchor) {
            for (start in hostLabelStarts(hay)) {
                if (matchAnchored(hay, start)) return true
            }
            return false
        }
        if (startAnchor) return matchAnchored(hay, 0)
        return matchUnanchored(hay)
    }

    private fun matchAnchored(hay: String, start: Int): Boolean {
        if (chunks.isEmpty()) return !endAnchor || start == hay.length
        val firstEnd = matchChunk(hay, start, chunks[0]) ?: return false
        return matchRest(hay, firstEnd, 1)
    }

    private fun matchUnanchored(hay: String): Boolean {
        if (chunks.isEmpty()) return true
        if (chunks[0].isEmpty()) return matchRest(hay, 0, 1)
        var from = 0
        while (from <= hay.length) {
            val start = locateChunk(hay, from, chunks[0]) ?: return false
            val end = matchChunk(hay, start, chunks[0]) ?: run { from = start + 1; continue }
            if (matchRest(hay, end, 1)) return true
            from = start + 1
        }
        return false
    }

    private fun matchRest(hay: String, pos: Int, index: Int): Boolean {
        if (index >= chunks.size) return !endAnchor || pos == hay.length
        val chunk = chunks[index]
        if (chunk.isEmpty()) {
            return if (index == chunks.size - 1) true else matchRest(hay, pos, index + 1)
        }
        var from = pos
        while (from <= hay.length) {
            val start = locateChunk(hay, from, chunk) ?: return false
            if (start < from) { from++; continue }
            val end = matchChunk(hay, start, chunk) ?: run { from = start + 1; continue }
            if (matchRest(hay, end, index + 1)) return true
            from = start + 1
        }
        return false
    }

    companion object {
        fun parse(pattern: String, matchCase: Boolean = false): AbpPattern {
            var p = pattern
            var domain = false
            var start = false
            var end = false
            if (p.startsWith("||")) { domain = true; p = p.substring(2) }
            else if (p.startsWith("|")) { start = true; p = p.substring(1) }
            if (p.endsWith("|") && !p.endsWith("*|") && p.isNotEmpty()) {
                end = true
                p = p.substring(0, p.length - 1)
            }
            val source = if (matchCase) p else p.lowercase()
            val chunks = ArrayList<List<PatternPart>>()
            var cur = ArrayList<PatternPart>()
            val lit = StringBuilder()
            fun flushLit() {
                if (lit.isNotEmpty()) { cur.add(PatternPart.Lit(lit.toString())); lit.clear() }
            }
            for (c in source) {
                when (c) {
                    '*' -> { flushLit(); chunks += cur; cur = ArrayList() }
                    '^' -> { flushLit(); cur.add(PatternPart.Sep) }
                    else -> lit.append(c)
                }
            }
            flushLit()
            chunks += cur
            return AbpPattern(pattern, domain, start, end, chunks, matchCase)
        }

        fun isSeparator(c: Char): Boolean =
            !(c.isLetterOrDigit() || c == '_' || c == '-' || c == '.' || c == '%')

        fun hostLabelStarts(url: String): List<Int> {
            val scheme = url.indexOf("://")
            var start = if (scheme >= 0) scheme + 3 else 0
            var end = url.length
            for (i in start until url.length) {
                val c = url[i]
                if (c == '/' || c == '?' || c == '#') { end = i; break }
            }
            val at = url.indexOf('@', start)
            if (at in start until end) start = at + 1
            val out = ArrayList<Int>()
            out += start
            var i = start
            while (i < end) {
                if (url[i] == '.') out += i + 1
                i++
            }
            return out
        }

        fun matchChunk(hay: String, at: Int, chunk: List<PatternPart>): Int? {
            var i = at
            for (part in chunk) {
                when (part) {
                    is PatternPart.Lit -> {
                        if (i + part.text.length > hay.length) return null
                        if (!hay.regionMatches(i, part.text, 0, part.text.length)) return null
                        i += part.text.length
                    }
                    PatternPart.Sep -> {
                        if (i == hay.length) continue
                        if (!isSeparator(hay[i])) return null
                        i++
                    }
                }
            }
            return i
        }

        fun locateChunk(hay: String, from: Int, chunk: List<PatternPart>): Int? {
            if (from > hay.length) return null
            if (chunk.isEmpty()) return from
            when (val first = chunk[0]) {
                is PatternPart.Lit -> {
                    if (first.text.isEmpty()) return from
                    val idx = hay.indexOf(first.text, from)
                    return if (idx < 0) null else idx
                }
                PatternPart.Sep -> {
                    if (from == hay.length) return from
                    var i = from
                    while (i < hay.length) {
                        if (isSeparator(hay[i])) return i
                        i++
                    }
                    return hay.length // ^ also matches end
                }
            }
        }
    }
}

data class NetworkFilter(
    val kind: FilterKind,
    val important: Boolean,
    val compiled: AbpPattern,
    val thirdParty: Boolean?,
    val domains: DomainOption?,
    val types: Set<RequestType>?,
    val typesNegated: Boolean,
    val token: String,
    val matchCase: Boolean = false,
) {
    val pattern: String get() = compiled.raw

    fun applies(type: RequestType, isThirdParty: Boolean, pageHost: String?): Boolean {
        if (thirdParty != null && isThirdParty != thirdParty) return false
        if (domains != null && !domains.allows(pageHost)) return false
        if (types != null) {
            val inSet = type in types
            if (typesNegated && inSet) return false
            if (!typesNegated && !inSet) return false
        }
        return true
    }

    fun matchesUrl(url: String): Boolean = compiled.matches(url)
}

object CosmeticCss {
    const val SELECTORS_PER_CHUNK = 200
    const val MAX_SELECTORS_PER_PAGE = 8_000
    const val MAX_CSS_CHARS = 100_000
    const val RULE_SUFFIX = "{display:none!important;}"

    data class Result(val chunks: List<String>, val selectorCount: Int, val truncated: Boolean) {
        val css: String get() = chunks.joinToString("")
        val isEmpty: Boolean get() = chunks.isEmpty()
    }

    fun build(selectors: Collection<String>): Result {
        if (selectors.isEmpty()) return Result(emptyList(), 0, false)
        val safe = selectors.filter { it.isNotEmpty() && '{' !in it && '}' !in it }
        val limited = safe.take(MAX_SELECTORS_PER_PAGE)
        val truncatedCount = limited.size < safe.size
        val chunks = ArrayList<String>()
        var chars = 0
        var truncated = truncatedCount
        val pool = limited.toList()
        var i = 0
        while (i < pool.size) {
            val end = (i + SELECTORS_PER_CHUNK).coerceAtMost(pool.size)
            val body = pool.subList(i, end).joinToString(",")
            val chunk = body + RULE_SUFFIX
            if (chars + chunk.length > MAX_CSS_CHARS && chunks.isNotEmpty()) {
                truncated = true
                break
            }
            if (chars + chunk.length > MAX_CSS_CHARS && chunks.isEmpty()) {
                // 单块也超限：再截短选择器
                var n = end - i
                while (n > 1 && (pool.subList(i, i + n).joinToString(",") + RULE_SUFFIX).length > MAX_CSS_CHARS) n--
                chunks += pool.subList(i, i + n).joinToString(",") + RULE_SUFFIX
                truncated = true
                break
            }
            chunks += chunk
            chars += chunk.length
            i = end
        }
        return Result(chunks, chunks.sumOf { it.count { c -> c == ',' } + if (it.isEmpty()) 0 else 1 }, truncated)
    }

    fun hidingScript(chunks: List<String>): String {
        if (chunks.isEmpty()) return ""
        val arr = chunks.joinToString(",") { c ->
            "'" + c.replace("\\", "\\\\").replace("'", "\\'").replace("\n", " ") + "'"
        }
        return "(function(){try{var c=[$arr];var r=document.documentElement||document.head||document;for(var i=0;i<c.length;i++){var s=document.createElement('style');s.setAttribute('data-ly-adblock','1');s.textContent=c[i];r.appendChild(s);}}catch(e){}})();"
    }
}


data class CosmeticRule(
    val domains: List<String>, // empty = generic
    val selector: String,
    val exception: Boolean,
)

data class ParseStats(
    val parsedNetwork: Int,
    val parsedCosmetic: Int,
    val skipped: Int,
    val comments: Int,
    val elapsedMs: Long,
)

data class FilterList(
    val network: List<NetworkFilter>,
    val cosmetic: List<CosmeticRule>,
    val stats: ParseStats,
)

object EasyListParser {
    private val UNSUPPORTED = setOf(
        "popup", "csp", "rewrite", "redirect", "redirect-rule", "elemhide", "generichide",
        "genericblock", "badfilter", "collapse", "empty", "mp4", "object", "object-subrequest",
        "ping", "websocket", "webrtc", "header", "removeparam", "permissions", "document",
        "sitekey", "donottrack", "all", "specifichide",
    )
    private val TYPE_NAMES = setOf(
        "script", "image", "stylesheet", "xmlhttprequest", "xhr", "subdocument",
        "media", "font", "other",
    )

    fun parse(text: String): FilterList {
        val start = System.nanoTime()
        val network = ArrayList<NetworkFilter>(4096)
        val cosmetic = ArrayList<CosmeticRule>(2048)
        var skipped = 0
        var comments = 0
        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            if (line[0] == '!' || line[0] == '[') { comments++; continue }
            when (val kind = classifyLine(line)) {
                LineKind.SKIP -> skipped++
                LineKind.COSMETIC, LineKind.COSMETIC_EXCEPTION -> {
                    val exc = kind == LineKind.COSMETIC_EXCEPTION
                    val sep = if (exc) "#@#" else "##"
                    val idx = line.indexOf(sep)
                    val domainPart = line.substring(0, idx)
                    val selector = line.substring(idx + sep.length).trim()
                    if (selector.isEmpty() || selector.contains('{') || selector.contains('}')) { skipped++; continue }
                    val domains = domainPart.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() && !it.startsWith("~") }
                    cosmetic += CosmeticRule(domains, selector, exc)
                }
                LineKind.NETWORK, LineKind.EXCEPTION -> {
                    val f = parseNetwork(line, kind == LineKind.EXCEPTION) ?: run { skipped++; continue }
                    network += f
                }
            }
        }
        val ms = (System.nanoTime() - start) / 1_000_000
        return FilterList(
            network = network,
            cosmetic = cosmetic,
            stats = ParseStats(network.size, cosmetic.size, skipped, comments, ms),
        )
    }

    fun merge(lists: List<FilterList>): FilterList {
        if (lists.isEmpty()) return FilterList(emptyList(), emptyList(), ParseStats(0, 0, 0, 0, 0))
        if (lists.size == 1) return lists[0]
        val network = ArrayList<NetworkFilter>()
        val cosmetic = ArrayList<CosmeticRule>()
        var skipped = 0
        var comments = 0
        var elapsed = 0L
        for (l in lists) {
            network += l.network
            cosmetic += l.cosmetic
            skipped += l.stats.skipped
            comments += l.stats.comments
            elapsed += l.stats.elapsedMs
        }
        return FilterList(network, cosmetic, ParseStats(network.size, cosmetic.size, skipped, comments, elapsed))
    }

    private val singleTypeSets: Array<Set<RequestType>> = RequestType.entries.map { setOf(it) }.toTypedArray()

    private fun internTypes(types: Set<RequestType>): Set<RequestType> {
        if (types.size == 1) return singleTypeSets[types.first().ordinal]
        return types.toSet()
    }

    private enum class LineKind { NETWORK, EXCEPTION, COSMETIC, COSMETIC_EXCEPTION, SKIP }

    private fun classifyLine(line: String): LineKind {
        if (line.startsWith("#") && (line.startsWith("##") || line.startsWith("#@#") || line.startsWith("#?#") || line.startsWith("#$#") || line.startsWith("#@?#") || line.startsWith("#@$#"))) {
            return when {
                line.startsWith("#?#") || line.startsWith("#$#") || line.startsWith("#@?#") || line.startsWith("#@$#") -> LineKind.SKIP
                line.startsWith("#@#") -> LineKind.COSMETIC_EXCEPTION
                else -> LineKind.COSMETIC
            }
        }
        val cosmeticIdx = indexOfCosmetic(line)
        if (cosmeticIdx >= 0) {
            val sep = line.substring(cosmeticIdx, (cosmeticIdx + 3).coerceAtMost(line.length))
            return when {
                sep.startsWith("#?#") || sep.startsWith("#$#") || line.startsWith("#@?#", cosmeticIdx) || line.startsWith("#@$#", cosmeticIdx) -> LineKind.SKIP
                line.startsWith("#@#", cosmeticIdx) -> LineKind.COSMETIC_EXCEPTION
                else -> LineKind.COSMETIC
            }
        }
        val body = if (line.startsWith("@@")) line.substring(2) else line
        if (body.startsWith("/") && looksLikeRegex(body)) return LineKind.SKIP
        return if (line.startsWith("@@")) LineKind.EXCEPTION else LineKind.NETWORK
    }

    private fun indexOfCosmetic(line: String): Int {
        var i = 0
        while (i < line.length - 1) {
            if (line[i] == '#') {
                val n = line[i + 1]
                if (n == '#' || n == '?' || n == '$' || (n == '@' && i + 2 < line.length && (line[i + 2] == '#' || line[i + 2] == '?' || line[i + 2] == '$'))) {
                    return i
                }
            }
            i++
        }
        return -1
    }

    private fun looksLikeRegex(body: String): Boolean {
        val end = body.lastIndexOf('/')
        if (end <= 0) return false
        val options = if (end + 1 < body.length && body[end + 1] == '$') body.substring(end + 1) else ""
        val mid = body.substring(1, end)
        if (mid.isEmpty()) return false
        // 网络规则很少以 / 开头又在中间用另一个 / 关闭，除非是正则
        return options.isEmpty() || options.startsWith("$")
    }

    private fun parseNetwork(line: String, exception: Boolean): NetworkFilter? {
        val raw = if (exception) line.substring(2) else line
        val dollar = unescapedDollar(raw)
        val pattern = if (dollar >= 0) raw.substring(0, dollar) else raw
        val optStr = if (dollar >= 0) raw.substring(dollar + 1) else ""
        if (pattern.startsWith("/") && looksLikeRegex(pattern)) return null
        var thirdParty: Boolean? = null
        var important = false
        var matchCase = false
        var domains: DomainOption? = null
        val types = mutableSetOf<RequestType>()
        var typesNegated = false
        var sawType = false
        if (optStr.isNotEmpty()) {
            for (part in optStr.split(',')) {
                val o = part.trim()
                if (o.isEmpty()) continue
                val neg = o.startsWith("~")
                val name = (if (neg) o.substring(1) else o).lowercase()
                when {
                    name == "third-party" || name == "3p" -> thirdParty = if (neg) false else true
                    name == "first-party" || name == "1p" -> thirdParty = if (neg) true else false
                    name == "important" -> { if (neg) return null; important = true }
                    name == "match-case" -> { if (neg) return null; matchCase = true }
                    name.startsWith("domain=") -> domains = DomainOption.parse(o.substringAfter('='))
                    name in TYPE_NAMES -> {
                        val t = RequestType.fromName(name) ?: return null
                        sawType = true
                        if (neg) {
                            // 先遇到否定类型：默认全部，再排除
                            if (!typesNegated && types.isEmpty()) typesNegated = true
                            if (typesNegated) types += t else types -= t
                        } else {
                            if (typesNegated && types.isNotEmpty()) return null // 混用少见，跳过以免语义错
                            typesNegated = false
                            types += t
                        }
                    }
                    name in UNSUPPORTED -> return null
                    name.startsWith("redirect") || name.startsWith("rewrite") || name.startsWith("csp=") ||
                        name.startsWith("removeparam") || name.startsWith("header") -> return null
                    else -> return null
                }
            }
        }
        val token = indexToken(pattern)
        return NetworkFilter(
            kind = if (exception) FilterKind.EXCEPTION else FilterKind.BLOCK,
            important = important,
            compiled = AbpPattern.parse(pattern, matchCase),
            thirdParty = thirdParty,
            domains = domains,
            types = if (sawType) internTypes(types) else null,
            typesNegated = typesNegated && types.isNotEmpty(),
            token = token,
            matchCase = matchCase,
        )
    }

    private fun unescapedDollar(s: String): Int {
        var i = s.lastIndexOf('$')
        if (i <= 0) return i
        // 选项在最后一个 $ 之后；若 $ 后看起来不像选项则当字面量
        val after = s.substring(i + 1)
        if (after.isEmpty()) return -1
        val first = after.substringBefore(',')
        val name = first.removePrefix("~").substringBefore('=').lowercase()
        val known = name in UNSUPPORTED || name in TYPE_NAMES || name == "third-party" || name == "3p" ||
            name == "first-party" || name == "1p" || name == "important" || name == "domain" ||
            name == "match-case" ||
            name.startsWith("redirect") || name.startsWith("rewrite") || name.startsWith("csp")
        return if (known) i else -1
    }

    fun patternToRegex(pattern: String): Regex? {
        val sb = StringBuilder(pattern.length * 2 + 8)
        var i = 0
        if (pattern.startsWith("||")) {
            sb.append("^https?://(?:[^/]+\\.)?")
            i = 2
        } else if (pattern.startsWith("|")) {
            sb.append('^')
            i = 1
        }
        val endAnchored = pattern.endsWith("|") && !pattern.endsWith("*|") && pattern.length > 1
        val end = if (endAnchored) pattern.length - 1 else pattern.length
        while (i < end) {
            when (val c = pattern[i]) {
                '*' -> sb.append(".*")
                '^' -> sb.append("(?:[^a-zA-Z0-9._%-]|$)")
                else -> {
                    if (c in "\\.[]{}()+-?$|^") sb.append('\\')
                    sb.append(c)
                }
            }
            i++
        }
        if (endAnchored) sb.append('$')
        return runCatching { Regex(sb.toString(), RegexOption.IGNORE_CASE) }.getOrNull()
    }

    /** 给倒排索引用的 token：优先主机名，否则最长的字母数字片段（≥4）。 */
    fun indexToken(pattern: String): String {
        val body = pattern.removePrefix("@@").removePrefix("||").removePrefix("|").removeSuffix("|")
        val hostish = body.substringBefore('/').substringBefore('^').substringBefore('*')
        val labels = hostish.split('.').map { it.lowercase() }.filter { it.length >= 3 && it.all { ch -> ch.isLetterOrDigit() || ch == '-' } }
        if (labels.isNotEmpty()) return labels.maxBy { it.length }
        val chunks = alnumTokens(body, min = 4)
        return chunks.maxByOrNull { it.length } ?: ""
    }

    internal fun alnumTokens(s: String, min: Int): List<String> {
        val out = ArrayList<String>()
        val buf = StringBuilder()
        fun flush() {
            if (buf.length >= min) out += buf.toString().lowercase()
            buf.clear()
        }
        for (c in s) {
            if (c.isLetterOrDigit() || c == '_' || c == '-') buf.append(c) else flush()
        }
        flush()
        return out
    }
}

data class MatchResult(val blocked: Boolean, val byException: Boolean, val important: Boolean, val pattern: String? = null)

class FilterMatcher(list: FilterList) {
    private val blocksByToken = HashMap<String, MutableList<NetworkFilter>>()
    private val exceptionsByToken = HashMap<String, MutableList<NetworkFilter>>()
    private val genericBlocks = ArrayList<NetworkFilter>()
    private val genericExceptions = ArrayList<NetworkFilter>()
    private val genericHide = ArrayList<String>()
    private val domainHide = HashMap<String, MutableList<String>>()
    private val genericUnhide = HashSet<String>()
    private val domainUnhide = HashMap<String, MutableSet<String>>()

    val stats: ParseStats = list.stats

    init {
        for (f in list.network) {
            val map = if (f.kind == FilterKind.EXCEPTION) exceptionsByToken else blocksByToken
            val generic = if (f.kind == FilterKind.EXCEPTION) genericExceptions else genericBlocks
            if (f.token.isEmpty()) generic += f
            else map.getOrPut(f.token) { ArrayList() }.add(f)
        }
        for (c in list.cosmetic) {
            if (c.exception) {
                if (c.domains.isEmpty()) genericUnhide += c.selector
                else c.domains.forEach { d -> domainUnhide.getOrPut(d) { HashSet() }.add(c.selector) }
            } else {
                if (c.domains.isEmpty()) genericHide += c.selector
                else c.domains.forEach { d -> domainHide.getOrPut(d) { ArrayList() }.add(c.selector) }
            }
        }
    }

    /** HashMap / ArrayList 索引开销（不含 NetworkFilter / 选择器字符串本身，那些算在 FilterList 里）。 */
    fun indexOverheadBytes(): Long {
        var n = 16L + 8 * 8L
        n += hashMapOverhead(blocksByToken.size)
        n += hashMapOverhead(exceptionsByToken.size)
        n += hashMapOverhead(domainHide.size)
        n += hashMapOverhead(domainUnhide.size)
        n += hashSetOverhead(genericUnhide.size)
        n += FilterMemory.arrayListOverhead(genericBlocks.size)
        n += FilterMemory.arrayListOverhead(genericExceptions.size)
        n += FilterMemory.arrayListOverhead(genericHide.size)
        fun mapLists(map: Map<String, List<*>>) {
            for ((k, v) in map) {
                n += FilterMemory.str(k)
                n += FilterMemory.arrayListOverhead(v.size)
            }
        }
        mapLists(blocksByToken)
        mapLists(exceptionsByToken)
        mapLists(domainHide)
        for ((k, v) in domainUnhide) {
            n += FilterMemory.str(k)
            n += hashSetOverhead(v.size)
        }
        return n
    }

    private fun hashMapOverhead(size: Int): Long {
        val cap = Integer.highestOneBit(size.coerceAtLeast(1) * 2).coerceAtLeast(16)
        return 16L + 32L + cap * 8L * 4 // table of nodes + node objects approx
    }

    private fun hashSetOverhead(size: Int): Long = hashMapOverhead(size)

    fun shouldBlock(url: String, pageUrl: String?, type: RequestType, pageHost: String? = hostOf(pageUrl)): MatchResult {
        if (type == RequestType.DOCUMENT) return MatchResult(false, false, false, null)
        val third = isThirdParty(url, pageHost)
        val tokens = tokensOf(url)
        var block: NetworkFilter? = null
        var important = false
        for (f in candidates(blocksByToken, genericBlocks, tokens)) {
            if (!f.applies(type, third, pageHost)) continue
            if (!f.matchesUrl(url)) continue
            if (f.important) { block = f; important = true; break }
            if (block == null) block = f
        }
        if (block == null) return MatchResult(false, false, false, null)
        if (!important) {
            for (f in candidates(exceptionsByToken, genericExceptions, tokens)) {
                if (!f.applies(type, third, pageHost)) continue
                if (!f.matchesUrl(url)) continue
                return MatchResult(false, true, false, f.pattern)
            }
        }
        return MatchResult(true, false, important, block.pattern)
    }

    fun cosmeticSelectors(pageHost: String?): List<String> {
        val host = pageHost?.lowercase()?.trimEnd('.')
        val selectors = LinkedHashSet<String>()
        selectors.addAll(genericHide)
        if (host != null) {
            var h: String? = host
            while (h != null) {
                domainHide[h]?.let { selectors.addAll(it) }
                val dot = h.indexOf('.')
                h = if (dot < 0) null else h.substring(dot + 1)
            }
        }
        selectors.removeAll(genericUnhide)
        if (host != null) {
            var h: String? = host
            while (h != null) {
                domainUnhide[h]?.let { selectors.removeAll(it) }
                val dot = h.indexOf('.')
                h = if (dot < 0) null else h.substring(dot + 1)
            }
        }
        return selectors.toList()
    }

    fun cosmeticCssResult(pageHost: String?): CosmeticCss.Result = CosmeticCss.build(cosmeticSelectors(pageHost))

    /** 兼容单测：所有块拼在一起（已按页封顶、分块）。 */
    fun cosmeticCss(pageHost: String?): String = cosmeticCssResult(pageHost).css

    fun hidingScript(pageHost: String?): String = CosmeticCss.hidingScript(cosmeticCssResult(pageHost).chunks)

    private fun candidates(
        map: Map<String, List<NetworkFilter>>,
        generic: List<NetworkFilter>,
        tokens: List<String>,
    ): Sequence<NetworkFilter> = sequence {
        val seen = HashSet<NetworkFilter>()
        for (t in tokens) {
            val list = map[t] ?: continue
            for (f in list) if (seen.add(f)) yield(f)
        }
        for (f in generic) yield(f)
    }

    companion object {
        fun hostOf(url: String?): String? {
            if (url.isNullOrBlank()) return null
            return com.seleneling.browser.privacy.HostBlocker.hostOf(url)
        }

        fun isThirdParty(requestUrl: String, pageHost: String?): Boolean {
            val req = hostOf(requestUrl) ?: return false
            val page = pageHost ?: return false
            fun root(h: String): String {
                val p = h.split('.')
                return if (p.size <= 2) h else p.takeLast(2).joinToString(".")
            }
            return root(req) != root(page)
        }

        fun tokensOf(url: String): List<String> = EasyListParser.alnumTokens(url, min = 3).distinct()
    }
}

/**
 * 估算 FilterList + FilterMatcher 的保留对象图大小（字段走查，不是 JVM used-heap）。
 * 字符串按 UTF-16 计：24 字节头 + 2 字节/字符；对象头 16 字节，引用 8 字节。
 */
object FilterMemory {
    fun estimateBytes(list: FilterList, matcher: FilterMatcher): Long =
        listBytes(list) + matcher.indexOverheadBytes()

    fun listBytes(list: FilterList): Long {
        var n = 16L + 24L // FilterList + 3 refs / lists
        n += arrayListOverhead(list.network.size)
        n += arrayListOverhead(list.cosmetic.size)
        for (f in list.network) n += networkBytes(f)
        for (c in list.cosmetic) n += cosmeticBytes(c)
        return n
    }

    internal fun networkBytes(f: NetworkFilter): Long {
        var n = 16L + 10 * 8L
        n += str(f.compiled.raw)
        n += str(f.token)
        n += 16L + 6 * 8L // AbpPattern
        n += arrayListOverhead(f.compiled.chunks.size)
        for (chunk in f.compiled.chunks) {
            n += arrayListOverhead(chunk.size)
            for (part in chunk) {
                n += 16L
                if (part is PatternPart.Lit) n += str(part.text)
            }
        }
        f.domains?.let { d ->
            n += 16L + 16L
            n += arrayListOverhead(d.include.size) + arrayListOverhead(d.exclude.size)
            d.include.forEach { n += str(it) }
            d.exclude.forEach { n += str(it) }
        }
        f.types?.let { n += 16L + it.size * 8L }
        return n
    }

    private fun cosmeticBytes(c: CosmeticRule): Long {
        var n = 16L + 24L
        n += str(c.selector)
        n += arrayListOverhead(c.domains.size)
        c.domains.forEach { n += str(it) }
        return n
    }

    fun str(s: String): Long = 24L + s.length * 2L

    fun arrayListOverhead(size: Int): Long {
        val cap = if (size <= 10) 16 else size * 2 / 1 // approx; ArrayList grows, use size
        return 16L + 24L + (size.coerceAtLeast(0) * 8L)
    }
}
