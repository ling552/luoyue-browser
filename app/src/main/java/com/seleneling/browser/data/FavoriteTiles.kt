package com.seleneling.browser.data

/**
 * 收藏格占位图块：没有网站图标时显示「首字 + 品牌色」方块（设计稿 06）。
 * 这不是图标库图标，而是站点占位；以后接入 favicon 后可替换。
 */
object FavoriteTiles {
    val defaults: List<Bookmark> = listOf(
        seed(1, "知乎", "https://www.zhihu.com/", 0xFF0A84D0, "知"),
        seed(2, "GitHub", "https://github.com/", 0xFF24292F, "G"),
        seed(3, "哔哩哔哩", "https://www.bilibili.com/", 0xFFFB7299, "哔"),
        seed(4, "微博", "https://weibo.com/", 0xFFE6312E, "微"),
        seed(5, "维基百科", "https://zh.wikipedia.org/", 0xFF202122, "维"),
        seed(6, "MDN", "https://developer.mozilla.org/zh-CN/", 0xFF00897B, "M"),
        seed(7, "少数派", "https://sspai.com/", 0xFFD7322B, "少"),
        seed(8, "豆瓣", "https://www.douban.com/", 0xFF007722, "豆"),
    )

    private val palette = longArrayOf(0xFF245BC6, 0xFF00897B, 0xFF7B4FD0, 0xFFD7322B, 0xFF24292F, 0xFFE07A10)

    fun labelFor(b: Bookmark): String =
        b.tileLabel ?: b.title.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"

    fun colorFor(b: Bookmark): Long =
        b.tileColor ?: palette[(b.url.hashCode() and 0x7fffffff) % palette.size]

    private fun seed(id: Long, title: String, url: String, color: Long, label: String) =
        Bookmark(id, title, url, isFavorite = true, tileColor = color, tileLabel = label)
}
