package com.seleneling.browser.ui.glass

import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.view.View
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.seleneling.browser.ui.theme.LightPalette
import com.seleneling.browser.ui.theme.LocalLyPalette
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.seleneling.browser.wallpaper.WallpaperChoice
import com.seleneling.browser.wallpaper.WallpaperPreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

/** 读取壁纸图片（相册图或正式预设素材）；渐变占位返回 null。 */
@Composable
fun rememberWallpaperImage(choice: WallpaperChoice): State<ImageBitmap?> {
    val context = LocalContext.current
    val maxEdge = context.resources.displayMetrics.let { max(it.widthPixels, it.heightPixels) }
    return produceState<ImageBitmap?>(null, choice) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                when (choice) {
                    is WallpaperChoice.Custom -> {
                        val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeFile(choice.path, b)
                        var s = 1
                        while (max(b.outWidth, b.outHeight) / (s * 2) >= maxEdge) s *= 2
                        BitmapFactory.decodeFile(choice.path, BitmapFactory.Options().apply { inSampleSize = s })?.asImageBitmap()
                    }
                    is WallpaperChoice.Preset -> choice.preset.drawableRes?.let {
                        BitmapFactory.decodeResource(context.resources, it)?.asImageBitmap()
                    }
                    WallpaperChoice.None -> null
                }
            }.getOrNull()
        }
    }
}

fun DrawScope.drawWallpaper(choice: WallpaperChoice, image: ImageBitmap?, target: Size = size, base: Color = LightPalette.background) {
    when {
        image != null -> drawImageCrop(image, target)
        choice is WallpaperChoice.Preset -> drawPresetGradient(choice.preset, target)
        else -> drawRect(base, size = target)
    }
}

/** 预设壁纸的渐变占位：对角渐变 + 光斑 + 两道淡白弧线（与设计稿 08 风格一致）。 */
fun DrawScope.drawPresetGradient(preset: WallpaperPreset, target: Size = size) {
    val colors = preset.colors.map { Color(it) }
    drawRect(Brush.linearGradient(colors, start = Offset.Zero, end = Offset(target.width, target.height)), size = target)
    val glowCenter = Offset(target.width * 0.42f, target.height * 0.55f)
    drawRect(
        Brush.radialGradient(listOf(Color(preset.glow).copy(alpha = 0.75f), Color.Transparent), glowCenter, target.maxDimension * 0.45f),
        size = target,
    )
    val stroke = Stroke(width = target.minDimension * 0.006f + 1f)
    drawOval(Color.White.copy(alpha = 0.16f), Offset(-target.width * 0.2f, -target.height * 0.12f),
        Size(target.width * 1.0f, target.height * 0.36f), style = stroke)
    drawOval(Color.White.copy(alpha = 0.14f), Offset(target.width * 0.1f, target.height * 0.35f),
        Size(target.width * 0.85f, target.height * 0.7f), style = stroke)
}

private fun DrawScope.drawImageCrop(image: ImageBitmap, target: Size) {
    val scale = max(target.width / image.width, target.height / image.height)
    val w = (image.width * scale).roundToInt()
    val h = (image.height * scale).roundToInt()
    drawImage(
        image,
        dstOffset = IntOffset(((target.width - w) / 2).roundToInt(), ((target.height - h) / 2).roundToInt()),
        dstSize = IntSize(w, h),
    )
}

@Composable
fun WallpaperLayer(choice: WallpaperChoice, image: ImageBitmap?, modifier: Modifier = Modifier) {
    val base = LocalLyPalette.current.background
    Canvas(modifier) { drawWallpaper(choice, image, base = base) }
}

/** 下采样倍数与模糊半径：1/8 尺寸 + 半径 3 的三次盒式模糊 ≈ 全尺寸约 24px 的高斯模糊。 */
const val BACKDROP_DOWNSCALE = 8
const val BACKDROP_BLUR_RADIUS = 3

/** 把一张小图原地模糊（ImageBitmap 需可变，ARGB_8888）。 */
fun blurInPlace(image: ImageBitmap, radius: Int = BACKDROP_BLUR_RADIUS): ImageBitmap {
    val bmp = image.asAndroidBitmap()
    val w = bmp.width
    val h = bmp.height
    val px = IntArray(w * h)
    bmp.getPixels(px, 0, w, 0, 0, w, h)
    val out = BoxBlur.blur(px, w, h, radius)
    return if (bmp.isMutable) {
        bmp.setPixels(out, 0, w, 0, 0, w, h); image
    } else {
        android.graphics.Bitmap.createBitmap(out, w, h, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
    }
}

/** 预先模糊好的整屏图，按根尺寸拉伸贴入。 */
fun blurredImageBackdrop(image: ImageBitmap) = GlassBackdrop { root ->
    drawImage(
        image, dstOffset = IntOffset.Zero,
        dstSize = IntSize(root.width.roundToInt(), root.height.roundToInt()),
        filterQuality = FilterQuality.Low,
    )
}

/** 壁纸背景源：后台线程渲染 1/8 尺寸并模糊，只在壁纸或尺寸变化时重算。 */
@Composable
fun rememberWallpaperBackdrop(choice: WallpaperChoice, image: ImageBitmap?, rootSize: Size): State<GlassBackdrop?> {
    val base = LocalLyPalette.current.background
    return produceState<GlassBackdrop?>(null, choice, image, rootSize, base) {
        value = if (choice is WallpaperChoice.None || rootSize.width <= 0f) null else withContext(Dispatchers.Default) {
            runCatching {
                val w = (rootSize.width / BACKDROP_DOWNSCALE).roundToInt().coerceAtLeast(1)
                val h = (rootSize.height / BACKDROP_DOWNSCALE).roundToInt().coerceAtLeast(1)
                val small = ImageBitmap(w, h)
                CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(small), Size(w.toFloat(), h.toFloat())) {
                    drawWallpaper(choice, image, size, base)
                }
                blurredImageBackdrop(blurInPlace(small))
            }.getOrNull()
        }
    }
}

