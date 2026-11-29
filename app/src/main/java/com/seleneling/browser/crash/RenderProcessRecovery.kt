package com.seleneling.browser.crash

/**
 * WebView 渲染进程消失（[android.webkit.WebViewClient.onRenderProcessGone]）的恢复计划。
 *
 * 0.3.5：3a9c983 未实现该回调，渲染进程崩溃会把整个应用带倒。
 * 同一渲染进程上的所有 WebView 都会收到回调。处理规则：
 *  - 对不上任何标签的 view：只卸下并销毁这个 view，绝不改当前标签里还活着的 WebView；
 *  - 后台标签：销毁死 view，记下 pendingUrl，切回来再加载，不立即重载、不改当前标签的恢复界面；
 *  - 只有当前标签才自动重载或显示「页面已崩溃」。
 * 第一次立刻重载当前页；短时间内再次崩溃则进入可恢复状态，避免死循环。
 */
object RenderProcessRecovery {
    /** 短时间内再次崩溃则不再自动重载，避免崩溃循环。 */
    const val LOOP_WINDOW_MS = 8_000L

    data class Plan(
        /** 要加载的地址；空表示没有可恢复的页面。 */
        val url: String,
        val title: String,
        /** true = 立即 loadUrl；false = 只显示恢复界面，等用户点重新加载。 */
        val autoReload: Boolean,
        /** 是否应展示「页面已崩溃」覆盖层。自动重载时也短暂展示，重载开始后由界面清掉。 */
        val showRecovery: Boolean,
    )

    data class MatchedTab(
        val id: String,
        val isCurrent: Boolean,
        val url: String?,
        val title: String? = null,
    )

    /**
     * 一次 onRenderProcessGone 该怎么处理。
     * [matched] 为 null 表示这个 view 不属于任何标签（只销毁它自己）。
     */
    data class Decision(
        val unmatched: Boolean,
        val tabId: String? = null,
        val isCurrent: Boolean = false,
        val autoReload: Boolean = false,
        val showRecovery: Boolean = false,
        val pendingUrl: String? = null,
        val recoveryUrl: String = "",
        val recoveryTitle: String = "",
    )

    /**
     * @param currentUrl 当前标签网址
     * @param title 当前标题
     * @param now 当前时间
     * @param lastCrashAtMs 该标签上一次渲染崩溃的时间；null 表示第一次
     */
    fun plan(
        currentUrl: String?,
        title: String?,
        now: Long = System.currentTimeMillis(),
        lastCrashAtMs: Long? = null,
    ): Plan {
        val url = currentUrl?.trim().orEmpty().let { u ->
            if (u.isBlank() || u == "about:blank") "" else u
        }
        val loop = lastCrashAtMs != null && now - lastCrashAtMs < LOOP_WINDOW_MS
        val canLoad = url.isNotEmpty()
        return Plan(
            url = url,
            title = title.orEmpty(),
            autoReload = canLoad && !loop,
            showRecovery = true,
        )
    }

    fun decide(
        matched: MatchedTab?,
        now: Long = System.currentTimeMillis(),
        lastCrashAtMs: Long? = null,
    ): Decision {
        if (matched == null) return Decision(unmatched = true)
        val plan = plan(matched.url, matched.title, now, lastCrashAtMs)
        val url = plan.url.ifBlank { null }
        return if (matched.isCurrent) {
            Decision(
                unmatched = false,
                tabId = matched.id,
                isCurrent = true,
                autoReload = plan.autoReload,
                showRecovery = plan.showRecovery && !plan.autoReload,
                pendingUrl = if (plan.autoReload) null else url,
                recoveryUrl = plan.url,
                recoveryTitle = plan.title,
            )
        } else {
            Decision(
                unmatched = false,
                tabId = matched.id,
                isCurrent = false,
                autoReload = false,
                showRecovery = false,
                pendingUrl = url,
                recoveryUrl = plan.url,
                recoveryTitle = plan.title,
            )
        }
    }
}
