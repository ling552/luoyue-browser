package com.seleneling.browser.ui.contextmenu

import android.graphics.Bitmap
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.widget.ImageView
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.seleneling.browser.contextmenu.ContextMenuModel
import com.seleneling.browser.contextmenu.ContextMenus
import com.seleneling.browser.contextmenu.HitKind
import com.seleneling.browser.contextmenu.MenuAction
import com.seleneling.browser.contextmenu.MenuItem
import com.seleneling.browser.contextmenu.PageHit
import com.seleneling.browser.contextmenu.PageHits
import com.seleneling.browser.ui.components.SiteIcon
import com.seleneling.browser.ui.components.currentCardStyle
import com.seleneling.browser.ui.icons.LyIcon
import com.seleneling.browser.ui.icons.LyIcons
import com.seleneling.browser.preview.PreviewPlaceholder
import com.seleneling.browser.ui.scripts.ScriptPanelColors
import com.seleneling.browser.ui.theme.LyText
import com.seleneling.browser.ui.theme.LyTextSecondary
import com.seleneling.browser.ui.theme.LyDivider
import com.seleneling.browser.ui.theme.LocalLyPalette
import kotlin.math.roundToInt

object ContextMenuSpec {
    val MenuWidth = 250.dp
    val RowHeight = 44.dp
    /** 不可用且带原因副标题的行（如「流媒体暂不支持保存」）。 */
    val DisabledRowHeight = 56.dp
    val ReasonGap = 2.dp
    val GroupGap = 8.dp
    val Radius = 14.dp
    val PreviewRadius = 14.dp
    val Blur = 14.dp
    const val Dim = 0.353f
    const val GlassDim = 0.196f
    const val TAG = "context-menu"
    const val TAG_PREVIEW = "context-menu-preview"
    const val TAG_ITEM = "context-menu-item-"
    const val TAG_SPEED = "context-menu-speed"

    fun hasDisabledReason(item: com.seleneling.browser.contextmenu.MenuItem): Boolean =
        !item.enabled && !item.reason.isNullOrBlank()

    fun rowHeight(item: com.seleneling.browser.contextmenu.MenuItem) =
        if (hasDisabledReason(item)) DisabledRowHeight else RowHeight

    fun menuHeight(groups: List<List<com.seleneling.browser.contextmenu.MenuItem>>): androidx.compose.ui.unit.Dp {
        var h = 0.dp
        groups.forEachIndexed { i, g ->
            if (i > 0) h += GroupGap
            g.forEach { h += rowHeight(it) }
        }
        return h
    }
}

@Composable
fun contextMenuFill(): Color {
    val dark = LocalLyPalette.current.isDark
    val glass = currentCardStyle().name.contains("GLASS")
    return when {
        glass -> Color.White.copy(alpha = 200f / 255f)
        dark -> Color(0xF5282C38)
        else -> Color.White.copy(alpha = 245f / 255f)
    }
}

