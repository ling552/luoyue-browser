package com.seleneling.browser.tab

/** 总览页的分段视图：一组未分组标签 + 每组一段（含空组）。 */
sealed interface TabGroupSection {
    data class Ungrouped(val tabs: List<BrowserTab>) : TabGroupSection
    data class Grouped(val group: TabGroup, val tabs: List<BrowserTab>) : TabGroupSection
}

/**
 * 0.3.23：标签组的纯函数（可单测，与界面无关）。
 * 约定：组内标签保留在扁平的 tabs 列表里，只用 [BrowserTab.groupId] 归属；
 * 关掉组内最后一个标签时组保留为空组；groupId 指向不存在的组时按未分组处理。
 */
object TabGroups {
    fun create(name: String, colorArgb: Int, createdAt: Long = System.currentTimeMillis()): TabGroup =
        TabGroup(name = name.trim().ifBlank { "未命名分组" }, colorArgb = colorArgb, createdAt = createdAt)

    /** 新建分组的默认名：按已有分组数编号。 */
    fun defaultName(groups: List<TabGroup>): String = "分组 ${groups.size + 1}"

    /** 新建分组的默认颜色：按创建顺序轮换调色板。 */
    fun defaultColorArgb(groups: List<TabGroup>): Int =
        tabGroupPaletteArgb()[groups.size % tabGroupPaletteArgb().size]

    fun rename(groups: List<TabGroup>, id: String, name: String): List<TabGroup> =
        groups.map { if (it.id == id) it.copy(name = name.trim().ifBlank { it.name }) else it }

    fun recolor(groups: List<TabGroup>, id: String, colorArgb: Int): List<TabGroup> =
        groups.map { if (it.id == id) it.copy(colorArgb = colorArgb) else it }

    fun toggleCollapsed(groups: List<TabGroup>, id: String): List<TabGroup> =
        groups.map { if (it.id == id) it.copy(collapsed = !it.collapsed) else it }

    /** 解散分组：组内标签保留、groupId 清空；返回去掉该组后的分组列表。 */
    fun dissolve(groups: List<TabGroup>, tabs: List<BrowserTab>, id: String): List<TabGroup> {
        tabs.forEach { if (it.groupId == id) it.groupId = null }
        return groups.filter { it.id != id }
    }

    fun moveIn(tab: BrowserTab, groupId: String) {
        tab.groupId = groupId
    }

    fun moveOut(tab: BrowserTab) {
        tab.groupId = null
    }

    /** 组内标签（按扁平列表原顺序）。 */
    fun tabsInGroup(tabs: List<BrowserTab>, groupId: String): List<BrowserTab> =
        tabs.filter { it.groupId == groupId }

    /**
     * 总览分段视图：未分组段在前，各组按分组列表顺序在后（含空组）。
     * groupId 指向不存在的组（旧数据 / 恢复清洗前）按未分组显示，不丢标签。
     */
    fun groupedView(tabs: List<BrowserTab>, groups: List<TabGroup>): List<TabGroupSection> {
        val known = groups.map { it.id }.toSet()
        val ungrouped = tabs.filter { it.groupId == null || it.groupId !in known }
        val sections = mutableListOf<TabGroupSection>()
        if (ungrouped.isNotEmpty()) sections += TabGroupSection.Ungrouped(ungrouped)
        groups.forEach { g -> sections += TabGroupSection.Grouped(g, tabs.filter { it.groupId == g.id }) }
        return sections
    }

    /** 组内新建标签的插入位置：组内最后一页之后；空组（或组不存在）插到列表末尾。 */
    fun insertIndexForGroup(tabs: List<BrowserTab>, groupId: String): Int {
        val last = tabs.indexOfLast { it.groupId == groupId }
        return if (last < 0) tabs.size else last + 1
    }

    /** 恢复时清洗：groupId 指向不存在的组 → 归未分组（不丢标签）。 */
    fun sanitizeTabGroupIds(tabs: List<PersistedTab>, groups: List<TabGroup>): List<PersistedTab> {
        val known = groups.map { it.id }.toSet()
        return tabs.map { if (it.groupId.isNotEmpty() && it.groupId !in known) it.copy(groupId = "") else it }
    }
}
