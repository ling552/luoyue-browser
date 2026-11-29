package com.seleneling.browser.ui.search

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seleneling.browser.search.QuickSwitch
import com.seleneling.browser.settings.SearchEngine
import com.seleneling.browser.ui.glass.LocalGlass
import com.seleneling.browser.ui.theme.LocalLyPalette
import com.seleneling.browser.ui.theme.LyAccent

object EngineChipColors {
    val FieldLight = Color(0xFFEAF2FF)
    val FieldDark = Color(0xFF1E2C42)

    /** 设置预览里未选中芯片的底色：浅色 / 玻璃用浅蓝，深色用深蓝。玻璃主题的真工具栏仍走 [engineFieldColor]（半透明白叠在磨砂条上）。 */
    fun previewInactive(isDark: Boolean): Color = if (isDark) FieldDark else FieldLight
    val DisabledArrowLight = Color(0xFFB5D4FF)
    val DisabledArrowDark = Color(0xFF3A5680)
    val TrackLight = Color(0xFFDCEBFF)
    val TrackDark = Color(0xFF28405F)
}

@Composable
fun engineFieldColor(): Color {
    val dark = LocalLyPalette.current.isDark
    val glass = LocalGlass.current.enabled
    return when {
        glass && !dark -> Color(0x96FFFFFF)
        dark -> EngineChipColors.FieldDark
        else -> EngineChipColors.FieldLight
    }
}

/** 不可点的后退 / 前进：浅 #B5D4FF、深 #3A5680；玻璃跟随其浅/深底，不用灰。 */
@Composable
fun engineDisabledArrowColor(): Color {
    val dark = LocalLyPalette.current.isDark
    return if (dark) EngineChipColors.DisabledArrowDark else EngineChipColors.DisabledArrowLight
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EngineChip(
    chip: QuickSwitch.Chip,
    onTap: (SearchEngine) -> Unit,
    onLongPress: (SearchEngine) -> Unit,
    modifier: Modifier = Modifier,
    inactiveColor: Color? = null,
) {
    val bg = if (chip.isCurrent) LyAccent else (inactiveColor ?: engineFieldColor())
    val fg = if (chip.isCurrent) Color.White else LyAccent
    Box(
        modifier
            .width(chip.widthDp.dp)
            .height(QuickSwitch.CHIP_HEIGHT_DP.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .combinedClickable(onClick = { onTap(chip.engine) }, onLongClick = { onLongPress(chip.engine) }),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            chip.label,
            color = fg,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Clip,
        )
    }
}

/**
 * 在摄像头所在条带里左右摆放芯片。
 * 无挖孔时以正中为界，左右各 3 格、中间留 12dp；有挖孔时排除区 = 实测挖孔宽 + 两侧各 5dp。
 */
@Composable
fun EngineChipBand(
    layout: QuickSwitch.Layout,
    bandWidthPx: Float,
    cutoutCenterInBandPx: Float?,
    cutoutWidthPx: Float = 0f,
    modifier: Modifier = Modifier,
    onTap: (SearchEngine) -> Unit = {},
    onLongPress: (SearchEngine) -> Unit = {},
    inactiveColor: Color? = null,
) {
    val density = LocalDensity.current
    val gapPx = with(density) { QuickSwitch.GAP_DP.dp.toPx() }
    val midGapPx = with(density) { QuickSwitch.CENTER_GAP_DP.dp.toPx() }
    val mid = cutoutCenterInBandPx ?: (bandWidthPx / 2f)
    val half = if (cutoutCenterInBandPx == null) midGapPx / 2f else {
        with(density) { QuickSwitch.exclusionWidthDp(cutoutWidthPx.toDp().value).dp.toPx() } / 2f
    }
    val leftEdge = (mid - half).coerceAtLeast(0f)
    val rightStart = (mid + half).coerceAtMost(bandWidthPx)
    Box(modifier.fillMaxWidth().height(QuickSwitch.CHIP_HEIGHT_DP.dp)) {
        Row(Modifier.align(Alignment.CenterStart)) {
            val leftWidthPx = layout.left.fold(0f) { acc, c -> acc + with(density) { c.widthDp.dp.toPx() } } +
                gapPx * (layout.left.size - 1).coerceAtLeast(0)
            val pad = (leftEdge - leftWidthPx).coerceAtLeast(0f)
            Spacer(Modifier.width(with(density) { pad.toDp() }))
            layout.left.forEachIndexed { i, chip ->
                if (i > 0) Spacer(Modifier.width(QuickSwitch.GAP_DP.dp))
                EngineChip(chip, onTap, onLongPress, inactiveColor = inactiveColor)
            }
        }
        Row(Modifier.align(Alignment.CenterStart)) {
            Spacer(Modifier.width(with(density) { rightStart.toDp() }))
            layout.right.forEachIndexed { i, chip ->
                if (i > 0) Spacer(Modifier.width(QuickSwitch.GAP_DP.dp))
                EngineChip(chip, onTap, onLongPress, inactiveColor = inactiveColor)
            }
        }
    }
}