@Composable
fun ContextMenuOverlay(
    model: ContextMenuModel,
    onAction: (MenuAction) -> Unit,
    onDismiss: () -> Unit,
    /** 触点（窗口像素）；null = 水平居中、垂直偏上（截图 / 无坐标时）。 */
    touchPx: Offset? = null,
    backdrop: Bitmap? = null,
    imagePreview: Bitmap? = null,
    animatedPreview: Drawable? = null,
    previewLoading: Boolean = false,
    previewFailed: Boolean = false,
    previewBytes: Long? = null,
    previewHint: String? = null,
    onPreviewClick: () -> Unit = {},
    glass: Boolean = false,
    showSpeedPicker: Boolean = false,
    onPickRate: (Double) -> Unit = {},
    playbackRate: Double = 1.0,
) {
    BackHandler { onDismiss() }
    val dim = if (glass) ContextMenuSpec.GlassDim else ContextMenuSpec.Dim
    BoxWithConstraints(Modifier.fillMaxSize().testTag(ContextMenuSpec.TAG)) {
        val density = LocalDensity.current
        // 模糊底图（API 31+ 用 RenderEffect；以下只暗一层）
        if (backdrop != null) {
            val img = remember(backdrop) { backdrop.asImageBitmap() }
            Image(
                img, null,
                Modifier.fillMaxSize().then(
                    if (Build.VERSION.SDK_INT >= 31) {
                        val px = with(density) { ContextMenuSpec.Blur.toPx() }
                        Modifier.graphicsLayer {
                            renderEffect = android.graphics.RenderEffect
                                .createBlurEffect(px, px, android.graphics.Shader.TileMode.CLAMP)
                                .asComposeRenderEffect()
                        }
                    } else Modifier,
                ),
                contentScale = ContentScale.Crop,
            )
        }
        Box(
            Modifier.fillMaxSize()
                .background(Color.Black.copy(alpha = dim))
                .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
        )
        val menuGroups = if (showSpeedPicker) listOf(ContextMenus.PLAYBACK_RATES.map { r ->
            MenuItem(MenuAction.PLAYBACK_SPEED, trailing = if (r == playbackRate || (playbackRate - r) in -0.001..0.001) "✓" else null, label = ContextMenus.formatRate(r))
        }) else model.groups
        val menuH = ContextMenuSpec.menuHeight(menuGroups)
        val maxW = maxWidth
        val maxH = maxHeight
        val menuW = ContextMenuSpec.MenuWidth
        val capW = 300.dp.coerceAtMost(maxW - 24.dp)
        val capH = minOf(300.dp, maxH * 0.45f)
        val (previewW, previewH) = previewBoxSize(model.hit, imagePreview, capW, capH)
        val gap = 16.dp
        val captionH = 28.dp
        val stackH = previewH + captionH + gap + menuH
        val stackW = maxOf(previewW, menuW)
        // 0.3.10：预览卡和菜单始终水平居中（不再按触点 X 对齐，避免真机上整体偏左）。
        // 竖直方向仍靠近触点，碰到边缘翻转。
        val (left, top) = with(density) {
            val touch = touchPx
            val x = (maxW - stackW) / 2
            val y = if (touch == null) ((maxH - stackH) / 2).coerceAtLeast(48.dp)
            else {
                var ty = touch.y.toDp() + 16.dp
                if (ty + stackH > maxH - 24.dp) ty = touch.y.toDp() - 16.dp - stackH
                if (ty < 24.dp) ty = 24.dp
                ty
            }
            x to y
        }
        Column(
            Modifier
                .offset { IntOffset(left.roundToPx(), top.roundToPx()) }
                .width(stackW)
                .clickable(remember { MutableInteractionSource() }, indication = null) { /* swallow */ },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            PreviewCard(
                hit = model.hit,
                imagePreview = imagePreview,
                animatedPreview = animatedPreview,
                width = previewW,
                height = previewH,
                loading = previewLoading,
                failed = previewFailed,
                sizeBytes = previewBytes,
                hint = previewHint,
                onClick = onPreviewClick,
            )
            Spacer(Modifier.height(gap))
            MenuCard(
                groups = menuGroups,
                speedMode = showSpeedPicker,
                onItem = { item, index ->
                    if (showSpeedPicker) onPickRate(ContextMenus.PLAYBACK_RATES[index])
                    else if (item.enabled) onAction(item.action)
                },
            )
        }
    }
}


private fun previewBoxSize(hit: PageHit, bmp: Bitmap?, capW: Dp, capH: Dp): Pair<Dp, Dp> {
    val (natW, natH) = when (hit.kind) {
        HitKind.IMAGE, HitKind.IMAGE_LINK ->
            (bmp?.width ?: hit.imageWidth ?: 3).toFloat() to (bmp?.height ?: hit.imageHeight ?: 4).toFloat()
        HitKind.VIDEO, HitKind.AUDIO ->
            (bmp?.width ?: hit.mediaWidth ?: 16).toFloat() to (bmp?.height ?: hit.mediaHeight ?: 9).toFloat()
        else -> return 250.dp to 76.dp
    }
    if (natW <= 0f || natH <= 0f) return capW to capH
    val s = minOf(capW.value / natW, capH.value / natH)
    return (natW * s).dp to (natH * s).dp
}

