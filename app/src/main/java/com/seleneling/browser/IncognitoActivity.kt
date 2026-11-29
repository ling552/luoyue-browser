package com.seleneling.browser

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Process
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import com.seleneling.browser.incognito.IncognitoSession
import com.seleneling.browser.ui.BrowserScreen

class IncognitoActivity : ComponentActivity() {
    private val session = IncognitoSession()
    private var browserViews: List<WebView> = emptyList()

    companion object { const val EXTRA_URL = "open_url" }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        val showNotice = savedInstanceState == null && session.capabilities.notice != null
        val initialUrl = if (savedInstanceState == null) intent?.getStringExtra(EXTRA_URL) else null
        setLuoyueContent {
            BrowserScreen(
                isIncognito = true,
                initialNotice = if (showNotice) session.capabilities.notice else null,
                incognitoSession = session,
                onWebViewsChanged = { browserViews = it },
                onOpenIncognito = {},
                onOpenNormal = {
                    // 普通窗口在另一个进程：带到前台，隐身窗口保持不动（标签不丢）
                    startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
                },
                openUrlRequest = initialUrl,
            )
        }
    }

    override fun onDestroy() {
        if (isFinishing && !isChangingConfigurations) {
            if (browserViews.isEmpty()) session.onLastTabClosed(null)
            browserViews.forEach { session.onLastTabClosed(it) }
        }
        super.onDestroy()
        if (isFinishing && !isChangingConfigurations) {
            Process.killProcess(Process.myPid())
        }
    }
}
