package com.seleneling.browser

import android.net.Uri
import android.os.Message
import android.view.MotionEvent
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.widget.FrameLayout
import com.seleneling.browser.contextmenu.HitBridge
import com.seleneling.browser.incognito.IncognitoSession
import com.seleneling.browser.nav.ExternalAppLinks
import com.seleneling.browser.privacy.HostBlocker
import com.seleneling.browser.ui.VisualStateRequests
import com.seleneling.browser.ui.isSpaNavigation
import com.seleneling.browser.ui.WebCallbacks
import com.seleneling.browser.ui.chrome.HandleZoneFrame
import com.seleneling.browser.ui.chrome.IslandRect
import com.seleneling.browser.ui.createBrowserWebView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 0.3.21：新窗口跳转、子框架支付 scheme、visual-state 回调、把手区快速上滑。
 * Robolectric 下 WebView 不会真触发 postVisualStateCallback / 加载网页，
 * 这里只测接线（回调是否注册、transport 交接、路由判定），真机行为由 API 保证。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Release0321Test {

    // —— 支付 scheme（ExternalAppLinks.decide） ——

    @Test fun paymentSchemesRouteToConfirmLaunch() {
        val resolver = ExternalAppLinks.AppResolver { null }
        val ali = ExternalAppLinks.decide("alipays://platformapi/startapp?appId=20000067", resolver)
        assertTrue(ali is ExternalAppLinks.Decision.ConfirmLaunch)
        ali as ExternalAppLinks.Decision.ConfirmLaunch
        assertEquals("alipays", ali.scheme)
        // 0.3.21：暂无通用 H5 回退——订单参数无法从 scheme 泛化成收银台地址，
        // 静态地址只会落到支付首页、完不成支付；未安装时仍走原 toast。
        assertNull(ali.fallbackUrl)

        val wx = ExternalAppLinks.decide("weixin://wap/pay?appid=wx123&noncestr=x", resolver)
        assertTrue(wx is ExternalAppLinks.Decision.ConfirmLaunch)
        assertEquals("weixin", (wx as ExternalAppLinks.Decision.ConfirmLaunch).scheme)
    }

    @Test fun intentWithBrowserFallbackKeepsFallback() {
        val resolver = ExternalAppLinks.AppResolver { null }
        val url = "intent://pay/#Intent;scheme=alipays;S.browser_fallback_url=https%3A%2F%2Fh5.alipay.example%2Fpay;end"
        val d = ExternalAppLinks.decide(url, resolver)
        assertTrue(d is ExternalAppLinks.Decision.ConfirmLaunch)
        assertEquals("https://h5.alipay.example/pay", (d as ExternalAppLinks.Decision.ConfirmLaunch).fallbackUrl)
    }

    @Test fun paymentSchemesAreExternalRegardlessOfFrame() {
        assertTrue(ExternalAppLinks.isExternal("alipays://platformapi/startapp?appId=1"))
        assertTrue(ExternalAppLinks.isExternal("weixin://wap/pay?appid=x"))
        assertTrue(ExternalAppLinks.isExternal("intent://x/#Intent;scheme=alipays;end"))
        assertFalse(ExternalAppLinks.isExternal("https://pay.example.com/"))
    }

    // —— BrowserWebView 接线：子框架外部 scheme 与新窗口 ——

    private class FakeRequest(val urlString: String, val mainFrame: Boolean) : WebResourceRequest {
        override fun getUrl(): Uri = Uri.parse(urlString)
        override fun isForMainFrame(): Boolean = mainFrame
        override fun isRedirect(): Boolean = false
        override fun hasGesture(): Boolean = false
        override fun getMethod(): String = "GET"
        override fun getRequestHeaders(): Map<String, String> = emptyMap()
    }

    private fun callbacks(
        onExternal: (String) -> Unit = {},
        onCreateWindow: (WebView, Boolean, Message) -> Boolean = { _, _, _ -> false },
        onCloseWindow: (WebView) -> Unit = {},
    ) = WebCallbacks(
        onBlocked = {},
        onProgress = {},
        onTitle = {},
        onThemeColor = {},
        onNavigation = {},
        onPageStart = {},
        onPageFinished = { _, _ -> },
        onDownload = {},
        onScrollSettled = {},
        onExternalUrl = { _, url -> onExternal(url); true },
        onCreateWindow = onCreateWindow,
        onCloseWindow = onCloseWindow,
    )

    private fun browserView(cb: WebCallbacks): WebView {
        val ctx = RuntimeEnvironment.getApplication()
        return createBrowserWebView(
            context = ctx,
            isIncognito = false,
            session = IncognitoSession(),
            blocker = HostBlocker(emptySet()),
            protectionActive = { false },
            blockThirdPartyCookiesInIncognito = false,
            blockWebRtc = { false },
            cb = cb,
        )
    }

    @Test fun subFramePaymentSchemeRoutesToExternalUrl() {
        val routed = mutableListOf<String>()
        val view = browserView(callbacks(onExternal = { routed += it }))
        val client = view.webViewClient ?: error("createBrowserWebView must set a WebViewClient")
        // 子框架里的支付 scheme：此前直接 return false，在子框架里报 ERR_UNKNOWN_URL_SCHEME
        assertTrue(client.shouldOverrideUrlLoading(view, FakeRequest("alipays://platformapi/startapp?appId=1", false)))
        assertEquals(listOf("alipays://platformapi/startapp?appId=1"), routed)
        assertTrue(client.shouldOverrideUrlLoading(view, FakeRequest("weixin://wap/pay?appid=x", false)))
        assertEquals(2, routed.size)
        // 子框架的普通网页地址：照常放行，不拦截
        assertFalse(client.shouldOverrideUrlLoading(view, FakeRequest("https://pay.example.com/iframe", false)))
        assertEquals(2, routed.size)
        // 主框架外部 scheme：仍走同一条路
        assertTrue(client.shouldOverrideUrlLoading(view, FakeRequest("mailto:a@b.c", true)))
        assertEquals(3, routed.size)
        // 主框架普通网页：放行
        assertFalse(client.shouldOverrideUrlLoading(view, FakeRequest("https://example.com/", true)))
    }

    @Test fun createWindowHandsTransportToNewWebView() {
        var handed: WebView? = null
        val view = browserView(callbacks(onCreateWindow = { _, _, msg ->
            val transport = msg.obj as WebView.WebViewTransport
            // 模拟 BrowserScreen 接线：建一个新 WebView 交给 transport
            val popup = browserView(callbacks())
            transport.setWebView(popup)
            handed = popup
            true
        }))
        val chrome = view.webChromeClient ?: error("createBrowserWebView must set a WebChromeClient")
        val msg = Message.obtain()
        val transport = view.WebViewTransport()
        msg.obj = transport
        assertTrue("target=_blank / window.open() 必须被接管", chrome.onCreateWindow(view, false, true, msg))
        assertNotNull(handed)
        assertNotSame("新窗口是独立的 WebView，原标签不动", view, handed)
        assertEquals(handed, transport.getWebView())
    }

    @Test fun createWindowRejectsWithoutUserGesture() {
        var callbackCount = 0
        val view = browserView(callbacks(onCreateWindow = { _, _, _ ->
            callbackCount++
            true
        }))
        val chrome = view.webChromeClient ?: error("createBrowserWebView must set a WebChromeClient")
        val msg = Message.obtain()
        msg.obj = view.WebViewTransport()
        assertFalse("script-created popups must not allocate tabs", chrome.onCreateWindow(view, false, false, msg))
        assertEquals(0, callbackCount)
    }

    @Test fun closeWindowIsReported() {
        val closed = mutableListOf<WebView>()
        val view = browserView(callbacks(onCloseWindow = { closed += it }))
        val chrome = view.webChromeClient ?: error("createBrowserWebView must set a WebChromeClient")
        chrome.onCloseWindow(view)
        assertEquals(listOf(view), closed)
    }

    // —— VisualStateRequests：过期回调按 requestId 丢弃 ——
    // 0.3.22：同一次导航内的多次申请都有效——onPageStarted 申请 id N，onPageFinished
    // 补申请 id N+1，任一到达即就绪（0.3.21 只认最新 id，快页在 onPageFinished 之前就已
    // 画好时补申请再无新的视觉变化可触发，visualReady 永远等不到）；就绪后迟到的重复
    // 回调不再触发；新导航开始（beginNavigation）后旧 id 的回调到达仍丢弃。
    @Test fun visualStateRequestsDropStaleCallbacks() {
        val posted = mutableListOf<Pair<Long, WebView.VisualStateCallback>>()
        val tracker = VisualStateRequests(post = { _, id, cb -> posted += id to cb })
        val ctx = RuntimeEnvironment.getApplication()
        val view = WebView(ctx)
        var ready = 0
        tracker.request(view) { ready++ }
        tracker.request(view) { ready++ }
        assertEquals(2, posted.size)
        // 同导航的旧 id 到达 → 照样触发（不再是「只认最新 id」）
        posted[0].second.onComplete(posted[0].first)
        assertEquals(1, ready)
        // 就绪后迟到的重复回调 → 不再触发
        posted[1].second.onComplete(posted[1].first)
        assertEquals(1, ready)
        // 错 id → 丢弃
        posted[1].second.onComplete(999L)
        assertEquals(1, ready)
        // 新导航：beginNavigation 后旧 id 的回调到达 → 丢弃
        tracker.beginNavigation()
        tracker.request(view) { ready++ }
        assertEquals(3, posted.size)
        posted[0].second.onComplete(posted[0].first)
        assertEquals(1, ready)
        // 新 id 的回调到达 → 触发
        posted[2].second.onComplete(posted[2].first)
        assertEquals(2, ready)
    }

    // —— SPA 内跳判定（isSpaNavigation） ——

    @Test fun spaNavigationDetectedOnlyOnPathChange() {
        assertTrue(isSpaNavigation("https://example.com/a", "https://example.com/b", false))
        assertFalse("只改 #fragment 不是内跳", isSpaNavigation("https://example.com/a", "https://example.com/a#sec", false))
        assertFalse("刷新会走 onPageStarted，不算内跳", isSpaNavigation("https://example.com/a", "https://example.com/b", true))
        assertFalse("上次地址未知时保守地不算", isSpaNavigation(null, "https://example.com/b", false))
        assertFalse(isSpaNavigation("https://example.com/a", null, false))
        assertFalse("同一地址不是内跳", isSpaNavigation("https://example.com/a", "https://example.com/a", false))
    }

    // —— 把手区快速上滑绝不刷新 ——

    private class UpRig(ctx: android.content.Context, val hb: HitBridge) {
        val d = ctx.resources.displayMetrics.density
        val frame = HandleZoneFrame(ctx)
        var pulls = 0

        init {
            val child = View(ctx)
            child.setOnTouchListener { _, ev ->
                if (ev.actionMasked == MotionEvent.ACTION_DOWN) hb.onTouchDown(ev.x, ev.y)
                false
            }
            frame.addView(child, FrameLayout.LayoutParams(400, 800))
            frame.measure(
                View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
            )
            frame.layout(0, 0, 400, 800)
            frame.zone = IslandRect(0f, 0f, 400f, 44f * d)
            frame.canPullOnDown = { true }
            frame.canPull = { hb.atTopForPull() }
            frame.pullReady = { hb.pullVerdictReady() }
            frame.onPull = { pulls++ }
        }

        fun send(action: Int, xDp: Float, yDp: Float) {
            val ev = MotionEvent.obtain(0L, 0L, action, xDp * d, yDp * d, 0)
            frame.dispatchTouchEvent(ev)
            ev.recycle()
        }
    }

    @Test fun handleZoneFastSwipeUpNeverPulls() {
        val ctx = RuntimeEnvironment.getApplication()
        val r = UpRig(ctx, HitBridge())
        // 快速上滑：DOWN → 多 MOVE 向上（含 pullReady 先 false 后 true 的窗口）→ UP
        r.send(MotionEvent.ACTION_DOWN, 100f, 30f)
        r.send(MotionEvent.ACTION_MOVE, 100f, 10f)
        r.send(MotionEvent.ACTION_MOVE, 100f, 2f)
        r.hb.reportTouchAtTop(true)
        r.send(MotionEvent.ACTION_MOVE, 100f, 1f)
        r.send(MotionEvent.ACTION_UP, 100f, 1f)
        assertEquals("把手区快速上滑绝不刷新", 0, r.pulls)
    }

    @Test fun handleZoneDownThenFlingBackAboveStartDoesNotPull() {
        val ctx = RuntimeEnvironment.getApplication()
        val r = UpRig(ctx, HitBridge())
        r.send(MotionEvent.ACTION_DOWN, 100f, 10f)
        r.hb.reportTouchAtTop(true)
        r.send(MotionEvent.ACTION_MOVE, 100f, 90f) // 下拉 80dp：锁定并 armed
        // 松手时手指已甩回起手点上方（中间 MOVE 被合并、无回程事件）：ACTION_UP 净 dy 为负
        r.send(MotionEvent.ACTION_UP, 100f, 5f)
        assertEquals("松手时净位移向上不触发刷新", 0, r.pulls)
    }

    @Test fun handleZoneNormalPullStillFires() {
        val ctx = RuntimeEnvironment.getApplication()
        val r = UpRig(ctx, HitBridge())
        r.send(MotionEvent.ACTION_DOWN, 100f, 10f)
        r.hb.reportTouchAtTop(true)
        r.send(MotionEvent.ACTION_MOVE, 100f, 90f)
        r.send(MotionEvent.ACTION_UP, 100f, 90f)
        assertEquals("正常下拉松手仍刷新", 1, r.pulls)
    }
}
