package com.seleneling.browser.translate

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** 网页翻译配置持久化（不含明文 Key，Key 由 [TranslateKeyStore] 独立加密保存）。 */
class TranslateStore internal constructor(
    private val prefs: android.content.SharedPreferences,
    val keyStore: TranslateKeyStore,
) {
    private val _state = MutableStateFlow(load())
    val state: StateFlow<TranslateConfig> = _state.asStateFlow()
    val current: TranslateConfig get() = _state.value

    fun setActiveEngine(engineId: String) {
        prefs.edit().putString(K_ACTIVE, engineId).apply()
        refresh()
    }

    /** 0.3.27：并发上限持久化；越界值按 1–8 收敛。 */
    fun setConcurrency(value: Int) {
        prefs.edit().putInt(K_CONCURRENCY, TranslateLimits.clampConcurrency(value)).apply()
        refresh()
    }

    /** 0.3.27：只接受免费引擎或当前有 Key 的 AI 供应商；顺序即回退顺序，最多 3 个。 */
    fun setFallbackEngines(ids: List<String>) {
        val cfg = current
        val allowed = (FreeTranslateEngine.entries.map { it.id } +
            cfg.providers.filter { cfg.hasKey(it.id) }.map { it.id }).toSet()
        val clean = ids.filter { it in allowed && it != cfg.activeEngineId }
            .distinct().take(TranslateLimits.MAX_FALLBACKS)
        prefs.edit().putString(K_FALLBACK, JSONArray(clean).toString()).apply()
        refresh()
    }

    fun setDisplayMode(mode: TranslateDisplayMode) {
        prefs.edit().putString(K_MODE, mode.name).apply()
        refresh()
    }

    fun setTargetLang(lang: TranslateTargetLang) {
        prefs.edit().putString(K_LANG, lang.name).apply()
        refresh()
    }

    fun setTextStyle(style: TranslateTextStyle) {
        prefs.edit().putString(K_TEXT_STYLE, style.name).apply()
        refresh()
    }

    fun setAccentColor(color: TranslateAccentColor) {
        prefs.edit()
            .putString(K_ACCENT_COLOR, color.name)
            .remove(K_CUSTOM_MARK_COLOR)
            .apply()
        refresh()
    }

    fun setCustomMarkColor(hex: String?) {
        val norm = TranslateMarkColor.normalizeHex(hex)
        prefs.edit().apply {
            if (norm != null) putString(K_CUSTOM_MARK_COLOR, norm) else remove(K_CUSTOM_MARK_COLOR)
        }.apply()
        refresh()
    }

    fun setAutoTranslateDynamic(enabled: Boolean) {
        prefs.edit().putBoolean(K_AUTO_TRANSLATE_DYNAMIC, enabled).apply()
        refresh()
    }

    fun setRememberSiteTranslations(enabled: Boolean) {
        prefs.edit().putBoolean(K_REMEMBER_SITE_TRANSLATIONS, enabled).apply()
        refresh()
    }

    /** 0.3.23：MyMemory 邮箱（可选，de 参数）。空白表示清除；格式不对不保存，返回 false。 */
    fun setMyMemoryEmail(email: String?): Boolean {
        val trimmed = email?.trim().orEmpty()
        if (trimmed.isEmpty()) {
            prefs.edit().remove(K_MYMEMORY_EMAIL).apply()
            refresh()
            return true
        }
        if (!isValidMyMemoryEmail(trimmed)) return false
        prefs.edit().putString(K_MYMEMORY_EMAIL, trimmed).apply()
        refresh()
        return true
    }

    fun savePresetOverride(providerId: String, baseUrl: String, model: String, apiKey: String?): Boolean {
        if (apiKey != null && !keyStore.saveKey(providerId, apiKey)) return false
        val overrides = loadOverrides().toMutableMap()
        overrides[providerId] = Pair(baseUrl.trim().trimEnd('/'), model.trim())
        saveOverrides(overrides)
        refresh()
        return true
    }

    fun saveCustomProvider(
        existingId: String?,
        name: String,
        baseUrl: String,
        model: String,
        protocol: TranslateProtocol,
        apiKey: String?,
    ): AiProviderConfig? {
        val id = existingId?.takeIf { it.isNotBlank() } ?: ("custom_" + UUID.randomUUID().toString().take(8))
        if (apiKey != null && !keyStore.saveKey(id, apiKey)) return null
        val list = loadCustomProviders().toMutableList()
        val item = AiProviderConfig(
            id = id,
            name = name.trim().ifBlank { "自定义供应商" },
            baseUrl = baseUrl.trim().trimEnd('/'),
            model = model.trim(),
            protocol = protocol,
            isCustom = true,
        )
        val idx = list.indexOfFirst { it.id == id }
        if (idx >= 0) list[idx] = item else list += item
        saveCustomProviders(list)
        refresh()
        return item
    }

    fun deleteCustomProvider(id: String) {
        val list = loadCustomProviders().filterNot { it.id == id }
        saveCustomProviders(list)
        keyStore.removeKey(id)
        if (current.activeEngineId == id) {
            prefs.edit().putString(K_ACTIVE, FreeTranslateEngine.GOOGLE.id).apply()
        }
        refresh()
    }

    fun clearProviderKey(id: String) {
        keyStore.removeKey(id)
        if (current.activeEngineId == id) {
            prefs.edit().putString(K_ACTIVE, FreeTranslateEngine.GOOGLE.id).apply()
        }
        refresh()
    }

    private fun refresh() {
        _state.value = load()
    }

    /** 导入后重读磁盘配置（单例 StateFlow 不会自己感知磁盘变化）。 */
    fun reload() { refresh() }

    /**
     * 导入后检查：返回缺少 Key 的 AI 供应商名（供导入完成页提示用户重新填 Key）。
     * 自定义供应商（用户自己建的）缺 Key 一定提示；当前引擎是 AI 供应商但缺 Key 也提示
     * （load() 会把它回退到免费引擎，所以直接读 prefs 里的 active_engine）。
     * 翻译 API Key 本身不导出，导入后这些供应商都不能用，直到用户重新填 Key。
     */
    fun missingKeyProviderNames(): List<String> {
        val cfg = current
        val names = LinkedHashSet<String>()
        cfg.providers.filter { it.isCustom && !cfg.hasKey(it.id) }.forEach { names += it.name }
        val active = prefs.getString(K_ACTIVE, null)
        if (active != null && FreeTranslateEngine.byId(active) == null) {
            cfg.providers.firstOrNull { it.id == active }?.takeIf { !cfg.hasKey(it.id) }?.let { names += it.name }
        }
        return names.toList()
    }

    private fun load(): TranslateConfig {
        val overrides = loadOverrides()
        val presets = PresetAiProviders.ALL.map { p ->
            val ov = overrides[p.id]
            if (ov != null) p.copy(
                baseUrl = ov.first.ifBlank { p.baseUrl },
                model = ov.second.ifBlank { p.model },
            ) else p
        }
        val allProviders = presets + loadCustomProviders()
        val configured = keyStore.configuredIds()
        val savedActive = prefs.getString(K_ACTIVE, FreeTranslateEngine.GOOGLE.id) ?: FreeTranslateEngine.GOOGLE.id
        val activeValid = FreeTranslateEngine.byId(savedActive) != null ||
            (allProviders.any { it.id == savedActive } && savedActive in configured)
        val active = if (activeValid) savedActive else FreeTranslateEngine.GOOGLE.id
        val allowedFallback = (FreeTranslateEngine.entries.map { it.id } +
            allProviders.filter { it.id in configured }.map { it.id }).toSet()
        val fallback = runCatching {
            val arr = JSONArray(prefs.getString(K_FALLBACK, "[]"))
            buildList {
                for (i in 0 until arr.length()) {
                    val id = arr.optString(i)
                    if (id in allowedFallback && id != active && id !in this) add(id)
                }
            }.take(TranslateLimits.MAX_FALLBACKS)
        }.getOrDefault(emptyList())
        val concurrency = TranslateLimits.clampConcurrency(
            prefs.getInt(K_CONCURRENCY, TranslateLimits.DEFAULT_CONCURRENCY),
        )
        val mode = TranslateDisplayMode.entries.firstOrNull { it.name == prefs.getString(K_MODE, null) }
            ?: TranslateDisplayMode.BILINGUAL
        val lang = TranslateTargetLang.fromName(prefs.getString(K_LANG, null))
        val textStyle = TranslateTextStyle.fromName(prefs.getString(K_TEXT_STYLE, null))
        val accentColor = TranslateAccentColor.fromName(prefs.getString(K_ACCENT_COLOR, null))
        val customMarkHex = TranslateMarkColor.normalizeHex(prefs.getString(K_CUSTOM_MARK_COLOR, null))
        val autoDynamic = prefs.getBoolean(K_AUTO_TRANSLATE_DYNAMIC, true)
        val rememberSite = prefs.getBoolean(K_REMEMBER_SITE_TRANSLATIONS, true)
        val myMemoryEmail = prefs.getString(K_MYMEMORY_EMAIL, null)?.trim()
            ?.takeIf { isValidMyMemoryEmail(it) }
        return TranslateConfig(
            activeEngineId = active,
            displayMode = mode,
            targetLang = lang,
            textStyle = textStyle,
            accentColor = accentColor,
            customMarkColorHex = customMarkHex,
            autoTranslateDynamic = autoDynamic,
            rememberSiteTranslations = rememberSite,
            myMemoryEmail = myMemoryEmail,
            providers = allProviders,
            configuredKeyIds = configured,
            concurrency = concurrency,
            fallbackEngineIds = fallback,
        )
    }

    private fun loadOverrides(): Map<String, Pair<String, String>> {
        val raw = prefs.getString(K_OVERRIDES, null) ?: return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            buildMap {
                obj.keys().forEach { k ->
                    val o = obj.optJSONObject(k) ?: return@forEach
                    put(k, Pair(o.optString("baseUrl"), o.optString("model")))
                }
            }
        }.getOrDefault(emptyMap())
    }

    private fun saveOverrides(map: Map<String, Pair<String, String>>) {
        val obj = JSONObject()
        map.forEach { (k, v) ->
            obj.put(k, JSONObject().put("baseUrl", v.first).put("model", v.second))
        }
        prefs.edit().putString(K_OVERRIDES, obj.toString()).apply()
    }

    private fun loadCustomProviders(): List<AiProviderConfig> {
        val raw = prefs.getString(K_CUSTOM, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id")
                    val baseUrl = o.optString("baseUrl")
                    if (id.isBlank() || baseUrl.isBlank()) continue
                    add(
                        AiProviderConfig(
                            id = id,
                            name = o.optString("name", "自定义供应商"),
                            baseUrl = baseUrl,
                            model = o.optString("model"),
                            protocol = TranslateProtocol.fromName(o.optString("protocol")),
                            isCustom = true,
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun saveCustomProviders(list: List<AiProviderConfig>) {
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("name", p.name)
                    .put("baseUrl", p.baseUrl)
                    .put("model", p.model)
                    .put("protocol", p.protocol.name),
            )
        }
        prefs.edit().putString(K_CUSTOM, arr.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "luoyue_translate_prefs"
        private const val K_ACTIVE = "active_engine"
        private const val K_MODE = "display_mode"
        private const val K_LANG = "target_lang"
        private const val K_TEXT_STYLE = "text_style"
        private const val K_ACCENT_COLOR = "accent_color"
        private const val K_CUSTOM_MARK_COLOR = "custom_mark_color"
        private const val K_AUTO_TRANSLATE_DYNAMIC = "auto_translate_dynamic"
        private const val K_REMEMBER_SITE_TRANSLATIONS = "remember_site_translations"
        private const val K_MYMEMORY_EMAIL = "mymemory_email"
        private const val K_CONCURRENCY = "translation_concurrency"
        private const val K_FALLBACK = "fallback_engines"
        private const val K_OVERRIDES = "preset_overrides"
        private const val K_CUSTOM = "custom_providers"

        @Volatile private var instance: TranslateStore? = null

        fun get(context: Context): TranslateStore = instance ?: synchronized(this) {
            instance ?: TranslateStore(
                context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
                TranslateKeyStore.of(context),
            ).also { instance = it }
        }
    }
}
