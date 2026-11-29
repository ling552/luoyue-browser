package com.seleneling.browser.ui.source

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seleneling.browser.source.PageSource
import com.seleneling.browser.source.ViewSource
import com.seleneling.browser.ui.components.FullPage
import com.seleneling.browser.ui.components.LyInsets
import com.seleneling.browser.ui.theme.LocalLyPalette
import com.seleneling.browser.ui.theme.LyAccent
import com.seleneling.browser.ui.theme.LyText
import com.seleneling.browser.ui.theme.LyTextSecondary
import com.seleneling.browser.ui.theme.LyTextTertiary
import androidx.compose.foundation.layout.windowInsetsPadding

@Composable
fun ViewSourceScreen(source: PageSource, onBack: () -> Unit, onFind: () -> Unit = {}, onWallpaper: Boolean = false) {
    var wrap by remember { mutableStateOf(true) }
    var showFind by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    val context = LocalContext.current
    val dark = LocalLyPalette.current.isDark
    val lines = remember(source.html) { ViewSource.lines(source.html) }
    FullPage(
        title = ViewSource.PAGE_TITLE,
        onBack = onBack,
        onWallpaper = onWallpaper,
        action = {
            Row {
                val compact = Modifier.defaultMinSize(minWidth = 0.dp, minHeight = 0.dp)
                val pad = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                TextButton(onClick = { wrap = !wrap }, modifier = compact, contentPadding = pad) {
                    Text(if (wrap) "换行" else "不换行", color = LyAccent, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
                TextButton(onClick = { showFind = !showFind }, modifier = compact, contentPadding = pad) {
                    Text("查找", color = LyAccent, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
                TextButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("source", source.html))
                    },
                    modifier = compact,
                    contentPadding = pad,
                ) { Text("复制", color = LyAccent, fontWeight = FontWeight.Bold, fontSize = 14.sp) }
            }
        },
    ) {
        Text(ViewSource.TITLE, color = LyTextTertiary, fontSize = 11.5.sp, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (showFind) {
            BasicTextField(
                value = findQuery,
                onValueChange = { findQuery = it },
                singleLine = true,
                textStyle = androidx.compose.ui.text.TextStyle(color = LyText, fontSize = 15.sp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                decorationBox = { inner ->
                    androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        if (findQuery.isEmpty()) Text("查找源码…", color = LyTextTertiary, fontSize = 15.sp)
                        inner()
                    }
                },
            )
        }
        val hScroll = rememberScrollState()
        SelectionContainer(Modifier.weight(1f).fillMaxWidth().then(if (wrap) Modifier else Modifier.horizontalScroll(hScroll))) {
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp).windowInsetsPadding(LyInsets.bottomBars)) {
                itemsIndexed(lines) { i, line ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.Top) {
                        Text(
                            "${i + 1}",
                            color = LyTextTertiary,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.width(36.dp),
                            textAlign = androidx.compose.ui.text.style.TextAlign.End,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            ViewSourceHighlight.colorize(line, dark, findQuery),
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            fontFamily = FontFamily.Monospace,
                            softWrap = wrap,
                            maxLines = if (wrap) Int.MAX_VALUE else 1,
                        )
                    }
                }
            }
        }
        Text(
            ViewSource.sizeFooter(source.html, source.truncated),
            color = LyTextSecondary,
            fontSize = 11.sp,
            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

object ViewSourceHighlight {
    const val MAX_HIGHLIGHT_CHARS = 4_000

    val TagLight = Color(0xFF0A6EE6)
    val TagDark = Color(0xFF6EAAFF)
    val AttrLight = Color(0xFFC2410C)
    val AttrDark = Color(0xFFFFB27A)
    val CommentLight = Color(0xFF2E8B57)
    val CommentDark = Color(0xFF78C88C)
    val PlainLight = Color(0xFF1F2430)
    val PlainDark = Color(0xFFE8EAEE)

    fun colorize(line: String, dark: Boolean, query: String = ""): androidx.compose.ui.text.AnnotatedString {
        val tag = if (dark) TagDark else TagLight
        val attr = if (dark) AttrDark else AttrLight
        val com = if (dark) CommentDark else CommentLight
        val plain = if (dark) PlainDark else PlainLight
        val trimmed = line.trimStart()
        return buildAnnotatedString {
            append(line)
            addStyle(SpanStyle(color = plain), 0, line.length)
            if (line.length > MAX_HIGHLIGHT_CHARS) return@buildAnnotatedString
            when {
                trimmed.startsWith("<!--") || trimmed.startsWith("<!DOCTYPE", ignoreCase = true) -> {
                    addStyle(SpanStyle(color = com), 0, line.length)
                }
                else -> {
                    var search = 0
                    while (true) {
                        val tagStart = line.indexOf('<', search)
                        if (tagStart < 0) break
                        val tagEnd = line.indexOf('>', tagStart).let { if (it < 0) line.length else it + 1 }
                        addStyle(SpanStyle(color = tag), tagStart, tagEnd)
                        var i = tagStart
                        while (true) {
                            val q = line.indexOf('"', i)
                            if (q < 0 || q >= tagEnd) break
                            val q2 = line.indexOf('"', q + 1)
                            if (q2 < 0 || q2 >= tagEnd) break
                            addStyle(SpanStyle(color = attr), q, q2 + 1)
                            i = q2 + 1
                        }
                        search = tagEnd
                    }
                }
            }
            val q = query.trim()
            if (q.isNotEmpty()) {
                val low = line.lowercase()
                val ql = q.lowercase()
                var from = 0
                while (true) {
                    val at = low.indexOf(ql, from)
                    if (at < 0) break
                    addStyle(SpanStyle(background = Color(0x66245BC6), color = Color.White), at, at + q.length)
                    from = at + q.length
                }
            }
        }
    }
}
