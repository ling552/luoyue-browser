package com.seleneling.browser.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.WebView
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.seleneling.browser.MainActivity
import com.seleneling.browser.download.DownloadItem
import com.seleneling.browser.download.DownloadStatus
import com.seleneling.browser.download.PrefsDownloadStore
import com.seleneling.browser.navigation.AddressInput
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/** 0.3.0 菜单里「复制链接 / 保存网页 / 添加到主屏」的实现，以及其中可单测的纯函数。 */
object PageActions {
    /** 只接受 http(s)：主屏快捷方式和外部 VIEW intent 用。 */
    fun isOpenableUrl(url: String?): Boolean =
        url != null && (url.startsWith("https://", true) || url.startsWith("http://", true)) && url.length > 8

    /** 主屏图标上的字：标题首个字母/汉字，没有就用域名首字母（去掉 www.）。 */
    fun initialFor(title: String?, url: String): String {
        val t = title?.trim().orEmpty()
        val fromTitle = t.firstOrNull { it.isLetterOrDigit() }
        if (fromTitle != null) return fromTitle.uppercaseChar().toString()
        val host = AddressInput.hostOf(url)?.removePrefix("www.").orEmpty()
        return host.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "月"
    }

    /** 保存网页的文件名：标题（去掉非法字符，最长 40）+ 时间戳 + .mht。 */
    fun savedPageFileName(title: String?, url: String, now: Date = Date()): String {
        val base = title?.trim().orEmpty().ifEmpty { AddressInput.hostOf(url).orEmpty() }.ifEmpty { "网页" }
        val clean = base.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim('.', ' ').take(40).ifEmpty { "网页" }
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(now)
        return "$clean-$stamp.mht"
    }

    /** 快捷方式 id：同一网址只建一个。 */
    fun shortcutId(url: String): String = "page-" + Integer.toHexString(url.hashCode())

    fun copyLink(context: Context, url: String): Boolean = runCatching {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("链接", url))
    }.isSuccess

    /**
     * 保存网页（MHTML，WebView.saveWebArchive）：先写到应用专属目录 SavedPages/（不需要存储权限，可在「下载」里打开），
     * Android 10+ 再复制一份到公共「下载/落月」。完成后登记进下载列表。[onDone] 的参数是给用户的提示。
     */
    fun savePage(context: Context, view: WebView, title: String?, url: String, isIncognito: Boolean, onDone: (String) -> Unit) {
        val dir = context.getExternalFilesDir(SAVED_DIR) ?: File(context.filesDir, SAVED_DIR)
        if (!dir.exists() && !dir.mkdirs()) { onDone("无法创建保存目录"); return }
        val name = savedPageFileName(title, url)
        val file = File(dir, name)
        view.saveWebArchive(file.absolutePath, false) { path ->
            if (path == null || !File(path).exists() || File(path).length() == 0L) {
                onDone("保存失败：这个网页不支持离线保存")
                return@saveWebArchive
            }
            val saved = File(path)
            val publicCopy = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) copyToPublicDownloads(context, saved) else false
            PrefsDownloadStore.get(context).upsert(
                DownloadItem(
                    id = UUID.randomUUID().toString(),
                    url = url,
                    fileName = saved.name,
                    mimeType = "multipart/related",
                    totalBytes = saved.length(),
                    downloadedBytes = saved.length(),
                    status = DownloadStatus.COMPLETED,
                    localUri = saved.toURI().toString(),
                    isIncognito = isIncognito,
                    keepFromIncognito = isIncognito,
                    createdAtEpochMs = System.currentTimeMillis(),
                ),
            )
            onDone(if (publicCopy) "已保存到「下载/落月」，也可在下载列表打开" else "已保存，可在下载列表打开")
        }
    }

    private fun copyToPublicDownloads(context: Context, file: File): Boolean = runCatching {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, file.name)
            put(MediaStore.Downloads.MIME_TYPE, "multipart/related")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/落月")
        }
        val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return false
        context.contentResolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } } != null
    }.getOrDefault(false)

    /** 添加到主屏：系统「固定快捷方式」，图标用站点图标（有缓存时）或首字图块。返回 null = 已发起，否则错误提示。 */
    fun addToHome(context: Context, title: String?, url: String, favicon: ByteArray?): String? {
        if (!isOpenableUrl(url)) return "只能把网页添加到主屏"
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) return "当前桌面不支持添加快捷方式"
        val label = title?.trim().orEmpty().ifEmpty { AddressInput.hostOf(url).orEmpty() }.take(24).ifEmpty { "网页" }
        val icon = favicon?.let { bytes -> runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull() }
            ?.takeIf { it.width >= 32 && it.height >= 32 }
            ?.let { IconCompat.createWithBitmap(padIcon(it)) }
            ?: IconCompat.createWithBitmap(letterIcon(initialFor(title, url)))
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url), context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val info = ShortcutInfoCompat.Builder(context, shortcutId(url))
            .setShortLabel(label)
            .setLongLabel(label)
            .setIcon(icon)
            .setIntent(intent)
            .build()
        return if (runCatching { ShortcutManagerCompat.requestPinShortcut(context, info, null) }.getOrDefault(false)) null
        else "添加失败，请检查桌面是否允许添加快捷方式"
    }

    private fun letterIcon(letter: String): Bitmap {
        val size = 192
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0A84FF.toInt() }
        c.drawCircle(size / 2f, size / 2f, size / 2f, p)
        p.color = 0xFFFFFFFF.toInt()
        p.textSize = size * 0.48f
        p.typeface = Typeface.DEFAULT_BOLD
        p.textAlign = Paint.Align.CENTER
        val y = size / 2f - (p.descent() + p.ascent()) / 2f
        c.drawText(letter, size / 2f, y, p)
        return bmp
    }

    private fun padIcon(src: Bitmap): Bitmap {
        val size = 192
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
        c.drawCircle(size / 2f, size / 2f, size / 2f, p)
        val inner = (size * 0.6f).toInt()
        val scaled = Bitmap.createScaledBitmap(src, inner, inner, true)
        c.drawBitmap(scaled, (size - inner) / 2f, (size - inner) / 2f, Paint(Paint.FILTER_BITMAP_FLAG))
        return bmp
    }

    const val SAVED_DIR = "SavedPages"
}
