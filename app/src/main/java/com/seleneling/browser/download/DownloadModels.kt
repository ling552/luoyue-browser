package com.seleneling.browser.download

data class DownloadRequest(
    val url: String,
    val userAgent: String? = null,
    val contentDisposition: String? = null,
    val mimeType: String? = null,
    val contentLength: Long? = null,
    val referer: String? = null,
    val cookies: String? = null,
    val isIncognito: Boolean = false,
    /** 0.3.4：保存图片到 Pictures/落月，其它仍在 Download/落月。 */
    val folder: DownloadFolder = DownloadFolder.DOWNLOADS,
)

enum class DownloadFolder { DOWNLOADS, PICTURES }

enum class DownloadStatus {
    QUEUED,
    RUNNING,
    PAUSED,
    COMPLETED,
    FAILED,
    CANCELED,
}

data class DownloadItem(
    val id: String,
    val url: String,
    val fileName: String,
    val mimeType: String?,
    val totalBytes: Long?,
    val downloadedBytes: Long = 0L,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val systemDownloadId: Long? = null,
    val localUri: String? = null,
    val isIncognito: Boolean = false,
    val keepFromIncognito: Boolean = false,
    val failureReason: String? = null,
    val createdAtEpochMs: Long,
    /** 0.3.2：重试时沿用的请求头（Cookie 不落盘，重试时按网址从 CookieManager 重新取）。 */
    val userAgent: String? = null,
    val referer: String? = null,
    /** 0.3.2：失败时服务器返回的 HTTP 状态码（不是 HTTP 错误则为 null，原因见 [failureReason]）。 */
    val httpStatus: Int? = null,
    /** Validators used with If-Range so a resumed partial file cannot silently mix resource versions. */
    val entityTag: String? = null,
    val lastModified: String? = null,
    val folder: DownloadFolder = DownloadFolder.DOWNLOADS,
)

object DangerousDownloads {
    val extensions: Set<String> = setOf(
        "apk", "apks", "xapk", "exe", "msi", "bat", "cmd", "com",
        "scr", "pif", "js", "mjs", "html", "htm", "shtml", "dex", "jar",
    )

    fun isDangerous(fileName: String, mimeType: String?): Boolean {
        val ext = fileName.substringAfterLast('.', missingDelimiterValue = "")
            .lowercase()
        if (ext in extensions) return true
        val mime = mimeType?.lowercase().orEmpty()
        return mime == "application/vnd.android.package-archive" ||
            mime == "application/x-msdownload" ||
            mime == "text/html" ||
            mime == "application/javascript" ||
            mime == "text/javascript"
    }
}
