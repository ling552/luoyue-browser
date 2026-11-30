package com.seleneling.browser.export

import com.seleneling.browser.data.Bookmark
import com.seleneling.browser.data.BookmarkFolder
import com.seleneling.browser.data.BookmarkMigration
import com.seleneling.browser.data.HistoryEntry
import com.seleneling.browser.data.ReadingListItem
import com.seleneling.browser.script.InstalledScript
import com.seleneling.browser.script.ScriptIndex
import com.seleneling.browser.vault.ExportedCredential
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

/**
 * 导入备份（v1 格式，与 [DataExporter] 对应）。只在后台线程调用。
 *
 * - 备份是 [DataExporter] 写出的 zip：manifest.json + 各类别文件 + 保险箱密文。
 * - 导入前先 [inspect]：校验格式、schemaVersion、每个文件的 SHA-256，并解析出预览；
 *   再按用户勾选的类别 [import] 写入。默认 [ImportMode.ADD] 合并写入（不清空现有数据，
 *   见各 [ImportTarget] 方法）；[ImportMode.REPLACE] 则在 parse 成功后先清空已选分类的
 *   本机数据再写入。
 * - 保险箱密文用备份密码解密；密码不对抛 [ImportFailure.WrongPassword]。
 * - 密码只以 CharArray 传给解密，用完由调用方清零；解密出的明文只在内存里。
 */
sealed class ImportFailure(message: String) : Exception(message) {
    /** 不是 zip、没有 manifest.json、或格式名不对。 */
    class NotABackup : ImportFailure("不是落月浏览器备份文件")

    /** schemaVersion 高于当前能解析的版本。 */
    class UnsupportedVersion(val version: Int) : ImportFailure("备份版本过新，请更新落月浏览器后重试")

    /** manifest 列出的文件缺失、大小或 SHA-256 对不上、JSON 解析失败。 */
    class Corrupt(message: String = "备份文件已损坏") : ImportFailure(message)

    /** 保险箱密码不对（解密失败）。 */
    class WrongPassword : ImportFailure("备份密码不正确")
}

/** 设置里一个键的类型化取值（与导出 [AndroidExportSource.prefsDump] 的 type 字段对应）。 */
sealed interface TypedSetting {
    data class Bool(val value: Boolean) : TypedSetting
    data class IntVal(val value: Int) : TypedSetting
    data class LongVal(val value: Long) : TypedSetting
    data class FloatVal(val value: Float) : TypedSetting
    data class Str(val value: String) : TypedSetting
    data class StrSet(val value: Set<String>) : TypedSetting
}

/** 导入的脚本：索引里的元数据 + 正文。 */
data class ImportedScript(val script: InstalledScript, val source: ByteArray) {
    override fun toString(): String = "ImportedScript(${script.id}, ${script.meta.name})"
}

/** 备份里一个类别的预览（导入前给用户确认用）。 */
data class ImportCategoryPreview(val category: ExportCategory, val count: Int)

data class BackupPreview(
    val appVersionName: String?,
    val createdAt: String?,
    val categories: List<ImportCategoryPreview>,
    val hasVault: Boolean,
    val vaultCount: Int,
)

/** 导入方式（0.3.20）：ADD 把备份数据加进现有数据（去重合并，现有数据保留）；REPLACE 先清空已选分类的本机数据再写入。 */
enum class ImportMode { ADD, REPLACE }

/** 每类别导入结果：新增条数。保险箱 [vaultSkipped] 是解密后字段缺失而跳过的条数。 */
data class ImportResult(
    val perCategory: Map<ExportCategory, Int>,
    val vaultSkipped: Int = 0,
    /** 本次导入用的方式（完成页提示用）。 */
    val mode: ImportMode = ImportMode.ADD,
) {
    val total: Int get() = perCategory.values.sum()
}

/** 备份里的一个 Cookie：所属 host + 单条 "name=value"。导入后变为会话 Cookie，HttpOnly 丢了。 */
data class ImportedCookie(val host: String, val cookie: String)

/** 备份里的翻译配置：prefs 全量 + 翻译记忆文件（可选）。API Key 不在备份里。 */
data class ImportedTranslate(val values: Map<String, TypedSetting>, val memory: ByteArray?)

