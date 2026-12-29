package com.seleneling.browser.ui.components

import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seleneling.browser.ui.glass.GlassStyle
import com.seleneling.browser.ui.glass.GlassSurface
import com.seleneling.browser.ui.icons.LyIcon
import com.seleneling.browser.ui.icons.LyIcons
import com.seleneling.browser.ui.theme.LyAccent
import com.seleneling.browser.ui.theme.LyBackground
import com.seleneling.browser.ui.theme.LyDivider
import com.seleneling.browser.ui.theme.LyText
import com.seleneling.browser.ui.theme.LyTextSecondary
import com.seleneling.browser.ui.theme.LyTextTertiary

/** 全屏页：左上角返回 + 居中标题。[onWallpaper] 为 true 时标题加浅色托底保证可读。 */
@Composable
fun FullPage(
    title: String,
    onBack: () -> Unit,
    onWallpaper: Boolean = false,
    /** 右上角操作（如脚本管理的「＋」）。 */
    action: (@Composable () -> Unit)? = null,
    /** 0.4.0：自定义标题区域（下载页标题行变搜索框）。 */
    titleContent: (@Composable () -> Unit)? = null,
    /** 0.4.0：自定义标题右侧为操作留出的宽度；null 沿用旧版 132dp。 */
    titleEndPadding: Dp? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    BackHandler(onBack = onBack)
    // 背景铺到屏幕底（含导航栏区域）；内容只在顶部让出状态栏，底栏让位由各页自己做。
    Box(Modifier.fillMaxSize().then(if (onWallpaper) Modifier else Modifier.background(LyBackground))) {
    Column(Modifier.fillMaxSize().windowInsetsPadding(LyInsets.topBars)) {
        Box(Modifier.fillMaxWidth().height(56.dp)) {
            IconButton(onClick = onBack, modifier = Modifier.align(Alignment.CenterStart).padding(start = 4.dp)) {
                LyIcon(LyIcons.Back, "返回", LyText, size = 28.dp)
            }
            Box(
                Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .padding(start = 48.dp, end = titleEndPadding ?: if (action != null) 132.dp else 48.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (titleContent != null) {
                    titleContent()
                } else {
                    Backing(onWallpaper, shape = RoundedCornerShape(10.dp)) {
                        Text(
                            title, color = LyText, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }
            if (action != null) Box(Modifier.align(Alignment.CenterEnd).padding(end = 2.dp)) { action() }
        }
        content()
    }
    }
}

/** 壁纸上的浅色半透明托底（白 ~0.6）。没有壁纸时不画。 */
@Composable
fun Backing(
    enabled: Boolean,
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = RoundedCornerShape(8.dp),
    content: @Composable () -> Unit,
) {
    if (!enabled) {
        Box(modifier) { content() }
    } else {
        GlassSurface(modifier, shape, GlassStyle.Backing, solidColor = Color.White.copy(alpha = 0.62f), shadow = false) { content() }
    }
}

@Composable
fun SectionLabel(text: String, onWallpaper: Boolean = false, modifier: Modifier = Modifier) {
    Backing(onWallpaper, modifier.padding(start = 14.dp, top = 14.dp, bottom = 6.dp), RoundedCornerShape(6.dp)) {
        Text(text, color = if (onWallpaper) LyText else LyTextSecondary, fontSize = 13.sp,
            modifier = Modifier.padding(horizontal = if (onWallpaper) 6.dp else 0.dp, vertical = 1.dp))
    }
}

@Composable
fun SettingsCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    GlassSurface(modifier.fillMaxWidth().padding(horizontal = 14.dp), RoundedCornerShape(22.dp), GlassStyle.Card) {
        Column(Modifier.fillMaxWidth()) { content() }
    }
}

@Composable
fun SettingsDivider() {
    HorizontalDivider(Modifier.padding(start = 20.dp, end = 16.dp), color = LyDivider.copy(alpha = 0.9f))
}

@Composable
fun SettingsValueRow(label: String, value: String?, enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 62.dp).clickable(enabled = enabled, onClick = onClick)
            .padding(start = 20.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label, color = LyText, fontSize = 17.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis, softWrap = false,
        )
        if (value != null) {
            Text(
                value, color = LyTextTertiary, fontSize = 16.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End,
                modifier = Modifier.weight(1f, fill = true).padding(start = 12.dp),
            )
        } else {
            Spacer(Modifier.weight(1f))
        }
        LyIcon(LyIcons.Chevron, null, LyTextTertiary, Modifier.padding(start = 2.dp), size = 20.dp)
    }
}

@Composable
fun SettingsSwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 62.dp).clickable { onCheckedChange(!checked) }
            .padding(start = 20.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = LyText, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange, colors = lySwitchColors())
    }
}

