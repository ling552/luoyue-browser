package com.seleneling.browser.ui.adblock
import androidx.compose.foundation.combinedClickable
import com.seleneling.browser.privacy.adblock.UserRuleKind
import com.seleneling.browser.privacy.adblock.UserRuleLine
import com.seleneling.browser.privacy.adblock.UserRules

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seleneling.browser.privacy.adblock.AdblockCatalog
import com.seleneling.browser.privacy.adblock.AdblockState
import com.seleneling.browser.privacy.adblock.Subscription
import com.seleneling.browser.privacy.adblock.UpdateInterval
import com.seleneling.browser.ui.components.FullPage
import com.seleneling.browser.ui.components.LyBottomSheet
import com.seleneling.browser.ui.components.LyInsets
import com.seleneling.browser.ui.components.SectionLabel
import com.seleneling.browser.ui.components.SettingsCard
import com.seleneling.browser.ui.components.SettingsDivider
import com.seleneling.browser.ui.components.SettingsSwitchRow
import com.seleneling.browser.ui.components.SettingsValueRow
import com.seleneling.browser.ui.theme.LyAccent
import com.seleneling.browser.ui.theme.LyText
import com.seleneling.browser.ui.theme.LyTextSecondary
import com.seleneling.browser.ui.theme.LyTextTertiary
import androidx.compose.foundation.layout.windowInsetsPadding

data class AdblockScreenActions(
    val onEnabled: (Boolean) -> Unit,
    val onWifiOnly: (Boolean) -> Unit,
    val onInterval: (UpdateInterval) -> Unit,
    val onToggleSub: (String, Boolean) -> Unit,
    val onRemoveSub: (String) -> Unit,
    val onRestoreEasyList: () -> Unit,
    val onRefresh: () -> Unit,
    val onOpenRules: () -> Unit,
    val onAddSubscription: () -> Unit,
)