/** 备份里的广告拦截配置：prefs 全量 + 规则文件（类别内相对路径 → 内容，如 "rules/<id>.txt"）。 */
data class ImportedAdblock(val values: Map<String, TypedSetting>, val files: Map<String, ByteArray>)

/** 备份里的下载记录：过滤后的记录 JSON + 条数（未保留的隐身记录已去掉）。 */
data class ImportedDownloads(val rawJson: String, val count: Int)

/** 导入的落盘目标（生产接各仓库；测试用假实现）。默认合并语义见各方法；覆盖模式先调 [clearCategories] 再写。 */
interface ImportTarget {
    /** 设置：按导出时的类型原样写回同名键（覆盖），然后重读进内存。返回恢复的键数。 */
    fun applySettings(values: Map<String, TypedSetting>): Int

    /** 壁纸：图片写进应用私有目录，当前壁纸按备份里的选择恢复。返回写入的图片数。 */
    fun applyWallpaper(images: Map<String, ByteArray>, currentId: String?, currentImage: String?): Int

    /** 历史：按网址合并。返回新增条数。 */
    fun applyHistory(entries: List<HistoryEntry>): Int

    /** 书签与文件夹：按网址/ id 合并。返回新增书签数与新增文件夹数。 */
    fun applyBookmarks(bookmarks: List<Bookmark>, folders: List<BookmarkFolder>): Pair<Int, Int>

    /** 稍后阅读：按网址合并。返回新增条数。 */
    fun applyReadingList(items: List<ReadingListItem>): Int

    /** 脚本：按 id 与同名同命名空间去重。返回新增个数。 */
    fun applyScripts(scripts: List<ImportedScript>): Int

    /** 保险箱：同 origin + 用户名覆盖密码。返回写入条数。 */
    fun applyVault(credentials: List<ExportedCredential>): Int

    /** 翻译配置：值写回 luoyue_translate_prefs（覆盖），记忆文件写回 filesDir，然后重读进内存。返回恢复的键数（记忆文件算 1）。 */
    fun applyTranslate(values: Map<String, TypedSetting>, memory: ByteArray?): Int

    /** 网页 Cookie：逐条 setCookie，完成后 flush。返回成功写入的条数。导入后都是会话 Cookie。 */
    fun applyCookies(cookies: List<ImportedCookie>): Int

    /** 广告拦截：prefs 写回（覆盖）+ 规则文件拷回 filesDir/adblock/，然后重读进内存。返回恢复的键数与文件数之和。 */
    fun applyAdblock(values: Map<String, TypedSetting>, files: Map<String, ByteArray>): Int

    /** 下载记录：记录 JSON 写回 luoyue_downloads 并重读进内存。返回恢复的条数。只导记录，不导文件本身。 */
    fun applyDownloads(rawJson: String): Int

    /** 下载记录（添加模式）：把备份记录按 id 去重合并进现有记录。返回新增条数。 */
    fun applyDownloadsMerged(rawJson: String): Int

    /**
     * 覆盖导入前清空所选分类的本机数据。调用方保证在 parse 成功后、写入前调用；
     * 清空与写入在同一后台任务里连续做。下载记录不走这里：[applyDownloads] 本来就是整段替换。
     */
    fun clearCategories(categories: Set<ExportCategory>)

    /** 各分类本机已有数据的条数（只含条数 > 0 的分类；Cookie 是按历史/书签里的域名探测的估计值）。 */
    fun existingCounts(): Map<ExportCategory, Int>
}

class DataImporter(private val target: ImportTarget) {
    /** 解析并校验整个备份（不写任何数据）。 */
    fun inspect(zipBytes: ByteArray): BackupPreview {
        val parsed = parse(zipBytes, vaultPassword = null)
        return BackupPreview(
            appVersionName = parsed.appVersionName,
            createdAt = parsed.createdAt,
            categories = parsed.categories.map { (cat, count) -> ImportCategoryPreview(cat, count) },
            hasVault = parsed.vaultCount > 0 || parsed.hasVaultFile,
            vaultCount = parsed.vaultCount,
        )
    }

