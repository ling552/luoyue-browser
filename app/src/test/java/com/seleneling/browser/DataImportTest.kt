package com.seleneling.browser

import com.seleneling.browser.data.Bookmark
import com.seleneling.browser.data.BookmarkFolder
import com.seleneling.browser.data.HistoryEntry
import com.seleneling.browser.data.PrefsBookmarkRepository
import com.seleneling.browser.data.PrefsHistoryRepository
import com.seleneling.browser.data.PrefsReadingListRepository
import com.seleneling.browser.data.ReadingListItem
import com.seleneling.browser.download.PrefsDownloadStore
import com.seleneling.browser.export.AndroidImportTarget
import com.seleneling.browser.export.BackupFormat
import com.seleneling.browser.export.DataExporter
import com.seleneling.browser.export.DataImporter
import com.seleneling.browser.export.ExportCategory
import com.seleneling.browser.export.ExportSource
import com.seleneling.browser.export.ImportFailure
import com.seleneling.browser.export.ImportTarget
import com.seleneling.browser.export.ImportedCookie
import com.seleneling.browser.export.ImportedScript
import com.seleneling.browser.export.TypedSetting
import com.seleneling.browser.export.VaultExportCrypto
import com.seleneling.browser.privacy.adblock.AdblockEngine
import com.seleneling.browser.privacy.adblock.AdblockStore
import com.seleneling.browser.privacy.adblock.RequestType
import com.seleneling.browser.script.InstalledScript
import com.seleneling.browser.script.RunAt
import com.seleneling.browser.script.ScriptIndex
import com.seleneling.browser.script.UserScriptMeta
import com.seleneling.browser.script.UserScriptStore
import com.seleneling.browser.settings.SettingsStore
import com.seleneling.browser.translate.TranslateKeyStore
import com.seleneling.browser.translate.TranslateMemoryCache
import com.seleneling.browser.translate.TranslateStore
import com.seleneling.browser.translate.TranslateTargetLang
import com.seleneling.browser.vault.AesGcmVaultCipher
import com.seleneling.browser.vault.ExportedCredential
import com.seleneling.browser.vault.PasswordVault
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.KeyGenerator

