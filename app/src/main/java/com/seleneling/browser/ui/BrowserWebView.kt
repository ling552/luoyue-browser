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
import android.webkit.ValueCallback
import android.net.Uri
import android.webkit.WebChromeClient.FileChooserParams
import androidx.compose.ui.graphics.Color
import com.seleneling.browser.download.DownloadRequest
import com.seleneling.browser.incognito.IncognitoSession
import com.seleneling.browser.navigation.AddressInput
import com.seleneling.browser.privacy.HostBlocker
import com.seleneling.browser.privacy.ProtectionLevel
import java.io.ByteArrayInputStream

import com.seleneling.browser.identity.DesktopModeApplier
import com.seleneling.browser.script.ScriptLinkKind
import com.seleneling.browser.script.ScriptLinks

/** 暴露受保护的滚动范围，供条带滞回判定「收起后范围是否仍大于 48dp」。 */
internal class LuoYueWebView(context: android.content.Context) : WebView(context) {
    override fun onTouchEvent(event: android.view.MotionEvent): Boolean {
        if (event.pointerCount > 1) parent?.requestDisallowInterceptTouchEvent(true)
        val handled = super.onTouchEvent(event)
        if (event.actionMasked == android.view.MotionEvent.ACTION_UP ||
            event.actionMasked == android.view.MotionEvent.ACTION_CANCEL
        ) parent?.requestDisallowInterceptTouchEvent(false)
        return handled
    }

    private val visualStateRequests = VisualStateRequests()
    var visualReadySeen: Boolean = false
        private set

    fun beginVisualStateGeneration() {
        visualStateRequests.beginNavigation()
        visualReadySeen = false
    }

    fun requestVisualState(onReady: () -> Unit) {
        visualStateRequests.request(this) {
            visualReadySeen = true
            onReady()
        }
    }

    fun verticalScrollRangePx(): Float = com.seleneling.browser.ui.chrome.IslandTransparent.PageSnap.scrollRangePx(
        computeVerticalScrollRange(),
        computeVerticalScrollExtent(),
    )

    internal var onDestroyWebAccess: (() -> Unit)? = null
    private var webAccessCancelled = false

