package com.seleneling.browser.settings

/**
 * 「清除浏览数据」里可以勾选的项。
 *
 * 顺序与弹层一致：历史 / 缓存 / Cookie / 网站数据。
 * 真正执行时还要看 [planBrowsingDataClear]：Cookie 与网站数据只允许
 * 在普通配置（主进程 / 普通 Profile）里清，隐身侧不碰。
 */
enum class BrowsingDataType(val label: String, val detail: String) {
    HISTORY("历史记录", "浏览记录与地址栏建议"),
    CACHE("缓存", "网页缓存、图片与临时文件"),
    COOKIES("Cookie", "普通窗口的登录状态"),
    SITE_DATA("网站数据", "本地存储、IndexedDB 等"),
}

data class BrowsingDataSelection(val selected: Set<BrowsingDataType> = BrowsingDataType.entries.toSet()) {
    val isEmpty: Boolean get() = selected.isEmpty()
    val includesHistory: Boolean get() = BrowsingDataType.HISTORY in selected
    val includesCache: Boolean get() = BrowsingDataType.CACHE in selected
    val includesCookies: Boolean get() = BrowsingDataType.COOKIES in selected
    val includesSiteData: Boolean get() = BrowsingDataType.SITE_DATA in selected

    fun toggle(type: BrowsingDataType): BrowsingDataSelection =
        copy(selected = if (type in selected) selected - type else selected + type)

    companion object {
        val all: BrowsingDataSelection = BrowsingDataSelection()
    }
}

/**
 * 实际清理计划。
 *
 * CookieManager 是进程级的，WebStorage 也是进程/配置级的：
 * - 隐身独立 Profile：主进程的 CookieManager / WebStorage 只对应普通 Profile；
 * - 隐身独立进程 `:incognito`：那里的清理只会作用于它自己，但**不要**在隐身进程里
 *   调用清 Cookie 的 API，避免误伤或清掉隐身 Profile 正在用的状态。
 * 因此隐身时强制 [cookies] / [siteData] 为 false，隐身数据交给
 * `incognito/IncognitoPolicy.kt` 的独立 Profile / 独立进程在关闭时丢弃。
 */
data class BrowsingDataPlan(
    val history: Boolean,
    val cache: Boolean,
    val cookies: Boolean,
    val siteData: Boolean,
) {
    val isEmpty: Boolean get() = !history && !cache && !cookies && !siteData
}

fun planBrowsingDataClear(selection: BrowsingDataSelection, isIncognito: Boolean): BrowsingDataPlan =
    BrowsingDataPlan(
        history = selection.includesHistory,
        cache = selection.includesCache,
        cookies = selection.includesCookies && !isIncognito,
        siteData = selection.includesSiteData && !isIncognito,
    )
