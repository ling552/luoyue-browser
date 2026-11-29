package com.seleneling.browser.incognito

import android.content.Context
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

class IncognitoSession {
    val capabilities: IncognitoCapabilities = detect()

    fun applyTo(view: WebView) {
        view.settings.cacheMode = WebSettings.LOAD_NO_CACHE
        view.settings.databaseEnabled = false
        view.settings.domStorageEnabled = true
        if (capabilities.mode != IncognitoIsolationMode.MULTI_PROFILE) return
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) return
        runCatching {
            ProfileStore.getInstance().getOrCreateProfile(IncognitoPolicy.PROFILE_NAME)
            WebViewCompat.setProfile(view, IncognitoPolicy.PROFILE_NAME)
        }
    }

    /**
     * 关掉最后一个隐身标签时调用。
     * 多 Profile：只清隐身配置文件。
     * 独立进程：由调用方结束 `:incognito` 进程，不要碰主进程 CookieManager。
     */
    fun onLastTabClosed(view: WebView?) {
        view?.clearHistory()
        view?.clearCache(true)
        view?.clearFormData()
        if (capabilities.mode != IncognitoIsolationMode.MULTI_PROFILE) return
        runCatching {
            if (view != null && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                WebViewCompat.getProfile(view).cookieManager.removeAllCookies(null)
                WebViewCompat.getProfile(view).cookieManager.flush()
            }
        }
    }

    companion object {
        fun detect(): IncognitoCapabilities {
            val supported = runCatching {
                WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
            }.getOrDefault(false)
            return if (supported) {
                IncognitoCapabilities(IncognitoIsolationMode.MULTI_PROFILE, notice = null)
            } else {
                IncognitoCapabilities(
                    IncognitoIsolationMode.SEPARATE_PROCESS,
                    notice = IncognitoPolicy.fallbackNotice,
                )
            }
        }

        fun isIncognitoProcess(context: Context): Boolean {
            return context.applicationInfo.processName.endsWith(IncognitoPolicy.PROCESS_NAME)
        }
    }
}
