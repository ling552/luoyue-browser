package com.seleneling.browser

import com.seleneling.browser.translate.AiProviderConfig
import com.seleneling.browser.translate.FreeTranslateEngine
import com.seleneling.browser.translate.TranslateClient
import com.seleneling.browser.translate.TranslateConfig
import com.seleneling.browser.translate.TranslateHttpResponse
import com.seleneling.browser.translate.TranslateHttpTransport
import com.seleneling.browser.translate.TranslateProtocol
import com.seleneling.browser.translate.TranslateResult
import com.seleneling.browser.translate.TranslateTargetLang
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLDecoder
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

/**
 * 0.3.23：多并发翻译——Google 多 q 合并请求、MyMemory 4 并发、
 * 失败隔离与重试、字节截断、缓存命中不发请求。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TranslateClientTest {

    private class FakeTransport(
        private val handler: (url: String, method: String, body: String?) -> TranslateHttpResponse,
    ) : TranslateHttpTransport {
        val calls = Collections.synchronizedList(mutableListOf<String>())
        val bodies = Collections.synchronizedList(mutableListOf<String?>())
        private val inFlight = AtomicInteger(0)
        val maxInFlight = AtomicInteger(0)

        override fun request(
            url: String,
            method: String,
            headers: Map<String, String>,
            body: String?,
            timeoutMs: Int,
        ): TranslateHttpResponse {
            calls += url
            bodies += body
            val cur = inFlight.incrementAndGet()
            maxInFlight.accumulateAndGet(cur) { a, b -> maxOf(a, b) }
            try {
                return handler(url, method, body)
            } finally {
                inFlight.decrementAndGet()
            }
        }
    }

    private fun googleConfig() = TranslateConfig(
        activeEngineId = FreeTranslateEngine.GOOGLE.id,
        targetLang = TranslateTargetLang.ZH_CN,
    )

    private fun myMemoryConfig(email: String? = null) = TranslateConfig(
        activeEngineId = FreeTranslateEngine.MYMEMORY.id,
        targetLang = TranslateTargetLang.ZH_CN,
        myMemoryEmail = email,
    )

    private fun qParams(url: String): List<String> =
        URL(url).query.split("&")
            .filter { it.startsWith("q=") }
            .map { URLDecoder.decode(it.removePrefix("q="), "UTF-8") }

    private fun gtxMultiResponse(translations: List<String>, originals: List<String>): String {
        val root = JSONArray()
        val groups = JSONArray()
        translations.forEachIndexed { i, tr ->
            val group = JSONArray()
            group.put(JSONArray().put(tr).put(originals[i]).put(JSONObject.NULL).put(JSONObject.NULL).put(1))
            groups.put(group)
        }
        root.put(groups)
        root.put(JSONObject.NULL)
        root.put("en")
        return root.toString()
    }

    private fun gtxSingleResponse(translated: String, original: String): String {
        // 单条 gtx 响应：root[0] 是扁平的段列表（不是按条分组）。
        val root = JSONArray()
        val segs = JSONArray()
        segs.put(JSONArray().put(translated).put(original).put(JSONObject.NULL).put(JSONObject.NULL).put(1))
        root.put(segs)
        root.put(JSONObject.NULL)
        root.put("en")
        return root.toString()
    }

    private fun clients5MultiResponse(translations: List<String>): String {
        val root = JSONArray()
        translations.forEach { root.put(JSONArray().put(it).put("en")) }
        return root.toString()
    }

    private fun myMemoryResponse(translated: String): String =
        JSONObject()
            .put("responseData", JSONObject().put("translatedText", translated))
            .put("responseStatus", 200)
            .toString()

    /** 按 q 参数现译现回的 Google 假服务（gtx 多 q 与 clients5 多 q 均支持）。 */
    private fun googleHandler(): (String, String, String?) -> TranslateHttpResponse = { url, _, _ ->
        val qs = qParams(url)
        val body = if (url.contains("translate.googleapis.com")) {
            gtxMultiResponse(qs.map { "译：$it" }, qs)
        } else {
            clients5MultiResponse(qs.map { "译：$it" })
        }
        TranslateHttpResponse(200, body)
    }

    private fun myMemoryHandler(): (String, String, String?) -> TranslateHttpResponse = { url, _, _ ->
        val q = qParams(url).firstOrNull().orEmpty()
        TranslateHttpResponse(200, myMemoryResponse("译：$q"))
    }

    @Test
    fun interruptedRetrySleepReturnsCancellationFailure() {
        val transport = FakeTransport { _, _, _ -> TranslateHttpResponse(500, "temporary") }
        val client = TranslateClient(transport, sleeper = { throw InterruptedException("cancelled") })
        val result = client.translateWithAi(listOf("Hello"), claudeProvider(), "sk-test", TranslateTargetLang.ZH_CN)
        assertTrue(result is TranslateResult.Failure)
        assertTrue((result as TranslateResult.Failure).message.contains("取消"))
        assertEquals(1, transport.calls.size)
        assertTrue(Thread.interrupted())
    }

    @Test
    fun googleInterruptedRetryDoesNotCallFallbackEndpoints() {
        val transport = FakeTransport { _, _, _ -> TranslateHttpResponse(500, "temporary") }
        val client = TranslateClient(transport, sleeper = { throw InterruptedException("cancelled") })
        try {
            val result = client.translateBatch(listOf("Hello"), googleConfig(), null)
            assertTrue(result is TranslateResult.Failure)
            assertTrue((result as TranslateResult.Failure).message.contains("取消"))
            assertEquals("取消后只允许已经失败的主端点请求", 1, transport.calls.size)
            assertTrue(transport.calls.single().contains("translate.googleapis.com"))
            assertTrue(Thread.currentThread().isInterrupted)
        } finally {
            Thread.interrupted()
        }
    }

    // ---------- Google 多 q ----------

    @Test
    fun googleMultiQ_oneRequestForBatch() {
        val transport = FakeTransport(googleHandler())
        val client = TranslateClient(transport, sleeper = {})
        val texts = listOf("Hello world", "Good morning", "How are you?")
        val res = client.translateBatch(texts, googleConfig(), null)
        assertTrue(res is TranslateResult.Success)
        assertEquals(listOf("译：Hello world", "译：Good morning", "译：How are you?"), (res as TranslateResult.Success).translations)
        assertEquals("3 条应合并为 1 个多 q 请求", 1, transport.calls.size)
        assertEquals(texts, qParams(transport.calls.single()))
    }

    @Test
    fun googleMultiQ_splitsOnUrlLength() {
        val transport = FakeTransport(googleHandler())
        val client = TranslateClient(transport, sleeper = {})
        val texts = List(30) { i -> "word-$i-" + "x".repeat(300) }
        val res = client.translateBatch(texts, googleConfig(), null)
        assertTrue(res is TranslateResult.Success)
        assertEquals(texts.map { "译：$it" }, (res as TranslateResult.Success).translations)
        assertTrue("URL 超限应拆成多包", transport.calls.size >= 2)
        transport.calls.forEach { assertTrue("单包 URL 不超过 6000 字符：${it.length}", it.length <= 6000) }
        assertEquals(texts, transport.calls.flatMap { qParams(it) })
    }

    @Test
    fun googleMultiQ_fallsBackToSinglesOnMalformedMulti() {
        val transport = FakeTransport { url, _, _ ->
            val qs = qParams(url)
            if (qs.size > 1) {
                // 服务端把多 q 拼成了一条：组数与条数不一致。
                TranslateHttpResponse(200, gtxMultiResponse(listOf("全部拼在一起"), qs))
            } else {
                TranslateHttpResponse(200, gtxSingleResponse("译：${qs.single()}", qs.single()))
            }
        }
        val client = TranslateClient(transport, sleeper = {})
        val res = client.translateBatch(listOf("Alpha", "Beta", "Gamma"), googleConfig(), null)
        assertTrue(res is TranslateResult.Success)
        assertEquals(listOf("译：Alpha", "译：Beta", "译：Gamma"), (res as TranslateResult.Success).translations)
        // gtx 多 q 1 次 + clients5 多 q 1 次（同样结构不符）+ 逐条 3 次。
        assertEquals(5, transport.calls.size)
    }

    @Test
    fun googleMultiQ_fallsBackToClients5MultiOnGtx500() {
        val transport = FakeTransport { url, _, _ ->
            if (url.contains("translate.googleapis.com")) {
                TranslateHttpResponse(500, "boom")
            } else {
                val qs = qParams(url)
                TranslateHttpResponse(200, clients5MultiResponse(qs.map { "译：$it" }))
            }
        }
        val client = TranslateClient(transport, sleeper = {})
        val res = client.translateBatch(listOf("Hello", "World"), googleConfig(), null)
        assertTrue(res is TranslateResult.Success)
        assertEquals(listOf("译：Hello", "译：World"), (res as TranslateResult.Success).translations)
        assertEquals("5xx 应重试 2 次，共 3 次", 3, transport.calls.count { it.contains("translate.googleapis.com") })
        assertEquals(1, transport.calls.count { it.contains("clients5.google.com") })
    }

    @Test
    fun parseGoogleGtxMulti_splitsSegments() {
        // 多 q 的 gtx 响应：root[0] 每组对应一条原文，组内多段拼接。
        // 第 1 条原文有 2 段，第 2 条 1 段。
        val body = "[[[[\"你好\",\"Hello\",null,null,1],[\"世界\",\"World\",null,null,1]],[[\"早上好\",\"Good morning\",null,null,1]]],null,\"en\"]"
        assertEquals(listOf("你好世界", "早上好"), TranslateClient.parseGoogleGtxMulti(body, 2))
        // 组数与条数不一致 → null，调用方回退逐条。
        assertEquals(null, TranslateClient.parseGoogleGtxMulti(body, 3))
        assertEquals(null, TranslateClient.parseGoogleGtxMulti("not-json", 1))
    }

    @Test
    fun parseGoogleClients5Multi_splitsItems() {
        val body = "[[\"你好世界\",\"en\"],[\"早上好\",\"en\"]]"
        assertEquals(listOf("你好世界", "早上好"), TranslateClient.parseGoogleClients5Multi(body, 2))
        assertEquals(null, TranslateClient.parseGoogleClients5Multi(body, 3))
    }

    @Test
    fun googleSingle_keptAsFallback() {
        val transport = FakeTransport { url, _, _ ->
            if (url.contains("translate.googleapis.com")) TranslateHttpResponse(500, "boom")
            else TranslateHttpResponse(200, "[[\"你好世界\",\"en\"]]")
        }
        val client = TranslateClient(transport, sleeper = {})
        val res = client.translateGoogleSingle("Hello world", TranslateTargetLang.ZH_CN)
        assertTrue(res is TranslateResult.Success)
        assertEquals(listOf("你好世界"), (res as TranslateResult.Success).translations)
    }

    // ---------- Google 429：主端点限流时回退备用端点，双端失败才熔断 ----------

    @Test
    fun googleMultiQ_primary429_fallsBackToClients5Success() {
        val transport = FakeTransport { url, _, _ ->
            if (url.contains("translate.googleapis.com")) {
                TranslateHttpResponse(429, "rate limited")
            } else {
                TranslateHttpResponse(200, clients5MultiResponse(qParams(url).map { "译：$it" }))
            }
        }
        val client = TranslateClient(transport, sleeper = {})
        val texts = listOf("Hello", "World")
        val res = client.translateBatch(texts, googleConfig(), null)
        assertTrue("主端点 429 应回退备用端点并成功", res is TranslateResult.Success)
        assertEquals(listOf("译：Hello", "译：World"), (res as TranslateResult.Success).translations)
        assertEquals("主端点仅 1 次（429 不重试）", 1, transport.calls.count { it.contains("translate.googleapis.com") })
        assertEquals("备用端点 1 次且成功", 1, transport.calls.count { it.contains("clients5.google.com") })
    }

    @Test
    fun googleMultiQ_bothEndpoints429_failureAndCircuit() {
        val transport = FakeTransport { _, _, _ -> TranslateHttpResponse(429, "rate limited") }
        val client = TranslateClient(transport, sleeper = {})
        val first = client.translateBatch(listOf("Alpha", "Beta"), googleConfig(), null)
        assertTrue("双端点都 429 应整体失败", first is TranslateResult.Failure)
        assertTrue((first as TranslateResult.Failure).message.contains("429"))
        assertEquals("主端点 1 次 + 备用端点 1 次", 1, transport.calls.count { it.contains("translate.googleapis.com") })
        assertEquals(1, transport.calls.count { it.contains("clients5.google.com") })
        val before = transport.calls.size
        val second = client.translateBatch(listOf("Gamma", "Delta"), googleConfig(), null)
        assertTrue(second is TranslateResult.Failure)
        assertTrue((second as TranslateResult.Failure).message.contains("已暂停本页剩余请求"))
        assertEquals("熔断后本页剩余请求不再发出", before, transport.calls.size)
    }

    @Test
    fun googleSingle_primary429_fallsBackToClients5Success() {
        val transport = FakeTransport { url, _, _ ->
            if (url.contains("translate.googleapis.com")) {
                TranslateHttpResponse(429, "rate limited")
            } else {
                TranslateHttpResponse(200, "[[\"你好世界\",\"en\"]]")
            }
        }
        val client = TranslateClient(transport, sleeper = {})
        val res = client.translateGoogleSingle("Hello world", TranslateTargetLang.ZH_CN)
        assertTrue(res is TranslateResult.Success)
        assertEquals(listOf("你好世界"), (res as TranslateResult.Success).translations)
        assertEquals(2, transport.calls.size)
    }

    @Test
    fun googleSingle_bothEndpoints429_failureAndCircuit() {
        val transport = FakeTransport { _, _, _ -> TranslateHttpResponse(429, "rate limited") }
        val client = TranslateClient(transport, sleeper = {})
        val first = client.translateGoogleSingle("Hello", TranslateTargetLang.ZH_CN)
        assertTrue(first is TranslateResult.Failure)
        assertTrue((first as TranslateResult.Failure).message.contains("429"))
        assertEquals(1, transport.calls.count { it.contains("translate.googleapis.com") })
        assertEquals(1, transport.calls.count { it.contains("clients5.google.com") })
        val before = transport.calls.size
        val second = client.translateGoogleSingle("World", TranslateTargetLang.ZH_CN)
        assertTrue(second is TranslateResult.Failure)
        assertTrue((second as TranslateResult.Failure).message.contains("已暂停本页剩余请求"))
        assertEquals("熔断后不再发请求", before, transport.calls.size)
    }

    @Test
    fun google_primaryQuota429_keepsImmediateCircuitBreak() {
        val transport = FakeTransport { url, _, _ ->
            if (url.contains("translate.googleapis.com")) {
                TranslateHttpResponse(429, "YOU USED ALL AVAILABLE FREE TRANSLATIONS FOR TODAY. RATE LIMIT EXCEEDED.")
            } else {
                TranslateHttpResponse(200, clients5MultiResponse(qParams(url).map { "译：$it" }))
            }
        }
        val client = TranslateClient(transport, sleeper = {})
        val res = client.translateBatch(listOf("Hello"), googleConfig(), null)
        assertTrue(res is TranslateResult.Failure)
        assertTrue((res as TranslateResult.Failure).message.contains("今日免费额度已用完"))
        assertEquals("额度类 429 保持原语义：仅主端点 1 次，不再试备用", 1, transport.calls.size)
    }

    @Test
    fun google_primary500_clients5429_reports429NotCircuit() {
        val transport = FakeTransport { url, _, _ ->
            if (url.contains("translate.googleapis.com")) {
                TranslateHttpResponse(500, "boom")
            } else {
                TranslateHttpResponse(429, "rate limited")
            }
        }
        val client = TranslateClient(transport, sleeper = {})
        val res = client.translateGoogleSingle("Hello", TranslateTargetLang.ZH_CN)
        assertTrue(res is TranslateResult.Failure)
        val msg = (res as TranslateResult.Failure).message
        assertTrue("应上报真实的 429 而非通用熔断文案", msg.contains("429"))
        assertFalse(msg.contains("请求过于频繁，已暂停本页剩余请求，请稍后再试"))
        assertEquals("主端点 500 重试共 3 次", 3, transport.calls.count { it.contains("translate.googleapis.com") })
        assertEquals(1, transport.calls.count { it.contains("clients5.google.com") })
        val before = transport.calls.size
        client.translateGoogleSingle("World", TranslateTargetLang.ZH_CN)
        assertEquals("双端失败已熔断，后续零请求", before, transport.calls.size)
    }

    // ---------- MyMemory 并发 / 失败隔离 / 截断 / 额度 ----------

    @Test
    fun myMemory_parallelismBoundedByFour() {
        val transport = FakeTransport { url, _, _ ->
            Thread.sleep(60)
            val q = qParams(url).firstOrNull().orEmpty()
            TranslateHttpResponse(200, myMemoryResponse("译：$q"))
        }
        val client = TranslateClient(transport, sleeper = {})
        val texts = List(8) { "text-$it" }
        val res = client.translateBatch(texts, myMemoryConfig(), null)
        assertTrue(res is TranslateResult.Success)
        assertEquals(texts.map { "译：$it" }, (res as TranslateResult.Success).translations)
        assertEquals("8 条应 4 并发", 4, transport.maxInFlight.get())
    }

    @Test
    fun myMemory_concurrencyHonorsUserSetting() {
        val transport = FakeTransport { url, _, _ ->
            Thread.sleep(60)
            val q = qParams(url).firstOrNull().orEmpty()
            TranslateHttpResponse(200, myMemoryResponse("译：$q"))
        }
        val client = TranslateClient(transport, sleeper = {})
        val res = client.translateBatch(
            List(8) { "text-$it" },
            myMemoryConfig().copy(concurrency = 2),
            null,
        )
        assertTrue(res is TranslateResult.Success)
        assertEquals("2 路设置应限制并发", 2, transport.maxInFlight.get())
    }

    @Test
    fun fallbackToMyMemoryWhenGoogleFails() {
        val transport = FakeTransport { url, _, _ ->
            when {
                url.contains("translate.googleapis.com") || url.contains("clients5.google.com") ->
                    TranslateHttpResponse(500, "google down")
                url.contains("mymemory.translated.net") -> {
                    val q = qParams(url).firstOrNull().orEmpty()
                    TranslateHttpResponse(200, myMemoryResponse("备用：$q"))
                }
                else -> TranslateHttpResponse(404, "unknown")
            }
        }
        val client = TranslateClient(transport, sleeper = {})
        val cfg = googleConfig().copy(fallbackEngineIds = listOf(FreeTranslateEngine.MYMEMORY.id))
        val res = client.translateBatch(listOf("Hello", "World"), cfg, null)
        assertTrue("主引擎失败后应使用备用免费引擎", res is TranslateResult.Success)
        assertEquals(
            listOf("备用：Hello", "备用：World"),
            (res as TranslateResult.Success).translations,
        )
        assertTrue("确实访问了备用引擎", transport.calls.any { it.contains("mymemory") })
    }

    @Test
    fun unconfiguredAiFallbackIsNeverCalled() {
        val transport = FakeTransport { url, _, _ ->
            if (url.contains("mymemory")) TranslateHttpResponse(200, myMemoryResponse("no"))
            else TranslateHttpResponse(500, "down")
        }
        val client = TranslateClient(transport, sleeper = {})
        val cfg = googleConfig().copy(fallbackEngineIds = listOf("ai_deepseek"))
        val res = client.translateBatch(listOf("Hello"), cfg, null, keyProvider = { null })
        assertTrue(res is TranslateResult.Failure)
        assertTrue("未配置 Key 的 AI 不应被调用", transport.calls.none { it.contains("deepseek") })
    }

    @Test
    fun cancellationStopsFallbackChain() {
        val transport = FakeTransport { url, _, _ ->
            if (url.contains("mymemory")) TranslateHttpResponse(200, myMemoryResponse("should-not-run"))
            else TranslateHttpResponse(500, "down")
        }
        val client = TranslateClient(transport, sleeper = { throw InterruptedException("cancelled") })
        val cfg = googleConfig().copy(fallbackEngineIds = listOf(FreeTranslateEngine.MYMEMORY.id))
        val res = client.translateBatch(listOf("Hello"), cfg, null)
        try {
            assertTrue(res is TranslateResult.Failure)
            assertTrue((res as TranslateResult.Failure).message.contains("取消"))
            assertTrue("取消后不得继续调用备用供应商", transport.calls.none { it.contains("mymemory") })
        } finally {
            Thread.interrupted()
        }
    }

    @Test
    fun configuredAiFallbackUsesProvidedKey() {
        val provider = AiProviderConfig("fake_ai", "Fake AI", "https://fake.test/v1", "fake-model")
        val transport = FakeTransport { url, _, _ ->
            when {
                url.contains("fake.test") -> {
                    val content = JSONArray().put("AI：Hello").toString()
                    val resp = JSONObject().put(
                        "choices",
                        JSONArray().put(JSONObject().put("message", JSONObject().put("content", content))),
                    )
                    TranslateHttpResponse(200, resp.toString())
                }
                else -> TranslateHttpResponse(500, "google down")
            }
        }
        val client = TranslateClient(transport, sleeper = {})
        val cfg = googleConfig().copy(
            fallbackEngineIds = listOf(provider.id),
            providers = listOf(provider),
            configuredKeyIds = setOf(provider.id),
        )
        val res = client.translateBatch(listOf("Hello"), cfg, null, keyProvider = { "sk-test" })
        assertTrue(res is TranslateResult.Success)
        assertEquals(listOf("AI：Hello"), (res as TranslateResult.Success).translations)
    }

    @Test
    fun myMemory_failureIsolation() {
        val transport = FakeTransport { url, _, _ ->
            val q = qParams(url).firstOrNull().orEmpty()
            if (q == "bad-one") TranslateHttpResponse(500, "boom")
            else TranslateHttpResponse(200, myMemoryResponse("译：$q"))
        }
        val client = TranslateClient(transport, sleeper = {})
        val res = client.translateBatch(listOf("good-1", "bad-one", "good-2"), myMemoryConfig(), null)
        assertTrue("批内单条失败只记失败项，不丢整批", res is TranslateResult.Success)
        assertEquals(listOf("译：good-1", "", "译：good-2"), (res as TranslateResult.Success).translations)
    }

    @Test
    fun myMemory_allFailReturnsFailure() {
        val transport = FakeTransport { _, _, _ -> TranslateHttpResponse(500, "boom") }
        val client = TranslateClient(transport, sleeper = {})
        val res = client.translateBatch(listOf("a", "b"), myMemoryConfig(), null)
        assertTrue(res is TranslateResult.Failure)
    }

    @Test
    fun myMemory_byteTruncation() {
        // 中文 500 字约 1500 字节，必须按字节截到 500 以内。
        val longZh = "中".repeat(600)
        val truncated = TranslateClient.truncateToUtf8Bytes(longZh, 500)
        assertEquals(166, truncated.length)
        assertEquals(498, truncated.toByteArray(Charsets.UTF_8).size)
        // emoji 为 4 字节代理对，不拆散、不产生替换字符。
        val emoji = "😀".repeat(200)
        val truncatedEmoji = TranslateClient.truncateToUtf8Bytes(emoji, 500)
        assertEquals(125, truncatedEmoji.codePointCount(0, truncatedEmoji.length))
        assertEquals(500, truncatedEmoji.toByteArray(Charsets.UTF_8).size)
        assertFalse(truncatedEmoji.contains('�'))
        assertEquals("短文本原样返回", "Hello", TranslateClient.truncateToUtf8Bytes("Hello", 500))

        // 真实请求里的 q 参数也不超过 500 字节。
        val transport = FakeTransport(myMemoryHandler())
        val client = TranslateClient(transport, sleeper = {})
        client.translateBatch(listOf(longZh), myMemoryConfig(), null)
        val sentQ = qParams(transport.calls.single()).single()
        assertTrue(sentQ.toByteArray(Charsets.UTF_8).size <= 500)
    }

    @Test
    fun myMemory_quotaMessageOn429AndCircuitBreaks() {
        val transport = FakeTransport { _, _, _ ->
            TranslateHttpResponse(
                429,
                """{"responseStatus":429,"responseData":{"translatedText":"MYMEMORY WARNING: YOU USED ALL AVAILABLE FREE TRANSLATIONS FOR TODAY. NEXT DAY."}}""",
            )
        }
        val client = TranslateClient(transport, sleeper = {})
        val first = client.translateBatch(listOf("a", "b"), myMemoryConfig(), null)
        assertTrue(first is TranslateResult.Failure)
        assertTrue((first as TranslateResult.Failure).message.contains("今日免费额度已用完"))
        val callsAfterFirst = transport.calls.size
        val second = client.translateBatch(listOf("c", "d"), myMemoryConfig(), null)
        assertTrue(second is TranslateResult.Failure)
        assertTrue((second as TranslateResult.Failure).message.contains("今日免费额度已用完"))
        assertEquals("429 熔断后本页剩余请求不再发出", callsAfterFirst, transport.calls.size)
    }

    @Test
    fun myMemory_quotaWarningIn200Body() {
        val transport = FakeTransport { _, _, _ ->
            TranslateHttpResponse(
                200,
                myMemoryResponse("MYMEMORY WARNING: YOU USED ALL AVAILABLE FREE TRANSLATIONS FOR TODAY."),
            )
        }
        val client = TranslateClient(transport, sleeper = {})
        val res = client.translateBatch(listOf("hello"), myMemoryConfig(), null)
        assertTrue(res is TranslateResult.Failure)
        assertTrue((res as TranslateResult.Failure).message.contains("今日免费额度已用完"))
    }

    @Test
    fun myMemory_deEmailAppended() {
        val transport = FakeTransport(myMemoryHandler())
        val client = TranslateClient(transport, sleeper = {})
        client.translateBatch(listOf("hello"), myMemoryConfig("user@example.com"), null)
        assertTrue(transport.calls.single().contains("de=user%40example.com"))
        val transport2 = FakeTransport(myMemoryHandler())
        val client2 = TranslateClient(transport2, sleeper = {})
        client2.translateBatch(listOf("hello"), myMemoryConfig(), null)
        assertFalse(transport2.calls.single().contains("de="))
    }

    @Test
    fun myMemory_partialFailureNotCached() {
        val failCount = AtomicInteger(0)
        val transport = FakeTransport { url, _, _ ->
            val q = qParams(url).firstOrNull().orEmpty()
            // "B" 的前 3 次尝试（含 2 次重试）都失败，第 4 次才成功。
            if (q == "B" && failCount.getAndIncrement() < 3) {
                TranslateHttpResponse(500, "boom")
            } else {
                TranslateHttpResponse(200, myMemoryResponse("译：$q"))
            }
        }
        val client = TranslateClient(transport, sleeper = {})
        val first = client.translateBatch(listOf("A", "B"), myMemoryConfig(), null)
        assertEquals(listOf("译：A", ""), (first as TranslateResult.Success).translations)
        val second = client.translateBatch(listOf("A", "B"), myMemoryConfig(), null)
        assertEquals("失败项不进缓存，第二批应重新请求并成功", listOf("译：A", "译：B"), (second as TranslateResult.Success).translations)
    }

    // ---------- 重试 / 缓存 ----------

    @Test
    fun retry_timeoutThenSuccess() {
        val attempts = AtomicInteger(0)
        val transport = FakeTransport { _, _, _ ->
            if (attempts.getAndIncrement() < 2) throw SocketTimeoutException("timed out")
            TranslateHttpResponse(200, gtxSingleResponse("你好世界", "Hello world"))
        }
        val client = TranslateClient(transport, sleeper = {})
        val res = client.translateGoogleSingle("Hello world", TranslateTargetLang.ZH_CN)
        assertTrue(res is TranslateResult.Success)
        assertEquals("超时重试 2 次，共 3 次尝试", 3, attempts.get())
    }

    @Test
    fun retry_noRetryOn400() {
        val transport = FakeTransport { url, _, _ ->
            TranslateHttpResponse(400, "bad request")
        }
        val client = TranslateClient(transport, sleeper = {})
        val res = client.translateGoogleSingle("Hello", TranslateTargetLang.ZH_CN)
        assertTrue(res is TranslateResult.Failure)
        assertEquals("400 不重试，主端点只请求 1 次", 1, transport.calls.count { it.contains("translate.googleapis.com") })
    }

    @Test
    fun cacheHit_makesNoRequest() {
        val transport = FakeTransport(googleHandler())
        val client = TranslateClient(transport, sleeper = {})
        val texts = listOf("Hello", "World")
        client.translateBatch(texts, googleConfig(), null)
        assertEquals(1, transport.calls.size)
        val again = client.translateBatch(texts, googleConfig(), null)
        assertEquals(listOf("译：Hello", "译：World"), (again as TranslateResult.Success).translations)
        assertEquals("缓存命中不发请求", 1, transport.calls.size)
    }

    // ---------- Anthropic 动态 max_tokens / 拆批 ----------

    private fun anthropicHandler(): (String, String, String?) -> TranslateHttpResponse = { _, _, body ->
        val payload = JSONObject(body.orEmpty())
            .getJSONArray("messages").getJSONObject(0).getString("content")
        val inputs = JSONArray(payload)
        val out = JSONArray()
        for (i in 0 until inputs.length()) out.put("译：${inputs.optString(i)}")
        val resp = JSONObject()
            .put("content", JSONArray().put(JSONObject().put("text", out.toString())))
        TranslateHttpResponse(200, resp.toString())
    }

    private fun claudeProvider() = AiProviderConfig(
        id = "ai_claude",
        name = "Claude",
        baseUrl = "https://api.anthropic.com/v1",
        model = "claude-3-5-haiku-latest",
        protocol = TranslateProtocol.ANTHROPIC,
    )

    @Test
    fun anthropic_smallBatchKeeps2048() {
        val transport = FakeTransport(anthropicHandler())
        val client = TranslateClient(transport, sleeper = {})
        val res = client.translateWithAi(listOf("Hello"), claudeProvider(), "sk-test", TranslateTargetLang.ZH_CN)
        assertTrue(res is TranslateResult.Success)
        assertEquals(listOf("译：Hello"), (res as TranslateResult.Success).translations)
        assertTrue(transport.bodies.single().orEmpty().contains("\"max_tokens\":2048"))
    }

    @Test
    fun anthropic_largeBatchSplitsAndRaisesMaxTokens() {
        val transport = FakeTransport(anthropicHandler())
        val client = TranslateClient(transport, sleeper = {})
        val texts = List(12) { "x".repeat(500) }
        val res = client.translateWithAi(texts, claudeProvider(), "sk-test", TranslateTargetLang.ZH_CN)
        assertTrue(res is TranslateResult.Success)
        assertEquals(texts.map { "译：$it" }, (res as TranslateResult.Success).translations)
        assertEquals("6000 字符按 4000 拆成 2 批", 2, transport.bodies.size)
        assertTrue("首批 4000 字符 → 4000*2+512=8512，封顶 8192", transport.bodies[0].orEmpty().contains("\"max_tokens\":8192"))
        assertTrue("第二批 2000 字符 → 2000*2+512=4512", transport.bodies[1].orEmpty().contains("\"max_tokens\":4512"))
    }
}