/** 网页快照（低分辨率），以及它在根坐标里的位置。 */
class WebSnapshot(val image: ImageBitmap, val topLeft: Offset, val size: Size)

/**
 * 网页背景源：[snapshot] 已是模糊过的小图（见 [captureBlurredSnapshot]）。
 * 0.2.6：网页不再铺到工具栏下面（底部给胶囊/导航栏留了一条），这条区域和状态栏区域用快照
 * 最底/最顶的一段**镜像延伸**填上，所以玻璃胶囊后面看到的仍是「模糊的网页」，接缝处颜色连续。
 */
fun webBackdrop(snapshot: WebSnapshot?, base: Color) = GlassBackdrop { root ->
    drawRect(base, size = root)
    snapshot?.let { s ->
        drawWebSnapshotExtended(s, root)
        // 延伸部分向外渐隐到底色：看起来是「玻璃后面模糊的网页」，而不是网站底栏又重复了一遍
        val top = s.topLeft.y
        val bottom = s.topLeft.y + s.size.height
        if (bottom < root.height) {
            drawRect(
                Brush.verticalGradient(listOf(base.copy(alpha = 0.30f), base.copy(alpha = 0.75f)), startY = bottom, endY = root.height),
                topLeft = Offset(0f, bottom), size = Size(root.width, root.height - bottom),
            )
        }
        if (top > 0f) {
            drawRect(
                Brush.verticalGradient(listOf(base.copy(alpha = 0.75f), base.copy(alpha = 0.30f)), startY = 0f, endY = top),
                size = Size(root.width, top),
            )
        }
    }
}

/** 画快照本身，并把它上下两端镜像延伸到 [root] 的顶边和底边。 */
fun DrawScope.drawWebSnapshotExtended(s: WebSnapshot, root: Size) {
    val img = s.image
    val left = s.topLeft.x.roundToInt()
    val top = s.topLeft.y.roundToInt()
    val w = s.size.width.roundToInt()
    val h = s.size.height.roundToInt()
    if (w <= 0 || h <= 0 || img.width <= 0 || img.height <= 0) return
    drawImage(img, dstOffset = IntOffset(left, top), dstSize = IntSize(w, h), filterQuality = FilterQuality.Low)
    val perPx = img.height / h.toFloat()
    val below = (root.height.roundToInt() - (top + h)).coerceIn(0, h)
    if (below > 0) {
        val slice = (below * perPx).roundToInt().coerceIn(1, img.height)
        withTransform({ scale(1f, -1f, pivot = Offset(0f, (top + h).toFloat())) }) {
            drawImage(
                img, srcOffset = IntOffset(0, img.height - slice), srcSize = IntSize(img.width, slice),
                dstOffset = IntOffset(left, top + h - below), dstSize = IntSize(w, below), filterQuality = FilterQuality.Low,
            )
        }
    }
    val above = top.coerceIn(0, h)
    if (above > 0) {
        val slice = (above * perPx).roundToInt().coerceIn(1, img.height)
        withTransform({ scale(1f, -1f, pivot = Offset(0f, top.toFloat())) }) {
            drawImage(
                img, srcOffset = IntOffset.Zero, srcSize = IntSize(img.width, slice),
                dstOffset = IntOffset(left, top), dstSize = IntSize(w, above), filterQuality = FilterQuality.Low,
            )
        }
    }
}

/** 在背景源之上再盖一层底色（例如编辑态底板之后，内层卡片看到的就是「底板后的样子」）。 */
fun GlassBackdrop.overlaid(color: Color) = GlassBackdrop { root ->
    this@overlaid.draw(this, root)
    drawRect(color, size = root)
}

/** 抓 1/8 网页快照并模糊；只在需要时调用一次。 */
fun captureBlurredSnapshot(view: View): ImageBitmap? =
    captureViewSnapshot(view, BACKDROP_DOWNSCALE)?.let { blurInPlace(it) }

/**
 * 抓一张 1/[downscale] 尺寸的网页快照（只在需要时调用一次，不逐帧）。
 * 返回 null 表示视图尚未布局或抓取失败。
 */
fun captureViewSnapshot(view: View, downscale: Int = 4): ImageBitmap? {
    if (view.width <= 0 || view.height <= 0) return null
    return runCatching {
        val bmp = android.graphics.Bitmap.createBitmap(
            (view.width / downscale).coerceAtLeast(1), (view.height / downscale).coerceAtLeast(1),
            android.graphics.Bitmap.Config.ARGB_8888,
        )
        val c = AndroidCanvas(bmp)
        c.scale(1f / downscale, 1f / downscale)
        c.translate(-view.scrollX.toFloat(), -view.scrollY.toFloat())
        view.draw(c)
        bmp.asImageBitmap()
    }.getOrNull()
}