    /**
     * 按选择导入。调用前须已 inspect 过（同一份 zipBytes）。vaultPassword 仅在导入保险箱时需要。
     * [mode] 为 REPLACE 时：parse 成功后先清空已选分类的本机数据再写入——密码错误时 parse 抛错，
     * 清空不会发生；ADD（默认）保持原有合并语义。
     */
    fun import(zipBytes: ByteArray, selection: Set<ExportCategory>, vaultPassword: CharArray?, mode: ImportMode = ImportMode.ADD): ImportResult {
        if (ExportCategory.VAULT in selection) requireNotNull(vaultPassword) { "vault password required" }
        val parsed = parse(zipBytes, vaultPassword = if (ExportCategory.VAULT in selection) vaultPassword else null)
        val counts = LinkedHashMap<ExportCategory, Int>()
        var vaultSkipped = 0
        if (mode == ImportMode.REPLACE) {
            // 关键顺序：parse 已成功（含保险箱密码解密通过）才清空；只清备份里有、又被勾选的分类。
            // 下载记录不走清空：applyDownloads 本来就是整段替换。
            val toClear = parsed.categories.map { it.first }
                .filter { it in selection && it != ExportCategory.DOWNLOADS }.toSet()
            if (toClear.isNotEmpty()) target.clearCategories(toClear)
        }
        for ((cat, _) in parsed.categories) {
            if (cat !in selection) continue
            when (cat) {
                ExportCategory.SETTINGS -> parsed.settings?.let { counts[cat] = target.applySettings(it) }
                ExportCategory.WALLPAPER -> parsed.wallpaper?.let { counts[cat] = target.applyWallpaper(it.images, it.currentId, it.currentImage) }
                ExportCategory.HISTORY -> parsed.history?.let { counts[cat] = target.applyHistory(it) }
                ExportCategory.BOOKMARKS -> parsed.bookmarks?.let { (b, f, r) ->
                    val (nb, nf) = target.applyBookmarks(b, f)
                    val nr = target.applyReadingList(r)
                    counts[cat] = nb + nf + nr
                }
                ExportCategory.SCRIPTS -> parsed.scripts?.let { counts[cat] = target.applyScripts(it) }
                ExportCategory.VAULT -> {
                    val creds = parsed.vaultCredentials
                        ?: throw ImportFailure.WrongPassword()
                    counts[cat] = target.applyVault(creds)
                    vaultSkipped = parsed.vaultSkipped
                }
                ExportCategory.TRANSLATE -> parsed.translate?.let { counts[cat] = target.applyTranslate(it.values, it.memory) }
                ExportCategory.COOKIES -> parsed.cookies?.let { counts[cat] = target.applyCookies(it) }
                ExportCategory.ADBLOCK -> parsed.adblock?.let { counts[cat] = target.applyAdblock(it.values, it.files) }
                ExportCategory.DOWNLOADS -> parsed.downloads?.let {
                    counts[cat] = if (mode == ImportMode.REPLACE) target.applyDownloads(it.rawJson)
                    else target.applyDownloadsMerged(it.rawJson)
                }
            }
        }
        return ImportResult(counts, vaultSkipped, mode)
    }

    private class ParsedBackup(
        val appVersionName: String?,
        val createdAt: String?,
        /** 备份里有的类别（按 manifest 顺序）与预览条数。 */
        val categories: List<Pair<ExportCategory, Int>>,
        val settings: Map<String, TypedSetting>?,
        val wallpaper: WallpaperData?,
        val history: List<HistoryEntry>?,
        val bookmarks: Triple<List<Bookmark>, List<BookmarkFolder>, List<ReadingListItem>>?,
        val scripts: List<ImportedScript>?,
        val translate: ImportedTranslate?,
        val cookies: List<ImportedCookie>?,
        val adblock: ImportedAdblock?,
        val downloads: ImportedDownloads?,
        val hasVaultFile: Boolean,
        val vaultCount: Int,
        val vaultCredentials: List<ExportedCredential>?,
        val vaultSkipped: Int,
    )

    private class WallpaperData(
        val images: Map<String, ByteArray>,
        val currentId: String?,
        val currentImage: String?,
    )

