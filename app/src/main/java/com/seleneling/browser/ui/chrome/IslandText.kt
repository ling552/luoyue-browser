package com.seleneling.browser.ui.chrome

/**
 * 灵动工具栏收起态的文字拆分与宽度计算（0.2.9，零的定稿规则）。纯 Kotlin，单元测试见 DynamicToolbarTest。
 *
 *  - 左段 = 锁图标 + 根域名（去掉 `www.`，IDN 显示成中文等原文），右段 = 路径（不含 ?查询 和 #片段）；路径为空时右段为 `/`。
 *  - 右半宽 = min(右半文字实际宽, 1.5 × 左半文字宽（不含锁图标）)；左右两半按同一宽度 max(左宽, 右宽) 绘制，整体对称，文字在半内居中。
 *  - 放不下就**中间截断**：保留开头和结尾的字符，中间换成 [ELLIPSIS]（零定为两个 ASCII 点 `..`，不是 `…`）。左半超过最大宽时同样截断。
 *  - 一整条胶囊：有居中挖孔时摄像头在正中空白里；无挖孔时正中一条细竖分隔线（设计稿 22 / 22b / 26）。
 */
object IslandText {
    const val RIGHT_RATIO = 1.5f
    /** 中间省略符：零定为两个英文句点。可传别的点串，但至少两个点。 */
    const val ELLIPSIS = ".."

    private fun requireEllipsis(e: String) = require(e.length >= 2 && e.all { it == '.' }) { "ellipsis must be ≥2 ASCII dots: '$e'" }

    data class Parts(val host: String, val rest: String)

    data class Fit(
        val left: String,
        val right: String,
        val leftWidth: Float,
        val rightWidth: Float,
        /** 左段文字前的图标宽（锁 + 间距），算进左段内容宽。 */
        val leadWidth: Float = 0f,
    ) {
        /** 左段内容宽（锁 + 域名）。 */
        val leftContent: Float get() = leadWidth + leftWidth
        /** 两段共同的内容宽度（对称）。 */
        val segmentWidth: Float get() = maxOf(leftContent, rightWidth)
    }

    /** 把网址拆成「根域名」和「其余」。空串 → 两段都空；非 http(s) 的地址整个放左段。 */
    fun parts(url: String): Parts {
        val u = url.trim()
        if (u.isEmpty()) return Parts("", "")
        val schemeEnd = u.indexOf("://")
        if (schemeEnd < 0) return Parts(u, "")
        val afterScheme = u.substring(schemeEnd + 3)
        val authEnd = afterScheme.indexOfFirst { it == '/' || it == '?' || it == '#' }.let { if (it < 0) afterScheme.length else it }
        val authority = afterScheme.substring(0, authEnd).substringAfterLast('@')
        val hostRaw = if (authority.startsWith("[")) authority.substringBefore(']') + "]" else authority.substringBefore(':')
        var host = runCatching { java.net.IDN.toUnicode(hostRaw, java.net.IDN.ALLOW_UNASSIGNED) }.getOrDefault(hostRaw).lowercase()
        if (host.startsWith("www.") && host.length > 4) host = host.substring(4)
        val rest = percentDecode(afterScheme.substring(authEnd).substringBefore('#').substringBefore('?'))
        return Parts(host, if (rest.isEmpty() || rest == "/") "/" else rest)
    }

    /**
     * 中间截断：[text] 宽度超过 [maxWidth] 时，保留尽量多的开头和结尾字符（开头多一个），中间换成 [ellipsis]（默认 `..`）。
     * 至少保留首尾各一个字符（即使仍然超宽）。按 Unicode 码点切，不会切坏代理对。
     */
    fun middleTruncate(text: String, maxWidth: Float, measure: (String) -> Float, ellipsis: String = ELLIPSIS): String {
        requireEllipsis(ellipsis)
        if (measure(text) <= maxWidth) return text
        val cps = text.codePoints().toArray()
        if (cps.size <= 2) return text
        fun build(n: Int): String {
            val head = (n + 1) / 2
            val tail = n / 2
            return String(cps, 0, head) + ellipsis + String(cps, cps.size - tail, tail)
        }
        var lo = 2
        var hi = cps.size - 1
        var best = 2
        while (lo <= hi) {
            val mid = (lo + hi) / 2
            if (measure(build(mid)) <= maxWidth) { best = mid; lo = mid + 1 } else hi = mid - 1
        }
        return avoidDotsAroundEllipsis(cps, (best + 1) / 2, best / 2, maxWidth, measure, ellipsis)
    }

    private fun isDot(cp: Int) = cp == '.'.code

