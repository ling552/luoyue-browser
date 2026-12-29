package com.seleneling.browser.ui.translate

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seleneling.browser.translate.AiProviderConfig
import com.seleneling.browser.translate.ConnectionTestResult
import com.seleneling.browser.translate.FreeTranslateEngine
import com.seleneling.browser.translate.PageTranslateState
import com.seleneling.browser.translate.TranslateConfig
import com.seleneling.browser.translate.isValidMyMemoryEmail
import com.seleneling.browser.translate.TranslateDisplayMode
import com.seleneling.browser.translate.TranslateProtocol
import com.seleneling.browser.translate.MarkCssPalette
import com.seleneling.browser.translate.TranslateAccentColor
import com.seleneling.browser.translate.TranslateMarkColor
import com.seleneling.browser.translate.TranslateTargetLang
import com.seleneling.browser.translate.TranslateTextStyle
import com.seleneling.browser.translate.TranslateLimits
import com.seleneling.browser.translate.TranslateUrlPolicy
import com.seleneling.browser.translate.UrlValidation
import com.seleneling.browser.ui.components.FullPage
import com.seleneling.browser.ui.components.LyBottomSheet
import com.seleneling.browser.ui.components.LyInsets
import com.seleneling.browser.ui.components.SectionLabel
import com.seleneling.browser.ui.components.SettingsCard
import com.seleneling.browser.ui.components.SettingsDivider
import com.seleneling.browser.ui.glass.GlassStyle
import com.seleneling.browser.ui.glass.GlassSurface
import com.seleneling.browser.ui.glass.LocalGlass
import com.seleneling.browser.ui.icons.LyIcon
import com.seleneling.browser.ui.icons.LyIcons
import com.seleneling.browser.ui.theme.LocalLyPalette
import com.seleneling.browser.ui.theme.LyAccent
import com.seleneling.browser.ui.theme.LyField
import com.seleneling.browser.ui.theme.LyText
import com.seleneling.browser.ui.theme.LyTextSecondary
import com.seleneling.browser.ui.theme.LyTextTertiary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val DangerColor = Color(0xFFD93A32)
private val OkColor = Color(0xFF1F9D55)

