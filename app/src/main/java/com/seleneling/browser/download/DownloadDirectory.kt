package com.seleneling.browser.download

/**
 * 0.3.9：下载目录。默认仍是系统/应用当前的下载位置（Download/落月）。
 * 用户可通过 SAF [OpenDocumentTree] 选目录，并 takePersistableUriPermission。
 * 目录失效时回退默认位置并只提示一次。
 *
 * 自定义目录时由应用自己写入（DocumentFile），需支持 Range 续传、后台（已有
 * [DownloadService] 前台服务）和通知；权限丢失则回退。
 * 未选自定义目录时保持现有路径：http(s) 仍走 [InAppDownloader]（0.3.2 起已如此，
 * 不是系统 DownloadManager——DownloadManager 只用于 ftp）。
 *
 * 权限：不新增。后台下载沿用已有 FOREGROUND_SERVICE、FOREGROUND_SERVICE_DATA_SYNC、
 * POST_NOTIFICATIONS（及 Android 8–9 的 WRITE_EXTERNAL_STORAGE）。
 */
object DownloadDirectory {
    const val SETTING_LABEL = "保存位置"
    const val DEFAULT_LABEL = "Download/落月"
    const val FALLBACK_TOAST = "所选下载目录已失效，已改回 Download/落月"
    const val DEFAULT_OPTION_TITLE = "Download/落月（默认）"
    const val DEFAULT_OPTION_CAPTION = "应用直接写入，无需授权"
    const val OTHER_OPTION_TITLE = "其他文件夹…"
    const val OTHER_OPTION_CAPTION = "用系统文件夹选择器选一个"
    const val NOTIFY_LABEL = "下载完成后提醒"
    const val PAGE_TITLE = "下载"
    const val TREE_PERM = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
        android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION

    fun displayLabel(treeUri: String?, invalid: Boolean = false): String =
        if (treeUri.isNullOrBlank() || invalid) DEFAULT_LABEL else prettyTree(treeUri)

    fun prettyTree(treeUri: String): String {
        val decoded = runCatching { java.net.URLDecoder.decode(treeUri, "UTF-8") }.getOrDefault(treeUri)
        val last = decoded.substringAfterLast('/').substringAfterLast(':').trim()
        return last.ifBlank { DEFAULT_LABEL }
    }

    fun isTreeUsable(treeUri: String?, persisted: Boolean, treeExists: Boolean): Boolean =
        !treeUri.isNullOrBlank() && persisted && treeExists

    fun shouldFallback(treeUri: String?, persisted: Boolean, treeExists: Boolean): Boolean =
        !treeUri.isNullOrBlank() && !isTreeUsable(treeUri, persisted, treeExists)

    /** 自定义目录有效时，http(s) 必须走应用内下载器（系统 DownloadManager 写不进 SAF 树）。 */
    fun mustUseInApp(customTreeUsable: Boolean, url: String): Boolean {
        if (!customTreeUsable) return false
        val scheme = url.substringBefore(':', missingDelimiterValue = "").lowercase()
        return scheme == "http" || scheme == "https"
    }
}

enum class DestKind { Default, Custom, Fallback }

/** 根据已保存的 SAF 树是否仍可写，决定落到默认目录还是自定义目录。 */
data class OpenPlan(val kind: DestKind, val showFallbackToast: Boolean = false) {
    companion object {
        fun of(
            treeUri: String?,
            persisted: Boolean,
            treeExists: Boolean,
            canWrite: Boolean,
            alreadyNotified: Boolean,
        ): OpenPlan {
            if (treeUri.isNullOrBlank()) return OpenPlan(DestKind.Default)
            val usable = DownloadDirectory.isTreeUsable(treeUri, persisted, treeExists) && canWrite
            if (usable) return OpenPlan(DestKind.Custom)
            return OpenPlan(DestKind.Fallback, showFallbackToast = !alreadyNotified)
        }
    }
}

