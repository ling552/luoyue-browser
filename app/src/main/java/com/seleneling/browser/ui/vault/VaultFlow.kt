package com.seleneling.browser.ui.vault

import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.seleneling.browser.settings.BrowserSettings
import com.seleneling.browser.vault.PasswordVault
import com.seleneling.browser.vault.SecureWindow
import com.seleneling.browser.vault.SensitiveClipboard
import com.seleneling.browser.vault.VaultAuthenticator
import com.seleneling.browser.vault.VaultCapability
import com.seleneling.browser.vault.VaultLock
import com.seleneling.browser.vault.VaultLockSettings

/**
 * 进程内的解锁状态。
 * 应用进后台 / 回前台由 [ProcessLifecycleOwner] 统一调用 [VaultLock.onLeave] / [onReturn]
 * （导出验证绝不能调用 [VaultLock.onVerified]，否则保险箱会一直保持解锁）。
 */
object VaultSession {
    val lock = VaultLock { android.os.SystemClock.elapsedRealtime() }
    private val _backgroundSeq = kotlinx.coroutines.flow.MutableStateFlow(0)
    /** 每次应用进入后台 +1，导出页 / 保存卡片据此复位。 */
    val backgroundSeq: kotlinx.coroutines.flow.StateFlow<Int> = _backgroundSeq
    @Volatile private var attached = false
    @Volatile private var app: android.content.Context? = null

    fun attach(context: android.content.Context) {
        app = context.applicationContext
        if (attached) return
        synchronized(this) {
            if (attached) return
            runCatching {
                androidx.lifecycle.ProcessLifecycleOwner.get().lifecycle.addObserver(
                    androidx.lifecycle.LifecycleEventObserver { _, e ->
                        when (e) {
                            androidx.lifecycle.Lifecycle.Event.ON_STOP -> {
                                lock.onLeave()
                                _backgroundSeq.value = _backgroundSeq.value + 1
                            }
                            androidx.lifecycle.Lifecycle.Event.ON_START -> {
                                lock.onReturn()
                                app?.let { com.seleneling.browser.vault.SensitiveClipboard.onEnterForeground(it) }
                            }
                            else -> Unit
                        }
                    },
                )
                attached = true
            }
        }
    }
}

private sealed interface VaultPage {
    data object List : VaultPage
    data class Detail(val id: String) : VaultPage
    data object Never : VaultPage
}

internal fun android.content.Context.findFragmentActivity(): FragmentActivity? {
    var c: android.content.Context? = this
    while (c is android.content.ContextWrapper) {
        if (c is FragmentActivity) return c
        c = c.baseContext
    }
    return null
}

/**
 * 设置 > 隐私与防护 > 密码保险箱：锁定页（44）→ 列表（43）→ 详情（43b）/ 从不保存的网站。
 * 整个流程 FLAG_SECURE（截图、录屏、最近任务缩略图都隐藏）。
 */
