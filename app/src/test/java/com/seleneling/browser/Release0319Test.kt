package com.seleneling.browser

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.seleneling.browser.ui.vault.FillAccountCapsule
import com.seleneling.browser.ui.vault.FillAccountCapsuleSpec
import com.seleneling.browser.ui.vault.VaultSession
import com.seleneling.browser.ui.theme.LuoyueTheme
import com.seleneling.browser.vault.AesGcmVaultCipher
import com.seleneling.browser.vault.LoginCaptureCoordinator
import com.seleneling.browser.vault.LoginFill
import com.seleneling.browser.vault.PasswordVault
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import javax.crypto.KeyGenerator

/**
 * 0.3.19：已保存密码的自动填充（端到端，Robolectric）；0.3.20：底部账号条换成
 * 只显示账号名的小胶囊（[FillAccountCapsule]），多账号只显示最近使用的一个，
 * 不再有“更多”展开。
 *
 * 进已保存账号的页面 → 底部出现账号胶囊 → 验证后填充。
 * 真机 BiometricPrompt 在 Robolectric 里跑不起来，指纹验证一步用
 * [VaultSession.lock] 的状态模拟：验证前 [VaultSession.lock.revealAllowed]
 * 为 false（须验证），[VaultSession.lock.onVerified] 后为 true（验证通过，
 * 与真实指纹成功后同一状态），再走填充。
 * 注意：Robolectric 里 WebView 的 evaluateJavascript 不会真执行 JS，
 * “有已保存账号但页面无登录框时不显示”的端到端回归由 BrowserScreen 侧覆盖，
 * 这里只测胶囊渲染与填充流程，探测脚本本身见 LoginFillProbeTest。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xxhdpi")
class Release0319Test {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val tmp = TemporaryFolder()

    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private var now = 1_795_852_800_000L
    private fun vault() = PasswordVault(
        File(tmp.root, "vault/passwords.json"), AesGcmVaultCipher { key },
    ) { now }

    @Test fun savedSiteShowsFillCapsule_verifyThenFill() {
        VaultSession.lock.lock()
        val v = vault()
        val entry = v.save("https://github.com", "https://github.com/login", "ling55", "s3cret-PW!")
        // 1. 进已保存账号的页面（导航跟踪到当前主框架地址）。
        val coord = LoginCaptureCoordinator { now }
        coord.onPageStarted("t", "https://github.com/login", now)
        coord.onPageFinished("t", "https://github.com/login")
        val offer = LoginFill.offerFor(coord.currentUrl("t"), false, v)
        assertEquals("进站后应出现底部账号胶囊", listOf("ling55"), offer.map { it.username })

        // 2. 底部小胶囊：只显示账号名，不显示密码、标题和“填充”按钮。
        var filled: String? = null
        rule.setContent {
            LuoyueTheme {
                FillAccountCapsule(
                    username = offer.first().username,
                    onFill = {
                        // 与 BrowserScreen.fillWith 同一道门：30 秒内刚验证过才免验证。
                        assertTrue("验证通过后才应走到填充", VaultSession.lock.revealAllowed())
                        LoginFill.fill(v, entry) { filled = it }
                    },
                )
            }
        }
        rule.waitForIdle()
        rule.onNodeWithTag(FillAccountCapsuleSpec.TAG).assertExists()
        rule.onNodeWithText("ling55").assertExists()
        rule.onNodeWithText("s3cret-PW!").assertDoesNotExist()
        rule.onNodeWithText("使用已保存的账号登录").assertDoesNotExist()
        rule.onNodeWithText("填充").assertDoesNotExist()
        rule.onNodeWithText("关闭").assertDoesNotExist()

        // 3. 验证前：须先验证，不能直接填充。
        assertFalse("刚进站尚未验证，须先验证", VaultSession.lock.revealAllowed())
        // 模拟指纹验证通过（与真实 BiometricPrompt 成功后同一状态）。
        VaultSession.lock.onVerified()
        assertTrue(VaultSession.lock.revealAllowed())

        // 4. 点胶囊 → 填充脚本交给 WebView（这里用回调捕获），并记最近使用。
        rule.onNodeWithTag(FillAccountCapsuleSpec.TAG).performClick()
        rule.waitForIdle()
        val script = filled
        assertTrue("点胶囊后应生成填充脚本", script != null)
        assertTrue(script!!.contains(org.json.JSONObject.quote("ling55")))
        assertTrue(script.contains(org.json.JSONObject.quote("s3cret-PW!")))
        assertEquals(now, v.get(entry.id)!!.lastUsedAt)
        VaultSession.lock.lock()
    }

    @Test fun multiAccountShowsMostRecentOnly() {
        VaultSession.lock.lock()
        val v = vault()
        v.save("https://github.com", "https://github.com/login", "alice", "a")
        now += 5_000
        v.save("https://github.com", "https://github.com/login", "carol", "c")
        now += 5_000
        val alice = v.find("https://github.com", "alice")!!
        v.markUsed(alice.id)
        val offer = LoginFill.offerFor("https://github.com/login", false, v)
        assertEquals(listOf("alice", "carol"), offer.map { it.username })

        rule.setContent {
            LuoyueTheme {
                // 多账号只显示最近使用的一个（entries.first()），不再有“更多”展开。
                FillAccountCapsule(
                    username = offer.first().username,
                    onFill = {},
                )
            }
        }
        rule.waitForIdle()
        rule.onNodeWithTag(FillAccountCapsuleSpec.TAG).assertExists()
        rule.onNodeWithText("alice").assertExists()
        rule.onNodeWithText("carol").assertDoesNotExist()
        rule.onNodeWithText("更多", substring = true).assertDoesNotExist()
        VaultSession.lock.lock()
    }
}
