package com.seleneling.browser.translate

import java.net.URI

/** 网页翻译显示方式（设计稿 64 / 65）。 */
enum class TranslateDisplayMode(val label: String, val jsMode: String) {
    BILINGUAL("双语对照", "bilingual"),
    TRANSLATED_ONLY("仅译文", "translated_only"),
}

/** 0.3.13（设计稿 67）：译文装饰样式（切换后实时更新注入 CSS，无需重新翻译）。 */
enum class TranslateTextStyle(val id: String, val label: String) {
    BACKGROUND("background", "颜色背景"),
    DASHED("dashed", "虚线下划线"),
    SOLID("solid", "实线下划线"),
    DOTTED("dotted", "点线下划线"),
    LEFT_BAR("left_bar", "左竖线"),
    NONE("none", "无装饰"),
    ;

    companion object {
        fun fromName(name: String?): TranslateTextStyle =
            entries.firstOrNull { it.name == name || it.id == name } ?: BACKGROUND
    }
}

/** 0.3.13（设计稿 67）：译文强调色（6 色预设，浅色/深色均保证可读性）。 */
enum class TranslateAccentColor(
    val id: String,
    val label: String,
    val swatchArgb: Long,
    val lightCss: String,
    val darkCss: String,
    val bgLightCss: String,
    val bgDarkCss: String,
    val textLightCss: String,
    val textDarkCss: String,
    val textLightArgb: Long,
    val textDarkArgb: Long,
) {
    BLUE("blue", "落月蓝", 0xFF0A84FFL, "#0A84FF", "#5AC8FA", "rgba(10,132,255,0.14)", "rgba(90,200,250,0.22)", "#0B4F9C", "#D6ECFF", 0xFF0B4F9CL, 0xFFD6ECFFL),
    TEAL("teal", "青绿", 0xFF0D9488L, "#0D9488", "#2DD4BF", "rgba(13,148,136,0.14)", "rgba(45,212,191,0.22)", "#0F5E57", "#CCFBF1", 0xFF0F5E57L, 0xFFCCFBF1L),
    AMBER("amber", "琥珀", 0xFFD97706L, "#D97706", "#FBBF24", "rgba(217,119,6,0.14)", "rgba(251,191,36,0.22)", "#92400E", "#FEF3C7", 0xFF92400EL, 0xFFFEF3C7L),
    VIOLET("violet", "紫罗兰", 0xFF7C3AEDL, "#7C3AED", "#A78BFA", "rgba(124,58,237,0.14)", "rgba(167,139,250,0.22)", "#5B21B6", "#EDE9FE", 0xFF5B21B6L, 0xFFEDE9FEL),
    CORAL("coral", "珊瑚粉", 0xFFE11D48L, "#E11D48", "#FB7185", "rgba(225,29,72,0.13)", "rgba(251,113,133,0.22)", "#9F1239", "#FFE4E6", 0xFF9F1239L, 0xFFFFE4E6L),
    GREEN("green", "森林绿", 0xFF16A34AL, "#16A34A", "#4ADE80", "rgba(22,163,74,0.14)", "rgba(74,222,128,0.22)", "#166534", "#DCFCE7", 0xFF166534L, 0xFFDCFCE7L),
    ;

    companion object {
        fun fromName(name: String?): TranslateAccentColor =
            entries.firstOrNull { it.name == name || it.id == name } ?: BLUE
    }
}


/** 0.3.14（设计稿 69 / 70）：标识颜色解析结果（仅作用于下划线/左竖线/背景色与灵动工具栏进度条，不改变文字原色）。 */
data class MarkCssPalette(
    val swatchArgb: Long,
    val label: String,
    val lightCss: String,
    val darkCss: String,
    val bgLightCss: String,
    val bgDarkCss: String,
    val isCustom: Boolean,
)

object TranslateMarkColor {
    private val HEX_REGEX = Regex("^#?([0-9a-fA-F]{6})$")

    fun normalizeHex(raw: String?): String? {
        val m = HEX_REGEX.matchEntire(raw?.trim().orEmpty()) ?: return null
        return "#" + m.groupValues[1].uppercase()
    }

    fun parseHex(raw: String?): Long? {
        val norm = normalizeHex(raw) ?: return null
        val rgb = norm.substring(1).toLongOrNull(16) ?: return null
        return 0xFF000000L or rgb
    }

