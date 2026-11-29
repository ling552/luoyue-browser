package com.seleneling.browser.data.favicon

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.CRC32

internal data class FaviconCacheRecord(val storedAt: Long, val bytes: ByteArray?)

/**
 * 单文件磁盘缓存。文件自带头、时间戳与 CRC，读到截断/损坏文件时删除并按 miss 处理。
 * 负缓存用 flag 标识，不占 payload。
 */
internal class FaviconDiskCache(
    private val dir: File?,
    private val maxBytes: Long = 8L * 1024L * 1024L,
    private val maxEntries: Int = 96,
) {
    @Synchronized
    fun read(url: String): FaviconCacheRecord? {
        val file = fileFor(url) ?: return null
        if (!file.isFile) return null
        if (file.length() > maxBytes + 64) {
            runCatching { file.delete() }
            return null
        }
        val record = runCatching { decode(file.readBytes()) }.getOrNull()
        if (record == null) {
            runCatching { file.delete() }
            return null
        }
        return record
    }

    @Synchronized
    fun write(url: String, storedAt: Long, bytes: ByteArray?) {
        val file = fileFor(url) ?: return
        val payload = bytes ?: ByteArray(0)
        val encoded = encode(storedAt, payload)
        if (encoded.size > maxBytes) {
            runCatching { file.delete() }
            return
        }
        runCatching {
            dir?.mkdirs()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeBytes(encoded)
            if (!tmp.renameTo(file)) {
                file.writeBytes(encoded)
                tmp.delete()
            }
            prune(keep = file)
        }
    }

    @Synchronized
    fun delete(url: String) {
        fileFor(url)?.let { runCatching { it.delete() } }
    }

    private fun fileFor(url: String): File? {
        val root = dir ?: return null
        return File(root, "${sha256(url)}.fav")
    }

    private fun prune(keep: File) {
        val files = dir?.listFiles { f -> f.isFile && f.name.endsWith(".fav") }?.sortedBy { it.lastModified() } ?: return
        var total = files.sumOf { it.length() }
        var count = files.size
        for (file in files) {
            if (total <= maxBytes && count <= maxEntries) break
            if (file == keep) continue
            val size = file.length()
            if (runCatching { file.delete() }.getOrDefault(false)) {
                total -= size
                count--
            }
        }
        if (total > maxBytes) runCatching { keep.delete() }
    }

    private fun encode(storedAt: Long, payload: ByteArray): ByteArray {
        val crc = CRC32().apply {
            update(payload)
            update(longBytes(storedAt))
        }
        val out = ByteArrayOutputStream(HEADER_BYTES + payload.size + 8)
        DataOutputStream(out).use { data ->
            data.writeInt(MAGIC)
            data.writeInt(VERSION)
            data.writeLong(storedAt)
            data.writeInt(payload.size)
            data.writeInt(if (payload.isEmpty()) FLAG_NEGATIVE else FLAG_POSITIVE)
            data.write(payload)
            data.writeLong(crc.value)
        }
        return out.toByteArray()
    }

    private fun decode(raw: ByteArray): FaviconCacheRecord? {
        if (raw.size < HEADER_BYTES + 8 || raw.size > maxBytes + 64) return null
        DataInputStream(ByteArrayInputStream(raw)).use { data ->
            if (data.readInt() != MAGIC || data.readInt() != VERSION) return null
            val storedAt = data.readLong()
            val length = data.readInt()
            if (length < 0 || length > raw.size - HEADER_BYTES - 8) return null
            val flag = data.readInt()
            val payload = ByteArray(length)
            data.readFully(payload)
            val expected = data.readLong()
            if (data.available() != 0) return null
            val crc = CRC32().apply {
                update(payload)
                update(longBytes(storedAt))
            }
            if (crc.value != expected) return null
            return when (flag) {
                FLAG_POSITIVE -> if (payload.isEmpty()) null else FaviconCacheRecord(storedAt, payload)
                FLAG_NEGATIVE -> if (payload.isNotEmpty()) null else FaviconCacheRecord(storedAt, null)
                else -> null
            }
        }
    }

    private fun longBytes(value: Long): ByteArray = ByteArray(8) { i -> (value ushr (56 - i * 8)).toByte() }

    private fun sha256(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8))
        .joinToString("") { byte -> String.format(Locale.ROOT, "%02x", byte.toInt() and 0xff) }

    private companion object {
        const val MAGIC = 0x4C594656 // LYFV
        const val VERSION = 1
        const val HEADER_BYTES = 4 + 4 + 8 + 4 + 4
        const val FLAG_POSITIVE = 1
        const val FLAG_NEGATIVE = 2
    }
}
