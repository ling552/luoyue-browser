package com.seleneling.browser

import android.net.Uri
import com.seleneling.browser.export.AndroidExportSource
import com.seleneling.browser.export.BackupFormat
import com.seleneling.browser.export.ExportCleanup
import com.seleneling.browser.export.ExportInFlight
import com.seleneling.browser.export.DataExporter
import com.seleneling.browser.export.ExportCategory
import com.seleneling.browser.export.ExportSizes
import com.seleneling.browser.export.ExportSource
import com.seleneling.browser.export.VaultExportCrypto
import com.seleneling.browser.vault.ExportedCredential
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import java.util.TimeZone
import java.util.zip.ZipInputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DataExportTest {
    private val secret = "hunter2-SECRET"
    private var vaultReads = 0

    private val source = object : ExportSource {
        override fun files(category: ExportCategory): Map<String, ByteArray> = when (category) {
            ExportCategory.SETTINGS -> mapOf("settings.json" to """{"values":{"themeMode":{"type":"string","value":"DARK"}}}""".toByteArray())
            ExportCategory.WALLPAPER -> mapOf("wallpaper.json" to "{}".toByteArray(), "images/w1.jpg" to byteArrayOf(1, 2, 3))
            ExportCategory.HISTORY -> mapOf("history.json" to """{"items":[{"url":"https://a.com"}]}""".toByteArray())
            ExportCategory.BOOKMARKS -> mapOf("bookmarks.json" to """{"bookmarks":[]}""".toByteArray())
            ExportCategory.SCRIPTS -> mapOf("scripts.json" to "{}".toByteArray(), "sources/x.user.js" to "// js".toByteArray())
            ExportCategory.VAULT -> emptyMap()
            ExportCategory.TRANSLATE -> mapOf("translate.json" to """{"values":{"display_mode":{"type":"string","value":"TRANSLATED_ONLY"}}}""".toByteArray(), "memory.json" to "{}".toByteArray())
            ExportCategory.COOKIES -> mapOf("cookies.json" to """{"cookies":[{"host":"example.com","items":["session=abc"]}]}""".toByteArray())
            ExportCategory.ADBLOCK -> mapOf("adblock.json" to """{"values":{"enabled":{"type":"boolean","value":true}}}""".toByteArray(), "rules/easylist.txt" to "||ads.example.com^".toByteArray())
            ExportCategory.DOWNLOADS -> mapOf("downloads.json" to """{"items":[{"id":"d1","url":"https://example.com/a.zip","fileName":"a.zip"}]}""".toByteArray())
        }
        override fun vaultCredentials(): List<ExportedCredential> {
            vaultReads++
            return listOf(ExportedCredential("https://github.com", "https://github.com/login", "ling55", secret, 1, 2))
        }
        override fun estimateBytes(category: ExportCategory) = 10L
    }

    private fun exporter() = DataExporter(source, "0.3.7", 22, clock = { 1_795_852_800_000L }, iterations = VaultExportCrypto.MIN_ITERATIONS)

    private fun unzip(bytes: ByteArray): Map<String, ByteArray> {
        val out = linkedMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            while (true) { val e = z.nextEntry ?: break; out[e.name] = z.readBytes() }
        }
        return out
    }

    @Test fun withoutVaultZipHasNoPasswordDataAtAll() {
        val buf = ByteArrayOutputStream()
        exporter().export(buf, ExportCategory.entries.toSet() - ExportCategory.VAULT, null)
        val files = unzip(buf.toByteArray())
        assertEquals(0, vaultReads)
        assertFalse(files.keys.any { it.startsWith("vault/") })
        val manifest = JSONObject(String(files.getValue("manifest.json")))
        assertFalse(manifest.has("vault"))
        assertFalse(String(buf.toByteArray(), Charsets.ISO_8859_1).contains(secret))
        assertEquals(listOf("settings", "wallpaper", "history", "bookmarks", "scripts", "translate", "cookies", "adblock", "downloads"),
            (0 until manifest.getJSONArray("categories").length()).map { manifest.getJSONArray("categories").getString(it) })
    }

    @Test fun zipContentsFollowSelection() {
        val buf = ByteArrayOutputStream()
        exporter().export(buf, setOf(ExportCategory.HISTORY, ExportCategory.WALLPAPER), null)
        val files = unzip(buf.toByteArray())
        assertEquals(setOf("manifest.json", "wallpaper/wallpaper.json", "wallpaper/images/w1.jpg", "history/history.json"), files.keys)
        val manifest = JSONObject(String(files.getValue("manifest.json")))
        assertEquals(BackupFormat.FORMAT, manifest.getString("format"))
        assertEquals(BackupFormat.SCHEMA_VERSION, manifest.getInt("schemaVersion"))
        assertEquals("0.3.7", manifest.getJSONObject("app").getString("versionName"))
        assertEquals(22, manifest.getJSONObject("app").getInt("versionCode"))
        val listed = manifest.getJSONArray("files")
        assertEquals(3, listed.length())
        for (i in 0 until listed.length()) {
            val f = listed.getJSONObject(i)
            assertEquals(BackupFormat.sha256Hex(files.getValue(f.getString("path"))), f.getString("sha256"))
        }
    }

    @Test fun vaultRoundTripWithCorrectPasswordAndFailsWithWrong() {
        val buf = ByteArrayOutputStream()
        exporter().export(buf, setOf(ExportCategory.VAULT, ExportCategory.SETTINGS), "correct horse".toCharArray())
        val raw = buf.toByteArray()
        assertFalse("明文密码不得出现在压缩包里", String(raw, Charsets.ISO_8859_1).contains(secret))
        val files = unzip(raw)
        val enc = files.getValue(BackupFormat.VAULT_FILE)
        val meta = JSONObject(String(files.getValue("manifest.json"))).getJSONObject("vault")
        assertEquals("AES-256-GCM", meta.getString("cipher"))
        assertEquals("PBKDF2WithHmacSHA256", meta.getString("kdf"))
        assertTrue(meta.getInt("iterations") >= VaultExportCrypto.MIN_ITERATIONS)
        assertEquals(1, meta.getInt("count"))
        val sealed = VaultExportCrypto.Sealed(enc, Base64.getDecoder().decode(meta.getString("salt")), Base64.getDecoder().decode(meta.getString("nonce")), meta.getInt("iterations"))
        val plain = JSONObject(String(VaultExportCrypto.open(sealed, "correct horse".toCharArray())))
        val entry = plain.getJSONArray("entries").getJSONObject(0)
        assertEquals("ling55", entry.getString("username"))
        assertEquals(secret, entry.getString("password"))
        try {
            VaultExportCrypto.open(sealed, "wrong password".toCharArray())
            fail("wrong password must fail")
        } catch (_: VaultExportCrypto.WrongPasswordException) {}
    }

    @Test fun vaultRequiresPassword() {
        assertTrue(runCatching { exporter().export(ByteArrayOutputStream(), setOf(ExportCategory.VAULT), null) }.isFailure)
        assertTrue(runCatching { exporter().export(ByteArrayOutputStream(), setOf(ExportCategory.VAULT), "short".toCharArray()) }.isFailure)
        assertTrue(runCatching { VaultExportCrypto.seal(byteArrayOf(1), "x".repeat(8).toCharArray(), 1000) }.isFailure)
    }

    @Test fun saltAndNonceRandomPerExport() {
        val a = VaultExportCrypto.seal("x".toByteArray(), "password1".toCharArray(), VaultExportCrypto.MIN_ITERATIONS)
        val b = VaultExportCrypto.seal("x".toByteArray(), "password1".toCharArray(), VaultExportCrypto.MIN_ITERATIONS)
        assertFalse(a.salt.contentEquals(b.salt))
        assertFalse(a.nonce.contentEquals(b.nonce))
        assertEquals(600_000, VaultExportCrypto.DEFAULT_ITERATIONS)
    }

    @Test fun passwordRulesAndNames() {
        assertFalse(BackupFormat.passwordAcceptable("1234567", "1234567"))
        assertFalse(BackupFormat.passwordAcceptable("12345678", "12345679"))
        assertTrue(BackupFormat.passwordAcceptable("12345678", "12345678"))
        val name = BackupFormat.fileName(1_795_872_000_000L, TimeZone.getTimeZone("Asia/Shanghai"))
        assertTrue(name, name.matches(Regex("落月浏览器-备份-\\d{8}-\\d{4}\\.zip")))
        assertEquals("<1 KB", ExportSizes.label(10))
        assertEquals("12 KB", ExportSizes.label(12 * 1024))
        assertEquals("2.4 MB", ExportSizes.label((2.4 * 1024 * 1024).toLong()))
        assertNotNull(ExportCategory.entries.firstOrNull { it.title == "密码保险箱" })
        assertNull(ExportCategory.entries.firstOrNull { it.dir.contains("/") })
    }

    @Test fun vaultExportReportsSkippedCount() {
        val src = object : ExportSource by source {
            override fun vaultExport() = com.seleneling.browser.vault.VaultExportSnapshot(
                listOf(ExportedCredential("https://github.com", "https://github.com/login", "ling55", secret, 1, 2)),
                skipped = 2,
            )
        }
        val buf = java.io.ByteArrayOutputStream()
        val result = DataExporter(src, "0.3.7", 22, clock = { 1_795_852_800_000L }, iterations = VaultExportCrypto.MIN_ITERATIONS)
            .export(buf, setOf(ExportCategory.VAULT), "correct horse".toCharArray())
        assertEquals(2, result.vaultSkipped)
        assertEquals(1, org.json.JSONObject(String(unzip(buf.toByteArray()).getValue("manifest.json"))).getJSONObject("vault").getInt("count"))
    }

    @Test fun backgroundDuringSafKeepsPasswordAndProducesDecryptableVault() {
        val flight = ExportInFlight()
        flight.vaultVerified = true
        assertTrue(flight.arm(setOf(ExportCategory.VAULT), "correct horse", "correct horse"))
        flight.markBusy()
        // 模拟 ProcessLifecycle ON_STOP（SAF「保存到」把应用打到后台）
        assertFalse("进行中不得因进后台丢掉密码", flight.shouldResetOnBackground())
        assertTrue(flight.vaultVerified)
        // 界面密码已被清空，回调只能用拷贝
        val uiPassword = ""
        assertTrue(uiPassword.isEmpty())
        val pw = flight.passwordOrNull()
        assertNotNull(pw)
        val buf = ByteArrayOutputStream()
        exporter().export(buf, flight.selection, pw)
        flight.finish()
        assertFalse(flight.vaultVerified)
        assertFalse(flight.armed)
        val raw = buf.toByteArray()
        val files = unzip(raw)
        val enc = files.getValue(BackupFormat.VAULT_FILE)
        val meta = JSONObject(String(files.getValue("manifest.json"))).getJSONObject("vault")
        val sealed = VaultExportCrypto.Sealed(
            enc,
            Base64.getDecoder().decode(meta.getString("salt")),
            Base64.getDecoder().decode(meta.getString("nonce")),
            meta.getInt("iterations"),
        )
        val plain = JSONObject(String(VaultExportCrypto.open(sealed, "correct horse".toCharArray())))
        assertEquals(secret, plain.getJSONArray("entries").getJSONObject(0).getString("password"))
    }

    @Test fun failedExportDeletesCreatedDocument() {
        val dir = File(System.getProperty("java.io.tmpdir"), "luoyue-export-test").apply { mkdirs() }
        val file = File(dir, "broken-export.zip")
        file.writeBytes(byteArrayOf(0, 1, 2, 3))
        assertTrue(file.exists())
        val uri = Uri.fromFile(file)
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        assertTrue(ExportCleanup.deleteFailedDocument(app.contentResolver, uri))
        assertFalse("失败路径应删掉已创建的文档", file.exists())
    }

    @Test fun realSourceExportsCookiesFromHistoryDomains() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        app.getSharedPreferences("luoyue_data", android.content.Context.MODE_PRIVATE).edit()
            .putString("history_json", """[{"url":"https://example.com/page","title":"E","at":1000,"n":1}]""")
            .putString("bookmarks_json", """[{"id":1,"title":"G","url":"https://github.com/ling552","created":1000}]""")
            .apply()
        val cm = android.webkit.CookieManager.getInstance()
        cm.setCookie("https://example.com", "session=abc123")
        cm.setCookie("https://github.com", "user_session=xyz")
        // 不在历史/书签里的域名不导出。
        cm.setCookie("https://other.com", "nope=1")
        val files = AndroidExportSource(app).files(ExportCategory.COOKIES)
        val root = JSONObject(String(files.getValue("cookies.json")))
        val arr = root.getJSONArray("cookies")
        val byHost = (0 until arr.length()).associate {
            arr.getJSONObject(it).getString("host") to arr.getJSONObject(it).getJSONArray("items")
        }
        assertEquals(setOf("example.com", "github.com"), byHost.keys)
        assertEquals("session=abc123", byHost.getValue("example.com").getString(0))
        assertEquals("user_session=xyz", byHost.getValue("github.com").getString(0))
    }

    @Test fun armRejectsShortPasswordAndBackgroundResetsWhenIdle() {
        val flight = ExportInFlight()
        assertFalse(flight.arm(setOf(ExportCategory.VAULT), "short", "short"))
        assertFalse(flight.armed)
        assertTrue(flight.shouldResetOnBackground())
        assertTrue(flight.arm(setOf(ExportCategory.SETTINGS), "", ""))
        // 未持有保险箱密码、也尚未 busy：进后台可以复位
        assertTrue(flight.shouldResetOnBackground())
    }

    @Test fun earlyVerifyReturnZerosPasswordCopy() {
        val flight = ExportInFlight()
        assertTrue(flight.arm(setOf(ExportCategory.VAULT), "correct horse", "correct horse"))
        val held = flight.passwordOrNull()!!
        assertTrue(held.concatToString() == "correct horse")
        // 无 Activity、或锁屏被撤掉：verifyVault 提前返回必须 finish 清零拷贝
        flight.finish()
        assertTrue("提前返回须把 CharArray 清零", held.all { it == '\u0000' })
        assertFalse(flight.armed)
        assertNull(flight.passwordOrNull())
        assertFalse(flight.vaultVerified)
    }
}
