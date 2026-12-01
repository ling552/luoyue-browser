package com.seleneling.browser.settings

import android.content.Context
import android.content.SharedPreferences
import com.seleneling.browser.tab.RestorePolicy
import com.seleneling.browser.ui.theme.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 0.3.8 搜索引擎目录。枚举名（BING / GOOGLE / …）保持与既有设置键兼容；
 * [label] 按设计稿用中文简称（必应、谷歌）。自定义引擎不进快捷切换列表。
 */
enum class SearchEngine(
    val label: String,
    val template: String,
    val homepage: String = "",
    val suggestTemplate: String? = null,
) {
    BAIDU("百度", "https://www.baidu.com/s?wd=%s", "https://www.baidu.com/", "https://suggestion.baidu.com/su?wd=%s&ie=utf-8&action=opensearch"),
    BING("必应", "https://www.bing.com/search?q=%s", "https://www.bing.com/", "https://www.bing.com/osjson.aspx?query=%s"),
    GOOGLE("谷歌", "https://www.google.com/search?q=%s", "https://www.google.com/", "https://suggestqueries.google.com/complete/search?client=firefox&q=%s"),
    SOGOU("搜狗", "https://www.sogou.com/web?query=%s", "https://www.sogou.com/", "https://www.sogou.com/suggnew/ajajjson?type=web&key=%s"),
    SO360("360", "https://www.so.com/s?q=%s", "https://www.so.com/", "https://sug.so.360.cn/suggest?encodein=utf-8&encodeout=utf-8&format=json&word=%s"),
    QUARK("夸克", "https://quark.sm.cn/s?q=%s", "https://quark.sm.cn/", "https://sugs.m.sm.cn/web?t=w&q=%s"),
    DUCKDUCKGO("DuckDuckGo", "https://duckduckgo.com/?q=%s", "https://duckduckgo.com/", "https://duckduckgo.com/ac/?q=%s&type=list"),
    YANDEX("Yandex", "https://yandex.com/search/?text=%s", "https://yandex.com/", "https://suggest.yandex.com/suggest-ff.cgi?part=%s"),
    BRAVE("Brave", "https://search.brave.com/search?q=%s", "https://search.brave.com/", "https://search.brave.com/api/suggest?q=%s"),
    STARTPAGE("Startpage", "https://www.startpage.com/sp/search?query=%s", "https://www.startpage.com/", "https://www.startpage.com/suggestions?q=%s&segment=startpage.anony"),
    ECOSIA("Ecosia", "https://www.ecosia.org/search?q=%s", "https://www.ecosia.org/", "https://ac.ecosia.org/autocomplete?q=%s"),
    YAHOO("Yahoo", "https://search.yahoo.com/search?p=%s", "https://search.yahoo.com/", "https://search.yahoo.com/sugg/gossip/gossip-us-ura/?output=sd1&command=%s"),
    CUSTOM("自定义", "", "", null);

    val quickSwitchable: Boolean get() = this != CUSTOM

    fun suggestUrl(query: String): String? {
        val t = suggestTemplate ?: return null
        if (!t.startsWith("https://", true)) return null
        val q = java.net.URLEncoder.encode(query, "UTF-8").replace("+", "%20")
        return t.replace("%s", q)
    }

    fun homepageOf(customTemplate: String = ""): String {
        if (this != CUSTOM) return homepage
        return CustomSearchTemplate.homepageOf(customTemplate)
    }

    companion object {
        /** 所有缺省 / 回落统一用必应。 */
        val FALLBACK: SearchEngine = BING
    }
}

/** 自定义搜索模板：必须是 http(s)、有主机名、且含 %s。读写盘共用同一套校验。
 * 主机名用手写解析 authority（不依赖 URI.host），以接受下划线和中文 / IDN 域名；首页保留端口。 */
object CustomSearchTemplate {
    fun isValid(raw: String): Boolean = parse(raw) != null

    fun homepageOf(raw: String): String {
        val p = parse(raw) ?: return ""
        val host = if (':' in p.host) "[${p.host}]" else p.host
        val port = p.port?.let { ":$it" } ?: ""
        return "${p.scheme}://$host$port/"
    }

    internal data class Parsed(val scheme: String, val host: String, val port: Int?)

