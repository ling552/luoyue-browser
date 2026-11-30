package com.seleneling.browser.ui.export

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seleneling.browser.export.BackupFormat
import com.seleneling.browser.export.ExportCategory
import com.seleneling.browser.export.ExportSizes
import com.seleneling.browser.export.ExportSummary
import com.seleneling.browser.ui.components.FullPage
import com.seleneling.browser.ui.components.LyInsets
import com.seleneling.browser.ui.components.SettingsCard
import com.seleneling.browser.ui.components.currentCardStyle
import com.seleneling.browser.ui.icons.LyIcon
import com.seleneling.browser.ui.icons.LyIcons
import com.seleneling.browser.ui.theme.LyDivider
import com.seleneling.browser.ui.theme.LyText
import com.seleneling.browser.ui.theme.LyTextSecondary
import com.seleneling.browser.ui.theme.LyTextTertiary
import com.seleneling.browser.ui.vault.VaultColors

object ExportSpec {
    const val TAG_BUTTON = "export-button"
    const val TAG_PASSWORD = "export-password"
    const val TAG_CONFIRM = "export-confirm"
    const val TAG_PASSWORD_SECTION = "export-password-section"
    const val CAPTION = "选择要导出的内容，生成一个 .zip 压缩包"
    const val PASSWORD_HEADER = "加密密码（勾选了密码保险箱）"
    const val PASSWORD_HINT = "至少 8 位。忘记密码就无法恢复保险箱内容，请记好。"
    fun rowTag(c: ExportCategory) = "export-row-${c.id}"

    fun subtitle(c: ExportCategory, s: ExportSummary?): String = when (c) {
        ExportCategory.SETTINGS -> "主题、工具栏、手势、搜索引擎等"
        ExportCategory.WALLPAPER -> "当前壁纸和自定义图片"
        ExportCategory.HISTORY -> "${s?.historyCount?.let { "%,d".format(it) } ?: "—"} 条"
        ExportCategory.BOOKMARKS -> "主页收藏 ${s?.favoriteCount ?: 0} 个 · 书签 ${s?.bookmarkCount ?: 0} 个"
        ExportCategory.VAULT -> "${s?.vaultCount ?: 0} 个账号 · 需设置加密密码"
        ExportCategory.SCRIPTS -> "${s?.scriptCount ?: 0} 个用户脚本及启用状态"
        ExportCategory.TRANSLATE -> "翻译引擎、目标语言与翻译记忆（不含 API Key）"
        ExportCategory.COOKIES -> "网站登录状态（导入后变为会话 Cookie，不含 HttpOnly）"
        ExportCategory.ADBLOCK -> "订阅、自定义规则与白名单"
        ExportCategory.DOWNLOADS -> "下载记录（不含文件本身与隐身记录）"
    }

    fun buttonLabel(selection: Set<ExportCategory>, s: ExportSummary?): String {
        if (selection.isEmpty()) return "请选择要导出的内容"
        val bytes = selection.sumOf { s?.bytes?.get(it) ?: 0L }
        return "导出 ${selection.size} 项 · 约 ${ExportSizes.totalMb(bytes)}"
    }

    fun canExport(selection: Set<ExportCategory>, pw: String, confirm: String, busy: Boolean): Boolean =
        !busy && selection.isNotEmpty() && (ExportCategory.VAULT !in selection || BackupFormat.passwordAcceptable(pw, confirm))
}

