package com.seleneling.browser

import com.seleneling.browser.wallpaper.WallpaperPresets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperPresetsTest {
    @Test fun providesSixDistinctPresetsWithAssets() {
        val all = WallpaperPresets.all
        assertEquals(6, all.size)
        assertEquals(6, all.map { it.id }.distinct().size)
        assertTrue(all.all { it.drawableRes != null })
        assertTrue(all.all { it.name.length == 2 })
    }

    @Test fun sixthPresetIsMoonWhite() {
        val preset = WallpaperPresets.byId("moon")
        assertNotNull(preset)
        assertEquals("月白", preset!!.name)
        assertTrue(preset.colors.size >= 3)
    }
}
