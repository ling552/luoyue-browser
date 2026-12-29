package com.seleneling.browser

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.seleneling.browser.download.DownloadItem
import com.seleneling.browser.download.DownloadStatus
import com.seleneling.browser.ui.chrome.BottomCapsule
import com.seleneling.browser.ui.chrome.CapsuleActions
import com.seleneling.browser.ui.chrome.CapsuleState
import com.seleneling.browser.ui.chrome.Security
import com.seleneling.browser.ui.chrome.TopCompactToolbar
import com.seleneling.browser.ui.icons.LyIcons
import com.seleneling.browser.ui.pages.DownloadsPage
import com.seleneling.browser.ui.theme.LuoyueTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 0.4.0（Issue #18 / #19 / #23）：下载行、工具栏主页按钮、下载搜索与筛选界面；0.4.1 补充行内图标按钮。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Release040Test {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val now = 1_800_000_000_000L

    private fun item(id: String, name: String, status: DownloadStatus = DownloadStatus.COMPLETED, total: Long = 2L * 1024 * 1024) =
        DownloadItem(
            id = id, url = "https://example.test/$name", fileName = name, mimeType = null,
            totalBytes = total, downloadedBytes = if (status == DownloadStatus.COMPLETED) total else total / 2,
            status = status, localUri = if (status == DownloadStatus.COMPLETED) "file:///tmp/$name" else null,
            createdAtEpochMs = now,
        )

    @Test fun completedDownloadRowHasNoInlineOpenAndWholeRowHandlesClickAndLongPress() {
        var opened = 0
        rule.setContent {
            LuoyueTheme {
                Box(Modifier.width(393.dp)) {
                    DownloadsPage(items = listOf(item("done", "report.pdf")), onBack = {}, onOpenFile = { opened++ }, autoRefresh = false, nowMs = now)
                }
            }
        }
        rule.onNodeWithText("打开").assertDoesNotExist()
        rule.onNodeWithTag("download-row-done").performClick()
        assertEquals(1, opened)
        rule.onNodeWithTag("download-row-done").performTouchInput { longClick() }
        rule.waitForIdle()
        rule.onNodeWithText("打开").assertExists()
    }

    /** 0.4.1（Issue #18 追加）：行内暂停 / 继续 / 取消 / 重试改为官方图标按钮，不显示文字动作。 */
    @Test fun downloadRowActionsAreIconButtonsAndKeepCallbacks() {
        var paused = 0
        var resumed = 0
        var canceled = 0
        var retried = 0
        val running = item("run", "movie.mp4", DownloadStatus.RUNNING)
        val pausedItem = item("pause", "book.pdf", DownloadStatus.PAUSED)
        val failed = item("fail", "setup.apk", DownloadStatus.FAILED)
        val systemRunning = item("sys", "system.apk", DownloadStatus.RUNNING).copy(systemDownloadId = 7L)
        rule.setContent {
            LuoyueTheme {
                Box(Modifier.width(393.dp)) {
                    DownloadsPage(
                        items = listOf(running, pausedItem, failed, systemRunning),
                        onBack = {}, autoRefresh = false, nowMs = now,
                        onPause = { paused++ }, onResume = { resumed++ },
                        onRetry = { retried++ }, onCancel = { canceled++ },
                    )
                }
            }
        }
        listOf("暂停", "继续", "取消", "重试").forEach { rule.onNodeWithText(it).assertDoesNotExist() }
        rule.onNodeWithContentDescription("暂停下载").performClick()
        rule.onNodeWithContentDescription("继续下载").performClick()
        rule.onNodeWithContentDescription("重试下载").performClick()
        rule.onNodeWithContentDescription("取消下载").performClick()
        assertEquals(1, paused)
        assertEquals(1, resumed)
        assertEquals(1, retried)
        assertEquals(1, canceled)
        // 图标均为 Google Material Symbols 官方矢量资源（不手绘）。
        assertEquals(R.drawable.msr_pause, LyIcons.Pause)
        assertEquals(R.drawable.msr_play_arrow, LyIcons.Play)
        assertEquals(R.drawable.msr_refresh, LyIcons.Refresh)
        assertEquals(R.drawable.msr_close, LyIcons.Close)
    }

    @Test fun downloadFilterDialogSupportsMultiTypeAndSearchRowToggles() {
        val items = listOf(
            item("doc", "report.pdf"),
            item("zip", "archive.zip"),
            item("vid", "movie.mp4"),
        )
        rule.setContent {
            LuoyueTheme {
                Box(Modifier.width(393.dp)) {
                    DownloadsPage(items = items, onBack = {}, autoRefresh = false, nowMs = now)
                }
            }
        }
        rule.onNodeWithText("下载").assertExists()
        rule.onNodeWithTag("download-filter-open").performClick()
        rule.onNodeWithTag("download-filter-dialog").assertExists()
        rule.onNodeWithTag("download-filter-type-ARCHIVE").performClick()
        rule.onNodeWithTag("download-filter-type-DOCUMENT").performClick()
        rule.onNodeWithText("应用").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("archive.zip", substring = true).assertExists()
        rule.onNodeWithText("report.pdf", substring = true).assertExists()
        rule.onNodeWithText("movie.mp4", substring = true).assertDoesNotExist()

        // 重置筛选后全部恢复
        rule.onNodeWithTag("download-filter-open").performClick()
        rule.onNodeWithText("重置").performClick()
        rule.onNodeWithText("应用").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("movie.mp4", substring = true).assertExists()

        // 搜索图标位于筛选按钮左侧；搜索时标题行变输入框，筛选按钮变叉按钮。
        rule.onNodeWithTag("download-search-open").performClick()
        rule.onNodeWithTag("download-search-field").performTextInput("zip")
        rule.waitForIdle()
        rule.onNodeWithText("archive.zip", substring = true).assertExists()
        rule.onNodeWithText("report.pdf", substring = true).assertDoesNotExist()
        rule.onNodeWithTag("download-search-close").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("下载").assertExists()
        rule.onNodeWithText("report.pdf", substring = true).assertExists()
        rule.onNodeWithText("movie.mp4", substring = true).assertExists()
    }

    private fun capsuleState(home: Boolean) = CapsuleState(
        host = if (home) "" else "example.test", security = if (home) Security.NONE else Security.SECURE,
        loading = false, canBack = false, canForward = false, canShare = false, tabCount = 1,
        homeSelected = home, isIncognito = false,
    )

    private fun capsuleActions() = CapsuleActions(
        onHome = {}, onStartEdit = {}, onSecurity = {}, onReload = {}, onBack = {},
        onForward = {}, onShare = {}, onTabs = {}, onMenu = {},
    )

    @Test fun bottomCapsuleHidesHomeButtonOnHome() {
        rule.setContent {
            LuoyueTheme {
                Box(Modifier.width(393.dp)) {
                    BottomCapsule(capsuleState(home = true), capsuleActions(), tint = null)
                }
            }
        }
        rule.onNodeWithContentDescription("主页").assertDoesNotExist()
    }

    @Test fun topCompactToolbarShowsHomeButtonOnPageAndHidesOnHome() {
        rule.setContent {
            LuoyueTheme {
                Box(Modifier.width(393.dp)) {
                    TopCompactToolbar(capsuleState(home = false), capsuleActions(), tint = null)
                }
            }
        }
        rule.onNodeWithContentDescription("主页").assertExists()
    }

    @Test fun topCompactToolbarHidesHomeButtonOnHome() {
        rule.setContent {
            LuoyueTheme {
                Box(Modifier.width(393.dp)) {
                    TopCompactToolbar(capsuleState(home = true), capsuleActions(), tint = null)
                }
            }
        }
        rule.onNodeWithContentDescription("主页").assertDoesNotExist()
    }
}
