package com.seleneling.browser.ui.vault

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seleneling.browser.ui.components.FullPage
import com.seleneling.browser.ui.components.LyInsets
import com.seleneling.browser.ui.components.SettingsCard
import com.seleneling.browser.ui.components.SettingsDivider
import com.seleneling.browser.ui.components.currentCardStyle
import com.seleneling.browser.ui.components.lySwitchColors
import com.seleneling.browser.ui.glass.GlassStyle
import com.seleneling.browser.ui.glass.GlassSurface
import com.seleneling.browser.ui.icons.LyIcon
import com.seleneling.browser.ui.icons.LyIcons
import com.seleneling.browser.ui.theme.LyText
import com.seleneling.browser.ui.theme.LyTextSecondary
import com.seleneling.browser.ui.theme.LyTextTertiary
import com.seleneling.browser.vault.VaultCapability
import com.seleneling.browser.vault.VaultEntry
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object VaultSpec {
    const val TAG_LOCK = "vault-lock"
    const val TAG_LOCK_CREDENTIAL = "vault-lock-credential"
    const val TAG_LIST = "vault-list"
    const val TAG_SEARCH = "vault-search"
    const val TAG_FINGERPRINT = "vault-fingerprint-toggle"
    const val TAG_ASK = "vault-ask-toggle"
    const val TAG_NEVER_LINK = "vault-never-link"
    const val TAG_DETAIL = "vault-detail"
    const val TAG_SHOW = "vault-detail-show"
    const val TAG_COPY_PASSWORD = "vault-detail-copy-password"
    const val TAG_DELETE = "vault-detail-delete"
    const val TAG_EDIT = "vault-detail-edit"
    const val COPIED_TOAST = "已复制密码，60 秒后自动清除"

    fun rowTag(id: String) = "vault-row-$id"

    /** 未改过：「保存于 …」；改过（updatedAt > createdAt）：「更新于 …」。不再显示「上次使用」。 */
    fun savedLine(entry: VaultEntry, now: Long = 0L): String {
        val at = if (entry.updatedAt > entry.createdAt) entry.updatedAt else entry.createdAt
        val whenText = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(at))
        val label = if (entry.updatedAt > entry.createdAt) "更新于" else "保存于"
        return "$label $whenText"
    }
}