    /**
     * 省略号两边紧挨的字符不能是点（`/op...md` → `/op..e.md`）：
     * 尾部保留段以点开头就往前多留到非点字符；头部保留段以点结尾就往后多留到非点字符（放不下则少留到非点处）。
     * 因此超宽时从另一端少留字符来平衡，保证不溢出。
     */
    internal fun avoidDotsAroundEllipsis(
        cps: IntArray, head0: Int, tail0: Int, maxWidth: Float, measure: (String) -> Float, ellipsis: String,
    ): String {
        val n = cps.size
        fun str(h: Int, t: Int) = String(cps, 0, h) + ellipsis + String(cps, n - t, t)
        fun fits(h: Int, t: Int) = measure(str(h, t)) <= maxWidth
        fun headOk(h: Int) = h == 0 || !isDot(cps[h - 1])
        fun tailOk(t: Int) = t == 0 || !isDot(cps[n - t])
        var h = head0
        var t = tail0
        if (headOk(h) && tailOk(t)) return str(h, t)
        // 尾部：往前多留到非点字符
        var tailGrew = false
        while (!tailOk(t) && h + t < n - 1) { t++; tailGrew = true }
        while (!tailOk(t) && t > 0) t-- // 已无可留的非点字符：少留
        // 头部：先试往后多留到非点，放不下（或碰到尾部）就少留到非点处
        var headGrew = false
        if (!headOk(h)) {
            var e = h
            while (!headOk(e) && e + t < n - 1) e++
            if (headOk(e) && fits(e, t)) { h = e; headGrew = true } else while (!headOk(h) && h > 0) h--
        }
        // 超宽：从另一端少留，每次少留后再跳过点
        while (!fits(h, t) && h + t > 2) {
            val cutHead = when {
                tailGrew && !headGrew -> h > 0
                headGrew && !tailGrew -> t == 0
                else -> h >= t && h > 0
            }
            if (cutHead) { h--; while (!headOk(h)) h-- } else { t--; while (!tailOk(t)) t-- }
        }
        return str(h, t)
    }

    /**
     * 根地址放不下时的策略（待零拍板，先做成参数）：
     *  - [MIDDLE_DOT]：整串中间省略，docs.verylongsubdomain.example.com → docs.ve..le.com
     *  - [REGISTRABLE_DOMAIN]：先只留可注册域名 example.com，仍放不下再中间省略
     */
    enum class HostStrategy { MIDDLE_DOT, REGISTRABLE_DOMAIN }

    /** 当前默认策略。 */
    val HOST_STRATEGY = HostStrategy.MIDDLE_DOT

    /** 常见二级后缀（example.com.cn / example.co.uk 之类保留三段）。不追求完整公共后缀表。 */
    private val SECOND_LEVEL = setOf("com", "net", "org", "gov", "edu", "ac", "co", "or", "ne", "go", "mil")

    /** 可注册域名：最后两段；若倒数第二段是常见二级后缀且顶级是两字母国家码，则最后三段。IP 原样。 */
    fun registrableDomain(host: String): String {
        if (host.isEmpty() || host.all { it.isDigit() || it == '.' } || host.contains(':')) return host
        val labels = host.split('.').filter { it.isNotEmpty() }
        if (labels.size <= 2) return host
        val tld = labels.last()
        val n = if (tld.length == 2 && labels[labels.size - 2] in SECOND_LEVEL) 3 else 2
        return labels.takeLast(n).joinToString(".")
    }

    /**
     * 按定稿规则算两段文字。宽度全部由调用方给（有挖孔 / 无挖孔机型可用宽度不同）。
     * @param maxSegment 一段内容最多能占的宽度（左段含 [leadWidth]），由屏宽、摄像头和内边距决定
     * @param measure 量文字像素宽（与绘制同字号）
     * @param leadWidth 左段文字前锁图标 + 间距的宽度，只算进左段占宽；
     *   右段上限 = 1.5 × 左段「文字」宽（不含锁，设计稿 22 / 26 定稿）
     * @param hostStrategy 根地址超长时的处理方式
     */
    fun fit(
        parts: Parts,
        maxSegment: Float,
        measure: (String) -> Float,
        leadWidth: Float = 0f,
        hostStrategy: HostStrategy = HOST_STRATEGY,
        ellipsis: String = ELLIPSIS,
    ): Fit {
        val maxLeft = maxSegment - leadWidth
        val host = if (hostStrategy == HostStrategy.REGISTRABLE_DOMAIN && measure(parts.host) > maxLeft) {
            registrableDomain(parts.host)
        } else parts.host
        val left = middleTruncate(host, maxLeft, measure, ellipsis)
        val lw = measure(left)
        if (parts.rest.isEmpty()) return Fit(left, "", lw, 0f, leadWidth)
        val allowed = minOf(measure(parts.rest), RIGHT_RATIO * lw, maxSegment)
        val right = middleTruncate(parts.rest, allowed, measure, ellipsis)
        return Fit(left, right, lw, measure(right), leadWidth)
    }

    /** 只解码合法的 UTF-8 百分号序列，其余原样保留（路径里的中文显示成中文）。 */
    internal fun percentDecode(s: String): String {
        if ('%' !in s) return s
        val out = StringBuilder()
        var i = 0
        while (i < s.length) {
            if (s[i] == '%') {
                val bytes = java.io.ByteArrayOutputStream()
                var j = i
                while (j + 2 < s.length && s[j] == '%') {
                    val b = s.substring(j + 1, j + 3).toIntOrNull(16) ?: break
                    bytes.write(b); j += 3
                }
                if (bytes.size() > 0) {
                    val decoded = runCatching {
                        java.nio.charset.StandardCharsets.UTF_8.newDecoder()
                            .decode(java.nio.ByteBuffer.wrap(bytes.toByteArray())).toString()
                    }.getOrNull()
                    if (decoded != null && decoded.none { it.isISOControl() }) {
                        out.append(decoded); i = j; continue
                    }
                }
            }
            out.append(s[i]); i++
        }
        return out.toString()
    }
}
