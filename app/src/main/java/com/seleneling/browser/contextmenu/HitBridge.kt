package com.seleneling.browser.contextmenu

import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * JS clientX/clientY（CSS px，相对布局视口）换算成与 MotionEvent.getX/getY 相同的 View 物理像素：
 * viewPx = (client - visualViewport.offset) * visualViewport.scale * devicePixelRatio。
 * visualViewport 缺失时 scale=1、offset=0。
 */
object HitCoords {
    const val MAX_DISTANCE_DP = 48f

    fun maxDistancePx(density: Float): Float = MAX_DISTANCE_DP * density.coerceAtLeast(0.5f)

    fun toViewPx(css: Float, offset: Float = 0f, scale: Float = 1f, dpr: Float): Float =
        (css - offset) * scale * dpr

    fun fromCss(
        cssX: Float,
        cssY: Float,
        dpr: Float,
        scale: Float = 1f,
        offsetX: Float = 0f,
        offsetY: Float = 0f,
    ) = HitCoord(
        viewX = toViewPx(cssX, offsetX, scale, dpr),
        viewY = toViewPx(cssY, offsetY, scale, dpr),
        cssX = cssX,
        cssY = cssY,
        dpr = dpr,
        scale = scale,
        offsetX = offsetX,
        offsetY = offsetY,
    )

    fun isNear(viewX: Float, viewY: Float, touchX: Float, touchY: Float, density: Float): Boolean {
        val max = maxDistancePx(density)
        val dx = viewX - touchX
        val dy = viewY - touchY
        return dx * dx + dy * dy <= max * max
    }
}

data class HitCoord(
    val viewX: Float,
    val viewY: Float,
    val cssX: Float? = null,
    val cssY: Float? = null,
    val dpr: Float? = null,
    val scale: Float? = null,
    val offsetX: Float? = null,
    val offsetY: Float? = null,
) {
    /** 有视图像素且带 dpr（换算数据）时，才用距离过滤。 */
    val hasConversion: Boolean get() = dpr != null && dpr > 0f
}

/**
 * 触点命中：页面 touchstart 时就把 elementFromPoint 的结果写进来，
 * 长按回调里可以同步读到（evaluateJavascript 是异步的，等它就会错过「要不要拦截系统菜单」的时机）。
 *
 * 只接受「当前这一次按下」的报告：ACTION_DOWN / 导航会清掉上次的 JSON 并换代；
 * consume() 读完即清；超时（约 700ms）丢弃。距离过滤只用已经换算成 View 物理像素的坐标，
 * 阈值 48dp（按屏幕密度转 px）；缺少坐标或换算数据时不因距离丢弃。
 */
class HitBridge {
    @Volatile var density: Float = 1f
    @Volatile private var lastJson: String? = null
    @Volatile private var lastAt: Long = 0L
    @Volatile private var lastCoord: HitCoord? = null
    @Volatile private var lastReportTouchId: Long = 0L
    /** 0.3.13：最近一次 touchstart 命中元素及其可滚动祖先是否均在顶部（scrollTop <= 0）。 */
    @Volatile var touchScrollAtTop: Boolean = true
    /**
     * 0.3.15：[touchScrollAtTop] 是否已收到本次触点的 JS 报告。
     * [clearReport]（每次按下 / 导航时）把它复位为 false；[reportTouchAtTop] 收到报告后置 true。
     * 下拉刷新只能用「本次触点已报告且为顶部」的结论（见 [atTopForPull]），不能用复位后的默认值 true，
     * 否则内嵌滚动容器里的滑动、iframe 里的触摸会在 JS 报告到达前就把刷新锁死（0.3.13 只修了门槛，没修这个竞态）。
     */
    @Volatile var touchScrollAtTopFresh: Boolean = false

    /** 下拉刷新用的「顶部」判定：只有本次触点已收到 JS 报告且报告为顶部时才为真；未收到报告时一律为假。 */
    fun atTopForPull(): Boolean = touchScrollAtTopFresh && touchScrollAtTop

    /** 本次触点的 JS 滚动位置报告是否已到达（下拉刷新在报告到达前不做判断、不取消）。 */
    fun pullVerdictReady(): Boolean = touchScrollAtTopFresh
    @Volatile private var touchId: Long = 0L
    @Volatile private var downAt: Long = 0L
    @Volatile private var downX: Float = 0f
    @Volatile private var downY: Float = 0f

    @JavascriptInterface
    fun dump(json: String?) = accept(json, now(), null)

    @JavascriptInterface
    fun reportTouchAtTop(atTop: Boolean) {
        touchScrollAtTop = atTop
        touchScrollAtTopFresh = true
    }

    /** JS 传入已换算的 view 像素，以及原始 CSS、dpr、scale、visualViewport offset。 */
    @JavascriptInterface
    fun dumpHit(
        json: String?,
        viewX: Double,
        viewY: Double,
        cssX: Double,
        cssY: Double,
        dpr: Double,
        scale: Double,
        offX: Double,
        offY: Double,
    ) = accept(
        json,
        now(),
        HitCoord(
            viewX = viewX.toFloat(),
            viewY = viewY.toFloat(),
            cssX = cssX.toFloat(),
            cssY = cssY.toFloat(),
            dpr = dpr.toFloat(),
            scale = scale.toFloat(),
            offsetX = offX.toFloat(),
            offsetY = offY.toFloat(),
        ),
    )