/** 设计稿 44：锁定页。系统指纹框弹在它上面；「使用锁屏密码」直接走设备凭据。 */
@Composable
fun VaultLockScreen(
    capability: VaultCapability,
    fingerprintOn: Boolean,
    onBack: () -> Unit,
    onUseFingerprint: () -> Unit,
    onUseCredential: () -> Unit,
    onOpenSecuritySettings: () -> Unit,
    onWallpaper: Boolean = false,
) {
    val style = currentCardStyle()
    val blue = VaultColors.blueText(style)
    val useFp = fingerprintOn && capability.canUseFingerprint
    FullPage("密码保险箱", onBack, onWallpaper) {
        Column(
            Modifier.fillMaxSize().testTag(VaultSpec.TAG_LOCK).padding(top = 72.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // 锁图标、标题、说明、指纹同在一张卡片里（玻璃主题不再拆成三块托底）；锁屏密码按钮在卡片外
            SettingsCard {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.size(80.dp).clip(RoundedCornerShape(24.dp)).background(VaultColors.tile(style)), contentAlignment = Alignment.Center) {
                        LyIcon(LyIcons.Lock, null, blue, size = 40.dp)
                    }
                    Spacer(Modifier.height(20.dp))
                    Text("密码保险箱已锁定", color = LyText, fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        when {
                            !capability.canOpenVault -> "手机还没有设置锁屏，保险箱不能打开"
                            useFp -> "验证指纹后查看已保存的账号和密码"
                            else -> "验证锁屏密码后查看已保存的账号和密码"
                        },
                        color = LyTextSecondary, fontSize = 13.sp, textAlign = TextAlign.Center,
                    )
                    if (capability.canOpenVault && useFp) {
                        Spacer(Modifier.height(28.dp))
                        Column(
                            Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onUseFingerprint).padding(12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            LyIcon(LyIcons.Fingerprint, "指纹", blue, size = 64.dp)
                            Spacer(Modifier.height(10.dp))
                            Text("触摸指纹传感器", color = blue, fontSize = 13.sp)
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
            Button(
                onClick = if (capability.canOpenVault) onUseCredential else onOpenSecuritySettings,
                modifier = Modifier.padding(horizontal = 14.dp).fillMaxWidth().height(48.dp).testTag(VaultSpec.TAG_LOCK_CREDENTIAL),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = VaultColors.tile(style), contentColor = blue),
                elevation = null,
            ) { Text(if (capability.canOpenVault) "使用锁屏密码" else "去设置锁屏", fontSize = 15.sp, fontWeight = FontWeight.Bold) }
        }
    }
}

/** 设计稿 43：已保存的密码列表。 */
@Composable
fun VaultListScreen(
    entries: List<VaultEntry>,
    totalCount: Int,
    neverCount: Int,
    query: String,
    onQuery: (String) -> Unit,
    capability: VaultCapability,
    fingerprintOn: Boolean,
    askSave: Boolean,
    onFingerprintChange: (Boolean) -> Unit,
    onAskSaveChange: (Boolean) -> Unit,
    onOpen: (VaultEntry) -> Unit,
    onDelete: (VaultEntry) -> Unit,
    onNeverList: () -> Unit,
    onBack: () -> Unit,
    onWallpaper: Boolean = false,
) {
    val style = currentCardStyle()
    var confirm by remember { mutableStateOf<VaultEntry?>(null) }
    FullPage("密码保险箱", onBack, onWallpaper) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).windowInsetsPadding(LyInsets.bottomBars)
                .padding(bottom = 24.dp).testTag(VaultSpec.TAG_LIST),
        ) {
            Spacer(Modifier.height(8.dp))
            VaultSearchBox(query, onQuery)
            Spacer(Modifier.height(12.dp))
            SettingsCard {
                VaultSwitchRow(
                    "使用指纹解锁",
                    checked = fingerprintOn && capability.canUseFingerprint,
                    enabled = capability.canUseFingerprint,
                    caption = capability.reason,
                    tag = VaultSpec.TAG_FINGERPRINT,
                    onChange = onFingerprintChange,
                )
                SettingsDivider()
                VaultSwitchRow("登录后询问是否保存", askSave, enabled = true, caption = null, tag = VaultSpec.TAG_ASK, onChange = onAskSaveChange)
            }
            com.seleneling.browser.ui.components.SectionLabel(
                if (query.isBlank()) "已保存 $totalCount 个" else "找到 ${entries.size} 个", onWallpaper,
                Modifier.padding(start = 16.dp, top = 4.dp),
            )
            if (entries.isNotEmpty()) {
                SettingsCard {
                    entries.forEachIndexed { i, e ->
                        VaultSwipeRow(onRequestDelete = { confirm = e }) {
                            VaultEntryRow(e, onClick = { onOpen(e) })
                        }
                        if (i < entries.lastIndex) androidx.compose.material3.HorizontalDivider(
                            Modifier.padding(start = 58.dp), color = com.seleneling.browser.ui.theme.LyDivider.copy(alpha = 0.9f),
                        )
                    }
                }
            } else {
                Text(
                    if (query.isBlank()) "登录网站后，可以把账号密码存在这里" else "没有匹配的网址或账号",
                    color = LyTextSecondary, fontSize = 14.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp),
                )
            }
            Text(
                "从不保存的网站（$neverCount）", color = VaultColors.blueText(style), fontSize = 13.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 16.dp, top = 12.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onNeverList)
                    .padding(horizontal = 14.dp, vertical = 8.dp).testTag(VaultSpec.TAG_NEVER_LINK),
            )
        }
    }
    confirm?.let { e ->
        ConfirmDeleteDialog(e.host, e.username, onConfirm = { onDelete(e); confirm = null }, onDismiss = { confirm = null })
    }
}

@Composable
private fun VaultSearchBox(query: String, onQuery: (String) -> Unit) {
    GlassSurface(Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(40.dp), RoundedCornerShape(12.dp), GlassStyle.Card, shadow = false) {
        Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            LyIcon(LyIcons.Search, null, LyTextSecondary, size = 18.dp)
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) Text("搜索网址或账号", color = LyTextSecondary, fontSize = 13.sp)
                BasicTextField(
                    value = query, onValueChange = onQuery, singleLine = true,
                    textStyle = TextStyle(color = LyText, fontSize = 14.sp),
                    cursorBrush = SolidColor(VaultColors.Blue),
                    modifier = Modifier.fillMaxWidth().testTag(VaultSpec.TAG_SEARCH),
                )
            }
            if (query.isNotEmpty()) {
                LyIcon(LyIcons.Clear, "清除", LyTextTertiary, Modifier.clickable { onQuery("") }, size = 18.dp)
            }
        }
    }
}

