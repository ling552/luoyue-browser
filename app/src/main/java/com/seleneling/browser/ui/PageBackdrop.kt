package com.seleneling.browser.ui

/**
 * 0.4.0（Issue #20）：判断当前界面是否应该显示用户壁纸。
 *
 * - 主页与地址栏搜索/编辑建议界面（编辑态）显示壁纸；
 * - 所有应用内全屏资料页/设置页显示壁纸；
 * - 普通网页（route == null 且非主页、非编辑态）不显示壁纸；
 * - 壁纸选择器与壁纸预览页有独立底图，不铺当前壁纸。
 */
internal object PageBackdrop {
    fun usesWallpaper(route: Route?, showHome: Boolean, editing: Boolean): Boolean {
        if (route == null) return showHome || editing
        return when (route) {
            Route.Wallpaper, is Route.WallpaperPreview -> false
            else -> true
        }
    }
}
