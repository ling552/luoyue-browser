package com.seleneling.browser.preview

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.ThreadFactory
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * 视频无 poster 时，抽取 http(s) mp4/webm 的第一帧。
 * [MediaMetadataRetriever.setDataSource] / [MediaMetadataRetriever.getFrameAtTime] 会阻塞，
 * 一律放到专用守护线程执行；[grab] 在 [timeoutMs] 到期时立即返回，不等待本地调用结束。
 * Cookie 仅在非隐身时附带。
 */
object VideoFrameExtractor {

    private val threadNo = AtomicInteger(0)
    private val threadFactory = ThreadFactory { r ->
        Thread(r, "luoyue-video-frame-${threadNo.incrementAndGet()}").apply { isDaemon = true }
    }

    internal val executor: ExecutorService = Executors.newFixedThreadPool(2, threadFactory)

    fun headers(userAgent: String?, cookie: String?, incognito: Boolean): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        if (!userAgent.isNullOrBlank()) out["User-Agent"] = userAgent
        if (!incognito && !cookie.isNullOrBlank()) out["Cookie"] = cookie
        return out
    }

    fun scaleBitmap(src: Bitmap, maxW: Int, maxH: Int): Bitmap {
        if (src.width <= 0 || src.height <= 0) return src
        val s = minOf(maxW.toFloat() / src.width, maxH.toFloat() / src.height, 1f)
        if (s >= 1f) return src
        val w = (src.width * s).toInt().coerceAtLeast(1)
        val h = (src.height * s).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(src, w, h, true)
    }

    fun extractFrame(url: String, headers: Map<String, String>, maxW: Int, maxH: Int): Bitmap? {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(url, headers)
            val frame = retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return null
            return scaleBitmap(frame, maxW.coerceAtLeast(1), maxH.coerceAtLeast(1))
        } finally {
            // 只在工作线程上 release，避免与其它线程并发 JNI 崩溃。
            runCatching { retriever.release() }
        }
    }

    /**
     * [extract] 可注入以便单测超时 / 取消 / 线程，不必真的走 MediaMetadataRetriever。
     * 该回调在专用后台线程同步执行，应视为可能长时间阻塞（与原生 retriever 相同）。
     */
    suspend fun grab(
        url: String,
        headers: Map<String, String>,
        maxW: Int = 900,
        maxH: Int = 1200,
        timeoutMs: Long = LongPressPreview.FRAME_TIMEOUT_MS,
        extract: (String, Map<String, String>, Int, Int) -> Bitmap? = { u, h, w, ht -> extractFrame(u, h, w, ht) },
    ): LongPressPreview.FrameResult {
        val abandoned = AtomicBoolean(false)
        val pending = AtomicReference<Bitmap?>(null)
        val deferred = CompletableDeferred<Result<Bitmap?>>()
        val future: Future<*> = executor.submit {
            var bmp: Bitmap? = null
            try {
                bmp = extract(url, headers, maxW, maxH)
                pending.set(bmp)
                if (abandoned.get() || !deferred.complete(Result.success(bmp))) {
                    recycleQuietly(pending.getAndSet(null))
                }
            } catch (t: Throwable) {
                recycleQuietly(pending.getAndSet(null) ?: bmp)
                if (!abandoned.get()) deferred.complete(Result.failure(t))
            }
        }
        try {
            val outcome = withTimeoutOrNull(timeoutMs) { deferred.await() }
            if (outcome == null) {
                abandon(abandoned, future, pending)
                return LongPressPreview.FrameResult.TimedOut
            }
            val bmp = outcome.getOrElse {
                abandon(abandoned, future, pending)
                return LongPressPreview.FrameResult.Failed
            }
            pending.compareAndSet(bmp, null)
            return if (bmp != null) LongPressPreview.FrameResult.FrameReady(bmp)
            else LongPressPreview.FrameResult.Failed
        } catch (e: CancellationException) {
            abandon(abandoned, future, pending)
            throw e
        } catch (_: Exception) {
            abandon(abandoned, future, pending)
            return LongPressPreview.FrameResult.Failed
        }
    }

    private fun abandon(
        abandoned: AtomicBoolean,
        future: Future<*>,
        pending: AtomicReference<Bitmap?>,
    ) {
        abandoned.set(true)
        future.cancel(true)
        recycleQuietly(pending.getAndSet(null))
    }

    private fun recycleQuietly(bmp: Bitmap?) {
        if (bmp != null && !bmp.isRecycled) runCatching { bmp.recycle() }
    }
}
