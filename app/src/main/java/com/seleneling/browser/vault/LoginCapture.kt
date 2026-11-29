package com.seleneling.browser.vault

import android.net.Uri
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject

/** 一次登录提交里抓到的账号密码（只在内存里，最多 [LoginCaptureCoordinator.WINDOW_MS]）。 */
class CapturedLogin(
    val tabId: String,
    val origin: String,
    val pageUrl: String,
    val username: String,
    val password: String,
    val at: Long,
) {
    val host: String get() = VaultOrigins.hostOf(origin)
    override fun toString(): String = "CapturedLogin(tab=$tabId, origin=$origin)"
}

/**
 * 登录捕获的纯逻辑（可单测）：
 * 1. 网页提交登录表单 → [onCaptured]：只收 https、主框架、账号和密码都非空；存为该标签的待定项。
 * 2. 之后该标签发生导航（新文档提交或 history 更新）→ [onNavigated] 返回待定项，由界面决定是否弹保存卡片。
 *    同一网址（忽略 #）的导航不算「登录成功跳转」（多半是登录失败重载）。超过 [WINDOW_MS] 作废。
 * 不在隐身里创建本类（隐身永不保存）。
 */
class LoginCaptureCoordinator(private val clock: () -> Long = System::currentTimeMillis) {
    private val pending = HashMap<String, CapturedLogin>()
    private val nav = HashMap<String, TabNav>()

    private class TabNav {
        var generation: Long = 0L
        var startedAt: Long = 0L
        var url: String? = null
        var awaitingStart: Boolean = false
        val recentAt = ArrayDeque<Long>()
    }

    /** loadUrl 当下调用：之后到来的旧页 finished / commit 不得改当前主框架地址。 */
    fun onLoadInitiated(tabId: String) {
        nav.getOrPut(tabId) { TabNav() }.awaitingStart = true
    }

    fun onPageStarted(tabId: String, url: String?, now: Long = clock()) {
        val n = nav.getOrPut(tabId) { TabNav() }
        n.generation++
        n.startedAt = now
        n.url = url
        n.awaitingStart = false
    }

    fun onPageCommitVisible(tabId: String, url: String?) = updateCurrentUrl(tabId, url)
    fun onPageFinished(tabId: String, url: String?) = updateCurrentUrl(tabId, url)
    fun onVisitedHistory(tabId: String, url: String?) = updateCurrentUrl(tabId, url)

    private fun updateCurrentUrl(tabId: String, url: String?) {
        val n = nav[tabId] ?: return
        if (n.awaitingStart) return
        if (!url.isNullOrBlank()) n.url = url
    }

    fun currentUrl(tabId: String): String? = nav[tabId]?.url
    fun awaitingStart(tabId: String): Boolean = nav[tabId]?.awaitingStart == true
    fun generation(tabId: String): Long = nav[tabId]?.generation ?: 0L

    /**
     * WebMessageListener 回调入口。只信 [sourceOrigin]（内核给出），不采用消息体里的网址。
     * 须同时满足：主框架、https、sourceOrigin 等于本标签当前主框架 origin；并受 10 秒滑动窗条数上限约束。
     * now 早于本次导航 startedAt 的分支是给测试传入历史时间戳用的；正式路径里 now 取自当前时钟，该比较不会为真。
     * 生产环境丢掉旧页消息，靠的是 sourceOrigin 与当前主框架 origin 是否一致。
     */
    fun onMessage(tabId: String, sourceOrigin: String?, isMainFrame: Boolean, data: String?, now: Long = clock()): Boolean {
        val n = nav[tabId] ?: return false
        if (n.generation == 0L) return false
        while (n.recentAt.isNotEmpty() && now - n.recentAt.first() > MESSAGE_WINDOW_MS) n.recentAt.removeFirst()
        n.recentAt.addLast(now)
        if (n.recentAt.size > MAX_MESSAGES_WINDOW) return false
        if (!isMainFrame) return false
        // 测试可传入早于 startedAt 的 now。生产里 now 是当前时钟，此比较不会为真；真正过滤旧页的是下面的 origin 比对。
        if (now < n.startedAt) return false
        val origin = VaultOrigins.of(sourceOrigin) ?: return false
        if (VaultOrigins.of(n.url) != origin) return false
        val parsed = LoginCaptureBridge.parse(data) ?: return false
        val u = parsed.first.trim()
        val p = parsed.second
        if (u.isEmpty() || p.isEmpty() || u.length > MAX_USERNAME || p.length > MAX_PASSWORD) return false
        // 记录只用 sourceOrigin；pageUrl 取浏览器跟踪的当前主框架地址（同源时），不信页面自报
        val pageUrl = n.url?.takeIf { VaultOrigins.of(it) == origin } ?: origin
        pending[tabId] = CapturedLogin(tabId, origin, pageUrl, u, p, now)
        return true
    }

