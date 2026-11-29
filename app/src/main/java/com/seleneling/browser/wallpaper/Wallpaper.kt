package com.seleneling.browser.wallpaper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.seleneling.browser.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 预设壁纸。正式素材在 `res/drawable-nodpi/wallpaper_<id>.webp`，
 * 由 `tools/wallpapers/gen.py` 程序化生成；[colors]/[glow] 保留作图片加载前的渐变底色。
 */
data class WallpaperPreset(
    val id: String,
    val name: String,
    val colors: List<Long>,
    val glow: Long,
    val drawableRes: Int? = null,
)

/** 当前/待预览的壁纸。 */
sealed interface WallpaperChoice {
    val id: String
    val name: String

    data object None : WallpaperChoice {
        override val id = "none"
        override val name = "无壁纸"
    }

    data class Preset(val preset: WallpaperPreset) : WallpaperChoice {
        override val id get() = preset.id
        override val name get() = preset.name
    }

    /** 从相册选择，已复制进应用私有目录。 */
    data class Custom(val path: String) : WallpaperChoice {
        override val id get() = "custom"
        override val name get() = "相册图片"
    }
}

object WallpaperPresets {
    val all: List<WallpaperPreset> = listOf(
        WallpaperPreset(
            "mist", "晨雾", listOf(0xFFE9D3C8, 0xFFD4BFCA, 0xFFB7C3D6), glow = 0xFFF3E4DA,
            drawableRes = R.drawable.wallpaper_mist,
        ),
        WallpaperPreset(
            "lake", "湖光", listOf(0xFF2E5C78, 0xFF3F7F92, 0xFF7DB9B0), glow = 0xFF79C0C4,
            drawableRes = R.drawable.wallpaper_lake,
        ),
        WallpaperPreset(
            "sunset", "晚霞", listOf(0xFFC9724E, 0xFFB65466, 0xFFC4517A), glow = 0xFFE59A6A,
            drawableRes = R.drawable.wallpaper_sunset,
        ),
        WallpaperPreset(
            "forest", "林间", listOf(0xFF2E5A40, 0xFF3F7A50, 0xFF93BB7E), glow = 0xFF6CA46C,
            drawableRes = R.drawable.wallpaper_forest,
        ),
        WallpaperPreset(
            "night", "夜蓝", listOf(0xFF2A3666, 0xFF243058, 0xFF1A2244), glow = 0xFF4C5FA6,
            drawableRes = R.drawable.wallpaper_night,
        ),
        WallpaperPreset(
            "moon", "月白", listOf(0xFFD9DDE8, 0xFFC5C9DA, 0xFFAAB4CB), glow = 0xFFF1EEE8,
            drawableRes = R.drawable.wallpaper_moon,
        ),
    )

    fun byId(id: String?): WallpaperPreset? = all.firstOrNull { it.id == id }
}

class WallpaperStore private constructor(private val context: Context) {
    private val prefs = context.getSharedPreferences("luoyue_wallpaper", Context.MODE_PRIVATE)
    private val _current = MutableStateFlow(read())
    val current: StateFlow<WallpaperChoice> = _current.asStateFlow()

    fun apply(choice: WallpaperChoice) {
        _current.value = choice
        prefs.edit().putString(K_ID, choice.id)
            .putString(K_PATH, (choice as? WallpaperChoice.Custom)?.path).apply()
        // 清理不再使用的相册图片
        dir().listFiles()?.forEach { f ->
            if (f.absolutePath != (choice as? WallpaperChoice.Custom)?.path && f.name.startsWith("pending").not()) f.delete()
        }
    }

    /**
     * 把相册图片按屏幕尺寸缩小后复制进私有目录（不需要存储权限），返回待预览的选择。
     * 预览取消时调用 [discardPending]。
     */
    suspend fun importFromPicker(uri: Uri, maxEdge: Int): WallpaperChoice.Custom? = withContext(Dispatchers.IO) {
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxEdge) sample *= 2
            val bmp = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            } ?: return@runCatching null
            val out = File(dir(), "wallpaper-${System.currentTimeMillis()}.jpg")
            out.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            bmp.recycle()
            WallpaperChoice.Custom(out.absolutePath)
        }.getOrNull()
    }

    fun discardPending(choice: WallpaperChoice) {
        val path = (choice as? WallpaperChoice.Custom)?.path ?: return
        if (path != (current.value as? WallpaperChoice.Custom)?.path) File(path).delete()
    }

    private fun dir() = File(context.filesDir, "wallpapers").apply { mkdirs() }

    private fun read(): WallpaperChoice {
        val id = prefs.getString(K_ID, null)
        WallpaperPresets.byId(id)?.let { return WallpaperChoice.Preset(it) }
        if (id == "custom") {
            val path = prefs.getString(K_PATH, null)
            if (path != null && File(path).exists()) return WallpaperChoice.Custom(path)
        }
        return WallpaperChoice.None
    }

    companion object {
        private const val K_ID = "wallpaper_id"
        private const val K_PATH = "wallpaper_path"
        @Volatile private var instance: WallpaperStore? = null
        fun get(context: Context): WallpaperStore = instance ?: synchronized(this) {
            instance ?: WallpaperStore(context.applicationContext).also { instance = it }
        }
    }
}