@Composable
private fun VaultSwitchRow(label: String, checked: Boolean, enabled: Boolean, caption: String?, tag: String, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(enabled = enabled) { onChange(!checked) }
            .padding(start = 16.dp, end = 12.dp, top = 6.dp, bottom = 6.dp).testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            // 未录入指纹：标题仍用正文色，说明行用浅蓝/次要色，开关禁用但不走灰色
            Text(label, color = LyText, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (caption != null) Text(caption, color = if (enabled) LyTextSecondary else VaultColors.blueText(currentCardStyle()), fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled, colors = lySwitchColors())
    }
}

/** 列表只显示网址与账号，绝不以圆点或其它形式露出密码（设计稿 43）。 */
@Composable
private fun VaultEntryRow(e: VaultEntry, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(60.dp).clickable(onClick = onClick).padding(start = 14.dp, end = 12.dp)
            .testTag(VaultSpec.rowTag(e.id)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SitePlate(e.url.ifBlank { e.origin }, e.host, 32.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(e.host, color = LyText, fontSize = 14.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            Text(e.username, color = LyTextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        LyIcon(LyIcons.Chevron, null, LyTextSecondary, size = 20.dp)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VaultSwipeRow(onRequestDelete: () -> Unit, content: @Composable RowScope.() -> Unit) {
    val state = rememberSwipeToDismissBoxState(positionalThreshold = { total -> total * 0.35f })
    val scope = rememberCoroutineScope()
    SwipeToDismissBox(
        state = state,
        backgroundContent = {
            // 只在左滑时露出红色删除键（卡片是半透明玻璃，静止时不能透出红底）
            if (state.dismissDirection != SwipeToDismissBoxValue.EndToStart) return@SwipeToDismissBox
            Row(
                Modifier.fillMaxSize().background(VaultColors.red(currentCardStyle())).padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LyIcon(LyIcons.Delete, null, Color.White, size = 20.dp)
                Spacer(Modifier.size(6.dp))
                Text("删除", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
        },
        enableDismissFromStartToEnd = false,
        onDismiss = { value ->
            if (value == SwipeToDismissBoxValue.EndToStart) onRequestDelete()
            scope.launch { state.snapTo(SwipeToDismissBoxValue.Settled) }
        },
        content = content,
    )
}

@Composable
fun ConfirmDeleteDialog(host: String, username: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val red = VaultColors.red(currentCardStyle())
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("删除此密码？") },
        text = { Text("将从本机保险箱删除 $host 的账号「$username」，无法恢复。") },
        confirmButton = { TextButton(onClick = onConfirm) { Text("删除", color = red, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/** 「从不保存的网站」列表，可移除。 */
@Composable
fun VaultNeverScreen(sites: List<String>, onRemove: (String) -> Unit, onBack: () -> Unit, onWallpaper: Boolean = false) {
    val style = currentCardStyle()
    FullPage("从不保存的网站", onBack, onWallpaper) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 24.dp)) {
            if (sites.isEmpty()) {
                Text("还没有排除的网站", color = LyTextSecondary, fontSize = 14.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp))
            } else {
                SettingsCard {
                    sites.forEachIndexed { i, origin ->
                        val host = com.seleneling.browser.vault.VaultOrigins.hostOf(origin)
                        Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 14.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            SitePlate(origin, host, 28.dp)
                            Spacer(Modifier.width(12.dp))
                            Text(host, color = LyText, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text("移除", color = VaultColors.blueText(style), fontSize = 13.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { onRemove(origin) }.padding(horizontal = 12.dp, vertical = 8.dp))
                        }
                        if (i < sites.lastIndex) SettingsDivider()
                    }
                }
            }
        }
    }
}

/** 设计稿 43b：单条详情。 */
@Composable
fun VaultDetailScreen(
    entry: VaultEntry,
    revealedPassword: String?,
    now: Long,
    onBack: () -> Unit,
    onToggleReveal: () -> Unit,
    onCopyUsername: () -> Unit,
    onCopyPassword: () -> Unit,
    onOpenUrl: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onWallpaper: Boolean = false,
) {
    val style = currentCardStyle()
    val blue = VaultColors.blueText(style)
    FullPage(entry.host, onBack, onWallpaper) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).windowInsetsPadding(LyInsets.bottomBars)
                .padding(bottom = 24.dp).testTag(VaultSpec.TAG_DETAIL),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(4.dp))
            SitePlate(entry.url.ifBlank { entry.origin }, entry.host, 56.dp)
            Spacer(Modifier.height(10.dp))
            Text(entry.host, color = LyText, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Text(entry.url.ifBlank { entry.origin }, color = blue, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 32.dp))
            Spacer(Modifier.height(16.dp))
            SettingsCard {
                DetailRow("账号", entry.username, bold = false) {
                    ActionText("复制", blue, onCopyUsername)
                }
                SettingsDivider()
                DetailRow("密码", revealedPassword ?: VaultColors.MASK, bold = revealedPassword == null) {
                    ActionText(if (revealedPassword == null) "显示" else "隐藏", blue, onToggleReveal, VaultSpec.TAG_SHOW)
                    ActionText("复制", blue, onCopyPassword, VaultSpec.TAG_COPY_PASSWORD)
                }
                SettingsDivider()
                DetailRow("网址", entry.host, bold = false) {
                    ActionText("打开", blue, onOpenUrl)
                }
            }
            Box(Modifier.fillMaxWidth()) {
                com.seleneling.browser.ui.components.SectionLabel(VaultSpec.savedLine(entry, now), onWallpaper, Modifier.padding(start = 16.dp, bottom = 6.dp))
            }
            SettingsCard(Modifier.testTag(VaultSpec.TAG_EDIT)) {
                Box(Modifier.fillMaxWidth().height(52.dp).clickable(onClick = onEdit), contentAlignment = Alignment.Center) {
                    Text("编辑", color = blue, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(12.dp))
            SettingsCard(Modifier.testTag(VaultSpec.TAG_DELETE)) {
                Box(Modifier.fillMaxWidth().height(52.dp).clickable(onClick = onDelete), contentAlignment = Alignment.Center) {
                    Text("删除此密码", color = VaultColors.red(style), fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String, bold: Boolean, actions: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().height(64.dp).padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, color = LyTextSecondary, fontSize = 12.sp)
            Spacer(Modifier.height(4.dp))
            Text(value, color = LyText, fontSize = 15.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        actions()
    }
}

@Composable
private fun ActionText(text: String, color: Color, onClick: () -> Unit, tag: String? = null) {
    Text(
        text, color = color, fontSize = 13.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 10.dp)
            .then(if (tag != null) Modifier.testTag(tag) else Modifier),
    )
}

/** 编辑账号 / 密码。密码留空表示不改。 */
@Composable
fun VaultEditDialog(entry: VaultEntry, onSave: (username: String, password: String?) -> Boolean, onDismiss: () -> Unit) {
    var username by remember(entry.id) { mutableStateOf(entry.username) }
    var password by remember(entry.id) { mutableStateOf("") }
    var error by remember(entry.id) { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("编辑 ${entry.host}") },
        text = {
            Column {
                OutlinedTextField(username, { username = it.take(256); error = null }, singleLine = true, label = { Text("账号") })
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    password, { password = it.take(512); error = null }, singleLine = true,
                    label = { Text("新密码（留空不改）") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                SecureDialogWindow()
                error?.let { Text(it, color = VaultColors.red(currentCardStyle()), fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp)) }
            }
        },
        confirmButton = {
            TextButton(enabled = username.isNotBlank(), onClick = {
                if (onSave(username.trim(), password.ifEmpty { null })) onDismiss() else error = "该网站已有同名账号"
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/** 给 Compose 对话框窗口加上 FLAG_SECURE（独立 Window，不会自动继承 Activity 的标志）。 */
@Composable
internal fun SecureDialogWindow() {
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(view) {
        var p: android.view.ViewParent? = view.parent
        var window: android.view.Window? = null
        while (p != null) {
            if (p is androidx.compose.ui.window.DialogWindowProvider) { window = p.window; break }
            p = p.parent
        }
        com.seleneling.browser.vault.SecureWindow.applyDialog(window, true)
        onDispose { }
    }
}
