package com.seleneling.browser.privacy.adblock

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

enum class UpdateInterval(val label: String, val millis: Long) {
    DAY("每天", 1L * 24 * 60 * 60 * 1000),
    DAYS_3("三天", 3L * 24 * 60 * 60 * 1000),
    WEEK("每周", 7L * 24 * 60 * 60 * 1000),
    DAYS_15("15 天", 15L * 24 * 60 * 60 * 1000),
    MONTH("每月", 30L * 24 * 60 * 60 * 1000);

    companion object {
        val DEFAULT = WEEK
        fun fromName(raw: String?): UpdateInterval =
            entries.firstOrNull { it.name == raw } ?: DEFAULT
    }
}

data class Subscription(
    val id: String,
    val url: String,
    val title: String,
    val enabled: Boolean = true,
    val builtin: Boolean = false,
    val lastUpdated: Long? = null,
    val etag: String? = null,
    val lastModified: String? = null,
    val ruleCount: Int = 0,
    val lastError: String? = null,
    val lastAttemptedAt: Long? = null,
)

data class AdblockState(
    val enabled: Boolean = true,
    val subscriptions: List<Subscription> = listOf(defaultEasyList()),
    val userRules: String = "",
    val allowHosts: Set<String> = emptySet(),
    val interval: UpdateInterval = UpdateInterval.DEFAULT,
    val lastCheckAt: Long? = null,
    val wifiOnly: Boolean = true,
    val todayBlocked: Int = 0,
    val todayKey: String = "",
) {
    val totalRules: Int get() = subscriptions.filter { it.enabled }.sumOf { it.ruleCount } + userRuleCount()
    fun userRuleCount(): Int = userRules.lineSequence().map { it.trim() }.count { it.isNotEmpty() && !it.startsWith("!") && it != "[" }
}

fun defaultEasyList(): Subscription = Subscription(
    id = AdblockCatalog.EASYLIST_ID,
    url = AdblockCatalog.EASYLIST_URL,
    title = "EasyList",
    builtin = true,
)

object AdblockCatalog {
    const val EASYLIST_ID = "easylist"
    const val EASYLIST_URL = "https://easylist-downloads.adblockplus.org/easylist.txt"
    const val MAX_BYTES = 10L * 1024 * 1024
    const val SETTING_LABEL = "广告拦截"
    const val SETTING_DEFAULT_ON = true
    const val WIFI_LABEL = "仅 Wi‑Fi 下自动更新"
    const val MENU_DOWNLOADING = "订阅下载中"
    const val SITE_TOGGLE_LABEL = "在此网站拦截广告"

    fun menuBadge(easylistReady: Boolean, pageBlocked: Int): String? = when {
        !easylistReady -> MENU_DOWNLOADING
        pageBlocked <= 0 -> null
        else -> pageBlocked.toString()
    }

    fun isWifi(context: android.content.Context): Boolean {
        val cm = context.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
            ?: return false
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)
    }

    fun todayKey(now: Long = System.currentTimeMillis()): String {
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = now }
        return "%04d-%02d-%02d".format(cal.get(java.util.Calendar.YEAR), cal.get(java.util.Calendar.MONTH) + 1, cal.get(java.util.Calendar.DAY_OF_MONTH))
    }

    fun isValidSubscriptionUrl(url: String): Boolean {
        val t = url.trim()
        if (!t.startsWith("https://", true)) return false
        val host = t.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
        return host.isNotBlank() && '.' in host && host.none { it.isWhitespace() }
    }
}

/**
 * 订阅与规则存储。默认开启并预置 EasyList 订阅，首次在后台下载（需要网络）。
 * 失败保留旧规则。更新在应用启动 / 回到前台且已到期时检查（无 WorkManager 依赖）。
 * 隐身窗口允许下载订阅（不是用户浏览数据）；报告见提交说明。
 */
