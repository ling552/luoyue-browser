package com.seleneling.browser.contextmenu

import java.net.URI

/**
 * 0.3.4：长按命中结果（纯 JVM，方便单测）。
 * 由 WebView.HitTestResult + 触点 JS（沿祖先寻找 a/img/video/audio）合并而来。
 */
enum class HitKind {
    LINK, IMAGE, IMAGE_LINK, VIDEO, AUDIO, PHONE, EMAIL, GEO, SMS, NONE,
}

data class JsHit(
    val link: String? = null,
    val linkText: String? = null,
    val image: String? = null,
    val imageAlt: String? = null,
    val imageWidth: Int? = null,
    val imageHeight: Int? = null,
    val imageFileName: String? = null,
    val video: String? = null,
    val audio: String? = null,
    val poster: String? = null,
    val mediaTitle: String? = null,
    val durationSec: Double? = null,
    val mediaWidth: Int? = null,
    val mediaHeight: Int? = null,
)

data class PageHit(
    val kind: HitKind,
    val pageUrl: String? = null,
    val linkUrl: String? = null,
    val linkText: String? = null,
    val imageUrl: String? = null,
    val imageAlt: String? = null,
    val imageWidth: Int? = null,
    val imageHeight: Int? = null,
    val mediaUrl: String? = null,
    val posterUrl: String? = null,
    val mediaTitle: String? = null,
    val durationSec: Double? = null,
    val mediaWidth: Int? = null,
    val mediaHeight: Int? = null,
    /** tel / mailto / geo / sms 的规范化地址（含 scheme）。 */
    val specialUrl: String? = null,
) {
    val displayTitle: String
        get() = when (kind) {
            HitKind.PHONE -> PageHits.prettySpecial(specialUrl, "电话")
            HitKind.EMAIL -> PageHits.prettySpecial(specialUrl, "邮件")
            HitKind.GEO -> PageHits.prettySpecial(specialUrl, "位置")
            HitKind.SMS -> PageHits.prettySpecial(specialUrl, "短信")
            else -> linkText?.takeIf { it.isNotBlank() }
                ?: imageAlt?.takeIf { it.isNotBlank() }
                ?: mediaTitle?.takeIf { it.isNotBlank() }
                ?: PageHits.fileNameOf(imageUrl ?: mediaUrl ?: linkUrl)
                ?: PageHits.hostOf(linkUrl ?: imageUrl ?: mediaUrl ?: specialUrl)
                ?: ""
        }

    val displayUrl: String
        get() = when (kind) {
            HitKind.PHONE, HitKind.EMAIL, HitKind.GEO, HitKind.SMS -> specialUrl.orEmpty()
            HitKind.IMAGE, HitKind.IMAGE_LINK -> imageUrl ?: linkUrl.orEmpty()
            HitKind.VIDEO, HitKind.AUDIO -> mediaUrl ?: linkUrl.orEmpty()
            else -> linkUrl.orEmpty()
        }
}

enum class MediaSaveability { SAVABLE, STREAM, NO_URL }

object PageHits {
    /** WebView.HitTestResult 类型常量（不依赖 Android SDK，方便纯 JVM 测试）。 */
    const val UNKNOWN_TYPE = 0
    const val PHONE_TYPE = 2
    const val GEO_TYPE = 3
    const val EMAIL_TYPE = 4
    const val IMAGE_TYPE = 5
    const val SRC_ANCHOR_TYPE = 7
    const val SRC_IMAGE_ANCHOR_TYPE = 8
    const val EDIT_TEXT_TYPE = 9

    fun resolve(url: String?, base: String?): String? {
        val raw = url?.trim().orEmpty()
        if (raw.isEmpty() || raw.startsWith("javascript:", true)) return null
        if (raw.startsWith("data:", true) || raw.startsWith("blob:", true) ||
            raw.startsWith("tel:", true) || raw.startsWith("mailto:", true) ||
            raw.startsWith("geo:", true) || raw.startsWith("sms:", true) || raw.startsWith("smsto:", true)
        ) return raw
        return try {
            val resolved = if (base.isNullOrBlank()) URI(raw) else URI(base).resolve(raw)
            resolved.toString()
        } catch (_: Exception) {
            raw.takeIf { it.contains("://") }
        }
    }

    fun prettySpecial(url: String?, fallback: String): String {
        if (url.isNullOrBlank()) return fallback
        val rest = url.substringAfter(':', "").substringBefore('?').trim()
        return rest.ifBlank { fallback }
    }

    fun schemeOf(url: String?): String? = url?.substringBefore(':', missingDelimiterValue = "")?.lowercase()?.takeIf { it.isNotEmpty() && !it.contains('/') }

