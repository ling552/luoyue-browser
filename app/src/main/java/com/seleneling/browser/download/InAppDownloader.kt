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
    private val _events = MutableSharedFlow<DownloadEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<DownloadEvent> = _events.asSharedFlow()

    /** 正在跑的下载 id（通知 / 前台服务用）。 */
    fun runningIds(): Set<String> = cancelFlags.keys.toSet()

    fun enqueue(item: DownloadItem, startOver: Boolean = true) {
        val offset = if (startOver) 0L else DownloadResume.safeOffset(context, item)
        val queued = item.copy(status = DownloadStatus.QUEUED, downloadedBytes = offset, failureReason = null, httpStatus = null)
        store.upsert(queued)
        val flag = AtomicBoolean(false)
        cancelFlags[item.id] = flag
        _events.tryEmit(DownloadEvent.Started(queued))
        DownloadService.refresh(context)
        executor.execute { runJob(queued, flag) }
    }

    fun cancel(id: String) {
        cancelFlags[id]?.set(true)
    }

    /** 重试：沿用原来的网址、文件名、UA、Referer；Cookie 重新取。 */
    fun retry(id: String): DownloadItem? {
        val item = store.get(id) ?: return null
        if (item.status == DownloadStatus.RUNNING || item.status == DownloadStatus.QUEUED) return item
        enqueue(item, startOver = false)
        return item
    }

    private fun runJob(item: DownloadItem, flag: AtomicBoolean) {
        var current = item.copy(status = DownloadStatus.RUNNING)
        store.upsert(current)
        var lastSave = 0L
        val resumeFrom = item.downloadedBytes.coerceAtLeast(0L)
        val outcome = DownloadEngine.run(
            url = item.url,
            headers = DownloadHeaders(item.userAgent, cookieFor(item.url), item.referer),
            resumeFrom = resumeFrom,
            openTarget = { resp ->
                val total = resp.totalBytes.takeIf { it >= 0 }
                current = current.copy(totalBytes = total ?: current.totalBytes?.takeIf { it > 0 },
                    mimeType = current.mimeType ?: resp.contentType?.substringBefore(';')?.trim())
                store.upsert(current)
                // 只有 206 才按偏移打开；若服务器对 Range 返回 200，必须从 0 重写，不得追加。
                val off = if (resp.resumed) resp.startOffset else 0L
                val target = DownloadTargets.open(context, current.fileName, current.mimeType, current.folder, resumeFrom = off)
                if (target is FileDownloadTarget) {
                    current = current.copy(fileName = target.destName)
                    store.upsert(current)
                }
                target
            },
            onProgress = { read, total ->
                val now = SystemClock.uptimeMillis()
                if (now - lastSave >= PROGRESS_INTERVAL_MS) {
                    lastSave = now
                    current = current.copy(downloadedBytes = read, totalBytes = total.takeIf { it >= 0 } ?: current.totalBytes)
                    store.upsert(current)
                    DownloadService.refresh(context)
                }
            },
            cancelled = { flag.get() },
            cookieFor = ::cookieFor,
        )
        cancelFlags.remove(item.id)
        when (outcome) {
            is DownloadOutcome.Success -> {
                current = current.copy(status = DownloadStatus.COMPLETED, downloadedBytes = outcome.bytes,
                    totalBytes = outcome.bytes, localUri = outcome.uri, fileName = outcome.fileName, failureReason = null, httpStatus = null)
                store.upsert(current)
                _events.tryEmit(DownloadEvent.Completed(current))
                DownloadService.notifyFinished(context, current)
            }
            is DownloadOutcome.Failed -> {
                current = current.copy(status = DownloadStatus.FAILED, failureReason = outcome.reason, httpStatus = outcome.httpStatus)
                store.upsert(current)
                _events.tryEmit(DownloadEvent.Failed(current))
                DownloadService.notifyFinished(context, current)
            }
            DownloadOutcome.Cancelled -> {
                current = current.copy(status = DownloadStatus.CANCELED)
                store.upsert(current)
            }
        }
        DownloadService.refresh(context)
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

