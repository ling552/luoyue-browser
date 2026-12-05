package com.seleneling.browser.identity

import android.webkit.WebSettings
import android.webkit.WebView
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.util.Collections
import java.util.WeakHashMap

/**
 * 0.3.22：电脑模式只换 UA 不够——现代网站是响应式的，版式由布局视口宽度决定，
 * 而手机上布局视口只有约 360-412 CSS px：页面里的
 * `<meta name="viewport" content="width=device-width">` 会被 Android WebView 采纳
 * （桌面版 Chrome 会忽略 viewport meta，WebView 即使换了桌面 UA 也不会忽略），
 * loadWithOverviewMode 只在页面没有 viewport meta 时才起总览缩放作用。
 * 所以桌面模式还要把视口改写为宽视口（默认 1280，见 [UserAgentPresets.DESKTOP_VIEWPORT_WIDTH]），
 * 响应式网站才会按桌面宽度出布局。
 *
 * 桌面 UA 还须同步设置 WebView 的 UA Client Hints 元数据，否则站点仍可能从
 * Sec-CH-UA-Mobile / Sec-CH-UA-Platform 判断为 Android 手机并回送移动版页面。
 * 系统 WebView 不支持该扩展时安全退回常规 UA 与宽视口处理。
 */
interface DesktopUserAgentMetadataHost {
    fun isSupported(settings: WebSettings): Boolean
    fun supportsFormFactors(settings: WebSettings): Boolean
    fun read(settings: WebSettings): UserAgentMetadata?
    fun write(settings: WebSettings, metadata: UserAgentMetadata)
}

object AndroidDesktopUserAgentMetadataHost : DesktopUserAgentMetadataHost {
    override fun isSupported(settings: WebSettings): Boolean =
        runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA) }.getOrDefault(false)

    override fun supportsFormFactors(settings: WebSettings): Boolean =
        runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA_FORM_FACTORS) }.getOrDefault(false)

    override fun read(settings: WebSettings): UserAgentMetadata? =
        runCatching { WebSettingsCompat.getUserAgentMetadata(settings) }.getOrNull()

    override fun write(settings: WebSettings, metadata: UserAgentMetadata) {
        runCatching { WebSettingsCompat.setUserAgentMetadata(settings, metadata) }
    }
}

object DesktopModeApplier {
    private val defaultViewportBinder = DesktopViewportBinder(AndroidDesktopViewportHost)
    private val appliedDesktop = Collections.synchronizedMap(WeakHashMap<WebView, Boolean>())
    private val originalMetadata = Collections.synchronizedMap(WeakHashMap<WebView, UserAgentMetadata>())

    fun apply(
        view: WebView,
        identity: ResolvedIdentity,
        defaultUserAgent: String,
        viewportBinder: DesktopViewportBinder = defaultViewportBinder,
        metadataHost: DesktopUserAgentMetadataHost = AndroidDesktopUserAgentMetadataHost,
    ) {
        val settings = view.settings
        captureOriginalMetadata(view, metadataHost)
        val userAgent = identity.userAgent ?: defaultUserAgent
        if (settings.userAgentString != userAgent) settings.userAgentString = userAgent
        applyUserAgentMetadata(view, identity, defaultUserAgent, metadataHost)
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = identity.useDesktopViewport
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.setSupportZoom(true)
        // 只在模式切换时清除上一文档的初始缩放，日常导航/回调不能抹掉用户双指缩放。
        if (appliedDesktop.put(view, identity.useDesktopViewport) != identity.useDesktopViewport) {
            view.setInitialScale(0)
        }
        // 桌面开则在 document-start 登记视口改写脚本（每个新文档都跑），关则拆掉；
        // 登记失败（设备不支持）也不影响上面已生效的 UA 与缩放设置，页面开始 / 完成
        // 时还有 evaluateJavascript 补注入兜底。
        runCatching { viewportBinder.sync(view, identity.useDesktopViewport) }
    }

