package com.seleneling.browser

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.seleneling.browser.data.Bookmark
import com.seleneling.browser.ui.home.BookmarkEditorDialog
import com.seleneling.browser.ui.home.BookmarkEditorRequest
import com.seleneling.browser.ui.theme.LuoyueTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowToast

/**
 * 0.3.22：书签编辑器空值校验。
 *
 * 空白弹窗点保存时，名称或链接地址为空不保存、不关弹窗，toast 提示
 * 「名称和链接地址不能为空」；都填了才保存（名称不再静默用网址代替）。
 * 编辑已有书签时预填值直接通过校验。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xxhdpi")
class BookmarkEditorDialogTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private var saved: Triple<String, String, Boolean>? = null

    private fun setDialog(request: BookmarkEditorRequest) {
        saved = null
        rule.setContent {
            LuoyueTheme {
                BookmarkEditorDialog(
                    request = request,
                    onDismiss = {},
                    onSave = { title, url, favorite -> saved = Triple(title, url, favorite) },
                )
            }
        }
        rule.waitForIdle()
    }

    private fun clickSave() {
        rule.onNodeWithTag("bookmark-save").performClick()
        rule.waitForIdle()
    }

    @Test fun blankDialogShowsAddTitle() {
        setDialog(BookmarkEditorRequest.add("", ""))
        rule.onNodeWithText("添加书签").assertIsDisplayed()
        rule.onNodeWithTag("bookmark-editor-dialog", useUnmergedTree = true).assertExists()
    }

    @Test fun blankDialogSaveWithBothEmptyShowsToastAndDoesNotSave() {
        setDialog(BookmarkEditorRequest.add("", ""))
        clickSave()
        assertNull(saved)
        rule.onNodeWithTag("bookmark-editor-dialog", useUnmergedTree = true).assertExists()
        assertEquals("名称和链接地址不能为空", ShadowToast.getTextOfLatestToast())
    }

    @Test fun blankDialogSaveWithOnlyUrlStillRequiresTitle() {
        setDialog(BookmarkEditorRequest.add("", ""))
        rule.onNodeWithTag("bookmark-title").performTextInput("   ")
        rule.onNodeWithTag("bookmark-url").performTextInput("https://example.com")
        clickSave()
        assertNull(saved)
        rule.onNodeWithTag("bookmark-editor-dialog", useUnmergedTree = true).assertExists()
        assertEquals("名称和链接地址不能为空", ShadowToast.getTextOfLatestToast())
    }

    @Test fun blankDialogSaveWithOnlyTitleStillRequiresUrl() {
        setDialog(BookmarkEditorRequest.add("", ""))
        rule.onNodeWithTag("bookmark-title").performTextInput("我的站")
        clickSave()
        assertNull(saved)
        rule.onNodeWithTag("bookmark-editor-dialog", useUnmergedTree = true).assertExists()
        assertEquals("名称和链接地址不能为空", ShadowToast.getTextOfLatestToast())
    }

    @Test fun blankDialogSaveWithBothFieldsSavesTrimmedValues() {
        setDialog(BookmarkEditorRequest.add("", ""))
        rule.onNodeWithTag("bookmark-title").performTextInput("  我的站  ")
        rule.onNodeWithTag("bookmark-url").performTextInput("https://example.com")
        clickSave()
        assertEquals(Triple("我的站", "https://example.com", true), saved)
        assertEquals(0, ShadowToast.shownToastCount())
    }

    @Test fun editDialogPrefilledValuesSaveDirectly() {
        setDialog(
            BookmarkEditorRequest.edit(
                Bookmark(id = 7, title = "旧站", url = "https://old.example", isFavorite = false),
            ),
        )
        rule.onNodeWithText("编辑书签").assertIsDisplayed()
        clickSave()
        assertEquals(Triple("旧站", "https://old.example", false), saved)
        assertEquals(0, ShadowToast.shownToastCount())
    }
}
