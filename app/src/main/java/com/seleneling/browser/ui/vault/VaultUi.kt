package com.seleneling.browser.ui.vault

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seleneling.browser.ui.components.LyCardStyle
import com.seleneling.browser.ui.components.SiteIcon
import com.seleneling.browser.ui.components.currentCardStyle
import com.seleneling.browser.ui.components.faintShadow
import com.seleneling.browser.ui.contextmenu.contextMenuFill
import com.seleneling.browser.ui.contextmenu.letterIconColor
import com.seleneling.browser.ui.home.FavoritesCardColors
import com.seleneling.browser.ui.scripts.ScriptPanelColors
import com.seleneling.browser.ui.theme.LyText
import com.seleneling.browser.ui.theme.LyTextSecondary
import kotlinx.coroutines.delay

/** 设计稿 42–45 的配色：浅蓝底 / 蓝字 / 红字，三套主题都不用灰。 */
object VaultColors {
    val Blue = ScriptPanelColors.Blue
    fun tile(style: LyCardStyle): Color = ScriptPanelColors.tile(style)
    fun blueText(style: LyCardStyle): Color = ScriptPanelColors.tileText(style)
    fun red(style: LyCardStyle): Color = when (style) {
        LyCardStyle.DARK, LyCardStyle.GLASS_DARK -> Color(0xFFFF6B6B)
        else -> Color(0xFFE64646)
    }
    /** 警告（需设加密密码、忘记密码无法恢复）：浅 #C2410C / 深 #FFB27A。红只留给删除和失败。 */
    fun warn(style: LyCardStyle): Color = when (style) {
        LyCardStyle.DARK, LyCardStyle.GLASS_DARK -> Color(0xFFFFB27A)
        else -> Color(0xFFC2410C)
    }
    fun fieldDivider(style: LyCardStyle): Color = when (style) {
        LyCardStyle.DARK, LyCardStyle.GLASS_DARK -> Color(0xFF3C4860)
        else -> Color.White.copy(alpha = 0.63f)
    }
    const val MASK = "••••••••••"
}

/** 站点图标：原站 favicon，取不到用首字母色块（圆角方块，设计稿 42/43/43b）。 */
@Composable
fun SitePlate(url: String, host: String, size: Dp, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(size * 0.25f)
    Box(modifier.size(size).clip(shape).background(letterIconColor(url)), contentAlignment = Alignment.Center) {
        SiteIcon(url, host, size, shape = shape)
    }
}

/** 保存卡片的数据（不打印密码）。 */
class SavePromptUi(
    val host: String,
    val url: String,
    val username: String,
    val password: String,
    val isUpdate: Boolean,
) {
    val title: String get() = if (isUpdate) "更新 $host 的密码？" else "保存 $host 的密码？"
    val confirm: String get() = if (isUpdate) "更新" else "保存"
    override fun toString(): String = "SavePromptUi(host=$host, update=$isUpdate)"
}

object SavePasswordSpec {
    const val TAG = "save-password-card"
    const val TAG_SAVE = "save-password-save"
    const val TAG_SKIP = "save-password-skip"
    const val TAG_NEVER = "save-password-never"
    const val TAG_REVEAL = "save-password-reveal"
    const val SUBTITLE = "保存在本机密码保险箱"
    const val NEVER = "此网站永不保存"
    const val SKIP = "不保存"
    const val AUTO_DISMISS_MS = 8_000L
}

/**
 * 设计稿 42：登录后从底部弹出的保存卡片（与恢复卡片同一套样式）。
 * 账号可点一下修改；密码默认隐藏，「显示」露明文。8 秒无操作自动收起（等同「不保存」）。
 */