    /**
     * 严格解析（不依赖 URI.host）：
     * - 只接受 http / https，整串不得含反斜杠，也不得含 Cc / Cf / Zs / Zl / Zp（含 NBSP、ZWSP）；
     * - `%s` 必须出现，且不能落在 authority（`//` 之后到第一个 `/` `?` `#` 之前）里；
     * - authority 按最后一个 `@` 拆 userinfo；主机名只允许字母（含 IDN / Unicode）、数字、`-` `_` `.`；
     * - IPv6 只能写在方括号里（十六进制、冒号、点）；未加括号时多于一个冒号一律无效（`a.com:8080:9`）；
     * - 端口只能是 1–65535 的 ASCII 数字。
     */
    internal fun parse(raw: String): Parsed? {
        val t = raw.trim { it.code == 0x20 || it.code == 0x09 || it.code == 0x0A || it.code == 0x0D }
        if (hasForbiddenTemplateChar(t)) return null
        if (!t.contains("%s")) return null
        val se = t.indexOf("://")
        if (se <= 0) return null
        val scheme = t.substring(0, se).lowercase()
        if (scheme != "http" && scheme != "https") return null
        val after = t.substring(se + 3)
        val authEnd = after.indexOfFirst { it == '/' || it == '?' || it == '#' }
        val authority = if (authEnd < 0) after else after.substring(0, authEnd)
        if (authority.contains("%s")) return null
        val hostPort = authority.substringAfterLast('@')
        if (hostPort.isEmpty()) return null
        val host: String
        val port: Int?
        if (hostPort.startsWith("[")) {
            val end = hostPort.indexOf(']')
            if (end <= 1) return null
            host = hostPort.substring(1, end)
            if (!host.contains(':') || host.any { !(it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' || it == ':' || it == '.') }) return null
            val rest = hostPort.substring(end + 1)
            port = when {
                rest.isEmpty() -> null
                rest.startsWith(":") -> parsePort(rest.substring(1)) ?: return null
                else -> return null
            }
        } else {
            val colons = hostPort.count { it == ':' }
            if (colons > 1) return null
            if (colons == 1) {
                host = hostPort.substringBefore(':')
                port = parsePort(hostPort.substringAfter(':')) ?: return null
            } else {
                host = hostPort
                port = null
            }
            if (host.isEmpty() || host.startsWith(".")) return null
            val names = if (host.endsWith(".")) host.dropLast(1) else host
            if (names.isEmpty() || names.endsWith(".") || names.contains("..")) return null
            for (label in names.split('.')) {
                if (label.isEmpty() || label.startsWith("-") || label.endsWith("-")) return null
            }
            if (host.any { !(it.isLetter() || it in '0'..'9' || it == '-' || it == '_' || it == '.') }) return null
            if (host.any { it.code > 127 }) {
                runCatching { java.net.IDN.toASCII(host) }.getOrNull() ?: return null
            }
        }
        return Parsed(scheme, host, port)
    }

    private fun hasForbiddenTemplateChar(t: String): Boolean {
        var i = 0
        while (i < t.length) {
            val cp = t.codePointAt(i)
            if (cp == 0x5C) return true // backslash
            // trim 之后，中间残留的空格 / TAB / LF / CR，以及任何 Zs / Cc / Cf 等，一律拒绝。
            if (cp <= 0xFFFF && cp.toChar().isWhitespace()) return true
            val ty = Character.getType(cp)
            if (ty == Character.CONTROL.toInt() || ty == Character.FORMAT.toInt() ||
                ty == Character.SPACE_SEPARATOR.toInt() || ty == Character.LINE_SEPARATOR.toInt() ||
                ty == Character.PARAGRAPH_SEPARATOR.toInt() || ty == Character.SURROGATE.toInt()
            ) return true
            i += Character.charCount(cp)
        }
        return false
    }

    private fun parsePort(s: String): Int? {
        if (s.isEmpty() || s.length > 5 || s.any { it !in '0'..'9' }) return null
        val n = s.toInt()
        return if (n in 1..65535) n else null
    }
}

enum class DesktopModePolicy(val label: String) {
    /** 默认手机版，由菜单「电脑模式」按当前标签切换。 */
    PER_SITE("按站点"),
    ALWAYS("始终电脑版"),
}

enum class HomePageMode(val label: String) {
    FAVORITES("收藏主页"),
    BLANK("空白页"),
    CUSTOM("自定义网址"),
}

/** 0.2.9 起默认顶部（零的要求）；底部仍可选。设置里按声明顺序列出。 */
enum class ToolbarPosition(val label: String) { TOP("顶部"), BOTTOM("底部") }

/**
 * 「灵动工具栏」收起态胶囊的水平位置（只在灵动工具栏开启时有效）。
 *  - FOLLOW_CAMERA：跟随前置摄像头——居中挖孔时一整条胶囊把摄像头包在正中，左域名右路径；
 *    没有挖孔或挖孔不在中间时，一条居中药丸，中间细竖分隔线（设计稿 22 / 22b）。
 *  - LEFT / RIGHT：靠左/靠右的单个胶囊；碰到摄像头时自动挪到摄像头旁边。
 */
enum class IslandPosition(val label: String) {
    FOLLOW_CAMERA("跟随摄像头"),
    LEFT("偏左"),
    RIGHT("偏右"),
}

/**
 * 灵动工具栏的精确位置微调（dp）。null = 自动：
 *  - [offsetX] / [offsetY]：在自动位置（对齐摄像头中心 / 无挖孔时屏幕居中贴顶）基础上的偏移，自动 = 0。
 *  - [gap]：胶囊正中给摄像头留的空白宽度；自动 = 挖孔宽 + 两侧各 [IslandTuning.AUTO_GAP_PAD_DP]，无挖孔 = 0（显示细竖分隔线）。
 */
data class IslandTuning(val offsetX: Int = 0, val offsetY: Int = 0, val gap: Int? = null, val height: Int? = null) {
    val isAuto: Boolean get() = offsetX == 0 && offsetY == 0 && gap == null && height == null

    companion object {
        val AUTO = IslandTuning()
        val OFFSET_X_RANGE = -80..80
        /** 0.3.0 起下限放宽到 40dp：胶囊可以整体下移，离开屏幕顶边的系统下拉区。 */
        val OFFSET_Y_RANGE = -12..40
        val GAP_RANGE = 0..80
        /** 胶囊高度（dp，设计稿 29）：null = 标准 [IslandHeights.DEFAULT]；自定义 28–44，实际不低于挖孔直径 + 8dp。 */
        val HEIGHT_RANGE = IslandHeights.RANGE
        const val AUTO_GAP_PAD_DP = 5f
    }
}

/**
 * 位置微调页（设计稿 24b）的编辑草稿：拖滑块 / 点 ±1dp 只改草稿（顶部真药丸跟着草稿实时变），
 * 「保存」才写回设置；「取消」丢弃改动、回到进入前的值；「恢复自动对准」把草稿设为自动（仍需保存）。
 */
class IslandTuningDraft(val original: IslandTuning) {
    var value: IslandTuning = original
        private set
    val changed: Boolean get() = value != original

    fun update(f: (IslandTuning) -> IslandTuning) { value = clamp(f(value)) }
    fun restoreAuto() { value = IslandTuning.AUTO }

    private var dragBase: IslandTuning? = null

    /** 开始直接拖动药丸：记下起点。 */
    fun beginDrag() { dragBase = value }

    /**
     * 拖动中：[totalDxDp] / [totalDyDp] 是从开始拖动起的累计位移（dp）。
     * 偏移 = 起点 + 位移，按 dp 四舍五入（.5 向上）并限制在范围内；中间留空不变。
     */
    fun dragTo(totalDxDp: Float, totalDyDp: Float) {
        val base = dragBase ?: value.also { dragBase = it }
        update { it.copy(offsetX = base.offsetX + Math.round(totalDxDp), offsetY = base.offsetY + Math.round(totalDyDp)) }
    }

    fun endDrag() { dragBase = null }
    /** 取消：丢弃改动，返回进入前的值（调用方据此恢复并退出）。 */
    fun cancel(): IslandTuning { value = original; dragBase = null; return original }
    /** 保存：返回要持久化的值。 */
    fun save(): IslandTuning = value

    private fun clamp(t: IslandTuning) = IslandTuning(
        offsetX = t.offsetX.coerceIn(IslandTuning.OFFSET_X_RANGE),
        offsetY = t.offsetY.coerceIn(IslandTuning.OFFSET_Y_RANGE),
        gap = t.gap?.coerceIn(IslandTuning.GAP_RANGE),
        height = t.height?.coerceIn(IslandTuning.HEIGHT_RANGE),
    )
}

/** 设计稿 29「灵动工具栏高度」的四档。[dp] = null 表示自定义（滑块 28–44dp）。 */
enum class IslandHeightPreset(val label: String, val dp: Int?) {
    COMPACT("紧凑", 30),
    STANDARD("标准", 34),
    LOOSE("宽松", 38),
    CUSTOM("自定义", null),
}

object IslandHeights {
    const val DEFAULT = 34
    val RANGE = 28..44
    /** 胶囊至少比挖孔（摄像头）直径高这么多。 */
    const val CAMERA_MARGIN_DP = 8f

    /** 用户选的高度（null = 标准）。 */
    fun chosen(height: Int?): Int = (height ?: DEFAULT).coerceIn(RANGE)

    /** 实际高度（dp）：不低于挖孔直径 + 8dp，不足时自动抬到最小值。 */
    fun effective(height: Int?, cameraDiameterDp: Float?): Float =
        maxOf(chosen(height).toFloat(), (cameraDiameterDp ?: 0f) + if (cameraDiameterDp != null) CAMERA_MARGIN_DP else 0f)

    /** 当前值对应哪一档；不是 30/34/38 的就是自定义。 */
    fun presetOf(height: Int?): IslandHeightPreset {
        val h = chosen(height)
        return IslandHeightPreset.entries.firstOrNull { it.dp == h } ?: IslandHeightPreset.CUSTOM
    }

    /** 字号随高度：≤31dp 用 12sp，≥32dp 用 13sp。 */
    /** 预设在本机是否可用：低于硬件最低值（宽刘海 / 挖孔 + 8dp）的预设不可选；「自定义」总可用。 */
    fun presetAvailable(p: IslandHeightPreset, cameraMinDp: Int): Boolean = p.dp == null || p.dp >= cameraMinDp

    /** 滑块值：限制在 28–44dp，并夹到本机最低值（最低值超过 44 时停在 44，实际高度仍按最低值）。 */
    fun sliderValue(value: Int, cameraMinDp: Int): Int = value.coerceIn(RANGE).coerceAtLeast(cameraMinDp.coerceAtMost(RANGE.last))

    fun fontSp(effectiveDp: Float): Int = if (effectiveDp < 31.5f) 12 else 13

    fun label(height: Int?): String {
        val p = presetOf(height)
        return "${p.label} ${chosen(height)} dp"
    }
}

/** 灵动工具栏（收起胶囊 + 展开条）的配色。默认跟随主题：浅色主题浅色胶囊，深色主题深色胶囊，玻璃开启时是玻璃。 */
enum class IslandStyle(val label: String) {
    FOLLOW_THEME("跟随主题"),
    LIGHT("浅色"),
    DARK("深色"),
}

/**
 * 设置里「工具栏位置」的选项（由 [BrowserSettings.toolbarPosition] + [BrowserSettings.dynamicToolbar] 两个字段推出）。
 *  - TOP：顶部紧凑工具栏（滚动时 0.2.6 的迷你胶囊收起）。
 *  - BOTTOM：底部胶囊。
 *  - DYNAMIC：顶部 + 浏览网页时收成灵动工具栏、隐藏状态栏。
 */
enum class ToolbarChoice(val label: String, val caption: String) {
    TOP("顶部", "紧凑工具栏固定在顶部。"),
    BOTTOM("底部", "传统 Safari 式底部胶囊。"),
    DYNAMIC("灵动工具栏", "浏览时收成顶部悬浮胶囊，避开摄像头。"),
}

object ToolbarChoices {
    /**
     * 「工具栏位置」页列出的选项（数据驱动）。
     * 设计稿 24 / Sunny 终稿 = 方案 A：`listOf(TOP, BOTTOM)`（顶部默认）+ 顶部时单独开关「浏览网页时收成灵动工具栏」。
     * 改成 `listOf(TOP, BOTTOM, DYNAMIC)` 即方案 B（三选一），其余代码不用动。
     */
    val OPTIONS: List<ToolbarChoice> = listOf(ToolbarChoice.TOP, ToolbarChoice.BOTTOM)

    /** 三选一模型（灵动工具栏是独立选项）还是开关模型。 */
    val dynamicIsOption: Boolean get() = ToolbarChoice.DYNAMIC in OPTIONS

    /** 设计稿 24 底部说明。 */
    const val FOOTNOTE = "灵动工具栏会隐藏系统状态栏，避免和摄像头区域抢位置。无挖孔机型则退化为一条普通悬浮胶囊。"
}

/**
 * 浏览器偏好（SharedPreferences 持久化，StateFlow 对外）。
 * 注意：隐身窗口在独立进程 `:incognito`，只在启动时读取一次，不会实时同步主进程的修改。
 */
data class BrowserSettings(
    val searchEngine: SearchEngine = SearchEngine.FALLBACK,
    val customSearchTemplate: String = "",
    /** 0.3.8：快捷切换引擎（有序、不含自定义）。缺省为出厂默认，读盘时做迁移。 */
    val quickSwitchEngines: List<SearchEngine> = com.seleneling.browser.search.QuickSwitch.defaultListFor(SearchEngine.FALLBACK),
    /** 0.3.8：联网搜索联想。默认开。 */
    val onlineSuggestions: Boolean = true,
    val homePageMode: HomePageMode = HomePageMode.FAVORITES,
    val customHomeUrl: String = "",
    val desktopModePolicy: DesktopModePolicy = DesktopModePolicy.PER_SITE,
    val blockTrackers: Boolean = true,
    val incognitoBlockThirdPartyCookies: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.LIGHT,
    val toolbarPosition: ToolbarPosition = ToolbarPosition.TOP,
    /** 工具栏在顶部时，浏览网页收成「灵动工具栏」。零的要求：默认开。 */
    val dynamicToolbar: Boolean = true,
    val islandPosition: IslandPosition = IslandPosition.FOLLOW_CAMERA,
    val islandStyle: IslandStyle = IslandStyle.FOLLOW_THEME,
    /** 0.3.20：灵动工具栏展开后无操作自动收回的时长（秒；0 = 永不）。默认 5 秒。 */
    val islandAutoCollapseSeconds: Int = 5,
    /** 灵动工具栏位置微调（设置 · 灵动工具栏微调）；默认全自动、对齐挖孔中心。 */
    val islandTuning: IslandTuning = IslandTuning.AUTO,
    /** 脚本总开关；隐身中默认不运行（IncognitoPolicy.shouldRunUserScripts）。 */
    val allowUserScripts: Boolean = true,
    /** 0.3.12：脚本跨域授权（GM_xmlhttpRequest @connect）默认开启。 */
    val scriptCrossOriginDefaultAllow: Boolean = true,
    val runScriptsInIncognito: Boolean = false,
    val liquidGlass: Boolean = false,
    val visualEffects: Boolean = true,
    /** 关闭了「站点防护」的主机名（菜单里按站点关闭）。 */
    val protectionExemptHosts: Set<String> = emptySet(),
    /** 0.3.0 菜单「夜间模式」：网页内容强制深色（所有标签）。 */
    val nightMode: Boolean = false,
    /** 0.3.0 菜单「无图模式」：不加载网页图片（所有标签）。 */
    val noImages: Boolean = false,
    /** 0.3.0 菜单「文字大小」：网页文字缩放百分比（WebSettings.textZoom）。 */
    val textZoom: Int = TextZoom.DEFAULT,
    /** 0.3.4：启动时恢复上次的普通标签。默认询问。0.3.3 行为相当于 OPEN。 */
    val restorePolicy: RestorePolicy = RestorePolicy.ASK,
    /** 0.3.5：灵动胶囊手势映射（SharedPreferences，与其它设置同一套存储）。 */
    val capsuleGestures: CapsuleGestureMap = CapsuleGestureMap.DEFAULT,
    /** 0.3.7 密码保险箱「使用指纹解锁」；设备没录指纹时界面禁用并按锁屏密码处理。 */
    val vaultFingerprint: Boolean = true,
    /** 0.3.7 密码保险箱「登录后询问是否保存」。 */
    val askSavePasswords: Boolean = true,
    /** 0.3.9：禁用 WebRTC。默认关。 */
    val blockWebRtc: Boolean = false,
    /** 0.3.9：关闭标签时提示撤销。默认开。 */
    val promptUndoOnCloseTab: Boolean = true,
    /** 0.3.9：自定义下载目录（SAF tree URI）；空 = 系统/默认下载位置。 */
    val downloadTreeUri: String = "",
    /** 自定义目录失效后是否已经提示过一次。 */
    val downloadTreeInvalidNotified: Boolean = false,
    /** 0.3.9：下载完成后提醒（通知 + 底部提示）。默认开。 */
    val notifyOnDownloadComplete: Boolean = true,
    /** 0.3.11：主页落月图标圆角 0–50%，默认 24%。 */
    val homeLogoCornerPercent: Int = com.seleneling.browser.ui.home.HomeIconShape.DEFAULT_LOGO,
    /** 0.3.11：主页收藏图标圆角 0–50%，默认 24%。 */
    val homeFavoriteCornerPercent: Int = com.seleneling.browser.ui.home.HomeIconShape.DEFAULT_FAVORITE,
) {
    /** 返回 `%s` 模板；自定义模板无效时回落 Bing。 */
    fun searchTemplate(): String = when {
        searchEngine != SearchEngine.CUSTOM -> searchEngine.template
        CustomSearchTemplate.isValid(customSearchTemplate) -> customSearchTemplate.trim()
        else -> SearchEngine.FALLBACK.template
    }

    /** 更换默认引擎：新默认置顶且固定勾选，超出格子的从末尾去掉。 */
    fun withDefaultEngine(engine: SearchEngine): BrowserSettings =
        copy(searchEngine = engine, quickSwitchEngines = com.seleneling.browser.search.QuickSwitch.promoteDefault(quickSwitchEngines, engine))

    /**
     * 快捷切换引擎：新默认与旧默认在存储列表里互换位置（QuickSwitch.switchTo），
     * 不是置顶；当前引擎是自定义时只改默认、不互换。
     */
    fun withQuickEngine(engine: SearchEngine): BrowserSettings =
        copy(searchEngine = engine, quickSwitchEngines = com.seleneling.browser.search.QuickSwitch.switchTo(quickSwitchEngines, searchEngine, engine))

    /** 设置里显示/选中的工具栏选项。 */
    val toolbarChoice: ToolbarChoice
        get() = when {
            toolbarPosition == ToolbarPosition.BOTTOM -> ToolbarChoice.BOTTOM
            dynamicToolbar && ToolbarChoices.dynamicIsOption -> ToolbarChoice.DYNAMIC
            else -> ToolbarChoice.TOP
        }

    /** 灵动工具栏是否生效（工具栏在顶部且开启）。 */
    val dynamicToolbarActive: Boolean get() = toolbarPosition == ToolbarPosition.TOP && dynamicToolbar

    fun withToolbarChoice(choice: ToolbarChoice): BrowserSettings = when (choice) {
        ToolbarChoice.BOTTOM -> copy(toolbarPosition = ToolbarPosition.BOTTOM)
        // 开关模型下选「顶部」不改灵动开关；三选一模型下「顶部」= 关灵动
        ToolbarChoice.TOP -> copy(toolbarPosition = ToolbarPosition.TOP, dynamicToolbar = if (ToolbarChoices.dynamicIsOption) false else dynamicToolbar)
        ToolbarChoice.DYNAMIC -> copy(toolbarPosition = ToolbarPosition.TOP, dynamicToolbar = true)
    }

    fun searchEngineLabel(): String =
        if (searchEngine == SearchEngine.CUSTOM) "自定义" else searchEngine.label

    /** 主页设置的显示文字。 */
    fun homePageLabel(): String =
        if (homePageMode == HomePageMode.CUSTOM && customHomeUrl.isNotBlank()) customHomeUrl.substringAfter("://").trimEnd('/') else homePageMode.label

    /** 新标签页要打开的网址；null 表示显示本地主页（收藏或空白）。 */
    fun newTabUrl(): String? =
        if (homePageMode == HomePageMode.CUSTOM && customHomeUrl.startsWith("http")) customHomeUrl else null

    fun scriptsAllowed(isIncognito: Boolean): Boolean =
        allowUserScripts && (!isIncognito || com.seleneling.browser.incognito.IncognitoPolicy.shouldRunUserScripts(runScriptsInIncognito))

    fun isProtectionActive(host: String?): Boolean =
        blockTrackers && (host == null || host.lowercase() !in protectionExemptHosts)
}

/** 菜单「文字大小」：50%–200%，步进 10%，默认 100%。 */
object TextZoom {
    const val DEFAULT = 100
    const val MIN = 50
    const val MAX = 200
    const val STEP = 10
    fun clamp(v: Int): Int = (Math.round(v / STEP.toFloat()) * STEP).coerceIn(MIN, MAX)
}

class SettingsStore private constructor(private val prefs: SharedPreferences) {
    private val _state = MutableStateFlow(read())
    val state: StateFlow<BrowserSettings> = _state.asStateFlow()
    val current: BrowserSettings get() = _state.value

    fun update(transform: (BrowserSettings) -> BrowserSettings) {
        val raw = transform(_state.value)
        val next = raw.copy(
            homeLogoCornerPercent = com.seleneling.browser.ui.home.HomeIconShape.clamp(raw.homeLogoCornerPercent),
            homeFavoriteCornerPercent = com.seleneling.browser.ui.home.HomeIconShape.clamp(raw.homeFavoriteCornerPercent),
        )
        _state.value = next
        write(next)
    }

    /** 0.3.16：导入备份后重读磁盘设置（直接写 prefs 不会经过 [update]）。 */
    fun reload() {
        _state.value = read()
    }

    fun setLiquidGlass(on: Boolean) = update { it.copy(liquidGlass = on) }

    fun setSiteProtection(host: String, on: Boolean) = update {
        val h = host.lowercase()
        it.copy(protectionExemptHosts = if (on) it.protectionExemptHosts - h else it.protectionExemptHosts + h)
    }

    private fun read(): BrowserSettings {
        val custom = prefs.getString(K_CUSTOM_ENGINE, "").orEmpty().trim()
            .takeIf { CustomSearchTemplate.isValid(it) }.orEmpty()
        var engine = enumOr(prefs.getString(K_ENGINE, null), SearchEngine.FALLBACK)
        if (engine == SearchEngine.CUSTOM && custom.isEmpty()) engine = SearchEngine.FALLBACK
        return BrowserSettings(
        searchEngine = engine,
        customSearchTemplate = custom,
        quickSwitchEngines = com.seleneling.browser.search.QuickSwitch.migrate(
            stored = if (prefs.contains(K_QUICK_SWITCH)) prefs.getString(K_QUICK_SWITCH, null) else null,
            defaultEngine = engine,
        ),
        onlineSuggestions = prefs.getBoolean(K_ONLINE_SUGGEST, true),
        desktopModePolicy = enumOr(prefs.getString(K_DESKTOP, null), DesktopModePolicy.PER_SITE),
        blockTrackers = prefs.getBoolean(K_BLOCK, true),
        incognitoBlockThirdPartyCookies = prefs.getBoolean(K_INCOG_COOKIE, true),
        liquidGlass = prefs.getBoolean(K_GLASS, false),
        visualEffects = prefs.getBoolean(K_VISUAL, true),
        homePageMode = enumOr(prefs.getString(K_HOME, null), HomePageMode.FAVORITES),
        customHomeUrl = prefs.getString(K_HOME_URL, "").orEmpty(),
        themeMode = enumOr(prefs.getString(K_THEME, null), ThemeMode.LIGHT),
        toolbarPosition = enumOr(prefs.getString(K_TOOLBAR, null), ToolbarPosition.TOP),
        dynamicToolbar = prefs.getBoolean(K_DYNAMIC, true),
        islandPosition = enumOr(prefs.getString(K_ISLAND, null), IslandPosition.FOLLOW_CAMERA),
        islandStyle = enumOr(prefs.getString(K_ISLAND_STYLE, null), IslandStyle.FOLLOW_THEME),
        islandAutoCollapseSeconds = prefs.getInt(K_ISLAND_AUTO_COLLAPSE, 5).coerceIn(0, 30),
        islandTuning = IslandTuning(
            offsetX = prefs.getInt(K_ISLAND_DX, 0).coerceIn(IslandTuning.OFFSET_X_RANGE),
            offsetY = prefs.getInt(K_ISLAND_DY, 0).coerceIn(IslandTuning.OFFSET_Y_RANGE),
            gap = prefs.getInt(K_ISLAND_GAP, -1).takeIf { it >= 0 }?.coerceIn(IslandTuning.GAP_RANGE),
            height = prefs.getInt(K_ISLAND_H, -1).takeIf { it > 0 }?.coerceIn(IslandTuning.HEIGHT_RANGE),
        ),
        allowUserScripts = prefs.getBoolean(K_SCRIPTS, true),
        scriptCrossOriginDefaultAllow = prefs.getBoolean(K_SCRIPT_CORS_DEFAULT, true),
        runScriptsInIncognito = prefs.getBoolean(K_SCRIPTS_INCOG, false),
        protectionExemptHosts = prefs.getStringSet(K_EXEMPT, emptySet()).orEmpty().toSet(),
        nightMode = prefs.getBoolean(K_NIGHT, false),
        noImages = prefs.getBoolean(K_NO_IMAGES, false),
        textZoom = TextZoom.clamp(prefs.getInt(K_TEXT_ZOOM, TextZoom.DEFAULT)),
        restorePolicy = enumOr(prefs.getString(K_RESTORE, null), RestorePolicy.ASK),
        capsuleGestures = CapsuleGestureMap.fromNames(
            prefs.getString(K_GESTURE_LEFT, null),
            prefs.getString(K_GESTURE_RIGHT, null),
            prefs.getString(K_GESTURE_DOWN, null),
            prefs.getString(K_GESTURE_DOUBLE, null),
        ),
        vaultFingerprint = prefs.getBoolean(K_VAULT_FP, true),
        askSavePasswords = prefs.getBoolean(K_ASK_SAVE_PW, true),
        blockWebRtc = prefs.getBoolean(K_WEBRTC, false),
        promptUndoOnCloseTab = prefs.getBoolean(K_UNDO_CLOSE, true),
        downloadTreeUri = prefs.getString(K_DL_TREE, "").orEmpty(),
        downloadTreeInvalidNotified = prefs.getBoolean(K_DL_TREE_NOTIFIED, false),
        notifyOnDownloadComplete = prefs.getBoolean(K_DL_NOTIFY, true),
        homeLogoCornerPercent = com.seleneling.browser.ui.home.HomeIconShape.clamp(
            prefs.getInt(K_HOME_LOGO, com.seleneling.browser.ui.home.HomeIconShape.DEFAULT_LOGO),
        ),
        homeFavoriteCornerPercent = com.seleneling.browser.ui.home.HomeIconShape.clamp(
            prefs.getInt(K_HOME_FAV, com.seleneling.browser.ui.home.HomeIconShape.DEFAULT_FAVORITE),
        ),
    )
    }

    private fun write(s: BrowserSettings) {
        prefs.edit()
            .putString(K_ENGINE, s.searchEngine.name)
            .putString(K_CUSTOM_ENGINE, s.customSearchTemplate)
            .putString(K_QUICK_SWITCH, com.seleneling.browser.search.QuickSwitch.serialize(s.quickSwitchEngines, s.searchEngine))
            .putBoolean(K_ONLINE_SUGGEST, s.onlineSuggestions)
            .putString(K_DESKTOP, s.desktopModePolicy.name)
            .putBoolean(K_BLOCK, s.blockTrackers)
            .putBoolean(K_INCOG_COOKIE, s.incognitoBlockThirdPartyCookies)
            .putBoolean(K_GLASS, s.liquidGlass)
            .putBoolean(K_VISUAL, s.visualEffects)
            .putString(K_HOME, s.homePageMode.name)
            .putString(K_HOME_URL, s.customHomeUrl)
            .putString(K_THEME, s.themeMode.name)
            .putString(K_TOOLBAR, s.toolbarPosition.name)
            .putBoolean(K_DYNAMIC, s.dynamicToolbar)
            .putString(K_ISLAND, s.islandPosition.name)
            .putString(K_ISLAND_STYLE, s.islandStyle.name)
            .putInt(K_ISLAND_AUTO_COLLAPSE, s.islandAutoCollapseSeconds)
            .putInt(K_ISLAND_DX, s.islandTuning.offsetX)
            .putInt(K_ISLAND_DY, s.islandTuning.offsetY)
            .putInt(K_ISLAND_GAP, s.islandTuning.gap ?: -1)
            .putInt(K_ISLAND_H, s.islandTuning.height ?: -1)
            .putBoolean(K_SCRIPTS, s.allowUserScripts)
            .putBoolean(K_SCRIPT_CORS_DEFAULT, s.scriptCrossOriginDefaultAllow)
            .putBoolean(K_SCRIPTS_INCOG, s.runScriptsInIncognito)
            .putStringSet(K_EXEMPT, s.protectionExemptHosts)
            .putBoolean(K_NIGHT, s.nightMode)
            .putBoolean(K_NO_IMAGES, s.noImages)
            .putInt(K_TEXT_ZOOM, s.textZoom)
            .putString(K_RESTORE, s.restorePolicy.name)
            .putString(K_GESTURE_LEFT, s.capsuleGestures.left.name)
            .putString(K_GESTURE_RIGHT, s.capsuleGestures.right.name)
            .putString(K_GESTURE_DOWN, s.capsuleGestures.down.name)
            .putString(K_GESTURE_DOUBLE, s.capsuleGestures.doubleTap.name)
            .putBoolean(K_VAULT_FP, s.vaultFingerprint)
            .putBoolean(K_ASK_SAVE_PW, s.askSavePasswords)
            .putBoolean(K_WEBRTC, s.blockWebRtc)
            .putBoolean(K_UNDO_CLOSE, s.promptUndoOnCloseTab)
            .putString(K_DL_TREE, s.downloadTreeUri)
            .putBoolean(K_DL_TREE_NOTIFIED, s.downloadTreeInvalidNotified)
            .putBoolean(K_DL_NOTIFY, s.notifyOnDownloadComplete)
            .putInt(K_HOME_LOGO, com.seleneling.browser.ui.home.HomeIconShape.clamp(s.homeLogoCornerPercent))
            .putInt(K_HOME_FAV, com.seleneling.browser.ui.home.HomeIconShape.clamp(s.homeFavoriteCornerPercent))
            .apply()
    }

    private inline fun <reified E : Enum<E>> enumOr(raw: String?, fallback: E): E =
        raw?.let { name -> enumValues<E>().firstOrNull { it.name == name } } ?: fallback

    companion object {
        private const val K_ENGINE = "search_engine"
        private const val K_CUSTOM_ENGINE = "search_engine_custom"
        private const val K_QUICK_SWITCH = "quick_switch_engines"
        private const val K_ONLINE_SUGGEST = "online_search_suggestions"
        private const val K_DESKTOP = "desktop_policy"
        private const val K_BLOCK = "block_trackers"
        private const val K_INCOG_COOKIE = "incognito_block_3p_cookies"
        private const val K_GLASS = "liquid_glass"
        private const val K_VISUAL = "visual_effects"
        private const val K_EXEMPT = "protection_exempt_hosts"
        private const val K_HOME = "homePage"
        private const val K_HOME_URL = "homePageUrl"
        private const val K_THEME = "themeMode"
        private const val K_TOOLBAR = "toolbarPosition"
        private const val K_ISLAND = "islandPosition"
        private const val K_DYNAMIC = "dynamicToolbar"
        private const val K_ISLAND_STYLE = "islandStyle"
        private const val K_ISLAND_AUTO_COLLAPSE = "islandAutoCollapseSeconds"
        private const val K_ISLAND_DX = "islandOffsetX"
        private const val K_ISLAND_DY = "islandOffsetY"
        /** -1 = 自动。 */
        private const val K_ISLAND_GAP = "islandGap"
        private const val K_ISLAND_H = "islandHeight"
        private const val K_SCRIPTS = "allow_user_scripts"
        private const val K_SCRIPT_CORS_DEFAULT = "script_cors_default_allow"
        private const val K_SCRIPTS_INCOG = "scripts_in_incognito"
        private const val K_NIGHT = "night_mode"
        private const val K_NO_IMAGES = "no_images"
        private const val K_TEXT_ZOOM = "text_zoom"
        private const val K_RESTORE = "restore_policy"
        private const val K_GESTURE_LEFT = "capsule_gesture_left"
        private const val K_GESTURE_RIGHT = "capsule_gesture_right"
        private const val K_GESTURE_DOWN = "capsule_gesture_down"
        private const val K_GESTURE_DOUBLE = "capsule_gesture_double"
        private const val K_VAULT_FP = "vault_fingerprint"
        private const val K_ASK_SAVE_PW = "ask_save_passwords"
        private const val K_WEBRTC = "block_webrtc"
        private const val K_UNDO_CLOSE = "prompt_undo_close_tab"
        private const val K_DL_TREE = "download_tree_uri"
        private const val K_DL_TREE_NOTIFIED = "download_tree_invalid_notified"
        private const val K_DL_NOTIFY = "notify_on_download_complete"
        private const val K_HOME_LOGO = "home_logo_corner_percent"
        private const val K_HOME_FAV = "home_favorite_corner_percent"

        @Volatile private var instance: SettingsStore? = null

        /** 读盘解析（不碰进程单例），测试与 [SettingsStore] 共用。无已存引擎键时回落必应。 */
        internal fun loadFromPrefs(prefs: SharedPreferences): BrowserSettings = SettingsStore(prefs).current

        /** 单测用：不碰进程单例。 */
        internal fun createForTest(prefs: SharedPreferences): SettingsStore = SettingsStore(prefs)

        fun get(context: Context): SettingsStore = instance ?: synchronized(this) {
            instance ?: SettingsStore(
                context.applicationContext.getSharedPreferences("luoyue_settings", Context.MODE_PRIVATE),
            ).also { instance = it }
        }
    }
}
