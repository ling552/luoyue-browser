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
 * 保险箱同 origin + 用户名覆盖密码。覆盖模式（[ImportMode.REPLACE]）先调
 * [clearCategories] 清空已选分类的本机数据再写入；下载记录不走清空，
 * [applyDownloads] 本来就是整段替换。
 */
class AndroidImportTarget(context: Context) : ImportTarget {
    private val app = context.applicationContext

    override fun clearCategories(categories: Set<ExportCategory>) {
        for (cat in categories) {
            when (cat) {
                ExportCategory.SETTINGS -> {
                    // 备份里没有的键也会被清掉（文案里已说明）。
                    app.getSharedPreferences("luoyue_settings", Context.MODE_PRIVATE).edit().clear().apply()
                    SettingsStore.get(app).reload()
                }
                ExportCategory.WALLPAPER -> {
                    // apply(None) 把壁纸重置为默认、清掉 luoyue_wallpaper 的选择，
                    // 并删掉 wallpapers 下除 pending* 预览外的全部图片。
                    WallpaperStore.get(app).apply(WallpaperChoice.None)
                }
                ExportCategory.HISTORY -> AppData.history(app).clear()
                ExportCategory.BOOKMARKS -> {
                    AppData.bookmarks(app).clear()
                    AppData.readingList(app).clear()
                }
                ExportCategory.SCRIPTS -> UserScriptStore.get(app).clearAll()
                ExportCategory.VAULT -> PasswordVault.get(app).clearAll()
                ExportCategory.TRANSLATE -> {
                    app.getSharedPreferences("luoyue_translate_prefs", Context.MODE_PRIVATE).edit().clear().apply()
                    // 备份里没有翻译记忆文件时也要删掉本机的（applyTranslate 只在备份有时才写回）。
                    com.seleneling.browser.translate.TranslateMemoryCache.get(app).clearAll()
                    com.seleneling.browser.translate.TranslateStore.get(app).reload()
                }
                ExportCategory.COOKIES -> clearCookiesSync()
                ExportCategory.ADBLOCK -> {
                    app.getSharedPreferences("luoyue_adblock", Context.MODE_PRIVATE).edit().clear().apply()
                    File(app.filesDir, "adblock").listFiles()
                        ?.filter { it.isFile && (it.name.endsWith(".txt") || it.name.endsWith(".meta")) }
                        ?.forEach { it.delete() }
                    com.seleneling.browser.privacy.adblock.AdblockEngine.get(app).reload()
                }
                // 下载记录不走这里：applyDownloads 本来就是整段替换。
                ExportCategory.DOWNLOADS -> Unit
            }
        }
    }

    override fun existingCounts(): Map<ExportCategory, Int> {
        val out = LinkedHashMap<ExportCategory, Int>()
        fun put(cat: ExportCategory, n: Int) { if (n > 0) out[cat] = n }
        put(ExportCategory.SETTINGS, app.getSharedPreferences("luoyue_settings", Context.MODE_PRIVATE).all.size)
        put(ExportCategory.WALLPAPER, File(app.filesDir, "wallpapers").listFiles()
            ?.count { it.isFile && !it.name.startsWith("pending") } ?: 0)
        put(ExportCategory.HISTORY, AppData.history(app).entries.value.size)
        val bookmarks = AppData.bookmarks(app)
        put(ExportCategory.BOOKMARKS,
            bookmarks.bookmarks.value.size + bookmarks.folders.value.size + AppData.readingList(app).items.value.size)
        put(ExportCategory.VAULT, PasswordVault.get(app).count)
        put(ExportCategory.SCRIPTS, UserScriptStore.get(app).scripts.value.size)
        val translatePrefs = app.getSharedPreferences("luoyue_translate_prefs", Context.MODE_PRIVATE)
        put(ExportCategory.TRANSLATE, translatePrefs.all.size +
            if (File(app.filesDir, "luoyue_translate_memory.json").isFile) 1 else 0)
        put(ExportCategory.COOKIES, probeCookieCount())
        val adblockDir = File(app.filesDir, "adblock")
        put(ExportCategory.ADBLOCK, app.getSharedPreferences("luoyue_adblock", Context.MODE_PRIVATE).all.size +
            (adblockDir.listFiles()?.count { it.isFile && (it.name.endsWith(".txt") || it.name.endsWith(".meta")) } ?: 0))
        put(ExportCategory.DOWNLOADS, com.seleneling.browser.download.PrefsDownloadStore.get(app).all().size)
        return out
    }

    /**
     * Cookie 只能按历史/书签里的域名逐个 getCookie 探测（域名取法与导出侧一致）；
     * 探不到不代表没有——只要上过网（历史/书签里有域名）就至少按 1 条算，文案里单独说明这是探测值。
     */
    private fun probeCookieCount(): Int {
        val cm = runCatching { android.webkit.CookieManager.getInstance() }.getOrNull() ?: return 0
        val p = app.getSharedPreferences("luoyue_data", Context.MODE_PRIVATE)
        val hosts = LinkedHashSet<String>()
        for (key in listOf("history_json", "bookmarks_json")) {
            val raw = p.getString(key, null) ?: continue
            val arr = runCatching { org.json.JSONArray(raw) }.getOrNull() ?: continue
            for (i in 0 until arr.length()) {
                val url = arr.optJSONObject(i)?.optString("url") ?: continue
                runCatching { java.net.URI(url).host?.lowercase()?.trimEnd('.') }.getOrNull()
                    ?.takeIf { !it.isNullOrBlank() }?.let { hosts += it }
            }
        }
        var n = 0
        for (host in hosts) {
            val raw = runCatching { cm.getCookie("https://$host") }.getOrNull()?.takeIf { it.isNotBlank() } ?: continue
            n += raw.split("; ").count { it.isNotBlank() }
        }
        if (n == 0 && hosts.isNotEmpty()) n = 1
        return n
    }

    /** removeAllCookies 是异步回调：等回调完成再返回，否则清理可能吞掉刚写入的 Cookie。 */
    private fun clearCookiesSync() {
        val cm = runCatching { android.webkit.CookieManager.getInstance() }.getOrNull() ?: return
        val done = java.util.concurrent.CountDownLatch(1)
        runCatching { cm.removeAllCookies { done.countDown() } }
        done.await(10, java.util.concurrent.TimeUnit.SECONDS)
        runCatching { cm.flush() }
    }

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

    override fun applyDownloadsMerged(rawJson: String): Int =
        com.seleneling.browser.download.PrefsDownloadStore.get(app).importJsonMerged(rawJson)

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
