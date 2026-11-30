package com.seleneling.browser.ui.export

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.seleneling.browser.export.BackupPreview
import com.seleneling.browser.export.ExportCategory
import com.seleneling.browser.export.ImportCategoryPreview
import com.seleneling.browser.export.ImportMode
import com.seleneling.browser.export.ImportResult
import com.seleneling.browser.ui.theme.LuoyueTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 0.3.20：导入前确认框。
 *
 * 本机已有数据时点导入应弹确认框，列出已有数据的分类与条数；选“覆盖导入”先清后写，
 * 选“添加到现有数据”保留现有数据，取消则不导入（数据侧的覆盖/添加语义见 DataImportTest）。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xxhdpi")
class ImportConfirmDialogTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val preview = BackupPreview(
        appVersionName = "0.3.19",
        createdAt = "2026-11-30",
        categories = listOf(
            ImportCategoryPreview(ExportCategory.HISTORY, 2),
            ImportCategoryPreview(ExportCategory.BOOKMARKS, 3),
        ),
        hasVault = false,
        vaultCount = 0,
    )
    private val existing = mapOf(
        ExportCategory.HISTORY to 128,
        ExportCategory.BOOKMARKS to 5,
    )

    private var replaced = false
    private var added = false
    private var dismissed = false

    private fun show(confirm: Map<ExportCategory, Int>?, done: ImportResult? = null) {
        replaced = false; added = false; dismissed = false
        rule.setContent {
            LuoyueTheme {
                ImportDataScreen(
                    preview = preview,
                    selection = setOf(ExportCategory.HISTORY, ExportCategory.BOOKMARKS),
                    password = "",
                    showPassword = false,
                    busy = false,
                    error = null,
                    done = done,
                    onPickFile = {},
                    onToggle = {},
                    onPassword = {},
                    onToggleShow = {},
                    onImport = {},
                    onBack = {},
                    confirmExisting = confirm,
                    onConfirmReplace = { replaced = true },
                    onConfirmAdd = { added = true },
                    onDismissConfirm = { dismissed = true },
                )
            }
        }
        rule.waitForIdle()
    }

    @Test fun dialogListsExistingDataWithCounts() {
        show(existing)
        rule.onNodeWithTag(ImportSpec.TAG_CONFIRM_DIALOG).assertExists()
        rule.onNodeWithText("导入前确认").assertExists()
        rule.onNodeWithText("历史记录：128 条", substring = true).assertExists()
        rule.onNodeWithText("收藏与书签：5 项", substring = true).assertExists()
        rule.onNodeWithText(ImportSpec.CONFIRM_REPLACE_TEXT, substring = true).assertExists()
        rule.onNodeWithText(ImportSpec.CONFIRM_ADD_TEXT, substring = true).assertExists()
        rule.onNodeWithTag(ImportSpec.TAG_CONFIRM_REPLACE).assertExists()
        rule.onNodeWithTag(ImportSpec.TAG_CONFIRM_ADD).assertExists()
        rule.onNodeWithTag(ImportSpec.TAG_CONFIRM_CANCEL).assertExists()
    }

    @Test fun tapReplaceCallsOnConfirmReplaceOnly() {
        show(existing)
        rule.onNodeWithTag(ImportSpec.TAG_CONFIRM_REPLACE).performClick()
        rule.waitForIdle()
        assertTrue(replaced)
        assertFalse(added)
        assertFalse(dismissed)
    }

    @Test fun tapAddCallsOnConfirmAddOnly() {
        show(existing)
        rule.onNodeWithTag(ImportSpec.TAG_CONFIRM_ADD).performClick()
        rule.waitForIdle()
        assertTrue(added)
        assertFalse(replaced)
        assertFalse(dismissed)
    }

    @Test fun tapCancelCallsOnDismissOnly() {
        show(existing)
        rule.onNodeWithTag(ImportSpec.TAG_CONFIRM_CANCEL).performClick()
        rule.waitForIdle()
        assertTrue(dismissed)
        assertFalse(replaced)
        assertFalse(added)
    }

    @Test fun noDialogWhenNothingExisting() {
        show(null)
        rule.onNodeWithTag(ImportSpec.TAG_CONFIRM_DIALOG).assertDoesNotExist()
        rule.onNodeWithTag(ImportSpec.TAG_BUTTON).assertExists()
    }

    @Test fun donePageNotesReplaceMode() {
        show(null, ImportResult(mapOf(ExportCategory.HISTORY to 2), mode = ImportMode.REPLACE))
        rule.onNodeWithText("已按覆盖方式导入", substring = true).assertExists()
    }

    @Test fun donePageDoesNotNoteAddMode() {
        show(null, ImportResult(mapOf(ExportCategory.HISTORY to 2), mode = ImportMode.ADD))
        rule.onNodeWithText("已按覆盖方式导入", substring = true).assertDoesNotExist()
    }
}
