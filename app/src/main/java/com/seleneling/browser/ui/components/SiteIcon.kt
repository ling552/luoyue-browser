package com.seleneling.browser.ui.components

import android.graphics.BitmapFactory
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import com.seleneling.browser.data.favicon.FaviconRepository
import com.seleneling.browser.data.favicon.faviconFallbackLetter
import com.seleneling.browser.data.favicon.faviconImageWithinLimits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 可替换的图标来源：截图/测试注入本地字节，生产使用 [FaviconRepository]。 */
fun interface FaviconLoader {
    suspend fun load(pageUrl: String): ByteArray?
}

/**
 * 站点图标加载总开关。false 时 [SiteIcon] 不调用注入的 [FaviconLoader]，
 * 也不创建 [FaviconRepository]、不读磁盘、不发网络请求，只显示字母兜底。
 * 生产主页默认开启；隐身模式关闭。
 */
val LocalFaviconNetworkEnabled = staticCompositionLocalOf { true }

/**
 * 硬隐私边界：false 时即使上层把 [LocalFaviconNetworkEnabled] 重新 provide 为 true，
 * [SiteIcon] 也完全跳过图标加载。壁纸预览用它，避免被 FavoritesHome 内部的
 * 隐身策略或测试注入的 loader 绕过。
 */
val LocalFaviconLoadingEnabled = staticCompositionLocalOf { true }

/**
 * 离线图标注入点。测试只在 Compose 树里提供它，不访问网络；
 * 传 null 时走真实仓库（Robolectric/预览环境会被自动禁用）。
 */
val LocalFaviconLoader = staticCompositionLocalOf<FaviconLoader?> { null }

/**
 * 圆形站点图标：按书签 URL 从网站自身取 favicon，失败时显示标题首字。
 * 图片加载期间也先显示首字，URL 变化会清空旧图，避免串图。
 */
@Composable
fun SiteIcon(
    url: String,
    title: String,
    size: Dp,
    modifier: Modifier = Modifier,
    /** 0.3.7：保险箱用圆角方块（设计稿 42/43）；默认圆形。 */
    shape: androidx.compose.ui.graphics.Shape = CircleShape,
    /**
     * 0.3.19：无图显示首字字母时的底色；有图时不画底——透明 favicon 的透明处不再
     * 透出底色（主页收藏格曾因此透出紫色）。不传时字母兜底保持透明。
     */
    fallbackBackground: Color? = null,
    permanent: Boolean = false,
) {
    val context = LocalContext.current
    val loader = LocalFaviconLoader.current
    val networkEnabled = LocalFaviconNetworkEnabled.current
    val loadingEnabled = LocalFaviconLoadingEnabled.current
    val inspection = LocalInspectionMode.current
    val targetPx = with(LocalDensity.current) { size.roundToPx() }.coerceAtLeast(1)
    var bitmap by remember(url) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(url, loader, networkEnabled, loadingEnabled, permanent, targetPx) {
        bitmap = null
        if (url.isBlank()) return@LaunchedEffect
        // false 是硬关闭：loader/仓库/磁盘/网络全都不碰，直接保留字母兜底。
        if (!loadingEnabled || !networkEnabled) return@LaunchedEffect
        // 预览/截图环境只自动禁用真实仓库；显式注入的离线 loader 仍可渲染 fixture。
        if (loader == null && (inspection || isRobolectricRuntime())) return@LaunchedEffect
        val bytes = withContext(Dispatchers.IO) {
            when {
                loader != null -> runCatching { loader.load(url) }.getOrNull()
                else -> runCatching { FaviconRepository.from(context).load(url, permanent = permanent) }.getOrNull()
            }
        } ?: return@LaunchedEffect
        val decoded = withContext(Dispatchers.IO) { decodeFavicon(bytes, targetPx) } ?: return@LaunchedEffect
        bitmap = decoded
    }

    val letter = remember(title, url) { faviconFallbackLetter(title, url) }
    // 0.3.19：底色只在无图（首字字母兜底）时画；有图时不画底，透明 favicon 的透明处
    // 透出的是卡片本身，不再是底色。
    val fallbackModifier =
        if (bitmap == null && fallbackBackground != null) Modifier.background(fallbackBackground) else Modifier
    Box(
        modifier.size(size).clip(shape).then(fallbackModifier).clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        bitmap?.let {
            Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } ?: Text(
            text = letter,
            color = Color.White,
            fontSize = (size.value * 0.50f).sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

/** 只在边界内采样解码；不支持/超大/损坏的图片返回 null，由字母兜底。 */
internal fun decodeFavicon(bytes: ByteArray, targetPx: Int): ImageBitmap? {
    if (bytes.isEmpty()) return null
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (!faviconImageWithinLimits(bounds.outWidth, bounds.outHeight)) return null
        val limit = (targetPx * 2).coerceIn(64, 512)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= limit && bounds.outHeight / (sample * 2) >= limit) sample *= 2
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
        if (decoded.width > limit * 2 || decoded.height > limit * 2) {
            decoded.recycle()
            null
        } else {
            decoded.asImageBitmap()
        }
    } catch (_: Exception) {
        null
    } catch (_: OutOfMemoryError) {
        null
    }
}

private fun isRobolectricRuntime(): Boolean =
    Build.FINGERPRINT.orEmpty().contains("robolectric", ignoreCase = true) ||
        System.getProperty("java.vm.name").orEmpty().contains("robolectric", ignoreCase = true)