/** 0.3.12：网页翻译设置页（设计稿 64）。 */
@Composable
fun TranslateSettingsScreen(
    config: TranslateConfig,
    maskedKeyFor: (String) -> String,
    onBack: () -> Unit,
    onSelectEngine: (String) -> Unit,
    onChangeDisplayMode: (TranslateDisplayMode) -> Unit,
    onChangeTargetLang: (TranslateTargetLang) -> Unit,
    onChangeTextStyle: (TranslateTextStyle) -> Unit = {},
    onChangeAccentColor: (TranslateAccentColor) -> Unit = {},
    onChangeCustomMarkColor: (String?) -> Unit = {},
    onChangeAutoTranslateDynamic: (Boolean) -> Unit = {},
    onChangeRememberSiteTranslations: (Boolean) -> Unit = {},
    onChangeMyMemoryEmail: (String) -> Unit = {},
    onChangeConcurrency: (Int) -> Unit = {},
    onChangeFallbackEngines: (List<String>) -> Unit = {},
    memoryStats: Pair<Int, Int> = 0 to 0,
    onClearMemory: () -> Unit = {},
    onSavePreset: (providerId: String, baseUrl: String, model: String, apiKey: String?) -> Boolean,
    onSaveCustom: (existingId: String?, name: String, baseUrl: String, model: String, protocol: TranslateProtocol, apiKey: String?) -> Boolean,
    onDeleteCustom: (String) -> Unit,
    onClearKey: (String) -> Unit,
    onTestConnection: suspend (AiProviderConfig, String) -> ConnectionTestResult,
    onWallpaper: Boolean = false,
) {
    var langSheet by remember { mutableStateOf(false) }
    var editingProvider by remember { mutableStateOf<AiProviderConfig?>(null) }
    var addingCustom by remember { mutableStateOf(false) }
    var customColorSheet by remember { mutableStateOf(false) }
    var memoryClearedNotice by remember { mutableStateOf(false) }

    FullPage("网页翻译", onBack, onWallpaper = onWallpaper) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .windowInsetsPadding(LyInsets.bottomBars),
        ) {
            SettingsCard(Modifier.padding(top = 8.dp)) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("显示方式", color = LyText, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    DisplayModeSegment(config.displayMode, onChangeDisplayMode)
                }
                SettingsDivider()
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .clickable { langSheet = true }
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("目标语言", color = LyText, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    Text(config.targetLang.label, color = LyAccent, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.width(4.dp))
                    LyIcon(LyIcons.Chevron, null, LyTextTertiary, size = 18.dp)
                }
                SettingsDivider()
                TranslateToggleRow(
                    title = "新页面与新文字自动翻译",
                    subtitle = "默认开启，翻页或动态加载文字时自动续译",
                    checked = config.autoTranslateDynamic,
                    onCheckedChange = onChangeAutoTranslateDynamic,
                )
                SettingsDivider()
                TranslateToggleRow(
                    title = "记忆当前网站已翻译文本",
                    subtitle = "下次翻译同站点直接复用缓存，更快更省额度",
                    checked = config.rememberSiteTranslations,
                    onCheckedChange = onChangeRememberSiteTranslations,
                )
                SettingsDivider()
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable {
                            onClearMemory()
                            memoryClearedNotice = true
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("清空已记忆译文", color = LyText, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        val statText = when {
                            memoryClearedNotice -> "已清空本地译文记忆（无痕模式不读不写）"
                            memoryStats.first > 0 -> "已记忆 ${memoryStats.first} 条（${memoryStats.second} 个网站）· 无痕模式不读不写"
                            else -> "暂无缓存 · 无痕模式不读不写"
                        }
                        Text(statText, color = LyTextSecondary, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
                    }
                    Text(
                        "清空",
                        color = if (memoryStats.first > 0 && !memoryClearedNotice) DangerColor else LyTextTertiary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }

            SectionLabel("译文样式与标识颜色（文字保持网页原色）")
            TranslateStyleCard(
                style = config.textStyle,
                accent = config.accentColor,
                customMarkHex = config.customMarkColorHex,
                onSelectStyle = onChangeTextStyle,
                onSelectAccent = onChangeAccentColor,
                onOpenCustomColor = { customColorSheet = true },
            )

            SectionLabel("免费翻译服务（免 Key 直接使用）")
            SettingsCard {
                FreeTranslateEngine.entries.forEachIndexed { idx, engine ->
                    val selected = config.activeEngineId == engine.id
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onSelectEngine(engine.id) }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(engine.label, color = LyText, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                            Text(engine.subtitle, color = LyTextSecondary, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
                        }
                        RadioDot(selected = selected)
                    }
                    if (idx < FreeTranslateEngine.entries.lastIndex) SettingsDivider()
                }
            }

            // 0.3.23：MyMemory 邮箱（可选，de 参数）：填了可将每日免费额度从约 5000 字提升至约 50000 字。
            if (config.activeEngineId == FreeTranslateEngine.MYMEMORY.id) {
                var email by remember(config.myMemoryEmail) { mutableStateOf(config.myMemoryEmail.orEmpty()) }
                var emailError by remember { mutableStateOf<String?>(null) }
                SettingsCard(Modifier.padding(top = 8.dp)) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        OutlinedTextField(
                            value = email,
                            onValueChange = { v ->
                                email = v
                                emailError = when {
                                    v.isBlank() -> null
                                    !isValidMyMemoryEmail(v) -> "邮箱格式不正确"
                                    else -> null
                                }
                                if (emailError == null) onChangeMyMemoryEmail(v)
                            },
                            singleLine = true,
                            label = { Text("MyMemory 邮箱（可选）") },
                            placeholder = { Text("name@example.com") },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            "仅用于 MyMemory 接口的 de 参数；填写后每日免费额度约从 5000 字提升至 50000 字，留空则不填。",
                            color = LyTextSecondary,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                        emailError?.let {
                            Text(it, color = DangerColor, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
            }

            SectionLabel("AI 模型供应商（内置预设，填 Key 即用）")
            SettingsCard {
                config.providers.forEachIndexed { idx, provider ->
                    val hasKey = config.hasKey(provider.id)
                    val selected = config.activeEngineId == provider.id
                    val subtitle = buildString {
                        append(provider.model.ifBlank { provider.displayHost })
                        append(" · ")
                        append(if (hasKey) maskedKeyFor(provider.id) else "未填 Key")
                        if (provider.isCustom) append(" · 自定义")
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (hasKey) onSelectEngine(provider.id) else editingProvider = provider
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    provider.name,
                                    color = LyText,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (selected) {
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        "当前",
                                        color = LyAccent,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(LyAccent.copy(alpha = 0.14f))
                                            .padding(horizontal = 6.dp, vertical = 1.dp),
                                    )
                                }
                            }
                            Text(
                                subtitle,
                                color = if (hasKey) LyAccent else LyTextSecondary,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                        Text(
                            "配置",
                            color = LyAccent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { editingProvider = provider }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                        )
                        LyIcon(LyIcons.Chevron, null, LyTextTertiary, size = 16.dp)
                    }
                    SettingsDivider()
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .clickable { addingCustom = true }
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LyIcon(LyIcons.Add, null, LyAccent, size = 18.dp)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "添加自定义供应商（名称 / API 地址 / Key / 模型）",
                        color = LyAccent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }

            SectionLabel("翻译并发与多供应商回退")
            SettingsCard(Modifier.padding(top = 8.dp)) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("单批次并发", color = LyText, fontSize = 15.sp, modifier = Modifier.weight(1f))
                        Text("${config.effectiveConcurrency()} 路", color = LyAccent, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    }
                    androidx.compose.material3.Slider(
                        value = config.effectiveConcurrency().toFloat(),
                        onValueChange = { onChangeConcurrency(Math.round(it)) },
                        valueRange = TranslateLimits.MIN_CONCURRENCY.toFloat()..TranslateLimits.MAX_CONCURRENCY.toFloat(),
                        steps = TranslateLimits.MAX_CONCURRENCY - TranslateLimits.MIN_CONCURRENCY - 1,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "越高越快，但可能触发服务商限流；默认 ${TranslateLimits.DEFAULT_CONCURRENCY} 路。只影响本地请求拆分，不绕过供应商额度。",
                        color = LyTextSecondary, fontSize = 12.sp,
                    )
                }
                SettingsDivider()
                Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text("主引擎失败后按顺序回退（最多 ${TranslateLimits.MAX_FALLBACKS} 个）", color = LyText, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Text("只显示免费引擎和已配置 Key 的 AI；未配置的服务不会被调用。", color = LyTextSecondary, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
                }
                val fallbackCandidates = buildList {
                    FreeTranslateEngine.entries.forEach { add(it.id to it.label) }
                    config.providers.filter { config.hasKey(it.id) }.forEach { add(it.id to it.name) }
                }.filter { it.first != config.activeEngineId }
                fallbackCandidates.forEachIndexed { idx, (id, label) ->
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            val checked = id in config.fallbackEngineIds
                            val next = if (checked) config.fallbackEngineIds - id
                            else (config.fallbackEngineIds + id).distinct().take(TranslateLimits.MAX_FALLBACKS)
                            onChangeFallbackEngines(next)
                        }.padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        androidx.compose.material3.Checkbox(
                            checked = id in config.fallbackEngineIds,
                            onCheckedChange = { checked ->
                                val next = if (checked) (config.fallbackEngineIds + id).distinct().take(TranslateLimits.MAX_FALLBACKS)
                                else config.fallbackEngineIds - id
                                onChangeFallbackEngines(next)
                            },
                        )
                        Text(label, color = LyText, fontSize = 14.sp, modifier = Modifier.weight(1f))
                        if (id in config.fallbackEngineIds) Text(
                            "${config.fallbackEngineIds.indexOf(id) + 1}", color = LyAccent, fontSize = 12.sp,
                        )
                    }
                    if (idx < fallbackCandidates.lastIndex) SettingsDivider()
                }
            }

            Text(
                "API Key 使用系统 AndroidKeyStore 加密存储，界面脱敏展示、不写入日志也不参与明文导出。公网接口强制使用 https://。",
                color = LyTextTertiary,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
            )
            Spacer(Modifier.height(16.dp))
        }
    }

    if (langSheet) {
        LyBottomSheet(title = "选择目标语言", onDismiss = { langSheet = false }) {
            TranslateTargetLang.entries.forEach { lang ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            onChangeTargetLang(lang)
                            langSheet = false
                        }
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(lang.label, color = LyText, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    RadioDot(selected = config.targetLang == lang)
                }
            }
        }
    }

    val editTarget = editingProvider
    if (editTarget != null || addingCustom) {
        ProviderConfigSheet(
            initial = editTarget,
            hasExistingKey = editTarget != null && config.hasKey(editTarget.id),
            maskedExistingKey = editTarget?.let { maskedKeyFor(it.id) } ?: "",
            onDismiss = {
                editingProvider = null
                addingCustom = false
            },
            onSave = { name, baseUrl, model, protocol, newKey ->
                val ok = if (editTarget != null && !editTarget.isCustom) {
                    onSavePreset(editTarget.id, baseUrl, model, newKey)
                } else {
                    onSaveCustom(editTarget?.id, name, baseUrl, model, protocol, newKey)
                }
                if (ok) {
                    if (editTarget != null && (!newKey.isNullOrBlank() || config.hasKey(editTarget.id))) {
                        onSelectEngine(editTarget.id)
                    }
                    editingProvider = null
                    addingCustom = false
                }
                ok
            },
            onDelete = if (editTarget?.isCustom == true) {
                {
                    onDeleteCustom(editTarget.id)
                    editingProvider = null
                }
            } else null,
            onClearKey = if (editTarget != null && config.hasKey(editTarget.id)) {
                {
                    onClearKey(editTarget.id)
                    editingProvider = null
                }
            } else null,
            onTest = onTestConnection,
        )
    }

    if (customColorSheet) {
        CustomMarkColorSheet(
            initialHex = config.customMarkColorHex ?: config.accentColor.lightCss,
            onDismiss = { customColorSheet = false },
            onConfirm = { hex ->
                onChangeCustomMarkColor(hex)
                customColorSheet = false
            },
        )
    }
}