    private fun captureOriginalMetadata(view: WebView, host: DesktopUserAgentMetadataHost) {
        runCatching {
            val settings = view.settings
            if (!host.isSupported(settings)) return@runCatching
            synchronized(originalMetadata) {
                if (view !in originalMetadata) host.read(settings)?.let { originalMetadata[view] = it }
            }
        }
    }

    private fun applyUserAgentMetadata(
        view: WebView,
        identity: ResolvedIdentity,
        defaultUserAgent: String,
        host: DesktopUserAgentMetadataHost,
    ) {
        runCatching {
            val settings = view.settings
            if (!host.isSupported(settings)) return@runCatching
            val original = synchronized(originalMetadata) { originalMetadata[view] } ?: return@runCatching
            val defaultIsMobile = Regex("\\bMobile\\b", RegexOption.IGNORE_CASE).containsMatchIn(defaultUserAgent)
            val ua = identity.userAgent.orEmpty()
            val platformAndVersion = when {
                identity.useDesktopViewport && (ua.contains("Macintosh", ignoreCase = true) || ua.contains("Mac OS X", ignoreCase = true)) -> "macOS" to "14.0.0"
                identity.useDesktopViewport && ua.contains("Windows NT", ignoreCase = true) -> "Windows" to "10.0.0"
                identity.useDesktopViewport && ua.contains("Linux", ignoreCase = true) && !ua.contains("Android", ignoreCase = true) -> "Linux" to ""
                else -> null
            }
            if (platformAndVersion == null && !defaultIsMobile) {
                host.write(settings, original)
                return@runCatching
            }
            val builder = UserAgentMetadata.Builder(original)
            if (platformAndVersion != null) {
                builder.setMobile(false)
                    .setPlatform(platformAndVersion.first)
                    .setPlatformVersion(platformAndVersion.second)
                if (host.supportsFormFactors(settings)) {
                    builder.setFormFactors(listOf(UserAgentMetadata.FORM_FACTOR_DESKTOP))
                }
            } else {
                builder.setMobile(true)
                    .setPlatform(original.platform ?: "Android")
                    .setPlatformVersion(original.platformVersion)
                if (host.supportsFormFactors(settings)) {
                    builder.setFormFactors(listOf(UserAgentMetadata.FORM_FACTOR_MOBILE))
                }
            }
            host.write(settings, builder.build())
        }
    }

    /**
     * 宽视口 + 屏宽适配初始比例；明确允许双指缩放。修正所有 viewport meta（含大写名称和
     * 重复声明），防止后面的移动端/禁缩放声明覆盖前面的桌面声明。头节点替换时重新绑定；
     * 每文档只有一套观察器，DOM 突变合并处理，等待 head 有上限，不在缩放/滚动时重设比例。
     */
    fun desktopViewportScript(width: Int = UserAgentPresets.DESKTOP_VIEWPORT_WIDTH): String {
        val w = width.coerceIn(320, 4096)
        return """
            (function(){
              if (window.top !== window) return;
              var WIDTH = $w;
              var key = '__lyDesktopViewportState';
              if (window[key]) { window[key].apply(); return; }
              var scheduled = false;
              var head = null;
              var cachedMetas = null;
              var attempts = 0;
              function target(){
                var screenWidth = Number(window.screen && window.screen.width);
                if (!isFinite(screenWidth) || screenWidth <= 0) screenWidth = 360;
                var scale = Math.min(1, screenWidth / WIDTH);
                return 'width=$w, initial-scale=' + scale.toFixed(6) +
                  ', minimum-scale=0.1, maximum-scale=5, user-scalable=yes';
              }
              function viewportNodes(){
                if (cachedMetas) return cachedMetas;
                var nodes = document.head ? document.head.querySelectorAll('meta') : [];
                var result = [];
                for (var i = 0; i < nodes.length; i++) {
                  if ((nodes[i].getAttribute('name') || '').toLowerCase() === 'viewport') result.push(nodes[i]);
                }
                cachedMetas = result;
                return result;
              }
              function apply(){
                scheduled = false;
                try {
                  var nextHead = document.head;
                  if (!nextHead) return false;
                  if (head !== nextHead) {
                    head = nextHead;
                    cachedMetas = null;
                    headObserver.disconnect();
                    headObserver.observe(head, {childList:true, subtree:true, attributes:true, attributeFilter:['content','name']});
                  }
                  var metas = viewportNodes();
                  if (!metas.length) {
                    var meta = document.createElement('meta');
                    meta.setAttribute('name', 'viewport');
                    head.appendChild(meta);
                    metas.push(meta);
                  }
                  var TARGET = target();
                  for (var i = 0; i < metas.length; i++) {
                    var meta = metas[i];
                    if (meta.getAttribute('content') !== TARGET) meta.setAttribute('content', TARGET);
                  }
                  return true;
                } catch (e) { return false; }
              }
              function schedule(records){
                if (!records || !records.length) cachedMetas = null;
                else for (var i = 0; i < records.length; i++) {
                  if (records[i].type === 'childList' || records[i].attributeName === 'name') cachedMetas = null;
                }
                if (scheduled) return;
                scheduled = true;
                Promise.resolve().then(apply);
              }
              var headObserver = new MutationObserver(schedule);
              var rootObserver = new MutationObserver(schedule);
              function ensure(){
                if (document.documentElement) {
                  rootObserver.observe(document.documentElement, {childList:true});
                }
                if (!apply() && ++attempts < 200) setTimeout(ensure, 20);
              }
              window[key] = {apply:apply};
              ensure();
              document.addEventListener('DOMContentLoaded', apply);
              window.addEventListener('orientationchange', schedule);
            })()
        """.trimIndent()
    }
}

