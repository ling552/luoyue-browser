package com.seleneling.browser.download

import android.content.Context
import java.io.File

/**
 * 0.3.10：只有在应用可写的文件目录里找到对应 .part（或未提交的目标文件）时才续传。
 * MediaStore / SAF 没有可定位的部分文件，安全偏移为 0，重试从头下载。
 * 若服务器对 Range 仍返回 200，必须从文件开头重写，不得追加。
 */
object DownloadResume {
    fun partFile(dir: File, fileName: String): File = File(dir, "$fileName.part")

    fun partLength(dir: File?, fileName: String): Long {
        if (dir == null) return 0L
        val part = partFile(dir, fileName)
        return if (part.isFile) part.length().coerceAtLeast(0L) else 0L
    }

    /**
     * @return 可传给 [DownloadEngine.run] 的 resumeFrom；没有部分文件则为 0。
     */
    fun safeOffset(item: DownloadItem, partLength: Long): Long {
        if (partLength <= 0L) return 0L
        return partLength
    }

    /** Weak ETags are not valid If-Range validators; Last-Modified is a safe fallback. */
    fun hasStableValidator(item: DownloadItem): Boolean =
        item.entityTag?.takeIf { it.isNotBlank() && !it.startsWith("W/", ignoreCase = true) } != null ||
            !item.lastModified.isNullOrBlank()

    /** Private staging files are stable across public, MediaStore, and SAF destinations. */
    fun stagedPart(context: Context, id: String): File = File(File(context.filesDir, "download-partials"), "$id.part")

    fun safeOffset(context: Context, item: DownloadItem): Long =
        safeOffset(item, stagedPart(context, item.id).takeIf { it.isFile }?.length() ?: 0L)

    /** 目标文件：已有同名 .part 时沿用该文件名，不再 uniquify。 */
    fun destFile(dir: File, fileName: String): File {
        val part = partFile(dir, fileName)
        if (part.exists()) return File(dir, fileName)
        return FileDownloadTarget.uniqueIn(dir, fileName)
    }
}
