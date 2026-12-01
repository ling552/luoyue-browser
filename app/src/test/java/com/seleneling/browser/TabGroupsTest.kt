package com.seleneling.browser

import com.seleneling.browser.tab.BrowserTab
import com.seleneling.browser.tab.PersistedTab
import com.seleneling.browser.tab.PersistedTabs
import com.seleneling.browser.tab.PersistedTabsCodec
import com.seleneling.browser.tab.TabGroup
import com.seleneling.browser.tab.TabGroupSection
import com.seleneling.browser.tab.TabGroups
import com.seleneling.browser.tab.tabGroupPaletteArgb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 0.3.23：标签组纯函数 + v5 编解码。
 *
 * 创建 / 重命名 / 改色 / 移入 / 移出 / 解散 / 折叠 / 分段视图顺序 /
 * 组内新建插入位置；PersistedTabsCodec v5 往返与 v1–v4 兼容。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TabGroupsTest {

    private fun tab(id: String, url: String = "https://$id.example/", groupId: String? = null) =
        BrowserTab(id, url, "标题 $id", isIncognito = false, groupId = groupId)

    private fun group(id: String, name: String = "分组 $id", collapsed: Boolean = false) =
        TabGroup(id = id, name = name, colorArgb = tabGroupPaletteArgb()[0], collapsed = collapsed)

    // ---------- 创建 / 重命名 / 改色 ----------

    @Test
    fun createTrimsNameAndFallsBackWhenBlank() {
        assertEquals("工作", TabGroups.create("  工作  ", 1).name)
        assertEquals("未命名分组", TabGroups.create("   ", 1).name)
        assertEquals(1, TabGroups.create("x", 1).colorArgb)
    }

    @Test
    fun defaultNameAndColorRotate() {
        assertEquals("分组 1", TabGroups.defaultName(emptyList()))
        val one = listOf(group("g1"))
        assertEquals("分组 2", TabGroups.defaultName(one))
        assertEquals(tabGroupPaletteArgb()[0], TabGroups.defaultColorArgb(emptyList()))
        assertEquals(tabGroupPaletteArgb()[1], TabGroups.defaultColorArgb(one))
        assertEquals(tabGroupPaletteArgb()[0], TabGroups.defaultColorArgb((0 until 8).map { group("g$it") }))
    }

    @Test
    fun renameTrimsAndKeepsOldNameWhenBlank() {
        val groups = listOf(group("g1", "旧名"), group("g2", "另一组"))
        val renamed = TabGroups.rename(groups, "g1", "  新名  ")
        assertEquals("新名", renamed[0].name)
        assertEquals("另一组", renamed[1].name)
        assertEquals("新名", TabGroups.rename(renamed, "g1", "   ")[0].name)
        // 不存在的组不动
        assertEquals(renamed, TabGroups.rename(renamed, "gX", "无效"))
    }

    @Test
    fun recolorOnlyTargetsOneGroup() {
        val groups = listOf(group("g1"), group("g2"))
        val next = TabGroups.recolor(groups, "g2", 0xFF123456.toInt())
        assertEquals(tabGroupPaletteArgb()[0], next[0].colorArgb)
        assertEquals(0xFF123456.toInt(), next[1].colorArgb)
    }

    @Test
    fun toggleCollapsedFlipsOnlyTarget() {
        val groups = listOf(group("g1", collapsed = false), group("g2", collapsed = true))
        val next = TabGroups.toggleCollapsed(groups, "g1")
        assertTrue(next[0].collapsed)
        assertTrue(next[1].collapsed)
        assertFalse(TabGroups.toggleCollapsed(next, "g1")[0].collapsed)
    }

    // ---------- 移入 / 移出 / 解散 ----------

    @Test
    fun moveInAndOut() {
        val t = tab("t1")
        assertNull(t.groupId)
        TabGroups.moveIn(t, "g1")
        assertEquals("g1", t.groupId)
        TabGroups.moveOut(t)
        assertNull(t.groupId)
    }

    @Test
    fun dissolveKeepsTabsAndClearsGroupId() {
        val tabs = listOf(tab("t1", groupId = "g1"), tab("t2", groupId = "g1"), tab("t3", groupId = "g2"), tab("t4"))
        val groups = listOf(group("g1"), group("g2"))
        val remaining = TabGroups.dissolve(groups, tabs, "g1")
        assertEquals(listOf("g2"), remaining.map { it.id })
        assertNull(tabs[0].groupId)
        assertNull(tabs[1].groupId)
        assertEquals("g2", tabs[2].groupId)
        assertNull(tabs[3].groupId)
        // 标签本身一个不少
        assertEquals(4, tabs.size)
    }

    // ---------- 分段视图 ----------

    @Test
    fun groupedViewOrdersUngroupedFirstThenGroupsInOrder() {
        val tabs = listOf(
            tab("t1", groupId = "g2"),
            tab("t2"),
            tab("t3", groupId = "g1"),
            tab("t4", groupId = "g2"),
            tab("t5"),
        )
        val sections = TabGroups.groupedView(tabs, listOf(group("g1", "甲"), group("g2", "乙")))
        assertEquals(3, sections.size)
        val ungrouped = sections[0] as TabGroupSection.Ungrouped
        assertEquals(listOf("t2", "t5"), ungrouped.tabs.map { it.id })
        val first = sections[1] as TabGroupSection.Grouped
        assertEquals("g1", first.group.id)
        assertEquals(listOf("t3"), first.tabs.map { it.id })
        val second = sections[2] as TabGroupSection.Grouped
        assertEquals("g2", second.group.id)
        assertEquals(listOf("t1", "t4"), second.tabs.map { it.id })
    }

    @Test
    fun groupedViewKeepsEmptyGroupsAndTreatsOrphanGroupIdAsUngrouped() {
        val tabs = listOf(tab("t1", groupId = "gX"), tab("t2"))
        val sections = TabGroups.groupedView(tabs, listOf(group("g1", "空组")))
        assertEquals(2, sections.size)
        val ungrouped = sections[0] as TabGroupSection.Ungrouped
        assertEquals(listOf("t1", "t2"), ungrouped.tabs.map { it.id })
        val empty = sections[1] as TabGroupSection.Grouped
        assertEquals("g1", empty.group.id)
        assertTrue(empty.tabs.isEmpty())
    }

    @Test
    fun groupedViewWithNoGroupsIsSingleUngroupedSection() {
        val tabs = listOf(tab("t1"), tab("t2"))
        val sections = TabGroups.groupedView(tabs, emptyList())
        assertEquals(1, sections.size)
        assertEquals(listOf("t1", "t2"), (sections[0] as TabGroupSection.Ungrouped).tabs.map { it.id })
        assertTrue(TabGroups.groupedView(emptyList(), emptyList()).isEmpty())
    }

    // ---------- 组内新建插入位置 ----------

    @Test
    fun insertIndexForGroupIsAfterLastTabOfGroup() {
        val tabs = listOf(
            tab("t1", groupId = "g1"),
            tab("t2"),
            tab("t3", groupId = "g1"),
            tab("t4", groupId = "g2"),
        )
        assertEquals(3, TabGroups.insertIndexForGroup(tabs, "g1"))
        assertEquals(4, TabGroups.insertIndexForGroup(tabs, "g2"))
        // 空组 / 不存在的组 → 列表末尾
        assertEquals(4, TabGroups.insertIndexForGroup(tabs, "g9"))
        assertEquals(0, TabGroups.insertIndexForGroup(emptyList(), "g1"))
    }

    // ---------- v5 编解码 ----------

    @Test
    fun codecV5RoundTripsGroupsAndGroupIdsIncludingEmptyGroup() {
        val state = PersistedTabs(
            tabs = listOf(
                PersistedTab("a", "https://a.example/", "A", groupId = "g1"),
                PersistedTab("b", "https://b.example/", "B", groupId = "g1", desktopMode = true),
                PersistedTab("c", "", "C"),
            ),
            activeIndex = 1,
            savedAt = 42L,
            groups = listOf(
                TabGroup(id = "g1", name = "工作", colorArgb = 0xFF245BC6.toInt(), collapsed = true, createdAt = 7L),
                TabGroup(id = "g2", name = "空组", colorArgb = 0xFFE24539.toInt(), createdAt = 8L),
            ),
        )
        val encoded = PersistedTabsCodec.encode(state)
        assertTrue(encoded.startsWith("v5\t"))
        assertEquals(state, PersistedTabsCodec.decode(encoded))
    }

    @Test
    fun codecV5EscapesGroupNamesWithSpecialCharacters() {
        val state = PersistedTabs(
            tabs = listOf(PersistedTab("a", "https://a.example/", "A", groupId = "g1")),
            activeIndex = 0,
            groups = listOf(TabGroup(id = "g1", name = "名\t称\n换行 \\ 斜杠", colorArgb = 1, createdAt = 3L)),
        )
        assertEquals(state, PersistedTabsCodec.decode(PersistedTabsCodec.encode(state)))
    }

    @Test
    fun codecReadsV1ThroughV4WithEmptyGroupsAndGroupIds() {
        val v4 = "v4\t1\t99\na\thttps://a.example/\tA\t10\t0\top\t1\nb\thttps://b.example/\tB\t0\t1\t\t0"
        val fromV4 = PersistedTabsCodec.decode(v4)
        assertEquals(listOf("a", "b"), fromV4.tabs.map { it.id })
        assertTrue(fromV4.groups.isEmpty())
        assertTrue(fromV4.tabs.all { it.groupId.isEmpty() })
        assertEquals(1, fromV4.activeIndex)
        assertEquals(99L, fromV4.savedAt)
        assertTrue(fromV4.tabs[0].desktopMode)
        assertFalse(fromV4.tabs[1].desktopMode)

        val v3 = "v3\t0\t5\nx\thttps://x.example/\tX\t0\t0\t"
        val fromV3 = PersistedTabsCodec.decode(v3)
        assertTrue(fromV3.groups.isEmpty())
        assertEquals("", fromV3.tabs[0].groupId)

        val v1 = "v1\t0\nid\thttps://old.example/\tOld"
        val fromV1 = PersistedTabsCodec.decode(v1)
        assertTrue(fromV1.groups.isEmpty())
        assertEquals("", fromV1.tabs[0].groupId)

        // 旧版编码（无 groups 参数）仍按 v5 写出、新版可读；v4 数据升级后标签不丢
        val legacy = PersistedTabs(
            listOf(PersistedTab("a", "https://a.example/", "A"), PersistedTab("b", "https://b.example/", "B")),
            activeIndex = 0, savedAt = 1L,
        )
        val upgraded = PersistedTabsCodec.decode(PersistedTabsCodec.encode(legacy))
        assertEquals(listOf("a", "b"), upgraded.tabs.map { it.id })
        assertTrue(upgraded.groups.isEmpty())
    }

    @Test
    fun sanitizeDropsUnknownGroupIdsWithoutDroppingTabs() {
        val tabs = listOf(
            PersistedTab("a", "https://a.example/", "A", groupId = "g1"),
            PersistedTab("b", "https://b.example/", "B", groupId = "gX"),
            PersistedTab("c", "https://c.example/", "C"),
        )
        val clean = TabGroups.sanitizeTabGroupIds(tabs, listOf(group("g1")))
        assertEquals("g1", clean[0].groupId)
        assertEquals("", clean[1].groupId)
        assertEquals("", clean[2].groupId)
        assertEquals(3, clean.size)
    }
}
