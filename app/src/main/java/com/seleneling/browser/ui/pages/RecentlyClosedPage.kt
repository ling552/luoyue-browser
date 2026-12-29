package com.seleneling.browser.ui.pages

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seleneling.browser.tab.ClosedTab
import com.seleneling.browser.tab.RestoreLogic
import com.seleneling.browser.ui.components.FullPage
import com.seleneling.browser.ui.components.SiteIcon
import com.seleneling.browser.ui.theme.LyText
import com.seleneling.browser.ui.theme.LyTextSecondary

@Composable
fun RecentlyClosedPage(
    items: List<ClosedTab>,
    onBack: () -> Unit,
    onOpen: (ClosedTab) -> Unit,
    now: Long = System.currentTimeMillis(),
    onWallpaper: Boolean = false,
) {
    FullPage("最近关闭", onBack, onWallpaper = onWallpaper) {
        if (items.isEmpty()) {
            Text("没有最近关闭的页面", color = LyTextSecondary, fontSize = 15.sp, modifier = Modifier.padding(24.dp))
        } else {
            LazyColumn {
                items(items, key = { it.id + it.closedAt }) { t ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onOpen(t) }.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SiteIcon(t.url, t.title, 28.dp)
                        Column(Modifier.padding(start = 12.dp).weight(1f)) {
                            Text(t.title.ifBlank { RestoreLogic.siteName(t.url) ?: t.url }, color = LyText, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                listOfNotNull(RestoreLogic.siteName(t.url), RestoreLogic.closedAtLabel(t.closedAt, now, java.util.TimeZone.getTimeZone("Asia/Shanghai"))).joinToString(" · "),
                                color = LyTextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
