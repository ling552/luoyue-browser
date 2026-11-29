package com.seleneling.browser.ui.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seleneling.browser.download.DownloadEvent
import com.seleneling.browser.download.DownloadItem
import com.seleneling.browser.download.DownloadNames
import com.seleneling.browser.download.DownloadPresentation
import com.seleneling.browser.ui.components.LyCardStyle
import com.seleneling.browser.ui.components.LyCardSurface
import com.seleneling.browser.ui.components.currentCardStyle
import com.seleneling.browser.ui.icons.LyIcon
import com.seleneling.browser.ui.icons.LyIcons
import com.seleneling.browser.ui.theme.LyText
import com.seleneling.browser.ui.theme.LyTextSecondary

/** 下载提示三态（设计稿 32）。 */
enum class DownloadPromptKind { STARTED, COMPLETED, FAILED }

/** 提示条显示的文字（纯数据，单测核对）。 */
data class DownloadPromptUi(
    val kind: DownloadPromptKind,
    val fileName: String,
    val sizeText: String,
    val failure: String? = null,
) {
    val titlePrefix: String get() = when (kind) {
        DownloadPromptKind.STARTED -> "开始下载 · "
        DownloadPromptKind.COMPLETED -> "已下载 · "
        DownloadPromptKind.FAILED -> "下载失败 · "
    }
    val subtitle: String get() = when (kind) {
        DownloadPromptKind.STARTED -> "$sizeText · 点击查看下载"
        DownloadPromptKind.COMPLETED -> "$sizeText · 已保存到 下载"
        DownloadPromptKind.FAILED -> "${failure ?: "下载失败"} · 点击查看详情"
    }
    val action: String get() = when (kind) {
        DownloadPromptKind.STARTED -> "查看下载"
        DownloadPromptKind.COMPLETED -> "打开"
        DownloadPromptKind.FAILED -> "重试"
    }
    /** 显示多久（毫秒）：开始 4 秒（设计定值），完成 4 秒，失败 6 秒。 */
    val durationMs: Long get() = if (kind == DownloadPromptKind.FAILED) 6_000L else 4_000L

    companion object {
        fun from(event: DownloadEvent): DownloadPromptUi = from(
            when (event) {
                is DownloadEvent.Started -> DownloadPromptKind.STARTED
                is DownloadEvent.Completed -> DownloadPromptKind.COMPLETED
                is DownloadEvent.Failed -> DownloadPromptKind.FAILED
            },
            event.item,
        )

        fun from(kind: DownloadPromptKind, item: DownloadItem) = DownloadPromptUi(
            kind = kind,
            fileName = item.fileName,
            sizeText = DownloadPresentation.sizeOrUnknown(if (kind == DownloadPromptKind.COMPLETED) item.downloadedBytes else item.totalBytes),
            failure = if (kind == DownloadPromptKind.FAILED) DownloadPresentation.failureShort(item) else null,
        )
    }
}

/** 提示条配色：图标底块 + 主题蓝；失败按钮红色。三套主题都不发灰。 */
object DownloadPromptColors {
    val Blue = Color(0xFF0A84FF)
    val Red = Color(0xFFE64646)
    fun tile(style: LyCardStyle): Color = when (style) {
        LyCardStyle.LIGHT -> Color(0xFFEAF2FF)
        LyCardStyle.DARK -> Color(0xFF1E2C42)
        LyCardStyle.GLASS_LIGHT -> Color(0x99FFFFFF)
        LyCardStyle.GLASS_DARK -> Color(0x33FFFFFF)
    }
    fun tileIcon(style: LyCardStyle): Color = when (style) {
        LyCardStyle.DARK, LyCardStyle.GLASS_DARK -> Color(0xFF78B4FF)
        else -> Color(0xFF0A6EE6)
    }
    val Shape = RoundedCornerShape(16.dp)
}

/** 标题：「前缀 + 文件名」一行放下；放不下时文件名中间省略、保留扩展名，在右侧按钮前截断。 */
@Composable
fun MiddleEllipsisTitle(prefix: String, fileName: String, style: TextStyle, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier) {
        val maxPx = constraints.maxWidth
        val text = remember(prefix, fileName, maxPx, style) {
            fun fits(n: Int) = measurer.measure(prefix + DownloadNames.middleEllipsize(fileName, n), style, maxLines = 1, softWrap = false).size.width <= maxPx
            if (fits(fileName.length)) prefix + fileName else {
                var lo = 1
                var hi = fileName.length
                while (lo < hi) {
                    val mid = (lo + hi + 1) / 2
                    if (fits(mid)) lo = mid else hi = mid - 1
                }
                prefix + DownloadNames.middleEllipsize(fileName, lo)
            }
        }
        Text(text, style = style, maxLines = 1, softWrap = false)
    }
}

/**
 * 下载提示条（设计稿 32）：左 文件图标块，中 标题（中间省略的文件名）+ 大小 / 原因，右 蓝色操作。
 * 整条可点（[onClick] → 下载页）；右侧按钮单独响应 [onAction]（查看下载 / 打开 / 重试）。
 */
@Composable
fun DownloadPromptBar(ui: DownloadPromptUi, onClick: () -> Unit, onAction: () -> Unit, modifier: Modifier = Modifier) {
    val style = currentCardStyle()
    LyCardSurface(
        modifier.fillMaxWidth().heightIn(min = 60.dp)
            .semantics { contentDescription = "下载提示：${ui.titlePrefix}${ui.fileName}" },
        shape = DownloadPromptColors.Shape,
    ) {
        Row(
            Modifier.fillMaxWidth().clip(DownloadPromptColors.Shape).clickable(role = Role.Button, onClickLabel = "查看下载", onClick = onClick)
                .padding(start = 12.dp, end = 6.dp, top = 11.dp, bottom = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(36.dp).background(DownloadPromptColors.tile(style), RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                LyIcon(
                    when (ui.kind) {
                        DownloadPromptKind.STARTED -> LyIcons.File
                        DownloadPromptKind.COMPLETED -> LyIcons.Check
                        DownloadPromptKind.FAILED -> LyIcons.PriorityHigh
                    },
                    null, DownloadPromptColors.tileIcon(style), size = 20.dp,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                MiddleEllipsisTitle(
                    ui.titlePrefix, ui.fileName,
                    TextStyle(color = LyText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                    Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(2.dp))
                Text(ui.subtitle, color = LyTextSecondary, fontSize = 12.sp, maxLines = 1, softWrap = false,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(8.dp))
            Text(
                ui.action,
                color = if (ui.kind == DownloadPromptKind.FAILED) DownloadPromptColors.Red else DownloadPromptColors.Blue,
                fontSize = 14.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClick = onAction)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            )
        }
    }
}
