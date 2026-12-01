package com.seleneling.browser.tab

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * 0.3.4：「打开上次的页面」。
 * 0.3.3 冷启动会无提示地恢复已保存的普通标签（等于本枚举的 [OPEN]）。
 * 新默认是 [ASK]：在主页底部弹出询问卡片。
 */
enum class RestorePolicy(val label: String) {
    OPEN("打开"),
    ASK("询问"),
    CLOSE("关闭");

    fun caption(): String = when (this) {
        OPEN -> "启动后直接恢复关闭前的全部标签页和分组"
        ASK -> "启动时先问一次，选「恢复」就打开上次的全部页面"
        CLOSE -> "每次都从主页开始，不恢复"
    }
}

sealed class StartPlan {
    data class RestoreNow(val state: PersistedTabs) : StartPlan()
    data class Ask(val state: PersistedTabs) : StartPlan()
    data object Fresh : StartPlan()
}

object RestoreLogic {
    const val SETTING_LABEL = "打开上次的页面"
    const val SETTING_GROUP = "启动"
    const val INCOGNITO_ROW = "包含隐身窗口"
    const val INCOGNITO_VALUE = "永不恢复"
    const val REMEMBER = "记住我的选择"
    const val FOOTNOTE = "可在 设置 > 启动 中修改"
    const val RESTORE = "恢复"
    const val DONT_RESTORE = "不恢复"

    fun meaningful(state: PersistedTabs): PersistedTabs {
        val tabs = state.tabs.filter { it.url.isNotBlank() }
        // 0.3.23：分组随状态一起保留（含空组）；groupId 指向不存在的组在恢复时清洗。
        if (tabs.isEmpty()) return PersistedTabs(emptyList(), 0, state.savedAt, state.groups)
        val idx = state.tabs.getOrNull(state.activeIndex)?.let { t -> tabs.indexOfFirst { it.id == t.id } }?.takeIf { it >= 0 }
            ?: state.activeIndex.coerceIn(0, tabs.lastIndex)
        return PersistedTabs(tabs, idx, state.savedAt, state.groups)
    }

    fun plan(policy: RestorePolicy, saved: PersistedTabs, incognito: Boolean): StartPlan {
        if (incognito) return StartPlan.Fresh
        val state = meaningful(saved)
        if (state.tabs.isEmpty()) return StartPlan.Fresh
        return when (policy) {
            RestorePolicy.OPEN -> StartPlan.RestoreNow(state)
            RestorePolicy.ASK -> StartPlan.Ask(state)
            RestorePolicy.CLOSE -> StartPlan.Fresh
        }
    }

    fun askTitle(count: Int) = "恢复上次的 $count 个页面？"

    /** 前 3 个站名 + 关闭时间，超长由界面省略。 */
    fun askSubtitle(state: PersistedTabs, now: Long = System.currentTimeMillis(), zone: TimeZone = TimeZone.getTimeZone("Asia/Shanghai")): String {
        val names = state.tabs.mapNotNull { siteName(it.url, it.title) }.distinct().take(3)
        val whenText = closedAtLabel(state.savedAt, now, zone)
        return (names.joinToString("、") + if (whenText != null) " · $whenText" else "").trim(' ', '·', '、')
    }

    fun rememberPolicy(restoreChosen: Boolean): RestorePolicy = if (restoreChosen) RestorePolicy.OPEN else RestorePolicy.CLOSE

    fun siteName(url: String, title: String = ""): String? {
        val host = PageHitsHost(url)?.removePrefix("www.")
        val t = title.trim()
        // 短标题（知乎、哔哩哔哩）比完整主机名更适合副标题；GitHub 等同样缩短。
        if (t.isNotEmpty() && t.length <= 8 && '.' !in t && '/' !in t) return t
        return host ?: t.takeIf { it.isNotEmpty() }?.take(20)
    }

    fun closedAtLabel(savedAt: Long, now: Long, zone: TimeZone): String? {
        if (savedAt <= 0L) return null
        val calNow = Calendar.getInstance(zone).apply { timeInMillis = now }
        val calThen = Calendar.getInstance(zone).apply { timeInMillis = savedAt }
        val fmt = SimpleDateFormat("HH:mm", Locale.CHINA).apply { timeZone = zone }
        val time = fmt.format(Date(savedAt))
        val sameDay = calNow.get(Calendar.YEAR) == calThen.get(Calendar.YEAR) &&
            calNow.get(Calendar.DAY_OF_YEAR) == calThen.get(Calendar.DAY_OF_YEAR)
        val yest = Calendar.getInstance(zone).apply { timeInMillis = now; add(Calendar.DAY_OF_YEAR, -1) }
        val isYest = yest.get(Calendar.YEAR) == calThen.get(Calendar.YEAR) &&
            yest.get(Calendar.DAY_OF_YEAR) == calThen.get(Calendar.DAY_OF_YEAR)
        return when {
            sameDay -> "今天 $time 关闭"
            isYest -> "昨天 $time 关闭"
            else -> {
                val d = SimpleDateFormat(if (calNow.get(Calendar.YEAR) == calThen.get(Calendar.YEAR)) "M月d日" else "yyyy年M月d日", Locale.CHINA).apply { timeZone = zone }
                "${d.format(Date(savedAt))} $time 关闭"
            }
        }
    }

    /** 外部链接冷启动：询问时仍然打开链接，并继续询问其余页面。 */
    fun withExternalLink(plan: StartPlan, hasExternal: Boolean): Boolean =
        hasExternal && plan is StartPlan.Ask
}

private fun PageHitsHost(url: String): String? = try {
    java.net.URI(url).host
} catch (_: Exception) { null }