class AdblockStore(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("luoyue_adblock", Context.MODE_PRIVATE)
    private val dir = File(app.filesDir, "adblock").apply { mkdirs() }

    fun load(): AdblockState {
        val urls = prefs.getString(K_URLS, null)
        val subs = if (urls.isNullOrBlank()) listOf(readSub(defaultEasyList()))
        else urls.split('\n').filter { it.isNotBlank() }.map { raw ->
            val parts = raw.split('\t')
            readSub(
                Subscription(
                    id = parts.getOrElse(0) { java.util.UUID.randomUUID().toString() },
                    url = parts.getOrElse(1) { "" },
                    title = parts.getOrElse(2) { parts.getOrElse(1) { "订阅" } },
                    enabled = parts.getOrElse(3) { "1" } != "0",
                    builtin = parts.getOrElse(4) { "0" } == "1",
                ),
            )
        }
        return AdblockState(
            enabled = prefs.getBoolean(K_ON, true),
            subscriptions = if (subs.none { it.id == AdblockCatalog.EASYLIST_ID || it.url == AdblockCatalog.EASYLIST_URL }) {
                listOf(readSub(defaultEasyList())) + subs
            } else subs,
            userRules = prefs.getString(K_USER, "").orEmpty(),
            allowHosts = prefs.getStringSet(K_ALLOW, emptySet()).orEmpty().toSet(),
            interval = UpdateInterval.fromName(prefs.getString(K_INTERVAL, null)),
            lastCheckAt = prefs.getLong(K_CHECK, 0L).takeIf { it > 0L },
            wifiOnly = prefs.getBoolean(K_WIFI, true),
            todayBlocked = prefs.getInt(K_TODAY_N, 0),
            todayKey = prefs.getString(K_TODAY, "").orEmpty(),
        )
    }

    fun save(state: AdblockState) {
        val urls = state.subscriptions.joinToString("\n") { s ->
            listOf(s.id, s.url, s.title, if (s.enabled) "1" else "0", if (s.builtin) "1" else "0").joinToString("\t")
        }
        prefs.edit()
            .putBoolean(K_ON, state.enabled)
            .putString(K_URLS, urls)
            .putString(K_USER, state.userRules)
            .putStringSet(K_ALLOW, state.allowHosts)
            .putString(K_INTERVAL, state.interval.name)
            .putLong(K_CHECK, state.lastCheckAt ?: 0L)
            .putBoolean(K_WIFI, state.wifiOnly)
            .putInt(K_TODAY_N, state.todayBlocked)
            .putString(K_TODAY, state.todayKey)
            .apply()
        state.subscriptions.forEach { writeMeta(it) }
    }

    fun listFile(id: String): File = File(dir, "$id.txt")

    fun readBody(id: String): String? = listFile(id).takeIf { it.isFile }?.readText()

    fun writeBody(id: String, body: String) { listFile(id).writeText(body) }

    private fun metaFile(id: String) = File(dir, "$id.meta")

    private fun writeMeta(s: Subscription) {
        metaFile(s.id).writeText(
            listOf(
                s.lastUpdated?.toString().orEmpty(),
                s.etag.orEmpty(),
                s.lastModified.orEmpty(),
                s.ruleCount.toString(),
                s.lastError.orEmpty(),
                s.title,
                s.lastAttemptedAt?.toString().orEmpty(),
            ).joinToString("\n"),
        )
    }

    private fun readSub(base: Subscription): Subscription {
        val lines = metaFile(base.id).takeIf { it.isFile }?.readLines().orEmpty()
        return base.copy(
            lastUpdated = lines.getOrNull(0)?.toLongOrNull(),
            etag = lines.getOrNull(1)?.takeIf { it.isNotEmpty() },
            lastModified = lines.getOrNull(2)?.takeIf { it.isNotEmpty() },
            ruleCount = lines.getOrNull(3)?.toIntOrNull() ?: 0,
            lastError = lines.getOrNull(4)?.takeIf { it.isNotEmpty() },
            title = lines.getOrNull(5)?.takeIf { it.isNotEmpty() } ?: base.title,
            lastAttemptedAt = lines.getOrNull(6)?.toLongOrNull(),
        )
    }

    fun isDue(state: AdblockState, now: Long = System.currentTimeMillis()): Boolean {
        val enabled = state.subscriptions.filter { it.enabled }
        if (enabled.isEmpty()) return false
        return enabled.any { isSubDue(it, state.interval, now) }
    }

    /** 首次（从未成功、也从未尝试）立即到期；失败或成功后都按更新间隔再试。 */
    fun isSubDue(sub: Subscription, interval: UpdateInterval, now: Long): Boolean {
        val last = listOfNotNull(sub.lastUpdated, sub.lastAttemptedAt).maxOrNull()
        return last == null || now - last >= interval.millis
    }

    companion object {
        private const val K_ON = "enabled"
        private const val K_URLS = "subscriptions"
        private const val K_USER = "user_rules"
        private const val K_ALLOW = "allow_hosts"
        private const val K_INTERVAL = "interval"
        private const val K_CHECK = "last_check"
        private const val K_WIFI = "wifi_only"
        private const val K_TODAY_N = "today_blocked"
        private const val K_TODAY = "today_key"
    }
}

