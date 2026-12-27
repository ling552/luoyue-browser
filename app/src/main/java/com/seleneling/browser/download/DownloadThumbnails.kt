package com.seleneling.browser.download

import android.graphics.Bitmap
import android.util.LruCache

/**
 * 0.3.28（issue #15）：下载列表图片 / 视频首帧缩略图的小型内存缓存。
 * 键包含条目 id、本地地址、文件名和大小：重命名或重新下载后旧预览不会命中。
 */
object DownloadThumbnails {
    private const val MAX_KILOBYTES = 8 * 1024

    private val cache = object : LruCache<String, Bitmap>(MAX_KILOBYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.allocationByteCount / 1024).coerceAtLeast(1)
    }

    fun key(item: DownloadItem): String =
        "${item.id}|${item.localUri.orEmpty()}|${item.fileName}|${item.downloadedBytes}|${item.totalBytes ?: -1L}"

    fun get(item: DownloadItem): Bitmap? {
        val key = key(item)
        val bitmap = cache.get(key) ?: return null
        if (bitmap.isRecycled) {
            cache.remove(key)
            return null
        }
        return bitmap
    }

    fun put(item: DownloadItem, bitmap: Bitmap) {
        if (bitmap.isRecycled) return
        cache.put(key(item), bitmap)
    }

    /** 重命名 / 删除 / 重新下载后清掉该条目的旧缩略图。 */
    fun evictId(id: String) {
        val prefix = "$id|"
        cache.snapshot().keys.filter { it.startsWith(prefix) }.forEach { cache.remove(it) }
    }

    fun clear() = cache.evictAll()
}
