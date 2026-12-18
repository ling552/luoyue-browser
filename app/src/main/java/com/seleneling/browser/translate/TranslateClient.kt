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
import java.util.concurrent.Executors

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

/** 单次请求的原始结果（带重试分类）。 */
private sealed interface FetchOutcome {
    data class Ok(val body: String) : FetchOutcome
    /** 可重试：超时 / 5xx；quota=true 表示额度耗尽；noRetry=true 表示 429，立即熔断不再重试。 */
    data class Retryable(val message: String, val quota: Boolean = false, val noRetry: Boolean = false) : FetchOutcome
    /** 不重试：400 / 401 / 403 / 404 等。 */
    data class Fatal(val message: String) : FetchOutcome
    /** 任务被关闭或线程被中断；调用方必须停止后续端点回退。 */
    data class Cancelled(val message: String = "翻译已取消") : FetchOutcome

    fun toAttempt(): AttemptResult = when (this) {
        is Ok -> AttemptResult.Ok(body)
        is Retryable -> AttemptResult.Retryable(message, quota)
        is Fatal -> AttemptResult.Fatal(message)
        is Cancelled -> AttemptResult.Cancelled(message)
    }
}

/** 单条文本的翻译结果：Ok 为译文，其余为失败原因（批内失败隔离用）。 */
private sealed interface AttemptResult {
    data class Ok(val text: String) : AttemptResult
    data class Retryable(override val message: String, val quota: Boolean = false) : AttemptResult
    data class Fatal(override val message: String) : AttemptResult
    data class Cancelled(override val message: String) : AttemptResult

    val message: String?
        get() = when (this) {
            is Ok -> null
            is Retryable -> message
            is Fatal -> message
            is Cancelled -> message
        }
}

/**
 * 0.3.12：原生网页翻译客户端。
 *
 * - 所有网络请求均在 Kotlin 原生层完成，API Key 绝不进入网页 JS 环境、绝不打日志；
 * - 免费服务：Google 免费翻译（主/备双端点自动回退）、MyMemory 免费翻译；
 * - AI 服务：OpenAI 兼容、Anthropic Claude、Google Gemini；
 * - 内置线程安全 LRU 缓存，避免重复翻译和重复消耗额度。
 *
 * 0.3.23：多并发翻译——Google 免费多 q 合并请求（URL 长度超限再拆包）、
 * MyMemory 批内 4 并发、批内单条失败隔离、超时/429/5xx 指数退避重试 2 次、
 * 429 熔断本引擎本页剩余请求、Anthropic 按字符数拆批并动态放宽 max_tokens。
 */
