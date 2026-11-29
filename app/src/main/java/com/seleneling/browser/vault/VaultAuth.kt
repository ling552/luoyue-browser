package com.seleneling.browser.vault

import android.app.KeyguardManager
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.view.WindowManager
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/** 指纹 / 锁屏能力。界面据此禁用「使用指纹解锁」并给出原因。 */
enum class VaultCapability(val reason: String?) {
    /** 有指纹且已设锁屏。 */
    BIOMETRIC_READY(null),
    /** 设了锁屏但没录指纹（或没有指纹硬件）：只能用锁屏密码。 */
    NO_BIOMETRIC_ENROLLED("手机还没有录入指纹"),
    NO_BIOMETRIC_HARDWARE("此设备不支持指纹"),
    /** 没设锁屏：保险箱打不开（设计稿 44）。 */
    NO_SCREEN_LOCK("请先在系统设置中设置锁屏密码");

    val canUseFingerprint: Boolean get() = this == BIOMETRIC_READY
    val canOpenVault: Boolean get() = this != NO_SCREEN_LOCK

    companion object {
        /** 纯映射，便于测试。 */
        fun from(deviceSecure: Boolean, biometricStatus: Int): VaultCapability = when {
            !deviceSecure -> NO_SCREEN_LOCK
            biometricStatus == BiometricManager.BIOMETRIC_SUCCESS -> BIOMETRIC_READY
            biometricStatus == BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> NO_BIOMETRIC_ENROLLED
            else -> NO_BIOMETRIC_HARDWARE
        }

        fun of(context: Context): VaultCapability {
            val km = context.getSystemService(KeyguardManager::class.java)
            val secure = km?.isDeviceSecure == true
            val status = runCatching { BiometricManager.from(context).canAuthenticate(fingerprintAuthenticators()) }
                .getOrDefault(BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE)
            return from(secure, status)
        }

        internal fun fingerprintAuthenticators(): Int =
            if (Build.VERSION.SDK_INT >= 30) BIOMETRIC_STRONG else BIOMETRIC_WEAK
    }
}

/**
 * 系统验证（设计稿 44：不做自定义指纹界面）。
 * - 指纹开：BiometricPrompt（指纹 + 锁屏密码兜底）。API 30+ 用 STRONG|DEVICE_CREDENTIAL；
 *   API 26–29 系统不支持 STRONG|DEVICE_CREDENTIAL 组合，用 WEAK|DEVICE_CREDENTIAL。
 * - 指纹关 / 「使用锁屏密码」：只用锁屏凭据（API 30+ DEVICE_CREDENTIAL；更早用 WEAK|DEVICE_CREDENTIAL，
 *   系统会显示「使用密码」入口）。
 * 失败次数由系统处理，不额外计数。
 */
object VaultAuthenticator {
    fun authenticators(useFingerprint: Boolean): Int = when {
        Build.VERSION.SDK_INT >= 30 && useFingerprint -> BIOMETRIC_STRONG or DEVICE_CREDENTIAL
        Build.VERSION.SDK_INT >= 30 -> DEVICE_CREDENTIAL
        else -> BIOMETRIC_WEAK or DEVICE_CREDENTIAL
    }

    fun authenticate(
        activity: FragmentActivity,
        title: String,
        subtitle: String?,
        useFingerprint: Boolean,
        onResult: (Boolean) -> Unit,
    ) {
        val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onResult(true)
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = onResult(false)
        })
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .apply { if (subtitle != null) setSubtitle(subtitle) }
            .setAllowedAuthenticators(authenticators(useFingerprint))
            .setConfirmationRequired(false)
            .build()
        runCatching { prompt.authenticate(info) }.onFailure { onResult(false) }
    }
}

/**
 * 解锁状态（纯逻辑）：
 * - 解锁后离开保险箱页面或应用超过 [RELOCK_MS] 重新上锁；
 * - 「显示 / 复制密码」在最近一次验证后 [REVEAL_GRACE_MS] 内免再验证。
 */
class VaultLock(private val clock: () -> Long) {
    var unlocked: Boolean = false
        private set
    private var lastVerifiedAt: Long = Long.MIN_VALUE / 2
    private var leftAt: Long? = null

    fun onVerified() { unlocked = true; lastVerifiedAt = clock(); leftAt = null }
    fun onLeave() { if (unlocked && leftAt == null) leftAt = clock() }
    fun onReturn() {
        val left = leftAt ?: return
        leftAt = null
        if (clock() - left >= RELOCK_MS) lock()
    }
    fun lock() { unlocked = false; leftAt = null; lastVerifiedAt = Long.MIN_VALUE / 2 }
    fun revealAllowed(): Boolean = unlocked && clock() - lastVerifiedAt <= REVEAL_GRACE_MS

