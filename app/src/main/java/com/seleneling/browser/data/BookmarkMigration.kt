package com.seleneling.browser.data

import org.json.JSONObject

/**
 * 0.3.10：旧书签没有 `fav` 键时视为已收藏到主页，避免升级后主页图标消失。
 * 没有 `favOrder` 时按 JSON 中的原顺序补齐。
 */
object BookmarkMigration {
    fun isFavorite(obj: JSONObject): Boolean =
        if (obj.has("fav")) obj.optBoolean("fav") else true

    fun isFavorite(hasFavKey: Boolean, favValue: Boolean): Boolean =
        if (hasFavKey) favValue else true

    fun favoriteOrder(obj: JSONObject, fallbackIndex: Int): Int =
        if (obj.has("favOrder")) obj.optInt("favOrder") else fallbackIndex

    fun normalizeOrders(list: List<Bookmark>): List<Bookmark> {
        val favs = list.filter { it.isFavorite }
        if (favs.size <= 1) return list
        val unique = favs.map { it.favoriteOrder }.toSet()
        if (unique.size == favs.size) return list
        // 只有全部相同（升级后都是 0）才按现有顺序补齐；已有相对次序的不要重排。
        if (unique.size > 1) return list
        val rank = favs.mapIndexed { i, b -> b.id to i }.toMap()
        return list.map { b -> if (b.isFavorite) b.copy(favoriteOrder = rank[b.id] ?: b.favoriteOrder) else b }
    }
}