@Composable
private fun TranslateToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = LyText, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = LyTextSecondary, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = LyAccent,
            ),
        )
    }
}

@Composable
private fun CustomMarkColorSheet(
    initialHex: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var hexText by remember { mutableStateOf(initialHex.uppercase()) }
    val parsed = TranslateMarkColor.parseHex(hexText)
    val previewColor = parsed?.let { Color(it) } ?: LyAccent
    val quickHexes = listOf("#0A84FF", "#0D9488", "#D97706", "#7C3AED", "#E11D48", "#16A34A", "#EC4899", "#06B6D4")

    LyBottomSheet(title = "自定义标识颜色", onDismiss = onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                "仅改变下划线、左竖线、背景色与灵动工具栏进度条颜色，不改变网页原文字色。",
                color = LyTextSecondary,
                fontSize = 12.sp,
                lineHeight = 17.sp,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(previewColor)
                        .border(1.5.dp, LyTextTertiary.copy(alpha = 0.4f), CircleShape),
                )
                OutlinedTextField(
                    value = hexText,
                    onValueChange = { hexText = it.take(7) },
                    singleLine = true,
                    label = { Text("HEX 色值（如 #E11D48）") },
                    modifier = Modifier.weight(1f),
                )
            }
            if (parsed == null) {
                Text("请输入 6 位十六进制色值，例如 #FF6B35", color = DangerColor, fontSize = 12.sp)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                quickHexes.forEach { h ->
                    val c = Color(TranslateMarkColor.parseHex(h) ?: 0xFF0A84FFL)
                    Box(
                        Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(c)
                            .clickable { hexText = h },
                    )
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("取消") }
                Spacer(Modifier.width(8.dp))
                Button(
                    enabled = parsed != null,
                    onClick = { TranslateMarkColor.normalizeHex(hexText)?.let(onConfirm) },
                    colors = ButtonDefaults.buttonColors(containerColor = LyAccent),
                ) {
                    Text("应用标识色")
                }
            }
        }
    }
}

