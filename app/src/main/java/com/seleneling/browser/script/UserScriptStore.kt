package com.seleneling.browser.script

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import android.os.Looper
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * 已安装的用户脚本（只含元数据）。跨域只对 [grantedHosts] 里的域名开放（安装时逐个授权，默认全部关闭）。
 *
 * 0.3.2：脚本正文各自存成一个文件（filesDir/userscripts/<id>.user.js），列表里只有元数据。
 * [source] 只在内存构造（测试/预览）时有值；已存储脚本的正文用 [UserScriptStore.readSource] 在后台线程按需读。
 */
data class InstalledScript(
    val id: String,
    val source: String = "",
    val meta: UserScriptMeta,
    val enabled: Boolean = true,
    val grantedHosts: Set<String> = emptySet(),
    val sourceUrl: String? = null,
    val installedAt: Long = 0L,
    /** 正文字节数（列表/面板显示用）。 */
    val sizeBytes: Long = source.toByteArray().size.toLong(),
)

/** 被删除脚本的快照，供「撤销」恢复（正文文件暂存在回收目录里）。 */
data class DeletedScript(val script: InstalledScript, val values: Map<String, String>, val index: Int)

class UserScriptStore internal constructor(private val context: Context) {
    private val prefs = context.getSharedPreferences("luoyue_scripts", Context.MODE_PRIVATE)
    private val gmPrefs = context.getSharedPreferences("luoyue_scripts_gm", Context.MODE_PRIVATE)
    private val _scripts = MutableStateFlow(load())
    val scripts: StateFlow<List<InstalledScript>> = _scripts.asStateFlow()

    /** 正文文件。 */
    fun sourceFile(id: String) = File(dir(), "$id.user.js")

    /** 读整份正文（大脚本可能几十 MB，只能在后台线程调用）。内存脚本直接返回 [InstalledScript.source]。 */
    fun readSource(script: InstalledScript): String {
        if (script.source.isNotEmpty()) return script.source
        return runCatching { ScriptFileIo.readText(sourceFile(script.id)) }.getOrDefault("")
    }

    /** 同名同命名空间的已装脚本（安装面板据此显示「更新」和「旧版本 → 新版本」）。 */
    fun existing(meta: UserScriptMeta): InstalledScript? =
        _scripts.value.firstOrNull { it.meta.name == meta.name && it.meta.namespace == meta.namespace }

    /** 用源码文本安装（粘贴安装、测试）。 */
    fun install(source: String, grantedHosts: Set<String>, sourceUrl: String?): InstalledScript {
        val tmp = File(tmpDir(), "paste-${UUID.randomUUID()}.user.js")
        ScriptFileIo.writeText(tmp, source)
        return installFile(tmp, UserScriptParser.parse(source), grantedHosts, sourceUrl)
    }

    /**
     * 用已下载好的文件安装（流式下载完成后调用，后台线程）：文件直接改名移进脚本目录，不读进内存。
     * 同名同命名空间视为更新：保留 id、启用状态和已授权域名。
     */
    fun installFile(file: File, meta: UserScriptMeta, grantedHosts: Set<String>, sourceUrl: String?): InstalledScript {
        val existing = existing(meta)
        val id = existing?.id ?: UUID.randomUUID().toString()
        val target = sourceFile(id)
        if (target.exists()) target.delete()
        if (!file.renameTo(target)) {
            file.inputStream().use { input -> target.outputStream().use { input.copyTo(it, 256 * 1024) } }
            file.delete()
        }
        val script = InstalledScript(
            id = id, meta = meta,
            enabled = existing?.enabled ?: true,
            grantedHosts = (existing?.grantedHosts.orEmpty() + grantedHosts),
            sourceUrl = sourceUrl ?: existing?.sourceUrl,
            installedAt = System.currentTimeMillis(),
            sizeBytes = target.length(),
        )
        val list = _scripts.value.toMutableList()
        val at = list.indexOfFirst { it.id == id }
        if (at >= 0) list[at] = script else list += script
        save(list)
        return script
    }

    /**
     * 0.3.16：导入备份里的脚本。按 id 与「同名同命名空间」去重（已存在则跳过，不覆盖）；
     * 否则按备份里的 id、启用状态、授权域名原样写入正文文件并追加进索引。
     * 返回是否新增。
     */
    fun importInstalled(script: InstalledScript, source: ByteArray): Boolean {
        if (_scripts.value.any { it.id == script.id }) return false
        if (_scripts.value.any { it.meta.name == script.meta.name && it.meta.namespace == script.meta.namespace }) return false
        val target = sourceFile(script.id)
        ScriptFileIo.run { target.writeBytes(source) }
        val stored = script.copy(source = "", sizeBytes = target.length())
        save(_scripts.value + stored)
        return true
    }

