package com.seleneling.browser.tab

/** 要跨重启保存的普通标签（隐身标签从不保存）。groupId：所属标签组 id，"" = 未分组（0.3.23）。 */
data class PersistedTab(val id: String, val url: String, val title: String, val scrollY: Int = 0, val showHome: Boolean = false, val openerId: String = "", val desktopMode: Boolean = false, val groupId: String = "")

data class PersistedTabs(val tabs: List<PersistedTab>, val activeIndex: Int, val savedAt: Long = 0L, val groups: List<TabGroup> = emptyList())

/**
 * 纯文本编解码（不依赖 org.json，方便单元测试）。
 * v1：首行 `v1\t<activeIndex>`，之后每行 `id\turl\ttitle`。
 * v2：首行 `v2\t<activeIndex>\t<savedAt>`，之后每行 `id\turl\ttitle\tscrollY`。
 * v3：同 v2 头，行末增加 `showHome`（0/1）与 `openerId`（可空）。
 * v4：同 v3，行末再增加 `desktopMode`（0/1，0.3.22：电脑模式跨重启不丢失）。
 * v5：同 v4，标签行末再增加 `groupId`（可空，0.3.23）；标签行之后是分组段行
 *     `G\tid\tname\tcolorArgb\tcollapsed(0/1)\tcreatedAt`（空组也保留）。
 *     分组与标签放同一个 key（TabsStore "open_tabs"），保证原子一致。
 */
object PersistedTabsCodec {
    fun encode(state: PersistedTabs): String = buildString {
        append("v5\t").append(state.activeIndex).append('\t').append(state.savedAt)
        state.tabs.forEach { t ->
            append('\n').append(esc(t.id)).append('\t').append(esc(t.url)).append('\t').append(esc(t.title))
                .append('\t').append(t.scrollY).append('\t').append(if (t.showHome) 1 else 0)
                .append('\t').append(esc(t.openerId))
                .append('\t').append(if (t.desktopMode) 1 else 0)
                .append('\t').append(esc(t.groupId))
        }
        state.groups.forEach { g ->
            append('\n').append("G\t").append(esc(g.id)).append('\t').append(esc(g.name))
                .append('\t').append(g.colorArgb).append('\t').append(if (g.collapsed) 1 else 0)
                .append('\t').append(g.createdAt)
        }
    }

    fun decode(raw: String?): PersistedTabs {
        if (raw.isNullOrBlank()) return PersistedTabs(emptyList(), 0)
        val lines = raw.split('\n')
        val header = lines.first().split('\t')
        val ver = header.firstOrNull()
        if (ver != "v1" && ver != "v2" && ver != "v3" && ver != "v4" && ver != "v5") return PersistedTabs(emptyList(), 0)
        val savedAt = if (ver == "v2" || ver == "v3" || ver == "v4" || ver == "v5") header.getOrNull(2)?.toLongOrNull() ?: 0L else 0L
        val tabs = lines.drop(1).mapNotNull { line ->
            val parts = line.split('\t')
            if (parts.size < 3 || parts[0] == "G") null
            else {
                val url = unesc(parts[1])
                val showHome = if ((ver == "v3" || ver == "v4" || ver == "v5") && parts.size >= 5) parts[4] == "1" else url.isBlank()
                val opener = if (ver == "v3" || ver == "v4" || ver == "v5") unesc(parts.getOrNull(5).orEmpty()) else ""
                val desktop = if ((ver == "v4" || ver == "v5") && parts.size >= 7) parts[6] == "1" else false
                val groupId = if (ver == "v5" && parts.size >= 8) unesc(parts[7]) else ""
                PersistedTab(unesc(parts[0]), url, unesc(parts[2]), parts.getOrNull(3)?.toIntOrNull() ?: 0, showHome, opener, desktop, groupId)
            }
        }.filter { it.id.isNotEmpty() }
        val groups = if (ver != "v5") emptyList() else lines.drop(1).mapNotNull { line ->
            val parts = line.split('\t')
            if (parts.size < 6 || parts[0] != "G") null
            else TabGroup(
                id = unesc(parts[1]),
                name = unesc(parts[2]),
                colorArgb = parts[3].toIntOrNull() ?: 0,
                collapsed = parts[4] == "1",
                createdAt = parts.getOrNull(5)?.toLongOrNull() ?: 0L,
            )
        }.filter { it.id.isNotEmpty() }
        val active = header.getOrNull(1)?.toIntOrNull() ?: 0
        return PersistedTabs(tabs, if (tabs.isEmpty()) 0 else active.coerceIn(0, tabs.lastIndex), savedAt, groups)
    }

    private fun esc(s: String) = s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "")

    private fun unesc(s: String): String {
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (s[i + 1]) {
                    't' -> out.append('\t')
                    'n' -> out.append('\n')
                    else -> out.append(s[i + 1])
                }
                i += 2
            } else {
                out.append(c); i++
            }
        }
        return out.toString()
    }
}

/** 关闭标签后该激活哪个：优先右边一个，没有就左边一个；全部关完返回 -1。 */
object TabSelection {
    fun afterClose(closedIndex: Int, activeIndex: Int, sizeBefore: Int): Int {
        val size = sizeBefore - 1
        if (size <= 0) return -1
        return when {
            closedIndex < activeIndex -> activeIndex - 1
            closedIndex > activeIndex -> activeIndex
            else -> closedIndex.coerceAtMost(size - 1)
        }
    }
}
