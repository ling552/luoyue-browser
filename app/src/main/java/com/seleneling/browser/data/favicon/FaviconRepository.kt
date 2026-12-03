package com.seleneling.browser.data.favicon

import android.content.Context
import android.graphics.BitmapFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class FaviconImageInfo(val width: Int, val height: Int)

data class FaviconTransportResponse(
    val status: Int,
    val body: ByteArray? = null,
    val location: String? = null,
    val contentType: String? = null,
    /** transport 读到超过上限时可置 true；仓库会把该次下载当作失败。 */
    val truncated: Boolean = false,
)

/** 可注入的网络层，单测用本地 fake，绝不访问真实网络。 */
fun interface FaviconTransport {
    suspend fun request(url: String, maxBytes: Int): FaviconTransportResponse
}

/**
 * 站点 favicon 的抓取与正负缓存。
 *
 * - 只请求书签 URL 自己的 http/https 站点；声明图标与重定向都限制同站，且 https 不降级；
 * - 不带 cookie/认证头，抓取地址一律去掉 query/fragment；
 * - 页面 HTML 与图标下载都有字节上限、超时、请求数/并发上限；
 * - 解码前用 [BitmapFactory.Options.inJustDecodeBounds] 限制边长/总像素；
 * - 内存 + 磁盘正负缓存，磁盘文件带 CRC，损坏/过期自动删除；
 * - 同 URL 并发请求合并为一次。
 */
