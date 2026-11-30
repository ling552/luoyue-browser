package com.seleneling.browser.ui.home

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import com.seleneling.browser.data.Bookmark
import com.seleneling.browser.ui.components.FaviconLoader
import com.seleneling.browser.ui.components.LocalFaviconLoader
import com.seleneling.browser.ui.components.LocalFaviconNetworkEnabled
import com.seleneling.browser.ui.theme.LuoyueTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 0.3.19：主页收藏长按菜单可关闭。
 *
 * 长按某收藏弹出菜单后，点空白处（遮罩）或按返回键应关闭菜单；此前菜单没有任何
 * 关闭路径，必须选一项或重启应用。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xxhdpi")
class FavoriteMenuDismissTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val favorites = listOf(
        Bookmark(1, "GitHub", "https://github.com/", isFavorite = true),
        Bookmark(2, "示例站点", "https://example.com/", isFavorite = true),
    )

    private fun showHome() {
        rule.setContent {
            LuoyueTheme {
                CompositionLocalProvider(
                    LocalFaviconLoader provides FaviconLoader { null },
                    LocalFaviconNetworkEnabled provides true,
                ) {
                    FavoritesHome(favorites, false, false, {})
                }
            }
        }
        rule.waitForIdle()
    }

    private fun longPressFirstTile() {
        rule.onNodeWithTag("favorite-tile-1").performTouchInput { longClick() }
        rule.waitForIdle()
    }

    @Test fun longPressShowsMenu_tapBlankDismisses() {
        showHome()
        longPressFirstTile()
        rule.onNodeWithTag("favorite-action-menu").assertExists()
        // 点空白处：屏幕底部（菜单之外），应触发遮罩关闭。
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        rule.onRoot().performTouchInput {
            down(Offset(root.center.x, root.bottom - 50f))
            up()
        }
        rule.waitForIdle()
        rule.onNodeWithTag("favorite-action-menu").assertDoesNotExist()
    }

    @Test fun longPressShowsMenu_backDismisses() {
        showHome()
        longPressFirstTile()
        rule.onNodeWithTag("favorite-action-menu").assertExists()
        rule.activity.onBackPressedDispatcher.onBackPressed()
        rule.waitForIdle()
        rule.onNodeWithTag("favorite-action-menu").assertDoesNotExist()
    }
}
