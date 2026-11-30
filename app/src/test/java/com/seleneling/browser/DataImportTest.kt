package com.seleneling.browser

import com.seleneling.browser.data.Bookmark
import com.seleneling.browser.data.BookmarkFolder
import com.seleneling.browser.data.HistoryEntry
import com.seleneling.browser.data.PrefsBookmarkRepository
import com.seleneling.browser.data.PrefsHistoryRepository
import com.seleneling.browser.data.PrefsReadingListRepository
import com.seleneling.browser.data.ReadingListItem
import com.seleneling.browser.export.AndroidImportTarget
import com.seleneling.browser.export.BackupFormat
import com.seleneling.browser.export.DataExporter
import com.seleneling.browser.export.DataImporter
import com.seleneling.browser.export.ExportCategory
import com.seleneling.browser.export.ExportSource
import com.seleneling.browser.export.ImportFailure
import com.seleneling.browser.export.ImportTarget
import com.seleneling.browser.export.ImportedScript
import com.seleneling.browser.export.TypedSetting
import com.seleneling.browser.export.VaultExportCrypto
import com.seleneling.browser.script.InstalledScript
import com.seleneling.browser.script.RunAt
import com.seleneling.browser.script.ScriptIndex
import com.seleneling.browser.script.UserScriptMeta
import com.seleneling.browser.script.UserScriptStore
import com.seleneling.browser.settings.SettingsStore
import com.seleneling.browser.vault.AesGcmVaultCipher
import com.seleneling.browser.vault.ExportedCredential
import com.seleneling.browser.vault.PasswordVault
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
        assertEquals(6, preview.categories.size)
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

        val result = importer.import(bytes, ExportCategory.entries.toSet(), backupPassword.toCharArray())
        assertEquals(6, result.perCategory.size)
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
}
