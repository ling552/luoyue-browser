package com.seleneling.browser.download

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.webkit.CookieManager
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import com.seleneling.browser.settings.SettingsStore
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** 下载提示用的事件（开始 / 完成 / 失败，三态共用底部同一个位置，新的替换旧的）。 */
sealed class DownloadEvent {
    abstract val item: DownloadItem
    data class Started(override val item: DownloadItem) : DownloadEvent()
    data class Completed(override val item: DownloadItem) : DownloadEvent()
    data class Failed(override val item: DownloadItem) : DownloadEvent()
}

/**
 * 0.3.2 应用内下载器：替代系统 DownloadManager。
 * 每个下载在后台线程里由 [DownloadEngine] 跑，前台服务 [DownloadService] 保活并显示通知；
 * 进度节流后写进 [PrefsDownloadStore]（下载页实时显示），开始 / 完成 / 失败发 [events]。
 */
class InAppDownloader private constructor(private val context: Context) {
    val store = PrefsDownloadStore.get(context)
    private val executor = Executors.newFixedThreadPool(3)
    private val cancelFlags = ConcurrentHashMap<String, AtomicBoolean>()
    private val activeConnections = ConcurrentHashMap<String, java.net.HttpURLConnection>()
    private val pauseIds = ConcurrentHashMap.newKeySet<String>()
    private val deletePartialOnFinish = ConcurrentHashMap.newKeySet<String>()
    private val recordLocks = ConcurrentHashMap<String, Any>()

    private fun recordLock(id: String): Any = recordLocks.computeIfAbsent(id) { Any() }

    init {
        // A process death leaves the private .part file intact. Restore active rows as paused.
        store.all().filter {
            it.systemDownloadId == null && (it.status == DownloadStatus.RUNNING || it.status == DownloadStatus.QUEUED)
        }.forEach { item ->
            store.upsert(item.copy(status = DownloadStatus.PAUSED, downloadedBytes = DownloadResume.safeOffset(context, item)))
        }
    }
    private val _events = MutableSharedFlow<DownloadEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<DownloadEvent> = _events.asSharedFlow()

    /** 正在跑的下载 id（通知 / 前台服务用）。 */
    fun runningIds(): Set<String> = cancelFlags.keys.toSet()

    @Synchronized
    fun enqueue(item: DownloadItem, startOver: Boolean = true) {
        // Prevent duplicate workers from writing the same staged file.
        if (cancelFlags.containsKey(item.id)) return
        // startOver（新下载 / 重新下载）丢弃旧的 .part 与验证器；续传（继续 / 重试）沿用它们。
        val base = if (startOver) {
            DownloadResume.stagedPart(context, item.id).delete()
            item.copy(entityTag = null, lastModified = null)
        } else item
        val offset = if (startOver) 0L else DownloadResume.safeOffset(context, base)
        val queued = base.copy(status = DownloadStatus.QUEUED, downloadedBytes = offset, failureReason = null, httpStatus = null)
        store.upsert(queued)
        pauseIds.remove(item.id)
        val flag = AtomicBoolean(false)
        cancelFlags[item.id] = flag
        _events.tryEmit(DownloadEvent.Started(queued))
        DownloadService.refresh(context)
        executor.execute { runJob(queued, flag) }
    }

    fun pause(id: String) {
        if (cancelFlags.containsKey(id)) {
            pauseIds += id
            cancelFlags[id]?.set(true)
            activeConnections[id]?.disconnect()
        }
    }

    fun resume(id: String): DownloadItem? {
        val item = store.get(id) ?: return null
        if (item.status == DownloadStatus.PAUSED) enqueue(item, startOver = false)
        return item
    }

    /** Remove a row under the same lock as job completion, returning the latest record for file cleanup. */
    fun deleteForRecordRemoval(id: String, deleteLocalFile: Boolean): DownloadItem? = synchronized(recordLock(id)) {
        val current = store.get(id) ?: return@synchronized null
        val flag = cancelFlags[id]
        if (flag != null) {
            if (deleteLocalFile) deletePartialOnFinish += id
            pauseIds.remove(id)
            flag.set(true)
            activeConnections[id]?.disconnect()
        } else if (deleteLocalFile) {
            DownloadResume.stagedPart(context, id).delete()
        }
        store.remove(id)
        current
    }

