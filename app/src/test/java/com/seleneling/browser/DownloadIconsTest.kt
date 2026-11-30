package com.seleneling.browser

import com.seleneling.browser.download.DownloadIcons
import com.seleneling.browser.download.DownloadSheetInfo
import com.seleneling.browser.ui.icons.LyIcons
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 0.3.20：下载界面按文件类型显示对应图标——11 种 Kind 都映射到有效的 drawable，
 * 未知扩展名 / 无扩展名落到通用文件图标。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DownloadIconsTest {
    @Test fun allKindsMapToExpectedIcons() {
        assertEquals(LyIcons.Android, DownloadIcons.icon(DownloadSheetInfo.Kind.APK))
        assertEquals(LyIcons.FolderZip, DownloadIcons.icon(DownloadSheetInfo.Kind.ARCHIVE))
        assertEquals(LyIcons.Description, DownloadIcons.icon(DownloadSheetInfo.Kind.DOCUMENT))
        assertEquals(LyIcons.PictureAsPdf, DownloadIcons.icon(DownloadSheetInfo.Kind.PDF))
        assertEquals(LyIcons.Image, DownloadIcons.icon(DownloadSheetInfo.Kind.IMAGE))
        assertEquals(LyIcons.VideoFile, DownloadIcons.icon(DownloadSheetInfo.Kind.VIDEO))
        assertEquals(LyIcons.AudioFile, DownloadIcons.icon(DownloadSheetInfo.Kind.AUDIO))
        assertEquals(LyIcons.ReadingList, DownloadIcons.icon(DownloadSheetInfo.Kind.TEXT))
        assertEquals(LyIcons.Code, DownloadIcons.icon(DownloadSheetInfo.Kind.WEB))
        assertEquals(LyIcons.Terminal, DownloadIcons.icon(DownloadSheetInfo.Kind.EXECUTABLE))
        assertEquals(LyIcons.File, DownloadIcons.icon(DownloadSheetInfo.Kind.FILE))
    }

    @Test fun allKindsMapToValidNonZeroDrawables() {
        DownloadSheetInfo.Kind.entries.forEach { kind ->
            assertNotEquals(0, DownloadIcons.icon(kind))
        }
    }

    @Test fun allKindsMapToDistinctIcons() {
        val icons = DownloadSheetInfo.Kind.entries.map { DownloadIcons.icon(it) }.toSet()
        assertEquals(DownloadSheetInfo.Kind.entries.size, icons.size)
    }

    @Test fun iconByFileNameCoversCommonTypes() {
        assertEquals(LyIcons.Android, DownloadIcons.icon("app.apk", null))
        assertEquals(LyIcons.FolderZip, DownloadIcons.icon("a.zip", "application/zip"))
        assertEquals(LyIcons.PictureAsPdf, DownloadIcons.icon("报告.pdf", null))
        assertEquals(LyIcons.Image, DownloadIcons.icon("photo.jpg", null))
        assertEquals(LyIcons.VideoFile, DownloadIcons.icon("clip.mp4", null))
        assertEquals(LyIcons.AudioFile, DownloadIcons.icon("song.mp3", null))
        assertEquals(LyIcons.Description, DownloadIcons.icon("doc.docx", null))
        assertEquals(LyIcons.ReadingList, DownloadIcons.icon("notes.txt", null))
        assertEquals(LyIcons.Code, DownloadIcons.icon("page.html", null))
        assertEquals(LyIcons.Terminal, DownloadIcons.icon("setup.exe", null))
    }

    @Test fun unknownExtensionAndNoExtensionFallBackToGenericFile() {
        assertEquals(LyIcons.File, DownloadIcons.icon("a.xyzzy", null))
        assertEquals(LyIcons.File, DownloadIcons.icon("noext", null))
        assertEquals(LyIcons.File, DownloadIcons.icon("a.xyzzy", "application/octet-stream"))
        assertEquals(DownloadSheetInfo.Kind.FILE, DownloadSheetInfo.kind("a.xyzzy", null))
        assertEquals(DownloadSheetInfo.Kind.FILE, DownloadSheetInfo.kind("noext", null))
    }
}
