package com.seleneling.browser.download

import androidx.annotation.DrawableRes
import com.seleneling.browser.ui.icons.LyIcons

/**
 * 0.3.20：下载文件类型 → 图标的共享映射，下载确认面板与下载列表共用。
 * 未知类型兜底为通用文件图标（[LyIcons.File]），不另设图标。
 */
object DownloadIcons {
    @DrawableRes
    fun icon(kind: DownloadSheetInfo.Kind): Int = when (kind) {
        DownloadSheetInfo.Kind.APK -> LyIcons.Android
        DownloadSheetInfo.Kind.ARCHIVE -> LyIcons.FolderZip
        DownloadSheetInfo.Kind.DOCUMENT -> LyIcons.Description
        DownloadSheetInfo.Kind.PDF -> LyIcons.PictureAsPdf
        DownloadSheetInfo.Kind.IMAGE -> LyIcons.Image
        DownloadSheetInfo.Kind.VIDEO -> LyIcons.VideoFile
        DownloadSheetInfo.Kind.AUDIO -> LyIcons.AudioFile
        DownloadSheetInfo.Kind.TEXT -> LyIcons.ReadingList
        DownloadSheetInfo.Kind.WEB -> LyIcons.Code
        DownloadSheetInfo.Kind.EXECUTABLE -> LyIcons.Terminal
        DownloadSheetInfo.Kind.FILE -> LyIcons.File
    }

    /** 文件名 + MIME → 图标（先按 [DownloadSheetInfo.kind] 判类型再映射）。 */
    @DrawableRes
    fun icon(fileName: String, mimeType: String?): Int =
        icon(DownloadSheetInfo.kind(fileName, mimeType))
}
