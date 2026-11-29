package com.seleneling.browser.ui.downloads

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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seleneling.browser.download.DownloadPresentation
import com.seleneling.browser.download.DownloadSheetInfo
import com.seleneling.browser.ui.components.LyCardStyle
import com.seleneling.browser.ui.components.LySheetColors
import com.seleneling.browser.ui.components.currentCardStyle
import com.seleneling.browser.ui.icons.LyIcon
import com.seleneling.browser.ui.icons.LyIcons
import com.seleneling.browser.ui.scripts.ScriptPanelColors
import com.seleneling.browser.ui.theme.LyText
import com.seleneling.browser.ui.theme.LyTextSecondary

/** 「下载文件？」面板的界面状态。[sizeBytes] 未知 = null（显示「大小未知」）。 */
data class DownloadSheetUi(
    val fileName: String,
    val mimeType: String?,
    val sizeBytes: Long?,
    val url: String,
    val referer: String?,
    /** 额外提醒（隐身 / 移动网络），和风险同样是一行小字。 */
    val notes: List<String> = emptyList(),
) {
    val domain: String get() = DownloadSheetInfo.sourceDomain(url, referer)
    val typeLabel: String get() = DownloadSheetInfo.typeLabel(fileName, mimeType)
    val sizeText: String get() = DownloadPresentation.sizeOrUnknown(sizeBytes)
    val risk: String? get() = DownloadSheetInfo.riskLine(fileName, mimeType)
    /** 第二行：「13.2 MB · APK 安装包」 */
    val metaLine: String get() = "$sizeText · $typeLabel"
    /** 第三行：「保存到 Download · 来自 github.com」 */
    val whereLine: String get() = "${DownloadSheetInfo.SAVE_TO} · 来自 $domain"
}

/** 设计稿 36 配色。 */
object DownloadSheetColors {
    val Blue = ScriptPanelColors.Blue
    val LightWarn = Color(0xFFC2410C)
    val DarkWarn = Color(0xFFFFB27A)
    fun card(style: LyCardStyle): Color = when (style) {
        LyCardStyle.LIGHT -> Color(0xFFF4F8FF)
        LyCardStyle.DARK -> Color(0xFF242834)
        LyCardStyle.GLASS_LIGHT -> Color(0xB3FFFFFF)
        LyCardStyle.GLASS_DARK -> Color(0x33FFFFFF)
    }
    fun iconTile(style: LyCardStyle): Color = when (style) {
        LyCardStyle.DARK, LyCardStyle.GLASS_DARK -> Color(0xFF1E2C42)
        else -> Blue
    }
    fun iconInk(style: LyCardStyle): Color = when (style) {
        LyCardStyle.DARK, LyCardStyle.GLASS_DARK -> Color(0xFF78B4FF)
        else -> Color.White
    }
    /** 提醒类（隐身 / 移动网络）小圆点：主题蓝。 */
    fun info(style: LyCardStyle): Color = ScriptPanelColors.tileText(style)
    /** 风险小圆点：橙色（文字本身用次要文字色）。 */
    fun warn(style: LyCardStyle): Color = when (style) {
        LyCardStyle.DARK, LyCardStyle.GLASS_DARK -> DarkWarn
        else -> LightWarn
    }
}

object DownloadSheetTags {
    const val NAME = "download-sheet-name"
    const val NAME_FIELD = "download-sheet-name-field"
    const val RISK = "download-sheet-risk"
    const val NOTE = "download-sheet-note"
    const val CONFIRM = "download-sheet-confirm"
}

private fun kindIcon(kind: DownloadSheetInfo.Kind): Int = when (kind) {
    DownloadSheetInfo.Kind.IMAGE -> LyIcons.Image
    DownloadSheetInfo.Kind.WEB -> LyIcons.Code
    DownloadSheetInfo.Kind.PDF, DownloadSheetInfo.Kind.DOCUMENT, DownloadSheetInfo.Kind.TEXT -> LyIcons.ReadingList
    else -> LyIcons.File
}

/** ModalBottomSheet 版（菜单 / 弹窗一律底部面板）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadConfirmSheet(ui: DownloadSheetUi, onCancel: () -> Unit, onConfirm: (fileName: String) -> Unit) {
    val style = currentCardStyle()
    ModalBottomSheet(
        onDismissRequest = onCancel,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = LySheetColors.container(style),
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
        dragHandle = {
            Box(Modifier.padding(top = 8.dp, bottom = 10.dp).size(width = 40.dp, height = 4.dp)
                .background(LySheetColors.stroke(style), RoundedCornerShape(2.dp)))
        },
    ) {
        DownloadConfirmSheetContent(ui, onCancel, onConfirm)
    }
}

/**
 * 设计稿 36：标题「下载文件？」+ 右侧来源域名；文件卡片（类型图标块 + 扩展名角标、文件名、大小 · 类型、保存位置 · 来源）；
 * 风险 / 隐身 / 移动网络各一行 11sp 次要文字色小字，前面橙色（风险）/ 蓝色（提醒）小圆点（没有就不显示）；按钮「取消」/ 蓝色「下载」，48dp。
 * 文件名可改：点文件名（或铅笔）变成输入框，删掉扩展名会自动补回（[DownloadSheetInfo.finalName]）。
 */