@Composable
fun AdblockSettingsPage(
    state: AdblockState,
    todayBlocked: Int,
    pageBlocked: Int,
    actions: AdblockScreenActions,
    onBack: () -> Unit,
    onWallpaper: Boolean = false,
    undoPreview: Boolean = false,
    undoPreviewMessage: String = "已关闭「知乎 - 有问题…」",
    undoPreviewUrl: String = "https://www.zhihu.com/",
    undoPreviewTitle: String = "知乎",
) {
    FullPage(AdblockCatalog.SETTING_LABEL, onBack, onWallpaper) {
        Column(Modifier.verticalScroll(rememberScrollState()).windowInsetsPadding(LyInsets.bottomBars)) {
            SettingsCard {
                SettingsSwitchRow(AdblockCatalog.SETTING_LABEL, state.enabled, onCheckedChange = actions.onEnabled)
                SettingsDivider()
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 12.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    Stat(formatCount(todayBlocked), "今日已拦截")
                    Stat(formatCount(state.totalRules), "规则总数")
                    Stat(formatCount(pageBlocked), "当前页")
                }
            }
            SectionLabel("订阅", onWallpaper)
            SettingsCard {
                state.subscriptions.forEachIndexed { i, sub ->
                    SubscriptionRow(sub, onToggle = { actions.onToggleSub(sub.id, it) }, onRemove = { actions.onRemoveSub(sub.id) })
                    if (i < state.subscriptions.lastIndex) SettingsDivider()
                }
                SettingsDivider()
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = actions.onAddSubscription) {
                        Text("＋ 添加订阅", color = LyAccent, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    }
                    if (state.subscriptions.none { it.id == AdblockCatalog.EASYLIST_ID || it.url == AdblockCatalog.EASYLIST_URL }) {
                        TextButton(onClick = actions.onRestoreEasyList) {
                            Text("恢复默认", color = LyAccent, fontSize = 13.sp)
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = actions.onRefresh) {
                        Text("立即更新", color = LyAccent, fontSize = 13.sp)
                    }
                }
            }
            SectionLabel("更新间隔", onWallpaper)
            SettingsCard {
                IntervalPicker(state.interval, actions.onInterval)
            }
            Spacer(Modifier.height(8.dp))
            SettingsCard {
                SettingsValueRow("自定义规则", "${com.seleneling.browser.privacy.adblock.UserRules.parse(state.userRules).size} 条") { actions.onOpenRules() }
                SettingsDivider()
                SettingsSwitchRow(AdblockCatalog.WIFI_LABEL, state.wifiOnly, onCheckedChange = actions.onWifiOnly)
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
private fun Stat(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = LyAccent, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Text(label, color = LyTextSecondary, fontSize = 11.sp)
    }
}

@Composable
private fun SubscriptionRow(sub: Subscription, onToggle: (Boolean) -> Unit, onRemove: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp).clickable { confirm = !confirm }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(sub.title, color = LyText, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(sub.url.removePrefix("https://"), color = LyTextSecondary, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val status = subscriptionStatus(sub)
                Text(status.text, color = if (status.error) ColorWarn else LyAccent, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            androidx.compose.material3.Switch(checked = sub.enabled, onCheckedChange = onToggle, colors = com.seleneling.browser.ui.components.lySwitchColors())
        }
        if (confirm) {
            Text("删除此订阅", color = ColorWarn, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp).clickable(onClick = onRemove))
        }
    }
}

private val ColorWarn = androidx.compose.ui.graphics.Color(0xFFE67E22)

data class SubStatus(val text: String, val error: Boolean)

fun subscriptionStatus(sub: Subscription, now: Long = System.currentTimeMillis()): SubStatus {
    val err = sub.lastError
    if (!err.isNullOrBlank()) return SubStatus("更新失败 · $err", true)
    val count = if (sub.ruleCount > 0) " · ${formatCount(sub.ruleCount)} 条" else ""
    val whenText = sub.lastUpdated?.let { relativeUpdated(it, now) } ?: "尚未下载"
    val prefix = if (sub.builtin || sub.id == AdblockCatalog.EASYLIST_ID) "默认 · " else ""
    return SubStatus(prefix + whenText + count, false)
}

fun formatCount(n: Int): String =
    if (n >= 1000) "%,d".format(java.util.Locale.US, n) else n.toString()

fun relativeUpdated(at: Long, now: Long): String {
    val d = (now - at).coerceAtLeast(0L)
    val mins = d / 60_000L
    val text = when {
        mins < 1 -> "刚刚更新"
        mins < 60 -> "${mins} 分钟前更新"
        mins < 24 * 60 -> "${mins / 60} 小时前更新"
        mins < 48 * 60 -> "1 天前更新"
        else -> "${mins / (24 * 60)} 天前更新"
    }
    return text
}

@Composable
private fun IntervalPicker(current: UpdateInterval, onChange: (UpdateInterval) -> Unit) {
    val opts = UpdateInterval.entries
    Row(
        Modifier.fillMaxWidth().padding(12.dp).background(
            androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.04f),
            RoundedCornerShape(10.dp),
        ).padding(4.dp),
    ) {
        opts.forEach { opt ->
            val on = opt == current
            Box(
                Modifier.weight(1f).height(30.dp).padding(horizontal = 1.dp)
                    .background(if (on) LyAccent else androidx.compose.ui.graphics.Color.Transparent, RoundedCornerShape(8.dp))
                    .clickable { onChange(opt) },
                contentAlignment = Alignment.Center,
            ) {
                Text(opt.label, color = if (on) androidx.compose.ui.graphics.Color.White else LyAccent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}

@Composable
fun SiteAdblockSheet(
    host: String,
    blocking: Boolean,
    onToggle: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    LyBottomSheet(title = AdblockCatalog.SETTING_LABEL, onDismiss = onDismiss, trailing = host) {
        SettingsSwitchRow(AdblockCatalog.SITE_TOGGLE_LABEL, blocking, onCheckedChange = onToggle)
        Text(
            if (blocking) "已对本站启用广告拦截" else "已对本站关闭广告拦截",
            color = LyTextSecondary,
            fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        )
        Spacer(Modifier.height(8.dp))
    }
}


@Composable
fun AddSubscriptionSheet(
    initial: String = "",
    error: String? = null,
    busy: Boolean = false,
    onSubmit: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    LyBottomSheet(title = "添加订阅", onDismiss = onDismiss) {
        androidx.compose.foundation.text.BasicTextField(
            value = text,
            onValueChange = { text = it },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            textStyle = androidx.compose.ui.text.TextStyle(color = LyText, fontSize = 15.sp),
            decorationBox = { inner ->
                if (text.isEmpty()) Text("https:// 订阅地址", color = LyTextTertiary, fontSize = 15.sp)
                inner()
            },
        )
        if (!error.isNullOrBlank()) {
            Text(error, color = ColorWarn, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onDismiss, enabled = !busy) { Text("取消", color = LyTextSecondary) }
            TextButton(onClick = { onSubmit(text) }, enabled = !busy && text.isNotBlank()) {
                Text(if (busy) "正在下载…" else "添加", color = LyAccent, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
fun CustomRulesPage(
    text: String,
    onChange: (String) -> Unit,
    onBack: () -> Unit,
    onImport: () -> Unit = {},
    onAddSubscription: () -> Unit = {},
    onWallpaper: Boolean = false,
) {
    var draft by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    val lines = remember(text) { UserRules.parse(text) }
    FullPage("自定义规则", onBack, onWallpaper, action = {
        Row {
            if (selected.isNotEmpty()) {
                TextButton(onClick = {
                    onChange(UserRules.removeAll(text, selected))
                    selected = emptySet()
                }) { Text("删除", color = ColorWarn, fontWeight = FontWeight.Bold, fontSize = 14.sp) }
            }
            TextButton(onClick = onImport) { Text("导入", color = LyAccent, fontWeight = FontWeight.Bold, fontSize = 14.sp) }
        }
    }) {
        SettingsCard {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 10.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.foundation.text.BasicTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    singleLine = true,
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                    textStyle = androidx.compose.ui.text.TextStyle(
                        color = LyText,
                        fontSize = 13.sp,
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    ),
                    decorationBox = { inner ->
                        if (draft.isEmpty()) Text(UserRules.ADD_HINT, color = LyTextTertiary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        inner()
                    },
                )
                Box(
                    Modifier.clip(RoundedCornerShape(10.dp)).background(LyAccent).clickable {
                        val (next, err) = UserRules.add(text, draft)
                        if (err == null) { onChange(next); draft = "" }
                    }.padding(horizontal = 14.dp, vertical = 8.dp),
                ) { Text("添加", color = androidx.compose.ui.graphics.Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Bold) }
            }
        }
        Spacer(Modifier.height(12.dp))
        SettingsCard {
            if (lines.isEmpty()) {
                Text("还没有自定义规则", color = LyTextTertiary, fontSize = 14.sp, modifier = Modifier.padding(20.dp))
            } else {
                lines.forEachIndexed { i, rule ->
                    RuleRow(
                        rule = rule,
                        selected = rule.raw in selected,
                        onToggleSelect = {
                            selected = if (rule.raw in selected) selected - rule.raw else selected + rule.raw
                        },
                        onDelete = { onChange(UserRules.removeAt(text, rule.raw)) },
                    )
                    if (i < lines.lastIndex) SettingsDivider()
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        SettingsCard {
            Box(Modifier.fillMaxWidth().clickable(onClick = onAddSubscription).padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                Text("＋ 添加订阅地址", color = LyAccent, fontSize = 14.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            }
        }
        Spacer(Modifier.height(28.dp))
    }
}

@Composable
private fun RuleRow(rule: UserRuleLine, selected: Boolean, onToggleSelect: () -> Unit, onDelete: () -> Unit) {
    val typeColor = when {
        rule.kind == UserRuleKind.EXCEPTION -> androidx.compose.ui.graphics.Color(0xFF2E8B57)
        rule.kind == UserRuleKind.COMMENT -> LyTextSecondary
        else -> LyAccent
    }
    Column(
        Modifier.fillMaxWidth()
            .background(if (selected) LyAccent.copy(alpha = 0.08f) else androidx.compose.ui.graphics.Color.Transparent)
            .combinedClickable(onClick = { if (selected) onToggleSelect() }, onLongClick = onToggleSelect)
            .padding(horizontal = 20.dp, vertical = 10.dp),
    ) {
        Text(rule.raw, color = if (rule.kind == UserRuleKind.COMMENT) LyTextSecondary else LyText, fontSize = 14.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(rule.kind.label, color = typeColor, fontSize = 10.5.sp)
            if (rule.invalid) {
                Spacer(Modifier.weight(1f))
                Text(rule.invalidReason ?: UserRules.INVALID_REASON, color = ColorWarn, fontSize = 10.5.sp)
            }
        }
    }
}

// helper placeholder replaced below

@Composable
fun SiteProtectionPage(
    blockTrackers: Boolean,
    onBlockTrackers: (Boolean) -> Unit,
    incognitoBlockThirdPartyCookies: Boolean,
    onIncognitoCookies: (Boolean) -> Unit,
    onClearData: () -> Unit,
    onBack: () -> Unit,
    onWallpaper: Boolean = false,
    undoPreview: Boolean = false,
    undoPreviewMessage: String = "已关闭「知乎 - 有问题…」",
    undoPreviewUrl: String = "https://www.zhihu.com/",
    undoPreviewTitle: String = "知乎",
) {
    FullPage("站点防护", onBack, onWallpaper) {
        Column(Modifier.verticalScroll(rememberScrollState()).windowInsetsPadding(LyInsets.bottomBars)) {
            SettingsCard {
                SettingsSwitchRow("拦截跟踪主机", blockTrackers, onCheckedChange = onBlockTrackers)
                SettingsDivider()
                SettingsSwitchRow("隐身时阻止跨站 Cookie", incognitoBlockThirdPartyCookies, onCheckedChange = onIncognitoCookies)
                SettingsDivider()
                SettingsValueRow("清除浏览数据", null, onClick = onClearData)
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}


@Composable
fun PrivacyWebRtcUndoPage(
    adblockOn: Boolean,
    siteProtectionOn: Boolean,
    blockWebRtc: Boolean,
    onWebRtc: (Boolean) -> Unit,
    promptUndo: Boolean,
    onUndo: (Boolean) -> Unit,
    onAdblock: () -> Unit,
    onSiteProtection: () -> Unit,
    onVault: (() -> Unit)?,
    onBack: () -> Unit,
    onWallpaper: Boolean = false,
    undoPreview: Boolean = false,
    undoPreviewMessage: String = "已关闭「知乎 - 有问题…」",
    undoPreviewUrl: String = "https://www.zhihu.com/",
    undoPreviewTitle: String = "知乎",
) {
    FullPage("隐私与防护", onBack, onWallpaper) {
        Column(Modifier.verticalScroll(rememberScrollState()).windowInsetsPadding(LyInsets.bottomBars)) {
            SettingsCard {
                SettingsValueRow(AdblockCatalog.SETTING_LABEL, if (adblockOn) "开启" else "关闭", onClick = onAdblock)
                SettingsDivider()
                SettingsValueRow("站点防护", if (siteProtectionOn) "开启" else "关闭", onClick = onSiteProtection)
                SettingsDivider()
                SettingsSwitchRow(
                    com.seleneling.browser.privacy.WebRtcShield.SETTING_LABEL,
                    blockWebRtc,
                    onCheckedChange = onWebRtc,
                )
                if (onVault != null) {
                    SettingsDivider()
                    SettingsValueRow("密码保险箱", null, onClick = onVault)
                }
            }
            com.seleneling.browser.ui.components.SettingsCaption(
                com.seleneling.browser.privacy.WebRtcShield.SETTING_CAPTION,
                12.sp,
            )
            SectionLabel("标签页", onWallpaper)
            SettingsCard {
                SettingsSwitchRow(
                    com.seleneling.browser.tab.UndoCloseController.SETTING_LABEL,
                    promptUndo,
                    onCheckedChange = onUndo,
                )
            }
            if (undoPreview) {
                Text("预览", color = LyTextSecondary, fontSize = 12.sp, modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 8.dp))
                com.seleneling.browser.ui.components.TabUndoBar(
                    message = undoPreviewMessage,
                    key = "preview",
                    onUndo = {},
                    onTimeout = {},
                    url = undoPreviewUrl,
                    title = undoPreviewTitle,
                    progressOverride = 0.6f,
                    floating = false,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}
