package com.seleneling.browser.ui.download

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seleneling.browser.download.DownloadDirectory
import com.seleneling.browser.ui.components.LyBottomSheet
import com.seleneling.browser.ui.theme.LyAccent
import com.seleneling.browser.ui.theme.LyText
import com.seleneling.browser.ui.theme.LyTextSecondary
import com.seleneling.browser.ui.glass.LocalGlass
import com.seleneling.browser.ui.theme.LocalLyPalette

@Composable
fun DownloadDirSheet(
    customTreeUri: String?,
    onDefault: () -> Unit,
    onOther: () -> Unit,
    onDismiss: () -> Unit,
) {
    val defaultSelected = customTreeUri.isNullOrBlank()
    LyBottomSheet(title = DownloadDirectory.SETTING_LABEL, onDismiss = onDismiss) {
        Option(
            title = DownloadDirectory.DEFAULT_OPTION_TITLE,
            caption = DownloadDirectory.DEFAULT_OPTION_CAPTION,
            selected = defaultSelected,
            onClick = onDefault,
        )
        Spacer(Modifier.height(8.dp))
        Option(
            title = DownloadDirectory.OTHER_OPTION_TITLE,
            caption = DownloadDirectory.OTHER_OPTION_CAPTION,
            selected = !defaultSelected,
            onClick = onOther,
        )
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun Option(title: String, caption: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape)
            .then(if (selected) Modifier.border(1.5.dp, LyAccent, shape) else Modifier)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = LyText, fontSize = 14.5.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
            Text(caption, color = LyTextSecondary, fontSize = 11.sp)
        }
        val ring = if (selected) LyAccent else LyTextSecondary
        androidx.compose.foundation.layout.Box(
            Modifier.size(20.dp).clip(CircleShape).border(1.6.dp, ring, CircleShape)
                .then(if (selected) Modifier.background(LyAccent, CircleShape) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) Text("✓", color = Color.White, fontSize = 11.sp)
        }
    }
}
