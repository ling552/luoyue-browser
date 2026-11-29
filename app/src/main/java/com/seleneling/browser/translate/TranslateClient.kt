package com.seleneling.browser.translate

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.util.LinkedHashMap

/** 极简 HTTP 传输接口，方便单测注入。 */
interface TranslateHttpTransport {
    fun request(
        url: String,
        method: String = "GET",
        headers: Map<String, String> = emptyMap(),
        body: String? = null,
        timeoutMs: Int = 15_000,
    ): TranslateHttpResponse
}

data class TranslateHttpResponse(val code: Int, val body: String)

object UrlConnectionTranslateTransport : TranslateHttpTransport {
    override fun request(
        url: String,
        method: String,
        headers: Map<String, String>,
        body: String?,
        timeoutMs: Int,
    ): TranslateHttpResponse {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            instanceFollowRedirects = false
            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0.0.0 Mobile Safari/537.36")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
            if (body != null) {
                doOutput = true
                outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
        }
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.let { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).use { r -> r.readText() } }.orEmpty()
            TranslateHttpResponse(code, text)
        } finally {
            conn.disconnect()
        }
    }
}

sealed interface TranslateResult {
    data class Success(val translations: List<String>) : TranslateResult
    data class Failure(val message: String) : TranslateResult
}

data class ConnectionTestResult(val ok: Boolean, val message: String, val latencyMs: Long = 0L)

/**
 * 0.3.12：原生网页翻译客户端。
 *
 * - 所有网络请求均在 Kotlin 原生层完成，API Key 绝不进入网页 JS 环境、绝不打日志；
 * - 免费服务：Google 免费翻译（主/备双端点自动回退）、MyMemory 免费翻译；
 * - AI 服务：OpenAI 兼容、Anthropic Claude、Google Gemini；
 * - 内置线程安全 LRU 缓存，避免重复翻译和重复消耗额度。
 */