    companion object {
        const val RELOCK_MS = 60_000L
        const val REVEAL_GRACE_MS = 30_000L
    }
}

/** 复制密码：标记为敏感内容（Android 13+ 不在剪贴板预览里显示），[CLEAR_MS] 后清空。 */
object SensitiveClipboard {
    const val CLEAR_MS = 60_000L
    private val handler by lazy { Handler(Looper.getMainLooper()) }
    private val lock = Any()
    @Volatile private var lastCopied: String? = null
    @Volatile private var copiedAt: Long = 0L

    fun copy(context: Context, label: String, text: String, clearAfterMs: Long = CLEAR_MS, now: Long = android.os.SystemClock.elapsedRealtime()) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val clip = ClipData.newPlainText(label, text)
        clip.description.extras = PersistableBundle().apply {
            if (Build.VERSION.SDK_INT >= 33) putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            else putBoolean("android.content.extra.IS_SENSITIVE", true)
        }
        cm.setPrimaryClip(clip)
        synchronized(lock) { lastCopied = text; copiedAt = now }
        val app = context.applicationContext
        handler.postDelayed({ clearIfStill(app, text) }, clearAfterMs)
    }

    /**
     * Android 10+ 在后台读剪贴板会得到 null，不能再用「读到的不等于密码就不清」。
     * 读不到（null）或读到的仍是密码：一律清空。
     */
    internal fun shouldClear(current: String?, expected: String): Boolean =
        current == null || current == expected

    internal fun clearIfStill(context: Context, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val current = runCatching { cm.primaryClip?.getItemAt(0)?.text?.toString() }.getOrNull()
        if (!shouldClear(current, text)) {
            synchronized(lock) { if (lastCopied == text) lastCopied = null }
            return
        }
        clearClip(cm)
        synchronized(lock) { if (lastCopied == text) lastCopied = null }
    }

    /** 回到前台：若距复制已超过 [CLEAR_MS]，再清一次（后台定时器可能没读到剪贴板）。 */
    fun onEnterForeground(context: Context, now: Long = android.os.SystemClock.elapsedRealtime()) {
        val expected = synchronized(lock) { lastCopied }
        val at = copiedAt
        if (expected == null || now - at < CLEAR_MS) return
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val current = runCatching { cm.primaryClip?.getItemAt(0)?.text?.toString() }.getOrNull()
        if (shouldClear(current, expected)) clearClip(cm)
        synchronized(lock) { if (lastCopied == expected) lastCopied = null }
    }

    private fun clearClip(cm: ClipboardManager) {
        if (Build.VERSION.SDK_INT >= 28) cm.clearPrimaryClip() else cm.setPrimaryClip(ClipData.newPlainText("", ""))
    }

    /** 测试用。 */
    internal fun resetForTest() { synchronized(lock) { lastCopied = null; copiedAt = 0L } }
}

/**
 * FLAG_SECURE：按持有者计数，保险箱 / 保存卡片明文 / 导出显示密码 / 对话框可叠加。
 * Compose [AlertDialog] 是独立窗口，必须另外给它加同一标志。
 */
object SecureWindow {
    private val holders = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    fun set(activity: android.app.Activity?, secure: Boolean, key: String = "default") {
        if (secure) holders.add(key) else holders.remove(key)
        apply(activity?.window)
    }

    fun apply(window: android.view.Window?) {
        val w = window ?: return
        if (holders.isNotEmpty()) w.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else w.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    fun applyDialog(window: android.view.Window?, secure: Boolean) {
        val w = window ?: return
        if (secure || holders.isNotEmpty()) w.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else w.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
}

/**
 * 保险箱「锁定类」开关：打开不用再验证（用户已在保险箱内）；
 * 关闭必须先通过系统指纹 / 锁屏凭据，取消或失败则保持原值。
 */
object VaultLockSettings {
    const val DISABLE_TITLE = "关闭指纹解锁"

    /** [from] → [to] 是否需要先验证。打开或保持不变都不必。 */
    fun requiresAuth(from: Boolean, to: Boolean): Boolean = from && !to

    /**
     * 用户点了开关。[verified] 仅在需要验证时有意义。
     * 返回应写入的新值；null 表示保持不变（需要验证但未通过 / 未改变）。
     */
    fun applyToggle(currentlyOn: Boolean, requested: Boolean, verified: Boolean): Boolean? = when {
        requested == currentlyOn -> null
        requiresAuth(currentlyOn, requested) && !verified -> null
        else -> requested
    }
}
