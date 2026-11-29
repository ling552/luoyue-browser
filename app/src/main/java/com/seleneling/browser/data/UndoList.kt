package com.seleneling.browser.data

/** 被删除的一项和它原来的位置，用于「撤销」原样放回。 */
data class Removed<T>(val item: T, val index: Int)

/** 删除/撤销的纯函数（有单元测试），书签、历史共用。 */
object UndoList {
    /** 删掉第一个满足 [match] 的元素；没有返回 null。 */
    fun <T> remove(list: List<T>, match: (T) -> Boolean): Pair<List<T>, Removed<T>>? {
        val index = list.indexOfFirst(match)
        if (index < 0) return null
        return list.filterIndexed { i, _ -> i != index } to Removed(list[index], index)
    }

    /**
     * 放回原位置。若期间又出现了同 key 的元素（例如撤销前又访问了同一网址），用 [merge] 合并后放回原位置。
     */
    fun <T, K> restore(list: List<T>, removed: Removed<T>, key: (T) -> K, merge: (old: T, current: T) -> T = { old, _ -> old }): List<T> {
        val k = key(removed.item)
        val current = list.firstOrNull { key(it) == k }
        val item = if (current != null) merge(removed.item, current) else removed.item
        val rest = list.filter { key(it) != k }.toMutableList()
        rest.add(removed.index.coerceIn(0, rest.size), item)
        return rest
    }

    /** 历史合并：访问次数相加，时间取较新的，标题优先用较新的非空标题。 */
    fun mergeHistory(old: HistoryEntry, current: HistoryEntry): HistoryEntry = current.copy(
        title = current.title.ifBlank { old.title },
        lastVisitedAt = maxOf(old.lastVisitedAt, current.lastVisitedAt),
        visitCount = old.visitCount + current.visitCount,
    )
}