    fun cancel(id: String) {
        pauseIds.remove(id)
        val flag = cancelFlags[id]
        if (flag != null) {
            flag.set(true)
            activeConnections[id]?.disconnect()
            return
        }
        val item = store.get(id) ?: return
        if (item.status == DownloadStatus.PAUSED || item.status == DownloadStatus.FAILED) {
            DownloadResume.stagedPart(context, id).delete()
            store.upsert(item.copy(status = DownloadStatus.CANCELED, downloadedBytes = 0L, failureReason = null, httpStatus = null))
            DownloadService.refresh(context)
        }
    }

    /** 重试：沿用原来的网址、文件名、UA、Referer；Cookie 重新取。 */
    fun retry(id: String): DownloadItem? {
        val item = store.get(id) ?: return null
        if (item.status == DownloadStatus.RUNNING || item.status == DownloadStatus.QUEUED) return item
        enqueue(item, startOver = false)
        return item
    }

    private fun runJob(item: DownloadItem, flag: AtomicBoolean) {
        val partial = DownloadResume.stagedPart(context, item.id)
        // Only resume against a stable remote validator. Without ETag / Last-Modified start over safely.
        val stored = synchronized(recordLock(item.id)) { store.get(item.id) }
        if (stored == null) {
            cancelFlags.remove(item.id, flag)
            DownloadService.refresh(context)
            return
        }
        val hasPartial = DownloadResume.safeOffset(context, stored) > 0L
        val hasValidator = DownloadResume.hasStableValidator(stored)
        val resumeFrom = if (hasPartial && hasValidator) DownloadResume.safeOffset(context, stored) else 0L
        if (hasPartial && !hasValidator) partial.delete()
        // Keep the reported progress aligned with what will really be resumed.
        var current = stored.copy(status = DownloadStatus.RUNNING, downloadedBytes = resumeFrom)
        val canStart = synchronized(recordLock(item.id)) {
            if (store.get(item.id) == null) false else { store.upsert(current); true }
        }
        if (!canStart) {
            cancelFlags.remove(item.id, flag)
            DownloadService.refresh(context)
            return
        }
        var lastSave = 0L
        val outcome = DownloadEngine.run(
            url = item.url,
            headers = DownloadHeaders(item.userAgent, cookieFor(item.url), item.referer),
            resumeFrom = resumeFrom,
            entityTag = stored.entityTag,
            lastModified = stored.lastModified,
            openTarget = { resp ->
                val total = resp.totalBytes.takeIf { it >= 0 }
                current = current.copy(
                    totalBytes = total ?: current.totalBytes?.takeIf { it > 0 },
                    mimeType = current.mimeType ?: resp.contentType?.substringBefore(';')?.trim(),
                    // A resumed 206 belongs to the validated resource; a fresh 200 starts a new
                    // version, so stale validators must not leak into a later resume.
                    entityTag = if (resp.resumed) resp.entityTag ?: current.entityTag else resp.entityTag,
                    lastModified = if (resp.resumed) resp.lastModified ?: current.lastModified else resp.lastModified,
                )
                synchronized(recordLock(item.id)) {
                    if (store.get(item.id) != null) store.upsert(current)
                }
                // 200 after Range is a safe restart: truncate the partial before writing.
                val offset = if (resp.resumed) resp.startOffset else 0L
                StagedFileDownloadTarget(partial, {
                    DownloadTargets.open(context, current.fileName, current.mimeType, current.folder)
                }, offset)
            },
            onProgress = { read, total ->
                val now = SystemClock.uptimeMillis()
                if (now - lastSave >= PROGRESS_INTERVAL_MS) {
                    synchronized(recordLock(item.id)) {
                        if (store.get(item.id) != null && !flag.get()) {
                            lastSave = now
                            current = current.copy(downloadedBytes = read, totalBytes = total.takeIf { it >= 0 } ?: current.totalBytes)
                            store.upsert(current)
                            DownloadService.refresh(context)
                        }
                    }
                }
            },
            cancelled = { flag.get() },
            cookieFor = ::cookieFor,
            onConnection = { connection ->
                if (connection == null) activeConnections.remove(item.id)
                else activeConnections[item.id] = connection
            },
        )
        synchronized(recordLock(item.id)) {
            val paused = pauseIds.remove(item.id)
            try {
            if (store.get(item.id) == null) {
                if (deletePartialOnFinish.remove(item.id)) {
                    partial.delete()
                    if (outcome is DownloadOutcome.Success) deletePublishedFile(outcome.uri)
                } else if (outcome is DownloadOutcome.Success) {
                    // The row was removed with "keep local file" while the worker was completing.
                    val completed = current.copy(status = DownloadStatus.COMPLETED, downloadedBytes = outcome.bytes,
                        totalBytes = outcome.bytes, localUri = outcome.uri, fileName = outcome.fileName)
                    _events.tryEmit(DownloadEvent.Completed(completed))
                    DownloadService.notifyFinished(context, completed)
                }
                return
            }
            when (outcome) {
            is DownloadOutcome.Success -> {
                current = current.copy(status = DownloadStatus.COMPLETED, downloadedBytes = outcome.bytes,
                    totalBytes = outcome.bytes, localUri = outcome.uri, fileName = outcome.fileName, failureReason = null, httpStatus = null)
                store.upsert(current)
                _events.tryEmit(DownloadEvent.Completed(current))
                DownloadService.notifyFinished(context, current)
            }
            is DownloadOutcome.Failed -> {
                current = current.copy(
                    status = DownloadStatus.FAILED,
                    downloadedBytes = DownloadResume.safeOffset(context, current),
                    failureReason = outcome.reason,
                    httpStatus = outcome.httpStatus,
                )
                store.upsert(current)
                _events.tryEmit(DownloadEvent.Failed(current))
                DownloadService.notifyFinished(context, current)
            }
            DownloadOutcome.Cancelled -> {
                val bytes = DownloadResume.safeOffset(context, current)
                current = current.copy(status = if (paused) DownloadStatus.PAUSED else DownloadStatus.CANCELED, downloadedBytes = bytes)
                if (!paused) partial.delete()
                store.upsert(current)
            }
            }
            } finally {
                deletePartialOnFinish.remove(item.id)
                activeConnections.remove(item.id)
                cancelFlags.remove(item.id, flag)
                DownloadService.refresh(context)
            }
        }
    }