    fun resolve(accent: TranslateAccentColor, customHex: String?): MarkCssPalette {
        val norm = normalizeHex(customHex)
        val argb = parseHex(norm)
        if (norm != null && argb != null) {
            val r = ((argb shr 16) and 0xFF).toInt()
            val g = ((argb shr 8) and 0xFF).toInt()
            val b = (argb and 0xFF).toInt()
            val lr = (r + (255 - r) * 0.25).toInt().coerceIn(0, 255)
            val lg = (g + (255 - g) * 0.25).toInt().coerceIn(0, 255)
            val lb = (b + (255 - b) * 0.25).toInt().coerceIn(0, 255)
            val darkHex = String.format("#%02X%02X%02X", lr, lg, lb)
            return MarkCssPalette(
                swatchArgb = argb,
                label = "自定义 $norm",
                lightCss = norm,
                darkCss = darkHex,
                bgLightCss = "rgba($r,$g,$b,0.15)",
                bgDarkCss = "rgba($lr,$lg,$lb,0.24)",
                isCustom = true,
            )
        }
        return MarkCssPalette(
            swatchArgb = accent.swatchArgb,
            label = accent.label,
            lightCss = accent.lightCss,
            darkCss = accent.darkCss,
            bgLightCss = accent.bgLightCss,
            bgDarkCss = accent.bgDarkCss,
            isCustom = false,
        )
    }
}

/** 目标语言（默认简体中文）。 */
enum class TranslateTargetLang(
    val label: String,
    val googleCode: String,
    val myMemoryCode: String,
    val promptName: String,
) {
    ZH_CN("简体中文", "zh-CN", "zh-CN", "Simplified Chinese"),
    ZH_TW("繁体中文", "zh-TW", "zh-TW", "Traditional Chinese"),
    EN("英语", "en", "en", "English"),
    JA("日语", "ja", "ja", "Japanese"),
    KO("韩语", "ko", "ko", "Korean"),
    FR("法语", "fr", "fr", "French"),
    DE("德语", "de", "de", "German"),
    ES("西班牙语", "es", "es", "Spanish"),
    ;

    companion object {
        fun fromName(name: String?): TranslateTargetLang =
            entries.firstOrNull { it.name == name } ?: ZH_CN
    }
}

/** AI 翻译协议类型。 */
enum class TranslateProtocol(val label: String) {
    OPENAI_COMPAT("OpenAI 兼容"),
    ANTHROPIC("Anthropic"),
    GEMINI("Google Gemini"),
    ;

    companion object {
        fun fromName(name: String?): TranslateProtocol =
            entries.firstOrNull { it.name == name } ?: OPENAI_COMPAT
    }
}

/** 免费翻译服务（经本机实测可用，免 Key 开箱即用）。 */
enum class FreeTranslateEngine(
    val id: String,
    val label: String,
    val subtitle: String,
) {
    GOOGLE("free_google", "Google 免费翻译", "内置 · 语种全，无需配置"),
    MYMEMORY("free_mymemory", "MyMemory 翻译", "内置 · 公开免费接口"),
    ;

    companion object {
        fun byId(id: String): FreeTranslateEngine? = entries.firstOrNull { it.id == id }
    }
}

/** AI 供应商配置（API Key 单独存在 AndroidKeyStore 加密库中，不落明文配置）。 */
data class AiProviderConfig(
    val id: String,
    val name: String,
    val baseUrl: String,
    val model: String,
    val protocol: TranslateProtocol = TranslateProtocol.OPENAI_COMPAT,
    val isCustom: Boolean = false,
) {
    val displayHost: String
        get() = runCatching {
            val u = URI(baseUrl.trim())
            u.host ?: baseUrl.trim()
        }.getOrDefault(baseUrl.trim())
}

/** 0.3.27：翻译并发与多供应商回退的边界。 */
object TranslateLimits {
    const val MIN_CONCURRENCY = 1
    const val MAX_CONCURRENCY = 8
    const val DEFAULT_CONCURRENCY = 4
    const val MAX_FALLBACKS = 3
    fun clampConcurrency(value: Int): Int = value.coerceIn(MIN_CONCURRENCY, MAX_CONCURRENCY)
}

