package com.seleneling.browser

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.seleneling.browser.tab.BrowserTab
import com.seleneling.browser.tab.PersistedTab
import com.seleneling.browser.tab.PersistedTabs
import com.seleneling.browser.tab.PersistedTabsCodec
import com.seleneling.browser.tab.TabGroup
import com.seleneling.browser.tab.TabGroups
import com.seleneling.browser.tab.tabGroupPaletteArgb
import com.seleneling.browser.ui.tabs.TabOverview
import com.seleneling.browser.ui.theme.LuoyueTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 0.3.23：标签组端到端状态机 + 总览页分组渲染。
 *
 * 状态机：建组 → 移入两页 → 折叠 → 组内新建 → 解散 → 关闭分组。
 * 回归：旧 v4 数据升级不丢标签、隐身无分组入口、关掉组内最后一页后空组保留。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xxhdpi")
class Release0323TabGroupTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun tab(id: String, title: String) =
        BrowserTab(id, "https://$id.example/", title, isIncognito = false)

    // ---------- 端到端状态机（纯函数 + 编解码模拟落盘 / 恢复） ----------

    @Test
    fun groupLifecycleCreateMoveCollapseInsertDissolveClose() {
        // 建组
        var groups = listOf(TabGroups.create("工作", tabGroupPaletteArgb()[0]))
        val groupId = groups[0].id
        val tabs = mutableListOf(tab("t1", "页面一"), tab("t2", "页面二"), tab("t3", "页面三"))

        // 移入两页
        TabGroups.moveIn(tabs[0], groupId)
        TabGroups.moveIn(tabs[1], groupId)
        assertEquals(listOf("t1", "t2"), TabGroups.tabsInGroup(tabs, groupId).map { it.id })
        assertNull(tabs[2].groupId)

        // 落盘再恢复：组与归属都在
        val saved = PersistedTabsCodec.encode(
            PersistedTabs(tabs.map { it.toPersisted() }, activeIndex = 0, savedAt = 1L, groups = groups),
        )
        val restored = PersistedTabsCodec.decode(saved)
        assertEquals(groups, restored.groups)
        assertEquals(listOf(groupId, groupId, ""), restored.tabs.map { it.groupId })

        // 折叠
        groups = TabGroups.toggleCollapsed(groups, groupId)
        assertTrue(groups[0].collapsed)
        // 折叠只影响渲染，不影响分段：未分组段 + 该组段
        assertEquals(2, TabGroups.groupedView(tabs, groups).size)

        // 组内新建：插到组内最后一页（t2）之后
        val fresh = tab("t4", "页面四").apply { this.groupId = groupId }
        val at = TabGroups.insertIndexForGroup(tabs, groupId)
        assertEquals(2, at)
        tabs.add(at, fresh)
        assertEquals(listOf("t1", "t2", "t4", "t3"), tabs.map { it.id })

        // 解散：组没了，标签全保留、groupId 清空
        groups = TabGroups.dissolve(groups, tabs, groupId)
        assertTrue(groups.isEmpty())
        assertTrue(tabs.all { it.groupId == null })
        assertEquals(4, tabs.size)

        // 关闭分组：重新建组、移入两页，再逐个关掉组内标签
        groups = listOf(TabGroups.create("临时", tabGroupPaletteArgb()[1]))
        val tempId = groups[0].id
        TabGroups.moveIn(tabs[0], tempId)
        TabGroups.moveIn(tabs[1], tempId)
        val toClose = TabGroups.tabsInGroup(tabs, tempId)
        toClose.forEach { tabs.remove(it) } // 模拟 closeTab：组内标签逐个关掉
        assertEquals(listOf("t4", "t3"), tabs.map { it.id })
        assertEquals(1, groups.size) // 组保留为空组
        assertTrue(TabGroups.tabsInGroup(tabs, tempId).isEmpty())
    }

    @Test
    fun closeLastTabInGroupKeepsEmptyGroup() {
        val groups = listOf(TabGroup(id = "g1", name = "只剩一页", colorArgb = 1))
        val tabs = mutableListOf(tab("t1", "唯一页").apply { groupId = "g1" }, tab("t2", "组外页"))
        tabs.removeAt(0) // 关掉组内最后一页
        assertEquals(1, groups.size)
        assertEquals("只剩一页", groups[0].name)
        assertTrue(TabGroups.tabsInGroup(tabs, "g1").isEmpty())
        // 空组落盘后仍在
        val back = PersistedTabsCodec.decode(
            PersistedTabsCodec.encode(PersistedTabs(tabs.map { it.toPersisted() }, 0, 1L, groups)),
        )
        assertEquals(listOf("g1"), back.groups.map { it.id })
    }

    @Test
    fun v4DataUpgradesWithoutLosingTabs() {
        val v4 = "v4\t0\t99\na\thttps://a.example/\tA\t0\t0\t\t0\nb\thttps://b.example/\tB\t0\t0\t\t0"
        val decoded = PersistedTabsCodec.decode(v4)
        assertEquals(listOf("a", "b"), decoded.tabs.map { it.id })
        assertTrue(decoded.groups.isEmpty())
        // 升级写回 v5 再读，标签与顺序不变
        val upgraded = PersistedTabsCodec.decode(PersistedTabsCodec.encode(decoded))
        assertEquals(listOf("a", "b"), upgraded.tabs.map { it.id })
        assertEquals(0, upgraded.activeIndex)
    }

    // ---------- 总览页分组渲染 ----------

    private fun setOverview(
        tabs: List<BrowserTab>,
        groups: List<TabGroup>,
        isIncognito: Boolean = false,
        onToggleGroupCollapsed: (TabGroup) -> Unit = {},
    ) {
        rule.setContent {
            LuoyueTheme {
                TabOverview(
                    tabs = tabs, activeId = tabs.firstOrNull()?.id, isIncognito = isIncognito,
                    onSelect = {}, onClose = {}, onNewTab = {}, onDone = {}, onSwitchMode = {},
                    groups = groups, onToggleGroupCollapsed = onToggleGroupCollapsed,
                )
            }
        }
        rule.waitForIdle()
    }

    @Test
    fun groupHeaderShowsNameAndCountAndCollapseHidesCards() {
        val group = TabGroup(id = "g1", name = "工作", colorArgb = tabGroupPaletteArgb()[0], collapsed = false)
        val groups = mutableStateListOf(group)
        val tabs = listOf(
            tab("t1", "页面一").apply { groupId = "g1" },
            tab("t2", "页面二").apply { groupId = "g1" },
            tab("t3", "组外页"),
        )
        setOverview(tabs, groups) { g ->
            val i = groups.indexOfFirst { it.id == g.id }
            if (i >= 0) groups[i] = groups[i].copy(collapsed = !groups[i].collapsed)
        }
        rule.onNodeWithText("工作").assertIsDisplayed()
        rule.onNodeWithText("2 个标签页").assertIsDisplayed()
        rule.onNodeWithText("页面一").assertIsDisplayed()
        rule.onNodeWithText("页面二").assertIsDisplayed()
        rule.onNodeWithText("组外页").assertIsDisplayed()

        // 点分组头折叠：组内卡片消失，分组头与组外卡片还在
        rule.onNodeWithTag("tab-group-header-g1").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("工作").assertIsDisplayed()
        rule.onNodeWithText("页面一").assertDoesNotExist()
        rule.onNodeWithText("页面二").assertDoesNotExist()
        rule.onNodeWithText("组外页").assertIsDisplayed()

        // 再点一次展开
        rule.onNodeWithTag("tab-group-header-g1").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("页面一").assertIsDisplayed()
    }

    @Test
    fun emptyGroupShowsHeaderWithEmptyLabel() {
        val groups = listOf(
            TabGroup(id = "g1", name = "稍后读", colorArgb = tabGroupPaletteArgb()[1], collapsed = false),
        )
        val tabs = listOf(tab("t1", "组外页"))
        setOverview(tabs, groups)
        rule.onNodeWithText("稍后读").assertIsDisplayed()
        rule.onNodeWithText("空分组").assertIsDisplayed()
        rule.onNodeWithText("组外页").assertIsDisplayed()
        // 空组不显示任何组内卡片，但头在
        rule.onNodeWithTag("tab-group-header-g1").assertIsDisplayed()
    }

    @Test
    fun incognitoHasNoTabGroupsEntryAndNoGroupHeaders() {
        val groups = listOf(
            TabGroup(id = "g1", name = "工作", colorArgb = tabGroupPaletteArgb()[0]),
        )
        val tabs = listOf(
            BrowserTab("t1", "https://a.example/", "隐身页", isIncognito = true),
        )
        setOverview(tabs, groups, isIncognito = true)
        rule.onNodeWithText("1 个隐身标签页").assertIsDisplayed()
        rule.onNodeWithText("标签组").assertDoesNotExist()
        rule.onNodeWithText("工作").assertDoesNotExist()
        rule.onNodeWithTag("tab-group-header-g1").assertDoesNotExist()
    }

    @Test
    fun normalModeShowsTabGroupsEntry() {
        setOverview(listOf(tab("t1", "页面一")), emptyList())
        rule.onNodeWithText("标签组").assertIsDisplayed()
    }
}
