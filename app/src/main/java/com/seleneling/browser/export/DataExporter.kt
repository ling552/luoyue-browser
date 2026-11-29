package com.seleneling.browser.export

import com.seleneling.browser.vault.ExportedCredential
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** 导出数据来源（生产读 SharedPreferences / 文件；测试用假数据）。只在后台线程调用。 */
interface ExportSource {
    /** 每个类别的文件：压缩包内路径（相对类别目录）→ 内容。保险箱不走这里。 */
    fun files(category: ExportCategory): Map<String, ByteArray>
    /** 仅在勾选保险箱且通过验证后调用。 */
    fun vaultCredentials(): List<ExportedCredential>
    fun vaultExport(): com.seleneling.browser.vault.VaultExportSnapshot =
        com.seleneling.browser.vault.VaultExportSnapshot(vaultCredentials(), 0)
    /** 预估大小用（不读保险箱明文）。 */
    fun estimateBytes(category: ExportCategory): Long
}

class ExportResult(val fileCount: Int, val bytes: Long, val categories: List<ExportCategory>, val vaultSkipped: Int = 0)

/**
 * 生成备份 zip（写入 SAF 给的输出流）。
 * - 未勾选保险箱：压缩包里没有任何密码数据（不调用 [ExportSource.vaultCredentials]）。
 * - 勾选保险箱：必须提供 [vaultPassword]（≥8 位），明文 JSON 在内存中加密为 vault/vault.enc 后清零。
 */
class DataExporter(
    private val source: ExportSource,
    private val appVersion: String,
    private val appVersionCode: Int,
    private val clock: () -> Long = System::currentTimeMillis,
    private val iterations: Int = VaultExportCrypto.DEFAULT_ITERATIONS,
) {
    fun export(out: OutputStream, selection: Set<ExportCategory>, vaultPassword: CharArray?): ExportResult {
        require(selection.isNotEmpty()) { "nothing selected" }
        val ordered = ExportCategory.entries.filter { it in selection }
        val entries = LinkedHashMap<String, ByteArray>()
        var vaultMeta: JSONObject? = null
        var vaultSkipped = 0
        for (cat in ordered) {
            if (cat == ExportCategory.VAULT) {
                val pw = requireNotNull(vaultPassword) { "vault password required" }
                require(pw.size >= BackupFormat.MIN_PASSWORD_LENGTH) { "vault password too short" }
                val snap = source.vaultExport()
                val creds = snap.credentials
                vaultSkipped = snap.skipped
                val plain = BackupFormat.vaultPlainJson(creds).toString().toByteArray(Charsets.UTF_8)
                val sealed = try { VaultExportCrypto.seal(plain, pw, iterations) } finally { plain.fill(0) }
                entries[BackupFormat.VAULT_FILE] = sealed.ciphertext
                vaultMeta = JSONObject()
                    .put("file", BackupFormat.VAULT_FILE)
                    .put("cipher", VaultExportCrypto.CIPHER)
                    .put("kdf", VaultExportCrypto.KDF)
                    .put("iterations", sealed.iterations)
                    .put("salt", java.util.Base64.getEncoder().encodeToString(sealed.salt))
                    .put("nonce", java.util.Base64.getEncoder().encodeToString(sealed.nonce))
                    .put("tagBits", 128)
                    .put("aad", String(VaultExportCrypto.AAD, Charsets.UTF_8))
                    .put("count", creds.size)
            } else {
                source.files(cat).forEach { (name, bytes) -> entries["${cat.dir}/${name.trimStart('/')}"] = bytes }
            }
        }
        val manifest = JSONObject()
            .put("format", BackupFormat.FORMAT)
            .put("schemaVersion", BackupFormat.SCHEMA_VERSION)
            .put("app", JSONObject().put("name", "落月浏览器").put("versionName", appVersion).put("versionCode", appVersionCode))
            .put("createdAt", BackupFormat.isoTime(clock()))
            .put("categories", JSONArray(ordered.map { it.id }))
            .put("files", JSONArray().apply {
                entries.forEach { (path, bytes) ->
                    put(JSONObject().put("path", path).put("size", bytes.size).put("sha256", BackupFormat.sha256Hex(bytes)))
                }
            })
            .apply { if (vaultMeta != null) put("vault", vaultMeta) }
        var total = 0L
        ZipOutputStream(out).use { zip ->
            val m = manifest.toString(2).toByteArray(Charsets.UTF_8)
            zip.putNextEntry(ZipEntry(BackupFormat.MANIFEST)); zip.write(m); zip.closeEntry(); total += m.size
            entries.forEach { (path, bytes) ->
                zip.putNextEntry(ZipEntry(path)); zip.write(bytes); zip.closeEntry(); total += bytes.size
            }
        }
        return ExportResult(entries.size + 1, total, ordered, vaultSkipped)
    }
}

/** 「约 X MB」。 */
object ExportSizes {
    fun label(bytes: Long): String = when {
        bytes < 1024 -> "<1 KB"
        bytes < 1024 * 1024 -> "${(bytes + 1023) / 1024} KB"
        else -> String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    }

    /** 按钮上的总量（设计稿：「导出 N 项 · 约 X MB」）。 */
    fun totalMb(bytes: Long): String = when {
        bytes < 100 * 1024 -> "0.1 MB"
        else -> String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    }
}