@Composable
fun DownloadConfirmSheetContent(ui: DownloadSheetUi, onCancel: () -> Unit, onConfirm: (fileName: String) -> Unit, startEditing: Boolean = false) {
    val style = currentCardStyle()
    var editing by remember { mutableStateOf(startEditing) }
    var field by remember(ui.fileName) {
        mutableStateOf(TextFieldValue(ui.fileName, DownloadSheetInfo.renameSelection(ui.fileName).let { TextRange(it.first, it.last + 1) }))
    }
    val shownName = DownloadSheetInfo.finalName(field.text, ui.fileName)
    val kind = DownloadSheetInfo.kind(shownName, ui.mimeType)
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 20.dp).semantics { contentDescription = "下载文件面板" }) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(DownloadSheetInfo.TITLE, color = LyText, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text(ui.domain, color = LyTextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(14.dp))
        Row(
            Modifier.fillMaxWidth().background(DownloadSheetColors.card(style), RoundedCornerShape(14.dp)).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                Modifier.size(56.dp).background(DownloadSheetColors.iconTile(style), RoundedCornerShape(12.dp)),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                LyIcon(kindIcon(kind), null, DownloadSheetColors.iconInk(style), size = 22.dp)
                val badge = DownloadSheetInfo.badge(shownName)
                if (badge.isNotEmpty()) Text(badge, color = DownloadSheetColors.iconInk(style), fontSize = 10.sp, fontWeight = FontWeight.Bold, lineHeight = 12.sp)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                val nameStyle = TextStyle(color = LyText, fontSize = 15.sp, fontWeight = FontWeight.Bold, lineHeight = 20.sp)
                if (editing) {
                    val focus = remember { FocusRequester() }
                    BasicTextField(
                        field, { field = it },
                        textStyle = nameStyle, singleLine = true,
                        cursorBrush = SolidColor(DownloadSheetColors.Blue),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { editing = false }),
                        modifier = Modifier.fillMaxWidth().testTag(DownloadSheetTags.NAME_FIELD).focusRequester(focus)
                            .border(1.dp, DownloadSheetColors.Blue, RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                            .semantics { contentDescription = "文件名" },
                    )
                    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
                } else {
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            // 进入改名：只选中扩展名前面的部分（没有扩展名就全选），直接输入即可替换主名、保留扩展名
                            val sel = DownloadSheetInfo.renameSelection(field.text)
                            field = field.copy(selection = TextRange(sel.first, sel.last + 1))
                            editing = true
                        }.testTag(DownloadSheetTags.NAME)
                            .semantics { contentDescription = "文件名：$shownName，点按修改" },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MiddleEllipsisTitle("", shownName, nameStyle, Modifier.weight(1f))
                        Spacer(Modifier.width(6.dp))
                        LyIcon(LyIcons.Edit, null, LyTextSecondary, size = 16.dp)
                    }
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    "${ui.sizeText} · ${DownloadSheetInfo.typeLabel(shownName, ui.mimeType)}",
                    color = LyText, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(ui.whereLine, color = LyTextSecondary, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        // 风险 / 隐身 / 移动网络：每条一行 11sp 次要文字色小字；前面的小圆点区分性质：风险 = 橙色「!」，提醒 = 蓝色「i」
        val risk = DownloadSheetInfo.riskLine(shownName, ui.mimeType)
        val lines = listOfNotNull(risk?.let { it to true }) + ui.notes.map { it to false }
        lines.forEachIndexed { i, (line, isRisk) ->
            Spacer(Modifier.height(if (i == 0) 12.dp else 6.dp))
            Row(
                Modifier.padding(horizontal = 4.dp).testTag(if (isRisk) DownloadSheetTags.RISK else DownloadSheetTags.NOTE),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val dot = if (isRisk) DownloadSheetColors.warn(style) else DownloadSheetColors.info(style)
                Box(Modifier.size(12.dp).background(dot, RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
                    Text(if (isRisk) "!" else "i", color = if (style == LyCardStyle.DARK || style == LyCardStyle.GLASS_DARK) Color(0xFF1C1F28) else Color.White,
                        fontSize = 8.sp, fontWeight = FontWeight.Bold, lineHeight = 9.sp)
                }
                Spacer(Modifier.width(6.dp))
                Text(line, color = LyTextSecondary, fontSize = 11.sp, lineHeight = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = onCancel, modifier = Modifier.weight(0.32f).height(48.dp), shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ScriptPanelColors.tile(style), contentColor = ScriptPanelColors.tileText(style)),
                elevation = null,
            ) { Text("取消", fontSize = 15.sp, fontWeight = FontWeight.Bold) }
            Button(
                onClick = { onConfirm(shownName) }, modifier = Modifier.weight(0.68f).height(48.dp).testTag(DownloadSheetTags.CONFIRM),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = DownloadSheetColors.Blue, contentColor = Color.White),
                elevation = null,
            ) { Text("下载", fontSize = 15.sp, fontWeight = FontWeight.Bold) }
        }
    }
}