@Composable
private fun DisplayModeSegment(mode: TranslateDisplayMode, onChange: (TranslateDisplayMode) -> Unit) {
    val palette = LocalLyPalette.current
    Row(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(palette.field)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        TranslateDisplayMode.entries.forEach { item ->
            val active = item == mode
            Box(
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (active) LyAccent else Color.Transparent)
                    .clickable { onChange(item) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    item.label,
                    color = if (active) Color.White else LyTextSecondary,
                    fontSize = 13.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
        }
    }
}

@Composable
private fun RadioDot(selected: Boolean) {
    if (selected) {
        Box(
            Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(LyAccent),
            contentAlignment = Alignment.Center,
        ) {
            LyIcon(LyIcons.Check, null, Color.White, size = 14.dp)
        }
    } else {
        Box(
            Modifier
                .size(22.dp)
                .clip(CircleShape)
                .border(1.5.dp, LyTextTertiary.copy(alpha = 0.55f), CircleShape),
        )
    }
}

@Composable
private fun ProviderConfigSheet(
    initial: AiProviderConfig?,
    hasExistingKey: Boolean,
    maskedExistingKey: String,
    onDismiss: () -> Unit,
    onSave: (name: String, baseUrl: String, model: String, protocol: TranslateProtocol, apiKey: String?) -> Boolean,
    onDelete: (() -> Unit)?,
    onClearKey: (() -> Unit)?,
    onTest: suspend (AiProviderConfig, String) -> ConnectionTestResult,
) {
    val isCustom = initial == null || initial.isCustom
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var baseUrl by remember { mutableStateOf(initial?.baseUrl ?: "https://") }
    var model by remember { mutableStateOf(initial?.model ?: "") }
    var protocol by remember { mutableStateOf(initial?.protocol ?: TranslateProtocol.OPENAI_COMPAT) }
    var apiKey by remember { mutableStateOf("") }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<ConnectionTestResult?>(null) }
    var saveError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    val urlCheck = TranslateUrlPolicy.validate(baseUrl)
    val canSave = urlCheck is UrlValidation.Valid && model.isNotBlank() && (!isCustom || name.isNotBlank())

    LyBottomSheet(
        title = if (initial == null) "添加自定义供应商" else "配置 ${initial.name}",
        onDismiss = onDismiss,
        maxHeightFraction = 0.88f,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (isCustom) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text("供应商名称") },
                    placeholder = { Text("例如 我的中转站") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            OutlinedTextField(
                value = baseUrl,
                onValueChange = { baseUrl = it; testResult = null },
                singleLine = true,
                label = { Text("API 地址（Base URL）") },
                placeholder = { Text("https://api.example.com/v1") },
                modifier = Modifier.fillMaxWidth(),
            )
            when (urlCheck) {
                is UrlValidation.Invalid -> Text(urlCheck.reason, color = DangerColor, fontSize = 12.sp)
                is UrlValidation.Valid -> urlCheck.localHttpWarning?.let {
                    Text(it, color = Color(0xFFD97706), fontSize = 12.sp)
                }
            }
            OutlinedTextField(
                value = model,
                onValueChange = { model = it; testResult = null },
                singleLine = true,
                label = { Text("模型名称") },
                placeholder = { Text("例如 gpt-4o-mini / deepseek-chat") },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = apiKey,
                onValueChange = { apiKey = it; testResult = null; saveError = null },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                label = { Text(if (hasExistingKey) "API Key（留空保持已保存：$maskedExistingKey）" else "API Key") },
                placeholder = { Text("sk-...") },
                modifier = Modifier.fillMaxWidth(),
            )
            if (isCustom) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TranslateProtocol.entries.forEach { p ->
                        val active = p == protocol
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) LyAccent else LyField)
                                .clickable { protocol = p }
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                        ) {
                            Text(p.label, color = if (active) Color.White else LyText, fontSize = 12.sp)
                        }
                    }
                }
            }

            testResult?.let { r ->
                Text(
                    r.message,
                    color = if (r.ok) OkColor else DangerColor,
                    fontSize = 12.sp,
                )
            }
            saveError?.let { Text(it, color = DangerColor, fontSize = 12.sp) }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    enabled = !testing && canSave && (apiKey.isNotBlank() || hasExistingKey),
                    onClick = {
                        testing = true
                        testResult = null
                        val probe = AiProviderConfig(
                            id = initial?.id ?: "probe",
                            name = name.ifBlank { initial?.name ?: "自定义供应商" },
                            baseUrl = baseUrl.trim(),
                            model = model.trim(),
                            protocol = protocol,
                            isCustom = isCustom,
                        )
                        scope.launch {
                            val res = withContext(Dispatchers.IO) { onTest(probe, apiKey.trim()) }
                            testResult = res
                            testing = false
                        }
                    },
                    modifier = Modifier.weight(1f).height(46.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text(if (testing) "测试中…" else "测试连通", fontSize = 14.sp)
                }
                Button(
                    enabled = canSave,
                    onClick = {
                        val keyToSave = apiKey.trim().takeIf { it.isNotEmpty() }
                        val ok = onSave(name.trim(), baseUrl.trim(), model.trim(), protocol, keyToSave)
                        if (!ok) saveError = "加密保存 Key 失败，请重试"
                    },
                    modifier = Modifier.weight(1f).height(46.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = LyAccent, contentColor = Color.White),
                ) {
                    Text("保存", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            if (onClearKey != null || onDelete != null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    onClearKey?.let {
                        TextButton(onClick = it) { Text("清除 Key", color = DangerColor, fontSize = 13.sp) }
                    }
                    onDelete?.let {
                        TextButton(onClick = it) { Text("删除供应商", color = DangerColor, fontSize = 13.sp) }
                    }
                }
            }
        }
    }
}


