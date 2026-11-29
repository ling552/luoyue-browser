package com.seleneling.browser.ui.settings

import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.seleneling.browser.navigation.AddressInput
import com.seleneling.browser.settings.BrowserSettings
import com.seleneling.browser.settings.HomePageMode
import com.seleneling.browser.settings.ToolbarPosition
import com.seleneling.browser.ui.components.OptionRow
import com.seleneling.browser.ui.theme.ThemeMode

/*
 * 「主页 / 主题 / 工具栏位置」三项的选项内容（开发维护，0.2.1）。
 * 这三项会真正切换界面（新标签页内容、深浅色、工具栏上/下），由 SettingsOptionSheet 调用。
 */

@Composable
fun HomePageOptions(
    settings: BrowserSettings,
    onUpdate: ((BrowserSettings) -> BrowserSettings) -> Unit,
    onDismiss: () -> Unit,
) {
    var dialog by remember { mutableStateOf(false) }
    val all = HomePageMode.entries
    all.forEachIndexed { i, m ->
        OptionRow(
            if (m == HomePageMode.CUSTOM && settings.customHomeUrl.isNotBlank()) "自定义网址 · ${AddressInput.displayHost(settings.customHomeUrl)}" else m.label,
            settings.homePageMode == m,
            showDivider = i < all.lastIndex,
        ) {
            if (m == HomePageMode.CUSTOM) dialog = true else { onUpdate { it.copy(homePageMode = m) }; onDismiss() }
        }
    }
    if (dialog) {
        var text by remember { mutableStateOf(settings.customHomeUrl.ifBlank { "https://" }) }
        val resolved = AddressInput.resolve(text)?.takeIf { text.contains('.') }
        AlertDialog(
            onDismissRequest = { dialog = false },
            title = { Text("自定义主页") },
            text = { OutlinedTextField(text, { text = it }, singleLine = true, label = { Text("网址") }) },
            confirmButton = {
                TextButton(enabled = resolved != null, onClick = {
                    onUpdate { it.copy(homePageMode = HomePageMode.CUSTOM, customHomeUrl = resolved.orEmpty()) }
                    dialog = false
                    onDismiss()
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { dialog = false }) { Text("取消") } },
        )
    }
}

@Composable
fun ThemeOptions(settings: BrowserSettings, onUpdate: ((BrowserSettings) -> BrowserSettings) -> Unit, onDismiss: () -> Unit) {
    val all = ThemeMode.entries
    all.forEachIndexed { i, m ->
        OptionRow(m.label, settings.themeMode == m, showDivider = i < all.lastIndex) {
            onUpdate { it.copy(themeMode = m) }; onDismiss()
        }
    }
}

@Composable
fun ToolbarPositionOptions(settings: BrowserSettings, onUpdate: ((BrowserSettings) -> BrowserSettings) -> Unit, onDismiss: () -> Unit) {
    val all = com.seleneling.browser.settings.ToolbarChoices.OPTIONS
    val default = BrowserSettings().toolbarChoice
    all.forEachIndexed { i, c ->
        OptionRow(c.label, settings.toolbarChoice == c, showDivider = i < all.lastIndex,
            caption = if (c == default) "默认。${c.caption}" else c.caption) {
            onUpdate { it.withToolbarChoice(c) }; onDismiss()
        }
    }
    if (com.seleneling.browser.settings.ToolbarChoices.dynamicIsOption) {
        androidx.compose.material3.Text(
            com.seleneling.browser.settings.ToolbarChoices.FOOTNOTE,
            color = com.seleneling.browser.ui.theme.LyTextSecondary, fontSize = 13.sp, lineHeight = 18.sp,
            modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 8.dp, bottom = 4.dp),
        )
    }
}

@Composable
fun IslandPositionOptions(settings: BrowserSettings, onUpdate: ((BrowserSettings) -> BrowserSettings) -> Unit, onDismiss: () -> Unit) {
    val all = com.seleneling.browser.settings.IslandPosition.entries
    all.forEachIndexed { i, m ->
        OptionRow(m.label, settings.islandPosition == m, showDivider = i < all.lastIndex) {
            onUpdate { it.copy(islandPosition = m) }; onDismiss()
        }
    }
}

@Composable
fun IslandStyleOptions(settings: BrowserSettings, onUpdate: ((BrowserSettings) -> BrowserSettings) -> Unit, onDismiss: () -> Unit) {
    val all = com.seleneling.browser.settings.IslandStyle.entries
    all.forEachIndexed { i, m ->
        OptionRow(m.label, settings.islandStyle == m, showDivider = i < all.lastIndex) {
            onUpdate { it.copy(islandStyle = m) }; onDismiss()
        }
    }
}
