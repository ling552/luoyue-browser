package com.seleneling.browser.ui.chrome

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.view.View

/**
 * 0.3.2：采样「胶囊正下方那块网页」的平均亮度，决定透明胶囊的墨色和状态栏图标深浅。
 *
 * 做法：把 WebView 在胶囊矩形里的那一小块按比例画进一张 32×8 的小位图（View.draw + 软件画布，
 * 画布先缩放、再平移到胶囊位置，只光栅化这一小块），逐像素求平均亮度。
 * 不用 PixelCopy 截屏，因为截屏会把胶囊自己的字也算进去，墨色变了亮度跟着变，会来回抖。
 *
 * 频率：页面加载完、滚动停下各采一次；滚动中最多每 [MIN_INTERVAL_MS] 采一次（低频）。
 * 采不到（视图未布局、WebView 拒绝软件绘制）返回 null，由调用方用 theme-color / 主题底色兜底。
 */
object IslandLuminanceSampler {
    const val SAMPLE_W = 32
    const val SAMPLE_H = 8
    const val MIN_INTERVAL_MS = 200L

    private var last = 0L

    /** 节流：距离上次采样不到 [MIN_INTERVAL_MS] 返回 false。 */
    fun due(now: Long = SystemClock.uptimeMillis(), force: Boolean = false): Boolean {
        if (!force && now - last < MIN_INTERVAL_MS) return false
        last = now
        return true
    }

    /** [left]/[top]/[width]/[height]：胶囊矩形，在 [view] 自己的坐标系里（像素）。 */
    fun sample(view: View, left: Float, top: Float, width: Float, height: Float): Float? {
        if (view.width <= 0 || view.height <= 0 || width <= 1f || height <= 1f) return null
        return runCatching {
            val bmp = Bitmap.createBitmap(SAMPLE_W, SAMPLE_H, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            c.drawColor(android.graphics.Color.WHITE) // 网页透明处按白页算
            c.scale(SAMPLE_W / width, SAMPLE_H / height)
            c.translate(-left - view.scrollX, -top - view.scrollY)
            view.draw(c)
            val px = IntArray(SAMPLE_W * SAMPLE_H)
            bmp.getPixels(px, 0, SAMPLE_W, 0, 0, SAMPLE_W, SAMPLE_H)
            bmp.recycle()
            IslandTransparent.averageLuminance(px)
        }.getOrNull()
    }
}

/**
 * 0.3.3（安卓设计稿 34）：网页顶边颜色 —— 灵动工具栏背后的条带不加自己的底色，而是露出网页自己的顶部颜色。
 * 把 WebView 最上面 [edgePx] 像素画进 32×2 小位图求平均色；采不到返回 null。
 * 0.3.5 灵动工具栏条带不得再调用此函数（顶边像素平均是发灰发糊的原因）；改用 html/body 的 CSS 纯色。
 */
fun sampleTopEdgeColor(view: View, edgePx: Float = 6f): Int? {
    if (view.width <= 0 || view.height <= 0) return null
    return runCatching {
        val w = 32; val h = 2
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(android.graphics.Color.WHITE)
        c.scale(w / view.width.toFloat(), h / edgePx)
        c.translate(-view.scrollX.toFloat(), -view.scrollY.toFloat())
        view.draw(c)
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        bmp.recycle()
        averageColor(px)
    }.getOrNull()
}

/** 像素平均色（不透明）。 */
fun averageColor(px: IntArray): Int {
    if (px.isEmpty()) return android.graphics.Color.WHITE
    var r = 0L; var g = 0L; var b = 0L
    for (p in px) { r += p shr 16 and 0xFF; g += p shr 8 and 0xFF; b += p and 0xFF }
    val n = px.size
    return (0xFF shl 24) or ((r / n).toInt() shl 16) or ((g / n).toInt() shl 8) or (b / n).toInt()
}

/** 壁纸顶部（状态栏那一条，约上 8%）的平均亮度：主页 / 设置在壁纸上时决定状态栏图标深浅。 */
fun wallpaperTopLuminance(bitmap: Bitmap): Float? = runCatching {
    val h = (bitmap.height * 0.08f).toInt().coerceAtLeast(1)
    val small = Bitmap.createScaledBitmap(Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, h), 32, 4, true)
    val px = IntArray(32 * 4)
    small.getPixels(px, 0, 32, 0, 0, 32, 4)
    IslandTransparent.averageLuminance(px)
}.getOrNull()
