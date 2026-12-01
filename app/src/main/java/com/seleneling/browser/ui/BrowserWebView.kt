package com.seleneling.browser.ui

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebViewClient
import androidx.compose.ui.graphics.Color
import com.seleneling.browser.download.DownloadRequest
import com.seleneling.browser.incognito.IncognitoSession
import com.seleneling.browser.navigation.AddressInput
import com.seleneling.browser.privacy.HostBlocker
import com.seleneling.browser.privacy.ProtectionLevel
import java.io.ByteArrayInputStream

import com.seleneling.browser.script.ScriptLinkKind
import com.seleneling.browser.script.ScriptLinks

/** 暴露受保护的滚动范围，供条带滞回判定「收起后范围是否仍大于 48dp」。 */
internal class LuoYueWebView(context: android.content.Context) : WebView(context) {
    fun verticalScrollRangePx(): Float = com.seleneling.browser.ui.chrome.IslandTransparent.PageSnap.scrollRangePx(
        computeVerticalScrollRange(),
        computeVerticalScrollExtent(),
    )
}

internal class WebCallbacks(
    val onBlocked: (List<String>) -> Unit,
    val onProgress: (Float) -> Unit,
    val onTitle: (String) -> Unit,
    val onThemeColor: (Color?) -> Unit,
    val onNavigation: (WebView) -> Unit,
    val onPageStart: (String?) -> Unit,
    val onPageFinished: (WebView, String?) -> Unit,
    val onDownload: (DownloadRequest) -> Unit,
    /** 停止滚动约 400ms 后回调一次（用于刷新玻璃背景快照，不逐帧）。 */
    val onScrollSettled: () -> Unit,
    /** 每次滚动：dy > 0 表示往下看；atTop / atBottom 表示已到页面顶部/底部（用于 Safari 式收起工具栏）。 */
    val onScroll: (dy: Int, atTop: Boolean, atBottom: Boolean) -> Unit = { _, _, _ -> },
    /**
     * 0.3.2：主框架要导航到脚本链接（.user.js / 普通 .js，含重定向）。返回 true = 已接管（不加载页面）。
     * 参数：发起导航的 WebView、目标网址、当前页（作 Referer）。
     */
    val onScriptLink: (WebView, String, ScriptLinkKind, String?) -> Boolean = { _, _, _, _ -> false },
    /** 0.3.5：渲染进程崩溃。必须返回 true（已在 Client 里固定返回），这里负责销毁/重建。 */
    val onRenderProcessGone: (WebView, RenderProcessGoneDetail?) -> Unit = { _, _ -> },
    /** 0.3.5：html/body 的 CSS 背景色（纯色），给条带空隙用，不是像素平均。 */
    val onPageBackground: (Color?) -> Unit = {},
    /** 0.3.7：新页第一帧可见（揭开盖板）。参数为当前主框架 url，用于登录捕获按最终源重绑。 */
    val onPageCommitVisible: (String?) -> Unit = { _ -> },
    /** 0.3.21：视觉状态已就绪（WebView.postVisualStateCallback）——内容可在下一帧画出来，
     * 揭开盖板的主信号（commit 只保证旧页不再被画，不代表新页内容已画好）。 */
    val onVisualStateReady: () -> Unit = {},
    /** 0.3.21：网页请求开新窗口（target=_blank / window.open）。参数为新窗口的 WebView
     * 与 transport 消息；返回 true = 已接管（建新标签页）。 */
    val onCreateWindow: (WebView, android.os.Message) -> Boolean = { _, _ -> false },
    /** 0.3.21：网页调用 window.close() 关掉它开的窗口。 */
    val onCloseWindow: (WebView) -> Unit = {},
    /** 0.3.7：主框架出错（将显示错误页，揭开盖板）。子框架错误不要回调。 */
    val onMainFrameError: () -> Unit = {},
    /** 0.3.7：地址栏 / 历史更新。同文档导航（只改 #fragment）没有 onPageStarted，靠这里揭开误盖的板。 */
    val onVisitedHistory: (String?) -> Unit = { _ -> },
    val onAdblockHit: () -> Unit = {},
    /** 0.3.10：主框架非网页协议，已拦截，避免 ERR_UNKNOWN_URL_SCHEME。返回 true 表示已处理。 */
    val onExternalUrl: (WebView, String) -> Boolean = { _, _ -> false },
)

