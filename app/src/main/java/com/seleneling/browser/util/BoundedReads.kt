package com.seleneling.browser.util

import java.io.ByteArrayOutputStream
import java.io.InputStream

/**
 * 在 Content-Length 缺失时也强制截断读取，避免订阅或预览把整段响应读进内存。
 * 读到超过 [maxBytes] 时返回 null（调用方应视为超限失败）。
 */
object BoundedReads {
    fun readAtMost(input: InputStream, maxBytes: Long): ByteArray? {
        require(maxBytes >= 0L)
        val cap = if (maxBytes > Int.MAX_VALUE) Int.MAX_VALUE else maxBytes.toInt()
        val out = ByteArrayOutputStream(minOf(cap, 16 * 1024).coerceAtLeast(64))
        val buf = ByteArray(16 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > maxBytes) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}