class FaviconRepository(
    cacheDir: File?,
    pinnedCacheDir: File? = null,
    private val transport: FaviconTransport = HttpFaviconTransport(),
    private val clock: () -> Long = System::currentTimeMillis,
    private val imageInspector: (ByteArray) -> FaviconImageInfo? = ::inspectImage,
    private val positiveTtlMs: Long = 7L * 24 * 60 * 60 * 1000,
    private val negativeTtlMs: Long = 60L * 60 * 1000,
    private val maxDownloadBytes: Int = 512 * 1024,
    private val maxHtmlBytes: Int = 256 * 1024,
    private val maxIconEdge: Int = 512,
    private val maxIconPixels: Long = 512L * 512L,
    private val maxMemoryBytes: Int = 2 * 1024 * 1024,
    private val maxMemoryEntries: Int = 64,
    private val maxRequestsPerLoad: Int = 8,
    private val maxRedirects: Int = 2,
    private val maxDeclaredIcons: Int = 3,
    concurrency: Int = 4,
    ioDispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO,
) {
    private data class MemoryEntry(val storedAt: Long, val bytes: ByteArray?, val expiresAt: Long)

    private val disk = FaviconDiskCache(cacheDir)
    private val pinned = PinnedFaviconCache(pinnedCacheDir)
    private val memory = LinkedHashMap<String, MemoryEntry>()
    private val memoryLock = Any()
    private val cacheMutex = Mutex()
    private val inFlight = HashMap<String, kotlinx.coroutines.Deferred<ByteArray?>>()
    private val io = ioDispatcher
    private val scope = CoroutineScope(SupervisorJob() + io)
    private val permits = Semaphore(concurrency.coerceAtLeast(1))

    suspend fun load(pageUrl: String, permanent: Boolean = false): ByteArray? {
        val normalized = FaviconUrls.normalizeHttpUrl(pageUrl) ?: return null
        val key = FaviconUrls.pageOrigin(normalized) ?: normalized

        if (permanent) {
            val pinnedBytes = withContext(io) { pinned.read(key) }
            if (pinnedBytes != null) {
                if (validImage(pinnedBytes)) return pinnedBytes
                withContext(io) { pinned.delete(key) }
            }
        }

        val memoryHit = cacheMutex.withLock { memoryEntry(key, clock()) }
        if (memoryHit != null) {
            memoryHit.bytes?.let { bytes -> if (permanent) withContext(io) { pinned.write(key, bytes) } }
            return memoryHit.bytes
        }

        val deferred = cacheMutex.withLock {
            memoryEntry(key, clock())?.let { return@withLock null }
            inFlight[key] ?: scope.async { fetchAndCache(normalized, key) }.also { inFlight[key] = it }
        }
        if (deferred == null) {
            val cached = cacheMutex.withLock { memoryEntry(key, clock())?.bytes }
            if (permanent && cached != null) withContext(io) { pinned.write(key, cached) }
            return cached
        }
        return try {
            deferred.await()?.also { bytes -> if (permanent) withContext(io) { pinned.write(key, bytes) } }
        } finally {
            cacheMutex.withLock {
                if (inFlight[key] === deferred) inFlight.remove(key)
            }
        }
    }

    private suspend fun fetchAndCache(pageUrl: String, key: String): ByteArray? {
        val now = clock()
        val diskHit = withContext(io) { disk.read(key) }
        if (diskHit != null && !expired(diskHit, now)) {
            if (diskHit.bytes == null) {
                putMemory(key, diskHit.storedAt, null, now)
                return null
            }
            if (validImage(diskHit.bytes)) {
                putMemory(key, diskHit.storedAt, diskHit.bytes, now)
                return diskHit.bytes
            }
            withContext(io) { disk.delete(key) }
        } else if (diskHit != null) {
            withContext(io) { disk.delete(key) }
        }

        val bytes = downloadBestIcon(pageUrl)
        val fetchedAt = clock()
        if (bytes != null && validImage(bytes)) {
            putMemory(key, fetchedAt, bytes, fetchedAt)
            withContext(io) { disk.write(key, fetchedAt, bytes) }
            return bytes
        }
        putMemory(key, fetchedAt, null, fetchedAt)
        withContext(io) { disk.write(key, fetchedAt, null) }
        return null
    }

    private suspend fun downloadBestIcon(pageUrl: String): ByteArray? {
        val budget = RequestBudget(maxRequestsPerLoad)
        val htmlUrl = FaviconUrls.pageOrigin(pageUrl) ?: pageUrl
        val html = fetchFollowingSameSite(htmlUrl, maxHtmlBytes, budget)
        val candidates = FaviconHtml.iconCandidates(htmlUrl, html?.toString(Charsets.UTF_8) ?: "", maxDeclaredIcons)
        for (candidate in candidates) {
            if (budget.remaining <= 0) break
            val response = fetchFollowingSameSite(candidate, maxDownloadBytes, budget) ?: continue
            if (validImage(response)) return response
        }
        return null
    }

    /** 只跟随同站重定向；跨站或 https→http 直接停止，避免把请求泄露给第三方。 */
    private suspend fun fetchFollowingSameSite(start: String, maxBytes: Int, budget: RequestBudget): ByteArray? {
        var current = FaviconUrls.normalizeHttpUrl(start) ?: return null
        var redirects = 0
        while (budget.remaining > 0) {
            if (!FaviconUrls.isSameSite(start, current)) return null
            if (isHttps(start) && !isHttps(current)) return null
            budget.remaining--
            val response = runCatching {
                permits.withPermit { transport.request(current, maxBytes) }
            }.getOrNull() ?: return null
            if (response.truncated) return null
            if (response.status in 300..399) {
                if (redirects >= maxRedirects) return null
                val location = response.location ?: return null
                val next = FaviconUrls.resolveIconUrl(current, location) ?: return null
                if (!FaviconUrls.isSameSite(start, next)) return null
                if (isHttps(current) && !isHttps(next)) return null
                current = next
                redirects++
                continue
            }
            if (response.status !in 200..299) return null
            val body = response.body ?: return null
            if (body.isEmpty() || body.size > maxBytes) return null
            return body
        }
        return null
    }

    private fun validImage(bytes: ByteArray): Boolean {
        if (bytes.isEmpty() || bytes.size > maxDownloadBytes) return false
        val info = runCatching { imageInspector(bytes) }.getOrNull() ?: return false
        return faviconImageWithinLimits(info.width, info.height, maxIconEdge, maxIconPixels)
    }

    private fun isHttps(url: String): Boolean = url.startsWith("https://", ignoreCase = true)

    private fun expired(record: FaviconCacheRecord, now: Long): Boolean {
        val ttl = if (record.bytes == null) negativeTtlMs else positiveTtlMs
        return now - record.storedAt >= ttl || record.storedAt > now + 60_000
    }

    private fun memoryEntry(key: String, now: Long): MemoryEntry? = synchronized(memoryLock) {
        val entry = memory[key] ?: return@synchronized null
        if (now >= entry.expiresAt || now < entry.storedAt - 60_000) {
            memory.remove(key)
            return@synchronized null
        }
        memory.remove(key)
        memory[key] = entry // LRU 触碰
        entry
    }

    private fun putMemory(key: String, storedAt: Long, bytes: ByteArray?, now: Long) = synchronized(memoryLock) {
        val ttl = if (bytes == null) negativeTtlMs else positiveTtlMs
        memory[key] = MemoryEntry(storedAt, bytes, storedAt + ttl)
        trimMemory()
    }

    private fun trimMemory() {
        var total = memory.values.sumOf { it.bytes?.size ?: 0 }
        while ((total > maxMemoryBytes || memory.size > maxMemoryEntries) && memory.isNotEmpty()) {
            val eldest = memory.keys.first()
            total -= memory.remove(eldest)?.bytes?.size ?: 0
        }
    }

    private class RequestBudget(var remaining: Int)

    companion object {
        @Volatile private var shared: FaviconRepository? = null

        fun from(context: Context): FaviconRepository = shared ?: synchronized(this) {
            val app = context.applicationContext
            shared ?: FaviconRepository(
                cacheDir = File(app.cacheDir, "favicons"),
                pinnedCacheDir = File(app.filesDir, "favicons-pinned"),
            ).also { shared = it }
        }

        internal fun resetSharedForTests() {
            shared = null
        }
    }
}

