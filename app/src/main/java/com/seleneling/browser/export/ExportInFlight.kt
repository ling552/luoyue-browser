package com.seleneling.browser.export

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File

/**
 * 一次导出从点「导出」到 SAF 回调结束的进程内状态。
 * 系统「保存到」会把应用打到后台；不能靠界面上的密码字符串，必须在点击时拷进 [CharArray]，
 * 回调只用这份拷贝，用完清零。busy / 已持有密码时进后台不得丢掉这份拷贝，也不得把
 * [vaultVerified] 复位（验证必须撑过 SAF 往返，结束后再清）。
 */
class ExportInFlight {
    var vaultVerified: Boolean = false
    var busy: Boolean = false
        private set
    var selection: Set<ExportCategory> = emptySet()
        private set
    private var password: CharArray? = null

    /** 已为这次导出拷好密码，或 SAF 正在进行。 */
    val armed: Boolean get() = busy || password != null

    /** 进后台时：未进入一次导出则可以清掉界面密码和验证状态。 */
    fun shouldResetOnBackground(): Boolean = !armed

    /**
     * 用户点了导出：校验并拷贝密码。返回 false 表示保险箱密码不合格，不应拉起 SAF。
     */
    fun arm(selection: Set<ExportCategory>, password: String, confirm: String): Boolean {
        this.selection = selection
        this.password?.fill('\u0000')
        this.password = null
        if (ExportCategory.VAULT in selection) {
            if (!BackupFormat.passwordAcceptable(password, confirm)) return false
            this.password = password.toCharArray()
        }
        return true
    }

    fun markBusy() { busy = true }

    /** 回调里用的那份密码，仍由本对象持有，调用方用完后必须走 [finish]。 */
    fun passwordOrNull(): CharArray? = password

    /** 成功 / 失败 / 取消：清零密码，结束 busy，复位验证。 */
    fun finish() {
        password?.fill('\u0000')
        password = null
        busy = false
        vaultVerified = false
        selection = emptySet()
    }
}

/** 导出失败时删掉 SAF 已创建的空（或写坏的）文档，避免留下 0 字节文件。 */
object ExportCleanup {
    fun deleteFailedDocument(resolver: ContentResolver, uri: Uri): Boolean {
        val viaDoc = runCatching { DocumentsContract.deleteDocument(resolver, uri) }.getOrDefault(false)
        val viaResolver = runCatching { resolver.delete(uri, null, null) }.getOrDefault(0) > 0
        val viaFile = if (uri.scheme == "file") {
            val f = uri.path?.let(::File)
            if (f != null && f.exists()) f.delete()
            f != null && !f.exists()
        } else false
        return viaDoc || viaResolver || viaFile
    }
}
