package com.seleneling.browser.ui.home

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seleneling.browser.data.Bookmark
import com.seleneling.browser.nav.ExternalAppLinks
import com.seleneling.browser.ui.theme.LyAccent
import com.seleneling.browser.ui.theme.LySurface
import com.seleneling.browser.ui.theme.LyText
import com.seleneling.browser.ui.theme.LyTextSecondary
import com.seleneling.browser.ui.theme.LocalLyPalette

data class BookmarkEditorRequest(
    val id: Long? = null,
    val title: String,
    val url: String,
    val isFavorite: Boolean = true,
) {
    val isEdit: Boolean get() = id != null
    companion object {
        fun add(title: String, url: String, isFavorite: Boolean = true) =
            BookmarkEditorRequest(null, title, url, isFavorite)
        fun edit(b: Bookmark) = BookmarkEditorRequest(b.id, b.title, b.url, b.isFavorite)
    }
}

private val DialogShape = RoundedCornerShape(20.dp)
private val UrlChipShape = RoundedCornerShape(10.dp)
private val UrlChipBg = Color(0xFFE8F1FF)
private val UrlChipBgDark = Color(0xFF24344A)

@Composable
fun DialogScrim(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.38f))
            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onDismiss)
            .testTag("dialog-scrim"),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .padding(horizontal = 32.dp)
                .widthIn(max = 340.dp)
                .clickable(remember { MutableInteractionSource() }, indication = null) { /* swallow */ },
        ) { content() }
    }
}

/** 设计稿 57：打开外部应用确认框。 */
@Composable
fun ExternalAppDialog(
    appLabel: String,
    url: String,
    onCancel: () -> Unit,
    onOpen: () -> Unit,
) {
    val dark = LocalLyPalette.current.isDark
    DialogScrim(onCancel) {
        Column(
            Modifier
                .shadow(16.dp, DialogShape)
                .clip(DialogShape)
                .background(LySurface)
                .padding(horizontal = 22.dp, vertical = 20.dp)
                .testTag("external-app-dialog"),
        ) {
            Text(ExternalAppLinks.DIALOG_TITLE, color = LyText, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(12.dp))
            Text(ExternalAppLinks.promptMessage(appLabel), color = LyText, fontSize = 15.sp, lineHeight = 22.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(12.dp))
            Text(
                url,
                color = if (dark) LyAccent else Color(0xFF245BC6),
                fontSize = 13.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(UrlChipShape)
                    .background(if (dark) UrlChipBgDark else UrlChipBg)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .testTag("external-app-url"),
            )
            Spacer(Modifier.height(18.dp))
            DialogActionRow(
                cancel = ExternalAppLinks.ACTION_CANCEL,
                confirm = ExternalAppLinks.ACTION_OPEN,
                onCancel = onCancel,
                onConfirm = onOpen,
                cancelTag = "external-app-cancel",
                confirmTag = "external-app-open",
            )
        }
    }
}

/** 设计稿 58：添加 / 编辑书签。 */
@Composable
fun BookmarkEditorDialog(
    request: BookmarkEditorRequest,
    onDismiss: () -> Unit,
    onSave: (title: String, url: String, isFavorite: Boolean) -> Unit,
) {
    var title by remember(request.id, request.title) { mutableStateOf(request.title) }
    var url by remember(request.id, request.url) { mutableStateOf(request.url) }
    var favorite by remember(request.id, request.isFavorite) { mutableStateOf(request.isFavorite) }
    val context = LocalContext.current
    val heading = if (request.isEdit) "编辑书签" else "添加书签"
    DialogScrim(onDismiss) {
        Column(
            Modifier
                .shadow(16.dp, DialogShape)
                .clip(DialogShape)
                .background(LySurface)
                .padding(horizontal = 22.dp, vertical = 20.dp)
                .testTag("bookmark-editor-dialog"),
        ) {
            Text(heading, color = LyText, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(16.dp))
            DialogField("名称", title, { title = it }, "bookmark-title")
            Spacer(Modifier.height(12.dp))
            DialogField("链接地址", url, { url = it }, "bookmark-url", KeyboardType.Uri)
            Spacer(Modifier.height(16.dp))
            Row(
                Modifier.fillMaxWidth().testTag("bookmark-favorite-row"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("收藏到主页", color = LyText, fontSize = 15.sp)
                    Text("开启后显示在主页，关闭仅保存在书签", color = LyTextSecondary, fontSize = 12.sp)
                }
                Switch(
                    checked = favorite,
                    onCheckedChange = { favorite = it },
                    colors = SwitchDefaults.colors(checkedTrackColor = LyAccent),
                    modifier = Modifier.testTag("bookmark-favorite-toggle"),
                )
            }
            Spacer(Modifier.height(16.dp))
            DialogActionRow(
                cancel = "取消",
                confirm = "保存",
                onCancel = onDismiss,
                onConfirm = {
                    // 0.3.22：名称与链接地址都必填；为空时不保存、不关弹窗，toast 提示。
                    // 保存按钮始终可点（不再按网址置灰），否则点不到就触发不了提示。
                    if (title.isBlank() || url.isBlank()) {
                        Toast.makeText(context, "名称和链接地址不能为空", Toast.LENGTH_SHORT).show()
                    } else {
                        onSave(title.trim(), url.trim(), favorite)
                    }
                },
                confirmTag = "bookmark-save",
            )
        }
    }
}

@Composable
private fun DialogField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    tag: String,
    keyboard: KeyboardType = KeyboardType.Text,
) {
    Column(Modifier.fillMaxWidth()) {
        Text(label, color = LyTextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(4.dp))
        val dark = LocalLyPalette.current.isDark
        // 深色：#1E2C42（与 57 深色协议条一致）+ 白字；浅色 / 玻璃保持 #E8F1FF。
        val fieldBg = if (dark) Color(0xFF1E2C42) else Color(0xFFE8F1FF)
        val fieldText = if (dark) Color.White else LyText
        TextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = keyboard),
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).testTag(tag),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = fieldBg,
                unfocusedContainerColor = fieldBg,
                disabledContainerColor = fieldBg,
                focusedTextColor = fieldText,
                unfocusedTextColor = fieldText,
                disabledTextColor = fieldText,
                cursorColor = if (dark) Color.White else LyAccent,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                disabledIndicatorColor = Color.Transparent,
            ),
        )
    }
}


@Composable
private fun DialogActionRow(
    cancel: String,
    confirm: String,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
    cancelTag: String = "dialog-cancel",
    confirmTag: String = "dialog-confirm",
    confirmEnabled: Boolean = true,
) {
    val cancelBg = if (LocalLyPalette.current.isDark) Color(0xFF2A2E38) else Color(0xFFF2F4F8)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(14.dp)).background(cancelBg)
                .clickable(onClick = onCancel).testTag(cancelTag),
            contentAlignment = Alignment.Center,
        ) { Text(cancel, color = LyText, fontSize = 15.sp, fontWeight = FontWeight.Medium) }
        Box(
            Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(14.dp))
                .background(if (confirmEnabled) LyAccent else LyAccent.copy(alpha = 0.4f))
                .clickable(enabled = confirmEnabled, onClick = onConfirm).testTag(confirmTag),
            contentAlignment = Alignment.Center,
        ) { Text(confirm, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
    }
}