    fun hostOf(url: String?): String? = try {
        URI(url ?: return null).host?.lowercase()?.trimStart('.')
    } catch (_: Exception) { null }

    fun fileNameOf(url: String?): String? {
        if (url.isNullOrBlank()) return null
        if (url.startsWith("data:", true)) return DataUris.fileName(url)
        val path = try { URI(url).path } catch (_: Exception) { url }
        val name = path?.substringAfterLast('/')?.substringBefore('?')?.trim().orEmpty()
        return name.takeIf { it.isNotEmpty() }
    }

    fun isDataOrBlob(url: String?): Boolean {
        val u = url.orEmpty()
        return u.startsWith("data:", true) || u.startsWith("blob:", true)
    }

    fun isHttp(url: String?): Boolean {
        val u = url.orEmpty()
        return u.startsWith("http://", true) || u.startsWith("https://", true)
    }

    fun isStream(url: String?): Boolean {
        val u = url.orEmpty().lowercase()
        if (u.startsWith("blob:", true) || u.startsWith("mediasource:", true)) return true
        val path = u.substringBefore('?').substringBefore('#')
        return path.endsWith(".m3u8") || path.endsWith(".mpd") || path.endsWith(".ism") ||
            path.endsWith(".m3u") || u.contains("m3u8") && !path.substringAfterLast('/').contains('.')
    }

    fun saveability(url: String?): MediaSaveability = when {
        url.isNullOrBlank() -> MediaSaveability.NO_URL
        isStream(url) || url.startsWith("blob:", true) -> MediaSaveability.STREAM
        isHttp(url) || url.startsWith("data:", true) -> MediaSaveability.SAVABLE
        else -> MediaSaveability.STREAM
    }

    /** 复制地址：http(s) 且不是流媒体；data:/blob: 不显示。 */
    fun canCopyAddress(url: String?): Boolean = isHttp(url) && !isStream(url)

    fun isEditableOrPlainText(hitType: Int, js: JsHit?): Boolean {
        if (hitType == EDIT_TEXT_TYPE) return true
        if (hitType != UNKNOWN_TYPE) return false
        return js == null || (js.link.isNullOrBlank() && js.image.isNullOrBlank() && js.video.isNullOrBlank() && js.audio.isNullOrBlank())
    }

    fun isTypedHit(hitType: Int): Boolean = hitType != UNKNOWN_TYPE && hitType != EDIT_TEXT_TYPE

    /** 解析后比较；忽略末尾 /，避免 JS 绝对地址和 hit.extra 相对地址对不上。 */
    fun sameResolved(a: String?, b: String?, pageUrl: String?): Boolean {
        val ra = resolve(a, pageUrl) ?: return false
        val rb = resolve(b, pageUrl) ?: return false
        return ra.trimEnd('/') == rb.trimEnd('/')
    }

