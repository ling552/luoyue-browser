package com.seleneling.browser

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.fragment.app.FragmentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.seleneling.browser.ui.BrowserScreen

/** 0.3.7：改为 FragmentActivity，供密码保险箱的系统 BiometricPrompt 使用。 */
class MainActivity : FragmentActivity() {
    /** 主屏快捷方式（0.3.0「添加到主屏」）带来的网址，BrowserScreen 新开标签打开后清空。 */
    private var openUrl by mutableStateOf<String?>(null)
    /** 0.3.2：点下载通知进下载页。 */
    private var showDownloads by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        // 重建（含进程被杀后带着原 Intent 回来）不得再打开用户已关掉的标签 / 下载页。
        if (com.seleneling.browser.tab.LaunchIntentConsumption.shouldHonorOnCreate(savedInstanceState != null)) {
            openUrl = urlFrom(intent)
            if (intent?.action == com.seleneling.browser.download.DownloadService.ACTION_SHOW_DOWNLOADS) showDownloads = true
        }
        setLuoyueContent {
            BrowserScreen(
                isIncognito = false,
                onOpenIncognito = { url ->
                    startActivity(Intent(this, IncognitoActivity::class.java).apply {
                        if (!url.isNullOrBlank()) putExtra(IncognitoActivity.EXTRA_URL, url)
                    })
                },
                openUrlRequest = openUrl,
                onOpenUrlHandled = { openUrl = null },
                openDownloadsRequest = showDownloads,
                onOpenDownloadsHandled = { showDownloads = false },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        urlFrom(intent)?.let { openUrl = it }
        if (intent.action == com.seleneling.browser.download.DownloadService.ACTION_SHOW_DOWNLOADS) showDownloads = true
    }

    /**
     * 0.3.3：外部 intent（VIEW 网址 / 本地网页、WEB_SEARCH、SEARCH、SEND 文本）→ 新标签要打开的地址。
     * 搜索词用当前搜索引擎；javascript: 等非 http(s) 一律忽略。
     */
    private fun urlFrom(intent: Intent?): String? {
        intent ?: return null
        val incoming = runCatching {
            com.seleneling.browser.navigation.IncomingIntents.parse(
                intent.action, intent.dataString, intent.type,
                intent.getStringExtra(android.app.SearchManager.QUERY),
                intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString(),
            )
        }.getOrNull() ?: return null
        return com.seleneling.browser.navigation.IncomingIntents.target(
            incoming, com.seleneling.browser.settings.SettingsStore.get(this).current.searchTemplate(),
        )
    }
}
