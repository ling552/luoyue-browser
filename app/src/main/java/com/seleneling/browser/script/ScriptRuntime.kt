package com.seleneling.browser.script

import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.widget.Toast
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.Executors

/**
 * 每个 WebView 一份的脚本运行时：负责注入（document-start 优先）和 GM 原生桥。
 * 跨域请求：只有脚本声明了 @grant GM_xmlhttpRequest **且** 目标域名在该脚本的已授权域名里才会发出。
 */
class ScriptRuntime(
    private val view: WebView,
    private val store: UserScriptStore,
) {
    private val handlers = mutableListOf<ScriptHandler>()
    private val tokens = mutableMapOf<String, String>() // token -> script id
    private var fallbackPayloads: List<String> = emptyList()
    private val main = Handler(Looper.getMainLooper())

    val documentStartSupported: Boolean = documentStartScriptSupported()

    init {
        view.addJavascriptInterface(Bridge(), ScriptInjector.BRIDGE)
    }

    private var generation = 0

    /**
     * 重新登记脚本；下一次导航生效。[allowed] 为 false（总开关关闭、或隐身且未允许）时清空。
     * 0.3.2：脚本正文在后台线程从文件读取并拼好注入代码，主线程只做登记（几十 MB 的脚本也不卡界面）。
     */
    fun apply(scripts: List<InstalledScript>, allowed: Boolean) {
        val gen = ++generation
        handlers.forEach { runCatching { it.remove() } }
        handlers.clear()
        tokens.clear()
        fallbackPayloads = emptyList()
        val active = if (allowed) scripts.filter { it.enabled } else emptyList()
        if (active.isEmpty()) return
        val withTokens = active.map { UUID.randomUUID().toString() to it }
        withTokens.forEach { (t, s) -> tokens[t] = s.id }
        builder.execute {
            val built = withTokens.mapNotNull { (token, s) ->
                val src = store.readSource(s)
                if (src.isEmpty()) null else ScriptInjector.payload(s, token, src) to ScriptInjector.originRules(s.meta)
            }
            main.post {
                if (gen != generation) return@post
                if (documentStartSupported) {
                    built.forEach { (js, rules) ->
                        runCatching { handlers += WebViewCompat.addDocumentStartJavaScript(view, js, rules) }
                            .onFailure { runCatching { handlers += WebViewCompat.addDocumentStartJavaScript(view, js, setOf("*")) } }
                    }
                } else {
                    fallbackPayloads = built.map { it.first }
                }
            }
        }
    }

    /** 不支持 document-start 时，在页面加载完补注入（脚本自身有防重复执行）。 */
    fun onPageFinished() {
        fallbackPayloads.forEach { view.evaluateJavascript(it, null) }
    }

    private fun scriptFor(token: String): InstalledScript? {
        val id = tokens[token] ?: return null
        return store.scripts.value.firstOrNull { it.id == id && it.enabled }
    }

    private inner class Bridge {
        @JavascriptInterface
        fun getAll(token: String): String = scriptFor(token)?.let { store.gmAll(it.id).toString() } ?: "{}"

        @JavascriptInterface
        fun setValue(token: String, key: String, json: String) {
            scriptFor(token)?.let { store.gmSet(it.id, key, json) }
        }

        @JavascriptInterface
        fun deleteValue(token: String, key: String) {
            scriptFor(token)?.let { store.gmDelete(it.id, key) }
        }

        @JavascriptInterface
        fun notify(token: String, text: String) {
            val s = scriptFor(token) ?: return
            if (!ScriptGrants.wants(s.meta.grants, ScriptGrants.GM_NOTIFICATION)) return
            main.post { Toast.makeText(view.context, "${s.meta.name}：${text.take(200)}", Toast.LENGTH_SHORT).show() }
        }

        @JavascriptInterface
        fun xhr(token: String, id: String, requestJson: String) {
            val s = scriptFor(token)
            val req = runCatching { JSONObject(requestJson) }.getOrNull()
            val url = req?.optString("url").orEmpty()
            val host = runCatching { URL(url).host }.getOrNull().orEmpty()
            val okScheme = url.startsWith("https://", true) || url.startsWith("http://", true)
            val allowed = s != null && okScheme &&
                ScriptGrants.crossOriginAllowed(s.meta.grants, ScriptGrants.hostAuthorized(host, s.grantedHosts))
            if (!allowed || req == null) {
                deliver(id, JSONObject().put("error", GmXhr.deniedMessage(host)))
                return
            }
            // 0.3.3：跳转逐跳处理，每一跳的主机都重新检查授权（最多 5 跳）
            val grants = s!!.meta.grants
            val granted = s.grantedHosts
            io.execute {
                deliver(id, GmXhr.perform(req) { h -> ScriptGrants.crossOriginAllowed(grants, ScriptGrants.hostAuthorized(h, granted)) })
            }
        }
    }

    private fun deliver(id: String, result: JSONObject) {
        val js = "window.__lyXhrDone&&window.__lyXhrDone(${ScriptInjector.jsString(id)},$result);"
        main.post { view.evaluateJavascript(js, null) }
    }

    companion object {
        fun documentStartScriptSupported(): Boolean =
            runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) }.getOrDefault(false)

        private val io = Executors.newFixedThreadPool(2)
        /** 读脚本文件、拼注入代码用的单线程（按顺序处理多次 apply）。 */
        private val builder = Executors.newSingleThreadExecutor()
    }
}