    /**
     * 合并系统 HitTestResult 与当前触点的 JS 嗅探。
     * 已分类型（链接 / 图 / 图+链接 / 电话等）时 [extra] 是网址的权威来源；
     * JS 只补充链接文字，以及（SRC_IMAGE_ANCHOR）包裹链接的 href；
     * 若 JS 的 href 与 extra 都存在但不一致，忽略 JS 的 href。
     * 视频 / 音频 HitTest 报不出，仅在 UNKNOWN 时采用 JS 的 media src。
     */
    fun merge(hitType: Int, extra: String?, js: JsHit?, pageUrl: String?): PageHit? {
        if (isEditableOrPlainText(hitType, js) && !isSpecialType(hitType) && specialFrom(extra, js, pageUrl) == null) return null
        val typed = isTypedHit(hitType)
        // SRC_IMAGE_ANCHOR 的 extra 是图片地址（见 WebView.HitTestResult.getExtra），href 只能来自 JS。
        val extraLink = extra.takeIf { hitType == SRC_ANCHOR_TYPE }
        val extraImage = extra.takeIf { hitType == IMAGE_TYPE || hitType == SRC_IMAGE_ANCHOR_TYPE }
        val jsLinkMatchesExtra = extraLink != null && sameResolved(js?.link, extraLink, pageUrl)
        val link = when {
            hitType == SRC_ANCHOR_TYPE -> resolve(extraLink, pageUrl)
            hitType == SRC_IMAGE_ANCHOR_TYPE -> resolve(js?.link, pageUrl)
            typed -> null
            else -> resolve(js?.link, pageUrl)
        }
        val image = when {
            extraImage != null -> resolve(extraImage, pageUrl)
            typed -> null
            else -> resolve(js?.image, pageUrl)
        }
        val video = if (typed) null else resolve(js?.video, pageUrl)
        val audio = if (typed) null else resolve(js?.audio, pageUrl)
        val special = specialFrom(extra, if (typed && !jsLinkMatchesExtra && hitType != SRC_IMAGE_ANCHOR_TYPE) null else js, pageUrl)
            ?: link?.let { asSpecial(it) }
        val linkText = js?.linkText?.trim()?.takeIf { it.isNotEmpty() }?.takeIf {
            when {
                hitType == SRC_ANCHOR_TYPE -> js.link.isNullOrBlank() || jsLinkMatchesExtra
                hitType == SRC_IMAGE_ANCHOR_TYPE -> true
                typed -> false
                else -> true
            }
        }

        val kind = when {
            video != null -> HitKind.VIDEO
            audio != null -> HitKind.AUDIO
            image != null && link != null && !isSpecial(link) -> HitKind.IMAGE_LINK
            image != null -> HitKind.IMAGE
            special != null -> special.kind
            link != null -> {
                val s = asSpecial(link)
                s?.kind ?: HitKind.LINK
            }
            else -> return null
        }
        val spec = special ?: (link?.let { asSpecial(it) })
        return PageHit(
            kind = kind,
            pageUrl = pageUrl,
            linkUrl = if (kind == HitKind.PHONE || kind == HitKind.EMAIL || kind == HitKind.GEO || kind == HitKind.SMS) null else link,
            linkText = linkText,
            imageUrl = image,
            imageAlt = js?.imageAlt?.trim()?.takeIf { it.isNotEmpty() },
            imageWidth = js?.imageWidth,
            imageHeight = js?.imageHeight,
            mediaUrl = video ?: audio,
            posterUrl = resolve(js?.poster, pageUrl),
            mediaTitle = js?.mediaTitle?.trim()?.takeIf { it.isNotEmpty() },
            durationSec = js?.durationSec,
            mediaWidth = js?.mediaWidth,
            mediaHeight = js?.mediaHeight,
            specialUrl = spec?.url,
        )
    }

    private fun isSpecialType(t: Int) = t == PHONE_TYPE || t == EMAIL_TYPE || t == GEO_TYPE

    private fun isSpecial(url: String): Boolean = asSpecial(url) != null

    data class Special(val kind: HitKind, val url: String)

    fun asSpecial(url: String): Special? {
        val s = url.trim()
        val scheme = schemeOf(s) ?: return null
        return when (scheme) {
            "tel" -> Special(HitKind.PHONE, if (s.startsWith("tel:", true)) s else "tel:$s")
            "mailto" -> Special(HitKind.EMAIL, if (s.startsWith("mailto:", true)) s else "mailto:$s")
            "geo" -> Special(HitKind.GEO, if (s.startsWith("geo:", true)) s else "geo:$s")
            "sms", "smsto" -> Special(HitKind.SMS, s)
            else -> null
        }
    }

    private fun specialFrom(extra: String?, js: JsHit?, pageUrl: String?): Special? {
        val candidates = listOfNotNull(extra, js?.link)
        for (c in candidates) {
            asSpecial(c)?.let { return it }
            // HitTest extra 对电话常常是裸号码
            val trimmed = c.trim()
            if (trimmed.matches(Regex("""^\+?[\d][\d\-\s()]{2,}$"""))) {
                return Special(HitKind.PHONE, "tel:" + trimmed.replace(" ", ""))
            }
        }
        return null
    }

    fun parseJs(raw: String?): JsHit? {
        val s = raw?.trim()?.trim('"')?.replace("\\\"", "\"") ?: return null
        if (s.isEmpty() || s == "null" || s == "undefined") return null
        return try {
            fun str(key: String): String? {
                val q = "\"$key\""
                val i = s.indexOf(q)
                if (i < 0) return null
                val colon = s.indexOf(':', i + q.length)
                if (colon < 0) return null
                val rest = s.substring(colon + 1).trimStart()
                if (rest.startsWith("null")) return null
                if (!rest.startsWith('"')) return null
                val buf = StringBuilder()
                var j = 1
                while (j < rest.length) {
                    val ch = rest[j]
                    if (ch == '\\' && j + 1 < rest.length) { buf.append(rest[j + 1]); j += 2; continue }
                    if (ch == '"') break
                    buf.append(ch); j++
                }
                return buf.toString().takeIf { it.isNotEmpty() }
            }
            fun num(key: String): Int? = Regex("\"$key\"\\s*:\\s*(-?\\d+)").find(s)?.groupValues?.get(1)?.toIntOrNull()
            fun dbl(key: String): Double? = Regex("\"$key\"\\s*:\\s*(-?\\d+(?:\\.\\d+)?)").find(s)?.groupValues?.get(1)?.toDoubleOrNull()
            JsHit(
                link = str("link"),
                linkText = str("linkText"),
                image = str("image"),
                imageAlt = str("imageAlt"),
                imageWidth = num("imageWidth"),
                imageHeight = num("imageHeight"),
                imageFileName = str("imageFileName"),
                video = str("video"),
                audio = str("audio"),
                poster = str("poster"),
                mediaTitle = str("mediaTitle"),
                durationSec = dbl("durationSec"),
                mediaWidth = num("mediaWidth"),
                mediaHeight = num("mediaHeight"),
            )
        } catch (_: Exception) { null }
    }
}