    override fun destroy() {
        if (!webAccessCancelled) {
            webAccessCancelled = true
            runCatching { onDestroyWebAccess?.invoke() }
        }
        super.destroy()
    }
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
    val onCreateWindow: (WebView, Boolean, android.os.Message) -> Boolean = { _, _, _ -> false },
    /** 0.3.21：网页调用 window.close() 关掉它开的窗口。 */
    val onCloseWindow: (WebView) -> Unit = {},
    /** 0.3.7：主框架出错（将显示错误页，揭开盖板）。子框架错误不要回调。 */
    val onMainFrameError: () -> Unit = {},
    /** 0.3.7：地址栏 / 历史更新。同文档导航（只改 #fragment）没有 onPageStarted，靠这里揭开误盖的板。 */
    val onVisitedHistory: (String?) -> Unit = { _ -> },
    val onAdblockHit: () -> Unit = {},
    /** SAF document picker request; callback ownership is completed by BrowserScreen exactly once. */
    val onFileChooserRequest: (WebView, ValueCallback<Array<Uri>>, FileChooserParams) -> Unit = { _, callback, _ -> callback.onReceiveValue(null) },
    /** User-approved media request; runtime Android permission must be checked before grant. */
    val onWebPermissionRequest: (WebView, android.webkit.PermissionRequest) -> Unit = { _, request -> request.deny() },
    val onWebPermissionRequestCanceled: (WebView, android.webkit.PermissionRequest) -> Unit = { _, _ -> },
    val onGeolocationPermissionsRequest: (WebView, String, android.webkit.GeolocationPermissions.Callback) -> Unit = { _, origin, callback -> callback.invoke(origin, false, false) },
    /** Cancels pending chooser/site access when navigation starts or the WebView is destroyed. */
    val onCancelWebAccess: (WebView) -> Unit = {},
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
    /**
     * 0.3.22：当前导航是否要桌面视口（按目标网址实时判定，站点规则也算在内）。
     * 为 true 时在页面开始 / 完成时补注入视口改写脚本：document-start 登记是主渠道，
     * 这里是兜底——设备不支持 document-start 时靠它生效；页面脚本后改 viewport meta
     * 时靠它在完成时再改回去（脚本自身幂等，重复注入无害）。
     */
    desktopViewportActive: (String?) -> Boolean = { false },
): WebView {
    val blocked = linkedSetOf<String>()
    var navigationGeneration = 0
    val mainHost = java.util.concurrent.atomic.AtomicReference<String?>(null)
    val view = LuoYueWebView(context)
    view.onDestroyWebAccess = { cb.onCancelWebAccess(view) }
    view.settings.setGeolocationEnabled(true)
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
    // 0.3.22：上次 doUpdateVisitedHistory / onPageStarted 见到的主文档地址（去 #fragment），
    // 供 doUpdateVisitedHistory 判断是不是 SPA 内跳。不能用 view.url 比较——回调到达时
    // view.url 已经是新地址，永远比不出差别。
    var lastVisitedUrl: String? = null
    // 0.3.21：视觉状态回调的 requestId 管理（见 VisualStateRequests）。
    // 0.3.22：onPageFinished 的补申请只在视觉状态尚未就绪时才发——此前无条件补申请，
    // 新 id 会作废 onPageStarted 的申请（VisualStateRequests 只认最新 id），快页 /
    // 缓存页在 onPageFinished 之前就已画好时，补申请再无新的视觉变化可触发回调，
    // visualReady 永远等不到，只能靠 2.5 秒兜底。
    fun requestVisualState(view: WebView) {
        val webView = view as? LuoYueWebView ?: return
        webView.requestVisualState { cb.onVisualStateReady() }
    }
    view.setOnScrollChangeListener { v, _, scrollY, _, oldScrollY ->
        cb.onScroll(scrollY - oldScrollY, scrollY <= 0, !v.canScrollVertically(1))
        v.removeCallbacks(settle)
        v.postDelayed(settle, 400)
    }
    view.webViewClient = object : WebViewClient() {
        // WebView invokes onPageStarted for main-frame navigations only.
        override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
            cb.onCancelWebAccess(view)
            mainHost.set(AddressInput.hostOf(url))
            synchronized(blocked) {
                navigationGeneration++
                blocked.clear()
            }
            // 0.3.22：桌面视口尽早改写（此时文档可能还没就绪，脚本自己会轮询等 head；
            // onPageFinished 还会再注入一次兜底）。
            if (desktopViewportActive(url)) {
                runCatching { view.evaluateJavascript(DesktopModeApplier.desktopViewportScript(), null) }
            }
            // 0.3.21：每次导航申请一次视觉状态回调——「内容真正可画」才是揭开盖板的信号。
            // 0.3.22：新导航开始，清掉上一导航未完成的申请（旧 id 的回调晚到直接丢弃），
            // 再申请本次的；同一次导航内的多次申请都有效，任一到达即就绪。
            (view as? LuoYueWebView)?.beginVisualStateGeneration()
            lastVisitedUrl = url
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
            // 0.3.22：SPA 内跳（history.pushState）不走 onPageStarted / onPageFinished，
            // 视觉状态变化完全不在现有机制覆盖内。路径确实变了（不只是 #fragment）且不是
            // 刷新时，也申请一次视觉状态回调——到达后只标记 visualReady（揭开信号的
            // 补位），不再进空白探针。刷新与同文档 hash 跳转不申请：前者会走 onPageStarted，
            // 后者页面没换。
            // 0.3.23：内跳的 visual-ready 不进探针——揭开后 1.2 秒空白复查整条链已删，
            // visual-ready 本身就是「内容可画」的信号；兜底探空白只在整页导航的
            // visualMissed 触发后才做，SPA 内跳不盖板、不武装兜底，自然不探。
            if (isSpaNavigation(lastVisitedUrl, url, isReload)) {
                requestVisualState(view)
            }
            lastVisitedUrl = url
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
            lastVisitedUrl = url
            // 0.3.22：桌面视口在完成时再注入一次——此时文档一定就绪，改写 viewport meta
            // 会触发重排；设备不支持 document-start 时全靠这一次生效。
            if (desktopViewportActive(url)) {
                runCatching { view.evaluateJavascript(DesktopModeApplier.desktopViewportScript(), null) }
            }
            // 0.3.21：onPageStarted 漏掉时（Chromium 已知 bug，同时漏 commit），这里补申请一次
            // 视觉状态回调，否则本次导航永远等不到 visual-ready。
            // 0.3.22：只在视觉状态尚未就绪时补申请——onPageStarted 的申请若还没回来，
            // 补申请的新 id 会作废它（0.3.21 的 VisualStateRequests 只认最新 id）；快页 /
            // 缓存页在 onPageFinished 之前就已画好时，补申请再无新的视觉变化可触发回调，
            // visualReady 永远等不到。已就绪时不再申请。导航内多 id 有效见 VisualStateRequests。
            if ((view as? LuoYueWebView)?.visualReadySeen != true) requestVisualState(view)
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
        override fun onShowFileChooser(
            webView: WebView?,
            filePathCallback: ValueCallback<Array<Uri>>?,
            fileChooserParams: FileChooserParams?,
        ): Boolean {
            val callback = filePathCallback ?: return false
            val completion = OneShotCompletion<Array<Uri>?> { callback.onReceiveValue(it) }
            val guardedCallback = ValueCallback<Array<Uri>> { completion.complete(it) }
            val params = fileChooserParams
            if (webView == null || params == null) {
                completion.complete(null)
                return true
            }
            return try {
                cb.onFileChooserRequest(webView, guardedCallback, params)
                true
            } catch (_: Exception) {
                completion.complete(null)
                true
            }
        }

        override fun onProgressChanged(view: WebView?, newProgress: Int) {
            cb.onProgress(newProgress / 100f)
            view?.let { cb.onNavigation(it) }
        }

        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: android.os.Message): Boolean {
            // 自动弹窗可能为页面不断分配新 WebView；仅将用户明确手势触发的窗口交给界面层。
            if (!isUserGesture) return false
            // 0.3.21：target=_blank / window.open() 开新窗口——交给界面以新标签页打开。
            // 回调负责把新 WebView 交给 transport 并 sendToTarget（见 BrowserScreen）。
            return cb.onCreateWindow(view, true, resultMsg)
        }

        override fun onCloseWindow(view: WebView) {
            // 0.3.21：网页 window.close() 关掉它开的窗口。
            cb.onCloseWindow(view)
        }

        override fun onReceivedTitle(view: WebView?, title: String?) {
            cb.onTitle(title.orEmpty())
        }

        override fun onPermissionRequest(request: android.webkit.PermissionRequest?) {
            request ?: return
            val resources = request.resources
            if (com.seleneling.browser.privacy.WebRtcShield.shouldDenyPermission(blockWebRtc(), resources) ||
                WebPermissionPolicy.allowedMediaResources(resources?.toList()) == null ||
                !WebPermissionPolicy.matchesCurrentOrigin(request.origin.toString(), view.url)
            ) {
                request.deny()
                return
            }
            cb.onWebPermissionRequest(view, request)
        }

        override fun onPermissionRequestCanceled(request: android.webkit.PermissionRequest?) {
            request?.let { cb.onWebPermissionRequestCanceled(view, it) }
        }

        override fun onGeolocationPermissionsShowPrompt(
            origin: String?,
            callback: android.webkit.GeolocationPermissions.Callback?,
        ) {
            val callback = callback ?: return
            val requestedOrigin = origin.orEmpty()
            if (!WebPermissionPolicy.matchesCurrentOrigin(requestedOrigin, view.url)) {
                callback.invoke(requestedOrigin, false, false)
                return
            }
            cb.onGeolocationPermissionsRequest(view, requestedOrigin, callback)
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
 *
 * 0.3.22：只认最新 id 在快页上是竞态——onPageStarted 申请 id N，onPageFinished 补申请
 * id N+1，N 的回调晚到直接丢弃；页面在 onPageFinished 之前就已画好时，N+1 申请时已无
 * 新的视觉变化可触发回调，visualReady 永远等不到。改成：一次导航内所有未过期的 id 都有效，
 * 任一到达即就绪（就绪后清掉集合，避免重复触发）；[beginNavigation] 在新导航开始时清掉
 * 上一导航的 id，旧导航的回调晚到仍丢弃。onPageFinished 的补申请也因此不再作废
 * onPageStarted 的申请（见 createBrowserWebView：只在尚未就绪时才补申请）。
 */
internal class VisualStateRequests(
    private val post: (WebView, Long, WebView.VisualStateCallback) -> Unit =
        { view, id, cb -> view.postVisualStateCallback(id, cb) },
) {
    private var currentId = 0L
    private val pendingIds = mutableSetOf<Long>()

    /** 新导航开始：上一导航未完成的申请全部作废，其回调晚到直接丢弃。 */
    fun beginNavigation() {
        pendingIds.clear()
    }

    fun request(view: WebView, onReady: () -> Unit) {
        val id = ++currentId
        pendingIds += id
        post(view, id, object : WebView.VisualStateCallback() {
            override fun onComplete(requestId: Long) {
                // 本次导航内任一未过期 id 到达即就绪；就绪后清掉集合，迟到的重复回调不再触发。
                if (pendingIds.remove(requestId)) {
                    pendingIds.clear()
                    onReady()
                }
            }
        })
    }
}

internal fun parseCssColor(raw: String?): Color? = CssColors.parse(raw)

/**
 * 0.3.22：这次 doUpdateVisitedHistory 是不是 SPA 内跳（history.pushState 改了路径）？
 * 纯函数，可单测。刷新不算（会走 onPageStarted）；只改 #fragment 不算（页面没换）；
 * 上次地址未知时保守地不算——旧页 pushState 不得误触发。
 */
internal fun isSpaNavigation(lastUrl: String?, newUrl: String?, isReload: Boolean): Boolean {
    if (isReload || newUrl == null || lastUrl == null) return false
    fun base(s: String) = s.substringBefore('#').trimEnd('/')
    return base(lastUrl) != base(newUrl)
}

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
