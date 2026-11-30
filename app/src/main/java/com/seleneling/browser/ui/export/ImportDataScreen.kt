package com.seleneling.browser.ui.export

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.window.Dialog
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seleneling.browser.export.BackupPreview
import com.seleneling.browser.export.ExportCategory
import com.seleneling.browser.export.ImportCategoryPreview
import com.seleneling.browser.export.ImportMode
import com.seleneling.browser.export.ImportResult
import com.seleneling.browser.ui.components.FullPage
import com.seleneling.browser.ui.components.LyInsets
import com.seleneling.browser.ui.components.SettingsCard
import com.seleneling.browser.ui.components.currentCardStyle
import com.seleneling.browser.ui.theme.LyDivider
import com.seleneling.browser.ui.theme.LyText
import com.seleneling.browser.ui.theme.LyTextSecondary
import com.seleneling.browser.ui.vault.VaultColors

object ImportSpec {
    const val TAG_PICK = "import-pick-file"
    const val TAG_BUTTON = "import-button"
    const val TAG_PASSWORD = "import-password"
    const val TAG_PASSWORD_SECTION = "import-password-section"
    const val TAG_CONFIRM_DIALOG = "import-confirm-dialog"
    const val TAG_CONFIRM_REPLACE = "import-confirm-replace"
    const val TAG_CONFIRM_ADD = "import-confirm-add"
    const val TAG_CONFIRM_CANCEL = "import-confirm-cancel"
    const val CAPTION = "选择之前导出的 .zip 备份文件，恢复里面的数据"
    const val PASSWORD_HEADER = "备份密码（勾选了密码保险箱）"
    const val PASSWORD_HINT = "导出时设置的加密密码。密码不对就无法恢复保险箱内容，其它内容不受影响。"
    const val CONFIRM_REPLACE_TEXT = "用备份里的数据替换本机数据。所选分类中本机原有的数据会被全部删除，包括备份里没有的内容，只保留备份里的数据，删除后无法恢复。"
    const val CONFIRM_ADD_TEXT = "把备份里的数据加到本机现有数据里。相同的网址、账号或脚本不会重复导入，本机原有的数据全部保留。"
    fun rowTag(c: ExportCategory) = "import-row-${c.id}"

    fun subtitle(p: ImportCategoryPreview): String = when (p.category) {
        ExportCategory.SETTINGS -> "${p.count} 个设置项"
        ExportCategory.WALLPAPER -> "${p.count} 张图片"
        ExportCategory.HISTORY -> "${p.count} 条"
        ExportCategory.BOOKMARKS -> "${p.count} 项（书签、文件夹、稍后阅读）"
        ExportCategory.VAULT -> "${p.count} 个账号 · 需要备份密码"
        ExportCategory.SCRIPTS -> "${p.count} 个用户脚本"
        ExportCategory.TRANSLATE -> "${p.count} 项（配置与翻译记忆，不含 API Key）"
        ExportCategory.COOKIES -> "${p.count} 个 Cookie（导入后变为会话 Cookie）"
        ExportCategory.ADBLOCK -> "${p.count} 项（订阅与规则）"
        ExportCategory.DOWNLOADS -> "${p.count} 条下载记录"
    }

    /** 确认框里本机已有数据的条数文案（与预览副标题同口径；Cookie 是探测值）。 */
    fun existingLabel(c: ExportCategory, n: Int): String = when (c) {
        ExportCategory.SETTINGS -> "$n 个设置项"
        ExportCategory.WALLPAPER -> "$n 张图片"
        ExportCategory.HISTORY -> "$n 条"
        ExportCategory.BOOKMARKS -> "$n 项（书签、文件夹、稍后阅读）"
        ExportCategory.VAULT -> "$n 个账号"
        ExportCategory.SCRIPTS -> "$n 个用户脚本"
        ExportCategory.TRANSLATE -> "$n 项（配置与翻译记忆）"
        ExportCategory.COOKIES -> "$n 个（探测值，实际可能更多）"
        ExportCategory.ADBLOCK -> "$n 项（订阅与规则）"
        ExportCategory.DOWNLOADS -> "$n 条下载记录"
    }

    fun resultLine(result: ImportResult): String {
        if (result.perCategory.isEmpty()) return "没有导入任何内容"
        return result.perCategory.entries.joinToString("、") { (c, n) ->
            when (c) {
                ExportCategory.SETTINGS -> "设置 $n 项"
                ExportCategory.WALLPAPER -> "壁纸 $n 张"
                ExportCategory.HISTORY -> "历史 $n 条"
                ExportCategory.BOOKMARKS -> "书签 $n 项"
                ExportCategory.VAULT -> "保险箱 $n 个账号"
                ExportCategory.SCRIPTS -> "脚本 $n 个"
                ExportCategory.TRANSLATE -> "翻译 $n 项"
                ExportCategory.COOKIES -> "Cookie $n 个"
                ExportCategory.ADBLOCK -> "广告拦截 $n 项"
                ExportCategory.DOWNLOADS -> "下载记录 $n 条"
            }
        }
    }

