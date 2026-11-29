package com.seleneling.browser.ui.chrome

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seleneling.browser.data.Suggestion
import com.seleneling.browser.data.SuggestionKind
import com.seleneling.browser.search.SearchSuggestions
import com.seleneling.browser.ui.glass.GlassStyle
import com.seleneling.browser.ui.glass.GlassSurface
import com.seleneling.browser.ui.icons.LyIcon
import com.seleneling.browser.ui.icons.LyIcons
import com.seleneling.browser.ui.search.EngineChipColors
import com.seleneling.browser.ui.search.engineFieldColor
import com.seleneling.browser.ui.theme.LocalLyPalette
import com.seleneling.browser.ui.theme.LyAccent
import com.seleneling.browser.ui.theme.LyText
import com.seleneling.browser.ui.theme.LyTextSecondary

/** 玻璃浅色：白 68% 磨砂，与胶囊同一套白霜玻璃，避免灰半透明。 */
private val SuggestionGlassLight = Color(0xADFFFFFF)
/** 玻璃深色：与灵动胶囊深色填充相同，不用通用灰玻璃。 */
private val SuggestionGlassDark = Color(0xF024283A)
private val SuggestionSolidDark = Color(0xF224283A)
private val SuggestionFallbackDark = Color(0xE624283A)

@Composable
private fun suggestionDividerColor(): Color =
    if (LocalLyPalette.current.isDark) EngineChipColors.TrackDark else EngineChipColors.TrackLight

/** 关键词建议卡片（设计稿 49）：原样搜索 + 引擎联想（补全加粗、右侧 ↖ 只填入）+ 历史与收藏 + 打开网址。 */
@Composable
fun SuggestionCard(
    query: String,
    items: List<Suggestion>,
    onPick: (Suggestion) -> Unit,
    modifier: Modifier = Modifier,
    onFill: (String) -> Unit = {},
) {
    if (items.isEmpty()) return
    val searchItems = items.filter { it.kind == SuggestionKind.SEARCH }
    val localItems = items.filter { it.kind == SuggestionKind.HISTORY || it.kind == SuggestionKind.BOOKMARK }
    val openItems = items.filter { it.kind == SuggestionKind.OPEN_URL }
    val dark = LocalLyPalette.current.isDark
    val divider = suggestionDividerColor()
    GlassSurface(
        modifier.fillMaxWidth().padding(horizontal = 9.dp),
        RoundedCornerShape(20.dp),
        GlassStyle.Bar,
        solidColor = if (dark) SuggestionSolidDark else Color.White,
        glassFill = if (dark) SuggestionGlassDark else SuggestionGlassLight,
        fallbackFill = if (dark) SuggestionFallbackDark else Color.White,
    ) {
        Column(Modifier.padding(vertical = 6.dp)) {
            searchItems.forEachIndexed { index, item ->
                SearchSuggestionRow(query, item, onPick, onFill)
                if (index < searchItems.lastIndex || localItems.isNotEmpty() || openItems.isNotEmpty()) {
                    if (index < searchItems.lastIndex) HorizontalDivider(Modifier.padding(start = 64.dp), color = divider)
                }
            }
            if (localItems.isNotEmpty() || openItems.isNotEmpty()) {
                Text(
                    SearchSuggestions.SECTION_LOCAL,
                    color = LyTextSecondary, fontSize = 11.sp,
                    modifier = Modifier.padding(start = 20.dp, top = 8.dp, bottom = 4.dp),
                )
            }
            (localItems + openItems).forEachIndexed { index, item ->
                LocalSuggestionRow(item, onPick)
                if (index < localItems.size + openItems.size - 1) HorizontalDivider(Modifier.padding(start = 64.dp), color = divider)
            }
        }
    }
}

@Composable
private fun SearchSuggestionRow(query: String, item: Suggestion, onPick: (Suggestion) -> Unit, onFill: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(50.dp).clickable { onPick(item) }.padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SuggestionIcon(LyIcons.Search)
        Text(
            completedText(item, query),
            color = LyText, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = 12.dp, end = 8.dp),
        )
        Box(Modifier.size(36.dp).clickable { onFill(item.text) }, contentAlignment = Alignment.Center) {
            LyIcon(LyIcons.NorthWest, "填入输入框", LyAccent, size = 18.dp)
        }
    }
}

@Composable
private fun LocalSuggestionRow(item: Suggestion, onPick: (Suggestion) -> Unit) {
    val icon = when (item.kind) {
        SuggestionKind.HISTORY -> LyIcons.History
        SuggestionKind.BOOKMARK -> LyIcons.Star
        else -> LyIcons.Link
    }
    Row(
        Modifier.fillMaxWidth().height(50.dp).clickable { onPick(item) }.padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SuggestionIcon(icon)
        Column(Modifier.weight(1f).padding(start = 12.dp, end = 8.dp)) {
            Text(item.text, color = LyText, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!item.subtitle.isNullOrBlank()) {
                Text(item.subtitle!!, color = LyTextSecondary, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SuggestionIcon(icon: Int) {
    Box(
        Modifier.size(28.dp).background(engineFieldColor(), RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center,
    ) { LyIcon(icon, null, LyAccent, size = 16.dp) }
}

private fun completedText(item: Suggestion, query: String) = buildAnnotatedString {
    val q = query.trim()
    val completion = item.completion
    if (completion.isNotEmpty() && item.text.endsWith(completion) && item.text.length > completion.length) {
        append(item.text.substring(0, item.text.length - completion.length))
        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(completion) }
    } else if (q.isNotEmpty() && item.text.startsWith(q, ignoreCase = true) && item.text.length > q.length) {
        append(item.text.substring(0, q.length))
        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(item.text.substring(q.length)) }
    } else {
        append(item.text)
    }
}