object DataUris {
    data class Decoded(val bytes: ByteArray, val mime: String, val fileName: String)

    fun fileName(url: String, fallback: String = "image"): String {
        val mime = mimeOf(url) ?: "application/octet-stream"
        return fallback + extensionOf(mime)
    }

    fun mimeOf(url: String): String? {
        if (!url.startsWith("data:", true)) return null
        val header = url.substring(5).substringBefore(',')
        return header.substringBefore(';').trim().takeIf { it.contains('/') }
    }

    const val DEFAULT_MAX_BYTES = 16L * 1024 * 1024

    /** 解码前按 Base64 膨胀比预估长度，过大直接拒绝，避免巨型 data: 把内存打爆。 */
    fun exceedsMaxBytes(payload: String, isBase64: Boolean, maxBytes: Long): Boolean {
        if (maxBytes < 0L) return false
        return if (isBase64) payload.length > (maxBytes * 4L / 3L) + 4L
        else payload.length > maxBytes
    }

    fun decode(url: String, maxBytes: Long = DEFAULT_MAX_BYTES): Decoded? {
        if (!url.startsWith("data:", true)) return null
        val comma = url.indexOf(',')
        if (comma < 0) return null
        val header = url.substring(5, comma)
        val payload = url.substring(comma + 1)
        val mime = header.substringBefore(';').trim().ifBlank { "application/octet-stream" }
        val isBase64 = header.lowercase().contains("base64")
        if (exceedsMaxBytes(payload, isBase64, maxBytes)) return null
        val bytes = try {
            if (isBase64) android.util.Base64.decode(payload, android.util.Base64.DEFAULT)
            else payload.toByteArray(Charsets.UTF_8) // may be percent-encoded; unit tests use base64
        } catch (_: Exception) {
            // 纯 JVM 单测没有 android.util.Base64 时走 java.util
            try {
                if (isBase64) java.util.Base64.getDecoder().decode(payload.filter { !it.isWhitespace() })
                else payload.toByteArray(Charsets.UTF_8)
            } catch (_: Exception) { return null }
        }
        if (bytes.size.toLong() > maxBytes) return null
        return Decoded(bytes, mime, "image" + extensionOf(mime))
    }

    fun extensionOf(mime: String): String = when (mime.lowercase()) {
        "image/jpeg", "image/jpg" -> ".jpg"
        "image/png" -> ".png"
        "image/gif" -> ".gif"
        "image/webp" -> ".webp"
        "image/svg+xml" -> ".svg"
        "video/mp4" -> ".mp4"
        "video/webm" -> ".webm"
        "audio/mpeg" -> ".mp3"
        else -> ""
    }
}

object ImageSearch {
    fun urlFor(engineName: String, imageUrl: String, customTemplate: String = ""): String? {
        val template = templateOf(engineName, customTemplate) ?: return null
        if (!PageHits.isHttp(imageUrl)) return null
        return template.replace("%s", java.net.URLEncoder.encode(imageUrl, "UTF-8"))
    }

    fun available(engineName: String, customTemplate: String = ""): Boolean = templateOf(engineName, customTemplate) != null

    fun templateOf(engineName: String, customTemplate: String = ""): String? {
        val n = engineName.uppercase()
        val custom = customTemplate.lowercase()
        return when {
            n == "GOOGLE" -> "https://www.google.com/searchbyimage?image_url=%s"
            n == "BING" -> "https://www.bing.com/images/search?view=detailv2&iss=sbi&form=SBIVSP&q=imgurl:%s"
            n == "BAIDU" || custom.contains("baidu.com") -> "https://image.baidu.com/n/pc_search?queryImageUrl=%s"
            n == "CUSTOM" && custom.contains("google.") -> "https://www.google.com/searchbyimage?image_url=%s"
            n == "CUSTOM" && custom.contains("bing.") -> "https://www.bing.com/images/search?view=detailv2&iss=sbi&form=SBIVSP&q=imgurl:%s"
            n == "CUSTOM" && custom.contains("baidu.") -> "https://image.baidu.com/n/pc_search?queryImageUrl=%s"
            else -> null // DuckDuckGo 等不支持以图搜图
        }
    }
}
