package com.seleneling.browser.data.favicon

import java.io.File
import java.security.MessageDigest
import java.util.Locale

/** Non-expiring icon files for bookmarked sites. Unlike the disposable favicon cache, these live in filesDir. */
internal class PinnedFaviconCache(private val dir: File?) {
    @Synchronized
    fun read(key: String): ByteArray? {
        val file = fileFor(key) ?: return null
        if (!file.isFile || file.length() !in 1..MAX_ICON_BYTES.toLong()) {
            if (file.exists()) runCatching { file.delete() }
            return null
        }
        return runCatching { file.readBytes() }.getOrNull()
    }

    @Synchronized
    fun write(key: String, bytes: ByteArray) {
        if (bytes.isEmpty() || bytes.size > MAX_ICON_BYTES) return
        val file = fileFor(key) ?: return
        runCatching {
            dir?.mkdirs()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(file)) {
                file.writeBytes(bytes)
                tmp.delete()
            }
        }
    }

    @Synchronized
    fun delete(key: String) {
        fileFor(key)?.let { runCatching { it.delete() } }
    }

    private fun fileFor(key: String): File? {
        val root = dir ?: return null
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
            .joinToString("") { String.format(Locale.ROOT, "%02x", it.toInt() and 0xff) }
        return File(root, "$digest.icon")
    }

    private companion object { const val MAX_ICON_BYTES = 512 * 1024 }
}