@Composable
fun SavePasswordCard(
    prompt: SavePromptUi,
    onSave: (username: String) -> Unit,
    onDismiss: () -> Unit,
    onNever: () -> Unit,
    modifier: Modifier = Modifier,
    autoDismissMs: Long? = SavePasswordSpec.AUTO_DISMISS_MS,
    initiallyRevealed: Boolean = false,
    initiallyEditing: Boolean = false,
    onRevealedChange: (Boolean) -> Unit = {},
) {
    val style = currentCardStyle()
    val light = style == LyCardStyle.LIGHT
    val shape = RoundedCornerShape(20.dp)
    var username by remember(prompt) { mutableStateOf(prompt.username) }
    var editing by remember(prompt) { mutableStateOf(initiallyEditing) }
    val usernameFocus = remember { FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(editing) { if (editing) runCatching { usernameFocus.requestFocus() } }
    var revealed by remember(prompt) { mutableStateOf(initiallyRevealed) }
    var touches by remember(prompt) { mutableIntStateOf(0) }
    androidx.compose.runtime.DisposableEffect(prompt, revealed) {
        onRevealedChange(revealed)
        onDispose { onRevealedChange(false) }
    }
    // 编辑账号时暂停 8 秒自动收起，结束编辑后重新计时；touches 变化也重计（点了显示等）
    if (autoDismissMs != null) {
        LaunchedEffect(prompt, touches, editing) {
            if (editing) return@LaunchedEffect
            delay(autoDismissMs)
            onDismiss()
        }
    }
    val blueText = VaultColors.blueText(style)
    Column(
        modifier
            .padding(horizontal = 12.dp)
            .then(
                if (light) Modifier.faintShadow(shape)
                else Modifier.shadow(16.dp, shape, ambientColor = Color.Black.copy(0.16f), spotColor = Color.Black.copy(0.16f)),
            )
            .clip(shape)
            .background(contextMenuFill())
            .then(if (light) Modifier.border(FavoritesCardColors.StrokeWidth, FavoritesCardColors.LightStroke, shape) else Modifier)
            .padding(16.dp)
            .testTag(SavePasswordSpec.TAG),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SitePlate(prompt.url, prompt.host, 36.dp, Modifier.padding(end = 12.dp))
            Column(Modifier.weight(1f)) {
                Text(prompt.title, color = LyText, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Text(SavePasswordSpec.SUBTITLE, color = LyTextSecondary, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.height(14.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(VaultColors.tile(style))) {
            Row(
                Modifier.fillMaxWidth().height(42.dp).clickable { editing = true; touches++ }.padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("账号", color = LyTextSecondary, fontSize = 12.sp, modifier = Modifier.width(52.dp))
                if (editing) {
                    BasicTextField(
                        value = username,
                        onValueChange = { username = it.take(256); touches++ },
                        singleLine = true,
                        textStyle = TextStyle(color = LyText, fontSize = 14.sp),
                        cursorBrush = SolidColor(VaultColors.Blue),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { editing = false; touches++ }),
                        modifier = Modifier.weight(1f).focusRequester(usernameFocus),
                    )
                } else {
                    Text(username, color = LyText, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                }
            }
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = VaultColors.fieldDivider(style))
            Row(Modifier.fillMaxWidth().height(42.dp).padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("密码", color = LyTextSecondary, fontSize = 12.sp, modifier = Modifier.width(52.dp))
                Text(
                    if (revealed) prompt.password else VaultColors.MASK,
                    color = LyText, fontSize = 14.sp, fontWeight = if (revealed) FontWeight.Normal else FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                Text(
                    if (revealed) "隐藏" else "显示", color = blueText, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { revealed = !revealed; editing = false; touches++ }
                        .padding(horizontal = 10.dp, vertical = 8.dp).testTag(SavePasswordSpec.TAG_REVEAL),
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = onDismiss,
                modifier = Modifier.weight(0.354f).height(48.dp).testTag(SavePasswordSpec.TAG_SKIP),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = VaultColors.tile(style), contentColor = blueText),
                elevation = null,
            ) { Text(SavePasswordSpec.SKIP, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
            Button(
                onClick = { onSave(username.trim().ifEmpty { prompt.username }) },
                modifier = Modifier.weight(0.646f).height(48.dp).testTag(SavePasswordSpec.TAG_SAVE),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = VaultColors.Blue, contentColor = Color.White),
                elevation = null,
            ) { Text(prompt.confirm, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
        }
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(
                SavePasswordSpec.NEVER, color = blueText, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onNever)
                    .padding(horizontal = 12.dp, vertical = 8.dp).testTag(SavePasswordSpec.TAG_NEVER),
            )
        }
    }
}

/** 0.3.19：已保存账号的底部账号条（与保存卡片同一位置、同一套样式）。 */
object FillAccountSpec {
    const val TAG = "fill-account-bar"
    const val TAG_ACCOUNT = "fill-account-"
    const val TAG_MORE = "fill-account-more"
    const val TAG_DISMISS = "fill-account-dismiss"
    const val TITLE = "使用已保存的账号登录"
}

/**
 * 0.3.19：已保存账号的底部账号条。
 * 显示网站图标 + 账号名，不显示密码。点账号 → 指纹/锁屏验证后自动填充。
 * 多账号时默认显示最近使用的一个，点“更多”展开全部。
 */
@Composable
fun FillAccountBar(
    host: String,
    url: String,
    entries: List<com.seleneling.browser.vault.VaultEntry>,
    onFill: (com.seleneling.browser.vault.VaultEntry) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = currentCardStyle()
    val light = style == LyCardStyle.LIGHT
    val shape = RoundedCornerShape(20.dp)
    var expanded by remember(entries) { mutableStateOf(false) }
    val shown = if (expanded) entries else listOf(entries.first())
    val blueText = VaultColors.blueText(style)
    Column(
        modifier
            .padding(horizontal = 12.dp)
            .then(
                if (light) Modifier.faintShadow(shape)
                else Modifier.shadow(16.dp, shape, ambientColor = Color.Black.copy(0.16f), spotColor = Color.Black.copy(0.16f)),
            )
            .clip(shape)
            .background(contextMenuFill())
            .then(if (light) Modifier.border(FavoritesCardColors.StrokeWidth, FavoritesCardColors.LightStroke, shape) else Modifier)
            .padding(16.dp)
            .testTag(FillAccountSpec.TAG),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SitePlate(url, host, 36.dp, Modifier.padding(end = 12.dp))
            Column(Modifier.weight(1f)) {
                Text(FillAccountSpec.TITLE, color = LyText, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Text(host, color = LyTextSecondary, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(
                "关闭", color = blueText, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onDismiss)
                    .padding(horizontal = 10.dp, vertical = 8.dp).testTag(FillAccountSpec.TAG_DISMISS),
            )
        }
        Spacer(Modifier.height(12.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(VaultColors.tile(style))) {
            shown.forEachIndexed { i, e ->
                Row(
                    Modifier.fillMaxWidth().height(48.dp)
                        .clickable { onFill(e) }
                        .padding(horizontal = 16.dp)
                        .testTag(FillAccountSpec.TAG_ACCOUNT + e.id),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(e.username, color = LyText, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text("填充", color = blueText, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                if (i < shown.lastIndex) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = VaultColors.fieldDivider(style))
            }
        }
        if (!expanded && entries.size > 1) {
            Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    "更多（${entries.size - 1} 个账号）", color = blueText, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { expanded = true }
                        .padding(horizontal = 12.dp, vertical = 8.dp).testTag(FillAccountSpec.TAG_MORE),
                )
            }
        }
    }
}
