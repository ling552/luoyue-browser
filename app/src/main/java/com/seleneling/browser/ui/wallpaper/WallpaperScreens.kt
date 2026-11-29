package com.seleneling.browser.ui.wallpaper

import com.seleneling.browser.ui.components.floatingBottomInset
import com.seleneling.browser.ui.components.LyInsets
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seleneling.browser.data.Bookmark
import com.seleneling.browser.ui.components.FullPage
import com.seleneling.browser.ui.components.LocalFaviconLoadingEnabled
import com.seleneling.browser.ui.components.SectionLabel
import com.seleneling.browser.ui.glass.GlassStyle
import com.seleneling.browser.ui.glass.GlassSurface
import com.seleneling.browser.ui.glass.drawWallpaper
import com.seleneling.browser.ui.glass.rememberWallpaperImage
import com.seleneling.browser.ui.home.FavoritesHome
import com.seleneling.browser.ui.icons.LyIcon
import com.seleneling.browser.ui.icons.LyIcons
import com.seleneling.browser.ui.theme.LyAccent
import com.seleneling.browser.ui.theme.LyDivider
import com.seleneling.browser.ui.theme.LyField
import com.seleneling.browser.ui.theme.LyText
import com.seleneling.browser.ui.theme.LyTextSecondary
import com.seleneling.browser.ui.theme.LyTextTertiary
import com.seleneling.browser.wallpaper.WallpaperChoice
import com.seleneling.browser.wallpaper.WallpaperPresets

/** 自定义壁纸选择页（设计稿 08）。点预设或相册图片后进入预览页 [WallpaperPreviewScreen]。 */
@Composable
fun WallpaperPickerScreen(
    current: WallpaperChoice,
    onBack: () -> Unit,
    onPreview: (WallpaperChoice) -> Unit,
    onPickFromGallery: () -> Unit,
) {
    FullPage("自定义壁纸", onBack) {
        Column(Modifier.verticalScroll(rememberScrollState()).windowInsetsPadding(LyInsets.bottomBars)) {
            SectionLabel("当前")
            val image by rememberWallpaperImage(current)
            Box(
                Modifier.padding(horizontal = 12.dp).fillMaxWidth().height(140.dp)
                    .shadow(6.dp, RoundedCornerShape(20.dp)).clip(RoundedCornerShape(20.dp)).background(Color.White),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.fillMaxSize()) { drawWallpaper(current, image) }
                Text(current.name, color = LyText, fontWeight = FontWeight.Bold, fontSize = 16.sp,
                    modifier = Modifier.background(Color.White.copy(alpha = 0.8f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 28.dp, vertical = 6.dp))
            }
            SectionLabel("预设")
            // 设计稿 08（更新）：网格只放六张正式预设，「无壁纸」移到下方单独一行
            WallpaperPresets.all.map { WallpaperChoice.Preset(it) }.chunked(3).forEach { row ->
                Row(Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    row.forEach { c ->
                        PresetTile(c, selected = c.id == current.id, modifier = Modifier.weight(1f)) { onPreview(c) }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            Spacer(Modifier.height(8.dp))
            PickerRow(
                leading = { LyIcon(LyIcons.NoWallpaper, null, LyTextSecondary, size = 26.dp) },
                label = "使用默认背景（无壁纸）",
                onClick = { onPreview(WallpaperChoice.None) },
            )
            Spacer(Modifier.height(8.dp))
            PickerRow(
                leading = {
                    Box(Modifier.size(30.dp).background(LyField, CircleShape), contentAlignment = Alignment.Center) {
                        LyIcon(LyIcons.Image, null, LyText, size = 18.dp)
                    }
                },
                label = "从相册选择",
                onClick = onPickFromGallery,
            )
            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
private fun PickerRow(leading: @Composable () -> Unit, label: String, onClick: () -> Unit) {
    GlassSurface(Modifier.padding(horizontal = 12.dp).fillMaxWidth(), RoundedCornerShape(16.dp), GlassStyle.Card) {
        Row(
            Modifier.fillMaxWidth().height(52.dp).clickable(onClick = onClick).padding(start = 12.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(30.dp), contentAlignment = Alignment.Center) { leading() }
            Text(label, color = LyText, fontSize = 15.sp, modifier = Modifier.weight(1f).padding(start = 12.dp))
            LyIcon(LyIcons.Chevron, null, LyTextTertiary, size = 18.dp)
        }
    }
}

@Composable
private fun PresetTile(choice: WallpaperChoice, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(11.dp)
    val image by rememberWallpaperImage(choice)
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.fillMaxWidth().height(102.dp)
                .then(if (selected) Modifier.border(2.5.dp, LyAccent, RoundedCornerShape(13.dp)).padding(3.dp) else Modifier)
                .clip(shape)
                .background(Color.White)
                .then(if (choice is WallpaperChoice.None) Modifier.border(1.dp, LyDivider, shape) else Modifier)
                .clickable(onClick = onClick),
        ) {
            Canvas(Modifier.fillMaxSize()) { drawWallpaper(choice, image) }
            if (selected) {
                // 稿 08：实心蓝圆 + 白描边 + 白勾
                Box(
                    Modifier.align(Alignment.TopEnd).padding(6.dp).size(20.dp).background(Color.White, CircleShape)
                        .padding(1.5.dp).background(LyAccent, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    LyIcon(LyIcons.Check, "已选中", Color.White, size = 14.dp)
                }
            }
        }
        Text(choice.name, color = LyText, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

/** 壁纸预览（设计稿 08b）：选定壁纸铺在收藏主页下面，底部「取消」与主按钮「应用」。 */
@Composable
fun WallpaperPreviewScreen(
    choice: WallpaperChoice,
    favorites: List<Bookmark>,
    onCancel: () -> Unit,
    onApply: () -> Unit,
) {
    androidx.activity.compose.BackHandler(onBack = onCancel)
    val image by rememberWallpaperImage(choice)
    val onWallpaper = choice !is WallpaperChoice.None
    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) { drawWallpaper(choice, image) }
        val glassBackdrop by com.seleneling.browser.ui.glass.rememberWallpaperBackdrop(
            choice, image, com.seleneling.browser.ui.glass.LocalRootSize.current,
        )
        com.seleneling.browser.ui.glass.ProvideBackdrop(glassBackdrop) {
            // 预览只检查壁纸与排版，不加载任何站点图标；硬开关不受路由/隐身状态或
            // FavoritesHome 内部 LocalFaviconNetworkEnabled 覆盖，只保留字母兜底。
            // 因此不会创建 FaviconRepository，也不会读写 cacheDir/favicons 或发网络请求。
            CompositionLocalProvider(LocalFaviconLoadingEnabled provides false) {
                FavoritesHome(favorites, isIncognito = false, onWallpaper = onWallpaper, onOpen = {})
            }
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(com.seleneling.browser.ui.theme.LySurface, RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                    .padding(bottom = floatingBottomInset()).padding(horizontal = 18.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("预览 · ${choice.name}", color = LyTextSecondary, fontSize = 13.sp)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Button(
                        onClick = onCancel, modifier = Modifier.weight(1f).height(52.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF1F3F7), contentColor = LyText),
                        shape = RoundedCornerShape(16.dp),
                    ) { Text("取消", fontSize = 18.sp, fontWeight = FontWeight.Bold) }
                    Button(
                        onClick = onApply, modifier = Modifier.weight(1f).height(52.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = LyAccent, contentColor = Color.White),
                        shape = RoundedCornerShape(16.dp),
                    ) { Text("应用", fontSize = 18.sp, fontWeight = FontWeight.Bold) }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}