    fun onCaptured(tabId: String, sourceOrigin: String?, isMainFrame: Boolean, pageUrl: String?, username: String?, password: String?): Boolean {
        if (!isMainFrame) return false
        val origin = VaultOrigins.of(sourceOrigin) ?: return false
        // 若传入的是浏览器跟踪的当前地址，必须与 sourceOrigin 同源
        if (pageUrl != null && VaultOrigins.of(pageUrl) != origin) return false
        val u = username?.trim().orEmpty()
        val p = password.orEmpty()
        if (u.isEmpty() || p.isEmpty() || u.length > MAX_USERNAME || p.length > MAX_PASSWORD) return false
        pending[tabId] = CapturedLogin(tabId, origin, pageUrl ?: origin, u, p, clock())
        return true
    }

    fun onNavigated(tabId: String, newUrl: String?): CapturedLogin? {
        val c = pending[tabId] ?: return null
        if (clock() - c.at > WINDOW_MS) { pending.remove(tabId); return null }
        if (newUrl.isNullOrBlank() || stripFragment(newUrl) == stripFragment(c.pageUrl)) return null
        pending.remove(tabId)
        return c
    }

    fun drop(tabId: String) { pending.remove(tabId); nav.remove(tabId) }
    /** 只清待定明文，保留各标签导航状态（离开浏览页时用，避免 generation 归零后无法再捕获）。 */
    fun clearPending() { pending.clear() }
    fun clear() { pending.clear(); nav.clear() }
    fun hasPending(tabId: String): Boolean = pending.containsKey(tabId)

    /** 超过 [WINDOW_MS] 的待定项立刻丢掉（定时器到点调用，避免明文一直停在内存里）。 */
    fun prune(): Int {
        val now = clock()
        val stale = pending.filter { now - it.value.at > WINDOW_MS }.keys
        stale.forEach { pending.remove(it) }
        return stale.size
    }

    /** 下一笔待定项还剩多少毫秒过期；没有则 null。 */
    fun nextExpiryIn(): Long? {
        val now = clock()
        val left = pending.values.minOfOrNull { WINDOW_MS - (now - it.at) } ?: return null
        return left.coerceAtLeast(0L)
    }

    private fun stripFragment(u: String) = u.substringBefore('#').trimEnd('/')

    companion object {
        const val WINDOW_MS = 60_000L
        const val MAX_USERNAME = 256
        const val MAX_PASSWORD = 512
        const val MAX_PAYLOAD = 4096
        /** 滑动时间窗内最多消息数（含被拒绝的），防止页面刷屏。不按导航清零，以免 SPA 上永久失效。 */
        const val MAX_MESSAGES_WINDOW = 20
        const val MESSAGE_WINDOW_MS = 10_000L
    }
}

/**
 * 网页 ↔ 浏览器的捕获通道。
 * - 每个标签在创建 WebView 时绑定一次 [addWebMessageListener]，allowedOriginRules 为 `"*"`
 *   （注入只作用于调用之后的导航，故必须在首个文档之前装好；隐身标签永不绑定）。
 * - 是否接受消息在回调里再过滤（主框架、https、sourceOrigin 等于当前主框架 origin、不早于本次导航），不信页面自报网址。
 * - **只写**：浏览器从不回复（不使用 replyProxy），也没有任何读取保险箱的接口。
 * - 捕获脚本优先用 [WebViewCompat.addDocumentStartJavaScript] 同样以 `"*"` 装一次，302 后的最终文档也会运行。
 */
interface LoginCaptureHost {
    fun isMessageListenerSupported(): Boolean
    fun isDocumentStartScriptSupported(): Boolean
    fun addWebMessageListener(view: Any, allowedOriginRules: Set<String>, listener: (sourceOrigin: String?, isMainFrame: Boolean, data: String?) -> Unit)
    fun addDocumentStartJavaScript(view: Any, script: String, allowedOriginRules: Set<String>)
}

object AndroidLoginCaptureHost : LoginCaptureHost {
    override fun isMessageListenerSupported(): Boolean =
        runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) }.getOrDefault(false)

    override fun isDocumentStartScriptSupported(): Boolean =
        runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) }.getOrDefault(false)

    override fun addWebMessageListener(view: Any, allowedOriginRules: Set<String>, listener: (String?, Boolean, String?) -> Unit) {
        WebViewCompat.addWebMessageListener(view as WebView, LoginCaptureBridge.OBJECT_NAME, allowedOriginRules) { _, message, sourceOrigin, isMainFrame, _ ->
            listener(sourceOrigin.toString(), isMainFrame, message.data)
        }
    }

    override fun addDocumentStartJavaScript(view: Any, script: String, allowedOriginRules: Set<String>) {
        WebViewCompat.addDocumentStartJavaScript(view as WebView, script, allowedOriginRules)
    }
}

/** 把「只绑一次」做成可测包装：第二次不得 remove/add（会拆掉当前文档上已生效的监听）。 */
class LoginCaptureBinder(private val host: LoginCaptureHost) {
    private val bound = java.util.Collections.synchronizedMap(java.util.WeakHashMap<Any, Boolean>())
    private val documentStart = java.util.Collections.synchronizedMap(java.util.WeakHashMap<Any, Boolean>())

