package com.seleneling.browser.find

import android.webkit.WebView
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class FindInPageState(
    val query: String = "",
    val active: Boolean = false,
    val matchCount: Int = 0,
    val activeIndex: Int = 0,
    val matchCase: Boolean = false,
)

/**
 * 页内查找。页面导航时应调用 [dismiss]。
 * 查找条要叠在 IME 上方（Compose 侧用 imePadding），这里只封装 WebView API。
 */
class FindInPageController(private val webView: () -> WebView?) {
    private val _state = MutableStateFlow(FindInPageState())
    val state: StateFlow<FindInPageState> = _state.asStateFlow()

    private val listener = WebView.FindListener { activeMatchOrdinal, numberOfMatches, isDoneCounting ->
        if (!isDoneCounting) return@FindListener
        val ordinal = if (numberOfMatches == 0) 0 else activeMatchOrdinal + 1
        _state.value = _state.value.copy(
            matchCount = numberOfMatches,
            activeIndex = ordinal,
        )
    }

    fun attach() {
        webView()?.setFindListener(listener)
    }

    fun updateQuery(query: String, matchCase: Boolean = _state.value.matchCase) {
        val view = webView() ?: return
        view.setFindListener(listener)
        if (query.isEmpty()) {
            view.clearMatches()
            _state.value = FindInPageState(matchCase = matchCase, active = true)
            return
        }
        _state.value = _state.value.copy(query = query, matchCase = matchCase, active = true)
        // findAllAsync 本身不区分大小写；大小写在注入查找前由页面 CSS / JS 无法可靠实现，
        // 这里先走系统 API，matchCase 留给后续 document-start 辅助脚本增强。
        view.findAllAsync(query)
    }

    fun next() {
        webView()?.findNext(true)
    }

    fun previous() {
        webView()?.findNext(false)
    }

    fun dismiss() {
        webView()?.clearMatches()
        _state.value = FindInPageState()
    }
}