@SuppressLint("SetJavaScriptEnabled")
internal fun createBrowserWebView(
    context: android.content.Context,
    isIncognito: Boolean,
    session: IncognitoSession,
    blocker: HostBlocker,
    /** 当前主文档主机是否启用防护（设置「拦截跟踪主机」+ 菜单「站点防护」）。可在后台线程调用。 */
    protectionActive: (String?) -> Boolean,
    blockThirdPartyCookiesInIncognito: Boolean,
    cb: WebCallbacks,
    /** 0.3.0 夜间模式 / 无图模式 / 文字大小（每次读最新值）。 */
    contentPrefs: () -> WebContentPrefs = { WebContentPrefs(nightMode = false, noImages = false, textZoom = 100) },
    /** 0.3.9：广告拦截引擎（可在后台线程读取）。 */
    adblock: (() -> com.seleneling.browser.privacy.adblock.AdblockEngine?)? = null,
    pageUrlForAdblock: () -> String? = { null },
    blockWebRtc: () -> Boolean = { false },
): WebView {
    val blocked = linkedSetOf<String>()
    var navigationGeneration = 0
    val mainHost = java.util.concurrent.atomic.AtomicReference<String?>(null)
    val view = LuoYueWebView(context)
    view.layoutParams = ViewGroup.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.MATCH_PARENT,
    )
    view.setBackgroundColor(AndroidColor.WHITE)
    view.isSaveEnabled = false
    view.isSaveFromParentEnabled = false
    view.settings.javaScriptEnabled = true
    view.settings.domStorageEnabled = true
    view.settings.databaseEnabled = true
    view.settings.loadsImagesAutomatically = true
    view.settings.useWideViewPort = true
    view.settings.loadWithOverviewMode = true
    view.settings.builtInZoomControls = true
    view.settings.displayZoomControls = false
    view.settings.mediaPlaybackRequiresUserGesture = true
    view.settings.allowFileAccess = false
    // 0.3.21：允许网页开新窗口（target=_blank / window.open，大量搜索结果、购物站、支付页、
    // OAuth 登录页用它）。此前从未实现 onCreateWindow、setSupportMultipleWindows 也未设置
    // （默认 false），且 javaScriptCanOpenWindowsAutomatically=false，新窗口链接点下去
    // 没有任何反应，也不报错、不建新标签。
    view.settings.setSupportMultipleWindows(true)
    view.settings.javaScriptCanOpenWindowsAutomatically = true
    WebContentPrefsApplier.apply(view, contentPrefs())
    if (isIncognito) {
        session.applyTo(view)
        CookieManager.getInstance().setAcceptThirdPartyCookies(view, !blockThirdPartyCookiesInIncognito)
    }
    fun emptyResponse() = WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
    fun recordBlocked(view: WebView, host: String?) {
        synchronized(blocked) {
            host?.let { blocked.add(it) }
            val generation = navigationGeneration
            val hosts = blocked.toList()
            view.post {
                synchronized(blocked) {
                    if (generation == navigationGeneration) cb.onBlocked(hosts)
                }
            }
        }
    }
    fun injectCosmetic(view: WebView, url: String?) {
        val engine = adblock?.invoke() ?: return
        val host = com.seleneling.browser.privacy.HostBlocker.hostOf(url ?: "")
        val js = engine.hidingScript(host)
        if (js.isNotEmpty()) view.evaluateJavascript(js, null)
    }
    val settle = Runnable { cb.onScrollSettled() }
    // 0.3.21：视觉状态回调的 requestId 管理（见 VisualStateRequests）。
    val visualRequests = VisualStateRequests()
    fun requestVisualState(view: WebView) = visualRequests.request(view) { cb.onVisualStateReady() }
    view.setOnScrollChangeListener { v, _, scrollY, _, oldScrollY ->
        cb.onScroll(scrollY - oldScrollY, scrollY <= 0, !v.canScrollVertically(1))
        v.removeCallbacks(settle)
        v.postDelayed(settle, 400)
    }
    view.webViewClient = object : WebViewClient() {
        // WebView invokes onPageStarted for main-frame navigations only.
        override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
            mainHost.set(AddressInput.hostOf(url))
            synchronized(blocked) {
                navigationGeneration++
                blocked.clear()
            }
            // 0.3.21：每次导航申请一次视觉状态回调——「内容真正可画」才是揭开盖板的信号。
            requestVisualState(view)
            cb.onPageStart(url)
            cb.onBlocked(emptyList())
            cb.onThemeColor(null)
            cb.onNavigation(view)
            injectCosmetic(view, url)
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
            super.doUpdateVisitedHistory(view, url, isReload)
            cb.onVisitedHistory(url)
            // SPA history.pushState 不会走 onPageStarted，必须在这里同步 canGoBack / canGoForward。
            cb.onNavigation(view)
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url.toString()
            // 0.3.21：外部 scheme 不只看主框架——支付页常用隐藏 iframe / 子框架跳转触发
            // alipays://、weixin://、intent://，此前子框架一律 return false，WebView 自己
            // 去加载，在子框架里报 ERR_UNKNOWN_URL_SCHEME 静默失败。外部 scheme 不论在哪
            // 个框架都路由到 onExternalUrl（弹确认框 / 走 fallback）。
            if (com.seleneling.browser.nav.ExternalAppLinks.isExternal(url)) {
                return cb.onExternalUrl(view, url)
            }
            if (!request.isForMainFrame) return false
            val kind = ScriptLinks.classify(url)
            if (kind == ScriptLinkKind.NONE) return false
            if (ScriptLinks.consumeAllowance(view, url)) return false // 用户点了「取消」= 照常打开
            return cb.onScriptLink(view, url, kind, view.url)
        }

        override fun onPageCommitVisible(view: WebView, url: String?) {
            WebContentPrefsApplier.applyNightCss(view, contentPrefs().nightMode)
            cb.onPageCommitVisible(url)
            injectCosmetic(view, url)
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: android.webkit.WebResourceError) {
            if (request.isForMainFrame) cb.onMainFrameError()
        }

        @Deprecated("deprecated WebViewClient API, still invoked for main-frame errors on some WebViews")
        override fun onReceivedError(view: WebView, errorCode: Int, description: String?, failingUrl: String?) {
            cb.onMainFrameError()
        }

        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) {
            if (request.isForMainFrame) cb.onMainFrameError()
        }

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val url = request.url.toString()
            if (protectionActive(mainHost.get())) {
                val decision = blocker.shouldBlock(url, ProtectionLevel.STANDARD)
                if (decision.blocked) {
                    recordBlocked(view, decision.host)
                    return emptyResponse()
                }
            }
            val engine = adblock?.invoke()
            if (engine != null && engine.isEnabled()) {
                val page = pageUrlForAdblock() ?: view.url
                val type = com.seleneling.browser.privacy.adblock.RequestType.guess(
                    url, request.isForMainFrame, request.requestHeaders?.get("Accept"),
                )
                val hit = engine.shouldBlock(url, page, type)
                if (hit.blocked) {
                    engine.noteBlocked()
                    view.post { cb.onAdblockHit() }
                    return emptyResponse()
                }
            }
            return super.shouldInterceptRequest(view, request)
        }

        override fun onPageFinished(view: WebView, url: String?) {
            WebContentPrefsApplier.applyNightCss(view, contentPrefs().nightMode)
            cb.onNavigation(view)
            cb.onPageFinished(view, url)
            // 0.3.21：onPageStarted 漏掉时（Chromium 已知 bug，同时漏 commit），这里补申请一次
            // 视觉状态回调，否则本次导航永远等不到 visual-ready。onPageStarted 已申请过时
            // 再申请一次也无害——新 requestId 会取代旧的，旧 id 的回调到达时直接丢弃。
            requestVisualState(view)
            view.evaluateJavascript(
                """(function(){var m=document.querySelector('meta[name="theme-color"]');return m?m.content:"";})()""",
            ) { raw -> cb.onThemeColor(parseCssColor(raw)) }
            view.evaluateJavascript(PAGE_BG_JS) { raw -> cb.onPageBackground(parseCssColor(raw)) }
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail?): Boolean {
            cb.onRenderProcessGone(view, detail)
            return true
        }
    }
    view.webChromeClient = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView?, newProgress: Int) {
            cb.onProgress(newProgress / 100f)
            view?.let { cb.onNavigation(it) }
        }

        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: android.os.Message): Boolean {
            // 0.3.21：target=_blank / window.open() 开新窗口——交给界面以新标签页打开。
            // 回调负责把新 WebView 交给 transport 并 sendToTarget（见 BrowserScreen）。
            return cb.onCreateWindow(view, resultMsg)
        }

        override fun onCloseWindow(view: WebView) {
            // 0.3.21：网页 window.close() 关掉它开的窗口。
            cb.onCloseWindow(view)
        }

        override fun onReceivedTitle(view: WebView?, title: String?) {
            cb.onTitle(title.orEmpty())
        }

        override fun onPermissionRequest(request: android.webkit.PermissionRequest?) {
            val resources = request?.resources
            if (com.seleneling.browser.privacy.WebRtcShield.shouldDenyPermission(blockWebRtc(), resources)) {
                request?.deny()
                return
            }
            super.onPermissionRequest(request)
        }
    }
    view.setDownloadListener { url, userAgent, contentDisposition, mimeType, contentLength ->
        cb.onDownload(
            DownloadRequest(
                url = url,
                userAgent = userAgent,
                contentDisposition = contentDisposition,
                mimeType = mimeType,
                contentLength = if (contentLength > 0) contentLength else null,
                // 0.3.2：带上 Referer（当前页）；Cookie 由下载器按网址从 CookieManager 取（隐身用隐身会话的 Cookie）
                referer = view.url,
                isIncognito = isIncognito,
            ),
        )
    }
    return view
}

