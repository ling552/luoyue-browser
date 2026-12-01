package com.seleneling.browser.tab

import android.content.Context
import android.webkit.WebView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import com.seleneling.browser.script.ScriptRuntime
import java.util.UUID

/**
 * 一个标签页。WebView 按需创建（恢复的标签首次切到前台才创建并加载 [pendingUrl]）。
 * 所有界面要读的字段都是 Compose state，WebView 回调直接写这里，避免闭包拿到旧值。
 */
class BrowserTab(
    val id: String = UUID.randomUUID().toString(),
    url: String = "",
    title: String = "",
    val isIncognito: Boolean,
    openerId: String = "",
) {
    var url by mutableStateOf(url)
    var title by mutableStateOf(title)
    var canGoBack by mutableStateOf(false)
    var canGoForward by mutableStateOf(false)
    var progress by mutableFloatStateOf(0f)
    /** 显示本地主页（收藏 / 空白）而不是网页。 */
    var showHome by mutableStateOf(url.isBlank())
    var themeTint by mutableStateOf<Color?>(null)
    var blockedHosts by mutableStateOf<List<String>>(emptyList())
    var adblockBlockedCount by mutableStateOf(0)
    var desktopMode by mutableStateOf(false)
    var thumbnail by mutableStateOf<ImageBitmap?>(null)
    var webView: WebView? by mutableStateOf(null)
    var scripts: ScriptRuntime? = null
    /** 尚未创建 WebView 时要加载的地址（恢复的标签或新标签自定义主页）。 */
    var pendingUrl: String? = url.ifBlank { null }
    /** 0.3.13：新建 WebView 尚未附着到窗口时暂存待加载地址，待 addView 附着后再 loadUrl，避免首帧白屏。 */
    var deferredLoadUrl: String? = null
    var deferredLoadHeaders: Map<String, String> = emptyMap()
    var deferredLoadGen: Int = 0
    var pendingScrollY: Int = 0
    /** 该标签因渲染进程退出进入可恢复状态（「页面已崩溃」）。按标签独立，后台结果不得覆盖前台。 */
    var renderCrashed by mutableStateOf(false)
    var renderCrashUrl by mutableStateOf("")
    /** 该标签上一次渲染进程退出的时间，用于避免短时间重载死循环。 */
    var lastRenderCrashAt: Long? = null
    /** 0.3.7：新导航盖住旧页残留画面，见 [NavCover]。 */
    var navCover by mutableStateOf(NavCover())
    /** 从哪个标签点链接打开的；来源已关闭则为空。 */
    var openerId by mutableStateOf(openerId)
    /**
     * 0.3.22：从主页发起导航后，新页在 WebView 前进后退栈中的下标（即当前会话的起点）。
     * 后退不得越过该下标回到主页前的旧页；-1 表示没有待封存的旧会话。
     * 运行时态，不落盘（见 [toPersisted]）。
     */
    var homeBoundaryIndex by mutableStateOf(-1)
    /** 0.3.22：该标签是否已有页面提交完成（用于判断一次导航是不是“首次用户导航”）。 */
    var hasCommittedPage: Boolean = false

    val hasPage: Boolean get() = url.isNotBlank() && url != "about:blank"

    fun toPersisted() = PersistedTab(
        id = id,
        url = if (hasPage) url else "",
        title = title,
        scrollY = webView?.scrollY ?: 0,
        showHome = showHome,
        openerId = openerId,
        desktopMode = desktopMode,
    )
}

/** 普通标签的持久化（SharedPreferences，一条字符串）。 */
class TabsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("luoyue_tabs", Context.MODE_PRIVATE)

    fun load(): PersistedTabs = PersistedTabsCodec.decode(prefs.getString(KEY, null))

    fun save(tabs: List<BrowserTab>, activeId: String?, now: Long = System.currentTimeMillis()) {
        val normal = tabs.filter { !it.isIncognito }
        val idx = normal.indexOfFirst { it.id == activeId }.coerceAtLeast(0)
        // 关闭标签后必须立刻落盘（commit），不能等到进后台。apply() 在进程被立刻杀掉时可能还没写完。
        prefs.edit().putString(KEY, PersistedTabsCodec.encode(PersistedTabs(normal.map { it.toPersisted() }, idx, now))).commit()
    }

    fun clear() { prefs.edit().remove(KEY).commit() }

    private companion object { const val KEY = "open_tabs" }
}
