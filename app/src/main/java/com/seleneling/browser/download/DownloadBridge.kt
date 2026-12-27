package com.seleneling.browser.download

import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Environment
import android.util.Base64
import android.webkit.CookieManager
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

class InMemoryDownloadStore : DownloadStore {
    private val items = linkedMapOf<String, DownloadItem>()

    @Synchronized
    override fun existingFileNamesLowercase(): Set<String> {
        return items.values.map { it.fileName.lowercase() }.toSet()
    }

    @Synchronized
    override fun upsert(item: DownloadItem) {
        items[item.id] = item
    }

    @Synchronized
    override fun get(id: String): DownloadItem? = items[id]

    @Synchronized
    fun all(): List<DownloadItem> = items.values.toList()
}

class DownloadBridge(private val context: Context) {
    val store = PrefsDownloadStore.get(context)
    private val coordinator = DownloadCoordinator(store, { UUID.randomUUID().toString() })

    fun policy(): DownloadPolicy {
        return DownloadPolicy(onMobileNetwork = isOnMobileNetwork(context))
    }

    fun prepare(request: DownloadRequest): DownloadEnqueueDecision {
        return coordinator.prepare(request, policy())
    }

    /** 打开已完成的下载：系统下载用 DownloadManager 的 content URI，应用内落盘用 FileProvider。 */
    fun open(item: DownloadItem): String? {
        if (item.status != DownloadStatus.COMPLETED) return "文件还没有下载完成"
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val pair = when {
            item.systemDownloadId != null -> {
                val uri = manager.getUriForDownloadedFile(item.systemDownloadId)
                if (uri == null) null else uri to DownloadTargets.resolveOpenMime(
                    item.mimeType ?: manager.getMimeTypeForDownloadedFile(item.systemDownloadId),
                    item.fileName,
                )
            }
            item.localUri != null && item.localUri.startsWith("content:") ->
                Uri.parse(item.localUri) to DownloadTargets.resolveOpenMime(item.mimeType, item.fileName)
            item.localUri != null -> {
                val file = localFile(item)
                if (file == null || !file.exists()) null else FileProvider.getUriForFile(
                    context, "${context.packageName}.fileprovider", file,
                ) to DownloadTargets.resolveOpenMime(item.mimeType, item.fileName)
            }
            else -> null
        } ?: return "找不到下载的文件"
        return openDownloadUri(pair.first, pair.second, context::startActivity)
    }

