package com.seleneling.browser.tab

import android.webkit.WebView

/**
 * 后台标签休眠。绝对不要调用 [WebView.pauseTimers]：它是进程级的，会把前台页一起停掉。
 */
object TabSleepPolicy {
    fun sleep(view: WebView) {
        view.onPause()
    }

    fun wake(view: WebView) {
        view.onResume()
    }
}