    private fun parse(zipBytes: ByteArray, vaultPassword: CharArray?): ParsedBackup {
        val files = unzip(zipBytes)
        val manifestBytes = files[BackupFormat.MANIFEST] ?: throw ImportFailure.NotABackup()
        val manifest = runCatching { JSONObject(String(manifestBytes, Charsets.UTF_8)) }
            .getOrNull() ?: throw ImportFailure.NotABackup()
        if (manifest.optString("format") != BackupFormat.FORMAT) throw ImportFailure.NotABackup()
        val schemaVersion = manifest.optInt("schemaVersion", -1)
        if (schemaVersion > BackupFormat.SCHEMA_VERSION) throw ImportFailure.UnsupportedVersion(schemaVersion)
        if (schemaVersion < BackupFormat.SCHEMA_VERSION) throw ImportFailure.Corrupt()
        // manifest 列出的每个文件必须存在、大小与 SHA-256 对得上。
        val listed = manifest.optJSONArray("files") ?: JSONArray()
        for (i in 0 until listed.length()) {
            val f = listed.optJSONObject(i) ?: throw ImportFailure.Corrupt()
            val path = f.optString("path")
            val bytes = files[path] ?: throw ImportFailure.Corrupt("备份文件缺失：$path")
            if (bytes.size != f.optInt("size", -1)) throw ImportFailure.Corrupt("备份文件已损坏")
            if (BackupFormat.sha256Hex(bytes) != f.optString("sha256")) throw ImportFailure.Corrupt("备份文件已损坏")
        }
        val appVersionName = manifest.optJSONObject("app")?.optString("versionName")
        val createdAt = manifest.optString("createdAt").ifBlank { null }
        val manifestCategories = manifest.optJSONArray("categories")?.let { arr ->
            (0 until arr.length()).mapNotNull { i ->
                ExportCategory.entries.firstOrNull { it.id == arr.optString(i) }
            }
        }.orEmpty()
        val vaultMeta = manifest.optJSONObject("vault")
        val hasVaultFile = files.containsKey(BackupFormat.VAULT_FILE)
        if (vaultMeta != null && !hasVaultFile) throw ImportFailure.Corrupt("备份文件缺失：${BackupFormat.VAULT_FILE}")
        if (hasVaultFile && vaultMeta == null) throw ImportFailure.Corrupt("备份文件已损坏")

        var settings: Map<String, TypedSetting>? = null
        var wallpaper: WallpaperData? = null
        var history: List<HistoryEntry>? = null
        var bookmarks: Triple<List<Bookmark>, List<BookmarkFolder>, List<ReadingListItem>>? = null
        var scripts: List<ImportedScript>? = null
        var translate: ImportedTranslate? = null
        var cookies: List<ImportedCookie>? = null
        var adblock: ImportedAdblock? = null
        var downloads: ImportedDownloads? = null
        var vaultCredentials: List<ExportedCredential>? = null
        var vaultSkipped = 0
        val vaultCount = vaultMeta?.optInt("count", 0) ?: 0
        val counts = LinkedHashMap<ExportCategory, Int>()
        for (cat in manifestCategories) {
            when (cat) {
                ExportCategory.SETTINGS -> {
                    settings = parseSettings(files["settings/settings.json"] ?: throw ImportFailure.Corrupt("备份文件缺失：settings/settings.json"))
                    counts[cat] = settings.size
                }
                ExportCategory.WALLPAPER -> {
                    wallpaper = parseWallpaper(files)
                    counts[cat] = wallpaper.images.size
                }
                ExportCategory.HISTORY -> {
                    history = parseHistory(files["history/history.json"] ?: throw ImportFailure.Corrupt("备份文件缺失：history/history.json"))
                    counts[cat] = history.size
                }
                ExportCategory.BOOKMARKS -> {
                    bookmarks = parseBookmarks(files["bookmarks/bookmarks.json"] ?: throw ImportFailure.Corrupt("备份文件缺失：bookmarks/bookmarks.json"))
                    counts[cat] = bookmarks.first.size + bookmarks.second.size + bookmarks.third.size
                }
                ExportCategory.SCRIPTS -> {
                    scripts = parseScripts(files)
                    counts[cat] = scripts.size
                }
                ExportCategory.TRANSLATE -> {
                    translate = parseTranslate(files)
                    counts[cat] = translate.values.size + if (translate.memory != null) 1 else 0
                }
                ExportCategory.COOKIES -> {
                    cookies = parseCookies(files["cookies/cookies.json"] ?: throw ImportFailure.Corrupt("备份文件缺失：cookies/cookies.json"))
                    counts[cat] = cookies.size
                }
                ExportCategory.ADBLOCK -> {
                    adblock = parseAdblock(files)
                    counts[cat] = adblock.values.size + adblock.files.size
                }
                ExportCategory.DOWNLOADS -> {
                    downloads = parseDownloads(files["downloads/downloads.json"] ?: throw ImportFailure.Corrupt("备份文件缺失：downloads/downloads.json"))
                    counts[cat] = downloads.count
                }
                ExportCategory.VAULT -> {
                    counts[cat] = vaultCount
                    if (vaultPassword != null && vaultMeta != null) {
                        val sealed = VaultExportCrypto.Sealed(
                            files.getValue(BackupFormat.VAULT_FILE),
                            java.util.Base64.getDecoder().decode(vaultMeta.getString("salt")),
                            java.util.Base64.getDecoder().decode(vaultMeta.getString("nonce")),
                            vaultMeta.getInt("iterations"),
                        )
                        val plain = try {
                            VaultExportCrypto.open(sealed, vaultPassword)
                        } catch (e: VaultExportCrypto.WrongPasswordException) {
                            throw ImportFailure.WrongPassword()
                        } catch (e: Exception) {
                            throw ImportFailure.Corrupt("备份文件已损坏")
                        }
                        val (creds, skipped) = parseVaultCredentials(plain)
                        plain.fill(0)
                        vaultCredentials = creds
                        vaultSkipped = skipped
                    }
                }
            }
        }
        return ParsedBackup(
            appVersionName = appVersionName,
            createdAt = createdAt,
            categories = manifestCategories.map { it to (counts[it] ?: 0) },
            settings = settings,
            wallpaper = wallpaper,
            history = history,
            bookmarks = bookmarks,
            scripts = scripts,
            translate = translate,
            cookies = cookies,
            adblock = adblock,
            downloads = downloads,
            hasVaultFile = hasVaultFile,
            vaultCount = vaultCount,
            vaultCredentials = vaultCredentials,
            vaultSkipped = vaultSkipped,
        )
    }

