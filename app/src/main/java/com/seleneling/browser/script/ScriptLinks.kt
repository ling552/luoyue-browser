package com.seleneling.browser.script

import android.net.Uri
import android.webkit.WebView
import java.util.WeakHashMap

/** 0.3.2：主框架导航到脚本链接时的分类。 */
enum class ScriptLinkKind {
    /** 路径以 `.user.js` 结尾：直接弹「安装脚本？」面板。 */
    USER_SCRIPT,
    /** 普通 `.js`：先读开头 64KB，只有含 `// ==UserScript==` 才弹面板，否则照常打开、不提示。 */
    PLAIN_JS,
    NONE,
}

object ScriptLinks {
    /** 只看 http(s)；按路径（去掉 ?query 和 #fragment）判断，大小写不敏感。 */
    fun classify(url: String?): ScriptLinkKind {
        if (url.isNullOrBlank()) return ScriptLinkKind.NONE
        val u = url.trim()
        val lower = u.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return ScriptLinkKind.NONE
        val afterScheme = u.substringAfter("://")
        val slash = afterScheme.indexOf('/')
        if (slash < 0) return ScriptLinkKind.NONE
        val path = afterScheme.substring(slash).substringBefore('#').substringBefore('?').lowercase()
        return when {
            path.endsWith(".user.js") -> ScriptLinkKind.USER_SCRIPT
            path.endsWith(".js") -> ScriptLinkKind.PLAIN_JS
            else -> ScriptLinkKind.NONE
        }
    }

    /** 面板里显示的来源域名。 */
    fun domain(url: String): String = runCatching { Uri.parse(url).host }.getOrNull()
        ?: url.substringAfter("://").substringBefore('/').substringBefore('?')

    // —— 「取消 = 照常打开」：给某个 WebView 放行一次同一网址，不再拦截 ——
    private val allowances = WeakHashMap<WebView, MutableSet<String>>()
    private val globalAllow = mutableSetOf<String>()

    @Synchronized fun allowOnce(view: WebView?, url: String) {
        if (view == null) globalAllow += url else allowances.getOrPut(view) { mutableSetOf() } += url
    }

    /** 有放行记录就消耗掉并返回 true（这一次照常打开）。 */
    @Synchronized fun consumeAllowance(view: WebView?, url: String): Boolean {
        val set = view?.let { allowances[it] }
        if (set != null && set.remove(url)) return true
        return globalAllow.remove(url)
    }
}
