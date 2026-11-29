package com.seleneling.browser.ui.export

import android.content.Intent
import android.net.Uri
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
import com.seleneling.browser.BuildConfig
import com.seleneling.browser.export.AndroidExportSource
import com.seleneling.browser.export.BackupFormat
import com.seleneling.browser.export.DataExporter
import com.seleneling.browser.export.ExportCategory
import com.seleneling.browser.export.ExportCleanup
import com.seleneling.browser.export.ExportInFlight
import com.seleneling.browser.export.ExportSummary
import com.seleneling.browser.ui.vault.VaultSession
import com.seleneling.browser.ui.vault.findFragmentActivity
import com.seleneling.browser.vault.SecureWindow
import com.seleneling.browser.vault.VaultAuthenticator
import com.seleneling.browser.vault.VaultCapability
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 设置 > 数据 > 导出数据。默认全选；保险箱需先通过系统验证（指纹 / 锁屏密码）再设置加密密码。
 * 生成在后台线程，经系统「保存到」（ACTION_CREATE_DOCUMENT）写出。
 */
@Composable
fun ExportFlow(fingerprintSetting: Boolean, onBack: () -> Unit, onWallpaper: Boolean = false) {
    val context = LocalContext.current
    val activity = remember(context) { context.findFragmentActivity() }
    val source = remember(context) { AndroidExportSource(context) }
    val scope = rememberCoroutineScope()
    var summary by remember { mutableStateOf<ExportSummary?>(null) }
    var selection by remember { mutableStateOf(ExportCategory.entries.toSet()) }
    val flight = remember { ExportInFlight() }
    var vaultVerified by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf<Pair<String, Uri>?>(null) }

    fun resetUiSecrets() {
        password = ""
        confirm = ""
        show = false
        vaultVerified = false
        flight.vaultVerified = false
    }

    fun finishExport() {
        flight.finish()
        busy = false
        resetUiSecrets()
    }

    val backgroundSeq by VaultSession.backgroundSeq.collectAsState()
    LaunchedEffect(backgroundSeq) {
        if (backgroundSeq > 0) {
            // SAF「保存到」会 ON_STOP：进行中不得丢掉已拷贝的密码和验证状态
            if (flight.shouldResetOnBackground()) resetUiSecrets()
            else {
                // 界面上的密码可以先收起，回调只用 flight 里的 CharArray
                password = ""
                confirm = ""
                show = false
            }
        }
    }

    DisposableEffect(activity, show) {
        SecureWindow.set(activity, show, "export-password")
        onDispose { SecureWindow.set(activity, false, "export-password") }
    }
    DisposableEffect(Unit) {
        onDispose { if (flight.shouldResetOnBackground()) resetUiSecrets() }
    }

    LaunchedEffect(Unit) {
        val s = withContext(Dispatchers.IO) { runCatching { source.summary() }.getOrNull() }
        summary = s
        // 保险箱是空的就不默认勾选
        if (s != null && s.vaultCount == 0) selection = selection - ExportCategory.VAULT
    }

    fun verifyVault(then: () -> Unit) {
        val act = activity
        if (act == null) { flight.finish(); return }
        val cap = VaultCapability.of(context)
        if (!cap.canOpenVault) {
            Toast.makeText(context, cap.reason, Toast.LENGTH_SHORT).show()
            flight.finish()
            return
        }
        VaultAuthenticator.authenticate(act, "验证后导出密码保险箱", null, fingerprintSetting && cap.canUseFingerprint) { ok ->
            if (ok) { vaultVerified = true; flight.vaultVerified = true; then() }
            else if (!flight.busy) flight.finish()
        }
    }

    var pendingName by remember { mutableStateOf("") }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri == null) {
            finishExport()
            return@rememberLauncherForActivityResult
        }
        val pick = flight.selection.ifEmpty { selection }
        val pw = flight.passwordOrNull()
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                val r = runCatching {
                    context.contentResolver.openOutputStream(uri, "w")!!.use { out ->
                        DataExporter(source, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE).export(out, pick, pw)
                    }
                }
                // 删失败文档必须在后台线程，不能占主线程
                r.onFailure { ExportCleanup.deleteFailedDocument(context.contentResolver, uri) }
                r
            }
            result.onSuccess { r ->
                finishExport()
                if (r.vaultSkipped > 0) {
                    Toast.makeText(context, "已导出，有 ${r.vaultSkipped} 条密码无法解密，已跳过", Toast.LENGTH_LONG).show()
                }
                done = pendingName to uri
            }.onFailure {
                finishExport()
                Toast.makeText(context, "导出失败，请重试", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun startExport() {
        if (!flight.arm(selection, password, confirm)) return
        flight.vaultVerified = vaultVerified
        val go = {
            flight.markBusy()
            busy = true
            pendingName = BackupFormat.fileName(System.currentTimeMillis())
            runCatching { launcher.launch(pendingName) }.onFailure { finishExport() }
        }
        if (ExportCategory.VAULT in selection && !vaultVerified) verifyVault { go() } else go()
    }

    done?.let { d ->
        LaunchedEffect(d) { delay(8_000); if (done === d) done = null }
    }
    ExportDataScreen(
        summary = summary,
        selection = selection,
        password = password,
        confirm = confirm,
        showPassword = show,
        busy = busy,
        onToggle = { c ->
            when {
                c in selection -> {
                    selection = selection - c
                    if (c == ExportCategory.VAULT && !flight.busy) { flight.finish(); resetUiSecrets() }
                }
                c == ExportCategory.VAULT -> verifyVault { selection = selection + c }
                else -> selection = selection + c
            }
        },
        onPassword = { password = it },
        onConfirm = { confirm = it },
        onToggleShow = { show = !show },
        onExport = { startExport() },
        onBack = onBack,
        bottom = done?.let { d ->
            {
                ExportDoneBar(d.first, onShare = {
                    val send = Intent(Intent.ACTION_SEND).setType("application/zip")
                        .putExtra(Intent.EXTRA_STREAM, d.second)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    runCatching { context.startActivity(Intent.createChooser(send, "分享备份").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }, onDismiss = { done = null })
            }
        },
        onWallpaper = onWallpaper,
    )
}