class AdblockFetcher(
    private val maxBytes: Long = AdblockCatalog.MAX_BYTES,
    private val connect: (String) -> HttpURLConnection = defaultConnect,
) {
    data class Outcome(
        val body: String? = null,
        val notModified: Boolean = false,
        val etag: String? = null,
        val lastModified: String? = null,
        val error: String? = null,
    )

    fun download(url: String, etag: String? = null, lastModified: String? = null): Outcome {
        if (!AdblockCatalog.isValidSubscriptionUrl(url)) return Outcome(error = "只支持 https 订阅地址")
        var conn: HttpURLConnection? = null
        return try {
            conn = connect(url)
            etag?.let { conn.setRequestProperty("If-None-Match", it) }
            lastModified?.let { conn.setRequestProperty("If-Modified-Since", it) }
            val code = conn.responseCode
            if (code == 304) return Outcome(notModified = true, etag = etag, lastModified = lastModified)
            if (code !in 200..299) return Outcome(error = "服务器返回 $code")
            val length = conn.contentLengthLong.takeIf { it >= 0 } ?: conn.contentLength.toLong()
            if (length >= 0 && length > maxBytes) return Outcome(error = "订阅超过 ${maxBytes / (1024 * 1024)}MB")
            val bytes = conn.inputStream.use {
                com.seleneling.browser.util.BoundedReads.readAtMost(it, maxBytes)
            } ?: return Outcome(error = "订阅超过 ${maxBytes / (1024 * 1024)}MB")
            val body = String(bytes, Charsets.UTF_8)
            Outcome(
                body = body,
                etag = conn.getHeaderField("ETag"),
                lastModified = conn.getHeaderField("Last-Modified"),
            )
        } catch (e: Exception) {
            Outcome(error = e.javaClass.simpleName + "：" + (e.message ?: "下载失败"))
        } finally {
            conn?.disconnect()
        }
    }

    companion object {
        val defaultConnect: (String) -> HttpURLConnection = { u ->
            (URL(u).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 20_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "LuoYueBrowser/0.3.9")
                setRequestProperty("Accept", "text/plain,*/*")
            }
        }
    }
}

/**
 * 进程内广告拦截引擎。匹配在调用线程执行（shouldInterceptRequest 本身已在后台线程）。
 */
