package com.seleneling.browser.ui.home

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import com.seleneling.browser.ui.theme.LuoyueTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FavoritesHomeSearchTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Test fun homeSearchSubmitsTypedText() {
        var submitted = ""
        rule.setContent {
            LuoyueTheme {
                FavoritesHome(
                    favorites = emptyList(), isIncognito = false, onWallpaper = false,
                    onOpen = {}, onSearch = { submitted = it },
                )
            }
        }
        rule.onNodeWithTag("home-search-field").performTextInput("example.com")
        rule.onNodeWithTag("home-search-field").performImeAction()
        rule.waitForIdle()
        assertEquals("example.com", submitted)
    }
}