    /** 测试或注入用：带时间戳写入一次 JS 报告。 */
    fun accept(json: String?, at: Long, coord: HitCoord? = null) {
        lastJson = json
        lastAt = at
        lastCoord = coord
        lastReportTouchId = touchId
    }

    /** 每一次按下都换代并丢掉上一击的报告。[x]/[y] 为 View 物理像素（MotionEvent.getX/getY）。 */
    fun onTouchDown(x: Float, y: Float, at: Long = now()) {
        touchId += 1
        downAt = at
        downX = x
        downY = y
        clearReport()
    }

    /** 页面开始加载 / 导航时丢掉上一页残留。 */
    fun onNavigation() {
        touchId += 1
        downAt = 0L
        clearReport()
    }

    fun consume(now: Long = now(), touchX: Float? = null, touchY: Float? = null, density: Float = this.density): JsHit? {
        val raw = lastJson
        val at = lastAt
        val id = lastReportTouchId
        val coord = lastCoord
        clearReport()
        if (raw.isNullOrBlank()) return null
        if (downAt == 0L || id != touchId || at < downAt) return null
        if (now - at > MAX_AGE_MS) return null
        if (coord != null && coord.hasConversion) {
            val cx = touchX ?: downX
            val cy = touchY ?: downY
            if (!HitCoords.isNear(coord.viewX, coord.viewY, cx, cy, density)) return null
        }
        return PageHits.parseJs(raw)
    }

    fun hasPendingReport(): Boolean = lastJson != null

    private fun clearReport() {
        lastJson = null
        lastAt = 0L
        lastCoord = null
        lastReportTouchId = 0L
        touchScrollAtTop = true
        touchScrollAtTopFresh = false
    }

    companion object {
        const val NAME = "LyHitBridge"
        const val MAX_AGE_MS = 700L

        private fun now(): Long = android.os.SystemClock.uptimeMillis()

        val INJECT = """
            (function(){
              if (window.__lyHitBound) return;
              window.__lyHitBound = true;
              function viewOf(clientX, clientY){
                var vv = window.visualViewport;
                var offX = 0, offY = 0, scale = 1;
                if (vv) {
                  if (vv.offsetLeft != null) offX = vv.offsetLeft;
                  if (vv.offsetTop != null) offY = vv.offsetTop;
                  if (vv.scale) scale = vv.scale;
                }
                var dpr = window.devicePixelRatio || 1;
                return {
                  vx: (clientX - offX) * scale * dpr,
                  vy: (clientY - offY) * scale * dpr,
                  cssX: clientX, cssY: clientY, dpr: dpr, scale: scale, offX: offX, offY: offY
                };
              }
              function sniff(x,y){
                try {
                  var r = ${HitSniffer.SOURCE}(x,y);
                  var p = viewOf(x,y);
                  if (window.$NAME && window.$NAME.dumpHit)
                    window.$NAME.dumpHit(r, p.vx, p.vy, p.cssX, p.cssY, p.dpr, p.scale, p.offX, p.offY);
                } catch(e){}
              }
              function isAtScrollTop(el){
                try {
                  var n = el;
                  while (n && n !== document && n !== window) {
                    if (n.scrollTop && n.scrollTop > 1) return false;
                    n = n.parentElement;
                  }
                  var se = document.scrollingElement || document.documentElement || document.body;
                  if (se && se.scrollTop && se.scrollTop > 1) return false;
                  if (window.scrollY && window.scrollY > 1) return false;
                } catch(e){}
                return true;
              }
              document.addEventListener('touchstart', function(e){
                var t=e.touches&&e.touches[0]; if(!t) return;
                try {
                  if (window.$NAME && window.$NAME.reportTouchAtTop)
                    window.$NAME.reportTouchAtTop(isAtScrollTop(e.target));
                } catch(err){}
                sniff(t.clientX,t.clientY);
              }, true);
              document.addEventListener('contextmenu', function(e){
                sniff(e.clientX,e.clientY);
              }, true);
            })();
        """.trimIndent()

        fun attach(view: WebView, bridge: HitBridge) {
            runCatching { view.removeJavascriptInterface(NAME) }
            view.addJavascriptInterface(bridge, NAME)
            bridge.density = view.resources.displayMetrics.density
            injectDocumentStart(view)
        }

        /** document-start 更早挂上嗅探，减少 onPageFinished 之前的长按没有 JS 报告。 */
        fun injectDocumentStart(view: WebView) {
            val ok = runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) }.getOrDefault(false)
            if (!ok) return
            runCatching { WebViewCompat.addDocumentStartJavaScript(view, INJECT, setOf("*")) }
        }

        fun inject(view: WebView) {
            view.evaluateJavascript(INJECT, null)
        }
    }
}
