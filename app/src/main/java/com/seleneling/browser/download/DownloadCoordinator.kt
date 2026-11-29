package com.seleneling.browser.download

/**
 * 下载分流：普通 http(s)/ftp 走系统 DownloadManager；
 * `blob:` / `data:` 必须应用内落盘（系统下载器拿不到正文）。
 *
 * UI 在入队前要处理：
 * 1. [DangerousDownloads] 只提示、不阻止；
 * 2. 隐身下载询问是否保留（公共目录无法假装没下过）；
 * 3. 移动网络大文件二次确认（由 [DownloadPolicy] 判断）。
 */
interface DownloadStore {
    fun existingFileNamesLowercase(): Set<String>
    fun upsert(item: DownloadItem)
    fun get(id: String): DownloadItem?
}

data class DownloadPolicy(
    val wifiOnly: Boolean = false,
    val largeFileBytes: Long = 50L * 1024L * 1024L,
    val onMobileNetwork: Boolean = false,
)

sealed class DownloadEnqueueDecision {
    data class Enqueue(val item: DownloadItem, val useSystemDownloader: Boolean) : DownloadEnqueueDecision()
    data class NeedsDangerPrompt(val item: DownloadItem, val useSystemDownloader: Boolean) : DownloadEnqueueDecision()
    data class NeedsIncognitoKeepPrompt(val item: DownloadItem, val useSystemDownloader: Boolean) : DownloadEnqueueDecision()
    data class NeedsMobileDataConfirm(val item: DownloadItem, val useSystemDownloader: Boolean) : DownloadEnqueueDecision()
    data class Rejected(val reason: String) : DownloadEnqueueDecision()
}

class DownloadCoordinator(
    private val store: DownloadStore,
    private val idFactory: () -> String,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    fun prepare(request: DownloadRequest, policy: DownloadPolicy): DownloadEnqueueDecision {
        if (request.url.isBlank()) {
            return DownloadEnqueueDecision.Rejected("empty url")
        }
        val fileName = DownloadNames.uniquify(
            DownloadNames.resolve(request),
            store.existingFileNamesLowercase(),
        )
        val useSystem = canUseSystemDownloader(request.url)
        val item = DownloadItem(
            id = idFactory(),
            url = request.url,
            fileName = fileName,
            mimeType = request.mimeType,
            totalBytes = request.contentLength,
            isIncognito = request.isIncognito,
            createdAtEpochMs = nowMs(),
            userAgent = request.userAgent,
            referer = request.referer,
            folder = request.folder,
        )
        if (DangerousDownloads.isDangerous(fileName, request.mimeType)) {
            return DownloadEnqueueDecision.NeedsDangerPrompt(item, useSystem)
        }
        if (request.isIncognito) {
            return DownloadEnqueueDecision.NeedsIncognitoKeepPrompt(item, useSystem)
        }
        if (policy.wifiOnly && policy.onMobileNetwork) {
            return DownloadEnqueueDecision.Rejected("wifi only")
        }
        if (policy.onMobileNetwork && (request.contentLength ?: 0L) >= policy.largeFileBytes) {
            return DownloadEnqueueDecision.NeedsMobileDataConfirm(item, useSystem)
        }
        return DownloadEnqueueDecision.Enqueue(item, useSystem)
    }

    fun accept(item: DownloadItem) {
        store.upsert(item.copy(status = DownloadStatus.QUEUED))
    }

    companion object {
        fun canUseSystemDownloader(url: String): Boolean {
            val scheme = url.substringBefore(':', missingDelimiterValue = "").lowercase()
            return scheme == "http" || scheme == "https" || scheme == "ftp"
        }
    }
}
