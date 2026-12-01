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
 * 0.3.21：区分「真崩溃」与「被系统杀掉」——[RenderProcessGoneDetail.didCrash] 为 false
 * 时渲染进程是被系统因内存不足杀掉的，不是页面本身崩溃。快速上滑时每秒要光栅化大量新图块，
 * 内存吃紧的设备上系统会直接杀渲染进程；此前不区分一律自动重载，页面回到顶部、表单丢失，
 * 看起来就像「上滑自动重新加载」。被杀时不自动重载，改为显示恢复界面、等用户点重新加载。
 * 0.3.23：被系统杀掉与真崩溃分开记——kill 只记 lastRenderKillAt，不进 8 秒循环窗口；
 * 同一页面累计第 2 次真崩溃起不再自动重载；同一标签 30 秒内重复死亡只提示一次。
 */
object RenderProcessRecovery {
    /** 短时间内再次崩溃则不再自动重载，避免崩溃循环。 */
    const val LOOP_WINDOW_MS = 8_000L

    /**
     * 0.3.23：同一标签短时间内重复死亡只提示一次。共享渲染进程下一死全死，
     * 各标签的回调几乎同时到达，提示（Toast）按标签节流。
     */
    const val NOTIFY_THROTTLE_MS = 30_000L

    /** 同一标签上一次死亡距今不到 [NOTIFY_THROTTLE_MS] 时不再重复提示。 */
    fun shouldNotify(now: Long, lastNotifiedAtMs: Long?): Boolean =
        lastNotifiedAtMs == null || now - lastNotifiedAtMs >= NOTIFY_THROTTLE_MS

    /**
     * 恢复界面文案。0.3.23：所有标签共用一个渲染进程，一死全死，文案不再写
     * 「其他标签页不受影响」；被系统杀掉时说明是系统为释放内存关闭了页面。
     */
    data class OverlayCopy(val title: String, val subtitle: String)

    fun overlayCopy(didCrash: Boolean): OverlayCopy = if (didCrash) {
        OverlayCopy(title = "页面已崩溃", subtitle = "网页的渲染进程意外退出。")
    } else {
        OverlayCopy(title = "页面已关闭", subtitle = "系统为释放内存关闭了页面。")
    }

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
        /** 是否应向用户提示本次死亡（节流后）。false = 30 秒内已提示过，不再重复 Toast。 */
        val notify: Boolean = true,
    )

    /**
     * @param currentUrl 当前标签网址
     * @param title 当前标题
     * @param now 当前时间
     * @param lastCrashAtMs 该标签上一次**真崩溃**的时间；null 表示第一次。
     * 被系统杀掉（didCrash=false）不记在这里，不计入循环窗口。
     * @param didCrash 渲染进程是否真的崩溃（[RenderProcessGoneDetail.didCrash]）。
     * false = 被系统因内存不足杀掉，不自动重载，只显示恢复界面。
     * @param priorCrashCount 同一页面此前累计的真崩溃次数（未换页的前提下）。
     * 0.3.23：累计第 2 次崩溃起只显示恢复界面、不自动重载——反复崩溃的页面
     * 自动重载只会继续死循环。换到别的页面后计数从 0 起。
     */
    fun plan(
        currentUrl: String?,
        title: String?,
        now: Long = System.currentTimeMillis(),
        lastCrashAtMs: Long? = null,
        didCrash: Boolean = true,
        priorCrashCount: Int = 0,
    ): Plan {
        val url = currentUrl?.trim().orEmpty().let { u ->
            if (u.isBlank() || u == "about:blank") "" else u
        }
        val loop = lastCrashAtMs != null && now - lastCrashAtMs < LOOP_WINDOW_MS
        val canLoad = url.isNotEmpty()
        return Plan(
            url = url,
            title = title.orEmpty(),
            autoReload = canLoad && !loop && didCrash && priorCrashCount <= 0,
            showRecovery = true,
        )
    }

    fun decide(
        matched: MatchedTab?,
        now: Long = System.currentTimeMillis(),
        lastCrashAtMs: Long? = null,
        didCrash: Boolean = true,
        priorCrashCount: Int = 0,
        lastNotifiedAtMs: Long? = null,
    ): Decision {
        if (matched == null) return Decision(unmatched = true)
        val plan = plan(matched.url, matched.title, now, lastCrashAtMs, didCrash, priorCrashCount)
        val url = plan.url.ifBlank { null }
        val notify = shouldNotify(now, lastNotifiedAtMs)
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
                notify = notify,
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
                notify = notify,
            )
        }
    }
}
