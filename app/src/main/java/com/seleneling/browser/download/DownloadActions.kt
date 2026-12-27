package com.seleneling.browser.download

/**
 * 0.3.28（issue #14）：下载列表长按菜单的可用性判定。
 * 纯函数，界面（[com.seleneling.browser.ui.pages.DownloadsPage] 的长按菜单）与单测共用。
 */
object DownloadActions {
    enum class Action { OPEN, RENAME, REDOWNLOAD, COPY_LINK, SHARE, DELETE, PAUSE, RESUME, CANCEL }

    private fun isHttp(item: DownloadItem): Boolean =
        item.url.startsWith("http://", ignoreCase = true) || item.url.startsWith("https://", ignoreCase = true)

    fun enabled(action: Action, item: DownloadItem): Boolean = when (action) {
        // 打开 / 分享都要求已完成且有本地文件或系统下载记录。
        Action.OPEN -> DownloadPresentation.canOpen(item)
        Action.RENAME -> item.status == DownloadStatus.COMPLETED && !item.localUri.isNullOrBlank()
        // 重新下载走应用内下载器，只支持 http(s)，进行中的任务不重入。
        Action.REDOWNLOAD -> isHttp(item) && item.status != DownloadStatus.RUNNING && item.status != DownloadStatus.QUEUED
        Action.COPY_LINK -> item.url.isNotBlank()
        Action.SHARE -> DownloadPresentation.canOpen(item)
        Action.DELETE -> true
        Action.PAUSE -> item.systemDownloadId == null &&
            (item.status == DownloadStatus.RUNNING || item.status == DownloadStatus.QUEUED)
        Action.RESUME -> item.systemDownloadId == null && item.status == DownloadStatus.PAUSED
        Action.CANCEL -> item.status == DownloadStatus.RUNNING || item.status == DownloadStatus.QUEUED || item.status == DownloadStatus.PAUSED
    }
}