    private fun deletePublishedFile(raw: String) {
        runCatching {
            when {
                raw.startsWith("file:") -> File(Uri.parse(raw).path ?: "").delete()
                raw.startsWith("content:") -> context.contentResolver.delete(Uri.parse(raw), null, null)
            }
        }
    }

    private fun cookieFor(url: String): String? = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()

    companion object {
        const val PROGRESS_INTERVAL_MS = 400L

        @Volatile private var instance: InAppDownloader? = null
        fun get(context: Context): InAppDownloader = instance ?: synchronized(this) {
            instance ?: InAppDownloader(context.applicationContext).also { instance = it }
        }
    }
}

/**
 * 落盘位置：Android 10+ 用 MediaStore.Downloads（RELATIVE_PATH = Download/落月/，写入时 IS_PENDING）；
 * Android 8–9 写公共 Download/落月/（需要存储权限，没给就写应用专属的 Download/落月/）。
 */
object DownloadTargets {
    const val RELATIVE_DIR = "Download/落月/"
    const val PICTURES_DIR = "Pictures/落月/"

    fun open(context: Context, fileName: String, mimeType: String?, folder: DownloadFolder = DownloadFolder.DOWNLOADS, resumeFrom: Long = 0L): DownloadTarget {
        val mime = mimeType?.takeIf { it.isNotBlank() && it != "application/octet-stream" } ?: guessMime(fileName)
        if (resumeFrom > 0L) return openResumableFile(context, fileName, folder, resumeFrom)
        val settings = SettingsStore.get(context).current
        val tree = settings.downloadTreeUri
        if (tree.isNotBlank()) {
            val uri = Uri.parse(tree)
            val persisted = context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isWritePermission }
            val doc = runCatching { DocumentFile.fromTreeUri(context, uri) }.getOrNull()
            val exists = doc != null && doc.exists() && doc.isDirectory
            val canWrite = doc?.canWrite() == true
            val plan = OpenPlan.of(tree, persisted, exists, canWrite, settings.downloadTreeInvalidNotified)
            when (plan.kind) {
                DestKind.Custom -> return openSaf(context, doc!!, fileName, mime)
                DestKind.Fallback -> {
                    if (plan.showFallbackToast) notifyInvalidTree(context)
                    // 仍写入默认 Download/落月
                }
                DestKind.Default -> Unit
            }
        }
        return openDefault(context, fileName, mime, folder)
    }

    fun openDefault(context: Context, fileName: String, mime: String, folder: DownloadFolder = DownloadFolder.DOWNLOADS): DownloadTarget {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) MediaStoreTarget(context, fileName, mime, folder)
        else FileDownloadTarget(FileDownloadTarget.uniqueIn(legacyDir(context, folder), fileName))
    }

    fun openResumableFile(context: Context, fileName: String, folder: DownloadFolder, resumeFrom: Long): FileDownloadTarget {
        val dir = legacyDir(context, folder)
        dir.mkdirs()
        return FileDownloadTarget(DownloadResume.destFile(dir, fileName), resumeFrom)
    }

    fun openSaf(context: Context, tree: DocumentFile, fileName: String, mime: String): DownloadTarget {
        val existing = tree.listFiles().mapNotNull { it.name?.lowercase() }.toSet()
        val unique = DownloadNames.uniquify(fileName, existing)
        val created = tree.createFile(mime, unique) ?: throw IOException("无法在所选目录创建文件")
        return SafTreeTarget(
            outputFactory = {
                context.contentResolver.openOutputStream(created.uri)
                    ?: throw IOException("无法写入所选目录")
            },
            uriString = created.uri.toString(),
            committedName = created.name ?: unique,
            onAbort = { created.delete() },
        )
    }

    private fun notifyInvalidTree(context: Context) {
        SettingsStore.get(context).update { it.copy(downloadTreeUri = "", downloadTreeInvalidNotified = true) }
        runCatching {
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                Toast.makeText(context, DownloadDirectory.FALLBACK_TOAST, Toast.LENGTH_LONG).show()
            }
        }
    }

    fun legacyDir(context: Context, folder: DownloadFolder = DownloadFolder.DOWNLOADS): File {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        val type = if (folder == DownloadFolder.PICTURES) Environment.DIRECTORY_PICTURES else Environment.DIRECTORY_DOWNLOADS
        val public = File(Environment.getExternalStoragePublicDirectory(type), "落月")
        if (granted && (public.isDirectory || public.mkdirs())) return public
        return File(context.getExternalFilesDir(type) ?: context.filesDir, "落月").apply { mkdirs() }
    }

    fun guessMime(fileName: String): String = guessMimeOrNull(fileName) ?: "application/octet-stream"

    /**
     * 0.3.17：按扩展名猜 MIME。MimeTypeMap 在不同系统版本上缺不少常见类型（如 epub / 7z / mkv），
     * 先补一张常用表再查系统表；都查不到返回 null（调用方决定兜底，不直接给 application/octet-stream，
     * 那种类型几乎没有应用声明，ACTION_VIEW 会报“没有可以打开这个文件的应用”）。
     */
    fun guessMimeOrNull(fileName: String): String? {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        if (ext.isEmpty()) return null
        return EXTRA_MIME_BY_EXTENSION[ext]
            ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
    }

    /**
     * 0.3.17：打开已下载文件用的 MIME。记录的类型只有具体时才用（服务器常回 application/octet-stream，
     * 直接拿去 ACTION_VIEW 几乎没有应用能接）；否则按扩展名猜；都猜不到才用通配类型。
     */
    fun resolveOpenMime(recordedMime: String?, fileName: String): String {
        val specific = recordedMime?.takeIf { it.isNotBlank() && it != "application/octet-stream" }
        if (specific != null) return specific
        return guessMimeOrNull(fileName) ?: "*/*"
    }

    /** MimeTypeMap 常缺的常见下载类型（标准 MIME，系统表查不到时补上）。 */
    private val EXTRA_MIME_BY_EXTENSION = mapOf(
        "apk" to "application/vnd.android.package-archive",
        "apks" to "application/vnd.android.package-archive",
        "xapk" to "application/vnd.android.package-archive",
        "epub" to "application/epub+zip",
        "mobi" to "application/x-mobipocket-ebook",
        "azw3" to "application/vnd.amazon.ebook",
        "7z" to "application/x-7z-compressed",
        "rar" to "application/vnd.rar",
        "mkv" to "video/x-matroska",
        "mka" to "audio/x-matroska",
        "opus" to "audio/opus",
        "cbz" to "application/vnd.comicbook+zip",
        "cbr" to "application/vnd.comicbook-rar",
        "torrent" to "application/x-bittorrent",
        "dmg" to "application/x-apple-diskimage",
        "iso" to "application/x-iso9660-image",
        "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        "md" to "text/markdown",
        "wasm" to "application/wasm",
        "heic" to "image/heic",
        "heif" to "image/heif",
        "avif" to "image/avif",
        "ttf" to "font/ttf",
        "otf" to "font/otf",
        "woff" to "font/woff",
        "woff2" to "font/woff2",
    )
}

