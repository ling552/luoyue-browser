package com.seleneling.browser.ui.chrome

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Safari 式滚动收起工具栏（0.2.6）。只管「该不该收起」，动画和留白由 [WebChromeScaffold] 负责。
 *
 *  - 网页向下滚动累计超过 [thresholdPx] → 收起；向上滚动累计超过 [thresholdPx] 的一半 → 展开。
 *  - 滚到页面顶部、或向下滚到页面底部 → 展开（底部的网站按钮条始终在胶囊上方，能点到）。
 *  - 收起/展开会改变网页高度，WebView 随之产生的滚动不是用户操作：变化后 [cooldownMs] 内忽略滚动。
 *  - [enabled] 为 false（编辑地址、查找、弹层、键盘、非网页）时一律展开。
 *
 * 0.2.9「灵动工具栏」模式（[islandMode]，工具栏在顶部时）：收起是常态。
 *  - 进入模式、重新允许收起（关掉弹层/编辑/键盘）、开始加载新页面 → 收起成灵动岛。
 *  - 只有用户点胶囊才展开；展开后任意方向滚动累计超过阈值 → 再收起。滚到顶/底不自动展开。
 */
class ChromeCollapseController(
    private val thresholdPx: Float,
    private val cooldownMs: Long = 350L,
    private val clock: () -> Long = { android.os.SystemClock.uptimeMillis() },
) {
    var collapsed by mutableStateOf(false)
        private set

    var enabled: Boolean = true
        set(value) {
            val was = field
            field = value
            if (!value) expand() else if (!was && islandMode) set(true)
        }

    var islandMode: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            accumulated = 0f
            if (value && enabled) set(true) else if (!value) set(false)
        }

    private var accumulated = 0f
    private var cooldownUntil = 0L

    /** [dy] > 0 表示内容向上走（手指上滑、往下看）。 */
    fun onScroll(dy: Int, atTop: Boolean, atBottom: Boolean) {
        if (!enabled) return
        if (clock() < cooldownUntil) { accumulated = 0f; return }
        if (islandMode) {
            if (collapsed || dy == 0) return
            accumulated += kotlin.math.abs(dy)
            if (accumulated > thresholdPx) set(true)
            return
        }
        if (atTop) { expand(); return }
        if (dy > 0 && atBottom) { expand(); return }
        if (dy == 0) return
        if ((dy > 0) != (accumulated > 0f) && accumulated != 0f) accumulated = 0f
        accumulated += dy
        when {
            !collapsed && accumulated > thresholdPx -> set(true)
            collapsed && accumulated < -thresholdPx / 2f -> set(false)
        }
    }

    fun expand() = set(false)

    /** 新页面开始加载 / 切换标签：普通模式展开；灵动工具栏模式收起。 */
    fun reset() { if (islandMode && enabled) set(true) else set(false) }

    fun collapse() { if (enabled) set(true) }

    /** 网页区域尺寸刚变过：短时间内的滚动回调来自重排，不算用户滚动。 */
    fun markLayoutChanged() {
        cooldownUntil = clock() + cooldownMs
        accumulated = 0f
    }

    private fun set(value: Boolean) {
        accumulated = 0f
        if (collapsed == value) return
        collapsed = value
        cooldownUntil = clock() + cooldownMs
    }
}
