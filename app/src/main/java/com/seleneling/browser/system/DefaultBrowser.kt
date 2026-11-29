package com.seleneling.browser.system

import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings

/**
 * 0.3.3：「设为默认浏览器」。
 * - API 29+：RoleManager.ROLE_BROWSER —— 已持有显示「已是默认浏览器」，否则 createRequestRoleIntent 弹系统对话框；
 * - API 26–28：打开系统「默认应用」设置（ACTION_MANAGE_DEFAULT_APPS_SETTINGS），没有就退回系统设置首页。
 */
object DefaultBrowser {
    const val LABEL = "设为默认浏览器"
    const val HELD = "已是默认浏览器"
    const val NOT_HELD = "未设置"

    fun isDefault(context: Context): Boolean = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val rm = context.getSystemService(RoleManager::class.java)
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_BROWSER)) return@runCatching rm.isRoleHeld(RoleManager.ROLE_BROWSER)
        }
        val probe = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com/")).addCategory(Intent.CATEGORY_BROWSABLE)
        val info = context.packageManager.resolveActivity(probe, PackageManager.MATCH_DEFAULT_ONLY)
        info?.activityInfo?.packageName == context.packageName
    }.getOrDefault(false)

    fun statusLabel(isDefault: Boolean) = if (isDefault) HELD else NOT_HELD

    /** 要启动的 intent（按顺序尝试）。 */
    fun requestIntents(context: Context): List<Intent> = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val rm = context.getSystemService(RoleManager::class.java)
                if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_BROWSER) && !rm.isRoleHeld(RoleManager.ROLE_BROWSER)) {
                    add(rm.createRequestRoleIntent(RoleManager.ROLE_BROWSER))
                }
            }
        }
        // 0.3.4：先走系统默认应用设置，再试国产 ROM 的默认应用页，最后系统设置首页
        BrowserDiagnostics.vendorDefaultAppIntents().forEach { add(it) }
    }

    /** 不用 ActivityResult 时的直接启动（找不到界面就试下一个）。返回是否启动成功。 */
    fun launch(context: Context, start: (Intent) -> Unit): Boolean {
        for (i in requestIntents(context)) {
            try { start(i); return true } catch (_: ActivityNotFoundException) { } catch (_: SecurityException) { }
        }
        return false
    }
}
