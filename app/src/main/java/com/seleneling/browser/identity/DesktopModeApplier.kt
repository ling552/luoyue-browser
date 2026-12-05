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
        settings.userAgentString = identity.userAgent ?: defaultUserAgent
        applyUserAgentMetadata(view, identity, defaultUserAgent, metadataHost)
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = identity.useDesktopViewport
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.setSupportZoom(true)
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
     * 桌面视口改写脚本。幂等，可反复注入:
     * - 把已有的 viewport meta 改写为宽视口；页面本来没有时在 head 里补一个；
     * - head 还没解析出来时轮询等 head（document-start 时机可能早于 head）；
     * - MutationObserver 只监听 head（viewport meta 只在 head 里），兜住解析后期 /
     *   SPA 里后加或被页面脚本改回去的 meta，只在 content 与目标不一致时才写，
     *   避免观察回调自循环；0.3.23：观察 head 用 childList + subtree + content
     *   属性过滤，不再整文档 subtree 监听；meta 节点引用缓存起来（isConnected
     *   失效时才重新查），不再每次全文档 querySelectorAll；
     * - 只在主框架跑，iframe 的 viewport meta 不影响布局。
     * 注意：不要在这里写块注释，JS 字符串里的斜杠星号会与 Kotlin 注释冲突，
     * 也不要加 window.__lyDesktopViewport 这类一次性守卫——evaluateJavascript
     * 补注入需要能重复跑同一份脚本。
     */
    fun desktopViewportScript(width: Int = UserAgentPresets.DESKTOP_VIEWPORT_WIDTH): String {
        val w = width.coerceIn(320, 4096)
        return """
            (function(){
              if (window.top !== window) return;
              var TARGET = 'width=$w';
              var cachedMeta = null;
              function findMeta(){
                if (cachedMeta && cachedMeta.isConnected) return cachedMeta;
                var head = document.head;
                var m = head ? head.querySelector('meta[name="viewport"]') : null;
                if (!m) m = document.querySelector('meta[name="viewport"]');
                cachedMeta = m;
                return m;
              }
              function apply(){
                try {
                  var doc = document;
                  if (!doc || !doc.documentElement) return false;
                  var meta = findMeta();
                  if (meta) {
                    if (meta.getAttribute('content') !== TARGET) meta.setAttribute('content', TARGET);
                    return true;
                  }
                  var head = doc.head || doc.getElementsByTagName('head')[0];
                  if (!head) return false;
                  var m = doc.createElement('meta');
                  m.setAttribute('name', 'viewport');
                  m.setAttribute('content', TARGET);
                  head.appendChild(m);
                  cachedMeta = m;
                  return true;
                } catch (e) { return false; }
              }
              function ensure(){
                if (apply()) return;
                setTimeout(ensure, 20);
              }
              ensure();
              function watch(){
                try {
                  if (!document.documentElement) { setTimeout(watch, 20); return; }
                  if (window.__lyDesktopViewportObs) return;
                  var head = document.head;
                  var obs = new MutationObserver(function(){
                    if (!head) {
                      var h = document.head;
                      if (h) { head = h; obs.disconnect(); obs.observe(head, {childList: true, subtree: true, attributes: true, attributeFilter: ['content']}); }
                    }
                    apply();
                  });
                  if (head) obs.observe(head, {childList: true, subtree: true, attributes: true, attributeFilter: ['content']});
                  else obs.observe(document.documentElement, {childList: true});
                  window.__lyDesktopViewportObs = obs;
                } catch (e) {}
              }
              watch();
              document.addEventListener('DOMContentLoaded', apply);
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