class AdblockEngine internal constructor(
    private val store: AdblockStore,
    private val fetcher: AdblockFetcher = AdblockFetcher(),
) {
    @Volatile var state: AdblockState = store.load()
        private set
    @Volatile private var matcher: FilterMatcher? = null
    @Volatile var downloading: Boolean = false
        private set
    private var unsavedBlocks = 0

    fun isEnabled(): Boolean = state.enabled

    fun isSiteAllowed(host: String?): Boolean {
        val h = host?.lowercase()?.trimEnd('.') ?: return false
        return state.allowHosts.any { h == it || h.endsWith(".$it") }
    }

    fun setEnabled(on: Boolean) { update { it.copy(enabled = on) } }

    fun setUserRules(text: String) { update { it.copy(userRules = text) }; rebuild() }

    fun setAllowHost(host: String, allow: Boolean) {
        val h = host.lowercase().trimEnd('.')
        if (h.isEmpty()) return
        update { it.copy(allowHosts = if (allow) it.allowHosts + h else it.allowHosts - h) }
    }

    fun setInterval(interval: UpdateInterval) { update { it.copy(interval = interval) } }

    fun setWifiOnly(on: Boolean) { update { it.copy(wifiOnly = on) } }

    fun setSubscriptionEnabled(id: String, on: Boolean) {
        update { it.copy(subscriptions = it.subscriptions.map { s -> if (s.id == id) s.copy(enabled = on) else s }) }
        rebuild()
    }


    fun addSubscription(url: String, title: String? = null): String? {
        if (!AdblockCatalog.isValidSubscriptionUrl(url)) return "只支持 https 订阅地址"
        if (state.subscriptions.any { it.url.equals(url, true) }) return "已经添加过这个订阅"
        val sub = Subscription(id = java.util.UUID.randomUUID().toString(), url = url.trim(), title = title?.trim()?.ifBlank { null } ?: url.substringAfterLast('/').ifBlank { url })
        update { it.copy(subscriptions = it.subscriptions + sub) }
        return null
    }

    fun removeSubscription(id: String): Boolean {
        val sub = state.subscriptions.find { it.id == id } ?: return false
        update { it.copy(subscriptions = it.subscriptions.filterNot { s -> s.id == id }) }
        store.listFile(id).delete()
        File(store.listFile(id).parentFile, "${id}.meta").delete()
        rebuild()
        return true
    }

    fun restoreEasyList(): Boolean {
        if (state.subscriptions.any { it.id == AdblockCatalog.EASYLIST_ID || it.url == AdblockCatalog.EASYLIST_URL }) return false
        update { it.copy(subscriptions = listOf(defaultEasyList()) + it.subscriptions) }
        return true
    }

    fun easylistReady(): Boolean {
        val sub = state.subscriptions.find { it.id == AdblockCatalog.EASYLIST_ID || it.url == AdblockCatalog.EASYLIST_URL }
        if (sub != null && sub.lastUpdated != null) return true
        return !store.readBody(AdblockCatalog.EASYLIST_ID).isNullOrBlank()
    }

    fun noteBlocked(count: Int = 1, now: Long = System.currentTimeMillis()) {
        if (count <= 0) return
        val key = AdblockCatalog.todayKey(now)
        val next = synchronized(this) {
            val n = if (state.todayKey == key) state.todayBlocked + count else count
            state = state.copy(todayBlocked = n, todayKey = key)
            unsavedBlocks += count
            val persist = unsavedBlocks >= 20
            if (persist) unsavedBlocks = 0
            persist to state
        }
        if (next.first) store.save(next.second)
    }

    fun todayBlocked(now: Long = System.currentTimeMillis()): Int {
        val key = AdblockCatalog.todayKey(now)
        return if (state.todayKey == key) state.todayBlocked else 0
    }

    fun shouldBlock(url: String, pageUrl: String?, type: RequestType): MatchResult {
        if (!state.enabled) return MatchResult(false, false, false, null)
        if (isSiteAllowed(FilterMatcher.hostOf(pageUrl))) return MatchResult(false, false, false, null)
        val m = matcher ?: return MatchResult(false, false, false, null)
        return m.shouldBlock(url, pageUrl, type)
    }

    fun hidingCss(pageHost: String?): String {
        if (!state.enabled || isSiteAllowed(pageHost)) return ""
        return matcher?.cosmeticCss(pageHost).orEmpty()
    }

    fun hidingScript(pageHost: String?): String {
        if (!state.enabled || isSiteAllowed(pageHost)) return ""
        return matcher?.hidingScript(pageHost).orEmpty()
    }

    fun hidingCssResult(pageHost: String?): CosmeticCss.Result? {
        if (!state.enabled || isSiteAllowed(pageHost)) return null
        return matcher?.cosmeticCssResult(pageHost)
    }

    fun rebuild() {
        val lists = ArrayList<FilterList>()
        for (s in state.subscriptions) {
            if (!s.enabled) continue
            store.readBody(s.id)?.let { lists += EasyListParser.parse(it) }
        }
        if (state.userRules.isNotBlank()) lists += EasyListParser.parse(state.userRules)
        matcher = if (lists.isEmpty()) null else FilterMatcher(EasyListParser.merge(lists))
    }

    /**
     * 导入后重读磁盘配置与规则文件（单例 state 不会自己感知磁盘变化）。
     * 注意不是 [refresh]：refresh 是联网更新订阅，会重新下载规则并可能覆盖刚导入的规则文件。
     */
    fun reload() {
        state = store.load()
        rebuild()
    }

    fun checkUpdatesIfDue(scope: CoroutineScope, now: Long = System.currentTimeMillis(), force: Boolean = false, onWifi: Boolean = true) {
        if (!force && state.wifiOnly && !onWifi) return
        if (!force && !store.isDue(state, now)) return
        scope.launch { refresh(now, force) }
    }

    suspend fun refresh(now: Long = System.currentTimeMillis(), force: Boolean = false): AdblockState = withContext(Dispatchers.IO) {
        downloading = true
        try {
        var next = state.copy(lastCheckAt = now)
        val updated = next.subscriptions.map { sub ->
            if (!sub.enabled) return@map sub
            if (!force && !store.isSubDue(sub, next.interval, now)) return@map sub
            val out = fetcher.download(sub.url, sub.etag, sub.lastModified)
            when {
                out.notModified -> sub.copy(lastError = null, lastUpdated = now, lastAttemptedAt = now)
                out.body != null -> {
                    val parsed = EasyListParser.parse(out.body)
                    store.writeBody(sub.id, out.body)
                    sub.copy(
                        lastUpdated = now,
                        lastAttemptedAt = now,
                        etag = out.etag ?: sub.etag,
                        lastModified = out.lastModified ?: sub.lastModified,
                        ruleCount = parsed.stats.parsedNetwork + parsed.stats.parsedCosmetic,
                        lastError = null,
                        title = titleFrom(out.body) ?: sub.title,
                    )
                }
                else -> sub.copy(lastError = out.error ?: "下载失败", lastAttemptedAt = now) // 保留旧规则
            }
        }
        next = next.copy(subscriptions = updated)
        state = next
        store.save(next)
        rebuild()
        next
        } finally {
            downloading = false
        }
    }

    private fun update(t: (AdblockState) -> AdblockState) {
        state = t(state)
        store.save(state)
    }

    private fun titleFrom(body: String): String? =
        body.lineSequence().map { it.trim() }.firstOrNull { it.startsWith("! Title:", true) }
            ?.substringAfter(':')?.trim()?.takeIf { it.isNotEmpty() }

    companion object {
        @Volatile private var instance: AdblockEngine? = null
        private val loadExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
            Thread(r, "adblock-load").apply { isDaemon = true }
        }

        fun get(context: Context): AdblockEngine = instance ?: synchronized(this) {
            instance ?: AdblockEngine(AdblockStore(context)).also {
                instance = it
                // 不在调用线程（含主线程 onCreate / 组合）上解析订阅。
                loadExecutor.execute { runCatching { it.rebuild() } }
            }
        }
        internal fun resetForTests() { instance = null }
    }
}