@Composable
fun VaultFlow(
    settings: BrowserSettings,
    onUpdateSettings: ((BrowserSettings) -> BrowserSettings) -> Unit,
    onBack: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onWallpaper: Boolean = false,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findFragmentActivity() }
    val vault = remember(context) { PasswordVault.get(context) }
    val entries by vault.entries.collectAsState()
    val never by vault.neverSites.collectAsState()
    val lock = VaultSession.lock
    var capability by remember { mutableStateOf(VaultCapability.of(context)) }
    fun readUnlocked(): Boolean {
        val cap = VaultCapability.of(context)
        capability = cap
        lock.onReturn()
        if (!cap.canOpenVault) lock.lock()
        return lock.unlocked
    }
    var unlocked by remember { mutableStateOf(readUnlocked()) }
    var page by remember { mutableStateOf<VaultPage>(VaultPage.List) }
    var query by remember { mutableStateOf("") }
    var revealed by remember { mutableStateOf<Pair<String, String>?>(null) }
    var editing by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var promptKey by remember { mutableIntStateOf(0) }
    val useFingerprint = settings.vaultFingerprint && capability.canUseFingerprint

    fun auth(title: String, fingerprint: Boolean = useFingerprint, then: () -> Unit) {
        val act = activity ?: return
        VaultAuthenticator.authenticate(act, title, null, fingerprint) { ok ->
            if (ok) { lock.onVerified(); unlocked = true; then() }
        }
    }

    DisposableEffect(activity) {
        SecureWindow.set(activity, true, "vault-flow")
        onDispose {
            SecureWindow.set(activity, false, "vault-flow")
            lock.onLeave()
        }
    }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_STOP -> { lock.onLeave(); revealed = null }
                Lifecycle.Event.ON_START -> {
                    val was = unlocked
                    unlocked = readUnlocked()
                    if (!unlocked) { revealed = null; if (was) promptKey++ }
                }
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    // 设计稿 44：进入即弹系统验证（开了指纹 → 指纹框；没开 → 锁屏密码），本页做底
    LaunchedEffect(unlocked, promptKey) {
        if (!unlocked && capability.canOpenVault) auth("解锁密码保险箱") {}
    }

    if (!unlocked) {
        VaultLockScreen(
            capability = capability,
            fingerprintOn = settings.vaultFingerprint,
            onBack = onBack,
            onUseFingerprint = { auth("解锁密码保险箱", fingerprint = true) {} },
            onUseCredential = { auth("解锁密码保险箱", fingerprint = false) {} },
            onOpenSecuritySettings = {
                runCatching { context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            },
            onWallpaper = onWallpaper,
        )
        return
    }

    when (val p = page) {
        VaultPage.List -> VaultListScreen(
            entries = com.seleneling.browser.vault.VaultSearch.filter(entries, query),
            totalCount = entries.size,
            neverCount = never.size,
            query = query,
            onQuery = { query = it },
            capability = capability,
            fingerprintOn = settings.vaultFingerprint,
            askSave = settings.askSavePasswords,
            onFingerprintChange = { on ->
                val current = settings.vaultFingerprint
                if (!com.seleneling.browser.vault.VaultLockSettings.requiresAuth(current, on)) {
                    VaultLockSettings.applyToggle(current, on, verified = true)?.let { v ->
                        onUpdateSettings { it.copy(vaultFingerprint = v) }
                    }
                } else {
                    auth(VaultLockSettings.DISABLE_TITLE) {
                        onUpdateSettings { it.copy(vaultFingerprint = false) }
                    }
                }
            },
            onAskSaveChange = { on -> onUpdateSettings { it.copy(askSavePasswords = on) } },
            onOpen = { page = VaultPage.Detail(it.id) },
            onDelete = { vault.delete(it.id) },
            onNeverList = { page = VaultPage.Never },
            onBack = onBack,
            onWallpaper = onWallpaper,
        )
        VaultPage.Never -> {
            VaultNeverScreen(never, onRemove = { vault.removeNever(it) }, onBack = { page = VaultPage.List }, onWallpaper = onWallpaper)
        }
        is VaultPage.Detail -> {
            val entry = entries.firstOrNull { it.id == p.id }
            if (entry == null) {
                LaunchedEffect(p.id) { page = VaultPage.List }
                return
            }
            BackHandler { revealed = null; page = VaultPage.List }
            fun withReveal(then: (String) -> Unit) {
                val go = {
                    vault.reveal(entry.id)?.let { pw -> then(pw) }
                        ?: Toast.makeText(context, "无法解密这条密码", Toast.LENGTH_SHORT).show()
                }
                if (lock.revealAllowed()) go() else auth("验证后查看密码") { go() }
            }
            VaultDetailScreen(
                entry = entry,
                revealedPassword = revealed?.takeIf { it.first == entry.id }?.second,
                now = System.currentTimeMillis(),
                onBack = { revealed = null; page = VaultPage.List },
                onToggleReveal = {
                    if (revealed?.first == entry.id) revealed = null else withReveal { revealed = entry.id to it }
                },
                onCopyUsername = {
                    com.seleneling.browser.ui.settings.copyText(context, entry.username)
                    Toast.makeText(context, "已复制账号", Toast.LENGTH_SHORT).show()
                },
                onCopyPassword = {
                    withReveal { pw ->
                        SensitiveClipboard.copy(context, "密码", pw)
                        Toast.makeText(context, VaultSpec.COPIED_TOAST, Toast.LENGTH_SHORT).show()
                    }
                },
                onOpenUrl = { onOpenUrl(entry.url.ifBlank { entry.origin }) },
                onEdit = { editing = true },
                onDelete = { confirmDelete = true },
                onWallpaper = onWallpaper,
            )
            if (editing) {
                VaultEditDialog(entry, onSave = { u, pw ->
                    val ok = vault.update(entry.id, u, pw)
                    if (ok) revealed = null
                    ok
                }, onDismiss = { editing = false })
            }
            if (confirmDelete) {
                ConfirmDeleteDialog(entry.host, entry.username, onConfirm = {
                    confirmDelete = false; revealed = null
                    vault.delete(entry.id)
                    page = VaultPage.List
                }, onDismiss = { confirmDelete = false })
            }
        }
    }
}
