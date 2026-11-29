package com.seleneling.browser.nav

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri

/**
 * 0.3.10：拦截非网页协议，避免 WebView 出现 ERR_UNKNOWN_URL_SCHEME，
 * 也不要把这类地址写进地址栏或历史。
 *
 * Android 11+（targetSdk 30+）上 [PackageManager.queryIntentActivities] 对自定义协议
 * 常返回空（清单 [queries] 只声明了 https），所以不能用它当「是否已安装」的门闩。
 * 它只用来尽力取应用名；取不到就用 intent 的包名或协议名，仍然弹出「打开外部应用」。
 * 真正有没有应用，等用户点「打开」后由 [attemptLaunch] 根据 [ActivityNotFoundException] 判断。
 */
object ExternalAppLinks {
    const val SELF_PACKAGE = "com.seleneling.browser"
    const val DIALOG_TITLE = "打开外部应用"
    const val ACTION_CANCEL = "取消"
    const val ACTION_OPEN = "打开"
    const val TOAST_NOT_INSTALLED = "未安装可打开此链接的应用"

    private val INTERNAL = setOf("http", "https", "about", "data", "blob", "javascript")

    fun schemeOf(url: String?): String? {
        val raw = url?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val idx = raw.indexOf(':')
        if (idx <= 0) return null
        return raw.substring(0, idx).lowercase()
    }

    fun isInternal(url: String?): Boolean {
        val scheme = schemeOf(url) ?: return false
        return scheme in INTERNAL
    }

    fun isExternal(url: String?): Boolean = !isInternal(url) && !schemeOf(url).isNullOrBlank()

    sealed class Decision {
        data class ConfirmLaunch(
            val intent: Intent,
            val appLabel: String,
            val scheme: String,
            val url: String,
            val fallbackUrl: String? = null,
        ) : Decision()

        data class FallbackUrl(val fallbackUrl: String) : Decision()

        data class NotInstalled(val scheme: String) : Decision()
    }

    sealed class LaunchResult {
        data object Started : LaunchResult()
        data class Fallback(val url: String) : LaunchResult()
        data object NotInstalled : LaunchResult()
    }

    fun interface AppResolver {
        /** 尽力返回能处理该 Intent 且不是自己的应用名；Android 11+ 上经常是 null。 */
        fun labelFor(intent: Intent): String?
    }

    fun packageResolver(pm: PackageManager, selfPackage: String = SELF_PACKAGE): AppResolver =
        AppResolver { intent ->
            val list = runCatching {
                pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
            }.getOrDefault(emptyList())
            val info = list.firstOrNull { it.activityInfo?.packageName != selfPackage } ?: return@AppResolver null
            val label = runCatching { info.loadLabel(pm).toString() }.getOrNull()
                ?.ifBlank { null }
                ?: info.activityInfo?.applicationInfo?.loadLabel(pm)?.toString()
            label?.ifBlank { null }
        }

    fun decide(url: String, resolver: AppResolver): Decision? {
        if (isInternal(url) || schemeOf(url).isNullOrBlank()) return null
        val scheme = schemeOf(url)!!
        return if (scheme == "intent") decideIntent(url, resolver) else decideCustom(url, scheme, resolver)
    }

    fun promptMessage(appLabel: String): String = "当前网页请求打开「$appLabel」"

    fun sanitizeViewIntent(intent: Intent): Intent {
        intent.addCategory(Intent.CATEGORY_BROWSABLE)
        intent.component = null
        intent.selector = null
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return intent
    }

    fun httpFallback(raw: String?): String? {
        val u = raw?.trim().orEmpty()
        if (u.isEmpty()) return null
        val scheme = schemeOf(u) ?: return null
        return if (scheme == "http" || scheme == "https") u else null
    }

    fun isSelfTarget(intent: Intent, selfPackage: String = SELF_PACKAGE): Boolean {
        val pkg = intent.`package` ?: intent.component?.packageName
        return pkg == selfPackage
    }

    /** 应用名：解析结果 → intent 指定的包名 → 协议名。 */
    fun displayLabel(intent: Intent, scheme: String, resolved: String?): String {
        resolved?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        intent.`package`?.trim()?.takeIf { it.isNotEmpty() && it != SELF_PACKAGE }?.let { return it }
        return scheme.ifBlank { "应用" }
    }

    /**
     * 点「打开」后真正启动。失败才走 http(s) fallback 或提示未安装。
     * [start] 默认可换成抛 [ActivityNotFoundException] / [SecurityException] 的测试替身。
     */
    fun attemptLaunch(
        intent: Intent,
        fallbackUrl: String?,
        start: (Intent) -> Unit,
    ): LaunchResult = try {
        start(intent)
        LaunchResult.Started
    } catch (_: ActivityNotFoundException) {
        launchFailure(fallbackUrl)
    } catch (_: SecurityException) {
        launchFailure(fallbackUrl)
    }

    private fun launchFailure(fallbackUrl: String?): LaunchResult {
        val fb = httpFallback(fallbackUrl)
        return if (fb != null) LaunchResult.Fallback(fb) else LaunchResult.NotInstalled
    }

    private fun decideIntent(url: String, resolver: AppResolver): Decision {
        val intent = runCatching { Intent.parseUri(url, Intent.URI_INTENT_SCHEME) }.getOrNull()
        val fallback = httpFallback(intent?.getStringExtra("browser_fallback_url"))
        if (intent == null) {
            return if (fallback != null) Decision.FallbackUrl(fallback) else Decision.NotInstalled("intent")
        }
        sanitizeViewIntent(intent)
        if (isSelfTarget(intent)) {
            return if (fallback != null) Decision.FallbackUrl(fallback) else Decision.NotInstalled("intent")
        }
        val innerScheme = intent.scheme?.takeIf { it.isNotBlank() } ?: "intent"
        val label = displayLabel(intent, innerScheme, resolver.labelFor(intent))
        return Decision.ConfirmLaunch(intent, label, innerScheme, url, fallback)
    }

    private fun decideCustom(url: String, scheme: String, resolver: AppResolver): Decision {
        val uri = runCatching { Uri.parse(url) }.getOrNull()
        val intent = sanitizeViewIntent(Intent(Intent.ACTION_VIEW, uri))
        if (isSelfTarget(intent)) return Decision.NotInstalled(scheme)
        val label = displayLabel(intent, scheme, resolver.labelFor(intent))
        return Decision.ConfirmLaunch(intent, label, scheme, url, fallbackUrl = null)
    }
}
