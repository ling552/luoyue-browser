package com.seleneling.browser.identity

enum class UserAgentPresetId {
    DEFAULT,
    CHROME_ANDROID,
    CHROME_DESKTOP,
    SAFARI_IPHONE,
    SAFARI_MAC,
    FIREFOX_ANDROID,
    EDGE,
    CUSTOM,
}

data class UserAgentPreset(
    val id: UserAgentPresetId,
    val label: String,
    /**
     * null 表示使用系统 WebView 的真实 UA（兼容性最好）。
     * 版本号会随 WebView 变化，预设里的数字只是占位，应用层可用当前 Chrome 大版本替换。
     */
    val userAgent: String?,
)

object UserAgentPresets {
    const val DESKTOP_VIEWPORT_WIDTH = 1280

    /**
     * 从系统 WebView 的真实 UA 里解析 Chrome 大版本（如 Chrome/139.0.0.0 → "139"），
     * 桌面版 UA 用它拼版本号，别再写死旧版本。解析不到返回 null（调用方再兜底）。
     */
    fun chromeMajorFromUserAgent(userAgent: String?): String? {
        if (userAgent.isNullOrBlank()) return null
        return Regex("""Chrome/(\d+)""").find(userAgent)?.groupValues?.getOrNull(1)
    }

    fun all(chromeMajor: String = "131"): List<UserAgentPreset> = listOf(
        UserAgentPreset(UserAgentPresetId.DEFAULT, "默认（落月 / 系统 WebView）", null),
        UserAgentPreset(
            UserAgentPresetId.CHROME_ANDROID,
            "Chrome Android",
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/$chromeMajor.0.0.0 Mobile Safari/537.36",
        ),
        UserAgentPreset(
            UserAgentPresetId.CHROME_DESKTOP,
            "Chrome 电脑版",
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/$chromeMajor.0.0.0 Safari/537.36",
        ),
        UserAgentPreset(
            UserAgentPresetId.SAFARI_IPHONE,
            "Safari iPhone",
            "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 " +
                "(KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1",
        ),
        UserAgentPreset(
            UserAgentPresetId.SAFARI_MAC,
            "Safari Mac",
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 14_0) AppleWebKit/605.1.15 " +
                "(KHTML, like Gecko) Version/17.0 Safari/605.1.15",
        ),
        UserAgentPreset(
            UserAgentPresetId.FIREFOX_ANDROID,
            "Firefox Android",
            "Mozilla/5.0 (Android 14; Mobile; rv:132.0) Gecko/132.0 Firefox/132.0",
        ),
        UserAgentPreset(
            UserAgentPresetId.EDGE,
            "Edge",
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/$chromeMajor.0.0.0 Safari/537.36 Edg/$chromeMajor.0.0.0",
        ),
        UserAgentPreset(UserAgentPresetId.CUSTOM, "自定义", null),
    )

    fun byId(id: UserAgentPresetId, chromeMajor: String = "131"): UserAgentPreset {
        return all(chromeMajor).first { it.id == id }
    }
}

data class SiteIdentityRule(
    val hostPattern: String,
    val presetId: UserAgentPresetId,
    val customUserAgent: String? = null,
    val forceDesktopViewport: Boolean = false,
)

data class IdentitySettings(
    val globalPreset: UserAgentPresetId = UserAgentPresetId.DEFAULT,
    val customUserAgent: String? = null,
    val acceptLanguage: String? = null,
    val desktopModeForCurrentTab: Boolean = false,
    val desktopModeAlwaysForHost: Boolean = false,
    val siteRules: List<SiteIdentityRule> = emptyList(),
)

data class ResolvedIdentity(
    val userAgent: String?,
    val useDesktopViewport: Boolean,
    val presetId: UserAgentPresetId,
    val note: String? = null,
)

object IdentityResolver {
    fun resolve(host: String?, settings: IdentitySettings, chromeMajor: String = "131"): ResolvedIdentity {
        val rule = host?.let { SiteRuleMatcher.find(it, settings.siteRules) }
        val desktop = settings.desktopModeForCurrentTab ||
            settings.desktopModeAlwaysForHost ||
            (rule?.forceDesktopViewport == true) ||
            rule?.presetId == UserAgentPresetId.CHROME_DESKTOP ||
            rule?.presetId == UserAgentPresetId.SAFARI_MAC

        if (rule != null) {
            val ua = if (rule.presetId == UserAgentPresetId.CUSTOM) {
                rule.customUserAgent
            } else {
                UserAgentPresets.byId(rule.presetId, chromeMajor).userAgent
            }
            return ResolvedIdentity(
                userAgent = ua,
                useDesktopViewport = desktop,
                presetId = rule.presetId,
                note = "site rule ${rule.hostPattern}",
            )
        }

        val preset = when {
            desktop && settings.globalPreset == UserAgentPresetId.DEFAULT ->
                UserAgentPresets.byId(UserAgentPresetId.CHROME_DESKTOP, chromeMajor)
            else -> UserAgentPresets.byId(settings.globalPreset, chromeMajor)
        }
        val ua = if (preset.id == UserAgentPresetId.CUSTOM) {
            settings.customUserAgent
        } else {
            preset.userAgent
        }
        return ResolvedIdentity(
            userAgent = ua,
            useDesktopViewport = desktop,
            presetId = preset.id,
            note = "navigator.userAgentData / Client Hints 受系统 WebView 限制，可能无法完整伪装",
        )
    }
}

object SiteRuleMatcher {
    fun find(host: String, rules: List<SiteIdentityRule>): SiteIdentityRule? {
        val normalized = host.trim().lowercase().trimEnd('.')
        return rules.firstOrNull { matchesHost(normalized, it.hostPattern) }
    }

    fun matchesHost(host: String, pattern: String): Boolean {
        val p = pattern.trim().lowercase().removePrefix("https://").removePrefix("http://")
            .substringBefore('/').trimEnd('.')
        if (p.isEmpty()) return false
        if (p.startsWith("*.")) {
            val suffix = p.removePrefix("*.")
            return host == suffix || host.endsWith(".$suffix")
        }
        return host == p || host.endsWith(".$p")
    }
}
