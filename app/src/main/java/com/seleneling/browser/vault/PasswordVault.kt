package com.seleneling.browser.vault

import android.content.Context
import android.util.AtomicFile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * 0.3.7 密码保险箱仓库。
 *
 * - 存放在 `noBackupFilesDir/vault/passwords.json`（应用私有、不参与 allowBackup 云备份 / 设备迁移）。
 * - 每条密码单独 AES-256-GCM 加密（AndroidKeyStore 密钥，AAD = 版本 + 条目 id）；网址与用户名明文存放，供列表 / 搜索。
 * - 只有本仓库能解密；没有任何接口把密码交给网页或用户脚本（捕获通道只写不读，见 LoginCapture）。
 * - 隐身模式不写入（调用方负责；[LoginCaptureCoordinator] 在隐身里根本不创建）。
 */
class PasswordVault(
    private val file: File,
    private val cipher: VaultCipher,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val lock = Any()
    private val atomic = AtomicFile(file)
    private val _entries = MutableStateFlow<List<VaultEntry>>(emptyList())
    private val _never = MutableStateFlow<List<String>>(emptyList())
    val entries: StateFlow<List<VaultEntry>> = _entries.asStateFlow()
    /** 「此网站永不保存」的 origin 列表。 */
    val neverSites: StateFlow<List<String>> = _never.asStateFlow()

    init { load() }

    val count: Int get() = _entries.value.size

    fun find(origin: String, username: String): VaultEntry? =
        _entries.value.firstOrNull { it.origin == origin && it.username == username }

    fun get(id: String): VaultEntry? = _entries.value.firstOrNull { it.id == id }

    /** 0.3.19：该 origin 已保存的账号（填充用），最近使用在前。 */
    fun entriesFor(origin: String): List<VaultEntry> =
        _entries.value.filter { it.origin == origin }
            .sortedWith(compareByDescending<VaultEntry> { it.lastUsedAt ?: 0L }.thenBy { it.username.lowercase() })

    /** 0.3.19：填充成功后记最近使用（供多账号默认项排序）。 */
    fun markUsed(id: String) = synchronized(lock) {
        val e = get(id) ?: return
        val now = clock()
        if (e.lastUsedAt == now) return
        commit(_entries.value.map { if (it.id == id) e.copy(lastUsedAt = now) else it }, _never.value)
    }

    fun isNever(origin: String): Boolean = origin in _never.value

    /** 登录后是否需要弹保存卡片、弹哪种。 */
    fun check(origin: String?, username: String, password: String): SaveCheck {
        if (origin == null || username.isBlank() || password.isEmpty()) return SaveCheck.INVALID
        if (isNever(origin)) return SaveCheck.NEVER
        val existing = find(origin, username) ?: return SaveCheck.NEW
        return if (reveal(existing.id) == password) SaveCheck.SAME else SaveCheck.UPDATE
    }

    /** 保存或更新（同 origin + 用户名覆盖密码）。 */
    fun save(origin: String, url: String, username: String, password: String): VaultEntry = synchronized(lock) {
        require(username.isNotBlank() && password.isNotEmpty())
        val now = clock()
        val storedUrl = VaultOrigins.pathOnly(url)
        val existing = find(origin, username)
        val entry = if (existing != null) {
            existing.copy(passwordBlob = seal(existing.id, password), url = storedUrl, updatedAt = now)
        } else {
            val id = UUID.randomUUID().toString()
            VaultEntry(id, origin, VaultOrigins.hostOf(origin), storedUrl, username, seal(id, password), now, now)
        }
        commit(_entries.value.filterNot { it.id == entry.id } + entry, _never.value)
        entry
    }

    /** 解密一条密码（界面层须先通过指纹 / 锁屏验证）。 */
    fun reveal(id: String): String? {
        val e = get(id) ?: return null
        return runCatching { String(cipher.decrypt(e.passwordBlob, aad(e.id)), Charsets.UTF_8) }.getOrNull()
    }

    /** 编辑：改用户名 / 密码（[password] 为 null 不改）。用户名与同站其它条目冲突时返回 false。 */
    fun update(id: String, username: String, password: String?): Boolean = synchronized(lock) {
        val e = get(id) ?: return false
        if (username.isBlank() || (password != null && password.isEmpty())) return false
        if (username != e.username && find(e.origin, username) != null) return false
        val next = e.copy(
            username = username,
            passwordBlob = if (password != null) seal(e.id, password) else e.passwordBlob,
            updatedAt = clock(),
        )
        commit(_entries.value.map { if (it.id == id) next else it }, _never.value)
        true
    }

    fun delete(id: String) = synchronized(lock) {
        commit(_entries.value.filterNot { it.id == id }, _never.value)
    }

    /**
     * 0.3.20：覆盖导入前清空全部账号。「永不保存」列表保留——它与 entries 在同一个
     * passwords.json 里，但备份里没有它，清空不能把它一起删掉。
     */
    fun clearAll() = synchronized(lock) {
        commit(emptyList(), _never.value)
    }

    fun addNever(origin: String) = synchronized(lock) {
        if (origin !in _never.value) commit(_entries.value, (_never.value + origin).sorted())
    }

    fun removeNever(origin: String) = synchronized(lock) {
        commit(_entries.value, _never.value - origin)
    }

    /** 按主域名排序；搜索匹配网址与用户名。 */
    fun search(query: String): List<VaultEntry> = VaultSearch.filter(_entries.value, query)

    /** 仅供导出：解密全部条目。调用方立即加密写出，不得持久化明文。[skipped] 是无法解密的条数。 */
    internal fun exportSnapshot(): VaultExportSnapshot {
        var skipped = 0
        val creds = _entries.value.mapNotNull { e ->
            val pw = reveal(e.id)
            if (pw == null) { skipped++; return@mapNotNull null }
            ExportedCredential(e.origin, e.url, e.username, pw, e.createdAt, e.updatedAt)
        }
        return VaultExportSnapshot(creds, skipped)
    }

    private fun seal(id: String, password: String): ByteArray = cipher.encrypt(password.toByteArray(Charsets.UTF_8), aad(id))

    private fun aad(id: String) = "luoyue-vault-v1|$id".toByteArray(Charsets.UTF_8)

    private fun commit(entries: List<VaultEntry>, never: List<String>) {
        val sorted = VaultSearch.sort(entries)
        write(sorted, never)
        _entries.value = sorted
        _never.value = never
    }

    private fun load() = synchronized(lock) {
        if (!file.exists()) return@synchronized
        val root = runCatching { JSONObject(String(atomic.readFully(), Charsets.UTF_8)) }.getOrNull() ?: return@synchronized
        val arr = root.optJSONArray("entries") ?: JSONArray()
        val list = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            runCatching {
                VaultEntry(
                    id = o.getString("id"),
                    origin = o.getString("origin"),
                    host = o.optString("host").ifBlank { VaultOrigins.hostOf(o.getString("origin")) },
                    url = o.optString("url"),
                    username = o.getString("username"),
                    passwordBlob = java.util.Base64.getDecoder().decode(o.getString("pw")),
                    createdAt = o.optLong("created"),
                    updatedAt = o.optLong("updated"),
                    lastUsedAt = o.optLong("used", 0L).takeIf { it > 0 },
                )
            }.getOrNull()
        }
        val neverArr = root.optJSONArray("never") ?: JSONArray()
        _entries.value = VaultSearch.sort(list)
        _never.value = (0 until neverArr.length()).map { neverArr.getString(it) }
    }

    private fun write(entries: List<VaultEntry>, never: List<String>) {
        file.parentFile?.mkdirs()
        val root = JSONObject()
            .put("version", 1)
            .put("entries", JSONArray().apply {
                entries.forEach { e ->
                    put(JSONObject()
                        .put("id", e.id).put("origin", e.origin).put("host", e.host).put("url", e.url)
                        .put("username", e.username)
                        .put("pw", java.util.Base64.getEncoder().encodeToString(e.passwordBlob))
                        .put("created", e.createdAt).put("updated", e.updatedAt)
                        .put("used", e.lastUsedAt ?: 0L))
                }
            })
            .put("never", JSONArray(never))
        val out = atomic.startWrite()
        try {
            out.write(root.toString().toByteArray(Charsets.UTF_8))
            atomic.finishWrite(out)
        } catch (t: Throwable) {
            atomic.failWrite(out)
            throw t
        }
    }

    override fun toString(): String = "PasswordVault(count=$count)"

    companion object {
        @Volatile private var instance: PasswordVault? = null

        fun get(context: Context): PasswordVault = instance ?: synchronized(this) {
            instance ?: PasswordVault(
                File(context.applicationContext.noBackupFilesDir, "vault/passwords.json"),
                AesGcmVaultCipher { KeystoreKeys.getOrCreate() },
            ).also { instance = it }
        }

        /** 测试注入。 */
        internal fun setInstanceForTest(vault: PasswordVault?) { instance = vault }
    }
}

object VaultSearch {
    fun sort(list: List<VaultEntry>): List<VaultEntry> =
        list.sortedWith(compareBy<VaultEntry>({ VaultOrigins.siteKey(it.host) }, { it.host }, { it.username.lowercase() }))

    fun filter(list: List<VaultEntry>, query: String): List<VaultEntry> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return list
        return list.filter { it.host.lowercase().contains(q) || it.username.lowercase().contains(q) || it.url.lowercase().contains(q) }
    }
}
