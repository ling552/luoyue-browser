package com.seleneling.browser.ui.home

import kotlin.math.roundToInt

/** 0.3.10：主页收藏网格按 dx/dy 计算拖放目标（可跨行）。纯函数，方便单测。 */
object FavoriteGridDrag {
    const val COLUMNS = 5

    fun targetIndex(
        fromIndex: Int,
        dx: Float,
        dy: Float,
        cellWidth: Float,
        cellHeight: Float,
        count: Int,
        columns: Int = COLUMNS,
    ): Int {
        if (count <= 0) return 0
        val cols = columns.coerceAtLeast(1)
        val start = fromIndex.coerceIn(0, count - 1)
        val origCol = start % cols
        val origRow = start / cols
        val width = cellWidth.takeIf { it > 0f } ?: 1f
        val height = cellHeight.takeIf { it > 0f } ?: 1f
        val targetCol = (origCol + (dx / width).roundToInt()).coerceIn(0, cols - 1)
        val targetRow = origRow + (dy / height).roundToInt()
        return (targetRow * cols + targetCol).coerceIn(0, count - 1)
    }
}
