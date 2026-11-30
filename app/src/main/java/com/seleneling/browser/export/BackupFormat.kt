package com.seleneling.browser.export

import com.seleneling.browser.vault.ExportedCredential
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** 设计稿 45 的十项，顺序即界面顺序。[dir] 是压缩包里的目录名（导入时按它识别）。 */
enum class ExportCategory(val id: String, val title: String, val dir: String) {
    SETTINGS("settings", "设置配置", "settings"),
    WALLPAPER("wallpaper", "背景壁纸", "wallpaper"),
    HISTORY("history", "历史记录", "history"),
    BOOKMARKS("bookmarks", "收藏与书签", "bookmarks"),
    VAULT("vault", "密码保险箱", "vault"),
    SCRIPTS("scripts", "脚本", "scripts"),
    TRANSLATE("translate", "翻译配置", "translate"),
    COOKIES("cookies", "网页 Cookie", "cookies"),
    ADBLOCK("adblock", "广告拦截", "adblock"),
    DOWNLOADS("downloads", "下载记录", "downloads"),
}

/**
 * 备份格式 v1（manifest.json 带 schemaVersion，日后加「导入」按版本解析）。
 * 压缩包内容：
 * - manifest.json：格式名、schemaVersion、应用版本、导出时间、所选类别、每个文件的大小与 SHA-256、保险箱加密参数
 * - settings/settings.json · wallpaper/wallpaper.json + wallpaper/images/ · history/history.json ·
 *   bookmarks/bookmarks.json · scripts/scripts.json + scripts/sources/<id>.user.js ·
 *   translate/translate.json + translate/memory.json · cookies/cookies.json ·
 *   adblock/adblock.json + adblock/rules/<id>.txt/.meta · downloads/downloads.json
 * - vault/vault.enc：仅勾选保险箱时存在。
 * - 不导出的：翻译 API Key、隐身数据（含未保留的隐身下载记录）、标签页、脚本 GM_setValue、
 *   localStorage/IndexedDB、Cookie 里的 HttpOnly（导出的 Cookie 导入后变为会话 Cookie）。
 */
object BackupFormat {
    const val FORMAT = "luoyue-backup"
    const val SCHEMA_VERSION = 1
    const val MANIFEST = "manifest.json"
    const val VAULT_FILE = "vault/vault.enc"
    const val MIN_PASSWORD_LENGTH = 8

    fun fileName(now: Long, zone: TimeZone = TimeZone.getDefault()): String {
        val f = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).apply { timeZone = zone }
        return "落月浏览器-备份-${f.format(Date(now))}.zip"
    }

    fun isoTime(now: Long): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).apply { timeZone = TimeZone.getDefault() }.format(Date(now))

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    /** 设计稿 45：两次输入一致且至少 8 位，导出按钮才可用。 */
    fun passwordAcceptable(pw: String, confirm: String): Boolean = pw.length >= MIN_PASSWORD_LENGTH && pw == confirm

    fun vaultPlainJson(creds: List<ExportedCredential>): JSONObject = JSONObject()
        .put("schemaVersion", SCHEMA_VERSION)
        .put("entries", JSONArray().apply {
            creds.forEach {
                put(JSONObject().put("origin", it.origin).put("url", it.url).put("username", it.username)
                    .put("password", it.password).put("created", it.createdAt).put("updated", it.updatedAt))
            }
        })
}

/**
 * 保险箱导出加密：PBKDF2-HMAC-SHA256（随机 16 字节盐，默认 600,000 次，下限 210,000）派生 256 位密钥，
 * AES-256-GCM（随机 12 字节 nonce，128 位标签）。AAD 绑定格式名与 schemaVersion，盐 / 次数 / nonce 写进 manifest。
 * 明文只在内存里，加密后立即清零。
 */
object VaultExportCrypto {
    const val KDF = "PBKDF2WithHmacSHA256"
    const val CIPHER = "AES-256-GCM"
    const val DEFAULT_ITERATIONS = 600_000
    const val MIN_ITERATIONS = 210_000
    val AAD: ByteArray = "${BackupFormat.FORMAT}/vault/v${BackupFormat.SCHEMA_VERSION}".toByteArray(Charsets.UTF_8)

    class Sealed(val ciphertext: ByteArray, val salt: ByteArray, val nonce: ByteArray, val iterations: Int) {
        override fun toString(): String = "Sealed(${ciphertext.size} bytes, iter=$iterations)"
    }

    class WrongPasswordException : Exception("备份密码不正确或文件已损坏")

    fun seal(plain: ByteArray, password: CharArray, iterations: Int = DEFAULT_ITERATIONS, random: SecureRandom = SecureRandom()): Sealed {
        require(iterations >= MIN_ITERATIONS) { "iterations too low" }
        val salt = ByteArray(16).also(random::nextBytes)
        val nonce = ByteArray(12).also(random::nextBytes)
        val key = derive(password, salt, iterations)
        try {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
            c.updateAAD(AAD)
            return Sealed(c.doFinal(plain), salt, nonce, iterations)
        } finally {
            key.fill(0)
        }
    }

    fun open(sealed: Sealed, password: CharArray): ByteArray {
        val key = derive(password, sealed.salt, sealed.iterations)
        try {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, sealed.nonce))
            c.updateAAD(AAD)
            return c.doFinal(sealed.ciphertext)
        } catch (e: AEADBadTagException) {
            throw WrongPasswordException()
        } finally {
            key.fill(0)
        }
    }

    private fun derive(password: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(password, salt, iterations, 256)
        try {
            return SecretKeyFactory.getInstance(KDF).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}
