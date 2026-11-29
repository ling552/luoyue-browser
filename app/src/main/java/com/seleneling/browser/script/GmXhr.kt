package com.seleneling.browser.script

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * 0.3.3：GM_xmlhttpRequest 的网络部分（纯 JVM，可单测）。
 * - 跳转一律手动逐跳处理（instanceFollowRedirects = false），最多 [MAX_REDIRECTS] 跳；
 * - 每一跳的目标主机都重新走 [authorize]（脚本 @connect / 按域名授权），未授权立即返回 error，不发请求；
 * - 跳到别的主机时去掉脚本自己设的 Cookie / Authorization 头（不把凭据带给别的域名）；
 * - 301/302/303 改为 GET 并丢弃请求体（与浏览器一致），307/308 保持方法和请求体；
 * - 只允许 http/https。
 */
object GmXhr {
    const val MAX_REDIRECTS = 5
    const val MAX_RESPONSE = 5 * 1024 * 1024
    private val CREDENTIAL_HEADERS = setOf("cookie", "authorization", "proxy-authorization")

    fun deniedMessage(host: String) = "落月：未授权访问 $host（脚本管理里可按域名授权）"

    fun perform(req: JSONObject, authorize: (host: String) -> Boolean): JSONObject = runCatching {
        var current = req.getString("url")
        var method = req.optString("method", "GET").uppercase().ifBlank { "GET" }
        var data: String? = if (req.isNull("data")) null else req.optString("data")
        val originHost = hostOf(current) ?: return JSONObject().put("error", "落月：网址无效")
        val headers = LinkedHashMap<String, String>()
        req.optJSONObject("headers")?.let { h -> h.keys().forEach { k -> headers[k] = h.optString(k) } }
        var hops = 0
        while (true) {
            if (!current.startsWith("http://", true) && !current.startsWith("https://", true)) {
                return JSONObject().put("error", "落月：不支持的地址（只允许 http/https）")
            }
            val host = hostOf(current) ?: return JSONObject().put("error", "落月：网址无效")
            if (!authorize(host)) return JSONObject().put("error", deniedMessage(host))
            val crossHost = !host.equals(originHost, ignoreCase = true)
            val conn = URL(current).openConnection() as HttpURLConnection
            try {
                conn.instanceFollowRedirects = false
                conn.requestMethod = method
                conn.connectTimeout = 15_000
                conn.readTimeout = 20_000
                headers.forEach { (k, v) -> if (!(crossHost && k.lowercase() in CREDENTIAL_HEADERS)) conn.setRequestProperty(k, v) }
                val body = data
                if (body != null && method != "GET" && method != "HEAD") {
                    conn.doOutput = true
                    conn.outputStream.use { it.write(body.toByteArray()) }
                }
                val code = conn.responseCode
                val location = conn.getHeaderField("Location")
                if (code in 300..399 && location != null) {
                    if (++hops > MAX_REDIRECTS) return JSONObject().put("error", "落月：跳转次数过多（超过 $MAX_REDIRECTS 次）")
                    current = URL(URL(current), location).toString()
                    if (code == 301 || code == 302 || code == 303) {
                        if (method != "GET" && method != "HEAD") method = "GET"
                        data = null
                    }
                    continue
                }
                val stream = if (code >= 400) conn.errorStream else conn.inputStream
                val text = stream?.use { input ->
                    val bytes = input.readBytes()
                    if (bytes.size > MAX_RESPONSE) String(bytes, 0, MAX_RESPONSE, Charsets.UTF_8) else String(bytes, Charsets.UTF_8)
                }.orEmpty()
                val respHeaders = conn.headerFields.filterKeys { it != null }
                    .entries.joinToString("\r\n") { (k, v) -> "$k: ${v.joinToString(", ")}" }
                return JSONObject().put("status", code).put("statusText", conn.responseMessage ?: "")
                    .put("text", text).put("headers", respHeaders).put("url", current)
            } finally {
                conn.disconnect()
            }
        }
        @Suppress("UNREACHABLE_CODE") JSONObject()
    }.getOrElse { JSONObject().put("error", it.message ?: "请求失败") }

    private fun hostOf(url: String): String? = runCatching { URL(url).host }.getOrNull()?.takeIf { it.isNotBlank() }
}
