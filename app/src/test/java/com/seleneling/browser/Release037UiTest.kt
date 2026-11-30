package com.seleneling.browser

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.filterToOne
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.seleneling.browser.export.ExportCategory
import com.seleneling.browser.export.ExportSummary
import com.seleneling.browser.settings.BrowserSettings
import com.seleneling.browser.ui.export.ExportDataScreen
import com.seleneling.browser.ui.export.ExportSpec
import com.seleneling.browser.ui.settings.SettingsActions
import com.seleneling.browser.ui.settings.SettingsScreen
import com.seleneling.browser.ui.theme.LuoyueTheme
import com.seleneling.browser.ui.vault.SavePasswordCard
import com.seleneling.browser.ui.vault.SavePasswordSpec
import com.seleneling.browser.ui.vault.SavePromptUi
import com.seleneling.browser.ui.vault.VaultDetailScreen
import com.seleneling.browser.ui.vault.VaultListScreen
import com.seleneling.browser.ui.vault.VaultLockScreen
import com.seleneling.browser.ui.vault.VaultSpec
import com.seleneling.browser.vault.VaultCapability
import com.seleneling.browser.vault.VaultEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xxhdpi")
class Release037UiTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun entry(id: String, host: String, user: String) =
        VaultEntry(id, "https://$host", host, "https://$host/login", user, byteArrayOf(1), 1_795_852_800_000L, 1_795_852_800_000L)

    @Test fun saveCard_newAndActions() {
        var saved: String? = null
        var never = false
        rule.setContent {
            LuoyueTheme {
                SavePasswordCard(SavePromptUi("github.com", "https://github.com/login", "ling55", "pw-123", false),
                    onSave = { saved = it }, onDismiss = {}, onNever = { never = true }, autoDismissMs = null)
            }
        }
        rule.onNodeWithText("保存 github.com 的密码？").assertExists()
        rule.onNodeWithText("保存在本机密码保险箱").assertExists()
        rule.onNodeWithText("不保存").assertExists()
        rule.onNodeWithText("保存").assertExists()
        rule.onNodeWithText("此网站永不保存").assertExists()
        rule.onNodeWithText("pw-123").assertDoesNotExist()
        rule.onNodeWithTag(SavePasswordSpec.TAG_REVEAL).performClick()
        rule.onNodeWithText("pw-123").assertExists()
        rule.onNodeWithText("ling55").performClick()
        rule.onNodeWithText("ling55").performTextReplacement("ling-new")
        rule.onNodeWithTag(SavePasswordSpec.TAG_SAVE).performClick()
        assertEquals("ling-new", saved)
        rule.onNodeWithTag(SavePasswordSpec.TAG_NEVER).performClick()
        assertTrue(never)
    }

    @Test fun saveCard_updateWording() {
        rule.setContent {
            LuoyueTheme {
                SavePasswordCard(SavePromptUi("github.com", "https://github.com/login", "ling55", "pw", true),
                    onSave = {}, onDismiss = {}, onNever = {}, autoDismissMs = null)
            }
        }
        rule.onNodeWithText("更新 github.com 的密码？").assertExists()
        rule.onNodeWithText("更新").assertExists()
    }

    @Test fun saveCard_autoDismissesAfterEightSeconds() {
        var dismissed = false
        rule.mainClock.autoAdvance = false
        rule.setContent {
            LuoyueTheme {
                SavePasswordCard(SavePromptUi("a.com", "https://a.com", "u", "p", false), onSave = {}, onDismiss = { dismissed = true }, onNever = {})
            }
        }
        rule.mainClock.advanceTimeBy(7_000)
        assertTrue(!dismissed)
        rule.mainClock.advanceTimeBy(1_500)
        assertTrue(dismissed)
    }

    @Test fun settings_vaultAndExportEntries() {
        var vault = 0; var export = 0
        rule.setContent {
            LuoyueTheme {
                SettingsScreen(BrowserSettings(), "无", false,
                    SettingsActions({}, {}, {}, {}, {}, onVault = { vault++ }, onExport = { export++ }))
            }
        }
        rule.onAllNodesWithText("隐私与防护").filterToOne(hasClickAction()).performScrollTo().performClick()
        rule.onNodeWithText("密码保险箱").performScrollTo().performClick()
        rule.onNodeWithContentDescription("返回").performClick()
        rule.onNodeWithText("数据").performScrollTo()
        rule.onNodeWithText("导出数据").performScrollTo().performClick()
        assertEquals(1, vault); assertEquals(1, export)
    }

    @Test fun settings_entriesHiddenWhenNull() {
        rule.setContent { LuoyueTheme { SettingsScreen(BrowserSettings(), "无", false, SettingsActions({}, {}, {}, {}, {})) } }
        rule.onNodeWithText("导出数据").assertDoesNotExist()
        rule.onAllNodesWithText("隐私与防护").filterToOne(hasClickAction()).performScrollTo().performClick()
        rule.onNodeWithText("密码保险箱").assertDoesNotExist()
    }

    @Test fun vaultList_showsSiteAndAccountButNoPassword() {
        var opened: String? = null
        rule.setContent {
            LuoyueTheme {
                VaultListScreen(listOf(entry("1", "github.com", "ling55"), entry("2", "zhihu.com", "138****6621")), 2, 1, "", {},
                    VaultCapability.NO_BIOMETRIC_ENROLLED, true, true, {}, {}, { opened = it.id }, {}, {}, {})
            }
        }
        rule.onNodeWithText("已保存 2 个").assertExists()
        rule.onNodeWithText("从不保存的网站（1）").assertExists()
        rule.onNodeWithText("138****6621").assertExists()
        rule.onNodeWithText(com.seleneling.browser.ui.vault.VaultColors.MASK).assertDoesNotExist()
        // 没录指纹：开关禁用（浅蓝，不用灰），说明「手机还没有录入指纹」
        rule.onNodeWithText("手机还没有录入指纹").assertExists()
        rule.onNodeWithTag(VaultSpec.TAG_FINGERPRINT).assertIsNotEnabled()
        rule.onNodeWithTag(VaultSpec.rowTag("1")).performClick()
        assertEquals("1", opened)
    }

    @Test fun vaultDetail_maskedUntilRevealed() {
        var revealed by mutableStateOf<String?>(null)
        rule.setContent {
            LuoyueTheme {
                VaultDetailScreen(entry("1", "github.com", "ling55"), revealed, 1_795_852_800_000L, {}, { revealed = "s3cret" }, {}, {}, {}, {}, {})
            }
        }
        rule.onNodeWithText("s3cret").assertDoesNotExist()
        rule.onNodeWithTag(VaultSpec.TAG_SHOW).performClick()
        rule.onNodeWithText("s3cret").assertExists()
        rule.onNodeWithText("删除此密码").assertExists()
        rule.onNodeWithText("上次使用", substring = true).assertDoesNotExist()
        rule.onNodeWithText("保存于", substring = true).assertExists()
    }

    @Test fun vaultLock_noScreenLockOffersSettings() {
        var settings = 0
        rule.setContent {
            LuoyueTheme { VaultLockScreen(VaultCapability.NO_SCREEN_LOCK, true, {}, {}, {}, { settings++ }) }
        }
        rule.onNodeWithText("去设置锁屏").performClick()
        assertEquals(1, settings)
    }

    @Test fun export_buttonNeedsMatchingPasswordWhenVaultSelected() {
        var selection by mutableStateOf(ExportCategory.entries.toSet())
        var pw by mutableStateOf("")
        var confirm by mutableStateOf("")
        val summary = ExportSummary(1284, 12, 86, 6, 5, ExportCategory.entries.associateWith { 1024L })
        rule.setContent {
            LuoyueTheme {
                ExportDataScreen(summary, selection, pw, confirm, false, false,
                    onToggle = { c -> selection = if (c in selection) selection - c else selection + c },
                    onPassword = { pw = it }, onConfirm = { confirm = it }, onToggleShow = {}, onExport = {}, onBack = {})
            }
        }
        rule.onNodeWithText("导出 10 项 · 约 0.1 MB").assertExists()
        rule.onNodeWithTag(ExportSpec.TAG_BUTTON).assertIsNotEnabled()
        rule.onNodeWithTag(ExportSpec.TAG_PASSWORD).performTextReplacement("12345678")
        rule.onNodeWithTag(ExportSpec.TAG_CONFIRM).performTextReplacement("1234567")
        rule.onNodeWithTag(ExportSpec.TAG_BUTTON).assertIsNotEnabled()
        rule.onNodeWithTag(ExportSpec.TAG_CONFIRM).performTextReplacement("12345678")
        rule.onNodeWithTag(ExportSpec.TAG_BUTTON).performScrollTo().assertIsEnabled()
        // 取消勾选保险箱：密码区隐藏，按钮可用
        rule.onNodeWithTag(ExportSpec.rowTag(ExportCategory.VAULT)).performClick()
        rule.onNodeWithTag(ExportSpec.TAG_PASSWORD_SECTION).assertDoesNotExist()
        rule.onNodeWithText("1,284 条").assertExists()
        rule.onNodeWithTag(ExportSpec.TAG_BUTTON).performScrollTo().assertIsEnabled()
    }

    @Test fun savedLine_showsSavedOrUpdatedNeverLastUsed() {
        val created = 1_795_852_800_000L
        val saved = entry("1", "github.com", "ling55")
        assertTrue(VaultSpec.savedLine(saved, created).startsWith("保存于 "))
        assertTrue(!VaultSpec.savedLine(saved, created).contains("上次使用"))
        val updated = VaultEntry("1", "https://github.com", "github.com", "https://github.com/login", "ling55", byteArrayOf(1), created, created + 60_000L, created + 90_000L)
        assertTrue(VaultSpec.savedLine(updated, created + 120_000L).startsWith("更新于 "))
        assertTrue(!VaultSpec.savedLine(updated, created + 120_000L).contains("上次使用"))
    }

    @Test fun saveCard_pausesAutoDismissWhileEditingUsername() {
        var dismissed = false
        rule.mainClock.autoAdvance = false
        rule.setContent {
            LuoyueTheme {
                SavePasswordCard(
                    SavePromptUi("a.com", "https://a.com", "u", "p", false),
                    onSave = {}, onDismiss = { dismissed = true }, onNever = {},
                    initiallyEditing = true,
                )
            }
        }
        rule.mainClock.advanceTimeBy(9_000)
        assertTrue(!dismissed)
        // 点「显示」结束编辑后，计时重新开始
        rule.onNodeWithTag(SavePasswordSpec.TAG_REVEAL).performClick()
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeBy(7_000)
        assertTrue(!dismissed)
        rule.mainClock.advanceTimeBy(1_500)
        assertTrue(dismissed)
    }
}
