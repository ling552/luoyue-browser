package com.seleneling.browser

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.seleneling.browser.ui.theme.LuoyueTheme
import com.seleneling.browser.ui.vault.FillAccountCapsule
import com.seleneling.browser.ui.vault.FillAccountCapsuleSpec
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 0.3.20：登录填充小胶囊（[FillAccountCapsule]）渲染测试。
 *
 * 胶囊里只放账号名一个 Text：没有标题、没有 host、没有“填充”/“关闭”文字，
 * 也没有多账号“更多”展开。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xxhdpi")
class FillAccountCapsuleTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    /** 语义树里全部 Text 节点的值（递归）。 */
    private fun textValues(node: SemanticsNode): List<String> {
        val own = node.config.getOrNull(SemanticsProperties.Text)
            ?.joinToString("") { it.text }
            ?.takeIf { it.isNotEmpty() }
            ?.let { listOf(it) } ?: emptyList()
        return own + node.children.flatMap { textValues(it) }
    }

    @Test fun capsuleShowsOnlyUsername() {
        rule.setContent {
            LuoyueTheme {
                FillAccountCapsule(username = "ling55", onFill = {})
            }
        }
        rule.waitForIdle()
        rule.onNodeWithTag(FillAccountCapsuleSpec.TAG).assertExists()
        rule.onNodeWithText("ling55").assertExists()
        // 除账号名外没有任何文字：标题、host、“填充”/“关闭”、密码都不出现。
        rule.onNodeWithText("使用已保存的账号登录").assertDoesNotExist()
        rule.onNodeWithText("github.com").assertDoesNotExist()
        rule.onNodeWithText("填充").assertDoesNotExist()
        rule.onNodeWithText("关闭").assertDoesNotExist()
        rule.onNodeWithText("更多", substring = true).assertDoesNotExist()
        // 整个胶囊里只有一个 Text，就是账号名。
        assertEquals(listOf("ling55"), textValues(rule.onRoot().fetchSemanticsNode()))
    }

    @Test fun capsuleClickTriggersOnFill() {
        var calls = 0
        rule.setContent {
            LuoyueTheme {
                FillAccountCapsule(username = "ling55", onFill = { calls++ })
            }
        }
        rule.waitForIdle()
        rule.onNodeWithTag(FillAccountCapsuleSpec.TAG).performClick()
        rule.waitForIdle()
        assertEquals(1, calls)
    }
}