    fun canImport(selection: Set<ExportCategory>, password: String, busy: Boolean): Boolean =
        !busy && selection.isNotEmpty() && (ExportCategory.VAULT !in selection || password.isNotEmpty())
}

/** 0.3.16：设置 > 数据 > 导入数据。先选备份文件，确认内容后再导入（合并，不清空现有数据）。
 * 0.3.20：本机已有数据时先弹确认框，让用户选“覆盖导入”还是“添加到现有数据”。 */
@Composable
fun ImportDataScreen(
    preview: BackupPreview?,
    selection: Set<ExportCategory>,
    password: String,
    showPassword: Boolean,
    busy: Boolean,
    error: String?,
    done: ImportResult?,
    onPickFile: () -> Unit,
    onToggle: (ExportCategory) -> Unit,
    onPassword: (String) -> Unit,
    onToggleShow: () -> Unit,
    onImport: () -> Unit,
    onBack: () -> Unit,
    onWallpaper: Boolean = false,
    confirmExisting: Map<ExportCategory, Int>? = null,
    onConfirmReplace: () -> Unit = {},
    onConfirmAdd: () -> Unit = {},
    onDismissConfirm: () -> Unit = {},
) {
    val style = currentCardStyle()
    val blue = VaultColors.blueText(style)
    val warn = VaultColors.warn(style)
    FullPage("导入数据", onBack, onWallpaper) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).windowInsetsPadding(LyInsets.bottomBars).padding(bottom = 96.dp)) {
                com.seleneling.browser.ui.components.SectionLabel(ImportSpec.CAPTION, onWallpaper, Modifier.padding(start = 16.dp))
                if (done != null) {
                    SettingsCard {
                        Column(Modifier.fillMaxWidth().padding(16.dp)) {
                            Text("已导入", color = LyText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(6.dp))
                            Text(ImportSpec.resultLine(done), color = LyTextSecondary, fontSize = 13.sp)
                            if (done.mode == ImportMode.REPLACE) {
                                Spacer(Modifier.height(6.dp))
                                Text("已按覆盖方式导入：所选分类的本机原有数据已被备份数据替换。", color = warn, fontSize = 13.sp)
                            }
                            if (done.vaultSkipped > 0) {
                                Spacer(Modifier.height(6.dp))
                                Text("保险箱里有 ${done.vaultSkipped} 条内容不完整，已跳过", color = warn, fontSize = 13.sp)
                            }
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                    Button(
                        onClick = onBack,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(50.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = VaultColors.Blue, contentColor = Color.White),
                        elevation = null,
                    ) { Text("完成", fontSize = 15.sp, fontWeight = FontWeight.Bold) }
                    return@Column
                }
                if (preview == null) {
                    SettingsCard {
                        Column(Modifier.fillMaxWidth().padding(16.dp)) {
                            Text("还没有选择备份文件", color = LyText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(6.dp))
                            Text("备份文件是导出时生成的 .zip（文件名以“落月浏览器-备份-”开头），里面有设置、历史、书签、脚本和加密的密码保险箱。", color = LyTextSecondary, fontSize = 13.sp)
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                    Button(
                        onClick = onPickFile, enabled = !busy,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(50.dp).testTag(ImportSpec.TAG_PICK),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = VaultColors.Blue, contentColor = Color.White),
                        elevation = null,
                    ) { Text(if (busy) "正在读取…" else "选择备份文件", fontSize = 15.sp, fontWeight = FontWeight.Bold) }
                } else {
                    val info = listOfNotNull(
                        preview.appVersionName?.let { "落月浏览器 $it" },
                        preview.createdAt?.let { "导出于 $it" },
                    ).joinToString(" · ")
                    if (info.isNotBlank()) {
                        Text(info, color = LyTextSecondary, fontSize = 12.sp, modifier = Modifier.padding(start = 16.dp, bottom = 8.dp))
                    }
                    SettingsCard {
                        preview.categories.forEachIndexed { i, p ->
                            val on = p.category in selection
                            Row(
                                Modifier.fillMaxWidth().height(60.dp).clickable(enabled = !busy) { onToggle(p.category) }
                                    .padding(start = 16.dp, end = 16.dp).testTag(ImportSpec.rowTag(p.category)),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CheckBox(on, blue)
                                Spacer(Modifier.width(14.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(p.category.title, color = LyText, fontSize = 15.sp, maxLines = 1)
                                    Spacer(Modifier.height(2.dp))
                                    Text(ImportSpec.subtitle(p), color = if (p.category == ExportCategory.VAULT) warn else LyTextSecondary,
                                        fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            if (i < preview.categories.lastIndex) androidx.compose.material3.HorizontalDivider(
                                Modifier.padding(start = 50.dp), color = LyDivider.copy(alpha = 0.9f),
                            )
                        }
                    }
                    if (ExportCategory.VAULT in selection && preview.hasVault) {
                        Column(Modifier.testTag(ImportSpec.TAG_PASSWORD_SECTION)) {
                            com.seleneling.browser.ui.components.SectionLabel(ImportSpec.PASSWORD_HEADER, onWallpaper, Modifier.padding(start = 16.dp, top = 4.dp))
                            SettingsCard {
                                PasswordRow("备份密码", password, onPassword, showPassword, ImportSpec.TAG_PASSWORD) {
                                    Text(if (showPassword) "隐藏" else "显示", color = blue, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onToggleShow).padding(horizontal = 8.dp, vertical = 8.dp))
                                }
                            }
                            com.seleneling.browser.ui.components.Backing(onWallpaper, Modifier.padding(start = 24.dp, end = 16.dp, top = 10.dp), RoundedCornerShape(6.dp)) {
                                Text(ImportSpec.PASSWORD_HINT, color = warn, fontSize = 11.5.sp, modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp))
                            }
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                    val enabled = ImportSpec.canImport(selection, password, busy)
                    Button(
                        onClick = onImport, enabled = enabled,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(50.dp).testTag(ImportSpec.TAG_BUTTON),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = VaultColors.Blue, contentColor = Color.White,
                            disabledContainerColor = VaultColors.tile(style), disabledContentColor = blue,
                        ),
                        elevation = null,
                    ) { Text(if (busy) "正在导入…" else "导入 ${selection.size} 项", fontSize = 15.sp, fontWeight = FontWeight.Bold) }
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = onPickFile, enabled = !busy,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(50.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = VaultColors.tile(style), contentColor = blue),
                        elevation = null,
                    ) { Text("换一个备份文件", fontSize = 15.sp, fontWeight = FontWeight.Bold) }
                }
                if (error != null) {
                    Text(error, color = warn, fontSize = 13.sp, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp))
                }
            }
        }
    }
    if (confirmExisting != null) {
        ImportConfirmDialog(confirmExisting, onConfirmReplace, onConfirmAdd, onDismissConfirm)
    }
}

/** 0.3.20：导入前确认（本机已有数据时弹框，让用户选覆盖还是添加）。 */
@Composable
private fun ImportConfirmDialog(
    existing: Map<ExportCategory, Int>,
    onReplace: () -> Unit,
    onAdd: () -> Unit,
    onDismiss: () -> Unit,
) {
    val style = currentCardStyle()
    val red = VaultColors.red(style)
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier.fillMaxWidth().testTag(ImportSpec.TAG_CONFIRM_DIALOG),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp)) {
                Text("导入前确认", color = LyText, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(10.dp))
                Text("以下分类本机已有数据：", color = LyTextSecondary, fontSize = 13.sp)
                Spacer(Modifier.height(6.dp))
                existing.entries.forEach { (c, n) ->
                    Text("· ${c.title}：${ImportSpec.existingLabel(c, n)}", color = LyText, fontSize = 14.sp)
                }
                if (ExportCategory.COOKIES in existing) {
                    Spacer(Modifier.height(6.dp))
                    Text("Cookie 只能按历史/书签里的网址探测，数量是估计值，实际可能更多；覆盖会删除全部 Cookie。", color = LyTextSecondary, fontSize = 12.sp)
                }
                Spacer(Modifier.height(14.dp))
                Text("覆盖导入", color = LyText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(2.dp))
                Text(ImportSpec.CONFIRM_REPLACE_TEXT, color = LyTextSecondary, fontSize = 13.sp)
                Spacer(Modifier.height(10.dp))
                Text("添加到现有数据", color = LyText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(2.dp))
                Text(ImportSpec.CONFIRM_ADD_TEXT, color = LyTextSecondary, fontSize = 13.sp)
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = onReplace,
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag(ImportSpec.TAG_CONFIRM_REPLACE),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = red, contentColor = Color.White),
                    elevation = null,
                ) { Text("覆盖导入", fontSize = 15.sp, fontWeight = FontWeight.Bold) }
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = onAdd,
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag(ImportSpec.TAG_CONFIRM_ADD),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = VaultColors.Blue, contentColor = Color.White),
                    elevation = null,
                ) { Text("添加到现有数据", fontSize = 15.sp, fontWeight = FontWeight.Bold) }
                Spacer(Modifier.height(4.dp))
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth().testTag(ImportSpec.TAG_CONFIRM_CANCEL),
                ) { Text("取消", color = LyTextSecondary, fontSize = 15.sp) }
            }
        }
    }
}
