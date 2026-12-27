package com.seleneling.browser.download

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * 下载记录持久化。仍然实现 [DownloadStore]（接口不变），
 * 额外暴露 [items]/[all]/[remove] 给页面观察和删除记录。
 *
 * 只保存浏览器侧的记录；文件本身仍由系统 DownloadManager 或应用下载目录保存。
 */
class PrefsDownloadStore(private val prefs: SharedPreferences) : DownloadStore {
    private val _items = MutableStateFlow(load())
    val items: StateFlow<List<DownloadItem>> = _items.asStateFlow()

    @Synchronized
    override fun existingFileNamesLowercase(): Set<String> =
        _items.value.map { it.fileName.lowercase() }.toSet()

    @Synchronized
    override fun upsert(item: DownloadItem) {
        save(DownloadRecords.upsert(_items.value, item))
        DownloadSpeedTracker.note(item)
    }

    @Synchronized
    override fun get(id: String): DownloadItem? = _items.value.firstOrNull { it.id == id }

    fun all(): List<DownloadItem> = _items.value

    /** 导出：未保留的隐身记录不导出；其余记录按磁盘 JSON 原样返回。 */
    fun exportJson(): String = DownloadRecords.filterIncognito(prefs.getString(KEY, null) ?: return "[]")

    /**
     * 导入：把备份里的记录 JSON 写回并重读进内存。返回恢复的条数。
     * 未保留的隐身记录会在写回前去掉（隐身数据不导出也不导入）。
     */
    @Synchronized
    fun importJson(raw: String): Int {
        prefs.edit().putString(KEY, DownloadRecords.filterIncognito(raw)).apply()
        reload()
        return _items.value.size
    }

    /**
     * 添加模式：把备份里的记录按 id 去重合并进现有记录（备份里同 id 的记录覆盖现有那条）。
     * 未保留的隐身记录不导入。返回新增条数。
     */
    @Synchronized
    fun importJsonMerged(raw: String): Int {
        val incoming = parseItems(DownloadRecords.filterIncognito(raw))
        val existingIds = _items.value.map { it.id }.toSet()
        val added = incoming.count { it.id !in existingIds }
        save(DownloadRecords.sanitize(_items.value + incoming))
        return added
    }

    /** 重读磁盘记录（导入等外部写盘后调用，单例 StateFlow 不会自己感知磁盘变化）。 */
    @Synchronized
    fun reload() { _items.value = load() }

    @Synchronized
    fun remove(id: String) {
        save(DownloadRecords.remove(_items.value, id))
        DownloadSpeedTracker.clear(id)
    }

    private fun save(list: List<DownloadItem>) {
        _items.value = list
        val arr = JSONArray()
        list.forEach { d ->
            arr.put(JSONObject().apply {
                put("id", d.id); put("url", d.url); put("fileName", d.fileName)
                d.mimeType?.let { put("mime", it) }
                d.totalBytes?.let { put("total", it) }
                put("downloaded", d.downloadedBytes); put("status", d.status.name)
                d.systemDownloadId?.let { put("systemId", it) }
                d.localUri?.let { put("localUri", it) }
                put("incognito", d.isIncognito); put("keep", d.keepFromIncognito)
                d.failureReason?.let { put("failure", it) }
                put("created", d.createdAtEpochMs)
                d.userAgent?.let { put("ua", it) }
                d.referer?.let { put("referer", it) }
                d.httpStatus?.let { put("http", it) }
                d.entityTag?.let { put("etag", it) }
                d.lastModified?.let { put("lastModified", it) }
                put("folder", d.folder.name)
            })
        }
        prefs.edit().putString(KEY, arr.toString()).apply()
    }

    private fun load(): List<DownloadItem> {
        val raw = prefs.getString(KEY, null) ?: return emptyList()
        return parseItems(raw)
    }

    private fun parseItems(raw: String): List<DownloadItem> = runCatching {
        val arr = JSONArray(raw)
        val loaded = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            DownloadItem(
                id = o.getString("id"),
                url = o.getString("url"),
                fileName = o.getString("fileName"),
                mimeType = o.optString("mime").ifBlank { null },
                totalBytes = if (o.has("total")) o.getLong("total") else null,
                downloadedBytes = o.optLong("downloaded", 0L),
                status = runCatching { DownloadStatus.valueOf(o.optString("status")) }
                    .getOrDefault(DownloadStatus.FAILED),
                systemDownloadId = if (o.has("systemId")) o.getLong("systemId") else null,
                localUri = o.optString("localUri").ifBlank { null },
                isIncognito = o.optBoolean("incognito", false),
                keepFromIncognito = o.optBoolean("keep", false),
                failureReason = o.optString("failure").ifBlank { null },
                createdAtEpochMs = o.optLong("created"),
                userAgent = o.optString("ua").ifBlank { null },
                referer = o.optString("referer").ifBlank { null },
                httpStatus = if (o.has("http")) o.optInt("http") else null,
                entityTag = o.optString("etag").ifBlank { null },
                lastModified = o.optString("lastModified").ifBlank { null },
                folder = runCatching { DownloadFolder.valueOf(o.optString("folder")) }
                    .getOrDefault(DownloadFolder.DOWNLOADS),
            )
        }
        DownloadRecords.sanitize(loaded)
    }.getOrDefault(emptyList())

    /** 进程内单例，避免同一进程里两个页面各写一份记录。 */
    companion object {
        private const val KEY = "downloads_json"
        @Volatile private var instance: PrefsDownloadStore? = null
        fun get(context: Context): PrefsDownloadStore = instance ?: synchronized(this) {
            instance ?: PrefsDownloadStore(
                context.applicationContext.getSharedPreferences("luoyue_downloads", Context.MODE_PRIVATE),
            ).also { instance = it }
        }
    }
}

/** 下载记录的纯函数：去重、按时间倒序、限制数量，便于单元测试。 */
object DownloadRecords {
    const val DEFAULT_CAP = 500

    /**
     * 导出/导入时去掉未保留的隐身记录（隐身数据不导出也不导入）。
     * 输入输出都是记录 JSON 数组字符串；解析失败时原样返回，交给调用方处理。
     */
    fun filterIncognito(raw: String): String = runCatching {
        val arr = JSONArray(raw)
        val out = JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optBoolean("incognito", false) && !o.optBoolean("keep", false)) continue
            out.put(o)
        }
        out.toString()
    }.getOrDefault(raw)

    fun sanitize(items: List<DownloadItem>, cap: Int = DEFAULT_CAP): List<DownloadItem> {
        if (cap <= 0) return emptyList()
        val byId = LinkedHashMap<String, DownloadItem>()
        items.forEach { item ->
            if (item.id.isBlank() || item.fileName.isBlank()) return@forEach
            // 相同 id 保留后写入的那条（下载状态更新通常发生在后面）。
            byId[item.id] = item
        }
        return byId.values.sortedByDescending { it.createdAtEpochMs }.take(cap)
    }

    fun upsert(items: List<DownloadItem>, item: DownloadItem, cap: Int = DEFAULT_CAP): List<DownloadItem> =
        sanitize(listOf(item) + items.filter { it.id != item.id }, cap)

    fun remove(items: List<DownloadItem>, id: String): List<DownloadItem> = items.filter { it.id != id }
}
