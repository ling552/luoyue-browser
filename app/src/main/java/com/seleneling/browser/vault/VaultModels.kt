package com.seleneling.browser.vault

import android.net.Uri

/** 保险箱条目（列表用）。不含明文密码；[passwordBlob] 是密文。 */
class VaultEntry(
    val id: String,
    /** `https://host[:port]`，保存 / 去重 / 永不保存都按它。 */
    val origin: String,
    val host: String,
    /** 完整登录页网址（详情页显示，可「打开」）。 */
    val url: String,
    val username: String,
    internal val passwordBlob: ByteArray,
    val createdAt: Long,
    val updatedAt: Long,
    /** 最近一次从保险箱查看 / 复制密码的时间；没有就是 null。 */
    val lastUsedAt: Long? = null,
) {
    /** 不把用户名、密码写进日志 / 崩溃报告。 */
    override fun toString(): String = "VaultEntry(id=$id, host=$host)"

    internal fun copy(
        username: String = this.username,
        passwordBlob: ByteArray = this.passwordBlob,
        url: String = this.url,
        updatedAt: Long = this.updatedAt,
        lastUsedAt: Long? = this.lastUsedAt,
    ) = VaultEntry(id, origin, host, url, username, passwordBlob, createdAt, updatedAt, lastUsedAt)
}

/** 保存前检查的结果。 */
enum class SaveCheck { NEW, UPDATE, SAME, NEVER, INVALID }

/** 只给导出用的明文快照；用完即弃，不持久化，不打印。 */
class ExportedCredential(
    val origin: String,
    val url: String,
    val username: String,
    val password: String,
    val createdAt: Long,
    val updatedAt: Long,
) {
    override fun toString(): String = "ExportedCredential(origin=$origin)"
}

/** 导出快照：明文只在内存里。[skipped] 是解密失败、未写入备份的条数。 */
class VaultExportSnapshot(val credentials: List<ExportedCredential>, val skipped: Int = 0) {
    override fun toString(): String = "VaultExportSnapshot(${credentials.size} ok, $skipped skipped)"
}

object VaultOrigins {
    /** 只接受 https；返回 `https://host[:port]`（小写，去默认端口）。 */
    fun of(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val u = runCatching { Uri.parse(url.trim()) }.getOrNull() ?: return null
        if (!u.scheme.equals("https", true)) return null
        val host = u.host?.lowercase()?.trimEnd('.')?.takeIf { it.isNotEmpty() } ?: return null
        val port = u.port.takeIf { it != -1 && it != 443 }
        return if (port != null) "https://$host:$port" else "https://$host"
    }

    fun hostOf(origin: String): String = origin.removePrefix("https://").substringBefore('/')
        .let { if (it.startsWith("[")) it else it.substringBefore(':') }

    /** 落盘 / 详情里的登录网址：只保留到 path，去掉 query 与 fragment，避免把 token 写进保险箱。 */
    fun pathOnly(url: String): String {
        if (url.isBlank()) return url
        val u = runCatching { Uri.parse(url.trim()) }.getOrNull()
        val scheme = u?.scheme
        val host = u?.host
        if (scheme.isNullOrBlank() || host.isNullOrBlank()) {
            return url.trim().substringBefore('#').substringBefore('?')
        }
        val port = u.port.takeIf { it != -1 && !((scheme == "https" && it == 443) || (scheme == "http" && it == 80)) }
        val path = u.path.orEmpty()
        return buildString {
            append(scheme.lowercase()); append("://"); append(host.lowercase())
            if (port != null) append(':').append(port)
            append(path)
        }
    }

    fun sameDocument(a: String?, b: String?): Boolean {
        if (a.isNullOrBlank() || b.isNullOrBlank()) return false
        fun base(s: String) = s.substringBefore('#').trimEnd('/')
        return base(a) == base(b)
    }

    private val SECOND_LEVEL = setOf("com", "net", "org", "gov", "edu", "co", "ac")

    /** 主域名（排序用）：`accounts.github.com` → `github.com`，`www.bbc.co.uk` → `bbc.co.uk`。 */
    fun siteKey(host: String): String {
        val labels = host.lowercase().split('.').filter { it.isNotEmpty() }
        if (labels.size <= 2) return labels.joinToString(".")
        val tld = labels.last()
        val sld = labels[labels.size - 2]
        val take = if (tld.length == 2 && sld in SECOND_LEVEL) 3 else 2
        return labels.takeLast(take).joinToString(".")
    }
}
