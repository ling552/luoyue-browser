package com.seleneling.browser.vault

import org.json.JSONObject

/**
 * 0.3.19：已保存密码的自动填充（JS 注入，只填不自动提交）。
 *
 * - 填充脚本是浏览器单向 evaluateJavascript 注入，不新增可供网页调用的 JS Bridge
 *   去读保险箱；只在 https 主框架、非隐身执行。
 * - 找账号框的逻辑复用 [LoginCaptureBridge.SCRIPT] 的 userFor：优先 autocomplete
 *   是 username/email 的框，其次是密码框前最近的可见文本框；与捕获不同的是，
 *   填充时框是空的，所以不跳过空值框，且要的是元素本身不是它的值。
 * - 设值用原生 setter 并派发 input/change 事件，否则 React/Vue 感知不到；
 *   再 focus() 密码框。只填不提交。
 * - 账号密码用 JSON 编码拼进脚本，防止注入转义；解密出的明文只留在内存，禁止写日志
 *   （[VaultEntry] / [CapturedLogin] 的 toString 已脱敏）。
 */
object LoginFill {
    /**
     * 可见性判定（[buildScript] 与 [buildProbeScript] 共用一份，改一处两处都生效）：
     * 宽高 > 0 且 visibility/display 可见；取样式抛异常时按可见算。
     */
    private const val SHOWN_FN = "function shown(el){ try { var r = el.getBoundingClientRect(); var s = getComputedStyle(el); return r.width > 0 && r.height > 0 && s.visibility !== 'hidden' && s.display !== 'none'; } catch (e) { return true; } }"

    /**
     * 0.3.20：轻量探测脚本——只检测页面有没有可见密码框，不填值、不读账号密码。
     * 返回布尔值（evaluateJavascript 回调里是 "true"/"false"）：有可见密码框才 true。
     * 与 [buildScript] 用同一套可见性判定与密码框查找；调用方须保证只在 https
     * 主框架、非隐身执行（脚本自身也先拦一道：非 https 或非顶层直接返回 false）。
     * 注意：Robolectric 里 WebView 的 evaluateJavascript 不会真执行 JS，
     * 端到端“有已保存账号但页面无登录框时不显示”由 BrowserScreen 侧的回归测试覆盖。
     */
    fun buildProbeScript(): String {
        return """
(function(){
  if (location.protocol !== 'https:' || window.top !== window) return false;
  $SHOWN_FN
  var pws = document.querySelectorAll('input[type=password]');
  for (var i = 0; i < pws.length; i++) { if (shown(pws[i])) return true; }
  return false;
})();
""".trimIndent()
    }

    /** evaluateJavascript 探测回调的结果（"true"/"false"，带不带引号都认）解析成布尔值。 */
    fun parseProbeResult(result: String?): Boolean =
        result?.trim()?.trim('"') == "true"

    /**
     * 0.3.20：探测回调的采用判定（纯函数，便于单测；调用方是 BrowserScreen.refreshFillOffer）。
     * 返回 null = 过期回调（标签已切走或当前 origin 与探测时不一致），调用方不要动 fillOffer；
     * 返回空列表 = 探测有效但页面无登录框，调用方应隐藏胶囊；
     * 返回非空 = 显示这批账号。
     */
    fun resolveProbeResult(
        tabId: String,
        activeTabId: String,
        probedOrigin: String,
        currentUrl: String?,
        probeResult: String?,
        entries: List<VaultEntry>,
    ): List<VaultEntry>? {
        if (tabId != activeTabId) return null
        if (VaultOrigins.of(currentUrl) != probedOrigin) return null
        return if (parseProbeResult(probeResult)) entries else emptyList()
    }

    /**
     * 生成填充脚本。调用方须保证只在 https 主框架、非隐身执行。
     * 找不到可见密码框时脚本直接返回，不做任何事。
     */
    fun buildScript(username: String, password: String): String {
        val u = JSONObject.quote(username)
        val p = JSONObject.quote(password)
        return """
(function(){
  if (location.protocol !== 'https:' || window.top !== window) return;
  $SHOWN_FN
  function userFieldFor(pw){
    var scope = pw.form || document;
    var inputs = Array.prototype.slice.call(scope.querySelectorAll('input'));
    var idx = inputs.indexOf(pw), best = null;
    for (var i = 0; i < inputs.length; i++) {
      var el = inputs[i], t = (el.type || 'text').toLowerCase(), ac = (el.autocomplete || '').toLowerCase();
      if (ac.indexOf('username') >= 0 || ac === 'email') return el;
      if ((t === 'text' || t === 'email' || t === 'tel') && shown(el) && (idx < 0 || i < idx)) best = el;
    }
    return best;
  }
  var pws = document.querySelectorAll('input[type=password]');
  var pw = null;
  for (var i = 0; i < pws.length; i++) { if (shown(pws[i])) { pw = pws[i]; break; } }
  if (!pw) return;
  function setVal(el, v){
    var setter = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
    setter.call(el, v);
    el.dispatchEvent(new Event('input', {bubbles: true}));
    el.dispatchEvent(new Event('change', {bubbles: true}));
  }
  var uf = userFieldFor(pw);
  if (uf) setVal(uf, $u);
  setVal(pw, $p);
  pw.focus();
})();
""".trimIndent()
    }

    /**
     * 进入页面后是否应显示底部账号条：仅 https、非隐身、该 origin 有已保存账号。
     * 返回该 origin 的账号（最近使用在前），没有返回空列表。
     */
    fun offerFor(url: String?, isIncognito: Boolean, vault: PasswordVault): List<VaultEntry> {
        if (isIncognito) return emptyList()
        val origin = VaultOrigins.of(url) ?: return emptyList()
        return vault.entriesFor(origin)
    }

    /**
     * 填充一次：解密 → 生成脚本 → 交给调用方注入 → 记最近使用。
     * 解密失败（条目不存在 / 密钥丢了）返回 false，不注入。
     */
    fun fill(vault: PasswordVault, entry: VaultEntry, evaluate: (String) -> Unit): Boolean {
        val password = vault.reveal(entry.id) ?: return false
        evaluate(buildScript(entry.username, password))
        vault.markUsed(entry.id)
        return true
    }
}
