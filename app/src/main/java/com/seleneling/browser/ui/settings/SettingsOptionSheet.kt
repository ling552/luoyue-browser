package com.seleneling.browser.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seleneling.browser.settings.BrowsingDataSelection
import com.seleneling.browser.settings.BrowsingDataType
import com.seleneling.browser.settings.BrowserSettings
import com.seleneling.browser.settings.DesktopModePolicy
import com.seleneling.browser.settings.SearchEngine
import com.seleneling.browser.ui.components.LyBottomSheet
import com.seleneling.browser.ui.components.OptionRow
import com.seleneling.browser.ui.theme.LyAccent
import com.seleneling.browser.ui.theme.LyDivider
import com.seleneling.browser.ui.theme.LyText
import com.seleneling.browser.ui.theme.LyTextSecondary
import com.seleneling.browser.ui.theme.LyTextTertiary

/**
 * 设置选项弹层（设计稿 05），叠在设置页上方并带遮罩。
 * 主页 / 主题 / 工具栏位置只负责写入 [BrowserSettings] 字段；
 * 实际生效（切换主页、深色主题、工具栏位置）由主分支读取同一组字段实现。
 */
@Composable
fun SettingsOptionSheet(
    option: SettingsOption,
    settings: BrowserSettings,
    onUpdate: ((BrowserSettings) -> BrowserSettings) -> Unit,
    onDismiss: () -> Unit,
    onClearData: (BrowsingDataSelection) -> Unit = {},
) {
    var customDialog by remember { mutableStateOf(false) }
    LyBottomSheet(title = option.title, onDismiss = onDismiss) {
        when (option) {
            SettingsOption.SEARCH_ENGINE -> {
                val engines = SearchEngine.entries
                engines.forEachIndexed { i, e ->
                    val isCurrent = settings.searchEngine == e
                    OptionRow(
                        label = if (e == SearchEngine.CUSTOM) "自定义…" else e.label,
                        selected = isCurrent,
                        // 当前引擎置灰不可点；自定义行例外：点它打开的是编辑模板的对话框，
                        // 不是空操作重选，且是唯一编辑入口，置灰会堵住改模板的路。
                        enabled = !isCurrent || e == SearchEngine.CUSTOM,
                        caption = if (isCurrent) "当前默认" else null,
                        showDivider = i < engines.lastIndex,
                    ) {
                        if (e == SearchEngine.CUSTOM) customDialog = true
                        else { onUpdate { it.withDefaultEngine(e) }; onDismiss() }
                    }
                }
            }
            SettingsOption.DESKTOP_MODE -> {
                val all = DesktopModePolicy.entries
                all.forEachIndexed { i, p ->
                    OptionRow(p.label, settings.desktopModePolicy == p, showDivider = i < all.lastIndex) {
                        onUpdate { it.copy(desktopModePolicy = p) }; onDismiss()
                    }
                }
            }
            // 这三项由 开发 维护，内容在 CoreOptions.kt（0.2.1 起真正切换）。
            SettingsOption.HOME_PAGE -> HomePageOptions(settings, onUpdate, onDismiss)
            SettingsOption.THEME -> ThemeOptions(settings, onUpdate, onDismiss)
            SettingsOption.TOOLBAR_POSITION -> ToolbarPositionOptions(settings, onUpdate, onDismiss)
            SettingsOption.ISLAND_POSITION -> IslandPositionOptions(settings, onUpdate, onDismiss)
            SettingsOption.ISLAND_STYLE -> IslandStyleOptions(settings, onUpdate, onDismiss)
            SettingsOption.CLEAR_DATA -> ClearDataContent(
                onCancel = onDismiss,
                onConfirm = { selection ->
                    onClearData(selection)
                    onDismiss()
                },
            )
        }
    }
    if (customDialog) {
        var text by remember { mutableStateOf(settings.customSearchTemplate.ifBlank { "https://" }) }
        AlertDialog(
            onDismissRequest = { customDialog = false },
            title = { Text("自定义搜索引擎") },
            text = {
                OutlinedTextField(text, { text = it }, singleLine = true,
                    label = { Text("网址，用 %s 代表关键词") })
            },
            confirmButton = {
                TextButton(enabled = com.seleneling.browser.settings.CustomSearchTemplate.isValid(text), onClick = {
                    onUpdate { it.withDefaultEngine(SearchEngine.CUSTOM).copy(customSearchTemplate = text.trim()) }
                    customDialog = false
                    onDismiss()
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { customDialog = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun ClearDataContent(
    onCancel: () -> Unit,
    onConfirm: (BrowsingDataSelection) -> Unit,
) {
    var selection by remember { mutableStateOf(BrowsingDataSelection.all) }
    Column(Modifier.fillMaxWidth()) {
        BrowsingDataType.entries.forEachIndexed { index, type ->
            ClearDataRow(
                type = type,
                checked = type in selection.selected,
                showDivider = index < BrowsingDataType.entries.lastIndex,
            ) {
                selection = selection.toggle(type)
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "只清理普通窗口。隐身窗口的 Cookie 与网站数据由独立 Profile / 独立进程在关闭时丢弃，不会被这里清除。",
            color = LyTextTertiary,
            fontSize = 12.sp,
            lineHeight = 17.sp,
            modifier = Modifier.padding(horizontal = 6.dp),
        )
        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onCancel) { Text("取消", color = LyTextSecondary) }
            Spacer(Modifier.size(8.dp))
            Button(
                onClick = { onConfirm(selection) },
                enabled = !selection.isEmpty,
                colors = ButtonDefaults.buttonColors(containerColor = LyAccent),
            ) { Text("清除") }
        }
    }
}

@Composable
private fun ClearDataRow(
    type: BrowsingDataType,
    checked: Boolean,
    showDivider: Boolean,
    onToggle: () -> Unit,
) {
    Column {
        Row(
            Modifier.fillMaxWidth().height(64.dp).clickable(onClick = onToggle)
                .padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(
                checked = checked,
                onCheckedChange = null,
                colors = CheckboxDefaults.colors(checkedColor = LyAccent, uncheckedColor = LyTextSecondary),
            )
            Spacer(Modifier.size(8.dp))
            Column(Modifier.weight(1f)) {
                Text(type.label, color = LyText, fontSize = 17.sp, fontWeight = FontWeight.Medium)
                Text(type.detail, color = LyTextSecondary, fontSize = 12.sp)
            }
        }
        if (showDivider) HorizontalDivider(color = LyDivider)
    }
}