/** document-start 脚本的登记口子（可注入假实现单测，模式同 LoginCaptureHost）。 */
interface DesktopViewportHost {
    fun isDocumentStartScriptSupported(): Boolean
    fun addDocumentStartJavaScript(view: Any, script: String, allowedOriginRules: Set<String>): Any?
    fun removeDocumentStartJavaScript(handle: Any)
}

object AndroidDesktopViewportHost : DesktopViewportHost {
    override fun isDocumentStartScriptSupported(): Boolean =
        runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) }.getOrDefault(false)

    override fun addDocumentStartJavaScript(view: Any, script: String, allowedOriginRules: Set<String>): Any? =
        runCatching { WebViewCompat.addDocumentStartJavaScript(view as WebView, script, allowedOriginRules) }.getOrNull()

    override fun removeDocumentStartJavaScript(handle: Any) {
        runCatching { (handle as ScriptHandler).remove() }
    }
}

/** 每个 WebView 一份视口脚本登记：重复绑定同一宽度不再登记，关电脑模式时拆掉。 */
class DesktopViewportBinder(private val host: DesktopViewportHost) {
    private data class Bound(val handle: Any, val width: Int)

    private val bound = Collections.synchronizedMap(WeakHashMap<Any, Bound>())

    fun isBound(view: Any): Boolean = bound[view] != null

    fun boundWidth(view: Any): Int? = bound[view]?.width

    /** @return true = document-start 脚本已生效（含此前已绑过）；false = 设备不支持或登记失败。 */
    fun bind(view: Any, width: Int = UserAgentPresets.DESKTOP_VIEWPORT_WIDTH): Boolean {
        if (!host.isDocumentStartScriptSupported()) return false
        val cur = bound[view]
        if (cur != null && cur.width == width) return true
        if (cur != null) unbind(view)
        val handle = host.addDocumentStartJavaScript(
            view, DesktopModeApplier.desktopViewportScript(width), setOf("*"),
        ) ?: return false
        bound[view] = Bound(handle, width)
        return true
    }

    fun unbind(view: Any): Boolean {
        val cur = bound.remove(view) ?: return false
        runCatching { host.removeDocumentStartJavaScript(cur.handle) }
        return true
    }

    /** 桌面开则绑、关则拆；返回 document-start 脚本当前是否生效。 */
    fun sync(view: Any, desktop: Boolean, width: Int = UserAgentPresets.DESKTOP_VIEWPORT_WIDTH): Boolean {
        if (!desktop) {
            unbind(view)
            return false
        }
        return bind(view, width)
    }
}
