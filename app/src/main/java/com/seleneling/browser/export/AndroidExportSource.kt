package com.seleneling.browser.export

import android.content.Context
import android.content.SharedPreferences
import com.seleneling.browser.vault.ExportedCredential
import com.seleneling.browser.vault.PasswordVault
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 导出页每行的副标题数据（设计稿 45）。 */
data class ExportSummary(
    val historyCount: Int,
    val favoriteCount: Int,
    val bookmarkCount: Int,
    val vaultCount: Int,
    val scriptCount: Int,
    val bytes: Map<ExportCategory, Long>,
)

/**
 * 生产数据源：直接读各仓库的 SharedPreferences / 文件（导出原样数据，便于日后导入）。
 * 只读普通模式的数据；隐身数据从不落盘，因此也不会被导出。
 * 脚本的 GM_setValue 存储不导出（可能含脚本保存的登录令牌）。标签页不导出。
 */
class AndroidExportSource(context: Context) : ExportSource {
    private val app = context.applicationContext

    private fun prefs(name: String): SharedPreferences = app.getSharedPreferences(name, Context.MODE_PRIVATE)

    override fun files(category: ExportCategory): Map<String, ByteArray> = when (category) {
        ExportCategory.SETTINGS -> mapOf("settings.json" to doc("settings", prefsDump(prefs("luoyue_settings"))))
        ExportCategory.WALLPAPER -> wallpaper()
        ExportCategory.HISTORY -> mapOf("history.json" to doc("history", JSONObject().put("items", rawArray(prefs("luoyue_data"), "history_json"))))
        ExportCategory.BOOKMARKS -> {
            // 先触发书签仓库初始化（首次运行时把默认收藏写入存储）
            runCatching { com.seleneling.browser.data.AppData.bookmarks(app) }
            val p = prefs("luoyue_data")
            mapOf("bookmarks.json" to doc("bookmarks", JSONObject()
                .put("bookmarks", rawArray(p, "bookmarks_json"))
                .put("folders", rawArray(p, "bookmark_folders_json"))
                .put("readingList", rawArray(p, "reading_list_json"))))
        }
        ExportCategory.SCRIPTS -> scripts()
        ExportCategory.VAULT -> emptyMap()
    }

    override fun vaultCredentials(): List<ExportedCredential> = vaultExport().credentials
    override fun vaultExport(): com.seleneling.browser.vault.VaultExportSnapshot = PasswordVault.get(app).exportSnapshot()

    override fun estimateBytes(category: ExportCategory): Long = when (category) {
        ExportCategory.VAULT -> PasswordVault.get(app).count * 180L
        ExportCategory.WALLPAPER -> wallpaperFiles().sumOf { it.length() } + 256
        ExportCategory.SCRIPTS -> scriptIndex().let { arr ->
            (0 until arr.length()).sumOf { File(scriptDir(), "${arr.optJSONObject(it)?.optString("id")}.user.js").length() } + arr.toString().length
        }
        else -> files(category).values.sumOf { it.size.toLong() }
    }

    fun summary(): ExportSummary {
        val p = prefs("luoyue_data")
        val all = runCatching { com.seleneling.browser.data.AppData.bookmarks(app).bookmarks.value }.getOrDefault(emptyList())
        val fav = all.count { it.isFavorite }
        return ExportSummary(
            historyCount = rawArray(p, "history_json").length(),
            favoriteCount = fav,
            bookmarkCount = all.size - fav,
            vaultCount = PasswordVault.get(app).count,
            scriptCount = scriptIndex().length(),
            bytes = ExportCategory.entries.associateWith { runCatching { estimateBytes(it) }.getOrDefault(0L) },
        )
    }

    private fun wallpaperFiles(): List<File> =
        File(app.filesDir, "wallpapers").listFiles()?.filter { it.isFile }?.sortedBy { it.name }.orEmpty()

    private fun wallpaper(): Map<String, ByteArray> {
        val p = prefs("luoyue_wallpaper")
        val current = p.getString("wallpaper_path", null)?.let { File(it).name }
        val files = wallpaperFiles()
        val meta = JSONObject()
            .put("wallpaperId", p.getString("wallpaper_id", null) ?: JSONObject.NULL)
            .put("currentImage", current?.let { "images/$it" } ?: JSONObject.NULL)
            .put("images", JSONArray(files.map { "images/${it.name}" }))
        val out = linkedMapOf("wallpaper.json" to doc("wallpaper", meta))
        files.forEach { out["images/${it.name}"] = it.readBytes() }
        return out
    }

    private fun scriptDir() = File(app.filesDir, "userscripts")
    private fun scriptIndex(): JSONArray = rawArray(prefs("luoyue_scripts"), "scripts_index_v2")

    private fun scripts(): Map<String, ByteArray> {
        val index = scriptIndex()
        val out = linkedMapOf("scripts.json" to doc("scripts", JSONObject().put("scripts", index)))
        for (i in 0 until index.length()) {
            val id = index.optJSONObject(i)?.optString("id")?.takeIf { it.isNotBlank() && !it.contains('/') } ?: continue
            val f = File(scriptDir(), "$id.user.js")
            if (f.isFile) out["sources/$id.user.js"] = f.readBytes()
        }
        return out
    }

    private fun rawArray(p: SharedPreferences, key: String): JSONArray =
        p.getString(key, null)?.let { runCatching { JSONArray(it) }.getOrNull() } ?: JSONArray()

    private fun doc(kind: String, body: JSONObject): ByteArray =
        body.put("kind", kind).put("schemaVersion", BackupFormat.SCHEMA_VERSION).toString(2).toByteArray(Charsets.UTF_8)

    companion object {
        /** SharedPreferences 原样导出，带类型，便于日后导入还原。 */
        fun prefsDump(p: SharedPreferences): JSONObject {
            val values = JSONObject()
            p.all.toSortedMap().forEach { (k, v) ->
                val (type, value) = when (v) {
                    is Boolean -> "boolean" to v
                    is Int -> "int" to v
                    is Long -> "long" to v
                    is Float -> "float" to v.toDouble()
                    is String -> "string" to v
                    is Set<*> -> "stringSet" to JSONArray(v.map { it.toString() }.sorted())
                    else -> return@forEach
                }
                values.put(k, JSONObject().put("type", type).put("value", value))
            }
            return JSONObject().put("values", values)
        }
    }
}