/** 开关下方说明（设计稿 54：WebRTC 12sp）。 */
@Composable
fun SettingsCaption(text: String, size: androidx.compose.ui.unit.TextUnit = 12.sp) {
    Text(
        text,
        color = LyTextSecondary,
        fontSize = size,
        lineHeight = 16.sp,
        modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, bottom = 12.dp),
    )
}

/**
 * 关闭态开关（设计评审）：浅色轨 #EAF2FF、白钮、浅蓝描边环 #B5D4FF；
 * 深色轨 #1E2C42（与脚本面板深色浅蓝色块同一色）、白钮、描边环 #5A7A9E。
 * 禁用态（未录入指纹）走同一套，不用灰。
 */
object LySwitchOff {
    val LightTrack = Color(0xFFEAF2FF)
    val LightRing = Color(0xFFB5D4FF)
    val DarkTrack = Color(0xFF1E2C42)
    val DarkRing = Color(0xFF5A7A9E)
    val track: Color @Composable get() = if (com.seleneling.browser.ui.theme.LocalLyPalette.current.isDark) DarkTrack else LightTrack
    val ring: Color @Composable get() = if (com.seleneling.browser.ui.theme.LocalLyPalette.current.isDark) DarkRing else LightRing
}

@Composable
fun lySwitchColors() = SwitchDefaults.colors(
    checkedThumbColor = Color.White,
    checkedTrackColor = LyAccent,
    checkedBorderColor = LyAccent,
    uncheckedThumbColor = Color.White,
    uncheckedTrackColor = LySwitchOff.track,
    uncheckedBorderColor = LySwitchOff.ring,
    disabledCheckedThumbColor = Color.White,
    disabledCheckedTrackColor = LySwitchOff.track,
    disabledCheckedBorderColor = LySwitchOff.ring,
    disabledUncheckedThumbColor = Color.White,
    disabledUncheckedTrackColor = LySwitchOff.track,
    disabledUncheckedBorderColor = LySwitchOff.ring,
)

/** 选项弹层（设计稿 05）的一行：文字 + 右侧单选圈。 */
@Composable
fun OptionRow(
    label: String, selected: Boolean, enabled: Boolean = true, showDivider: Boolean = true,
    /** 0.2.9：可选的一行说明（设计稿 24）。 */
    caption: String? = null,
    onClick: () -> Unit,
) {
    Column {
        Row(
            Modifier.fillMaxWidth().height(if (caption != null) 72.dp else 64.dp).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(label, color = if (enabled) LyText else LyTextTertiary, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, softWrap = false)
                if (caption != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(caption, color = LyTextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            RadioButton(selected = selected, onClick = null, enabled = enabled,
                colors = RadioButtonDefaults.colors(selectedColor = LyAccent, unselectedColor = LyTextSecondary))
        }
        if (showDivider) HorizontalDivider(color = LyDivider)
    }
}

/** 快捷中心子页面的简单列表行（标题 + 副标题）。 */
@Composable
fun ListRow(title: String, subtitle: String?, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp)) {
        Text(title, color = LyText, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        subtitle?.let {
            Spacer(Modifier.height(2.dp))
            Text(it, color = LyTextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun EmptyHint(text: String) {
    Box(Modifier.fillMaxWidth().padding(vertical = 28.dp), contentAlignment = Alignment.Center) {
        Text(text, color = LyTextSecondary, fontSize = 15.sp)
    }
}