/** 内置常用 AI 供应商模板（预填 Base URL 与推荐模型，用户只需填 API Key）。 */
object PresetAiProviders {
    val ALL: List<AiProviderConfig> = listOf(
        AiProviderConfig("ai_deepseek", "DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat", TranslateProtocol.OPENAI_COMPAT),
        AiProviderConfig("ai_openai", "OpenAI", "https://api.openai.com/v1", "gpt-4o-mini", TranslateProtocol.OPENAI_COMPAT),
        AiProviderConfig("ai_claude", "Claude", "https://api.anthropic.com/v1", "claude-3-5-haiku-latest", TranslateProtocol.ANTHROPIC),
        AiProviderConfig("ai_gemini", "Gemini", "https://generativelanguage.googleapis.com/v1beta", "gemini-2.0-flash", TranslateProtocol.GEMINI),
        AiProviderConfig("ai_siliconflow", "硅基流动", "https://api.siliconflow.cn/v1", "Qwen/Qwen2.5-7B-Instruct", TranslateProtocol.OPENAI_COMPAT),
        AiProviderConfig("ai_openrouter", "OpenRouter", "https://openrouter.ai/api/v1", "openai/gpt-4o-mini", TranslateProtocol.OPENAI_COMPAT),
        AiProviderConfig("ai_qwen", "通义千问", "https://dashscope.aliyuncs.com/compatible-mode/v1", "qwen-plus", TranslateProtocol.OPENAI_COMPAT),
        AiProviderConfig("ai_zhipu", "智谱 GLM", "https://open.bigmodel.cn/api/paas/v4", "glm-4-flash", TranslateProtocol.OPENAI_COMPAT),
        AiProviderConfig("ai_kimi", "Kimi", "https://api.moonshot.cn/v1", "moonshot-v1-8k", TranslateProtocol.OPENAI_COMPAT),
    )

    fun byId(id: String): AiProviderConfig? = ALL.firstOrNull { it.id == id }
}

/** 整体翻译配置快照（不含任何明文 API Key）。 */
data class TranslateConfig(
    val activeEngineId: String = FreeTranslateEngine.GOOGLE.id,
    val displayMode: TranslateDisplayMode = TranslateDisplayMode.BILINGUAL,
    val targetLang: TranslateTargetLang = TranslateTargetLang.ZH_CN,
    val textStyle: TranslateTextStyle = TranslateTextStyle.BACKGROUND,
    val accentColor: TranslateAccentColor = TranslateAccentColor.BLUE,
    /** 0.3.14：独立自定义标识色（#RRGGBB）；null 表示使用 [accentColor] 预设。 */
    val customMarkColorHex: String? = null,
    /** 0.3.14：进入新页面或出现新文字时自动翻译（默认开启）。 */
    val autoTranslateDynamic: Boolean = true,
    /** 0.3.14：记住当前网站已翻译文本，下次翻译直接复用（无痕模式不读写）。 */
    val rememberSiteTranslations: Boolean = true,
    /** 0.3.23：MyMemory 邮箱（可选，de 参数）：填了可将每日免费额度从约 5000 字提升至约 50000 字。 */
    val myMemoryEmail: String? = null,
    val providers: List<AiProviderConfig> = PresetAiProviders.ALL,
    val configuredKeyIds: Set<String> = emptySet(),
    /** 0.3.27：单批次内部并发上限（1–8），仅影响客户端请求拆分。 */
    val concurrency: Int = TranslateLimits.DEFAULT_CONCURRENCY,
    /** 0.3.27：主引擎失败后按顺序尝试的引擎 id；只包含免费引擎或已配置 Key 的 AI。 */
    val fallbackEngineIds: List<String> = emptyList(),
) {
    fun effectiveMarkPalette(): MarkCssPalette = TranslateMarkColor.resolve(accentColor, customMarkColorHex)

    fun activeEngineLabel(): String {
        FreeTranslateEngine.byId(activeEngineId)?.let { return it.label.removeSuffix("翻译").trim().ifBlank { it.label } }
        providers.firstOrNull { it.id == activeEngineId }?.let { return it.name }
        return "Google"
    }

    fun activeAiProvider(): AiProviderConfig? = providers.firstOrNull { it.id == activeEngineId }
    fun activeFreeEngine(): FreeTranslateEngine? = FreeTranslateEngine.byId(activeEngineId)
    fun hasKey(providerId: String): Boolean = providerId in configuredKeyIds

    /** 可用于回退的引擎：免费引擎，或有 Key 的 AI 供应商；不含当前主引擎。 */
    fun availableFallbackEngineIds(): List<String> = buildList {
        FreeTranslateEngine.entries.forEach { add(it.id) }
        providers.filter { hasKey(it.id) }.forEach { add(it.id) }
    }.filter { it != activeEngineId }.distinct().take(TranslateLimits.MAX_FALLBACKS)

    fun effectiveConcurrency(): Int = TranslateLimits.clampConcurrency(concurrency)
}