@Composable
private fun PreviewCard(
    hit: PageHit,
    imagePreview: Bitmap?,
    animatedPreview: Drawable? = null,
    width: Dp,
    height: Dp,
    loading: Boolean,
    failed: Boolean,
    sizeBytes: Long?,
    hint: String? = null,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(ContextMenuSpec.PreviewRadius)
    val isMedia = hit.kind == HitKind.IMAGE || hit.kind == HitKind.IMAGE_LINK || hit.kind == HitKind.VIDEO || hit.kind == HitKind.AUDIO
    if (!isMedia) {
        val fill = contextMenuFill()
        Row(
            Modifier
                .width(250.dp)
                .height(76.dp)
                .shadow(12.dp, shape, ambientColor = Color.Black.copy(0.18f), spotColor = Color.Black.copy(0.18f))
                .clip(shape).background(fill)
                .padding(horizontal = 16.dp)
                .testTag(ContextMenuSpec.TAG_PREVIEW),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val iconUrl = hit.linkUrl ?: hit.specialUrl ?: hit.pageUrl.orEmpty()
            Box(
                Modifier.size(36.dp).clip(androidx.compose.foundation.shape.CircleShape)
                    .background(letterIconColor(iconUrl)),
                contentAlignment = Alignment.Center,
            ) { SiteIcon(iconUrl, hit.displayTitle, 36.dp) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(hit.displayTitle.ifBlank { PageHits.hostOf(hit.displayUrl) ?: hit.displayUrl },
                    color = LyText, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(displayUrl(hit), color = LyTextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        return
    }
    Column(Modifier.width(maxOf(width, 250.dp)), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .width(width)
                .height(height)
                .shadow(14.dp, shape, ambientColor = Color.Black.copy(0.22f), spotColor = Color.Black.copy(0.22f))
                .clip(shape)
                .background(Color(0xFF101218))
                .clickable(onClick = onClick)
                .testTag(ContextMenuSpec.TAG_PREVIEW),
            contentAlignment = Alignment.Center,
        ) {
            when {
                animatedPreview != null -> {
                    AndroidView(
                        factory = { ctx ->
                            ImageView(ctx).apply {
                                scaleType = ImageView.ScaleType.FIT_CENTER
                                adjustViewBounds = true
                            }
                        },
                        update = { view ->
                            if (view.drawable !== animatedPreview) {
                                (view.drawable as? Animatable)?.stop()
                                view.setImageDrawable(animatedPreview)
                            }
                            (animatedPreview as? Animatable)?.let { if (!it.isRunning) it.start() }
                        },
                        onRelease = { view ->
                            (view.drawable as? Animatable)?.stop()
                            view.setImageDrawable(null)
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                imagePreview != null -> Image(
                    imagePreview.asImageBitmap(),
                    hit.displayTitle,
                    Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit,
                )
                failed || (hit.kind == HitKind.VIDEO || hit.kind == HitKind.AUDIO) -> {
                    androidx.compose.foundation.layout.Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        LyIcon(PreviewPlaceholder.icon(hit.kind, failed), null, Color.White.copy(0.6f), size = 48.dp)
                        if (!hint.isNullOrBlank()) {
                            Text(hint, color = Color.White.copy(0.9f), fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
                        }
                    }
                }
            }
            if (hit.kind == HitKind.VIDEO) {
                if (imagePreview != null) {
                    Box(Modifier.size(48.dp).background(Color.Black.copy(0.43f), CircleShape), contentAlignment = Alignment.Center) {
                        LyIcon(LyIcons.Play, "播放", Color.White, size = 28.dp)
                    }
                }
                ContextMenus.formatDuration(hit.durationSec)?.let { label ->
                    Text(
                        label,
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(10.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.Black.copy(0.55f))
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
            if (loading) {
                Box(
                    Modifier.align(Alignment.BottomStart).fillMaxWidth().height(2.dp).background(Color(0x33245BC6)),
                ) {
                    Box(Modifier.fillMaxWidth(0.45f).height(2.dp).background(Color(0xFF245BC6)))
                }
            }
        }
        val line = ContextMenus.previewFileLine(hit, sizeBytes)
        if (!line.isNullOrBlank()) {
            Text(
                line,
                color = Color.White,
                fontSize = 11.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 10.dp),
            )
        }
    }
}

private fun displayUrl(hit: PageHit): String {
    val u = hit.displayUrl
    return u.removePrefix("https://").removePrefix("http://")
}

@Composable
private fun MenuCard(groups: List<List<MenuItem>>, speedMode: Boolean, onItem: (MenuItem, Int) -> Unit) {
    val shape = RoundedCornerShape(ContextMenuSpec.Radius)
    val fill = contextMenuFill()
    val dark = LocalLyPalette.current.isDark
    Column(
        Modifier
            .width(ContextMenuSpec.MenuWidth)
            .shadow(12.dp, shape, ambientColor = Color.Black.copy(0.18f), spotColor = Color.Black.copy(0.18f))
            .clip(shape)
            .background(fill),
    ) {
        var flat = 0
        groups.forEachIndexed { gi, g ->
            if (gi > 0) Box(Modifier.fillMaxWidth().height(ContextMenuSpec.GroupGap).background(Color.Black.copy(if (dark) 0.24f else 0.07f)))
            g.forEachIndexed { i, item ->
                val idx = flat
                MenuRow(item, speedMode) { onItem(item, if (speedMode) i else idx) }
                flat++
                if (i < g.lastIndex) HorizontalDivider(Modifier.padding(start = 16.dp), thickness = 0.5.dp, color = LyDivider)
            }
        }
    }
}

@Composable
private fun MenuRow(item: MenuItem, speedMode: Boolean, onClick: () -> Unit) {
    val enabled = item.enabled
    val color = if (enabled) LyText else LyText.copy(alpha = 0.4f)
    val iconTint = if (enabled) ScriptPanelColors.Blue else ScriptPanelColors.Blue.copy(alpha = 0.35f)
    val tall = ContextMenuSpec.hasDisabledReason(item)
    Row(
        Modifier
            .fillMaxWidth()
            .height(ContextMenuSpec.rowHeight(item))
            .clickable(enabled = enabled || speedMode, onClick = onClick)
            .testTag(ContextMenuSpec.TAG_ITEM + item.action.name)
            .padding(start = 16.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(item.title, color = color, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (tall) {
                Spacer(Modifier.height(ContextMenuSpec.ReasonGap))
                Text(item.reason!!, color = LyTextSecondary, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (!item.trailing.isNullOrBlank()) {
            Text(item.trailing, color = LyTextSecondary, fontSize = 12.sp, modifier = Modifier.padding(end = 8.dp))
        }
        val icon = iconOf(item.action)
        if (icon != 0 && !speedMode) LyIcon(icon, item.title, iconTint, size = 20.dp)
        else if (item.action == MenuAction.PLAYBACK_SPEED && !speedMode) {
            LyIcon(LyIcons.TextSize, item.title, iconTint, size = 20.dp)
        }
    }
}

fun iconOf(action: MenuAction): Int = when (action.icon) {
    "new_tab" -> LyIcons.NewTab
    "background" -> LyIcons.BackgroundTab
    "incognito" -> LyIcons.Incognito
    "link" -> LyIcons.Link
    "notes" -> LyIcons.Notes
    "share" -> LyIcons.Share
    "star" -> LyIcons.Star
    "download" -> LyIcons.Download
    "copy" -> LyIcons.Copy
    "image_search" -> LyIcons.ImageSearch
    "pip" -> LyIcons.PictureInPicture
    "text_size" -> LyIcons.TextSize
    "call" -> LyIcons.Call
    "mail" -> LyIcons.Mail
    "place" -> LyIcons.Place
    "sms" -> LyIcons.Sms
    else -> 0
}

/** 字母兜底时的圆底色（SiteIcon 本身不画底，白字在浅色卡片上会看不见）。 */
internal fun letterIconColor(url: String): androidx.compose.ui.graphics.Color {
    val host = com.seleneling.browser.contextmenu.PageHits.hostOf(url) ?: url
    val palette = listOf(
        androidx.compose.ui.graphics.Color(0xFF3C3C3E),
        androidx.compose.ui.graphics.Color(0xFFE24B4A),
        androidx.compose.ui.graphics.Color(0xFF0A84FF),
        androidx.compose.ui.graphics.Color(0xFF34C759),
        androidx.compose.ui.graphics.Color(0xFFFF9F0A),
        androidx.compose.ui.graphics.Color(0xFFAF52DE),
    )
    return palette[kotlin.math.abs(host.hashCode()) % palette.size]
}
