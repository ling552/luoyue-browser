package com.seleneling.browser.tab

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import java.util.UUID

/**
 * 0.3.23：一个标签组。标签页本身保持扁平列表，分组只是视图层 + 每标签一个 [BrowserTab.groupId]。
 * 隐身标签不进分组（见 [BrowserScreen] 的继承守卫）。
 */
data class TabGroup(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val colorArgb: Int,
    val collapsed: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
) {
    val color: Color get() = Color(colorArgb)
}

/**
 * 固定 8 色调色板（复用总览页站点徽标的配色），不做自由取色。
 * 持久化只存 [TabGroup.colorArgb]，见 [PersistedTabsCodec] v5。
 */
val TabGroupPalette: List<Color> = listOf(
    Color(0xFF245BC6),
    Color(0xFF0084C6),
    Color(0xFFE24539),
    Color(0xFF2E8B57),
    Color(0xFFC8862A),
    Color(0xFF7A4FC4),
    Color(0xFFFB7299),
    Color(0xFF24292E),
)

/** 调色板对应的 ARGB 值（新建分组时按创建顺序轮换取色）。 */
fun tabGroupPaletteArgb(): List<Int> = TabGroupPalette.map { it.toArgb() }
