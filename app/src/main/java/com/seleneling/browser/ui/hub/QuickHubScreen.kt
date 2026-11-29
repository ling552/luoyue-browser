package com.seleneling.browser.ui.hub

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seleneling.browser.ui.components.FullPage
import com.seleneling.browser.ui.components.SectionLabel
import com.seleneling.browser.ui.glass.GlassStyle
import com.seleneling.browser.ui.glass.GlassSurface
import com.seleneling.browser.ui.icons.LyIcon
import com.seleneling.browser.ui.icons.LyIcons
import com.seleneling.browser.ui.theme.LyText
import com.seleneling.browser.ui.theme.LyTextSecondary

enum class HubEntry(val title: String, val subtitle: String, @param:DrawableRes val icon: Int, val fg: Long, val bg: Long) {
    FREQUENT("常用", "经常访问的站点", LyIcons.Frequent, 0xFF3E6FD0, 0xFFE3EBF8),
    RECENT("最近", "刚刚浏览过的页面", LyIcons.Recent, 0xFF1F8A8A, 0xFFDDF0EF),
    BOOKMARKS("书签", "全部书签与文件夹", LyIcons.Bookmarks, 0xFFC98A1E, 0xFFF8EEDC),
    HISTORY("历史", "完整访问记录", LyIcons.History, 0xFF4B4F8C, 0xFFE6E7F1),
    DOWNLOADS("下载", "文件与下载记录", LyIcons.Download, 0xFF2E9B6A, 0xFFDFF2E9),
    READING_LIST("阅读列表", "稍后阅读的页面", LyIcons.ReadingList, 0xFF8A57C4, 0xFFEEE6F6),
}

/** 快捷中心（设计稿 07 / 14）：主页图标进入；四个主入口 + 「更多」。底栏胶囊由外层叠加。 */
@Composable
fun QuickHubScreen(
    onWallpaper: Boolean,
    onBack: () -> Unit,
    onOpen: (HubEntry) -> Unit,
    contentPadding: PaddingValues,
) {
    FullPage("快捷中心", onBack, onWallpaper) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(contentPadding).padding(horizontal = 14.dp)) {
            Spacer(Modifier.height(4.dp))
            CardRow(HubEntry.FREQUENT, HubEntry.RECENT, 138.dp, onOpen)
            Spacer(Modifier.height(10.dp))
            CardRow(HubEntry.BOOKMARKS, HubEntry.HISTORY, 138.dp, onOpen)
            SectionLabel("更多", onWallpaper, Modifier.padding(start = 0.dp))
            CardRow(HubEntry.DOWNLOADS, HubEntry.READING_LIST, 112.dp, onOpen)
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun CardRow(a: HubEntry, b: HubEntry, height: Dp, onOpen: (HubEntry) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        HubCard(a, height, Modifier.weight(1f)) { onOpen(a) }
        HubCard(b, height, Modifier.weight(1f)) { onOpen(b) }
    }
}

@Composable
private fun HubCard(entry: HubEntry, height: Dp, modifier: Modifier, onClick: () -> Unit) {
    val big = height > 120.dp
    GlassSurface(modifier.height(height), RoundedCornerShape(22.dp), GlassStyle.Card) {
        Column(
            Modifier.fillMaxWidth().height(height).clickable(onClick = onClick).padding(vertical = if (big) 10.dp else 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(Modifier.size(if (big) 52.dp else 36.dp).background(Color(entry.bg), CircleShape), contentAlignment = Alignment.Center) {
                LyIcon(entry.icon, null, Color(entry.fg), size = if (big) 28.dp else 20.dp)
            }
            Spacer(Modifier.height(if (big) 10.dp else 2.dp))
            Text(entry.title, color = LyText, fontSize = if (big) 18.sp else 17.sp, fontWeight = FontWeight.Bold, lineHeight = 22.sp)
            Text(entry.subtitle, color = LyTextSecondary, fontSize = 12.sp, lineHeight = 15.sp)
        }
    }
}