/** 生产图片检查：只读边界，不解码像素；开销小，可在 IO 线程做。 */
private fun inspectImage(bytes: ByteArray): FaviconImageInfo? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    return try {
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (options.outWidth <= 0 || options.outHeight <= 0) null
        else FaviconImageInfo(options.outWidth, options.outHeight)
    } catch (_: Exception) {
        null
    } catch (_: OutOfMemoryError) {
        null
    }
}

/**
 * 简单 HTTP transport：不自动跟随重定向，cookie 交给调用方策略（本类不设置）。
 * 读取 maxBytes+1 判断截断，防止服务器声明长度造假或无限响应。
 */
private class HttpFaviconTransport : FaviconTransport {
    override suspend fun request(url: String, maxBytes: Int): FaviconTransportResponse = withContext(Dispatchers.IO) {
        val safe = FaviconUrls.normalizeHttpUrl(url) ?: return@withContext FaviconTransportResponse(0)
        val connection = URL(safe).openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.useCaches = false
            connection.setRequestProperty("User-Agent", "LuoyueBrowser/0.2.9 favicon")
            connection.setRequestProperty("Accept", "image/png,image/jpeg,image/webp,image/*;q=0.8,text/html;q=0.6")
            val status = connection.responseCode
            val location = connection.getHeaderField("Location")
            val contentType = connection.contentType
            if (status !in 200..299) return@withContext FaviconTransportResponse(status, location = location, contentType = contentType)
            val input = connection.inputStream
            val out = ByteArrayOutputStream(minOf(maxBytes, 16 * 1024))
            val buffer = ByteArray(8 * 1024)
            var total = 0
            input.use {
                while (true) {
                    val read = it.read(buffer)
                    if (read <= 0) break
                    total += read
                    if (total > maxBytes) {
                        return@withContext FaviconTransportResponse(status, location = location, contentType = contentType, truncated = true)
                    }
                    out.write(buffer, 0, read)
                }
            }
            FaviconTransportResponse(status, out.toByteArray(), location, contentType)
        } catch (_: Exception) {
            FaviconTransportResponse(0)
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 5_000
        const val READ_TIMEOUT_MS = 5_000
    }
}
