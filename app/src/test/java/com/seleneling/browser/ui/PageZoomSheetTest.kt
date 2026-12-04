package com.seleneling.browser.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.seleneling.browser.ui.theme.LuoyueTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 0.3.27：文字大小弹层里的页面缩放 +/- 入口必须可用。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PageZoomSheetTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun pageZoomButtonsInvokeCallbacks() {
        var zoomIn = 0
        var zoomOut = 0
        rule.setContent {
            LuoyueTheme {
                TextSizeSheet(
                    zoom = 100,
                    onZoom = {},
                    onPageZoomOut = { zoomOut++ },
                    onPageZoomIn = { zoomIn++ },
                    onDismiss = {},
                )
            }
        }
        rule.onNodeWithTag("page-zoom-in").performClick()
        rule.onNodeWithTag("page-zoom-out").performClick()
        rule.waitForIdle()
        assertEquals(1, zoomIn)
        assertEquals(1, zoomOut)
    }
}
