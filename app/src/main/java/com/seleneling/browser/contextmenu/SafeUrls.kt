package com.seleneling.browser.contextmenu

/**
 * 长按菜单打开 / 新标签播放 / 下载：只允许安全的网址方案。
 * tel / mailto / geo / sms 走系统 Intent，不进 WebView。
 */
object SafeUrls {
    const val UNSUPPORTED = "不支持打开这类地址"

    fun schemeOf(url: String?): String? = PageHits.schemeOf(url)

    fun isHttp(url: String?): Boolean = PageHits.isHttp(url)

    /** data:image/png;base64,… 等；其它 data:（如 data:text/html）不算。 */
    fun isDataImage(url: String?): Boolean {
        val u = url?.trim().orEmpty()
        if (!u.startsWith("data:", true)) return false
        val header = u.substring(5).substringBefore(',')
        val mime = header.substringBefore(';').trim().lowercase()
        return mime.startsWith("image/")
    }

    /** 在新标签 / 后台 / 隐身打开，或在新标签播放：只允许 http(s)。 */
    fun canOpenInTab(url: String?): Boolean = isHttp(url)

    /** 在新标签查看图片：http(s) 或 data:image/…。 */
    fun canViewImage(url: String?): Boolean = isHttp(url) || isDataImage(url)

    /** 长按下载（链接 / 视频 / 音频）：只允许 http(s)。 */
    fun canDownload(url: String?): Boolean = isHttp(url)

    /** 保存图片：http(s) 或 data:image/…（data: 由下载器直接解码，不进 WebView）。 */
    fun canSaveImage(url: String?): Boolean = isHttp(url) || isDataImage(url)

    /** 这些 scheme 只交给系统，绝不 loadUrl。 */
    fun isSystemSpecial(url: String?): Boolean = when (schemeOf(url)) {
        "tel", "mailto", "geo", "sms", "smsto" -> true
        else -> false
    }
}
