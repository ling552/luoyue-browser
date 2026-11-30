package com.seleneling.browser

import com.seleneling.browser.vault.AesGcmVaultCipher
import com.seleneling.browser.vault.LoginCaptureBridge
import com.seleneling.browser.vault.LoginCaptureCoordinator
import com.seleneling.browser.vault.PasswordVault
import com.seleneling.browser.vault.SaveCheck
import com.seleneling.browser.vault.VaultCapability
import com.seleneling.browser.vault.VaultLock
import com.seleneling.browser.vault.VaultLockSettings
import com.seleneling.browser.vault.VaultOrigins
import androidx.biometric.BiometricManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import javax.crypto.KeyGenerator

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PasswordVaultTest {
    @get:Rule val tmp = TemporaryFolder()
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private var now = 1_795_852_800_000L
    private fun vault(file: File = File(tmp.root, "vault/passwords.json")) = PasswordVault(file, AesGcmVaultCipher { key }) { now }

    @Test fun saveRevealAndPersistEncrypted() {
        val file = File(tmp.root, "vault/passwords.json")
        val v = vault(file)
        val e = v.save("https://github.com", "https://github.com/login", "ling55", "s3cret-PW!")
        assertEquals("s3cret-PW!", v.reveal(e.id))
        val raw = file.readText()
        assertFalse("密码不得明文落盘", raw.contains("s3cret-PW!"))
        assertTrue(raw.contains("ling55"))
        // 重新加载
        val again = vault(file)
        assertEquals(1, again.count)
        assertEquals("s3cret-PW!", again.reveal(again.entries.value.single().id))
    }

    @Test fun sameOriginAndUsernameUpdatesInsteadOfDuplicating() {
        val v = vault()
        assertEquals(SaveCheck.NEW, v.check("https://github.com", "ling55", "a"))
        val first = v.save("https://github.com", "https://github.com/login", "ling55", "a")
        assertEquals(SaveCheck.SAME, v.check("https://github.com", "ling55", "a"))
        assertEquals(SaveCheck.UPDATE, v.check("https://github.com", "ling55", "b"))
        now += 1000
        val second = v.save("https://github.com", "https://github.com/session", "ling55", "b")
        assertEquals(first.id, second.id)
        assertEquals(1, v.count)
        assertEquals("b", v.reveal(first.id))
        assertEquals(now, v.get(first.id)!!.updatedAt)
        // 另一个账号另起一行
        v.save("https://github.com", "https://github.com/login", "other", "c")
        assertEquals(2, v.count)
    }

    @Test fun neverListBlocksPromptAndCanBeRemoved() {
        val v = vault()
        v.addNever("https://bank.example")
        assertEquals(SaveCheck.NEVER, v.check("https://bank.example", "u", "p"))
        v.removeNever("https://bank.example")
        assertEquals(SaveCheck.NEW, v.check("https://bank.example", "u", "p"))
    }

    @Test fun invalidInputsNeverPrompt() {
        val v = vault()
        assertEquals(SaveCheck.INVALID, v.check(null, "u", "p"))
        assertEquals(SaveCheck.INVALID, v.check("https://a.com", "", "p"))
        assertEquals(SaveCheck.INVALID, v.check("https://a.com", "u", ""))
    }

    @Test fun editAndDelete() {
        val v = vault()
        val e = v.save("https://zhihu.com", "https://zhihu.com/signin", "a", "1")
        v.save("https://zhihu.com", "https://zhihu.com/signin", "b", "2")
        assertFalse("改成同站已有的账号要拒绝", v.update(e.id, "b", null))
        assertTrue(v.update(e.id, "a2", null))
        assertEquals("1", v.reveal(e.id))
        assertTrue(v.update(e.id, "a2", "new"))
        assertEquals("new", v.reveal(e.id))
        v.delete(e.id)
        assertNull(v.get(e.id))
        assertEquals(1, v.count)
    }

    @Test fun ciphertextBoundToEntry() {
        val c = AesGcmVaultCipher { key }
        val blob = c.encrypt("pw".toByteArray(), "luoyue-vault-v1|A".toByteArray())
        assertTrue(runCatching { c.decrypt(blob, "luoyue-vault-v1|B".toByteArray()) }.isFailure)
        val again = c.encrypt("pw".toByteArray(), "x".toByteArray())
        assertFalse("每次随机 IV", blob.contentEquals(again))
    }

    @Test fun sortedByMainDomainAndSearchable() {
        val v = vault()
        v.save("https://www.zhihu.com", "u", "z", "1")
        v.save("https://accounts.google.com", "u", "ling55@gmail.com", "1")
        v.save("https://github.com", "u", "ling55", "1")
        assertEquals(listOf("github.com", "accounts.google.com", "www.zhihu.com"), v.entries.value.map { it.host })
        assertEquals(listOf("github.com", "accounts.google.com"), v.search("ling55").map { it.host })
        assertEquals(listOf("www.zhihu.com"), v.search("ZHIHU").map { it.host })
        assertEquals("bbc.co.uk", VaultOrigins.siteKey("www.bbc.co.uk"))
    }

    @Test fun toStringNeverLeaksCredentials() {
        val v = vault()
        val e = v.save("https://github.com", "https://github.com/login", "ling55", "s3cret")
        assertFalse(e.toString().contains("ling55"))
        assertFalse(v.exportSnapshot().toString().contains("s3cret"))
        assertEquals("s3cret", v.exportSnapshot().credentials.single().password)
        assertEquals(0, v.exportSnapshot().skipped)
    }

    @Test fun originsOnlyHttps() {
        assertEquals("https://github.com", VaultOrigins.of("https://GitHub.com/login?x=1"))
        assertEquals("https://a.com:8443", VaultOrigins.of("https://a.com:8443/x"))
        assertEquals("https://a.com", VaultOrigins.of("https://a.com:443/x"))
        assertNull(VaultOrigins.of("http://a.com/login"))
        assertNull(VaultOrigins.of("javascript:alert(1)"))
    }

    // —— 登录捕获 ——

    @Test fun captureOnlyHttpsMainFrameThenPromptAfterNavigation() {
        val c = LoginCaptureCoordinator { now }
        assertFalse(c.onCaptured("t", "http://a.com", true, "http://a.com/login", "u", "p"))
        assertFalse("iframe 不收", c.onCaptured("t", "https://a.com", false, "https://a.com/login", "u", "p"))
        assertFalse("来源与当前页不一致不收", c.onCaptured("t", "https://evil.com", true, "https://a.com/login", "u", "p"))
        assertFalse(c.onCaptured("t", "https://a.com", true, "https://a.com/login", "", "p"))
        assertTrue(c.onCaptured("t", "https://a.com", true, "https://a.com/login", "u", "p"))
        assertNull("同一网址（登录失败重载）不弹", c.onNavigated("t", "https://a.com/login#err"))
        val got = c.onNavigated("t", "https://a.com/home")
        assertNotNull(got)
        assertEquals("https://a.com", got!!.origin)
        assertEquals("u", got.username)
        assertNull("只弹一次", c.onNavigated("t", "https://a.com/other"))
    }

    @Test fun captureExpires() {
        val c = LoginCaptureCoordinator { now }
        c.onCaptured("t", "https://a.com", true, "https://a.com/login", "u", "p")
        now += LoginCaptureCoordinator.WINDOW_MS + 1
        assertNull(c.onNavigated("t", "https://a.com/home"))
    }

    @Test fun bridgeParsesOnlyBoundedJson() {
        assertEquals("u" to "p", LoginCaptureBridge.parse("""{"u":"u","p":"p"}"""))
        assertNull(LoginCaptureBridge.parse("x".repeat(5000)))
        assertNull(LoginCaptureBridge.parse("not json"))
        assertTrue(LoginCaptureBridge.shouldInject("https://a.com"))
        assertFalse(LoginCaptureBridge.shouldInject("http://a.com"))
        // 只写：脚本里只有 postMessage，没有任何读回接口
        assertFalse(LoginCaptureBridge.SCRIPT.contains("onmessage"))
        assertFalse(LoginCaptureBridge.SCRIPT.contains("addEventListener('message'"))
    }

    // —— 验证 / 上锁 ——

    @Test fun relockAfterSixtySecondsAwayAndRevealGrace() {
        var t = 0L
        val lock = VaultLock { t }
        lock.onVerified()
        assertTrue(lock.revealAllowed())
        t = VaultLock.REVEAL_GRACE_MS + 1
        assertFalse("30 秒后显示密码要再验证", lock.revealAllowed())
        assertTrue(lock.unlocked)
        lock.onLeave(); t += VaultLock.RELOCK_MS - 1; lock.onReturn()
        assertTrue(lock.unlocked)
        lock.onLeave(); t += VaultLock.RELOCK_MS; lock.onReturn()
        assertFalse(lock.unlocked)
    }

    @Test fun capabilityReasons() {
        assertEquals(VaultCapability.NO_SCREEN_LOCK, VaultCapability.from(false, BiometricManager.BIOMETRIC_SUCCESS))
        assertFalse(VaultCapability.NO_SCREEN_LOCK.canOpenVault)
        assertEquals(VaultCapability.BIOMETRIC_READY, VaultCapability.from(true, BiometricManager.BIOMETRIC_SUCCESS))
        val none = VaultCapability.from(true, BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED)
        assertEquals(VaultCapability.NO_BIOMETRIC_ENROLLED, none)
        assertFalse(none.canUseFingerprint); assertTrue(none.canOpenVault)
        assertNotNull(none.reason)
        assertEquals(VaultCapability.NO_BIOMETRIC_HARDWARE, VaultCapability.from(true, BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE))
        assertEquals("手机还没有录入指纹", VaultCapability.NO_BIOMETRIC_ENROLLED.reason)
    }

    @Test fun turningFingerprintOffRequiresAuthCancelLeavesUnchanged() {
        assertFalse(VaultLockSettings.requiresAuth(from = false, to = true))
        assertFalse(VaultLockSettings.requiresAuth(from = true, to = true))
        assertFalse(VaultLockSettings.requiresAuth(from = false, to = false))
        assertTrue("关闭锁定类开关必须先验证", VaultLockSettings.requiresAuth(from = true, to = false))
        // 打开：不必验证，立即生效
        assertEquals(true, VaultLockSettings.applyToggle(currentlyOn = false, requested = true, verified = false))
        // 关闭但未通过 / 取消：保持原值
        assertEquals(null, VaultLockSettings.applyToggle(currentlyOn = true, requested = false, verified = false))
        // 关闭且已验证：写入 false
        assertEquals(false, VaultLockSettings.applyToggle(currentlyOn = true, requested = false, verified = true))
        assertEquals(null, VaultLockSettings.applyToggle(currentlyOn = true, requested = true, verified = false))
    }

    @Test fun storeUrlPathOnlyStripsQueryAndFragment() {
        val v = vault()
        val e = v.save("https://github.com", "https://github.com/login?token=abc#frag", "ling55", "pw")
        assertEquals("https://github.com/login", v.get(e.id)!!.url)
        assertFalse(File(tmp.root, "vault/passwords.json").readText().contains("token=abc"))
    }

    @Test fun exportSnapshotCountsUndecryptableEntries() {
        val file = File(tmp.root, "vault/passwords.json")
        val v = vault(file)
        v.save("https://a.com", "https://a.com/l", "ok", "good")
        v.save("https://b.com", "https://b.com/l", "bad", "gone")
        val raw = file.readText()
        val obj = org.json.JSONObject(raw)
        val arr = obj.getJSONArray("entries")
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            if (o.getString("username") == "bad") o.put("pw", java.util.Base64.getEncoder().encodeToString(ByteArray(32)))
        }
        file.writeText(obj.toString())
        val again = vault(file)
        val snap = again.exportSnapshot()
        assertEquals(1, snap.credentials.size)
        assertEquals("ok", snap.credentials.single().username)
        assertEquals(1, snap.skipped)
    }

    @Test fun capturePrunesAfterSixtySecondsAndOriginRuleIsHttpsOnly() {
        val c = LoginCaptureCoordinator { now }
        assertTrue(c.onCaptured("t", "https://a.com", true, "https://a.com/login", "u", "p"))
        assertEquals(LoginCaptureCoordinator.WINDOW_MS, c.nextExpiryIn())
        now += LoginCaptureCoordinator.WINDOW_MS + 1
        assertEquals(1, c.prune())
        assertFalse(c.hasPending("t"))
        assertNull(c.nextExpiryIn())
    }

    @Test fun clipboardClearsWhenReadIsNullAndOnForegroundAfterTimeout() {
        assertTrue(com.seleneling.browser.vault.SensitiveClipboard.shouldClear(null, "pw"))
        assertTrue(com.seleneling.browser.vault.SensitiveClipboard.shouldClear("pw", "pw"))
        assertFalse(com.seleneling.browser.vault.SensitiveClipboard.shouldClear("other", "pw"))
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        com.seleneling.browser.vault.SensitiveClipboard.resetForTest()
        val t0 = 10_000L
        com.seleneling.browser.vault.SensitiveClipboard.copy(app, "密码", "secret-pw", clearAfterMs = 60_000L, now = t0)
        // 未到 60 秒：回前台不清
        com.seleneling.browser.vault.SensitiveClipboard.onEnterForeground(app, now = t0 + 59_000L)
        val cm = app.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        assertEquals("secret-pw", cm.primaryClip?.getItemAt(0)?.text?.toString())
        com.seleneling.browser.vault.SensitiveClipboard.onEnterForeground(app, now = t0 + 60_000L)
        val after = cm.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
        assertTrue("超过 60 秒回前台应清空", after.isEmpty() || after != "secret-pw")
        com.seleneling.browser.vault.SensitiveClipboard.resetForTest()
    }

    @Test fun onReturnWithoutLeaveDoesNotUnlockOrKeepSpuriousUnlock() {
        var t = 0L
        val lock = VaultLock { t }
        // 导出验证绝不能走 onVerified：若走了，leftAt 仍为 null，onReturn 会提前返回，保险箱再也锁不上
        assertFalse(lock.unlocked)
        lock.onReturn()
        assertFalse(lock.unlocked)
        lock.onVerified()
        lock.onReturn()
        assertTrue("未离开时 onReturn 保持解锁（所以导出不得调用 onVerified）", lock.unlocked)
        lock.onLeave(); t += VaultLock.RELOCK_MS; lock.onReturn()
        assertFalse(lock.unlocked)
    }

    // 0.3.19：填充用——按 origin 取账号，最近使用在前；markUsed 记最近使用并落盘。
    @Test fun entriesForReturnsOnlyThatOriginMostRecentFirst() {
        val v = vault()
        v.save("https://github.com", "https://github.com/login", "alice", "a")
        v.save("https://example.com", "https://example.com/login", "bob", "b")
        now += 5_000
        v.save("https://github.com", "https://github.com/login", "carol", "c")
        // alice 后用过一次 → 应排在 carol 前面；其它 origin 不混进来。
        now += 5_000
        val alice = v.find("https://github.com", "alice")!!
        v.markUsed(alice.id)
        assertEquals(listOf("alice", "carol"), v.entriesFor("https://github.com").map { it.username })
        assertEquals(listOf("bob"), v.entriesFor("https://example.com").map { it.username })
        assertTrue(v.entriesFor("https://other.com").isEmpty())
        // 落盘后重载，lastUsedAt 仍在
        val again = vault(File(tmp.root, "vault/passwords.json"))
        assertEquals(listOf("alice", "carol"), again.entriesFor("https://github.com").map { it.username })
        assertEquals(now, again.get(alice.id)!!.lastUsedAt)
    }

    @Test fun markUsedOnMissingIdIsNoop() {
        val v = vault()
        v.save("https://github.com", "https://github.com/login", "alice", "a")
        v.markUsed("no-such-id")
        assertEquals(1, v.count)
        assertNull(v.get(v.entries.value.single().id)!!.lastUsedAt)
    }
}
