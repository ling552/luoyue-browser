package com.seleneling.browser.tab

/**
 * 0.3.9：「关闭标签时提示撤销」。默认开启。底部「已关闭 xx · 撤销」，5 秒；
 * 多次关闭只保留最近一条。撤销恢复原来的位置；在会话内尽量保留该标签的 WebView 历史。
 */
data class UndoClosePrompt(
    val tabId: String,
    val title: String,
    val index: Int,
    val expiresAt: Long,
    val isIncognito: Boolean,
    val url: String = "",
) {
    fun label(): String {
        val name = displayTitle()
        return "已关闭「$name」"
    }

    fun displayTitle(maxChars: Int = 10): String {
        val name = title.trim().ifBlank { "标签页" }
        return if (name.length <= maxChars) name else name.take(maxChars - 1) + "…"
    }

    fun isExpired(now: Long): Boolean = now >= expiresAt
}

class UndoCloseController(
    private val timeoutMs: Long = TIMEOUT_MS,
    private val now: () -> Long = { System.currentTimeMillis() },
) {
    var current: UndoClosePrompt? = null
        private set

    /** 关闭时调用。返回被顶掉、需要真正销毁并写入「最近关闭」的上一条（若有）。 */
    fun onClosed(
        tabId: String,
        title: String,
        index: Int,
        isIncognito: Boolean,
        promptEnabled: Boolean,
        url: String = "",
    ): UndoClosePrompt? {
        val replaced = current
        current = if (promptEnabled) UndoClosePrompt(
            tabId = tabId,
            title = title,
            index = index,
            expiresAt = now() + timeoutMs,
            isIncognito = isIncognito,
            url = url,
        ) else null
        return replaced
    }

    fun peek(nowMs: Long = now()): UndoClosePrompt? {
        val p = current ?: return null
        if (p.isExpired(nowMs)) {
            current = null
            return null
        }
        return p
    }

    /** 用户点撤销：取出并清空当前提示。 */
    fun consumeUndo(): UndoClosePrompt? {
        val p = current
        current = null
        return p
    }

    /** 超时或被顶替后真正丢弃。 */
    fun expire(nowMs: Long = now()): UndoClosePrompt? {
        val p = current ?: return null
        if (!p.isExpired(nowMs)) return null
        current = null
        return p
    }

    fun clear() { current = null }

    companion object {
        const val TIMEOUT_MS = 5_000L
        const val SETTING_LABEL = "关闭标签时提示撤销"
        const val SETTING_DEFAULT = true
    }
}
