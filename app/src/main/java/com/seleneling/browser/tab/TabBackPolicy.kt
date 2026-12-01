package com.seleneling.browser.tab

/**
 * 0.3.9：浏览层返回与会话持久化（纯逻辑，供单测复现「回到已关闭的页面/标签」）。
 *
 * 根因见 [shouldKeepHome]：WebView 回调不得把已经回到主页的标签再揭开；
 * 关闭的标签必须立刻从恢复记录里去掉并同步落盘。
 */
enum class TabBackAction {
    STOP_EDITING,
    CLOSE_FIND,
    /** 当前页还有网页历史，后退一页。 */
    GO_BACK_IN_PAGE,
    /** 没有网页历史，也不是从别的标签点链接打开的：回到主页（不关标签）。 */
    GO_HOME,
    /** 从别的标签点链接打开的新标签，停在第一页：关掉并回到来源标签。 */
    CLOSE_AND_RETURN_TO_OPENER,
    /** 正在加载新页且尚无已提交的上一页：先停止本次加载，停留在当前页而不直接跳回主页。 */
    STOP_LOADING,
    /** 已经在主页（或没有可关的东西）：交给系统（离开界面 / 进后台）。 */
    LEAVE,
}

object TabBackPolicy {
    /**
     * [showHome] 为真时，即使 WebView 仍有历史，也不得再 [GO_BACK_IN_PAGE]（那会揭开「已回到主页」的页面）。
     * 新标签第一页（没有网页历史）：有仍存在的来源标签则关闭并回去，否则回主页。
     */
    fun decide(
        editing: Boolean,
        showFind: Boolean,
        showHome: Boolean,
        canGoBack: Boolean,
        openerStillOpen: Boolean,
    ): TabBackAction = when {
        editing -> TabBackAction.STOP_EDITING
        showFind -> TabBackAction.CLOSE_FIND
        showHome -> TabBackAction.LEAVE
        canGoBack -> TabBackAction.GO_BACK_IN_PAGE
        openerStillOpen -> TabBackAction.CLOSE_AND_RETURN_TO_OPENER
        else -> TabBackAction.GO_HOME
    }

    /** WebView 已附着时以现场状态为准；未附着（null）才回退到缓存。 */
    fun liveCanGoBack(cached: Boolean, webViewCanGoBack: Boolean?): Boolean =
        webViewCanGoBack ?: cached

    fun liveCanGoForward(cached: Boolean, webViewCanGoForward: Boolean?): Boolean =
        webViewCanGoForward ?: cached

    /**
     * 0.3.12：补充加载瞬态保护——从已提交页面发起跳转途中（尚未形成新历史项），
     * 按返回先取消加载留在原页，绝不直接跳回主页。
     */
    fun decideWithNavigation(
        editing: Boolean,
        showFind: Boolean,
        showHome: Boolean,
        canGoBack: Boolean,
        openerStillOpen: Boolean,
        loadingPendingNavigation: Boolean,
    ): TabBackAction = when {
        editing -> TabBackAction.STOP_EDITING
        showFind -> TabBackAction.CLOSE_FIND
        showHome -> TabBackAction.LEAVE
        canGoBack -> TabBackAction.GO_BACK_IN_PAGE
        loadingPendingNavigation -> TabBackAction.STOP_LOADING
        openerStillOpen -> TabBackAction.CLOSE_AND_RETURN_TO_OPENER
        else -> TabBackAction.GO_HOME
    }

    /**
     * 在 WebBackForwardList 中向前找最近一条有效的上一页（跳过 about:blank 与连续同址重定向）。
     * 返回应传给 WebView.goBackOrForward(steps) 的负步数；找不到则返回 0。
     * [minIndex] 为 0.3.22 的会话边界：不得退到该下标之前（从主页打开新页后，
     * 新页下标即边界，旧会话的页面就此封存）。
     */
    fun backStepsToPreviousEntry(urls: List<String>, currentIndex: Int, minIndex: Int = 0): Int {
        if (currentIndex <= 0 || urls.isEmpty()) return 0
        val cur = urls.getOrNull(currentIndex)?.trim().orEmpty()
        var idx = currentIndex - 1
        while (idx >= minIndex) {
            val u = urls[idx].trim()
            if (u.isNotEmpty() && !u.equals("about:blank", ignoreCase = true) && (u != cur || idx == 0)) {
                return idx - currentIndex
            }
            idx--
        }
        return 0
    }

    /**
     * 0.3.22：标签内首次用户导航后清掉 [BrowserTab.openerId]。
     * 只有「刚打开、还没怎么用」的标签才允许后退到头时关掉并回来源标签；
     * 一旦用户在该标签里从已提交的页面出发去了新地址（与当前地址不同），
     * 该标签已独立浏览，后退到头应回主页而非关掉标签。
     * 首个页面尚未提交（[hasCommittedPage] 为假）时不清除——初始加载、重定向
     * 不算用户导航；同址重载也不算。
     */
    fun shouldClearOpener(
        openerId: String,
        hasCommittedPage: Boolean,
        startedUrl: String?,
        currentUrl: String,
    ): Boolean {
        if (openerId.isBlank() || !hasCommittedPage) return false
        val started = startedUrl?.trim().orEmpty()
        if (started.isEmpty() || started.equals("about:blank", ignoreCase = true)) return false
        return !started.equals(currentUrl.trim(), ignoreCase = true)
    }

    /** 0.3.22：后退耗尽历史、关掉当前标签回来源标签时的轻提示。 */
    fun returnToOpenerMessage(openerTitleOrUrl: String): String = "已返回到「$openerTitleOrUrl」"
}

/**
 * WebView 的 onPageStarted / onProgress / onNavigation 会带上当前网址。
 * 用户已经回到主页时，不得因此把 [BrowserTab.showHome] 清掉，否则切到后台再回来、
 * 或在新打开的界面按返回时，会重新露出刚才「关掉」的页面。
 */
object TabHomePolicy {
    fun shouldRevealFromNavigation(showHome: Boolean): Boolean = !showHome

    /** 停在主页时不要为了 pendingUrl 去创建/加载 WebView（否则加载回调会揭开页面）。 */
    fun shouldLoadPending(showHome: Boolean, pendingUrl: String?): Boolean =
        !showHome && !pendingUrl.isNullOrBlank()
}

/**
 * 前台恢复：只承认当前还活着的标签，绝不把磁盘里已经关掉的记录重新合并进来。
 */
object ForegroundTabs {
    fun liveIds(disk: PersistedTabs, currentIds: Set<String>): Set<String> =
        disk.tabs.map { it.id }.filter { it in currentIds }.toSet()

    /** 若磁盘比当前会话多出已关闭的 id，这些 id 必须被忽略（不得重新打开）。 */
    fun staleIds(disk: PersistedTabs, currentIds: Set<String>): Set<String> =
        disk.tabs.map { it.id }.filter { it !in currentIds }.toSet()
}

/**
 * 启动 Intent 只在首次创建时消费；重建（含进程被杀后系统带着原 Intent 回来）不得再打开
 * 用户已经关掉的下载页 / 标签。
 */
object LaunchIntentConsumption {
    fun shouldHonorOnCreate(savedInstanceStatePresent: Boolean): Boolean = !savedInstanceStatePresent
}