@RequiresApi(Build.VERSION_CODES.Q)
class MediaStoreTarget(context: Context, private val fileName: String, mime: String, folder: DownloadFolder = DownloadFolder.DOWNLOADS) : DownloadTarget {
    private val resolver = context.contentResolver
    private val collection = if (folder == DownloadFolder.PICTURES) MediaStore.Images.Media.EXTERNAL_CONTENT_URI else MediaStore.Downloads.EXTERNAL_CONTENT_URI
    private val relative = if (folder == DownloadFolder.PICTURES) DownloadTargets.PICTURES_DIR else DownloadTargets.RELATIVE_DIR
    private val itemUri: Uri = resolver.insert(
        collection,
        ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relative)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        },
    ) ?: throw IOException("MediaStore 无法创建文件（${relative}$fileName）")
    override val output: OutputStream by lazy {
        resolver.openOutputStream(itemUri)?.buffered(256 * 1024) ?: throw IOException("MediaStore 无法写入 $fileName")
    }
    override val uri: String get() = itemUri.toString()

    override fun commit(): String {
        resolver.update(itemUri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        return runCatching {
            resolver.query(itemUri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: fileName
    }

    override fun abort() {
        runCatching { output.close() }
        runCatching { resolver.delete(itemUri, null, null) }
    }
}

/** 自定义 SAF 目录的写入目标；单测可用文件或 ByteArray 输出流构造。 */
class SafTreeTarget(
    private val outputFactory: () -> OutputStream,
    private val uriString: String,
    private val committedName: String,
    private val onAbort: () -> Unit,
) : DownloadTarget {
    override val output: OutputStream by lazy { outputFactory().buffered(256 * 1024) }
    override val uri: String get() = uriString
    override fun commit(): String {
        runCatching { output.close() }
        return committedName
    }
    override fun abort() {
        runCatching { output.close() }
        onAbort()
    }

    companion object {
        fun toFile(file: java.io.File): SafTreeTarget = SafTreeTarget(
            outputFactory = {
                file.parentFile?.mkdirs()
                java.io.FileOutputStream(file)
            },
            uriString = file.toURI().toString(),
            committedName = file.name,
            onAbort = { file.delete() },
        )
    }
}

