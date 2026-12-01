package com.seleneling.browser.ui

import android.util.TypedValue
import android.webkit.WebView
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature

/** 菜单里三个作用于网页内容的偏好（0.3.0）：夜间模式、无图模式、文字大小。所有标签共用，持久化在 BrowserSettings。 */
data class WebContentPrefs(val nightMode: Boolean, val noImages: Boolean, val textZoom: Int)

object WebContentPrefsApplier {
    /** 夜间模式的 CSS 兜底（算法变暗不可用时）：整页反色 + 色相旋转，图片 / 视频再反回来保持原色。 */
    internal const val NIGHT_STYLE_ID = "__luoyue_night__"
    internal const val NIGHT_CSS =
        "html{filter:invert(0.9) hue-rotate(180deg)!important;background:#fff!important}" +
            "img,video,picture,canvas,iframe,embed,object,svg image,[style*=\"background-image\"]{filter:invert(1) hue-rotate(180deg)!important}"

    /** 生成注入 / 移除夜间样式的脚本（纯函数，便于单测）。 */
    fun nightScript(on: Boolean): String = if (on) {
        "(function(){var d=document;if(!d.documentElement)return;var s=d.getElementById('$NIGHT_STYLE_ID');" +
            "if(!s){s=d.createElement('style');s.id='$NIGHT_STYLE_ID';(d.head||d.documentElement).appendChild(s);}" +
            "s.textContent='${NIGHT_CSS.replace("'", "\\'")}';})()"
    } else {
        "(function(){var s=document.getElementById('$NIGHT_STYLE_ID');if(s)s.remove();})()"
    }

    /**
     * 是否走 WebView 自带的「算法变暗」。targetSdk ≥ 33 时它只在宿主主题是深色（isLightTheme = false）时生效；
     * 落月的 Activity 主题是浅色，所以通常走 CSS 兜底。两者不会同时生效（避免反色两次又变回浅色）。
     */
    fun algorithmicDarkeningEffective(view: WebView): Boolean {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) return false
        val tv = TypedValue()
        val light = view.context.theme.resolveAttribute(android.R.attr.isLightTheme, tv, true) && tv.data != 0
        return !light
    }

    fun apply(view: WebView, prefs: WebContentPrefs) {
        val s = view.settings
        // 无图模式：不从网络加载图片，也不自动加载图片
        s.blockNetworkImage = prefs.noImages
        s.loadsImagesAutomatically = !prefs.noImages
        s.textZoom = prefs.textZoom
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            // 0.3.21：特性检查在个别 WebView APK 上会谎报支持、调用时抛
            // UnsupportedOperationException（Robolectric 下必现）。变暗只是优化，
            // 失败就走下面的 CSS 兜底，绝不能因此建不出 WebView。
            runCatching { WebSettingsCompat.setAlgorithmicDarkeningAllowed(s, prefs.nightMode) }
        }
        applyNightCss(view, prefs.nightMode)
    }

    /** 页面开始显示 / 加载完成时再补一次 CSS（新文档没有上一页注入的样式）。 */
    fun applyNightCss(view: WebView, nightMode: Boolean) {
        if (algorithmicDarkeningEffective(view)) return
        view.evaluateJavascript(nightScript(nightMode), null)
        view.setBackgroundColor(if (nightMode) android.graphics.Color.rgb(0x1A, 0x1A, 0x1A) else android.graphics.Color.WHITE)
    }
}