    private fun unzip(zipBytes: ByteArray): Map<String, ByteArray> {
        val out = LinkedHashMap<String, ByteArray>()
        try {
            ZipInputStream(ByteArrayInputStream(zipBytes)).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    if (e.isDirectory) continue
                    // 防 Zip Slip：只收相对路径、且不含 ..
                    val name = e.name.trimStart('/')
                    if (name.isBlank() || ".." in name) throw ImportFailure.Corrupt("备份文件已损坏")
                    val buf = ByteArrayOutputStream()
                    z.copyTo(buf)
                    out[name] = buf.toByteArray()
                }
            }
        } catch (e: ImportFailure) {
            throw e
        } catch (_: Exception) {
            throw ImportFailure.NotABackup()
        }
        return out
    }

    private fun parseSettings(bytes: ByteArray): Map<String, TypedSetting> {
        val root = runCatching { JSONObject(String(bytes, Charsets.UTF_8)) }.getOrNull()
            ?: throw ImportFailure.Corrupt("备份文件已损坏")
        val values = root.optJSONObject("values") ?: return emptyMap()
        val out = LinkedHashMap<String, TypedSetting>()
        values.keys().forEach { key ->
            val o = values.optJSONObject(key) ?: return@forEach
            val v = o.opt("value")
            val parsed: TypedSetting? = when (o.optString("type")) {
                "boolean" -> (v as? Boolean)?.let { TypedSetting.Bool(it) }
                "int" -> (v as? Number)?.let { TypedSetting.IntVal(it.toInt()) }
                "long" -> (v as? Number)?.let { TypedSetting.LongVal(it.toLong()) }
                "float" -> (v as? Number)?.let { TypedSetting.FloatVal(it.toFloat()) }
                "string" -> (v as? String)?.let { TypedSetting.Str(it) }
                "stringSet" -> (v as? JSONArray)?.let {
                    TypedSetting.StrSet((0 until it.length()).map { i -> it.optString(i) }.toSet())
                }
                else -> null
            }
            if (parsed != null) out[key] = parsed
        }
        return out
    }

    private fun parseWallpaper(files: Map<String, ByteArray>): WallpaperData {
        val bytes = files["wallpaper/wallpaper.json"] ?: throw ImportFailure.Corrupt("备份文件缺失：wallpaper/wallpaper.json")
        val root = runCatching { JSONObject(String(bytes, Charsets.UTF_8)) }.getOrNull()
            ?: throw ImportFailure.Corrupt("备份文件已损坏")
        val images = LinkedHashMap<String, ByteArray>()
        val listed = root.optJSONArray("images")
        for (i in 0 until (listed?.length() ?: 0)) {
            // wallpaper.json 里的路径是类别内相对路径（images/xxx），压缩包里是 wallpaper/images/xxx。
            val path = listed!!.optString(i)
            val zipPath = "wallpaper/$path"
            images[path] = files[zipPath] ?: throw ImportFailure.Corrupt("备份文件缺失：$zipPath")
        }
        val currentId = root.optString("wallpaperId").ifBlank { null }
        val currentImage = root.optString("currentImage").ifBlank { null }
        return WallpaperData(images, currentId, currentImage)
    }

    private fun parseHistory(bytes: ByteArray): List<HistoryEntry> {
        val root = runCatching { JSONObject(String(bytes, Charsets.UTF_8)) }.getOrNull()
            ?: throw ImportFailure.Corrupt("备份文件已损坏")
        val arr = root.optJSONArray("items") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val url = o.optString("url").ifBlank { return@mapNotNull null }
            HistoryEntry(url, o.optString("title"), o.optLong("at"), o.optInt("n", 1).coerceAtLeast(1))
        }
    }

    private fun parseBookmarks(bytes: ByteArray): Triple<List<Bookmark>, List<BookmarkFolder>, List<ReadingListItem>> {
        val root = runCatching { JSONObject(String(bytes, Charsets.UTF_8)) }.getOrNull()
            ?: throw ImportFailure.Corrupt("备份文件已损坏")
        val bookmarks = (root.optJSONArray("bookmarks") ?: JSONArray()).let { arr ->
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val url = o.optString("url").ifBlank { return@mapNotNull null }
                Bookmark(
                    id = o.optLong("id"),
                    title = o.optString("title"),
                    url = url,
                    folder = o.optString("folder").ifBlank { null },
                    isFavorite = BookmarkMigration.isFavorite(o),
                    tileColor = if (o.has("color")) o.optLong("color") else null,
                    tileLabel = o.optString("label").ifBlank { null },
                    createdAt = o.optLong("created"),
                    folderId = if (o.has("folderId") && !o.isNull("folderId")) o.optLong("folderId") else null,
                    favoriteOrder = BookmarkMigration.favoriteOrder(o, i),
                )
            }
        }
        val folders = (root.optJSONArray("folders") ?: JSONArray()).let { arr ->
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                BookmarkFolder(
                    id = o.optLong("id"),
                    name = o.optString("name"),
                    parentId = if (o.has("parent") && !o.isNull("parent")) o.optLong("parent").takeIf { it >= 0 } else null,
                    createdAt = o.optLong("created"),
                )
            }
        }
        val reading = (root.optJSONArray("readingList") ?: JSONArray()).let { arr ->
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val url = o.optString("url").ifBlank { return@mapNotNull null }
                ReadingListItem(url, o.optString("title"), o.optLong("at"), o.optBoolean("read"))
            }
        }
        return Triple(bookmarks, folders, reading)
    }

    private fun parseScripts(files: Map<String, ByteArray>): List<ImportedScript> {
        val bytes = files["scripts/scripts.json"] ?: throw ImportFailure.Corrupt("备份文件缺失：scripts/scripts.json")
        val root = runCatching { JSONObject(String(bytes, Charsets.UTF_8)) }.getOrNull()
            ?: throw ImportFailure.Corrupt("备份文件已损坏")
        val index = ScriptIndex.decode(root.optJSONArray("scripts")?.toString() ?: "[]")
        return index.mapNotNull { script ->
            val source = files["scripts/sources/${script.id}.user.js"]
                ?: throw ImportFailure.Corrupt("备份文件缺失：scripts/sources/${script.id}.user.js")
            ImportedScript(script, source)
        }
    }

    private fun parseTranslate(files: Map<String, ByteArray>): ImportedTranslate {
        // 翻译配置与设置是同一份 {"values": {...}} 格式，复用 parseSettings。
        val values = parseSettings(files["translate/translate.json"] ?: throw ImportFailure.Corrupt("备份文件缺失：translate/translate.json"))
        return ImportedTranslate(values, files["translate/memory.json"])
    }

    private fun parseCookies(bytes: ByteArray): List<ImportedCookie> {
        val root = runCatching { JSONObject(String(bytes, Charsets.UTF_8)) }.getOrNull()
            ?: throw ImportFailure.Corrupt("备份文件已损坏")
        val arr = root.optJSONArray("cookies") ?: return emptyList()
        val out = ArrayList<ImportedCookie>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val host = o.optString("host").ifBlank { continue }
            val items = o.optJSONArray("items") ?: continue
            for (j in 0 until items.length()) {
                val cookie = items.optString(j).ifBlank { continue }
                out += ImportedCookie(host, cookie)
            }
        }
        return out
    }

    private fun parseAdblock(files: Map<String, ByteArray>): ImportedAdblock {
        val values = parseSettings(files["adblock/adblock.json"] ?: throw ImportFailure.Corrupt("备份文件缺失：adblock/adblock.json"))
        val ruleFiles = LinkedHashMap<String, ByteArray>()
        for ((path, bytes) in files) {
            // 只收 adblock/rules/ 下的扁平文件名（<id>.txt / <id>.meta），防路径穿越。
            if (!path.startsWith("adblock/rules/")) continue
            val name = path.removePrefix("adblock/rules/")
            if (name.isBlank() || "/" in name || ".." in name) continue
            if (!name.endsWith(".txt") && !name.endsWith(".meta")) continue
            ruleFiles[name] = bytes
        }
        return ImportedAdblock(values, ruleFiles)
    }

    private fun parseDownloads(bytes: ByteArray): ImportedDownloads {
        val root = runCatching { JSONObject(String(bytes, Charsets.UTF_8)) }.getOrNull()
            ?: throw ImportFailure.Corrupt("备份文件已损坏")
        val arr = root.optJSONArray("items") ?: return ImportedDownloads("[]", 0)
        // 未保留的隐身记录不导入（与导出一致）；过滤后重新序列化，条数按过滤后的算。
        val filtered = com.seleneling.browser.download.DownloadRecords.filterIncognito(arr.toString())
        val count = runCatching { JSONArray(filtered).length() }.getOrDefault(0)
        return ImportedDownloads(filtered, count)
    }

    private fun parseVaultCredentials(plain: ByteArray): Pair<List<ExportedCredential>, Int> {
        val root = runCatching { JSONObject(String(plain, Charsets.UTF_8)) }.getOrNull()
            ?: throw ImportFailure.Corrupt("备份文件已损坏")
        val arr = root.optJSONArray("entries") ?: return emptyList<ExportedCredential>() to 0
        var skipped = 0
        val creds = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i)
            if (o == null) {
                skipped++
                return@mapNotNull null
            }
            val origin = o.optString("origin").ifBlank { skipped++; return@mapNotNull null }
            val username = o.optString("username").ifBlank { skipped++; return@mapNotNull null }
            val password = o.optString("password")
            if (password.isEmpty()) {
                skipped++
                return@mapNotNull null
            }
            ExportedCredential(origin, o.optString("url"), username, password, o.optLong("created"), o.optLong("updated"))
        }
        return creds to skipped
    }
}
