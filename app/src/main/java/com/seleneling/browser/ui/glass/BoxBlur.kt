package com.seleneling.browser.ui.glass

/**
 * 纯 Kotlin 的三次盒式模糊（近似高斯），用于把背景源（壁纸 / 网页快照）
 * 预先模糊成一张小图。只在背景源变化时算一次，绘制时只是贴图，不逐帧计算。
 */
object BoxBlur {
    fun blur(pixels: IntArray, width: Int, height: Int, radius: Int, passes: Int = 3): IntArray {
        if (radius <= 0 || width <= 0 || height <= 0) return pixels
        var src = pixels.copyOf()
        val tmp = IntArray(src.size)
        repeat(passes) {
            pass(src, tmp, width, height, radius, horizontal = true)
            pass(tmp, src, width, height, radius, horizontal = false)
        }
        return src
    }

    private fun pass(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
        val lines = if (horizontal) h else w
        val len = if (horizontal) w else h
        val window = 2 * r + 1
        for (line in 0 until lines) {
            var a = 0; var rr = 0; var g = 0; var b = 0
            fun idx(i: Int): Int {
                val c = i.coerceIn(0, len - 1)
                return if (horizontal) line * w + c else c * w + line
            }
            for (i in -r..r) {
                val p = src[idx(i)]
                a += p ushr 24; rr += (p shr 16) and 0xFF; g += (p shr 8) and 0xFF; b += p and 0xFF
            }
            for (i in 0 until len) {
                dst[idx(i)] = ((a / window) shl 24) or ((rr / window) shl 16) or ((g / window) shl 8) or (b / window)
                val outP = src[idx(i - r)]
                val inP = src[idx(i + r + 1)]
                a += (inP ushr 24) - (outP ushr 24)
                rr += ((inP shr 16) and 0xFF) - ((outP shr 16) and 0xFF)
                g += ((inP shr 8) and 0xFF) - ((outP shr 8) and 0xFF)
                b += (inP and 0xFF) - (outP and 0xFF)
            }
        }
    }
}
