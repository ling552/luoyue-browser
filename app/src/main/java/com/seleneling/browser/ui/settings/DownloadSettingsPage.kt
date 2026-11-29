package com.seleneling.browser.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.seleneling.browser.download.DownloadDirectory
import com.seleneling.browser.settings.BrowserSettings
import com.seleneling.browser.ui.components.FullPage
import com.seleneling.browser.ui.components.LyInsets
import com.seleneling.browser.ui.components.SettingsCard
import com.seleneling.browser.ui.components.SettingsDivider
import com.seleneling.browser.ui.components.SettingsSwitchRow
import com.seleneling.browser.ui.components.SettingsValueRow
import androidx.compose.foundation.layout.windowInsetsPadding

@Composable
fun DownloadSettingsPage(
    settings: BrowserSettings,
    onPickLocation: () -> Unit,
    onNotify: (Boolean) -> Unit,
    onBack: () -> Unit,
    onWallpaper: Boolean = false,
) {
    FullPage(DownloadDirectory.PAGE_TITLE, onBack, onWallpaper) {
        Column(Modifier.verticalScroll(rememberScrollState()).windowInsetsPadding(LyInsets.bottomBars)) {
            SettingsCard {
                SettingsValueRow(
                    DownloadDirectory.SETTING_LABEL,
                    DownloadDirectory.displayLabel(settings.downloadTreeUri),
                    onClick = onPickLocation,
                )
                SettingsDivider()
                SettingsSwitchRow(
                    DownloadDirectory.NOTIFY_LABEL,
                    settings.notifyOnDownloadComplete,
                    onCheckedChange = onNotify,
                )
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}