    fun setEnabled(id: String, enabled: Boolean) = save(_scripts.value.map { if (it.id == id) it.copy(enabled = enabled) else it })

    /**
     * 0.3.20：覆盖导入前清空全部脚本：删索引、正文文件与全部 GM 存储。
     * 不走回收站，无法撤销；GM_setValue 的数据不在备份里，删脚本会连带丢掉这些脚本的 GM 数据。
     */
    fun clearAll() {
        dir().listFiles()?.filter { it.isFile && it.name.endsWith(".user.js") }?.forEach { it.delete() }
        gmPrefs.edit().clear().apply()
        save(emptyList())
    }

    fun setHostGranted(id: String, host: String, granted: Boolean) = save(_scripts.value.map {
        if (it.id != id) it else it.copy(grantedHosts = if (granted) it.grantedHosts + host.lowercase() else it.grantedHosts - host.lowercase())
    })

    /**
     * 删除脚本，返回可用于「撤销」的完整快照（正文文件移到回收目录、启用状态、已授权域名、GM 存储、原位置）。
     * 找不到返回 null。
     */
    fun delete(id: String): DeletedScript? {
        val index = _scripts.value.indexOfFirst { it.id == id }
        if (index < 0) return null
        val script = _scripts.value[index]
        val values = gmPrefs.all.filterKeys { it.startsWith("$id/") }
            .mapNotNull { (k, v) -> (v as? String)?.let { k.removePrefix("$id/") to it } }.toMap()
        val trash = File(trashDir(), "$id.user.js")
        trash.delete()
        if (!sourceFile(id).renameTo(trash)) sourceFile(id).delete()
        gmPrefs.edit().apply { values.keys.forEach { remove("$id/$it") } }.apply()
        save(_scripts.value.filter { it.id != id })
        return DeletedScript(script, values, index)
    }

    /** 撤销删除：按原 id、原位置放回，正文、启用状态、授权域名和 GM 存储全部恢复。 */
    fun restore(deleted: DeletedScript) {
        val s = deleted.script
        if (_scripts.value.any { it.id == s.id }) return
        val trash = File(trashDir(), "${s.id}.user.js")
        if (trash.exists()) trash.renameTo(sourceFile(s.id))
        else if (s.source.isNotEmpty()) ScriptFileIo.writeText(sourceFile(s.id), s.source)
        gmPrefs.edit().apply { deleted.values.forEach { (k, v) -> putString("${s.id}/$k", v) } }.apply()
        val list = _scripts.value.toMutableList()
        list.add(deleted.index.coerceIn(0, list.size), s)
        save(list)
    }

    // —— GM_getValue / GM_setValue 存储（按脚本隔离） ——
    fun gmAll(id: String): JSONObject {
        val out = JSONObject()
        gmPrefs.all.forEach { (k, v) ->
            if (k.startsWith("$id/") && v is String) runCatching { out.put(k.removePrefix("$id/"), JSONArray("[$v]").get(0)) }
        }
        return out
    }

    fun gmSet(id: String, key: String, json: String) {
        if (json.length > 512 * 1024) return
        gmPrefs.edit().putString("$id/$key", json).apply()
    }

    fun gmDelete(id: String, key: String) = gmPrefs.edit().remove("$id/$key").apply()

    private fun dir() = File(context.filesDir, "userscripts").apply { mkdirs() }
    private fun trashDir() = File(dir(), ".trash").apply { mkdirs() }
    /** 下载中的临时文件（应用私有目录，同一分区，安装时直接改名）。 */
    fun tmpDir() = File(dir(), ".incoming").apply { mkdirs() }

    private fun save(list: List<InstalledScript>) {
        _scripts.value = list
        prefs.edit().putString(KEY_V2, ScriptIndex.encode(list).toString()).apply()
    }

    private fun load(): List<InstalledScript> {
        prefs.getString(KEY_V2, null)?.let { raw ->
            return ScriptIndex.decode(raw).filter { sourceFile(it.id).exists() }
        }
        // 0.3.1 及更早：索引只有 id/启用/来源/时间/授权域名，正文在文件里（更早的版本可能把正文内联在索引里）。
        val legacy = prefs.getString(KEY_V1, null) ?: return emptyList()
        val migrated = migrateV1(legacy)
        prefs.edit().putString(KEY_V2, ScriptIndex.encode(migrated).toString()).apply()
        return migrated
    }

