package com.seleneling.browser.identity

import android.webkit.WebSettings
import android.webkit.WebView

object DesktopModeApplier {
    fun apply(view: WebView, identity: ResolvedIdentity, defaultUserAgent: String) {
        val settings = view.settings
        settings.userAgentString = identity.userAgent ?: defaultUserAgent
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = identity.useDesktopViewport
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.setSupportZoom(true)
        if (identity.useDesktopViewport) {
            settings.minimumFontSize = settings.minimumFontSize
            trySetDesktopWide(settings)
        }
    }

    private fun trySetDesktopWide(settings: WebSettings) {
        // 部分 WebView 用 initial-scale 不够，站点仍按 mobile 出布局。
        // 具体视口注入由页面 document-start 脚本按需补充，这里只改 WebSettings。
        settings.layoutAlgorithm = WebSettings.LayoutAlgorithm.NORMAL
    }
}