class TranslateClient(
    private val transport: TranslateHttpTransport = UrlConnectionTranslateTransport,
    private val maxCacheEntries: Int = 1000,
    private val retryBaseDelayMs: Long = 400L,
    private val sleeper: (Long) -> Unit = { Thread.sleep(it) },
    private val circuitBreakMs: Long = 60_000L,
) {
    private val cacheLock = Any()
    private val cache = object : LinkedHashMap<String, String>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > maxCacheEntries
    }

    @Volatile private var trippedEngineId: String? = null
    @Volatile private var trippedUntilMs: Long = 0L
    @Volatile private var trippedMessage: String? = null

    fun clearCache() = synchronized(cacheLock) { cache.clear() }

    /** 429 熔断是否仍在生效（本引擎本页剩余请求直接拒绝，不再发请求）。 */
    internal fun isCircuitOpen(engineId: String): Boolean =
        trippedEngineId == engineId && System.currentTimeMillis() < trippedUntilMs

    private fun tripCircuit(engineId: String, message: String) {
        trippedEngineId = engineId
        trippedMessage = message
        trippedUntilMs = System.currentTimeMillis() + circuitBreakMs
    }

    private fun circuitMessage(engineId: String): String =
        trippedMessage.takeIf { trippedEngineId == engineId }.orEmpty()
            .ifBlank { "请求过于频繁，已暂停本页剩余请求，请稍后再试" }

    fun translateBatch(
        texts: List<String>,
        config: TranslateConfig,
        apiKey: String?,
        sourceLangHint: String = "en",
        keyProvider: (String) -> String? = { null },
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

        fun cacheAndReturn(translations: List<String>): TranslateResult {
            synchronized(cacheLock) {
                missingIdx.forEachIndexed { pos, origIdx ->
                    val translated = translations.getOrElse(pos) { missingTexts[pos] }
                    results[origIdx] = translated
                    // 失败项以空串占位，不进缓存（否则下次直接命中空串，永不再试）。
                    if (translated.isNotBlank()) {
                        cache[cacheKey(engineId, target, missingTexts[pos])] = translated
                    }
                }
            }
            return TranslateResult.Success(results.map { it.orEmpty() })
        }

        // 0.3.27：用户配置的备用引擎只在主引擎整批失败后按顺序尝试；
        // 免费引擎始终可用，AI 供应商必须有用户已保存的 Key，绝不自动调用未配置服务。
        val candidates = buildList {
            add(engineId)
            addAll(config.fallbackEngineIds)
        }.distinct()
        var lastFailure: TranslateResult.Failure? = null
        for (candidate in candidates) {
            if (Thread.currentThread().isInterrupted) return TranslateResult.Failure("翻译已取消")
            val free = FreeTranslateEngine.byId(candidate)
            val provider = if (free == null) config.providers.firstOrNull { it.id == candidate } else null
            val key = if (candidate == engineId) apiKey else keyProvider(candidate)
            if (free == null && provider == null) {
                if (candidate == engineId) lastFailure = TranslateResult.Failure("未找到所选翻译引擎，请在设置中重新选择")
                continue
            }
            if (free == null && key.isNullOrBlank()) {
                // 未配置 Key 的 AI 不发起请求；主引擎缺 Key 时仍返回原来的明确提示。
                if (candidate == engineId) {
                    lastFailure = TranslateResult.Failure("请先在「网页翻译」设置中填写 ${provider!!.name} 的 API Key")
                }
                continue
            }
            val fetched = translateWithEngine(missingTexts, config, candidate, key, sourceLangHint)
            when (fetched) {
                is TranslateResult.Success -> return cacheAndReturn(fetched.translations)
                is TranslateResult.Failure -> {
                    lastFailure = fetched
                    // Cancelled 不是供应商失败，不能继续回退到下一家。
                    if (fetched.message.contains("取消") || Thread.currentThread().isInterrupted) return fetched
                }
            }
        }
        return lastFailure ?: TranslateResult.Failure("未找到所选翻译引擎，请在设置中重新选择")
    }

    private fun translateWithEngine(
        texts: List<String>,
        config: TranslateConfig,
        engineId: String,
        apiKey: String?,
        sourceLangHint: String,
    ): TranslateResult {
        FreeTranslateEngine.byId(engineId)?.let { free ->
            return when (free) {
                FreeTranslateEngine.GOOGLE -> translateGoogleFree(texts, config.targetLang)
                FreeTranslateEngine.MYMEMORY -> translateMyMemory(
                    texts, config.targetLang, sourceLangHint, config.myMemoryEmail,
                    concurrency = config.effectiveConcurrency(),
                )
            }
        }
        val provider = config.providers.firstOrNull { it.id == engineId }
            ?: return TranslateResult.Failure("未找到所选翻译引擎，请在设置中重新选择")
        val key = apiKey?.trim().orEmpty()
        if (key.isEmpty()) return TranslateResult.Failure("请先在「网页翻译」设置中填写 ${provider.name} 的 API Key")
        return translateWithAi(texts, provider, key, config.targetLang, config.effectiveConcurrency())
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

    /**
     * 带重试的单次请求：超时 / 429 / 5xx 指数退避重试 2 次（共 3 次尝试），
     * 400 / 401 / 403 / 404 不重试；429 不重试。
     * [tripOn429] 为 true（默认）时 429 立即熔断该引擎（MyMemory/AI 路径，保持原行为）；
     * 为 false（Google 主备双端点链）时普通限流 429 只标记 noRetry，由调用方在备用端点也失败后统一熔断，
     * 避免主端点单侧 429 被误判为整页不可翻译；额度类 429（quota）无论该值如何都立即熔断（保持原行为）。
     */
    private fun fetchRaw(
        name: String,
        url: String,
        method: String = "GET",
        headers: Map<String, String> = emptyMap(),
        body: String? = null,
        engineId: String? = null,
        tripOn429: Boolean = true,
    ): FetchOutcome {
        var last: FetchOutcome = FetchOutcome.Fatal("$name 请求失败")
        var delayMs = retryBaseDelayMs
        repeat(MAX_ATTEMPTS) { attempt ->
            val outcome = runCatching { transport.request(url, method, headers, body) }.fold(
                onSuccess = { resp -> classifyResponse(name, resp, engineId, tripOn429) },
                onFailure = { t ->
                    when (t) {
                        is SocketTimeoutException -> FetchOutcome.Retryable("$name 连接超时，请稍后重试")
                        else -> FetchOutcome.Retryable(exceptionMessage(name, t))
                    }
                },
            )
            when (outcome) {
                is FetchOutcome.Ok -> return outcome
                is FetchOutcome.Fatal -> return outcome
                is FetchOutcome.Cancelled -> return outcome
                is FetchOutcome.Retryable -> {
                    last = outcome
                    if (outcome.quota || outcome.noRetry) return outcome
                    if (attempt < MAX_ATTEMPTS - 1) {
                        try {
                            sleeper(delayMs)
                        } catch (interrupted: InterruptedException) {
                            Thread.currentThread().interrupt()
                            return FetchOutcome.Cancelled()
                        }
                        delayMs *= 2
                    }
                }
            }
        }
        return last
    }

    private fun classifyResponse(
        name: String,
        resp: TranslateHttpResponse,
        engineId: String?,
        tripOn429: Boolean = true,
    ): FetchOutcome {
        val code = resp.code
        if (code in 200..299) return FetchOutcome.Ok(resp.body)
        if (code == 429) {
            val quota = isQuotaBody(resp.body)
            val message = if (quota) quotaMessage(name) else "$name 请求过于频繁或额度不足（429）"
            if (engineId != null && (tripOn429 || quota)) {
                tripCircuit(engineId, "$message，已暂停本页剩余请求，请稍后再试")
            }
            return FetchOutcome.Retryable(message, quota = quota, noRetry = true)
        }
        if (code in 500..599) return FetchOutcome.Retryable(httpErrorMessage(name, code))
        return FetchOutcome.Fatal(httpErrorMessage(name, code))
    }

    // ---------- Google 免费：多 q 合并请求 ----------

    internal fun translateGoogleFree(texts: List<String>, target: TranslateTargetLang): TranslateResult {
        val engineId = FreeTranslateEngine.GOOGLE.id
        if (isCircuitOpen(engineId)) return TranslateResult.Failure(circuitMessage(engineId))
        val results = arrayOfNulls<String>(texts.size)
        var failures = 0
        var firstFailure: String? = null
        var offset = 0
        for (group in splitGoogleGroups(texts, target)) {
            val groupOutcomes = translateGoogleGroup(group, target)
            groupOutcomes.filterIsInstance<AttemptResult.Cancelled>().firstOrNull()?.let {
                return TranslateResult.Failure(it.message)
            }
            groupOutcomes.forEachIndexed { pos, outcome ->
                when (outcome) {
                    is AttemptResult.Ok -> results[offset + pos] = outcome.text
                    else -> {
                        failures++
                        if (firstFailure == null) firstFailure = outcome.message
                    }
                }
            }
            offset += group.size
            if (isCircuitOpen(engineId)) {
                // 429 熔断：本页剩余条目不再请求。
                failures += texts.size - offset
                if (firstFailure == null) firstFailure = circuitMessage(engineId)
                break
            }
        }
        return if (failures == texts.size) {
            TranslateResult.Failure(firstFailure ?: "Google 免费翻译失败")
        } else {
            TranslateResult.Success(results.map { it.orEmpty() })
        }
    }

    /** 一组多 q：先主端点多 q，结构不符/失败时试备用端点多 q，最后逐条回退。 */
    private fun translateGoogleGroup(group: List<String>, target: TranslateTargetLang): List<AttemptResult> {
        val engineId = FreeTranslateEngine.GOOGLE.id
        when (val fetched = fetchRaw("Google 免费翻译", buildGoogleGtxUrl(group, target), engineId = engineId, tripOn429 = false)) {
            is FetchOutcome.Ok -> {
                parseGoogleGtxMulti(fetched.body, group.size)?.let { list ->
                    return list.map { AttemptResult.Ok(it) }
                }
                // 响应结构与预期不符（例如服务端把多 q 拼成了一条）→ 往下走备用/逐条回退。
            }
            // 主端点 429 不在此提前返回/熔断：先试备用端点，两端点都失败再统一收口。
            is FetchOutcome.Retryable -> if (fetched.quota) return group.map { fetched.toAttempt() }
            is FetchOutcome.Cancelled -> return group.map { fetched.toAttempt() }
            is FetchOutcome.Fatal -> { /* 400 等也可能是多 q 本身的问题，继续试备用端点 */ }
        }
        if (isCircuitOpen(engineId)) return group.map { AttemptResult.Retryable(circuitMessage(engineId)) }
        when (val fetched = fetchRaw("Google 免费翻译", buildGoogleClients5Url(group, target), engineId = engineId, tripOn429 = false)) {
            is FetchOutcome.Ok -> {
                parseGoogleClients5Multi(fetched.body, group.size)?.let { list ->
                    return list.map { AttemptResult.Ok(it) }
                }
            }
            is FetchOutcome.Cancelled -> return group.map { fetched.toAttempt() }
            is FetchOutcome.Retryable ->
                if (fetched.noRetry) {
                    // 主备两端都 429：恢复原有熔断语义，并沿用原提示文案。
                    if (!isCircuitOpen(engineId)) tripCircuit(engineId, "${fetched.message}，已暂停本页剩余请求，请稍后再试")
                    return group.map { fetched.toAttempt() }
                }
            is FetchOutcome.Fatal -> { /* 继续逐条回退 */ }
        }
        if (isCircuitOpen(engineId)) return group.map { AttemptResult.Retryable(circuitMessage(engineId)) }
        return group.map { translateGoogleSingleOutcome(it, target) }
    }

    /** 单条回退：主端点 → 备用端点（保留原有行为）。 */
    internal fun translateGoogleSingle(text: String, target: TranslateTargetLang): TranslateResult =
        when (val outcome = translateGoogleSingleOutcome(text, target)) {
            is AttemptResult.Ok -> TranslateResult.Success(listOf(outcome.text))
            else -> TranslateResult.Failure(outcome.message ?: "Google 免费翻译失败")
        }

    private fun translateGoogleSingleOutcome(text: String, target: TranslateTargetLang): AttemptResult {
        val engineId = FreeTranslateEngine.GOOGLE.id
        if (isCircuitOpen(engineId)) return AttemptResult.Retryable(circuitMessage(engineId))
        val encoded = URLEncoder.encode(text, "UTF-8")
        val primaryUrl = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=${target.googleCode}&dt=t&q=$encoded"
        when (val fetched = fetchRaw("Google 免费翻译", primaryUrl, engineId = engineId, tripOn429 = false)) {
            is FetchOutcome.Ok -> parseGoogleGtx(fetched.body)?.let { return AttemptResult.Ok(it) }
            // 主端点 429 不提前返回/熔断：先试备用端点，两端点都失败再统一收口（额度类 429 仍按原语义快速失败）。
            is FetchOutcome.Retryable -> if (fetched.quota) return fetched.toAttempt()
            is FetchOutcome.Cancelled -> return fetched.toAttempt()
            is FetchOutcome.Fatal -> { /* 回退到备用端点 */ }
        }
        if (isCircuitOpen(engineId)) return AttemptResult.Retryable(circuitMessage(engineId))
        val fallbackUrl = "https://clients5.google.com/translate_a/t?client=dict-chrome-ex&sl=auto&tl=${target.googleCode}&q=$encoded"
        return when (val fetched = fetchRaw("Google 免费翻译", fallbackUrl, engineId = engineId, tripOn429 = false)) {
            is FetchOutcome.Ok -> parseGoogleClients5(fetched.body)?.let { AttemptResult.Ok(it) }
                ?: AttemptResult.Fatal("Google 翻译返回格式异常")
            is FetchOutcome.Retryable -> {
                if (fetched.noRetry && !isCircuitOpen(engineId)) {
                    // 主备两端都 429：恢复原有熔断语义，并沿用原提示文案。
                    tripCircuit(engineId, "${fetched.message}，已暂停本页剩余请求，请稍后再试")
                }
                fetched.toAttempt()
            }
            else -> fetched.toAttempt()
        }
    }

    // ---------- MyMemory：批内 4 并发 + 字节截断 + de 邮箱 ----------

    internal fun translateMyMemory(
        texts: List<String>,
        target: TranslateTargetLang,
        sourceLangHint: String,
        deEmail: String? = null,
        concurrency: Int = MYMEMORY_CONCURRENCY,
    ): TranslateResult {
        val engineId = FreeTranslateEngine.MYMEMORY.id
        if (isCircuitOpen(engineId)) return TranslateResult.Failure(circuitMessage(engineId))
        val src = normalizeMyMemorySource(sourceLangHint, target)
        val pool = Executors.newFixedThreadPool(concurrency.coerceIn(1, TranslateLimits.MAX_CONCURRENCY))
        val outcomes: List<AttemptResult> = try {
            val futures = texts.map { text ->
                pool.submit<AttemptResult> { translateMyMemorySingle(text, src, target, deEmail) }
            }
            futures.map { runCatching { it.get() }.getOrElse { AttemptResult.Fatal("MyMemory 翻译请求失败") } }
        } finally {
            pool.shutdown()
        }
        var failures = 0
        var firstFailure: String? = null
        val out = outcomes.map { outcome ->
            when (outcome) {
                is AttemptResult.Ok -> outcome.text
                else -> {
                    failures++
                    if (firstFailure == null) firstFailure = outcome.message
                    ""
                }
            }
        }
        return if (failures == texts.size) {
            TranslateResult.Failure(firstFailure ?: "MyMemory 翻译失败")
        } else {
            TranslateResult.Success(out)
        }
    }

    private fun translateMyMemorySingle(
        text: String,
        src: String,
        target: TranslateTargetLang,
        deEmail: String?,
    ): AttemptResult {
        val engineId = FreeTranslateEngine.MYMEMORY.id
        if (isCircuitOpen(engineId)) return AttemptResult.Retryable(circuitMessage(engineId))
        // MyMemory 上限是 500 字节，不是 500 字符：中文 500 字约 1500 字节，按 UTF-8 字节截断。
        val truncated = truncateToUtf8Bytes(text, MYMEMORY_MAX_BYTES)
        val encoded = URLEncoder.encode(truncated, "UTF-8")
        val pair = URLEncoder.encode("$src|${target.myMemoryCode}", "UTF-8")
        val de = deEmail?.trim().takeUnless { it.isNullOrBlank() }
            ?.let { "&de=${URLEncoder.encode(it, "UTF-8")}" }.orEmpty()
        val url = "https://api.mymemory.translated.net/get?q=$encoded&langpair=$pair$de"
        return when (val fetched = fetchRaw("MyMemory 翻译", url, engineId = engineId)) {
            is FetchOutcome.Ok -> {
                val translated = runCatching {
                    JSONObject(fetched.body).optJSONObject("responseData")?.optString("translatedText")
                }.getOrNull()
                when {
                    translated.isNullOrBlank() -> AttemptResult.Fatal("MyMemory 翻译未返回结果")
                    isQuotaBody(translated) -> {
                        // 额度耗尽时 MyMemory 仍返回 200，译文位置是一段警告文本。
                        tripCircuit(engineId, "${quotaMessage("MyMemory 翻译")}，已暂停本页剩余请求")
                        AttemptResult.Retryable(quotaMessage("MyMemory 翻译"), quota = true)
                    }
                    translated.contains("QUERY LENGTH LIMIT EXCEEDED", ignoreCase = true) ->
                        AttemptResult.Fatal("MyMemory 单条文本超长，请缩短后重试")
                    else -> AttemptResult.Ok(translated)
                }
            }
            else -> fetched.toAttempt()
        }
    }

    // ---------- AI 路径 ----------

    internal fun translateWithAi(
        texts: List<String>,
        provider: AiProviderConfig,
        apiKey: String,
        target: TranslateTargetLang,
        concurrency: Int = 1,
    ): TranslateResult {
        val valid = TranslateUrlPolicy.validate(provider.baseUrl)
        if (valid is UrlValidation.Invalid) return TranslateResult.Failure(valid.reason)
        val baseUrl = (valid as UrlValidation.Valid).normalized
        val systemPrompt =
            "You are a professional webpage translator. Translate every string in the input JSON array into ${target.promptName}. " +
                "Return ONLY a JSON array of translated strings with the exact same length and order. Do not add markdown fences or explanations."

        return when (provider.protocol) {
            TranslateProtocol.OPENAI_COMPAT -> {
                val userPayload = JSONArray(texts).toString()
                callOpenAiCompat(baseUrl, provider.name, provider.model, apiKey, systemPrompt, userPayload, texts.size)
            }
            TranslateProtocol.ANTHROPIC -> {
                // Anthropic：按字符数拆批 + max_tokens 随批量动态放宽，避免大批量被截断。
                val chunks = chunkByChars(texts, MAX_AI_CHUNK_CHARS)
                val workers = concurrency.coerceIn(1, TranslateLimits.MAX_CONCURRENCY)
                if (chunks.size <= 1 || workers <= 1) {
                    val merged = mutableListOf<String>()
                    for (chunk in chunks) {
                        val userPayload = JSONArray(chunk).toString()
                        val res = callAnthropic(
                            baseUrl, provider.name, provider.model, apiKey, systemPrompt, userPayload, chunk.size,
                            maxTokens = anthropicMaxTokens(chunk),
                        )
                        if (res is TranslateResult.Failure) return res
                        merged += (res as TranslateResult.Success).translations
                    }
                    TranslateResult.Success(merged)
                } else {
                    val pool = Executors.newFixedThreadPool(minOf(workers, chunks.size))
                    try {
                        val futures = chunks.map { chunk ->
                            val userPayload = JSONArray(chunk).toString()
                            pool.submit<TranslateResult> {
                                callAnthropic(
                                    baseUrl, provider.name, provider.model, apiKey, systemPrompt,
                                    userPayload, chunk.size, maxTokens = anthropicMaxTokens(chunk),
                                )
                            }
                        }
                        val merged = mutableListOf<String>()
                        for (future in futures) {
                            val res = try {
                                future.get()
                            } catch (interrupted: InterruptedException) {
                                Thread.currentThread().interrupt()
                                return TranslateResult.Failure("翻译已取消")
                            } catch (e: Exception) {
                                TranslateResult.Failure("${provider.name} 翻译请求失败")
                            }
                            if (res is TranslateResult.Failure) return res
                            merged += (res as TranslateResult.Success).translations
                        }
                        TranslateResult.Success(merged)
                    } finally {
                        pool.shutdownNow()
                    }
                }
            }
            TranslateProtocol.GEMINI -> {
                val userPayload = JSONArray(texts).toString()
                callGemini(baseUrl, provider.name, provider.model, apiKey, systemPrompt, userPayload, texts.size)
            }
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
        return when (val fetched = fetchRaw(
            name, endpoint, method = "POST",
            headers = mapOf("Authorization" to "Bearer $apiKey", "Content-Type" to "application/json"),
            body = body,
        )) {
            is FetchOutcome.Ok -> {
                val content = runCatching {
                    JSONObject(fetched.body)
                        .getJSONArray("choices")
                        .getJSONObject(0)
                        .getJSONObject("message")
                        .getString("content")
                }.getOrNull()
                parseAiArrayResponse(content, expectedSize, name)
            }
            else -> TranslateResult.Failure(fetched.toAttempt().message ?: "$name 请求失败")
        }
    }

    private fun callAnthropic(
        baseUrl: String,
        name: String,
        model: String,
        apiKey: String,
        systemPrompt: String,
        userPayload: String,
        expectedSize: Int,
        maxTokens: Int,
    ): TranslateResult {
        val endpoint = if (baseUrl.endsWith("/messages")) baseUrl else "$baseUrl/messages"
        val body = JSONObject()
            .put("model", model)
            .put("max_tokens", maxTokens)
            .put("system", systemPrompt)
            .put(
                "messages",
                JSONArray().put(JSONObject().put("role", "user").put("content", userPayload)),
            )
            .toString()
        return when (val fetched = fetchRaw(
            name, endpoint, method = "POST",
            headers = mapOf(
                "x-api-key" to apiKey,
                "anthropic-version" to "2023-06-01",
                "Content-Type" to "application/json",
            ),
            body = body,
        )) {
            is FetchOutcome.Ok -> {
                val content = runCatching {
                    JSONObject(fetched.body)
                        .getJSONArray("content")
                        .getJSONObject(0)
                        .getString("text")
                }.getOrNull()
                parseAiArrayResponse(content, expectedSize, name)
            }
            else -> TranslateResult.Failure(fetched.toAttempt().message ?: "$name 请求失败")
        }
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
        return when (val fetched = fetchRaw(
            name, endpoint, method = "POST",
            headers = mapOf("x-goog-api-key" to apiKey, "Content-Type" to "application/json"),
            body = body,
        )) {
            is FetchOutcome.Ok -> {
                val content = runCatching {
                    JSONObject(fetched.body)
                        .getJSONArray("candidates")
                        .getJSONObject(0)
                        .getJSONObject("content")
                        .getJSONArray("parts")
                        .getJSONObject(0)
                        .getString("text")
                }.getOrNull()
                parseAiArrayResponse(content, expectedSize, name)
            }
            else -> TranslateResult.Failure(fetched.toAttempt().message ?: "$name 请求失败")
        }
    }

    companion object {
        /** 初始请求 + 指数退避重试 2 次。 */
        const val MAX_ATTEMPTS = 3
        /** Google 多 q 请求 URL 长度上限（留余量，超了拆包）。 */
        const val GOOGLE_MAX_URL_CHARS = 6000
        /** MyMemory 批内并发数。 */
        const val MYMEMORY_CONCURRENCY = 4
        /** MyMemory 单条上限：500 字节。 */
        const val MYMEMORY_MAX_BYTES = 500
        /** AI 单次请求字符预算（Anthropic 拆批用）。 */
        const val MAX_AI_CHUNK_CHARS = 4000
        /** Anthropic max_tokens 上限。 */
        const val ANTHROPIC_MAX_TOKENS_CAP = 8192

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

        /**
         * 多 q 的 gtx 响应：root[0] 每组对应一条原文，组内多段拼接。
         * 组数与请求条数不一致（例如服务端拼成了一条）时返回 null，调用方回退逐条。
         * 例外：expected==1 时服务端返回的是扁平的段列表（与单条 parseGoogleGtx
         * 同形，root[0] 是句子列表而非按条分组），直接走单条解析，否则每次
         * 单条请求都会误判结构不符、多发两次回退请求。
         */
        internal fun parseGoogleGtxMulti(body: String, expected: Int): List<String>? = runCatching {
            if (expected == 1) return parseGoogleGtx(body)?.let { listOf(it) }
            val root = JSONArray(body)
            val groups = root.optJSONArray(0) ?: return null
            if (groups.length() != expected) return null
            List(expected) { i ->
                val group = groups.optJSONArray(i) ?: return null
                parseGtxGroup(group) ?: return null
            }
        }.getOrNull()

        /** 一组：可能是句子列表 [[译文,原文,...], ...]，也可能是单句 [译文,原文,...]。 */
        private fun parseGtxGroup(group: JSONArray): String? {
            if (group.length() > 0 && group.optJSONArray(0) == null) {
                return group.optString(0).takeIf { it.isNotBlank() }
            }
            return buildString {
                for (j in 0 until group.length()) {
                    val seg = group.optJSONArray(j) ?: continue
                    val part = seg.optString(0)
                    if (part.isNotEmpty() && part != "null") append(part)
                }
            }.takeIf { it.isNotBlank() }
        }

        internal fun parseGoogleClients5(body: String): String? = runCatching {
            val root = JSONArray(body)
            when (val first = root.opt(0)) {
                is JSONArray -> first.optString(0).takeIf { it.isNotBlank() }
                is String -> first.takeIf { it.isNotBlank() }
                else -> null
            }
        }.getOrNull()

        /** 多 q 的 clients5 响应：root 每项 [译文, 语种]，与请求条数一一对应。 */
        internal fun parseGoogleClients5Multi(body: String, expected: Int): List<String>? = runCatching {
            val root = JSONArray(body)
            if (root.length() != expected) return null
            List(expected) { i ->
                when (val item = root.opt(i)) {
                    is JSONArray -> item.optString(0).takeIf { it.isNotBlank() } ?: return null
                    is String -> item.takeIf { it.isNotBlank() } ?: return null
                    else -> return null
                }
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

        /** 按 UTF-8 字节截断，不拆散多字节字符与代理对。 */
        internal fun truncateToUtf8Bytes(text: String, maxBytes: Int): String {
            if (text.toByteArray(Charsets.UTF_8).size <= maxBytes) return text
            val sb = StringBuilder()
            var used = 0
            var i = 0
            while (i < text.length) {
                val cp = text.codePointAt(i)
                val byteLen = when {
                    cp < 0x80 -> 1
                    cp < 0x800 -> 2
                    cp < 0x10000 -> 3
                    else -> 4
                }
                if (used + byteLen > maxBytes) break
                sb.appendCodePoint(cp)
                used += byteLen
                i += Character.charCount(cp)
            }
            return sb.toString()
        }

        /** Google 多 q 按 URL 长度拆包：每组 URL 不超过 [GOOGLE_MAX_URL_CHARS]。 */
        internal fun splitGoogleGroups(
            texts: List<String>,
            target: TranslateTargetLang,
            maxUrlChars: Int = GOOGLE_MAX_URL_CHARS,
        ): List<List<String>> {
            val baseLen = buildGoogleGtxUrl(emptyList(), target).length
            val groups = mutableListOf<List<String>>()
            var cur = mutableListOf<String>()
            var curLen = baseLen
            for (text in texts) {
                val add = "&q=".length + URLEncoder.encode(text, "UTF-8").length
                if (cur.isNotEmpty() && curLen + add > maxUrlChars) {
                    groups += cur
                    cur = mutableListOf()
                    curLen = baseLen
                }
                cur += text
                curLen += add
            }
            if (cur.isNotEmpty()) groups += cur
            return groups
        }

        internal fun buildGoogleGtxUrl(texts: List<String>, target: TranslateTargetLang): String {
            val base = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=${target.googleCode}&dt=t"
            return base + texts.joinToString("") { "&q=${URLEncoder.encode(it, "UTF-8")}" }
        }

        internal fun buildGoogleClients5Url(texts: List<String>, target: TranslateTargetLang): String {
            val base = "https://clients5.google.com/translate_a/t?client=dict-chrome-ex&sl=auto&tl=${target.googleCode}"
            return base + texts.joinToString("") { "&q=${URLEncoder.encode(it, "UTF-8")}" }
        }

        /** Anthropic 按字符数拆批：每批总字符不超过 [MAX_AI_CHUNK_CHARS]。 */
        internal fun chunkByChars(texts: List<String>, maxChars: Int = MAX_AI_CHUNK_CHARS): List<List<String>> {
            val chunks = mutableListOf<List<String>>()
            var cur = mutableListOf<String>()
            var curLen = 0
            for (text in texts) {
                if (cur.isNotEmpty() && curLen + text.length > maxChars) {
                    chunks += cur
                    cur = mutableListOf()
                    curLen = 0
                }
                cur += text
                curLen += text.length
            }
            if (cur.isNotEmpty()) chunks += cur
            return chunks
        }

        /** Anthropic max_tokens 随批量字符数动态放宽：译文 token 约为原文字符的 2 倍，封顶 8192。 */
        internal fun anthropicMaxTokens(chunk: List<String>): Int =
            (chunk.sumOf { it.length } * 2 + 512).coerceIn(2048, ANTHROPIC_MAX_TOKENS_CAP)

        internal fun isQuotaBody(body: String): Boolean =
            body.contains("USED ALL AVAILABLE FREE", ignoreCase = true) ||
                body.contains("DAILY LIMIT EXCEEDED", ignoreCase = true)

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

        private fun quotaMessage(name: String): String =
            if (name.startsWith("MyMemory")) {
                "MyMemory 今日免费额度已用完，请明天再试，或在「网页翻译」设置中填写邮箱提升额度"
            } else {
                "$name 今日免费额度已用完，请明天再试"
            }

        private fun exceptionMessage(name: String, t: Throwable): String = when (t) {
            is SocketTimeoutException -> "$name 连接超时，请稍后重试"
            else -> "$name 网络请求失败，请检查网络连接"
        }
    }
}