    /** 0.3.1 → 0.3.2 迁移：保留 id、启用状态、来源网址、安装时间和已授权域名；元数据只读文件开头。 */
    internal fun migrateV1(raw: String): List<InstalledScript> = runCatching {
        val arr = JSONArray(raw)
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("id").ifBlank { return@mapNotNull null }
            val file = sourceFile(id)
            val inline = o.optString("source").ifBlank { o.optString("src") }
            if (!file.exists() && inline.isNotBlank()) ScriptFileIo.writeText(file, inline)
            if (!file.exists()) return@mapNotNull null
            val meta = UserScriptHeader.read(file) ?: return@mapNotNull null
            val hosts = o.optJSONArray("hosts")?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }.orEmpty()
            InstalledScript(
                id = id, meta = meta, enabled = o.optBoolean("enabled", true), grantedHosts = hosts,
                sourceUrl = o.optString("url").ifBlank { null }, installedAt = o.optLong("at"), sizeBytes = file.length(),
            )
        }
    }.getOrDefault(emptyList())

    companion object {
        internal const val KEY_V1 = "scripts_index"
        internal const val KEY_V2 = "scripts_index_v2"
        /** 单个脚本上限 32MB（Sunny 0.3.2：不低于 20MB）。 */
        const val MAX_SCRIPT_BYTES: Long = 32L * 1024 * 1024

        @Volatile private var instance: UserScriptStore? = null
        fun get(context: Context): UserScriptStore = instance ?: synchronized(this) {
            instance ?: UserScriptStore(context.applicationContext).also { instance = it }
        }
    }
}

/** 脚本列表索引（只存元数据，不含正文）。 */
object ScriptIndex {
    fun encode(list: List<InstalledScript>): JSONArray = JSONArray().apply {
        list.forEach { s ->
            put(JSONObject().apply {
                put("id", s.id); put("enabled", s.enabled); put("url", s.sourceUrl ?: "")
                put("at", s.installedAt); put("hosts", JSONArray(s.grantedHosts.toList())); put("size", s.sizeBytes)
                put("meta", encodeMeta(s.meta))
            })
        }
    }

    fun decode(raw: String): List<InstalledScript> = runCatching {
        val arr = JSONArray(raw)
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val meta = o.optJSONObject("meta")?.let { decodeMeta(it) } ?: return@mapNotNull null
            InstalledScript(
                id = o.getString("id"), meta = meta, enabled = o.optBoolean("enabled", true),
                grantedHosts = strings(o.optJSONArray("hosts")).toSet(),
                sourceUrl = o.optString("url").ifBlank { null }, installedAt = o.optLong("at"), sizeBytes = o.optLong("size"),
            )
        }
    }.getOrDefault(emptyList())

    fun encodeMeta(m: UserScriptMeta) = JSONObject().apply {
        put("name", m.name); m.namespace?.let { put("namespace", it) }; m.version?.let { put("version", it) }
        m.author?.let { put("author", it) }; m.description?.let { put("description", it) }
        put("match", JSONArray(m.matches)); put("include", JSONArray(m.includes)); put("exclude", JSONArray(m.excludes))
        put("runAt", m.runAt.name); put("grant", JSONArray(m.grants.toList())); put("connect", JSONArray(m.connects))
    }

    fun decodeMeta(o: JSONObject) = UserScriptMeta(
        name = o.optString("name").ifBlank { "未命名脚本" },
        namespace = o.opt("namespace") as? String,
        version = o.opt("version") as? String,
        matches = strings(o.optJSONArray("match")),
        includes = strings(o.optJSONArray("include")),
        excludes = strings(o.optJSONArray("exclude")),
        runAt = runCatching { RunAt.valueOf(o.optString("runAt")) }.getOrDefault(RunAt.DOCUMENT_IDLE),
        grants = strings(o.optJSONArray("grant")).toSet(),
        connects = strings(o.optJSONArray("connect")),
        description = o.opt("description") as? String,
        author = o.opt("author") as? String,
    )

    private fun strings(a: JSONArray?): List<String> = a?.let { (0 until it.length()).map { i -> it.getString(i) } }.orEmpty()
}


/**
 * 脚本正文的文件读写必须离开主线程。若在主线程调用，会把工作提交到单线程 IO 池并等待完成
 * （避免 StrictMode / 大脚本卡顿界面）。已在后台线程时直接执行。
 */
internal object ScriptFileIo {
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "luoyue-script-io").apply { isDaemon = true } }
    @Volatile var lastIoThread: Thread? = null
        private set

    fun isMainThread(): Boolean {
        val main = runCatching { Looper.getMainLooper() }.getOrNull() ?: return false
        return Looper.myLooper() === main
    }

    fun <T> run(block: () -> T): T {
        if (!isMainThread()) {
            lastIoThread = Thread.currentThread()
            return block()
        }
        return io.submit<T> {
            lastIoThread = Thread.currentThread()
            block()
        }.get(60, TimeUnit.SECONDS)
    }

    fun readText(file: File): String = run { file.readText() }

    fun writeText(file: File, text: String) = run { file.writeText(text) }
}

