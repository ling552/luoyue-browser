package com.seleneling.browser.ui.export

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.seleneling.browser.export.AndroidImportTarget
import com.seleneling.browser.export.BackupPreview
import com.seleneling.browser.export.DataImporter
import com.seleneling.browser.export.ExportCategory
import com.seleneling.browser.export.ImportFailure
import com.seleneling.browser.export.ImportMode
import com.seleneling.browser.export.ImportResult
import com.seleneling.browser.translate.TranslateStore
import com.seleneling.browser.ui.vault.VaultSession
import com.seleneling.browser.ui.vault.findFragmentActivity
import com.seleneling.browser.vault.SecureWindow
import com.seleneling.browser.vault.VaultAuthenticator
import com.seleneling.browser.vault.VaultCapability
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 0.3.16：设置 > 数据 > 导入数据。选之前导出的 .zip 备份 → 校验（格式、SHA-256）→
 * 确认要恢复的类别 → 导入（合并，不清空现有数据）。保险箱需先通过系统验证（指纹 / 锁屏密码），
 * 再用导出时设置的备份密码解密；密码不对只影响保险箱，其它类别照常导入。
 * 0.3.20：点导入后先算已勾选分类里本机有数据的那些；有则弹框让用户选“覆盖导入”还是
 * “添加到现有数据”，无则直接导入。先验证身份（保险箱指纹 / 锁屏）再执行导入。
 */
@Composable
fun ImportFlow(fingerprintSetting: Boolean, onBack: () -> Unit, onWallpaper: Boolean = false) {
    val context = LocalContext.current
    val activity = remember(context) { context.findFragmentActivity() }
    val target = remember(context) { AndroidImportTarget(context) }
    val importer = remember(target) { DataImporter(target) }
    val scope = rememberCoroutineScope()
    var zipBytes by remember { mutableStateOf<ByteArray?>(null) }
    var preview by remember { mutableStateOf<BackupPreview?>(null) }
    var selection by remember { mutableStateOf<Set<ExportCategory>>(emptySet()) }
    var password by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var done by remember { mutableStateOf<ImportResult?>(null) }
    var vaultVerified by remember { mutableStateOf(false) }
    /** 0.3.20：本机已有数据的已勾选分类（带条数）；非空时弹确认框。 */
    var confirmExisting by remember { mutableStateOf<Map<ExportCategory, Int>?>(null) }

    fun resetSecrets() {
        password = ""
        show = false
        vaultVerified = false
    }

    val backgroundSeq by VaultSession.backgroundSeq.collectAsState()
    LaunchedEffect(backgroundSeq) {
        if (backgroundSeq > 0 && !busy) resetSecrets()
    }

    DisposableEffect(activity, show) {
        SecureWindow.set(activity, show, "import-password")
        onDispose { SecureWindow.set(activity, false, "import-password") }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        error = null
        done = null
        scope.launch {
            val bytes = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
            }
            if (bytes == null) {
                busy = false
                error = "读取备份文件失败"
                return@launch
            }
            val pv = withContext(Dispatchers.IO) { runCatching { importer.inspect(bytes) } }
            busy = false
            pv.onSuccess {
                zipBytes = bytes
                preview = it
                selection = it.categories.map { c -> c.category }.toSet()
                confirmExisting = null
                resetSecrets()
            }.onFailure { e ->
                error = (e as? ImportFailure)?.message ?: "备份文件无法读取"
            }
        }
    }

    fun verifyVault(then: () -> Unit) {
        val act = activity
        if (act == null) return
        val cap = VaultCapability.of(context)
        if (!cap.canOpenVault) {
            Toast.makeText(context, cap.reason, Toast.LENGTH_SHORT).show()
            return
        }
        VaultAuthenticator.authenticate(act, "验证后导入密码保险箱", null, fingerprintSetting && cap.canUseFingerprint) { ok ->
            if (ok) {
                vaultVerified = true
                then()
            }
        }
    }

    /** 真正执行导入：如含保险箱且未验证，先指纹 / 锁屏验证，再执行（覆盖是破坏性操作，验证在前）。 */
    fun runImport(mode: ImportMode) {
        val bytes = zipBytes ?: return
        val pick = selection
        if (pick.isEmpty() || busy) return
        val go = {
            busy = true
            error = null
            val pw = password.toCharArray()
            password = ""
            show = false
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching { importer.import(bytes, pick, if (ExportCategory.VAULT in pick) pw else null, mode) }
                }
                pw.fill('\u0000')
                busy = false
                result.onSuccess {
                    vaultVerified = false
                    done = it
                    if (ExportCategory.TRANSLATE in pick) {
                        // 翻译 API Key 故意不导出：自定义/AI 供应商的 Key 缺了就提示用户重新填。
                        val missing = TranslateStore.get(context).missingKeyProviderNames()
                        if (missing.isNotEmpty()) {
                            Toast.makeText(context, "翻译配置已导入，${missing.joinToString("、")} 的 API Key 未导入，请到翻译设置里重新填写", Toast.LENGTH_LONG).show()
                        }
                    }
                    if (it.vaultSkipped > 0) {
                        Toast.makeText(context, "已导入，保险箱里有 ${it.vaultSkipped} 条内容不完整，已跳过", Toast.LENGTH_LONG).show()
                    }
                }.onFailure { e ->
                    // 密码不对：保留验证状态，只让用户重输备份密码再试。
                    error = (e as? ImportFailure)?.message ?: "导入失败，请重试"
                }
            }
        }
        if (ExportCategory.VAULT in pick && !vaultVerified) verifyVault { go() } else go()
    }

    /** 点导入：先在 IO 线程算出已勾选分类里本机有数据的那些；有则弹框，无则直接导入。 */
    fun startImport() {
        val bytes = zipBytes ?: return
        val pick = selection
        if (pick.isEmpty() || busy) return
        busy = true
        scope.launch {
            val existing = withContext(Dispatchers.IO) {
                runCatching { target.existingCounts() }.getOrDefault(emptyMap())
            }.filterKeys { it in pick }
            busy = false
            if (existing.isEmpty()) runImport(ImportMode.ADD) else confirmExisting = existing
        }
    }

    ImportDataScreen(
        preview = preview,
        selection = selection,
        password = password,
        showPassword = show,
        busy = busy,
        error = error,
        done = done,
        onPickFile = { runCatching { picker.launch(arrayOf("application/zip")) } },
        onToggle = { c ->
            selection = if (c in selection) selection - c else selection + c
        },
        onPassword = { password = it },
        onToggleShow = { show = !show },
        onImport = { startImport() },
        onBack = onBack,
        onWallpaper = onWallpaper,
        confirmExisting = confirmExisting,
        onConfirmReplace = { confirmExisting = null; runImport(ImportMode.REPLACE) },
        onConfirmAdd = { confirmExisting = null; runImport(ImportMode.ADD) },
        onDismissConfirm = { confirmExisting = null },
    )
}