/** 0.3.23：MyMemory 邮箱格式校验（仅作格式检查，空白表示不填）。 */
fun isValidMyMemoryEmail(email: String): Boolean {
    val e = email.trim()
    if (e.isEmpty() || e.contains(' ') || e.count { it == '@' } != 1) return false
    val at = e.indexOf('@')
    if (at <= 0 || at >= e.length - 1) return false
    val domain = e.substring(at + 1)
    return domain.contains('.') && !domain.startsWith('.') && !domain.endsWith('.')
}

/** 网页翻译运行态（供顶部菜单高亮与底部状态浮条使用）。 */
data class PageTranslateState(
    val active: Boolean = false,
    val translating: Boolean = false,
    val translatedCount: Int = 0,
    val totalCount: Int = 0,
    val engineLabel: String = "Google",
    val displayMode: TranslateDisplayMode = TranslateDisplayMode.BILINGUAL,
    val error: String? = null,
) {
    /** 0.3.14（设计稿 70）：灵动工具栏内置浅色进度条比例（null = 未翻译/已取消；译完常显 1f）。 */
    val progressFraction: Float?
        get() = when {
            !active -> null
            !translating -> 1f
            totalCount > 0 -> (translatedCount.toFloat() / totalCount.toFloat()).coerceIn(0.08f, 0.99f)
            else -> 0.12f
        }

    val statusText: String
        get() = when {
            error != null -> error
            translating && totalCount > 0 -> "正在翻译（$translatedCount/$totalCount）· $engineLabel"
            translating -> "正在翻译 · $engineLabel"
            active -> "已翻译 · $engineLabel"
            else -> ""
        }
}

/** 翻译接口 URL 安全校验：强制 https://，仅对本机/局域网地址允许 http:// 并返回明确提示。 */
sealed interface UrlValidation {
    data class Valid(val normalized: String, val localHttpWarning: String? = null) : UrlValidation
    data class Invalid(val reason: String) : UrlValidation
}

object TranslateUrlPolicy {
    fun validate(raw: String): UrlValidation {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isBlank()) return UrlValidation.Invalid("请输入 API 地址")
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return UrlValidation.Invalid("API 地址格式无效")
        val scheme = uri.scheme?.lowercase() ?: return UrlValidation.Invalid("请以 https:// 开头")
        val host = uri.host?.lowercase()?.trim('[', ']') ?: return UrlValidation.Invalid("缺少有效的服务器域名")
        return when (scheme) {
            "https" -> UrlValidation.Valid(trimmed)
            "http" -> if (isLocalOrLanHost(host)) {
                UrlValidation.Valid(trimmed, "当前为本机/局域网明文 HTTP 连接，请确认网络环境可信")
            } else {
                UrlValidation.Invalid("公网接口仅允许使用 https://，避免 API Key 明文传输")
            }
            else -> UrlValidation.Invalid("仅支持 https://（或本机/局域网 http://）")
        }
    }

    fun isLocalOrLanHost(host: String): Boolean {
        val h = host.lowercase().trim('[', ']')
        if (h == "localhost" || h == "::1" || h.endsWith(".local")) return true
        val parts = h.split('.')
        if (parts.size != 4) return false
        val octets = parts.map { it.toIntOrNull() ?: return false }
        if (octets.any { it !in 0..255 }) return false
        val (a, b) = octets[0] to octets[1]
        return a == 127 || a == 10 || (a == 192 && b == 168) || (a == 172 && b in 16..31)
    }

    /** 界面脱敏展示 API Key，绝不返回完整明文。 */
    fun maskApiKey(raw: String): String {
        val k = raw.trim()
        if (k.isEmpty()) return "未填 Key"
        if (k.length <= 8) return "已配置 Key（••••）"
        return "${k.take(3)}••••${k.takeLast(4)}"
    }
}
