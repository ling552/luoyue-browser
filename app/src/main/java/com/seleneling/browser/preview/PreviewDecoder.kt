package com.seleneling.browser.preview

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import com.seleneling.browser.contextmenu.DataUris
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer

/**
 * 长按预览图在后台线程降采样解码，避免堵住主线程和菜单弹出。
 * API 28+ 用 [ImageDecoder]：动图（GIF/WebP）得到 [AnimatedImageDrawable]；26–27 只出静态帧。
 */
object PreviewDecoder {
    const val ANIMATED_SDK = 28
    const val PREVIEW_MAX_W = 720
    const val PREVIEW_MAX_H = 960
    private const val CACHE_MAX_KB = 12 * 1024

    data class CachedPreview(
        val bitmap: Bitmap,
        val bytes: Long?,
        val mime: String?,
    )

    private val memoryCache = object : android.util.LruCache<String, CachedPreview>(CACHE_MAX_KB) {
        override fun sizeOf(key: String, value: CachedPreview): Int =
            (value.bitmap.allocationByteCount / 1024).coerceAtLeast(1)
    }

    fun getCached(url: String): CachedPreview? {
        if (url.isBlank()) return null
        val item = memoryCache.get(url) ?: return null
        if (item.bitmap.isRecycled) {
            memoryCache.remove(url)
            return null
        }
        return item
    }

    fun putCached(url: String, bitmap: Bitmap, bytes: Long?, mime: String?) {
        if (url.isBlank() || bitmap.isRecycled) return
        memoryCache.put(url, CachedPreview(bitmap, bytes, mime))
    }

    fun clearCache() {
        memoryCache.evictAll()
    }
    const val MAX_PIXELS = 300 * 2 * 3 // 足够 300dp @xxhdpi 左右

    data class DecodedImage(
        val bitmap: Bitmap? = null,
        val animated: Drawable? = null,
        val mime: String? = null,
    )

    fun usesAnimatedDecoder(sdk: Int): Boolean = sdk >= ANIMATED_SDK

    fun targetSize(srcW: Int, srcH: Int, maxW: Int, maxH: Int): Pair<Int, Int> {
        if (srcW <= 0 || srcH <= 0) return 1 to 1
        val s = minOf(maxW.toFloat() / srcW, maxH.toFloat() / srcH, 1f)
        return (srcW * s).toInt().coerceAtLeast(1) to (srcH * s).toInt().coerceAtLeast(1)
    }

    fun sampleSize(srcW: Int, srcH: Int, maxW: Int, maxH: Int): Int {
        if (srcW <= 0 || srcH <= 0) return 1
        var s = 1
        while (srcW / s > maxW || srcH / s > maxH) s *= 2
        return s.coerceAtLeast(1)
    }