    fun isBound(view: Any): Boolean = bound[view] == true
    fun hasDocumentStartScript(view: Any): Boolean = documentStart[view] == true

    /**
     * @return false = 未绑定（隐身或设备不支持）；true = 已绑定（含此前已经绑过）。
     */
    fun bindOnce(view: Any, isIncognito: Boolean, onEvent: (sourceOrigin: String?, isMainFrame: Boolean, data: String?) -> Unit): Boolean {
        if (isIncognito) return false
        if (!host.isMessageListenerSupported()) return false
        if (bound[view] == true) return true
        host.addWebMessageListener(view, setOf("*"), onEvent)
        bound[view] = true
        if (host.isDocumentStartScriptSupported()) {
            host.addDocumentStartJavaScript(view, LoginCaptureBridge.SCRIPT, setOf("*"))
            documentStart[view] = true
        }
        return true
    }
}

object LoginCaptureBridge {
    const val OBJECT_NAME = "__luoyueCredential"
    const val ALLOWED_ORIGIN_RULES_ONCE = "*"

    private val binder = LoginCaptureBinder(AndroidLoginCaptureHost)

    fun isSupported(): Boolean = AndroidLoginCaptureHost.isMessageListenerSupported()

    /**
     * 每个标签创建 WebView 时调用一次：装监听 +（若支持）document-start 脚本，规则均为 `"*"`。
     * 隐身窗口不得调用；重复调用不会再次 add/remove。
     */
    fun bindOnce(view: WebView, isIncognito: Boolean, onEvent: (sourceOrigin: String?, isMainFrame: Boolean, data: String?) -> Unit): Boolean =
        binder.bindOnce(view, isIncognito, onEvent)

    /** 设备不支持 document-start 时，才在当前导航的 onPageFinished 里补注入脚本。 */
    fun needsFinishInject(view: WebView): Boolean = binder.isBound(view) && !binder.hasDocumentStartScript(view)

    internal fun parse(data: String?): Pair<String, String>? {
        if (data == null || data.length > LoginCaptureCoordinator.MAX_PAYLOAD) return null
        return runCatching {
            val o = JSONObject(data)
            o.optString("u") to o.optString("p")
        }.getOrNull()
    }

    /** 仅用于 document-start 不可用时的 finished 补注入。 */
    fun shouldInject(url: String?): Boolean = url != null && runCatching { Uri.parse(url).scheme.equals("https", true) }.getOrDefault(false)

    /** 注入网页的捕获脚本：提交 / 点登录按钮 / 密码框回车时，取密码框与其前面的账号框，发一次消息。 */
    val SCRIPT: String = """
(function(){
  if (location.protocol !== 'https:' || window.top !== window) return;
  if (window.__lyCredHooked) return; window.__lyCredHooked = true;
  var last = '';
  function shown(el){ try { var r = el.getBoundingClientRect(); var s = getComputedStyle(el); return r.width > 0 && r.height > 0 && s.visibility !== 'hidden' && s.display !== 'none'; } catch (e) { return true; } }
  function userFor(pw){
    var scope = pw.form || document;
    var inputs = Array.prototype.slice.call(scope.querySelectorAll('input'));
    var idx = inputs.indexOf(pw), best = null;
    for (var i = 0; i < inputs.length; i++) {
      var el = inputs[i], t = (el.type || 'text').toLowerCase(), ac = (el.autocomplete || '').toLowerCase();
      if (!el.value) continue;
      if (ac.indexOf('username') >= 0 || ac === 'email') return el.value;
      if ((t === 'text' || t === 'email' || t === 'tel') && shown(el) && (idx < 0 || i < idx)) best = el.value;
    }
    return best;
  }
  function grab(root){
    var pws = (root && root.querySelectorAll ? root : document).querySelectorAll('input[type=password]');
    for (var i = 0; i < pws.length; i++) {
      var pw = pws[i]; if (!pw.value) continue;
      var u = userFor(pw); if (!u) continue;
      var ch = window.$OBJECT_NAME; if (!ch || !ch.postMessage) return;
      var key = u + '\u0000' + pw.value; if (key === last) return; last = key;
      try { ch.postMessage(JSON.stringify({u: String(u).slice(0, 256), p: String(pw.value).slice(0, 512)})); } catch (e) {}
      return;
    }
  }
  document.addEventListener('submit', function(e){ grab(e.target); }, true);
  document.addEventListener('click', function(e){
    var b = e.target && e.target.closest && e.target.closest('button,input[type=submit],input[type=button],[role=button]');
    if (!b) return;
    var txt = (b.innerText || b.value || '').trim();
    if (b.type === 'submit' || /登录|登入|登陆|sign\s*in|log\s*in|login|继续|下一步/i.test(txt)) grab(b.form || document);
  }, true);
  document.addEventListener('keydown', function(e){
    if (e.key === 'Enter' && e.target && e.target.type === 'password') grab(e.target.form || document);
  }, true);
})();
""".trimIndent()
}
