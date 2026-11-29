package com.seleneling.browser.scan

/**
 * 相册大图按 ContentScale.Fit 摆放时，多码标记必须加上信箱留白偏移，
 * 不能直接用 nx/ny 乘满屏宽高。
 */
object ScanLayout {
    data class Fitted(
        val left: Float,
        val top: Float,
        val width: Float,
        val height: Float,
        val scale: Float,
    )

    fun fit(boxWidth: Float, boxHeight: Float, imageWidth: Int, imageHeight: Int): Fitted {
        val iw = imageWidth.coerceAtLeast(1).toFloat()
        val ih = imageHeight.coerceAtLeast(1).toFloat()
        val bw = boxWidth.coerceAtLeast(0f)
        val bh = boxHeight.coerceAtLeast(0f)
        val scale = if (iw <= 0f || ih <= 0f) 1f else minOf(bw / iw, bh / ih)
        val w = iw * scale
        val h = ih * scale
        val left = (bw - w) / 2f
        val top = (bh - h) / 2f
        return Fitted(left, top, w, h, scale)
    }

    fun markerCenter(fitted: Fitted, nx: Float, ny: Float): Pair<Float, Float> =
        (fitted.left + nx.coerceIn(0f, 1f) * fitted.width) to (fitted.top + ny.coerceIn(0f, 1f) * fitted.height)

    /**
     * 把旋转图上的归一化坐标映回原图朝向。
     * [degrees] 是原图顺时针转到成功解码那一帧的角度（0 / 90 / 180 / 270），
     * 与 [android.graphics.Matrix.postRotate] 一致。
     */
    fun mapNormalizedFromRotated(nx: Float, ny: Float, degrees: Int): Pair<Float, Float> {
        val x = nx.coerceIn(0f, 1f)
        val y = ny.coerceIn(0f, 1f)
        return when (((degrees % 360) + 360) % 360) {
            90 -> y to (1f - x)
            180 -> (1f - x) to (1f - y)
            270 -> (1f - y) to x
            else -> x to y
        }
    }
}
