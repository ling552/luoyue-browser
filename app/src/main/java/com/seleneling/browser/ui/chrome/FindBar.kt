package com.seleneling.browser.ui.chrome

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seleneling.browser.ui.glass.GlassStyle
import com.seleneling.browser.ui.glass.GlassSurface
import com.seleneling.browser.ui.icons.LyIcons
import com.seleneling.browser.ui.theme.LyAccent
import com.seleneling.browser.ui.theme.LyText
import com.seleneling.browser.ui.theme.LyTextSecondary
import com.seleneling.browser.ui.theme.LyTextTertiary

/** 页内查找条：不是弹层；打开时隐藏底栏，贴在键盘上方。窄屏/大字号拆两行。 */
@Composable
fun FindBar(
    query: String, count: Int, index: Int,
    onQuery: (String) -> Unit, onNext: () -> Unit,
    onPrevious: () -> Unit, onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val config = LocalConfiguration.current
    val split = config.screenWidthDp < 360 || config.fontScale > 1.15f
    val requester = remember { FocusRequester() }
    LaunchedEffect(Unit) { requester.requestFocus() }
    val counter = if (query.isEmpty() || count == 0) "0/0" else "$index/$count"
    GlassSurface(modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), RoundedCornerShape(20.dp), GlassStyle.Bar) {
        Column {
            Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text("在此页查找", color = LyTextTertiary, fontSize = 17.sp, maxLines = 1)
                    BasicTextField(
                        value = query, onValueChange = onQuery, singleLine = true,
                        textStyle = TextStyle(color = LyText, fontSize = 17.sp), cursorBrush = SolidColor(LyAccent),
                        modifier = Modifier.fillMaxWidth().focusRequester(requester),
                    )
                }
                if (!split) {
                    Text(counter, color = LyTextSecondary, modifier = Modifier.padding(horizontal = 6.dp))
                    ToolbarButton(LyIcons.Up, "上一个匹配", count > 0, onPrevious)
                    ToolbarButton(LyIcons.Down, "下一个匹配", count > 0, onNext)
                    ToolbarButton(LyIcons.Close, "关闭查找", true, onClose)
                }
            }
            if (split) Row(
                Modifier.fillMaxWidth().height(48.dp),
                horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(counter, Modifier.weight(1f).padding(start = 16.dp), color = LyTextSecondary)
                ToolbarButton(LyIcons.Up, "上一个匹配", count > 0, onPrevious)
                ToolbarButton(LyIcons.Down, "下一个匹配", count > 0, onNext)
                ToolbarButton(LyIcons.Close, "关闭查找", true, onClose)
            }
        }
    }
}
