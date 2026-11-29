package com.seleneling.browser.incognito

/**
 * 隐身策略。
 *
 * 1. 优先 androidx.webkit 多 Profile（独立 Cookie / 存储）。
 * 2. 否则把隐身界面放到独立进程 `":incognito"`——CookieManager 是进程级的，
 *    关掉最后一个隐身标签后结束该进程即可，绝不能在主进程里 removeAllCookies，
 *    否则会把普通窗口的登录态一起清掉。
 * 3. 第一次进入隐身时，若走了降级路径，用 [fallbackNotice] 说明限制。
 */
object IncognitoPolicy {
    const val PROFILE_NAME = "incognito"
    const val PROCESS_NAME = ":incognito"

    const val fallbackNotice =
        "当前系统 WebView 不支持独立隐身配置文件，已改用单独进程隔离。关闭全部隐身标签后，这次的网站数据会被丢掉；下载到公共目录的文件无法假装没下过。"

    fun shouldRecordHistory(): Boolean = false
    fun shouldPersistCookies(): Boolean = false
    fun shouldRunUserScripts(userEnabledForIncognito: Boolean): Boolean = userEnabledForIncognito
    fun shouldShareSitePermissionsWithNormal(): Boolean = false
    fun defaultDenySensitivePermissions(): Boolean = true
}

enum class IncognitoIsolationMode {
    MULTI_PROFILE,
    SEPARATE_PROCESS,
}

data class IncognitoCapabilities(
    val mode: IncognitoIsolationMode,
    val notice: String?,
)