/** 0.3.16：导入备份。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DataImportTest {
    @get:Rule val tmp = TemporaryFolder()
    private val secret = "hunter2-SECRET"
    private val backupPassword = "correct horse"

    private val scriptMeta = UserScriptMeta(
        name = "Test Script", namespace = "https://example.com", version = "1.0",
        matches = listOf("https://example.com/*"), runAt = RunAt.DOCUMENT_IDLE,
    )
    private val script = InstalledScript(
        id = "script-1", meta = scriptMeta, enabled = true,
        grantedHosts = setOf("example.com"), sourceUrl = "https://example.com/s.user.js",
        installedAt = 1000L, sizeBytes = 11L,
    )

    private val source = object : ExportSource {
        override fun files(category: ExportCategory): Map<String, ByteArray> = when (category) {
            ExportCategory.SETTINGS -> mapOf("settings.json" to """
                {"kind":"settings","schemaVersion":1,"values":{
                "themeMode":{"type":"string","value":"DARK"},
                "blockTrackers":{"type":"boolean","value":true},
                "textZoom":{"type":"int","value":120},
                "islandOffsetX":{"type":"long","value":5},
                "protectionExemptHosts":{"type":"stringSet","value":["a.com","b.com"]}} }""".trimIndent().toByteArray())
            ExportCategory.WALLPAPER -> mapOf(
                "wallpaper.json" to """{"kind":"wallpaper","schemaVersion":1,"wallpaperId":"custom","currentImage":"images/w1.jpg","images":["images/w1.jpg"]}""".toByteArray(),
                "images/w1.jpg" to byteArrayOf(1, 2, 3),
            )
            ExportCategory.HISTORY -> mapOf("history.json" to """
                {"kind":"history","schemaVersion":1,"items":[
                {"url":"https://a.com","title":"A","at":1000,"n":2},
                {"url":"https://b.com","title":"B","at":2000,"n":1}]}""".trimIndent().toByteArray())
            ExportCategory.BOOKMARKS -> mapOf("bookmarks.json" to """
                {"kind":"bookmarks","schemaVersion":1,
                "bookmarks":[{"id":7,"title":"A 站","url":"https://a.com","folder":"","fav":true,"favOrder":0,"created":1000,"folderId":3}],
                "folders":[{"id":3,"name":"工作","created":900}],
                "readingList":[{"url":"https://read.com","title":"读","at":1500,"read":false}]}""".trimIndent().toByteArray())
            ExportCategory.SCRIPTS -> mapOf(
                "scripts.json" to JSONObject().put("kind", "scripts").put("schemaVersion", 1)
                    .put("scripts", ScriptIndex.encode(listOf(script))).toString().toByteArray(),
                "sources/script-1.user.js" to "// test script".toByteArray(),
            )
            ExportCategory.VAULT -> emptyMap()
            ExportCategory.TRANSLATE -> mapOf(
                "translate.json" to """{"kind":"translate","schemaVersion":1,"values":{
                "display_mode":{"type":"string","value":"TRANSLATED_ONLY"},
                "target_lang":{"type":"string","value":"EN"},
                "active_engine":{"type":"string","value":"ai_custom"},
                "custom_providers":{"type":"string","value":"[{\"id\":\"ai_custom\",\"name\":\"我的供应商\",\"baseUrl\":\"https://api.example.com/v1\",\"model\":\"m1\",\"protocol\":\"OPENAI_COMPAT\"}]"}}}""".trimIndent().toByteArray(),
                "memory.json" to """{"example.com|ZH_CN":{"hello":"你好"}}""".toByteArray(),
            )
            ExportCategory.COOKIES -> mapOf("cookies.json" to """{"kind":"cookies","schemaVersion":1,"cookies":[
            {"host":"example.com","items":["session=abc123","theme=dark"]},
            {"host":"github.com","items":["user_session=xyz"]}]}""".trimIndent().toByteArray())
            ExportCategory.ADBLOCK -> mapOf(
                "adblock.json" to """{"kind":"adblock","schemaVersion":1,"values":{
                "enabled":{"type":"boolean","value":true},
                "user_rules":{"type":"string","value":"||example.com^"},
                "subscriptions":{"type":"string","value":"easylist\thttps://easylist.to/easylist/easylist.txt\tEasyList\t1\t1"}}}""".trimIndent().toByteArray(),
                "rules/easylist.txt" to "||ads.example.com^\n".toByteArray(),
                "rules/easylist.meta" to "1234567890\n\n\n5\n\nEasyList\n".toByteArray(),
            )
            ExportCategory.DOWNLOADS -> mapOf("downloads.json" to """{"kind":"downloads","schemaVersion":1,"items":[
            {"id":"d1","url":"https://example.com/a.zip","fileName":"a.zip","downloaded":100,"status":"COMPLETED","incognito":false,"keep":false,"created":1000},
            {"id":"d2","url":"https://example.com/b.zip","fileName":"b.zip","downloaded":0,"status":"FAILED","incognito":true,"keep":false,"created":2000}]}""".trimIndent().toByteArray())
        }
        override fun vaultCredentials(): List<ExportedCredential> =
            listOf(ExportedCredential("https://github.com", "https://github.com/login", "ling55", secret, 1, 2))
        override fun estimateBytes(category: ExportCategory) = 10L
    }

    private class RecordingTarget : ImportTarget {
        var settings: Map<String, TypedSetting>? = null
        var wallpaper: Triple<Map<String, ByteArray>, String?, String?>? = null
        var history: List<HistoryEntry>? = null
        var bookmarks: Pair<List<Bookmark>, List<BookmarkFolder>>? = null
        var reading: List<ReadingListItem>? = null
        var scripts: List<ImportedScript>? = null
        var vault: List<ExportedCredential>? = null
        var translate: Pair<Map<String, TypedSetting>, ByteArray?>? = null
        var cookies: List<com.seleneling.browser.export.ImportedCookie>? = null
        var adblock: Pair<Map<String, TypedSetting>, Map<String, ByteArray>>? = null
        var downloadsRaw: String? = null
        override fun applySettings(values: Map<String, TypedSetting>): Int { settings = values; return values.size }
        override fun applyWallpaper(images: Map<String, ByteArray>, currentId: String?, currentImage: String?): Int {
            wallpaper = Triple(images, currentId, currentImage); return images.size
        }
        override fun applyHistory(entries: List<HistoryEntry>): Int { history = entries; return entries.size }
        override fun applyBookmarks(bookmarks: List<Bookmark>, folders: List<BookmarkFolder>): Pair<Int, Int> {
            this.bookmarks = bookmarks to folders; return bookmarks.size to folders.size
        }
        override fun applyReadingList(items: List<ReadingListItem>): Int { reading = items; return items.size }
        override fun applyScripts(scripts: List<ImportedScript>): Int { this.scripts = scripts; return scripts.size }
        override fun applyVault(credentials: List<ExportedCredential>): Int { vault = credentials; return credentials.size }
        override fun applyTranslate(values: Map<String, TypedSetting>, memory: ByteArray?): Int {
            translate = values to memory; return values.size + if (memory != null) 1 else 0
        }
        override fun applyCookies(cookies: List<com.seleneling.browser.export.ImportedCookie>): Int {
            this.cookies = cookies; return cookies.size
        }
        override fun applyAdblock(values: Map<String, TypedSetting>, files: Map<String, ByteArray>): Int {
            adblock = values to files; return values.size + files.size
        }
        override fun applyDownloads(rawJson: String): Int {
            downloadsRaw = rawJson; return org.json.JSONArray(rawJson).length()
        }
    }

    private fun exportAll(): ByteArray {
        val buf = ByteArrayOutputStream()
        DataExporter(source, "0.3.15", 31, clock = { 1_795_852_800_000L }, iterations = VaultExportCrypto.MIN_ITERATIONS)
            .export(buf, ExportCategory.entries.toSet(), backupPassword.toCharArray())
        return buf.toByteArray()
    }

    private fun unzip(bytes: ByteArray): Map<String, ByteArray> {
        val out = linkedMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            while (true) { val e = z.nextEntry ?: break; out[e.name] = z.readBytes() }
        }
        return out
    }

    private fun rezip(files: Map<String, ByteArray>): ByteArray {
        val buf = ByteArrayOutputStream()
        ZipOutputStream(buf).use { z ->
            files.forEach { (name, bytes) -> z.putNextEntry(ZipEntry(name)); z.write(bytes); z.closeEntry() }
        }
        return buf.toByteArray()
    }

    @Test fun roundTripRestoresAllCategories() {
        val bytes = exportAll()
        val target = RecordingTarget()
        val importer = DataImporter(target)
        val preview = importer.inspect(bytes)
        assertEquals(10, preview.categories.size)
        assertTrue(preview.hasVault)
        assertEquals(1, preview.vaultCount)
        assertEquals("0.3.15", preview.appVersionName)
        val byCat = preview.categories.associate { it.category to it.count }
        assertEquals(5, byCat[ExportCategory.SETTINGS])
        assertEquals(1, byCat[ExportCategory.WALLPAPER])
        assertEquals(2, byCat[ExportCategory.HISTORY])
        assertEquals(3, byCat[ExportCategory.BOOKMARKS])
        assertEquals(1, byCat[ExportCategory.SCRIPTS])
        assertEquals(1, byCat[ExportCategory.VAULT])
        assertEquals(5, byCat[ExportCategory.TRANSLATE])
        assertEquals(3, byCat[ExportCategory.COOKIES])
        assertEquals(5, byCat[ExportCategory.ADBLOCK])
        assertEquals(1, byCat[ExportCategory.DOWNLOADS])

        val result = importer.import(bytes, ExportCategory.entries.toSet(), backupPassword.toCharArray())
        assertEquals(10, result.perCategory.size)
        assertEquals(0, result.vaultSkipped)
        val settings = target.settings!!
        assertEquals(TypedSetting.Str("DARK"), settings["themeMode"])
        assertEquals(TypedSetting.Bool(true), settings["blockTrackers"])
        assertEquals(TypedSetting.IntVal(120), settings["textZoom"])
        assertEquals(TypedSetting.LongVal(5L), settings["islandOffsetX"])
        assertEquals(TypedSetting.StrSet(setOf("a.com", "b.com")), settings["protectionExemptHosts"])
        assertEquals("custom", target.wallpaper!!.second)
        assertEquals("images/w1.jpg", target.wallpaper!!.third)
        assertEquals(byteArrayOf(1, 2, 3).toList(), target.wallpaper!!.first.getValue("images/w1.jpg").toList())
        assertEquals(listOf("https://a.com", "https://b.com"), target.history!!.map { it.url })
        assertEquals(2, target.history!!.first().visitCount)
        val (bm, folders) = target.bookmarks!!
        assertEquals("https://a.com", bm.single().url)
        assertEquals(true, bm.single().isFavorite)
        assertEquals(3L, folders.single().id)
        assertEquals("工作", folders.single().name)
        assertEquals("https://read.com", target.reading!!.single().url)
        val importedScript = target.scripts!!.single()
        assertEquals("script-1", importedScript.script.id)
        assertEquals("Test Script", importedScript.script.meta.name)
        assertEquals("// test script", String(importedScript.source))
        assertEquals("ling55", target.vault!!.single().username)
        assertEquals(secret, target.vault!!.single().password)
        val (trValues, trMemory) = target.translate!!
        assertEquals(TypedSetting.Str("TRANSLATED_ONLY"), trValues["display_mode"])
        assertEquals(TypedSetting.Str("EN"), trValues["target_lang"])
        assertEquals(TypedSetting.Str("ai_custom"), trValues["active_engine"])
        assertTrue(trValues["custom_providers"].toString().contains("ai_custom"))
        assertEquals("""{"example.com|ZH_CN":{"hello":"你好"}}""", String(trMemory!!))
        assertEquals(
            listOf("example.com" to "session=abc123", "example.com" to "theme=dark", "github.com" to "user_session=xyz"),
            target.cookies!!.map { it.host to it.cookie },
        )
        val (abValues, abFiles) = target.adblock!!
        assertEquals(TypedSetting.Bool(true), abValues["enabled"])
        assertEquals(TypedSetting.Str("||example.com^"), abValues["user_rules"])
        assertEquals("||ads.example.com^\n", String(abFiles.getValue("easylist.txt")))
        assertEquals("1234567890\n\n\n5\n\nEasyList\n", String(abFiles.getValue("easylist.meta")))
        // 下载记录里未保留的隐身记录（d2）不导入，只剩 d1。
        val dl = org.json.JSONArray(target.downloadsRaw!!)
        assertEquals(1, dl.length())
        assertEquals("d1", dl.getJSONObject(0).getString("id"))
    }

    @Test fun wrongPasswordFailsAndDoesNotTouchVault() {
        val bytes = exportAll()
        val target = RecordingTarget()
        val importer = DataImporter(target)
        try {
            importer.import(bytes, ExportCategory.entries.toSet(), "wrong password".toCharArray())
            fail("wrong password must fail")
        } catch (e: ImportFailure.WrongPassword) {
            assertEquals("备份密码不正确", e.message)
        }
        assertNull("保险箱解密失败时不得写入", target.vault)
    }

    @Test fun importWithoutVaultNeedsNoPassword() {
        val bytes = exportAll()
        val target = RecordingTarget()
        val importer = DataImporter(target)
        val result = importer.import(bytes, ExportCategory.entries.toSet() - ExportCategory.VAULT, null)
        assertFalse(result.perCategory.containsKey(ExportCategory.VAULT))
        assertNull(target.vault)
        assertNotNull(target.history)
    }

    @Test fun notABackupRejected() {
        val importer = DataImporter(RecordingTarget())
        assertFailsWithNotABackup { importer.inspect("not a zip at all".toByteArray()) }
        val emptyZip = rezip(emptyMap())
        assertFailsWithNotABackup { importer.inspect(emptyZip) }
        val wrongFormat = rezip(mapOf("manifest.json" to """{"format":"other","schemaVersion":1}""".toByteArray()))
        assertFailsWithNotABackup { importer.inspect(wrongFormat) }
    }

    private fun assertFailsWithNotABackup(block: () -> Unit) {
        try {
            block()
            fail("expected NotABackup")
        } catch (_: ImportFailure.NotABackup) {
        }
    }

    @Test fun unsupportedVersionRejected() {
        val manifest = """{"format":"luoyue-backup","schemaVersion":99,"categories":[],"files":[]}"""
        val bytes = rezip(mapOf("manifest.json" to manifest.toByteArray()))
        try {
            DataImporter(RecordingTarget()).inspect(bytes)
            fail("expected UnsupportedVersion")
        } catch (e: ImportFailure.UnsupportedVersion) {
            assertEquals(99, e.version)
        }
    }

    @Test fun tamperedFileRejectedByHash() {
        val files = unzip(exportAll()).toMutableMap()
        val history = files.getValue("history/history.json")
        val tampered = history.copyOf().also { it[10] = (it[10].toInt() xor 0x01).toByte() }
        files["history/history.json"] = tampered
        try {
            DataImporter(RecordingTarget()).inspect(rezip(files))
            fail("expected Corrupt")
        } catch (e: ImportFailure.Corrupt) {
            assertEquals("备份文件已损坏", e.message)
        }
    }

    @Test fun missingListedFileRejected() {
        val files = unzip(exportAll()).toMutableMap()
        files.remove("history/history.json")
        try {
            DataImporter(RecordingTarget()).inspect(rezip(files))
            fail("expected Corrupt")
        } catch (_: ImportFailure.Corrupt) {
        }
    }

    // —— 真实仓库合并 ——

    private fun app() = RuntimeEnvironment.getApplication()

    @Test fun historyMergeAddsAndCombines() {
        val prefs = app().getSharedPreferences("luoyue_data_test", android.content.Context.MODE_PRIVATE)
        val repo = PrefsHistoryRepository(prefs)
        repo.record("https://a.com", "旧标题", 1000L)
        repo.record("https://a.com", "旧标题", 1100L)
        val added = repo.importMerged(
            listOf(
                HistoryEntry("https://a.com", "新标题", 2000L, 3),
                HistoryEntry("https://c.com", "C", 1500L, 1),
            ),
        )
        assertEquals(1, added)
        val byUrl = repo.entries.value.associateBy { it.url }
        assertEquals(2, byUrl.size)
        assertEquals(5, byUrl.getValue("https://a.com").visitCount)
        assertEquals("新标题", byUrl.getValue("https://a.com").title)
        assertEquals(2000L, byUrl.getValue("https://a.com").lastVisitedAt)
        assertEquals(1, byUrl.getValue("https://c.com").visitCount)
        // 再次导入同一批：不新增，只累加访问次数
        assertEquals(0, repo.importMerged(listOf(HistoryEntry("https://c.com", "C", 1500L, 1))))
        assertEquals(2, repo.entries.value.first { it.url == "https://c.com" }.visitCount)
    }

    @Test fun bookmarkMergeDedupesAndRemapsFolderIds() {
        val prefs = app().getSharedPreferences("luoyue_data_test", android.content.Context.MODE_PRIVATE)
        prefs.edit().putBoolean("bookmarks_seeded", true)
            .putString("bookmarks_json", "[]").putString("bookmark_folders_json", "[]").apply()
        val repo = PrefsBookmarkRepository(prefs)
        repo.importMerged(
            listOf(Bookmark(1, "已有", "https://a.com", isFavorite = true, createdAt = 100, favoriteOrder = 0)),
            listOf(BookmarkFolder(1, "工作", createdAt = 90)),
        )
        val (addedBm, addedFolders) = repo.importMerged(
            listOf(
                Bookmark(1, "已有", "https://a.com", isFavorite = true, createdAt = 100, favoriteOrder = 0),
                Bookmark(2, "新的", "https://b.com", folderId = 1, createdAt = 200),
                Bookmark(3, "同名文件夹里的", "https://c.com", folderId = 2, createdAt = 300),
            ),
            listOf(
                BookmarkFolder(1, "工作", createdAt = 90),
                BookmarkFolder(2, "个人", createdAt = 95),
            ),
        )
        assertEquals(2, addedBm)
        assertEquals(1, addedFolders)
        val byUrl = repo.bookmarks.value.associateBy { it.url }
        assertEquals(3, byUrl.size)
        assertEquals(1L, byUrl.getValue("https://b.com").folderId)
        val personal = repo.folders.value.first { it.name == "个人" }
        assertEquals(personal.id, byUrl.getValue("https://c.com").folderId)
        // 文件夹 id 冲突（同 id 不同名）时重编号，不覆盖现有文件夹
        val (_, addedFolders2) = repo.importMerged(
            emptyList(),
            listOf(BookmarkFolder(1, "不是工作", createdAt = 90)),
        )
        assertEquals(1, addedFolders2)
        assertEquals(1, repo.folders.value.count { it.name == "工作" })
        assertEquals(1, repo.folders.value.count { it.name == "不是工作" })
    }

    @Test fun readingListMergeDedupes() {
        val prefs = app().getSharedPreferences("luoyue_data_test", android.content.Context.MODE_PRIVATE)
        val repo = PrefsReadingListRepository(prefs)
        repo.add("https://a.com", "A")
        assertEquals(0, repo.importMerged(listOf(ReadingListItem("https://a.com", "A", 100))))
        assertEquals(1, repo.importMerged(listOf(ReadingListItem("https://b.com", "B", 200))))
        assertEquals(2, repo.items.value.size)
    }

    @Test fun scriptImportSkipsDuplicates() {
        val store = UserScriptStore(app())
        assertTrue(store.importInstalled(script, "// test script".toByteArray()))
        assertEquals(1, store.scripts.value.size)
        assertEquals("script-1", store.scripts.value.single().id)
        assertFalse("同 id 再导应跳过", store.importInstalled(script, "// test script".toByteArray()))
        val renamed = script.copy(id = "script-2")
        assertFalse("同名同命名空间换 id 也应跳过", store.importInstalled(renamed, "// test script".toByteArray()))
        assertEquals(1, store.scripts.value.size)
        assertEquals("// test script", store.readSource(store.scripts.value.single()))
    }

    @Test fun settingsReloadPicksUpImportedValues() {
        val prefs = app().getSharedPreferences("luoyue_settings_test", android.content.Context.MODE_PRIVATE)
        val store = SettingsStore.createForTest(prefs)
        assertEquals("LIGHT", store.current.themeMode.name)
        prefs.edit().putString("themeMode", "DARK").putInt("text_zoom", 130).apply()
        store.reload()
        assertEquals("DARK", store.current.themeMode.name)
        assertEquals(130, store.current.textZoom)
    }

    @Test fun vaultImportUpsertsCredentials() {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val file = File(tmp.root, "vault/passwords.json")
        val vault = PasswordVault(file, AesGcmVaultCipher { key }) { 1_795_852_800_000L }
        PasswordVault.setInstanceForTest(vault)
        try {
            vault.save("https://github.com", "https://github.com/login", "ling55", "old-pw")
            val target = AndroidImportTarget(app())
            val n = target.applyVault(
                listOf(
                    ExportedCredential("https://github.com", "https://github.com/login", "ling55", "new-pw", 1, 2),
                    ExportedCredential("https://example.com", "https://example.com/login", "u", "p", 3, 4),
                ),
            )
            assertEquals(2, n)
            assertEquals(2, vault.count)
            assertEquals("new-pw", vault.reveal(vault.find("https://github.com", "ling55")!!.id))
            assertEquals("p", vault.reveal(vault.find("https://example.com", "u")!!.id))
        } finally {
            PasswordVault.setInstanceForTest(null)
        }
    }

    // —— 0.3.19：导出补齐的新分类 ——

    @Test fun oldBackupWithoutNewCategoriesImportsFine() {
        // 旧版备份（只有 6 个分类）仍能正常导入，新分类只是没有。
        val files = unzip(exportAll()).toMutableMap()
        val newPrefixes = listOf("translate/", "cookies/", "adblock/", "downloads/")
        files.keys.filter { p -> newPrefixes.any { p.startsWith(it) } }.forEach { files.remove(it) }
        val manifest = JSONObject(String(files.getValue("manifest.json")))
        manifest.put("categories", JSONArray(listOf("settings", "wallpaper", "history", "bookmarks", "vault", "scripts")))
        val listed = JSONArray()
        val arr = manifest.getJSONArray("files")
        for (i in 0 until arr.length()) {
            val f = arr.getJSONObject(i)
            if (newPrefixes.any { f.getString("path").startsWith(it) }) continue
            listed.put(f)
        }
        manifest.put("files", listed)
        files["manifest.json"] = manifest.toString(2).toByteArray(Charsets.UTF_8)
        val bytes = rezip(files)
        val target = RecordingTarget()
        val importer = DataImporter(target)
        val preview = importer.inspect(bytes)
        assertEquals(6, preview.categories.size)
        assertFalse(preview.categories.any { it.category == ExportCategory.TRANSLATE })
        val result = importer.import(bytes, ExportCategory.entries.toSet(), backupPassword.toCharArray())
        assertEquals(6, result.perCategory.size)
        assertNull(target.translate)
        assertNull(target.cookies)
        assertNull(target.adblock)
        assertNull(target.downloadsRaw)
        assertNotNull(target.history)
    }

    @Test fun translateReloadPicksUpImportedValues() {
        val prefs = app().getSharedPreferences("luoyue_translate_test", android.content.Context.MODE_PRIVATE)
        prefs.edit().clear().apply()
        val keyPrefs = app().getSharedPreferences("luoyue_translate_keys_test", android.content.Context.MODE_PRIVATE)
        keyPrefs.edit().clear().apply()
        val store = TranslateStore(prefs, TranslateKeyStore(keyPrefs))
        assertEquals("BILINGUAL", store.current.displayMode.name)
        // 模拟导入写盘：直接改 prefs，再 reload。
        prefs.edit().putString("display_mode", "TRANSLATED_ONLY").putString("target_lang", "EN").apply()
        store.reload()
        assertEquals("TRANSLATED_ONLY", store.current.displayMode.name)
        assertEquals("EN", store.current.targetLang.name)
    }

    @Test fun translateCustomProviderWithoutKeyImportsWithoutCrash() {
        val prefs = app().getSharedPreferences("luoyue_translate_test2", android.content.Context.MODE_PRIVATE)
        prefs.edit().clear().apply()
        val keyPrefs = app().getSharedPreferences("luoyue_translate_keys_test2", android.content.Context.MODE_PRIVATE)
        keyPrefs.edit().clear().apply()
        val store = TranslateStore(prefs, TranslateKeyStore(keyPrefs))
        // 模拟导入：自定义供应商 + 设为当前引擎，但 Key 没导进来。
        prefs.edit()
            .putString("custom_providers", """[{"id":"ai_custom","name":"我的供应商","baseUrl":"https://api.example.com/v1","model":"m1","protocol":"OPENAI_COMPAT"}]""")
            .putString("active_engine", "ai_custom")
            .apply()
        store.reload()
        // 不崩：当前引擎回退到免费引擎，自定义供应商仍在列表里，并能报出缺 Key。
        assertEquals("free_google", store.current.activeEngineId)
        assertEquals(1, store.current.providers.count { it.isCustom })
        assertEquals(listOf("我的供应商"), store.missingKeyProviderNames())
    }

    @Test fun translateMemoryReloadPicksUpImportedFile() {
        val file = File(tmp.root, "memory.json")
        val cache = TranslateMemoryCache(file)
        cache.putAll("example.com", TranslateTargetLang.ZH_CN, listOf("hello" to "你好"))
        assertEquals(mapOf(0 to "你好"), cache.lookup("example.com", TranslateTargetLang.ZH_CN, listOf("hello")))
        // 模拟导入：直接换掉磁盘文件，再 reload。
        file.writeText("""{"other.com|ZH_CN":{"bye":"再见"}}""", Charsets.UTF_8)
        cache.reload()
        assertEquals(emptyMap<Int, String>(), cache.lookup("example.com", TranslateTargetLang.ZH_CN, listOf("hello")))
        assertEquals(mapOf(0 to "再见"), cache.lookup("other.com", TranslateTargetLang.ZH_CN, listOf("bye")))
    }

    @Test fun adblockReloadPicksUpImportedRules() {
        val a = app()
        a.getSharedPreferences("luoyue_adblock", android.content.Context.MODE_PRIVATE).edit().clear().apply()
        val engine = AdblockEngine(AdblockStore(a))
        assertFalse(engine.shouldBlock("https://ads.example.com/x.js", "https://example.com", RequestType.SCRIPT).blocked)
        // 模拟导入写盘：写一条用户规则，再 reload。
        a.getSharedPreferences("luoyue_adblock", android.content.Context.MODE_PRIVATE).edit()
            .putString("user_rules", "||ads.example.com^").apply()
        engine.reload()
        assertTrue(engine.shouldBlock("https://ads.example.com/x.js", "https://example.com", RequestType.SCRIPT).blocked)
        assertFalse("其它域名不受影响", engine.shouldBlock("https://other.example.com/x.js", "https://example.com", RequestType.SCRIPT).blocked)
    }

    @Test fun downloadImportJsonReloadsStore() {
        val prefs = app().getSharedPreferences("luoyue_downloads_test", android.content.Context.MODE_PRIVATE)
        prefs.edit().clear().apply()
        val store = PrefsDownloadStore(prefs)
        assertEquals(0, store.all().size)
        val n = store.importJson("""[{"id":"d1","url":"https://example.com/a.zip","fileName":"a.zip","downloaded":100,"status":"COMPLETED","incognito":false,"keep":false,"created":1000},{"id":"d2","url":"https://example.com/b.zip","fileName":"b.zip","downloaded":0,"status":"FAILED","incognito":true,"keep":false,"created":2000}]""")
        // 未保留的隐身记录（d2）不导入，只剩 d1。
        assertEquals(1, n)
        assertEquals(1, store.all().size)
        assertEquals("d1", store.all().single().id)
        // 外部改盘后 reload 也能重读。
        prefs.edit().putString("downloads_json", "[]").apply()
        store.reload()
        assertEquals(0, store.all().size)
    }

    @Test fun downloadExportJsonDropsIncognito() {
        val prefs = app().getSharedPreferences("luoyue_downloads_test2", android.content.Context.MODE_PRIVATE)
        prefs.edit().clear().apply()
        val store = PrefsDownloadStore(prefs)
        store.importJson("""[{"id":"d1","url":"https://example.com/a.zip","fileName":"a.zip","downloaded":100,"status":"COMPLETED","incognito":false,"keep":false,"created":1000},{"id":"d2","url":"https://example.com/b.zip","fileName":"b.zip","downloaded":0,"status":"FAILED","incognito":true,"keep":true,"created":2000},{"id":"d3","url":"https://example.com/c.zip","fileName":"c.zip","downloaded":0,"status":"FAILED","incognito":true,"keep":false,"created":3000}]""")
        // d1（普通）与 d2（隐身但用户选择了保留）导出；d3（隐身未保留）不导出。
        val exported = JSONArray(store.exportJson())
        assertEquals(listOf("d1", "d2"), (0 until exported.length()).map { exported.getJSONObject(it).getString("id") })
    }

    @Test fun cookieImportCallsSetCookieAndFlush() {
        val target = AndroidImportTarget(app())
        val n = target.applyCookies(
            listOf(
                ImportedCookie("example.com", "session=abc123"),
                ImportedCookie("example.com", "theme=dark"),
            ),
        )
        assertEquals(2, n)
        val got = android.webkit.CookieManager.getInstance().getCookie("https://example.com") ?: ""
        assertTrue(got.contains("session=abc123"))
        assertTrue(got.contains("theme=dark"))
    }
}