class TranslateClient(
    private val transport: TranslateHttpTransport = UrlConnectionTranslateTransport,
    private val maxCacheEntries: Int = 1000,
) {
    private val cacheLock = Any()
    private val cache = object : LinkedHashMap<String, String>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > maxCacheEntries
    }

    fun clearCache() = synchronized(cacheLock) { cache.clear() }

    fun translateBatch(
        texts: List<String>,
        config: TranslateConfig,
        apiKey: String?,
        sourceLangHint: String = "en",
    ): TranslateResult {
        if (texts.isEmpty()) return TranslateResult.Success(emptyList())
        val engineId = config.activeEngineId
        val target = config.targetLang
        val results = arrayOfNulls<String>(texts.size)
        val missingIdx = mutableListOf<Int>()
        val missingTexts = mutableListOf<String>()

        synchronized(cacheLock) {
            texts.forEachIndexed { idx, raw ->
                val clean = raw.trim()
                if (clean.isEmpty()) {
                    results[idx] = ""
                } else {
                    val cached = cache[cacheKey(engineId, target, clean)]
                    if (cached != null) results[idx] = cached
                    else {
                        missingIdx += idx
                        missingTexts += clean
                    }
                }
            }
        }
        if (missingTexts.isEmpty()) {
            return TranslateResult.Success(results.map { it.orEmpty() })
        }

        val fetched = when (val free = config.activeFreeEngine()) {
            FreeTranslateEngine.GOOGLE -> translateGoogleFree(missingTexts, target)
            FreeTranslateEngine.MYMEMORY -> translateMyMemory(missingTexts, target, sourceLangHint)
            null -> {
                val provider = config.activeAiProvider()
                    ?: return TranslateResult.Failure("未找到所选翻译引擎，请在设置中重新选择")
                val key = apiKey?.trim().orEmpty()
                if (key.isEmpty()) return TranslateResult.Failure("请先在「网页翻译」设置中填写 ${provider.name} 的 API Key")
                translateWithAi(missingTexts, provider, key, target)
            }
        }

        return when (fetched) {
            is TranslateResult.Failure -> fetched
            is TranslateResult.Success -> {
                synchronized(cacheLock) {
                    missingIdx.forEachIndexed { pos, origIdx ->
                        val translated = fetched.translations.getOrElse(pos) { missingTexts[pos] }
                        results[origIdx] = translated
                        cache[cacheKey(engineId, target, missingTexts[pos])] = translated
                    }
                }
                TranslateResult.Success(results.map { it.orEmpty() })
            }
        }
    }

    fun testConnection(provider: AiProviderConfig, apiKey: String): ConnectionTestResult {
        val urlCheck = TranslateUrlPolicy.validate(provider.baseUrl)
        if (urlCheck is UrlValidation.Invalid) {
            return ConnectionTestResult(false, urlCheck.reason)
        }
        if (apiKey.isBlank()) return ConnectionTestResult(false, "请先填写 API Key")
        if (provider.model.isBlank()) return ConnectionTestResult(false, "请填写模型名称")
        val start = System.currentTimeMillis()
        val res = translateWithAi(listOf("Hello"), provider, apiKey.trim(), TranslateTargetLang.ZH_CN)
        val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
        return when (res) {
            is TranslateResult.Success -> {
                val sample = res.translations.firstOrNull().orEmpty().take(24)
                ConnectionTestResult(true, "连接成功（${elapsed}ms）：$sample", elapsed)
            }
            is TranslateResult.Failure -> ConnectionTestResult(false, res.message, elapsed)
        }
    }

    internal fun translateGoogleFree(texts: List<String>, target: TranslateTargetLang): TranslateResult {
        val out = mutableListOf<String>()
        for (text in texts) {
            val single = translateGoogleSingle(text, target)
            if (single is TranslateResult.Failure) return single
            out += (single as TranslateResult.Success).translations.first()
        }
        return TranslateResult.Success(out)
    }

    private fun translateGoogleSingle(text: String, target: TranslateTargetLang): TranslateResult {
        val encoded = URLEncoder.encode(text, "UTF-8")
        val primaryUrl = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=${target.googleCode}&dt=t&q=$encoded"
        val primary = runCatching { transport.request(primaryUrl) }
        primary.getOrNull()?.takeIf { it.code == 200 }?.let { resp ->
            parseGoogleGtx(resp.body)?.let { return TranslateResult.Success(listOf(it)) }
        }
        // 自动回退到 Google 备用端点
        val fallbackUrl = "https://clients5.google.com/translate_a/t?client=dict-chrome-ex&sl=auto&tl=${target.googleCode}&q=$encoded"
        return runCatching { transport.request(fallbackUrl) }.fold(
            onSuccess = { resp ->
                if (resp.code == 200) {
                    parseGoogleClients5(resp.body)?.let { TranslateResult.Success(listOf(it)) }
                        ?: TranslateResult.Failure("Google 翻译返回格式异常")
                } else {
                    TranslateResult.Failure(httpErrorMessage("Google 免费翻译", resp.code))
                }
            },
            onFailure = { TranslateResult.Failure(exceptionMessage("Google 免费翻译", it)) },
        )
    }

    internal fun translateMyMemory(texts: List<String>, target: TranslateTargetLang, sourceLangHint: String): TranslateResult {
        val src = normalizeMyMemorySource(sourceLangHint, target)
        val out = mutableListOf<String>()
        for (text in texts) {
            val encoded = URLEncoder.encode(text.take(500), "UTF-8")
            val pair = URLEncoder.encode("$src|${target.myMemoryCode}", "UTF-8")
            val url = "https://api.mymemory.translated.net/get?q=$encoded&langpair=$pair"
            val res = runCatching { transport.request(url) }.fold(
                onSuccess = { resp ->
                    if (resp.code != 200) TranslateResult.Failure(httpErrorMessage("MyMemory 翻译", resp.code))
                    else {
                        val translated = runCatching {
                            JSONObject(resp.body).optJSONObject("responseData")?.optString("translatedText")
                        }.getOrNull()
                        if (!translated.isNullOrBlank()) TranslateResult.Success(listOf(translated))
                        else TranslateResult.Failure("MyMemory 翻译未返回结果")
                    }
                },
                onFailure = { TranslateResult.Failure(exceptionMessage("MyMemory 翻译", it)) },
            )
            if (res is TranslateResult.Failure) return res
            out += (res as TranslateResult.Success).translations.first()
        }
        return TranslateResult.Success(out)
    }

    internal fun translateWithAi(
        texts: List<String>,
        provider: AiProviderConfig,
        apiKey: String,
        target: TranslateTargetLang,
    ): TranslateResult {
        val valid = TranslateUrlPolicy.validate(provider.baseUrl)
        if (valid is UrlValidation.Invalid) return TranslateResult.Failure(valid.reason)
        val baseUrl = (valid as UrlValidation.Valid).normalized
        val userPayload = JSONArray(texts).toString()
        val systemPrompt =
            "You are a professional webpage translator. Translate every string in the input JSON array into ${target.promptName}. " +
                "Return ONLY a JSON array of translated strings with the exact same length and order. Do not add markdown fences or explanations."

        return when (provider.protocol) {
            TranslateProtocol.OPENAI_COMPAT -> callOpenAiCompat(baseUrl, provider.name, provider.model, apiKey, systemPrompt, userPayload, texts.size)
            TranslateProtocol.ANTHROPIC -> callAnthropic(baseUrl, provider.name, provider.model, apiKey, systemPrompt, userPayload, texts.size)
            TranslateProtocol.GEMINI -> callGemini(baseUrl, provider.name, provider.model, apiKey, systemPrompt, userPayload, texts.size)
        }
    }

    private fun callOpenAiCompat(
        baseUrl: String,
        name: String,
        model: String,
        apiKey: String,
        systemPrompt: String,
        userPayload: String,
        expectedSize: Int,
    ): TranslateResult {
        val endpoint = if (baseUrl.endsWith("/chat/completions")) baseUrl else "$baseUrl/chat/completions"
        val body = JSONObject()
            .put("model", model)
            .put("temperature", 0.2)
            .put(
                "messages",
                JSONArray()
                    .put(JSONObject().put("role", "system").put("content", systemPrompt))
                    .put(JSONObject().put("role", "user").put("content", userPayload)),
            )
            .toString()
        return runCatching {
            transport.request(
                url = endpoint,
                method = "POST",
                headers = mapOf(
                    "Authorization" to "Bearer $apiKey",
                    "Content-Type" to "application/json",
                ),
                body = body,
            )
        }.fold(
            onSuccess = { resp ->
                if (resp.code !in 200..299) TranslateResult.Failure(httpErrorMessage(name, resp.code))
                else {
                    val content = runCatching {
                        JSONObject(resp.body)
                            .getJSONArray("choices")
                            .getJSONObject(0)
                            .getJSONObject("message")
                            .getString("content")
                    }.getOrNull()
                    parseAiArrayResponse(content, expectedSize, name)
                }
            },
            onFailure = { TranslateResult.Failure(exceptionMessage(name, it)) },
        )
    }

    private fun callAnthropic(
        baseUrl: String,
        name: String,
        model: String,
        apiKey: String,
        systemPrompt: String,
        userPayload: String,
        expectedSize: Int,
    ): TranslateResult {
        val endpoint = if (baseUrl.endsWith("/messages")) baseUrl else "$baseUrl/messages"
        val body = JSONObject()
            .put("model", model)
            .put("max_tokens", 2048)
            .put("system", systemPrompt)
            .put(
                "messages",
                JSONArray().put(JSONObject().put("role", "user").put("content", userPayload)),
            )
            .toString()
        return runCatching {
            transport.request(
                url = endpoint,
                method = "POST",
                headers = mapOf(
                    "x-api-key" to apiKey,
                    "anthropic-version" to "2023-06-01",
                    "Content-Type" to "application/json",
                ),
                body = body,
            )
        }.fold(
            onSuccess = { resp ->
                if (resp.code !in 200..299) TranslateResult.Failure(httpErrorMessage(name, resp.code))
                else {
                    val content = runCatching {
                        JSONObject(resp.body)
                            .getJSONArray("content")
                            .getJSONObject(0)
                            .getString("text")
                    }.getOrNull()
                    parseAiArrayResponse(content, expectedSize, name)
                }
            },
            onFailure = { TranslateResult.Failure(exceptionMessage(name, it)) },
        )
    }

    private fun callGemini(
        baseUrl: String,
        name: String,
        model: String,
        apiKey: String,
        systemPrompt: String,
        userPayload: String,
        expectedSize: Int,
    ): TranslateResult {
        val endpoint = if (baseUrl.contains(":generateContent")) baseUrl else "$baseUrl/models/$model:generateContent"
        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt))))
            .put(
                "contents",
                JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put("parts", JSONArray().put(JSONObject().put("text", userPayload))),
                ),
            )
            .toString()
        return runCatching {
            transport.request(
                url = endpoint,
                method = "POST",
                headers = mapOf(
                    "x-goog-api-key" to apiKey,
                    "Content-Type" to "application/json",
                ),
                body = body,
            )
        }.fold(
            onSuccess = { resp ->
                if (resp.code !in 200..299) TranslateResult.Failure(httpErrorMessage(name, resp.code))
                else {
                    val content = runCatching {
                        JSONObject(resp.body)
                            .getJSONArray("candidates")
                            .getJSONObject(0)
                            .getJSONObject("content")
                            .getJSONArray("parts")
                            .getJSONObject(0)
                            .getString("text")
                    }.getOrNull()
                    parseAiArrayResponse(content, expectedSize, name)
                }
            },
            onFailure = { TranslateResult.Failure(exceptionMessage(name, it)) },
        )
    }

    companion object {
        private fun cacheKey(engineId: String, target: TranslateTargetLang, text: String) =
            "$engineId|${target.name}|$text"

        internal fun parseGoogleGtx(body: String): String? = runCatching {
            val root = JSONArray(body)
            val segs = root.getJSONArray(0)
            buildString {
                for (i in 0 until segs.length()) {
                    val seg = segs.optJSONArray(i) ?: continue
                    val part = seg.optString(0)
                    if (part.isNotEmpty() && part != "null") append(part)
                }
            }.takeIf { it.isNotBlank() }
        }.getOrNull()

        internal fun parseGoogleClients5(body: String): String? = runCatching {
            val root = JSONArray(body)
            when (val first = root.opt(0)) {
                is JSONArray -> first.optString(0).takeIf { it.isNotBlank() }
                is String -> first.takeIf { it.isNotBlank() }
                else -> null
            }
        }.getOrNull()

        internal fun parseAiArrayResponse(raw: String?, expectedSize: Int, providerName: String): TranslateResult {
            val text = raw?.trim().orEmpty()
            if (text.isEmpty()) return TranslateResult.Failure("$providerName 未返回译文")
            val stripped = text
                .removePrefix("```json")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()
            val start = stripped.indexOf('[')
            val end = stripped.lastIndexOf(']')
            if (start >= 0 && end > start) {
                val parsed = runCatching {
                    val arr = JSONArray(stripped.substring(start, end + 1))
                    List(arr.length()) { i -> arr.optString(i) }
                }.getOrNull()
                if (parsed != null && parsed.size == expectedSize) {
                    return TranslateResult.Success(parsed)
                }
            }
            if (expectedSize == 1) {
                return TranslateResult.Success(listOf(stripped.trim('"')))
            }
            return TranslateResult.Failure("$providerName 返回格式无法解析，请检查模型设置")
        }

        private fun normalizeMyMemorySource(hint: String, target: TranslateTargetLang): String {
            val clean = hint.trim().lowercase().substringBefore('-').substringBefore('_')
            val targetBase = target.myMemoryCode.lowercase().substringBefore('-')
            return if (clean.length in 2..3 && clean != targetBase) clean else if (targetBase == "en") "zh" else "en"
        }

        private fun httpErrorMessage(name: String, code: Int): String = when (code) {
            401, 403 -> "$name 鉴权失败（$code），请检查 API Key"
            404 -> "$name 接口地址或模型不存在（404）"
            429 -> "$name 请求过于频繁或额度不足（429）"
            in 500..599 -> "$name 服务暂时不可用（$code）"
            else -> "$name 请求失败（HTTP $code）"
        }

        private fun exceptionMessage(name: String, t: Throwable): String = when (t) {
            is SocketTimeoutException -> "$name 连接超时，请稍后重试"
            else -> "$name 网络请求失败，请检查网络连接"
        }
    }
}