/** 设计稿 45：导出数据。 */
@Composable
fun ExportDataScreen(
    summary: ExportSummary?,
    selection: Set<ExportCategory>,
    password: String,
    confirm: String,
    showPassword: Boolean,
    busy: Boolean,
    onToggle: (ExportCategory) -> Unit,
    onPassword: (String) -> Unit,
    onConfirm: (String) -> Unit,
    onToggleShow: () -> Unit,
    onExport: () -> Unit,
    onBack: () -> Unit,
    bottom: (@Composable () -> Unit)? = null,
    onWallpaper: Boolean = false,
) {
    val style = currentCardStyle()
    val blue = VaultColors.blueText(style)
    val warn = VaultColors.warn(style)
    FullPage("导出数据", onBack, onWallpaper) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).windowInsetsPadding(LyInsets.bottomBars).padding(bottom = 96.dp)) {
                com.seleneling.browser.ui.components.SectionLabel(ExportSpec.CAPTION, onWallpaper, Modifier.padding(start = 16.dp))
                SettingsCard {
                    ExportCategory.entries.forEachIndexed { i, c ->
                        val on = c in selection
                        Row(
                            Modifier.fillMaxWidth().height(60.dp).clickable(enabled = !busy) { onToggle(c) }
                                .padding(start = 16.dp, end = 16.dp).testTag(ExportSpec.rowTag(c)),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CheckBox(on, blue)
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(c.title, color = LyText, fontSize = 15.sp, maxLines = 1)
                                Spacer(Modifier.height(2.dp))
                                Text(ExportSpec.subtitle(c, summary), color = if (c == ExportCategory.VAULT) warn else LyTextSecondary,
                                    fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (c == ExportCategory.VAULT) {
                                LyIcon(LyIcons.Lock, null, blue, Modifier.padding(end = 10.dp), size = 16.dp)
                            }
                            Text(summary?.bytes?.get(c)?.let { ExportSizes.label(it) } ?: "…", color = LyTextSecondary, fontSize = 12.sp)
                        }
                        if (i < ExportCategory.entries.lastIndex) androidx.compose.material3.HorizontalDivider(
                            Modifier.padding(start = 50.dp), color = LyDivider.copy(alpha = 0.9f),
                        )
                    }
                }
                if (ExportCategory.VAULT in selection) {
                    Column(Modifier.testTag(ExportSpec.TAG_PASSWORD_SECTION)) {
                        com.seleneling.browser.ui.components.SectionLabel(ExportSpec.PASSWORD_HEADER, onWallpaper, Modifier.padding(start = 16.dp, top = 4.dp))
                        SettingsCard {
                            PasswordRow("密码", password, onPassword, showPassword, ExportSpec.TAG_PASSWORD) {
                                Text(if (showPassword) "隐藏" else "显示", color = blue, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onToggleShow).padding(horizontal = 8.dp, vertical = 8.dp))
                            }
                            androidx.compose.material3.HorizontalDivider(Modifier.padding(start = 16.dp), color = LyDivider.copy(alpha = 0.9f))
                            PasswordRow("确认", confirm, onConfirm, showPassword, ExportSpec.TAG_CONFIRM, null)
                        }
                        com.seleneling.browser.ui.components.Backing(onWallpaper, Modifier.padding(start = 24.dp, end = 16.dp, top = 10.dp), RoundedCornerShape(6.dp)) {
                            Text(ExportSpec.PASSWORD_HINT, color = warn, fontSize = 11.5.sp, modifier = Modifier.padding(horizontal = if (onWallpaper) 6.dp else 6.dp, vertical = 1.dp))
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
                val enabled = ExportSpec.canExport(selection, password, confirm, busy)
                Button(
                    onClick = onExport, enabled = enabled,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(50.dp).testTag(ExportSpec.TAG_BUTTON),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = VaultColors.Blue, contentColor = Color.White,
                        // 设计稿 45：不可点时浅蓝底蓝字，不用灰
                        disabledContainerColor = VaultColors.tile(style), disabledContentColor = blue,
                    ),
                    elevation = null,
                ) { Text(if (busy) "正在导出…" else ExportSpec.buttonLabel(selection, summary), fontSize = 15.sp, fontWeight = FontWeight.Bold) }
            }
            if (bottom != null) Box(Modifier.align(Alignment.BottomCenter).windowInsetsPadding(LyInsets.bottomBars).padding(bottom = 16.dp)) { bottom() }
        }
    }
}

@Composable
internal fun CheckBox(on: Boolean, blue: Color) {
    val shape = RoundedCornerShape(6.dp)
    Box(
        Modifier.size(22.dp).clip(shape)
            .then(if (on) Modifier.background(VaultColors.Blue) else Modifier.border(1.6.dp, blue, shape)),
        contentAlignment = Alignment.Center,
    ) {
        if (on) LyIcon(LyIcons.Check, null, Color.White, size = 16.dp)
    }
}

@Composable
internal fun PasswordRow(
    label: String, value: String, onValue: (String) -> Unit, show: Boolean, tag: String,
    trailing: (@Composable () -> Unit)?,
) {
    Row(Modifier.fillMaxWidth().height(52.dp).padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = LyText, fontSize = 14.sp, modifier = Modifier.width(64.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(if (label == "确认") "再输入一次" else "至少 8 位", color = LyTextTertiary, fontSize = 14.sp)
            BasicTextField(
                value = value, onValueChange = { onValue(it.take(128)) }, singleLine = true,
                textStyle = TextStyle(color = LyText, fontSize = 14.sp, fontWeight = if (show) FontWeight.Normal else FontWeight.Bold),
                cursorBrush = SolidColor(VaultColors.Blue),
                visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation('•'),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth().testTag(tag),
            )
        }
        trailing?.invoke()
    }
}

/** 完成提示（设计稿：Toast 带「分享」）。 */
@Composable
fun ExportDoneBar(fileName: String, onShare: () -> Unit, onDismiss: () -> Unit) {
    val style = currentCardStyle()
    com.seleneling.browser.ui.components.LyCardSurface(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp).testTag("export-done"),
        shape = RoundedCornerShape(16.dp),
    ) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onDismiss).padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("已导出", color = LyText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(fileName, color = LyTextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text("分享", color = VaultColors.blueText(style), fontSize = 14.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onShare).padding(horizontal = 12.dp, vertical = 8.dp))
        }
    }
}
