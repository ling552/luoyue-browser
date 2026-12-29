package com.seleneling.browser.ui

import com.seleneling.browser.wallpaper.WallpaperChoice
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.4.0（Issue #20）：壁纸背景适用界面判断。 */
class PageBackdropTest {
    @Test fun homeAndEditingUseWallpaper() {
        assertTrue(PageBackdrop.usesWallpaper(route = null, showHome = true, editing = false))
        assertTrue(PageBackdrop.usesWallpaper(route = null, showHome = true, editing = true))
        // 在网页上打开搜索/编辑界面时，也以壁纸为背景；进入网页后恢复不显示。
        assertTrue(PageBackdrop.usesWallpaper(route = null, showHome = false, editing = true))
        assertFalse(PageBackdrop.usesWallpaper(route = null, showHome = false, editing = false))
    }

    @Test fun appPagesUseWallpaperButPickerAndPreviewDoNot() {
        val appPages = listOf(
            Route.Hub, Route.Settings, Route.Bookmarks, Route.History, Route.Recent,
            Route.RecentlyClosed, Route.Frequent, Route.Downloads, Route.ReadingList,
            Route.Scripts, Route.TranslateSettings, Route.HomeCustomize, Route.Vault,
            Route.ExportData, Route.ImportData, Route.ViewSource,
        )
        appPages.forEach { route ->
            assertTrue("应显示壁纸：$route", PageBackdrop.usesWallpaper(route, showHome = false, editing = false))
        }
        assertFalse(PageBackdrop.usesWallpaper(Route.Wallpaper, showHome = false, editing = false))
        assertFalse(
            PageBackdrop.usesWallpaper(
                Route.WallpaperPreview(WallpaperChoice.None),
                showHome = false,
                editing = false,
            ),
        )
    }
}
