package com.seleneling.browser.system

import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.net.Uri
import android.os.Build
import android.provider.Settings

/**
 * 0.3.4：浏览器识别自检。把系统眼里「谁能打开 https://example.com」和 ROLE_BROWSER 状态列出来，
 * 方便对照国产 ROM（MIUI/HyperOS、ColorOS、OriginOS、HarmonyOS/EMUI）上的表现。
 */
data class BrowserDiagnostic(
    val androidRelease: String,
    val sdk: Int,
    val manufacturer: String,
    val model: String,
    val display: String,
    val rom: String,
    val roleAvailable: Boolean?,
    val roleHeld: Boolean?,
    val defaultPackage: String?,
    val defaultActivity: String?,
    val candidates: List<String>,
    val weAreCandidate: Boolean,
    val ourPackage: String,
    val handleAllWeb: Boolean?,
)

object BrowserDiagnostics {
    const val LABEL = "浏览器识别自检"
    const val COPY = "复制诊断信息"
    const val OPEN_TEST = "从外部打开测试链接"
    const val TEST_URL = "https://example.com/"

    fun collect(context: Context): BrowserDiagnostic {
        val pm = context.packageManager
        val probe = testIntent()
        val httpProbe = Intent(Intent.ACTION_VIEW, Uri.parse("http://example.com/")).addCategory(Intent.CATEGORY_BROWSABLE)
        val flags = PackageManager.MATCH_DEFAULT_ONLY
        val resolved = runCatching { pm.resolveActivity(probe, flags) }.getOrNull()
        val listFlags = PackageManager.MATCH_ALL or PackageManager.MATCH_DEFAULT_ONLY
        fun query(i: Intent): List<ResolveInfo> = runCatching {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(i, listFlags)
        }.getOrElse {
            runCatching { pm.queryIntentActivities(i, flags) }.getOrDefault(emptyList())
        }
        val all = (query(httpProbe) + query(probe))
        val names = all.map { it.activityInfo.packageName + "/" + it.activityInfo.name }.distinct()
        val ours = all.filter { it.activityInfo.packageName == context.packageName }
        val handleAll = ours.firstOrNull()?.let { readHandleAllWeb(it) }
        var roleAvailable: Boolean? = null
        var roleHeld: Boolean? = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val rm = context.getSystemService(RoleManager::class.java)
                if (rm != null) {
                    roleAvailable = rm.isRoleAvailable(RoleManager.ROLE_BROWSER)
                    roleHeld = if (roleAvailable == true) rm.isRoleHeld(RoleManager.ROLE_BROWSER) else false
                }
            }
        }
        return BrowserDiagnostic(
            androidRelease = Build.VERSION.RELEASE ?: "?",
            sdk = Build.VERSION.SDK_INT,
            manufacturer = Build.MANUFACTURER.orEmpty(),
            model = Build.MODEL.orEmpty(),
            display = Build.DISPLAY.orEmpty(),
            rom = detectRom(),
            roleAvailable = roleAvailable,
            roleHeld = roleHeld,
            defaultPackage = resolved?.activityInfo?.packageName,
            defaultActivity = resolved?.activityInfo?.name,
            candidates = names,
            weAreCandidate = ours.isNotEmpty(),
            ourPackage = context.packageName,
            handleAllWeb = handleAll,
        )
    }

    fun testIntent(): Intent = Intent(Intent.ACTION_VIEW, Uri.parse(TEST_URL)).addCategory(Intent.CATEGORY_BROWSABLE)

    /** 不指定包名，让系统弹出选择器，看落月是否出现。 */
    fun chooserIntent(): Intent = Intent.createChooser(testIntent().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), "用哪个应用打开？")

    fun format(d: BrowserDiagnostic): String = buildString {
        appendLine("落月浏览器识别自检")
        appendLine("应用：${d.ourPackage}")
        appendLine("Android ${d.androidRelease}（SDK ${d.sdk}）")
        appendLine("设备：${d.manufacturer} ${d.model}")
        appendLine("DISPLAY：${d.display}")
        appendLine("ROM：${d.rom}")
        appendLine("ROLE_BROWSER 可用：${d.roleAvailable ?: "本机不支持 RoleManager（低于 Android 10）"}")
        appendLine("ROLE_BROWSER 已持有：${d.roleHeld ?: "—"}")
        appendLine("resolveActivity(https://example.com) 默认：${d.defaultPackage ?: "无"} ${d.defaultActivity ?: ""}".trim())
        appendLine("queryIntentActivities 候选（${d.candidates.size}）：")
        if (d.candidates.isEmpty()) appendLine("  （空）") else d.candidates.forEach { appendLine("  $it") }
        appendLine("落月在候选里：${if (d.weAreCandidate) "是" else "否"}")
        appendLine("handleAllWebDataURI（落月）：${d.handleAllWeb ?: "未知"}")
    }

    fun detectRom(): String {
        val bits = listOf(
            "ro.mi.os.version.name" to "HyperOS",
            "ro.miui.ui.version.name" to "MIUI",
            "ro.build.version.oplusrom" to "ColorOS/OxygenOS",
            "ro.build.version.opporom" to "ColorOS",
            "ro.vivo.os.version" to "OriginOS/Funtouch",
            "ro.build.version.emui" to "EMUI",
            "ro.huawei.build.display.id" to "EMUI/Harmony",
            "ro.build.version.harmony" to "HarmonyOS",
            "ro.harmony.version" to "HarmonyOS",
            "ro.build.version.incremental" to "incremental",
        )
        val found = mutableListOf<String>()
        for ((prop, label) in bits) {
            val v = sysProp(prop)
            if (!v.isNullOrBlank()) found += "$label $v"
        }
        return if (found.isEmpty()) "未知（未能读取厂商属性）" else found.distinct().joinToString("；")
    }

    private fun sysProp(name: String): String? = runCatching {
        val clz = Class.forName("android.os.SystemProperties")
        clz.getMethod("get", String::class.java).invoke(null, name) as? String
    }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }

    private fun readHandleAllWeb(info: ResolveInfo): Boolean? = runCatching {
        val f = ResolveInfo::class.java.getField("handleAllWebDataURI")
        f.getBoolean(info)
    }.getOrNull()

    /** 厂商默认应用设置（找不到就跳过）。 */
    fun vendorDefaultAppIntents(): List<Intent> = listOf(
        Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
        Intent("android.settings.MANAGE_DEFAULT_APPS_SETTINGS"),
        Intent("com.miui.intent.action.DEFAULT_APP_SETTINGS"),
        Intent().setClassName("com.miui.securitycenter", "com.miui.permcenter.defaults.DefaultAppSettingsActivity"),
        Intent("oplus.intent.action.OPLUS_DEFAULT_APP_SETTINGS"),
        Intent("oppo.intent.action.OPPO_DEFAULT_APP_SETTINGS"),
        Intent().setClassName("com.huawei.systemmanager", "com.huawei.systemmanager.mainscreen.MainScreenActivity"),
        Intent(Settings.ACTION_SETTINGS),
    )
}