    /** 从系统下载器同步进度/完成状态；进入下载页时调用一次即可。 */
    fun refreshSystemDownloads() {
        val current = store.all()
        val ids = current.mapNotNull { it.systemDownloadId }.toLongArray()
        if (ids.isEmpty()) return
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val cursor = runCatching { manager.query(DownloadManager.Query().setFilterById(*ids)) }.getOrNull() ?: return
        cursor.use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_ID))
                val item = current.firstOrNull { it.systemDownloadId == id } ?: continue
                val status = when (c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))) {
                    DownloadManager.STATUS_SUCCESSFUL -> DownloadStatus.COMPLETED
                    DownloadManager.STATUS_FAILED -> DownloadStatus.FAILED
                    DownloadManager.STATUS_PAUSED -> DownloadStatus.PAUSED
                    DownloadManager.STATUS_PENDING, DownloadManager.STATUS_RUNNING -> DownloadStatus.RUNNING
                    else -> item.status
                }
                val downloaded = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                val total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                    .takeIf { it > 0 } ?: item.totalBytes
                val file = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "落月/${item.fileName}")
                store.upsert(
                    item.copy(
                        status = status,
                        downloadedBytes = downloaded.coerceAtLeast(0L),
                        totalBytes = total,
                        localUri = if (status == DownloadStatus.COMPLETED && file.exists()) file.toURI().toString() else item.localUri,
                        // 0.3.2：不再只写「系统下载器报告失败」，把 COLUMN_REASON（HTTP 状态码或 ERROR_* 代码）翻译出来
                        failureReason = if (status == DownloadStatus.FAILED) {
                            systemFailureReason(c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON)))
                        } else item.failureReason,
                        httpStatus = if (status == DownloadStatus.FAILED) {
                            c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON)).takeIf { it in 100..599 }
                        } else item.httpStatus,
                    ),
                )
            }
        }
    }

    fun start(item: DownloadItem, request: DownloadRequest, keepFromIncognito: Boolean = false): String? {
        val accepted = item.copy(
            keepFromIncognito = keepFromIncognito,
            status = DownloadStatus.QUEUED,
        )
        coordinator.accept(accepted)
        return runCatching {
            val scheme = accepted.url.substringBefore(':').lowercase()
            when {
                // 0.3.2：http/https 走应用内下载器（前台服务 + MediaStore），带 Cookie / UA / Referer
                scheme == "http" || scheme == "https" -> {
                    InAppDownloader.get(context).enqueue(
                        accepted.copy(userAgent = request.userAgent ?: accepted.userAgent, referer = request.referer ?: accepted.referer),
                    )
                    null
                }
                // ftp：HttpURLConnection 不支持，仍交给系统下载器
                DownloadCoordinator.canUseSystemDownloader(accepted.url) -> { enqueueSystem(accepted, request); null }
                else -> enqueueLocal(accepted)
            }
        }.getOrElse { it.message ?: "download failed" }
    }

    /** 下载页「重试」。 */
    fun retry(item: DownloadItem): String? {
        val scheme = item.url.substringBefore(':').lowercase()
        if (scheme != "http" && scheme != "https") return "这个下载不能重试，请回到网页重新下载"
        InAppDownloader.get(context).retry(item.id)
        return null
    }

    fun cancel(item: DownloadItem) {
        val systemId = item.systemDownloadId
        if (systemId != null) {
            runCatching { (context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).remove(systemId) }
            store.upsert(item.copy(status = DownloadStatus.CANCELED, systemDownloadId = null))
        } else {
            InAppDownloader.get(context).cancel(item.id)
        }
    }

    fun pause(item: DownloadItem) = InAppDownloader.get(context).pause(item.id)

    fun resume(item: DownloadItem) = InAppDownloader.get(context).resume(item.id)

    fun redownload(item: DownloadItem): String? {
        val scheme = item.url.substringBefore(':').lowercase()
        if (scheme != "http" && scheme != "https") return "该类型暂不支持从列表重新下载，请回到网页重新下载"
        if (item.status == DownloadStatus.RUNNING || item.status == DownloadStatus.QUEUED) return "下载还在进行中"
        DownloadThumbnails.evictId(item.id)
        val preserveOldCompletedFile = item.status == DownloadStatus.COMPLETED && !item.localUri.isNullOrBlank() &&
            ((item.localUri.startsWith("file:") && File(Uri.parse(item.localUri).path ?: "").exists()) ||
                item.localUri.startsWith("content:"))
        val nextName = if (preserveOldCompletedFile) {
            DownloadNames.uniquify(item.fileName, store.existingFileNamesLowercase())
        } else item.fileName
        InAppDownloader.get(context).enqueue(
            item.copy(
                fileName = nextName,
                status = DownloadStatus.QUEUED,
                downloadedBytes = 0L,
                totalBytes = null,
                localUri = null,
                systemDownloadId = null,
                entityTag = null,
                lastModified = null,
            ),
            startOver = true,
        )
        return null
    }

    fun rename(item: DownloadItem, requestedName: String): String? {
        if (requestedName.trim().isBlank()) return "文件名不能为空"
        val name = DownloadSheetInfo.finalName(requestedName, item.fileName)
        if (name.isBlank() || name == "." || name == "..") return "文件名无效"
        if (item.status != DownloadStatus.COMPLETED) return "只能重命名已完成的下载"
        if (name == item.fileName) return null
        if (store.all().any { it.id != item.id && it.folder == item.folder && it.fileName.equals(name, ignoreCase = true) }) {
            return "下载列表中已有同名文件"
        }
        val raw = item.localUri ?: return "找不到本地文件"
        return runCatching {
            val uri = Uri.parse(raw)
            val updatedUri: String
            var systemId: Long? = item.systemDownloadId
            if (raw.startsWith("file:")) {
                val old = File(uri.path ?: error("路径无效"))
                if (!old.exists()) return "找不到本地文件"
                val next = File(old.parentFile ?: error("路径无效"), name)
                if (next.exists() && next.canonicalPath != old.canonicalPath) return "目标文件已存在"
                if (next.canonicalPath != old.canonicalPath && !old.renameTo(next)) return "重命名失败，无法移动文件"
                updatedUri = next.toURI().toString()
                // DownloadManager keeps the old path for its own URI; use the renamed file directly.
                systemId = null
            } else if (raw.startsWith("content:")) {
                val document = runCatching { androidx.documentfile.provider.DocumentFile.fromSingleUri(context, uri) }.getOrNull()
                val renamedByProvider = document?.canWrite() == true && runCatching { document.renameTo(name) }.getOrDefault(false)
                if (renamedByProvider) {
                    updatedUri = document?.uri?.toString() ?: raw
                } else {
                    val changed = context.contentResolver.update(uri, ContentValues().apply {
                        put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name)
                    }, null, null)
                    if (changed <= 0) return "此存储位置不支持重命名，或文件已不存在"
                    updatedUri = raw
                }
                if (systemId != null) systemId = null
            } else return "不支持此文件位置的重命名"
            DownloadThumbnails.evictId(item.id)
            store.upsert(item.copy(fileName = name, localUri = updatedUri, systemDownloadId = systemId))
            null
        }.getOrElse { it.message ?: "重命名失败" }
    }

    fun delete(item: DownloadItem, deleteLocalFile: Boolean) {
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val fileRecord = if (item.systemDownloadId != null) {
            // Keep a system-managed in-progress task running when the user chooses to keep its file.
            if (deleteLocalFile) runCatching { manager.remove(item.systemDownloadId) }
            store.remove(item.id)
            item
        } else {
            InAppDownloader.get(context).deleteForRecordRemoval(item.id, deleteLocalFile) ?: item
        }
        if (deleteLocalFile) {
            runCatching { DownloadResume.stagedPart(context, item.id).delete() }
            val raw = fileRecord.localUri
            if (!raw.isNullOrBlank()) runCatching {
                when {
                    raw.startsWith("file:") -> File(Uri.parse(raw).path ?: "").delete()
                    raw.startsWith("content:") -> context.contentResolver.delete(Uri.parse(raw), null, null)
                }
            }
        }
        DownloadThumbnails.evictId(item.id)
    }

    fun share(item: DownloadItem): String? {
        if (item.status != DownloadStatus.COMPLETED) return "文件还没有下载完成"
        val uri = runCatching {
            when {
                item.systemDownloadId != null -> (context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).getUriForDownloadedFile(item.systemDownloadId)
                item.localUri?.startsWith("content:") == true -> Uri.parse(item.localUri)
                item.localUri?.startsWith("file:") == true -> localFile(item)?.takeIf { it.exists() }?.let {
                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", it)
                }
                else -> null
            }
        }.getOrNull() ?: return "找不到下载的文件"
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = DownloadTargets.resolveOpenMime(item.mimeType, item.fileName)
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = android.content.ClipData.newUri(context.contentResolver, item.fileName, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching { context.startActivity(Intent.createChooser(intent, "分享文件")); null }
            .getOrElse { "无法分享文件" }
    }

    private fun enqueueSystem(item: DownloadItem, request: DownloadRequest) {
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val req = DownloadManager.Request(Uri.parse(item.url))
        req.setMimeType(item.mimeType)
        req.setTitle(item.fileName)
        req.setDescription(context.getString(android.R.string.untitled).let { "落月" })
        req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
        req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "落月/${item.fileName}")
        request.userAgent?.let { req.addRequestHeader("User-Agent", it) }
        request.referer?.let { req.addRequestHeader("Referer", it) }
        val cookies = request.cookies ?: CookieManager.getInstance().getCookie(item.url)
        if (!cookies.isNullOrBlank()) {
            req.addRequestHeader("Cookie", cookies)
        }
        val id = manager.enqueue(req)
        store.upsert(item.copy(systemDownloadId = id, status = DownloadStatus.RUNNING))
    }

    private fun enqueueLocal(item: DownloadItem): String? {
        val url = item.url
        if (!url.startsWith("data:", ignoreCase = true)) {
            store.upsert(item.copy(status = DownloadStatus.FAILED, failureReason = "unsupported scheme"))
            return "暂不支持这种下载地址，请使用网页自己提供的普通下载链接"
        }
        val comma = url.indexOf(',')
        if (comma <= 5) {
            store.upsert(item.copy(status = DownloadStatus.FAILED, failureReason = "bad data uri"))
            return "无法解析该文件"
        }
        val meta = url.substring(5, comma)
        val payload = url.substring(comma + 1)
        val bytes = if (meta.contains("base64", ignoreCase = true)) {
            Base64.decode(payload, Base64.DEFAULT)
        } else {
            Uri.decode(payload).toByteArray()
        }
        // 0.3.2：data: 也写到 MediaStore（Android 10+）/ Download/落月，不再在分区存储下直接写公共目录
        val target = DownloadTargets.open(context, item.fileName, item.mimeType ?: meta.substringBefore(';').ifBlank { null }, item.folder)
        val name = try {
            target.output.use { it.write(bytes) }
            target.commit()
        } catch (e: Exception) {
            target.abort()
            store.upsert(item.copy(status = DownloadStatus.FAILED, failureReason = DownloadEngine.describe(e)))
            return "无法保存文件：${DownloadEngine.describe(e)}"
        }
        val done = item.copy(
            fileName = name,
            status = DownloadStatus.COMPLETED,
            downloadedBytes = bytes.size.toLong(),
            totalBytes = bytes.size.toLong(),
            localUri = target.uri,
        )
        store.upsert(done)
        return null
    }

    private fun localFile(item: DownloadItem): File? {
        val raw = item.localUri ?: return null
        return if (raw.startsWith("file:")) Uri.parse(raw).path?.let(::File) else File(raw)
    }

    companion object {
        /** DownloadManager.COLUMN_REASON → 中文原因（HTTP 状态码直接写出来）。 */
        fun systemFailureReason(reason: Int): String = when (reason) {
            in 100..599 -> "系统下载器：" + DownloadEngine.httpReason(reason, null)
            DownloadManager.ERROR_CANNOT_RESUME -> "系统下载器：无法续传（ERROR_CANNOT_RESUME）"
            DownloadManager.ERROR_DEVICE_NOT_FOUND -> "系统下载器：找不到存储设备"
            DownloadManager.ERROR_FILE_ALREADY_EXISTS -> "系统下载器：文件已存在"
            DownloadManager.ERROR_FILE_ERROR -> "系统下载器：文件写入失败（ERROR_FILE_ERROR）"
            DownloadManager.ERROR_HTTP_DATA_ERROR -> "系统下载器：网络数据错误（ERROR_HTTP_DATA_ERROR）"
            DownloadManager.ERROR_INSUFFICIENT_SPACE -> "系统下载器：存储空间不足"
            DownloadManager.ERROR_TOO_MANY_REDIRECTS -> "系统下载器：跳转次数过多"
            DownloadManager.ERROR_UNHANDLED_HTTP_CODE -> "系统下载器：无法处理的 HTTP 状态"
            else -> "系统下载器报告失败（代码 $reason）"
        }

        fun isOnMobileNetwork(context: Context): Boolean {
            val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = manager.activeNetwork ?: return false
            val capabilities = manager.getNetworkCapabilities(network) ?: return false
            return capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
                !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        }
    }
}

/**
 * 0.3.17：用 ACTION_VIEW 打开一个已下载文件。先用具体 MIME 类型调起（只有具体类型才能匹配到
 * 阅读器 / 播放器 / 办公应用）；没有应用能处理时再退到通配类型试一次（文件管理器可接），仍打不开
 * 才返回「没有可以打开这个文件的应用」。[launcher] 可注入，便于单测。
 */
internal fun openDownloadUri(uri: Uri, mime: String, launcher: (Intent) -> Unit): String? {
    val intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(uri, mime)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    if (runCatching { launcher(intent) }.isSuccess) return null
    if (mime == "*/*") return "没有可以打开这个文件的应用"
    val fallback = Intent(Intent.ACTION_VIEW)
        .setDataAndType(uri, "*/*")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    return runCatching { launcher(fallback) }
        .exceptionOrNull()?.let { "没有可以打开这个文件的应用" }
}