/**
 * 0.3.21：WebView.postVisualStateCallback 的 requestId 管理。
 *
 * 每次导航申请一个新 id；旧导航的回调到达时按 id 丢弃，避免旧页的视觉就绪把新导航的盖板
 * 提前揭开。Robolectric 下 WebView 不会真触发回调，这里只测 id 过滤逻辑本身，
 * 真机行为由 postVisualStateCallback 保证。
 * [post] 可注入：单测用假实现捕获回调、验证过期 id 被丢弃。
 */
internal class VisualStateRequests(
    private val post: (WebView, Long, WebView.VisualStateCallback) -> Unit =
        { view, id, cb -> view.postVisualStateCallback(id, cb) },
) {
    private var currentId = 0L

    fun request(view: WebView, onReady: () -> Unit) {
        val id = ++currentId
        post(view, id, object : WebView.VisualStateCallback() {
            override fun onComplete(requestId: Long) {
                // 只有最新一次申请的回调能触发——旧导航的回调即使晚到也直接丢弃
                // （只比对申请时捕获的 id 不够：旧回调带旧 id 也会比对成功）。
                if (requestId == currentId) onReady()
            }
        })
    }
}

internal fun parseCssColor(raw: String?): Color? = CssColors.parse(raw)

/** 解析 theme-color / getComputedStyle 的颜色字符串（#rgb / #rrggbb / rgb() / rgba()）。 */
object CssColors {
    fun parse(raw: String?): Color? {
        val value = raw?.trim()?.trim('"')?.trim() ?: return null
        if (value.isEmpty() || value == "null") return null
        runCatching { return Color(AndroidColor.parseColor(value)) }
        val m = Regex("""rgba?\(\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)(?:\s*,\s*([0-9.]+))?\s*\)""", RegexOption.IGNORE_CASE).matchEntire(value)
            ?: return null
        val r = m.groupValues[1].toInt().coerceIn(0, 255)
        val g = m.groupValues[2].toInt().coerceIn(0, 255)
        val b = m.groupValues[3].toInt().coerceIn(0, 255)
        val a = m.groupValues[4].takeIf { it.isNotBlank() }?.toFloat()?.coerceIn(0f, 1f) ?: 1f
        if (a <= 0f) return null
        return Color(red = r / 255f, green = g / 255f, blue = b / 255f, alpha = a)
    }
}

/** 取 html / body 的 CSS 背景色（纯色）。透明则返回空，由界面按配色兜底白 / #16181E。 */
internal const val PAGE_BG_JS = """(function(){
  function hex(s){
    var m=s && s.match(/rgba?\((\d+),\s*(\d+),\s*(\d+)/);
    if(!m) return s||'';
    function h(n){n=+n;return (n<16?'0':'')+n.toString(16);}
    return '#'+h(m[1])+h(m[2])+h(m[3]);
  }
  function bg(el){
    if(!el) return '';
    var s=getComputedStyle(el).backgroundColor;
    if(!s || s==='transparent' || s==='rgba(0, 0, 0, 0)') return '';
    return hex(s);
  }
  return bg(document.documentElement)||bg(document.body)||'';
})()"""