    fun decodeDownsampled(bytes: ByteArray, maxW: Int, maxH: Int): Bitmap? {
        if (bytes.isEmpty()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, maxW.coerceAtLeast(1), maxH.coerceAtLeast(1))
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    /**
     * @param sdk 注入以便单测 26–27 / 28+ 分支；默认读设备 API。
     */
    fun decodePreview(bytes: ByteArray, maxW: Int, maxH: Int, sdk: Int = Build.VERSION.SDK_INT, mime: String? = null): DecodedImage {
        if (bytes.isEmpty()) return DecodedImage(mime = mime)
        if (usesAnimatedDecoder(sdk)) {
            return decodeWithImageDecoder(bytes, maxW, maxH, mime)
        }
        return DecodedImage(bitmap = decodeDownsampled(bytes, maxW, maxH), mime = mime)
    }

    private fun decodeWithImageDecoder(bytes: ByteArray, maxW: Int, maxH: Int, mime: String?): DecodedImage {
        if (Build.VERSION.SDK_INT < ANIMATED_SDK) {
            return DecodedImage(bitmap = decodeDownsampled(bytes, maxW, maxH), mime = mime)
        }
        return try {
            val source = ImageDecoder.createSource(ByteBuffer.wrap(bytes))
            val drawable = ImageDecoder.decodeDrawable(source) { decoder, info, _ ->
                val (tw, th) = targetSize(info.size.width, info.size.height, maxW.coerceAtLeast(1), maxH.coerceAtLeast(1))
                decoder.setTargetSize(tw, th)
            }
            if (drawable is AnimatedImageDrawable) {
                DecodedImage(animated = drawable, mime = mime)
            } else {
                DecodedImage(bitmap = bitmapFromDrawable(drawable) ?: decodeDownsampled(bytes, maxW, maxH), mime = mime)
            }
        } catch (_: Exception) {
            DecodedImage(bitmap = decodeDownsampled(bytes, maxW, maxH), mime = mime)
        }
    }

    private fun bitmapFromDrawable(drawable: Drawable): Bitmap? {
        if (drawable is BitmapDrawable) return drawable.bitmap
        val w = drawable.intrinsicWidth.takeIf { it > 0 } ?: return null
        val h = drawable.intrinsicHeight.takeIf { it > 0 } ?: return null
        return try {
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            drawable.setBounds(0, 0, w, h)
            drawable.draw(c)
            bmp
        } catch (_: Exception) {
            null
        }
    }

    fun formatBytes(n: Long): String = when {
        n < 1024 -> "$n B"
        n < 1024 * 1024 -> "%.1f KB".format(n / 1024.0)
        else -> "%.1f MB".format(n / (1024.0 * 1024.0))
    }

    const val ACCEPT = "image/avif,image/webp,image/apng,image/*,*/*;q=0.8"

    /** 组装图片预览请求头。Referer 仅 http(s)；隐身不带 Cookie。 */
    fun requestHeaders(
        referer: String? = null,
        userAgent: String? = null,
        cookie: String? = null,
        sendCookie: Boolean = true,
    ): Map<String, String> = buildMap {
        put("Accept", ACCEPT)
        userAgent?.takeIf { it.isNotBlank() }?.let { put("User-Agent", it) }
        referer?.takeIf { LongPressPreview.isHttp(it) }?.let { put("Referer", it) }
        if (sendCookie) cookie?.takeIf { it.isNotBlank() }?.let { put("Cookie", it) }
    }

    fun decodeDataUrl(url: String, maxBytes: Long = 8L * 1024 * 1024): Pair<ByteArray, String?>? {
        val decoded = DataUris.decode(url, maxBytes) ?: return null
        if (decoded.bytes.isEmpty() || decoded.bytes.size.toLong() > maxBytes) return null
        return decoded.bytes to decoded.mime
    }

    suspend fun fetch(
        url: String,
        cookie: String? = null,
        maxBytes: Long = 8L * 1024 * 1024,
        referer: String? = null,
        userAgent: String? = null,
        sendCookie: Boolean = true,
        timeoutMs: Int = LongPressPreview.IMAGE_TIMEOUT_MS.toInt(),
    ): Pair<ByteArray, String?>? =
        withContext(Dispatchers.IO) {
            if (url.startsWith("data:", ignoreCase = true)) return@withContext decodeDataUrl(url, maxBytes)
            if (!LongPressPreview.isHttp(url)) return@withContext null
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = timeoutMs
                    readTimeout = timeoutMs
                    requestHeaders(referer, userAgent, cookie, sendCookie).forEach { (k, v) ->
                        setRequestProperty(k, v)
                    }
                }
                val code = conn.responseCode
                if (code !in 200..299) return@withContext null
                val len = conn.contentLengthLong.takeIf { it >= 0 } ?: conn.contentLength.toLong()
                if (len >= 0 && len > maxBytes) return@withContext null
                val bytes = conn.inputStream.use {
                    com.seleneling.browser.util.BoundedReads.readAtMost(it, maxBytes)
                } ?: return@withContext null
                bytes to conn.contentType
            } catch (_: Exception) {
                null
            } finally {
                conn?.disconnect()
            }
        }
}

data class PreviewLoadState(
    val bitmap: android.graphics.Bitmap? = null,
    val loading: Boolean = false,
    val failed: Boolean = false,
    val bytes: Long? = null,
    val mime: String? = null,
)
