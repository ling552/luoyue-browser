package com.seleneling.browser.translate

import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * 0.3.14：沉浸式网页翻译 DOM 引擎 + 原生安全桥 + 站点翻译记忆。
 *
 * - 仅针对文本节点（Text node）做行内替换/双语对照，完整保留父容器内的 `<svg>` / `<img>` / 头像 / 按钮图标；
 * - 译文强制保持页面原文字色（`color: inherit`），颜色设置仅作用于标识线、背景色与灵动工具栏进度条；
 * - 下划线改用行内 `text-decoration` + `text-underline-offset: 0.5px`，宽度严格贴合文字且距文字 ≤ 0.5px；
 * - 支持自动监听动态新增文本（MutationObserver）与翻页续译，以及按站点持久化的翻译记忆（无痕不读不写）。
 */
class WebPageTranslator(
    private val client: TranslateClient,
    private val configProvider: () -> TranslateConfig,
    private val keyProvider: (String) -> String?,
    private val onState: (PageTranslateState) -> Unit,
    private val memoryCache: TranslateMemoryCache? = null,
    private val isIncognito: Boolean = false,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val pool = Executors.newFixedThreadPool(TRANSLATE_POOL_SIZE)
    private val generation = AtomicInteger(0)
    @Volatile private var bridgeToken: String = UUID.randomUUID().toString()
    @Volatile private var attachedView: WebView? = null
    @Volatile private var active: Boolean = false
    @Volatile private var sessionAutoTranslate: Boolean = false
    @Volatile private var currentHost: String = ""
    @Volatile private var doneCount: Int = 0
    @Volatile private var totalCount: Int = 0
    @Volatile private var activeEngineLabel: String = "Google"
    private val batchesInGen = AtomicInteger(0)

    fun attach(view: WebView) {
        attachedView = view
        runCatching { view.addJavascriptInterface(Bridge(), BRIDGE_NAME) }
    }

    fun isActive(): Boolean = active

    fun shouldAutoTranslateNextPage(): Boolean = sessionAutoTranslate && configProvider().autoTranslateDynamic

    fun start(view: WebView, pageUrl: String? = null) {
        attachedView = view
        val gen = generation.incrementAndGet()
        batchesInGen.set(0)
        bridgeToken = UUID.randomUUID().toString()
        val cfg = configProvider()
        currentHost = TranslateMemoryCache.normalizeHost(pageUrl ?: runCatching { view.url }.getOrNull())
        active = true
        sessionAutoTranslate = true
        doneCount = 0
        totalCount = 0
        activeEngineLabel = cfg.activeEngineLabel()
        emit(
            PageTranslateState(
                active = true,
                translating = true,
                translatedCount = 0,
                totalCount = 0,
                engineLabel = activeEngineLabel,
                displayMode = cfg.displayMode,
            ),
        )
        val js = buildStartScript(
            token = bridgeToken,
            mode = cfg.displayMode.jsMode,
            gen = gen,
            textStyle = cfg.textStyle,
            accentColor = cfg.accentColor,
            customMarkHex = cfg.customMarkColorHex,
            autoObserveDynamic = cfg.autoTranslateDynamic,
        )
        mainHandler.post { runCatching { view.evaluateJavascript(js, null) } }
    }

    fun setDisplayMode(view: WebView, mode: TranslateDisplayMode) {
        if (!active) return
        emit(
            PageTranslateState(
                active = true,
                translating = totalCount > 0 && doneCount < totalCount,
                translatedCount = doneCount,
                totalCount = totalCount,
                engineLabel = activeEngineLabel,
                displayMode = mode,
            ),
        )
        mainHandler.post {
            runCatching {
                view.evaluateJavascript(
                    "window.__lyTr && window.__lyTr.setMode(${JSONObject.quote(mode.jsMode)});",
                    null,
                )
            }
        }
    }

    /** 实时更新译文样式 CSS（含独立标识色），无需重新请求翻译。 */
    fun updateStyle(
        view: WebView?,
        style: TranslateTextStyle,
        accent: TranslateAccentColor,
        customMarkHex: String? = null,
    ) {
        val target = view ?: attachedView ?: return
        val css = buildStyleCss(style, accent, customMarkHex)
        mainHandler.post {
            runCatching {
                target.evaluateJavascript(
                    "window.__lyTr && window.__lyTr.setStyle(${JSONObject.quote(css)});",
                    null,
                )
            }
        }
    }

    /** 实时开关页面内动态文字观察器。 */
    fun updateAutoObserve(view: WebView?, enabled: Boolean) {
        val target = view ?: attachedView ?: return
        if (!active) return
        mainHandler.post {
            runCatching {
                target.evaluateJavascript(
                    "window.__lyTr && window.__lyTr.setAutoObserve(${if (enabled) "true" else "false"});",
                    null,
                )
            }
        }
    }

    fun restore(view: WebView?) {
        generation.incrementAndGet()
        active = false
        sessionAutoTranslate = false
        doneCount = 0
        totalCount = 0
        memoryCache?.flush()
        emit(PageTranslateState(active = false))
        view?.let { v ->
            mainHandler.post {
                runCatching { v.evaluateJavascript("window.__lyTr && window.__lyTr.restore();", null) }
            }
        }
    }

    fun resetOnNavigation() {
        generation.incrementAndGet()
        if (!configProvider().autoTranslateDynamic) {
            sessionAutoTranslate = false
        }
        if (active) {
            active = false
            doneCount = 0
            totalCount = 0
            emit(PageTranslateState(active = false))
        }
    }

    fun shutdown() {
        generation.incrementAndGet()
        active = false
        sessionAutoTranslate = false
        runCatching { pool.shutdownNow() }
    }

    private fun emit(state: PageTranslateState) {
        mainHandler.post { onState(state) }
    }

    private inner class Bridge {
        @JavascriptInterface
        fun translateBatch(token: String, gen: Int, batchId: Int, langHint: String, textsJson: String, totalNodes: Int) {
            if (token != bridgeToken || gen != generation.get() || !active) return
            if (textsJson.length > MAX_BATCH_CHARS) return
            if (batchesInGen.incrementAndGet() > MAX_BATCHES_PER_GEN) return
            val texts = runCatching {
                val arr = JSONArray(textsJson)
                if (arr.length() > MAX_ITEMS_PER_BATCH) return
                List(arr.length()) { i -> arr.optString(i) }
            }.getOrNull() ?: return
            if (texts.isEmpty()) return
            totalCount = maxOf(totalCount, totalNodes)
            val cfg = configProvider()
            emit(
                PageTranslateState(
                    active = true,
                    translating = true,
                    translatedCount = doneCount,
                    totalCount = totalCount,
                    engineLabel = activeEngineLabel,
                    displayMode = cfg.displayMode,
                ),
            )
            val hostSnap = currentHost
            val useMemory = !isIncognito && cfg.rememberSiteTranslations && memoryCache != null && hostSnap.isNotBlank()
            runCatching {
                pool.execute {
                    if (gen != generation.get() || !active) return@execute
                val cachedHits = if (useMemory) {
                    memoryCache.lookup(hostSnap, cfg.targetLang, texts)
                } else {
                    emptyMap()
                }
                val missIndices = texts.indices.filter { it !in cachedHits }
                if (missIndices.isEmpty()) {
                    val merged = texts.indices.map { i -> cachedHits[i].orEmpty() }
                    applyResolvedBatch(gen, batchId, merged, cfg)
                    return@execute
                }
                val missTexts = missIndices.map { texts[it] }
                val key = cfg.activeAiProvider()?.let { keyProvider(it.id) }
                val res = client.translateBatch(
                    missTexts, cfg, key, sourceLangHint = langHint, keyProvider = keyProvider,
                )
                if (gen != generation.get() || !active) return@execute
                when (res) {
                    is TranslateResult.Success -> {
                        val merged = MutableList(texts.size) { i -> cachedHits[i].orEmpty() }
                        val newPairs = mutableListOf<Pair<String, String>>()
                        missIndices.forEachIndexed { pos, origIdx ->
                            val translated = res.translations.getOrNull(pos).orEmpty()
                            merged[origIdx] = translated
                            if (translated.isNotBlank()) {
                                newPairs += texts[origIdx] to translated
                            }
                        }
                        if (useMemory && newPairs.isNotEmpty()) {
                            memoryCache.putAll(hostSnap, cfg.targetLang, newPairs)
                        }
                        applyResolvedBatch(gen, batchId, merged, cfg)
                    }
                    is TranslateResult.Failure -> {
                        if (cachedHits.isNotEmpty()) {
                            // 部分命中：先应用已命中的，缺失项在 applyBatch 里因译文为空被置回未发送。
                            val partial = texts.indices.map { i -> cachedHits[i].orEmpty() }
                            applyResolvedBatch(gen, batchId, partial, cfg)
                        } else {
                            // 整批失败：JS 端节点状态重置为未发送（最多再试 2 次），不要永久丢失。
                            markFailedBatch(batchId)
                        }
                        emit(
                            PageTranslateState(
                                active = true,
                                translating = false,
                                translatedCount = doneCount,
                                totalCount = totalCount,
                                engineLabel = activeEngineLabel,
                                displayMode = cfg.displayMode,
                                error = res.message,
                            ),
                        )
                    }
                }
                }
            }.onFailure { error ->
                if (error !is java.util.concurrent.RejectedExecutionException) throw error
                if (gen == generation.get() && active) {
                    markFailedBatch(batchId)
                    emit(PageTranslateState(
                        active = true, translating = false, translatedCount = doneCount,
                        totalCount = totalCount, engineLabel = activeEngineLabel,
                        displayMode = cfg.displayMode, error = "翻译任务已取消",
                    ))
                }
            }
        }

        /** 整批失败时通知 JS 把该批已发送节点置回未发送，3 秒后重发一次（JS 内失败满 2 次放弃）。 */
        private fun markFailedBatch(batchId: Int) {
            mainHandler.post {
                attachedView?.evaluateJavascript(
                    "window.__lyTr && window.__lyTr.markFailed($batchId);",
                    null,
                )
            }
        }

        private fun applyResolvedBatch(gen: Int, batchId: Int, translations: List<String>, cfg: TranslateConfig) {
            if (gen != generation.get() || !active) return
            doneCount = (doneCount + translations.size).coerceAtMost(maxOf(totalCount, doneCount + translations.size))
            val stillWorking = doneCount < totalCount
            emit(
                PageTranslateState(
                    active = true,
                    translating = stillWorking,
                    translatedCount = doneCount,
                    totalCount = totalCount,
                    engineLabel = activeEngineLabel,
                    displayMode = cfg.displayMode,
                ),
            )
            val payload = JSONArray(translations).toString()
            mainHandler.post {
                if (gen != generation.get() || !active) return@post
                attachedView?.evaluateJavascript(
                    "window.__lyTr && window.__lyTr.applyBatch($batchId, $payload);",
                    null,
                )
            }
        }

        @JavascriptInterface
        fun reportDone(token: String, gen: Int) {
            if (token != bridgeToken || gen != generation.get() || !active) return
            memoryCache?.flush()
            val cfg = configProvider()
            emit(
                PageTranslateState(
                    active = true,
                    translating = false,
                    translatedCount = doneCount,
                    totalCount = totalCount,
                    engineLabel = activeEngineLabel,
                    displayMode = cfg.displayMode,
                ),
            )
        }
    }

    companion object {
        /** 0.3.23：翻译线程池大小（JS 批内并发 + 引擎内并行共用）。 */
        const val TRANSLATE_POOL_SIZE = 4
        const val MAX_BATCHES_PER_GEN = 200
        private const val MAX_ITEMS_PER_BATCH = 24
        private const val MAX_BATCH_CHARS = 12_000
        const val BRIDGE_NAME = "__luoyueTranslate"
        const val SKIP_TAGS_CSV = "CODE,PRE,SCRIPT,STYLE,NOSCRIPT,TEXTAREA,INPUT,SELECT,SVG,MATH,KBD,SAMP,CANVAS,IFRAME"

        /**
         * 0.3.14（设计稿 69 / 70）：
         * - 译文文字强制 `color: inherit` 保持页面原色，颜色只改标识（背景/下划线/左竖线）；
         * - `.ly-tr-text` 采用 `display: inline` 贴合文字实际宽度，不撑满整行；
         * - 下划线采用 `text-decoration` + `text-underline-offset: 0.5px`，线与文字间距 ≤ 0.5px。
         */
        fun buildStyleCss(
            style: TranslateTextStyle,
            accent: TranslateAccentColor,
            customMarkHex: String? = null,
        ): String {
            val palette = TranslateMarkColor.resolve(accent, customMarkHex)
            val lightRule = when (style) {
                TranslateTextStyle.BACKGROUND ->
                    "background:${palette.bgLightCss};border-radius:4px;padding:0 3px;-webkit-box-decoration-break:clone;box-decoration-break:clone;"
                TranslateTextStyle.DASHED ->
                    "text-decoration-line:underline;text-decoration-style:dashed;text-decoration-color:${palette.lightCss};text-underline-offset:0.5px;text-decoration-thickness:1.5px;text-decoration-skip-ink:none;"
                TranslateTextStyle.SOLID ->
                    "text-decoration-line:underline;text-decoration-style:solid;text-decoration-color:${palette.lightCss};text-underline-offset:0.5px;text-decoration-thickness:1.5px;text-decoration-skip-ink:none;"
                TranslateTextStyle.DOTTED ->
                    "text-decoration-line:underline;text-decoration-style:dotted;text-decoration-color:${palette.lightCss};text-underline-offset:0.5px;text-decoration-thickness:1.8px;text-decoration-skip-ink:none;"
                TranslateTextStyle.LEFT_BAR ->
                    "border-left:2.5px solid ${palette.lightCss};padding-left:5px;"
                TranslateTextStyle.NONE ->
                    ""
            }
            val darkRule = when (style) {
                TranslateTextStyle.BACKGROUND ->
                    "background:${palette.bgDarkCss};"
                TranslateTextStyle.DASHED, TranslateTextStyle.SOLID, TranslateTextStyle.DOTTED ->
                    "text-decoration-color:${palette.darkCss};"
                TranslateTextStyle.LEFT_BAR ->
                    "border-left-color:${palette.darkCss};"
                TranslateTextStyle.NONE ->
                    ""
            }
            val darkBlock = if (darkRule.isNotEmpty()) {
                "@media (prefers-color-scheme: dark){.ly-tr-text{$darkRule}}" +
                    "html.ly-night .ly-tr-text{$darkRule}"
            } else ""
            return ".ly-tr-wrap{display:inline;color:inherit;}" +
                ".ly-tr-orig{display:inline;color:inherit;}" +
                ".ly-tr-sep-space{display:inline;}" +
                ".ly-tr-sep-br{display:block;height:2px;}" +
                ".ly-tr-text{display:inline;color:inherit;$lightRule}" +
                darkBlock +
                "html[data-ly-tr-mode=\"translated_only\"] .ly-tr-orig," +
                "html[data-ly-tr-mode=\"translated_only\"] .ly-tr-sep-space," +
                "html[data-ly-tr-mode=\"translated_only\"] .ly-tr-sep-br{display:none !important;}"
        }

        /**
         * 构建视口优先分批翻译脚本：
         * - 使用 TreeWalker(SHOW_TEXT) 精确替换文本节点，绝不吞掉兄弟 `<svg>`、`<img>`、头像与按钮图标；
         * - 启用 `autoObserveDynamic` 时挂载防抖 MutationObserver，页面动态出现新文字自动补翻。
         */
        fun buildStartScript(
            token: String,
            mode: String,
            gen: Int,
            textStyle: TranslateTextStyle = TranslateTextStyle.BACKGROUND,
            accentColor: TranslateAccentColor = TranslateAccentColor.BLUE,
            customMarkHex: String? = null,
            autoObserveDynamic: Boolean = true,
        ): String = """
(function(){
  var TOKEN = ${JSONObject.quote(token)};
  var GEN = $gen;
  var SKIP = new Set(${JSONObject.quote(SKIP_TAGS_CSV)}.split(','));
  var AUTO_OBSERVE = ${if (autoObserveDynamic) "true" else "false"};
  if (window.__lyTr) { try { window.__lyTr.restore(); } catch(e){} }

  var styleId = 'ly-tr-style';
  var style = document.getElementById(styleId);
  if (!style) {
    style = document.createElement('style');
    style.id = styleId;
    (document.head || document.documentElement).appendChild(style);
  }
  style.textContent = ${JSONObject.quote(buildStyleCss(textStyle, accentColor, customMarkHex))};
  document.documentElement.setAttribute('data-ly-tr-mode', ${JSONObject.quote(mode)});

  function hasSkipAncestor(el){
    var p = el;
    while (p && p.nodeType === 1) {
      if (SKIP.has(p.tagName) || p.isContentEditable) return true;
      if (p.hasAttribute && p.hasAttribute('data-ly-tr-done')) return true;
      if (p.classList && (p.classList.contains('ly-tr-wrap') || p.classList.contains('ly-tr-orig') || p.classList.contains('ly-tr-text'))) return true;
      p = p.parentElement;
    }
    return false;
  }

  function isVisibleParent(el){
    if (!el || !el.isConnected) return false;
    var r = el.getBoundingClientRect();
    return r.width > 0 || r.height > 0;
  }

  var candidates = [];
  var seenNodes = typeof WeakSet !== 'undefined' ? new WeakSet() : null;
  var applying = false;

  function collectTextNodes(root) {
    if (!root) return 0;
    var added = 0;
    var walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT, null, false);
    var tn;
    while ((tn = walker.nextNode())) {
      if (seenNodes && seenNodes.has(tn)) continue;
      var parent = tn.parentElement;
      if (!parent || hasSkipAncestor(parent)) continue;
      var raw = tn.nodeValue || '';
      var trimmed = raw.trim();
      if (trimmed.length < 2 || /^[\d\s\p{P}\p{S}]+$/u.test(trimmed)) continue;
      if (seenNodes) seenNodes.add(tn);
      var m = raw.match(/^(\s*)([\s\S]*?)(\s*)$/);
      candidates.push({
        node: tn,
        parent: parent,
        lead: m ? m[1] : '',
        text: m ? m[2] : trimmed,
        trail: m ? m[3] : '',
        raw: raw,
        state: 0,
        fails: 0,
        wrap: null
      });
      added++;
    }
    return added;
  }

  if (document.body) collectTextNodes(document.body);

  var batchSeq = 1;
  var batches = {};
  var langHint = (document.documentElement.lang || 'en').trim() || 'en';

  function sendIndices(indices) {
    if (!indices.length) return;
    var bid = batchSeq++;
    var texts = [];
    for (var i = 0; i < indices.length; i++) {
      var item = candidates[indices[i]];
      item.state = 1;
      texts.push(item.text);
    }
    batches[bid] = indices;
    try {
      window.$BRIDGE_NAME.translateBatch(TOKEN, GEN, bid, langHint, JSON.stringify(texts), candidates.length);
    } catch(e){}
  }

  function flushVisible() {
    var vh = window.innerHeight || 800;
    var visible = [];
    for (var i = 0; i < candidates.length; i++) {
      var item = candidates[i];
      if (item.state !== 0) continue;
      if (!item.node.isConnected || !item.parent.isConnected) { item.state = 3; continue; }
      if (!isVisibleParent(item.parent)) continue;
      var rect = item.parent.getBoundingClientRect();
      if (rect.bottom >= -200 && rect.top <= vh + 400) {
        visible.push(i);
        if (visible.length >= 12) {
          sendIndices(visible);
          visible = [];
        }
      }
    }
    if (visible.length) sendIndices(visible);
  }

  var scrollTimer = null;
  function onScroll() {
    if (scrollTimer) clearTimeout(scrollTimer);
    scrollTimer = setTimeout(flushVisible, 160);
  }
  window.addEventListener('scroll', onScroll, { passive: true });

  var observer = null;
  var mutTimer = null;
  var pendingRoots = [];
  function flushMutations() {
    mutTimer = null;
    if (!pendingRoots.length) return;
    var roots = pendingRoots.slice();
    pendingRoots = [];
    var added = 0;
    for (var i = 0; i < roots.length; i++) {
      var r = roots[i];
      if (r && r.isConnected) added += collectTextNodes(r);
    }
    if (added > 0) flushVisible();
  }
  function startObserver() {
    if (observer || !document.body || typeof MutationObserver === 'undefined') return;
    observer = new MutationObserver(function(mutations) {
      if (applying) return;
      for (var i = 0; i < mutations.length; i++) {
        var m = mutations[i];
        if (m.type === 'childList' && m.addedNodes && m.addedNodes.length) {
          for (var j = 0; j < m.addedNodes.length; j++) {
            var n = m.addedNodes[j];
            if (n.nodeType === 1) {
              if (n.hasAttribute && n.hasAttribute('data-ly-tr-done')) continue;
              pendingRoots.push(n);
            } else if (n.nodeType === 3 && n.parentElement) {
              pendingRoots.push(n.parentElement);
            }
          }
        }
      }
      if (pendingRoots.length && !mutTimer) {
        mutTimer = setTimeout(flushMutations, 260);
      }
    });
    observer.observe(document.body, { childList: true, subtree: true });
  }
  function stopObserver() {
    if (observer) { try { observer.disconnect(); } catch(e){} observer = null; }
    if (mutTimer) { clearTimeout(mutTimer); mutTimer = null; }
    pendingRoots = [];
  }
  if (AUTO_OBSERVE) startObserver();

  window.__lyTr = {
    setMode: function(m) {
      document.documentElement.setAttribute('data-ly-tr-mode', m);
    },
    setStyle: function(css) {
      var st = document.getElementById(styleId);
      if (st) st.textContent = css;
    },
    setAutoObserve: function(enabled) {
      AUTO_OBSERVE = !!enabled;
      if (AUTO_OBSERVE) startObserver(); else stopObserver();
    },
    markFailed: function(bid) {
      var indices = batches[bid];
      if (!indices) return;
      delete batches[bid];
      var reset = 0;
      for (var i = 0; i < indices.length; i++) {
        var item = candidates[indices[i]];
        if (!item || item.state !== 1) continue;
        item.fails = (item.fails || 0) + 1;
        item.state = item.fails >= 2 ? 3 : 0;
        if (item.state === 0) reset++;
      }
      if (reset > 0) setTimeout(flushVisible, 3000);
    },
    applyBatch: function(bid, list) {
      var indices = batches[bid];
      if (!indices) return;
      delete batches[bid];
      applying = true;
      try {
        for (var i = 0; i < indices.length; i++) {
          var item = candidates[indices[i]];
          var tr = list[i];
          if (!item || item.state === 2) continue;
          if (!tr) {
            // 0.3.23：该条翻译失败（空串占位），置回未发送，3 秒后由 markFailed/滚动重发；失败满 2 次放弃。
            item.fails = (item.fails || 0) + 1;
            item.state = item.fails >= 2 ? 3 : 0;
            continue;
          }
          if (!item.node || !item.node.parentNode) continue;
          item.state = 2;
          var wrap = document.createElement('span');
          wrap.className = 'ly-tr-wrap';
          wrap.setAttribute('data-ly-tr-done', '1');
          var origSpan = document.createElement('span');
          origSpan.className = 'ly-tr-orig';
          origSpan.textContent = item.text;
          var sep = document.createElement('span');
          if (item.text.length >= 28) {
            sep.className = 'ly-tr-sep-br';
          } else {
            sep.className = 'ly-tr-sep-space';
            sep.textContent = ' ';
          }
          var trSpan = document.createElement('span');
          trSpan.className = 'ly-tr-text';
          trSpan.textContent = tr;
          wrap.appendChild(origSpan);
          wrap.appendChild(sep);
          wrap.appendChild(trSpan);
          var frag = document.createDocumentFragment();
          if (item.lead) frag.appendChild(document.createTextNode(item.lead));
          frag.appendChild(wrap);
          if (item.trail) frag.appendChild(document.createTextNode(item.trail));
          item.node.parentNode.replaceChild(frag, item.node);
          item.wrap = wrap;
        }
      } finally {
        applying = false;
      }
    },
    restore: function() {
      window.removeEventListener('scroll', onScroll);
      if (scrollTimer) clearTimeout(scrollTimer);
      stopObserver();
      document.documentElement.removeAttribute('data-ly-tr-mode');
      applying = true;
      try {
        for (var i = 0; i < candidates.length; i++) {
          var item = candidates[i];
          if (item.wrap && item.wrap.parentNode) {
            item.wrap.parentNode.replaceChild(document.createTextNode(item.text), item.wrap);
            item.wrap = null;
          }
          item.state = 0;
          item.fails = 0;
        }
      } finally {
        applying = false;
      }
      window.__lyTr = null;
    }
  };

  if (candidates.length === 0) {
    try { window.$BRIDGE_NAME.reportDone(TOKEN, GEN); } catch(e){}
    return;
  }
  flushVisible();
})();
""".trimIndent()
    }
}
