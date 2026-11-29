@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.seleneling.browser.ui.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seleneling.browser.R
import com.seleneling.browser.data.FavoriteTiles
import com.seleneling.browser.ui.components.FullPage
import com.seleneling.browser.ui.components.LyInsets
import com.seleneling.browser.ui.components.SectionLabel
import com.seleneling.browser.ui.components.SettingsCard
import com.seleneling.browser.ui.glass.GlassStyle
import com.seleneling.browser.ui.glass.GlassSurface
import com.seleneling.browser.ui.glass.LocalGlass
import com.seleneling.browser.ui.home.HomeIconShape
import com.seleneling.browser.ui.theme.LyAccent
import com.seleneling.browser.ui.theme.LyDivider
import com.seleneling.browser.ui.theme.LyField
import com.seleneling.browser.ui.theme.LyText
import com.seleneling.browser.ui.theme.LyTextSecondary
import com.seleneling.browser.ui.theme.LocalLyPalette
import androidx.compose.foundation.layout.windowInsetsPadding
import kotlin.math.roundToInt
import androidx.compose.material3.ExperimentalMaterial3Api

/** 0.3.11 设计稿 62：设置 > 外观 > 主页自定义。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeCustomizeScreen(
    logoPercent: Int,
    favoritePercent: Int,
    onLogoChange: (Int) -> Unit,
    onFavoriteChange: (Int) -> Unit,
    onReset: () -> Unit,
    onBack: () -> Unit,
    onWallpaper: Boolean = false,
) {
    val logo = HomeIconShape.clamp(logoPercent)
    val fav = HomeIconShape.clamp(favoritePercent)
    FullPage("主页自定义", onBack, onWallpaper) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .windowInsetsPadding(LyInsets.bottomBars)
                .padding(bottom = 28.dp),
        ) {
            SectionLabel("实时预览", onWallpaper)
            PreviewCard(logo, fav, onWallpaper)
            SectionLabel("图标形状", onWallpaper)
            ShapeControl(
                title = "落月图标",
                percent = logo,
                onChange = onLogoChange,
            )
            Spacer(Modifier.height(12.dp))
            ShapeControl(
                title = "收藏图标",
                percent = fav,
                onChange = onFavoriteChange,
            )
            Spacer(Modifier.height(16.dp))
            SettingsCard {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clickable(onClick = onReset)
                        .semantics { contentDescription = "恢复默认形状" },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("恢复默认形状", color = LyAccent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun PreviewCard(logoPercent: Int, favoritePercent: Int, onWallpaper: Boolean) {
    val glass = LocalGlass.current.enabled
    val shape = RoundedCornerShape(22.dp)
    val inner: @Composable ColumnScope.() -> Unit = {
        Column(
            Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val logoShape = HomeIconShape.shape(logoPercent)
            Image(
                painterResource(R.drawable.luoyue_logo),
                contentDescription = "落月",
                modifier = Modifier
                    .size(56.dp)
                    .border(0.5.dp, Color(0x1A000000), logoShape)
                    .clip(logoShape),
            )
            Spacer(Modifier.height(6.dp))
            Text("落月", color = LyText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                FavoriteTiles.defaults.take(4).forEach { b ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(64.dp)) {
                        val s = HomeIconShape.shape(favoritePercent)
                        Box(
                            Modifier.size(44.dp).clip(s).background(Color(FavoriteTiles.colorFor(b))),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                FavoriteTiles.labelFor(b),
                                color = Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            b.title,
                            color = LyText,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
    if (glass) {
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp)
                .border(1.2.dp, Color.White.copy(alpha = 0.62f), shape)
                .clip(shape),
        ) { Column(Modifier.fillMaxWidth(), content = inner) }
    } else {
        SettingsCard { inner() }
    }
}

@Composable
private fun ShapeControl(
    title: String,
    percent: Int,
    onChange: (Int) -> Unit,
) {
    SettingsCard {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = LyText, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text(HomeIconShape.valueLabel(percent), color = LyAccent, fontSize = 13.sp)
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HomeIconShape.presets.forEach { preset ->
                    val active = percent == preset.percent
                    Box(
                        Modifier
                            .weight(1f)
                            .height(32.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (active) LyAccent else LyField)
                            .clickable { onChange(preset.percent) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            preset.label,
                            color = if (active) Color.White else LyText,
                            fontSize = 13.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Slider(
                value = percent.toFloat(),
                onValueChange = { onChange(it.roundToInt()) },
                valueRange = HomeIconShape.MIN.toFloat()..HomeIconShape.MAX.toFloat(),
                modifier = Modifier.fillMaxWidth().height(36.dp).semantics { contentDescription = "${title}圆角" },
                thumb = {
                    Box(
                        Modifier
                            .size(20.dp)
                            .shadow(2.dp, CircleShape)
                            .background(Color.White, CircleShape)
                            .border(2.dp, LyAccent, CircleShape),
                    )
                },
            )
        }
    }
}
