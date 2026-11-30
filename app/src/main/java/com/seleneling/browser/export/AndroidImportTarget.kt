package com.seleneling.browser.export

import android.content.Context
import com.seleneling.browser.data.AppData
import com.seleneling.browser.data.Bookmark
import com.seleneling.browser.data.BookmarkFolder
import com.seleneling.browser.data.HistoryEntry
import com.seleneling.browser.data.ReadingListItem
import com.seleneling.browser.script.UserScriptStore
import com.seleneling.browser.settings.SettingsStore
import com.seleneling.browser.vault.ExportedCredential
import com.seleneling.browser.vault.PasswordVault
import com.seleneling.browser.wallpaper.WallpaperChoice
import com.seleneling.browser.wallpaper.WallpaperPresets
import com.seleneling.browser.wallpaper.WallpaperStore
import java.io.File

/**
 * 生产导入目标：把 [DataImporter] 解析出的数据写回各仓库。只在后台线程调用。
 * 合并语义：不清空现有数据；书签/历史/阅读列表/脚本按去重规则合并，设置按备份值覆盖，
 * 保险箱同 origin + 用户名覆盖密码。
 */
class AndroidImportTarget(context: Context) : ImportTarget {
    private val app = context.applicationContext

    override fun applySettings(values: Map<String, TypedSetting>): Int {
        val prefs = app.getSharedPreferences("luoyue_settings", Context.MODE_PRIVATE)
        val e = prefs.edit()
        values.forEach { (k, v) -> putTyped(e, k, v) }
        e.apply()
        SettingsStore.get(app).reload()
        return values.size
    }

    /** 按导出时的类型写回一个键（与 [AndroidExportSource.prefsDump] 的 type 字段对应）。 */
    private fun putTyped(e: android.content.SharedPreferences.Editor, k: String, v: TypedSetting) {
        when (v) {
            is TypedSetting.Bool -> e.putBoolean(k, v.value)
            is TypedSetting.IntVal -> e.putInt(k, v.value)
            is TypedSetting.LongVal -> e.putLong(k, v.value)
            is TypedSetting.FloatVal -> e.putFloat(k, v.value)
            is TypedSetting.Str -> e.putString(k, v.value)
            is TypedSetting.StrSet -> e.putStringSet(k, v.value)
        }
    }

    override fun applyTranslate(values: Map<String, TypedSetting>, memory: ByteArray?): Int {
        val prefs = app.getSharedPreferences("luoyue_translate_prefs", Context.MODE_PRIVATE)
        val e = prefs.edit()
        values.forEach { (k, v) -> putTyped(e, k, v) }
        e.apply()
        if (memory != null) {
            runCatching { File(app.filesDir, "luoyue_translate_memory.json").writeBytes(memory) }
        }
        com.seleneling.browser.translate.TranslateStore.get(app).reload()
        com.seleneling.browser.translate.TranslateMemoryCache.get(app).reload()
        return values.size + if (memory != null) 1 else 0
    }

    override fun applyCookies(cookies: List<ImportedCookie>): Int {
        val cm = runCatching { android.webkit.CookieManager.getInstance() }.getOrNull() ?: return 0
        var n = 0
        for (c in cookies) {
            // CookieManager.setCookie/flush 会自行封送到 WebView 的 Cookie 线程，
            // 导入线程直接调用即可（不需要切回主线程再等它）。
            runCatching { cm.setCookie("https://${c.host}", c.cookie) }.onSuccess { n++ }
        }
        runCatching { cm.flush() }
        return n
    }

    override fun applyAdblock(values: Map<String, TypedSetting>, files: Map<String, ByteArray>): Int {
        val prefs = app.getSharedPreferences("luoyue_adblock", Context.MODE_PRIVATE)
        val e = prefs.edit()
        values.forEach { (k, v) -> putTyped(e, k, v) }
        e.apply()
        val dir = File(app.filesDir, "adblock").apply { mkdirs() }
        var written = 0
        files.forEach { (name, bytes) ->
            // 只收扁平文件名（<id>.txt / <id>.meta），防路径穿越；同 id 覆盖即更新该订阅的规则。
            val safe = name.substringAfterLast('/').takeIf {
                it.isNotBlank() && !it.contains("..") && (it.endsWith(".txt") || it.endsWith(".meta"))
            } ?: return@forEach
            runCatching { File(dir, safe).writeBytes(bytes) }.onSuccess { written++ }
        }
        com.seleneling.browser.privacy.adblock.AdblockEngine.get(app).reload()
        return values.size + written
    }

    override fun applyDownloads(rawJson: String): Int =
        com.seleneling.browser.download.PrefsDownloadStore.get(app).importJson(rawJson)

    override fun applyWallpaper(images: Map<String, ByteArray>, currentId: String?, currentImage: String?): Int {
        val dir = File(app.filesDir, "wallpapers").apply { mkdirs() }
        var written = 0
        images.forEach { (path, bytes) ->
            // 路径是类别内相对路径（images/xxx）；只取文件名，防路径穿越。
            val name = path.substringAfterLast('/').takeIf { it.isNotBlank() && !it.contains("..") } ?: return@forEach
            runCatching { File(dir, name).writeBytes(bytes) }.onSuccess { written++ }
        }
        val choice = when {
            currentId != null && WallpaperPresets.byId(currentId) != null ->
                WallpaperChoice.Preset(WallpaperPresets.byId(currentId)!!)
            currentId == "custom" && currentImage != null -> {
                val file = File(dir, currentImage.substringAfterLast('/'))
                if (file.exists()) WallpaperChoice.Custom(file.absolutePath) else null
            }
            else -> null
        }
        if (choice != null) WallpaperStore.get(app).apply(choice)
        return written
    }

    override fun applyHistory(entries: List<HistoryEntry>): Int =
        AppData.history(app).importMerged(entries)

    override fun applyBookmarks(bookmarks: List<Bookmark>, folders: List<BookmarkFolder>): Pair<Int, Int> =
        AppData.bookmarks(app).importMerged(bookmarks, folders)

    override fun applyReadingList(items: List<ReadingListItem>): Int =
        AppData.readingList(app).importMerged(items)

    override fun applyScripts(scripts: List<ImportedScript>): Int {
        val store = UserScriptStore.get(app)
        var added = 0
        for (s in scripts) {
            if (store.importInstalled(s.script, s.source)) added++
        }
        return added
    }

    override fun applyVault(credentials: List<ExportedCredential>): Int {
        val vault = PasswordVault.get(app)
        var n = 0
        for (c in credentials) {
            runCatching { vault.save(c.origin, c.url, c.username, c.password) }.onSuccess { n++ }
        }
        return n
    }
}