/** 0.3.13（设计稿 67）：译文样式（6 种）+ 强调色（6 色）+ 实时效果预览卡片。 */
@Composable
fun TranslateStyleCard(
    style: TranslateTextStyle,
    accent: TranslateAccentColor,
    customMarkHex: String? = null,
    onSelectStyle: (TranslateTextStyle) -> Unit,
    onSelectAccent: (TranslateAccentColor) -> Unit,
    onOpenCustomColor: () -> Unit = {},
) {
    val isDark = LocalLyPalette.current.isDark
    val markPalette: MarkCssPalette = TranslateMarkColor.resolve(accent, customMarkHex)
    val markColor = Color(markPalette.swatchArgb)
    val chipBg = if (isDark) Color(0xFF1E293B) else Color(0xFFF0F6FF)
    val chipBorder = if (isDark) Color(0xFF3A5680) else Color(0xFFBFD9FF)
    val previewBg = if (isDark) markColor.copy(alpha = 0.24f) else markColor.copy(alpha = 0.15f)

    SettingsCard {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            val rows = TranslateTextStyle.entries.chunked(3)
            rows.forEachIndexed { rIdx, rowItems ->
                if (rIdx > 0) Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    rowItems.forEach { item ->
                        val selected = item == style
                        val bg = if (selected) LyAccent else chipBg
                        val border = if (selected) LyAccent else chipBorder
                        val fg = if (selected) Color.White else LyText
                        val lineColor = if (selected) Color.White.copy(alpha = 0.9f) else markColor
                        Column(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(bg)
                                .border(1.dp, border, RoundedCornerShape(12.dp))
                                .clickable { onSelectStyle(item) }
                                .padding(horizontal = 6.dp, vertical = 9.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                item.label,
                                color = fg,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(5.dp))
                            StyleChipPreviewGlyph(item, lineColor, fg)
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("标识颜色", color = LyText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text(
                    "仅改标识，文字不变色 · ${markPalette.label}",
                    color = markColor,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                TranslateAccentColor.entries.forEach { c ->
                    val swatch = Color(c.swatchArgb)
                    val selected = !markPalette.isCustom && c == accent
                    Box(
                        Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .then(
                                if (selected) Modifier.border(2.dp, swatch, CircleShape).padding(3.dp)
                                else Modifier.padding(3.dp),
                            )
                            .clip(CircleShape)
                            .background(swatch)
                            .clickable { onSelectAccent(c) },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (selected) {
                            Text("✓", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                // 独立自定义标识色入口（+）
                Box(
                    Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .then(
                            if (markPalette.isCustom) Modifier.border(2.dp, markColor, CircleShape).padding(3.dp)
                            else Modifier.border(1.5.dp, LyTextTertiary.copy(alpha = 0.6f), CircleShape).padding(2.dp),
                        )
                        .clip(CircleShape)
                        .background(if (markPalette.isCustom) markColor else Color.Transparent)
                        .clickable { onOpenCustomColor() },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (markPalette.isCustom) "✓" else "+",
                        color = if (markPalette.isCustom) Color.White else LyTextSecondary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (isDark) Color(0xFF151E2E) else Color(0xFFF6FAFF))
                    .border(1.dp, chipBorder.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
                    .padding(12.dp),
            ) {
                Column(Modifier.fillMaxWidth()) {
                    Text(
                        "Home · All issues · Projects",
                        color = LyTextSecondary,
                        fontSize = 12.sp,
                    )
                    Spacer(Modifier.height(7.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        listOf("首页", "所有问题", "项目").forEach { word ->
                            TranslateSampleWord(
                                text = word,
                                style = style,
                                markColor = markColor,
                                previewBg = previewBg,
                            )
                        }
                    }
                    Spacer(Modifier.height(7.dp))
                    Text(
                        "译文沿用网页原文字色，标识线紧贴文字且随字宽自适应",
                        color = LyTextTertiary,
                        fontSize = 11.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun StyleChipPreviewGlyph(style: TranslateTextStyle, lineColor: Color, textColor: Color) {
    when (style) {
        TranslateTextStyle.BACKGROUND -> Box(
            Modifier
                .width(42.dp)
                .height(7.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(lineColor.copy(alpha = 0.55f)),
        )
        TranslateTextStyle.DASHED -> Canvas(Modifier.width(44.dp).height(7.dp)) {
            drawLine(
                color = lineColor,
                start = Offset(0f, size.height / 2f),
                end = Offset(size.width, size.height / 2f),
                strokeWidth = 2.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 3.dp.toPx()), 0f),
            )
        }
        TranslateTextStyle.SOLID -> Canvas(Modifier.width(44.dp).height(7.dp)) {
            drawLine(
                color = lineColor,
                start = Offset(0f, size.height / 2f),
                end = Offset(size.width, size.height / 2f),
                strokeWidth = 2.dp.toPx(),
            )
        }
        TranslateTextStyle.DOTTED -> Canvas(Modifier.width(44.dp).height(7.dp)) {
            drawLine(
                color = lineColor,
                start = Offset(0f, size.height / 2f),
                end = Offset(size.width, size.height / 2f),
                strokeWidth = 2.2.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 3.dp.toPx()), 0f),
            )
        }
        TranslateTextStyle.LEFT_BAR -> Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(3.dp).height(9.dp).clip(RoundedCornerShape(2.dp)).background(lineColor))
            Spacer(Modifier.width(4.dp))
            Box(Modifier.width(26.dp).height(2.dp).background(lineColor.copy(alpha = 0.5f)))
        }
        TranslateTextStyle.NONE -> Box(Modifier.height(10.dp), contentAlignment = Alignment.Center) { Text("Aa", color = textColor.copy(alpha = 0.75f), fontSize = 10.sp, lineHeight = 10.sp, fontWeight = FontWeight.Medium) }
    }
}

/** 0.3.14：预览短词紧贴标识线（文字保持 LyText 原色，线宽随字宽自适应且紧贴文字）。 */
@Composable
private fun TranslateSampleWord(
    text: String,
    style: TranslateTextStyle,
    markColor: Color,
    previewBg: Color,
) {
    when (style) {
        TranslateTextStyle.BACKGROUND -> Box(
            Modifier
                .clip(RoundedCornerShape(4.dp))
                .background(previewBg)
                .padding(horizontal = 4.dp, vertical = 1.dp),
        ) {
            Text(text, color = LyText, fontSize = 13.sp, lineHeight = 17.sp)
        }
        TranslateTextStyle.LEFT_BAR -> Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(2.5.dp).height(15.dp).clip(RoundedCornerShape(2.dp)).background(markColor))
            Spacer(Modifier.width(5.dp))
            Text(text, color = LyText, fontSize = 13.sp, lineHeight = 17.sp)
        }
        TranslateTextStyle.DASHED, TranslateTextStyle.SOLID, TranslateTextStyle.DOTTED -> Column(
            Modifier.width(androidx.compose.foundation.layout.IntrinsicSize.Max),
        ) {
            Text(text, color = LyText, fontSize = 13.sp, lineHeight = 16.sp)
            Canvas(Modifier.fillMaxWidth().height(2.dp)) {
                val effect = when (style) {
                    TranslateTextStyle.DASHED -> PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 2.5.dp.toPx()), 0f)
                    TranslateTextStyle.DOTTED -> PathEffect.dashPathEffect(floatArrayOf(1.8.dp.toPx(), 2.2.dp.toPx()), 0f)
                    else -> null
                }
                drawLine(
                    color = markColor,
                    start = Offset(0f, size.height / 2f),
                    end = Offset(size.width, size.height / 2f),
                    strokeWidth = (if (style == TranslateTextStyle.DOTTED) 1.8.dp else 1.5.dp).toPx(),
                    pathEffect = effect,
                )
            }
        }
        TranslateTextStyle.NONE -> Text(text, color = LyText, fontSize = 13.sp, lineHeight = 17.sp)
    }
}

/** 0.3.12：网页翻译底部轻量状态浮条（设计稿 65）。 */
@Composable
fun TranslateStatusBar(
    state: PageTranslateState,
    faded: Boolean = false,
    onToggleMode: () -> Unit,
    onOpenSettings: () -> Unit,
    onRestore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!state.active) return
    val glass = LocalGlass.current.enabled
    GlassSurface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .alpha(if (faded) 0.25f else 1f),
        shape = RoundedCornerShape(22.dp),
        style = if (glass) GlassStyle.Sheet else GlassStyle.Card,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(LyAccent),
                contentAlignment = Alignment.Center,
            ) {
                LyIcon(LyIcons.Translate, null, Color.White, size = 15.dp)
            }
            Spacer(Modifier.width(8.dp))
            Text(
                state.statusText,
                color = if (state.error != null) DangerColor else LyText,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onToggleMode),
            )
            Text(
                "设置",
                color = LyTextSecondary,
                fontSize = 13.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onOpenSettings)
                    .padding(horizontal = 8.dp, vertical = 5.dp),
            )
            Spacer(Modifier.width(4.dp))
            Box(
                Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(LyAccent.copy(alpha = 0.14f))
                    .clickable(onClick = onRestore)
                    .padding(horizontal = 11.dp, vertical = 5.dp),
            ) {
                Text("还原", color = LyAccent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
