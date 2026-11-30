package com.seleneling.browser

import com.seleneling.browser.vault.LoginCaptureBinder
import com.seleneling.browser.vault.LoginCaptureBridge
import com.seleneling.browser.vault.LoginCaptureCoordinator
import com.seleneling.browser.vault.LoginCaptureHost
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

/** 可调用真实 listener 回调、并记录 bind 次序的 WebViewCompat 替身。 */
private class FakeLoginCaptureHost : LoginCaptureHost {
    var messageSupported = true
    var documentStartSupported = true
    val messageBinds = mutableListOf<Pair<Any, Set<String>>>()
    val scripts = mutableListOf<Triple<Any, String, Set<String>>>()
    val listeners = mutableMapOf<Any, (String?, Boolean, String?) -> Unit>()

    override fun isMessageListenerSupported(): Boolean = messageSupported
    override fun isDocumentStartScriptSupported(): Boolean = documentStartSupported

    override fun addWebMessageListener(view: Any, allowedOriginRules: Set<String>, listener: (String?, Boolean, String?) -> Unit) {
        messageBinds += view to allowedOriginRules
        listeners[view] = listener
    }

    override fun addDocumentStartJavaScript(view: Any, script: String, allowedOriginRules: Set<String>) {
        scripts += Triple(view, script, allowedOriginRules)
    }

    fun deliver(view: Any, sourceOrigin: String?, isMainFrame: Boolean, data: String?) {
        listeners.getValue(view).invoke(sourceOrigin, isMainFrame, data)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LoginCaptureTest {
    @get:Rule val tmp = TemporaryFolder()
    private var now = 1_000L
    private val coord = LoginCaptureCoordinator { now }
    private val host = FakeLoginCaptureHost()
    private val binder = LoginCaptureBinder(host)
    private val view = Any()

    private fun cred(u: String = "u", p: String = "p") = """{"u":"$u","p":"$p"}"""

    private fun bind(incognito: Boolean = false): Boolean =
        binder.bindOnce(view, incognito) { origin, main, data ->
            coord.onMessage("t", origin, main, data, now)
        }

    @Test fun incognitoNeverBinds() {
        assertFalse(binder.bindOnce(view, isIncognito = true) { _, _, _ -> })
        assertTrue(host.messageBinds.isEmpty())
        assertTrue(host.scripts.isEmpty())
        assertFalse(binder.isBound(view))
    }

    @Test fun bindOncePerTabWithStarAndDocumentStartScript() {
        assertTrue(bind())
        assertTrue(bind()) // 第二次不得再 add
        assertEquals(1, host.messageBinds.size)
        assertEquals(setOf("*"), host.messageBinds.single().second)
        assertEquals(1, host.scripts.size)
        assertEquals(setOf("*"), host.scripts.single().third)
        assertTrue(host.scripts.single().second.contains("postMessage"))
        assertFalse(host.scripts.single().second.contains("onmessage"))
        assertFalse(host.scripts.single().second.contains("addEventListener('message'"))
        assertTrue(binder.hasDocumentStartScript(view))
        val script = LoginCaptureBridge.SCRIPT
        assertFalse(script.contains("onmessage"))
        assertTrue(script.contains("location.protocol !== 'https:'"))
        assertTrue(script.contains("window.top !== window"))
        // 不得在挂钩之初因对象尚未注入就 return；对象只在发送时查找
        assertFalse(Regex("""__lyCredHooked = true;\s*var ch = window\.__luoyueCredential""").containsMatchIn(script))
        val hooked = script.indexOf("__lyCredHooked = true")
        val submit = script.indexOf("addEventListener('submit'")
        val lookup = script.indexOf("window.__luoyueCredential")
        assertTrue(hooked >= 0 && submit > hooked)
        assertTrue(lookup > script.indexOf("function grab("))
    }

    @Test fun unsupportedMessageListenerDoesNotBind() {
        host.messageSupported = false
        assertFalse(bind())
        assertTrue(host.messageBinds.isEmpty())
        assertTrue(host.scripts.isEmpty())
    }

    @Test fun httpsMainFrameAcceptedViaListenerAndRecordsSourceOrigin() {
        bind()
        coord.onPageStarted("t", "https://accounts.example.com/signin", now)
        now += 50
        host.deliver(view, "https://accounts.example.com", true, cred("ling55", "s3cret"))
        assertTrue(coord.hasPending("t"))
        now += 10
        val got = coord.onNavigated("t", "https://accounts.example.com/home")
        assertNotNull(got)
        assertEquals("https://accounts.example.com", got!!.origin)
        assertEquals("ling55", got.username)
        assertEquals("s3cret", got.password)
    }

    @Test fun postRedirectFinalUrlAcceptsMessageFromNewOriginWithoutRebind() {
        bind()
        // 只绑一次；302 后靠更新当前主框架 URL，不重新 bind
        coord.onPageStarted("t", "https://example.com/login", now)
        now += 20
        coord.onPageFinished("t", "https://accounts.example.com/signin")
        assertEquals("https://accounts.example.com/signin", coord.currentUrl("t"))
        assertEquals(1, host.messageBinds.size)
        host.deliver(view, "https://accounts.example.com", true, cred())
        assertTrue(coord.hasPending("t"))
        val got = coord.onNavigated("t", "https://accounts.example.com/app")
        assertEquals("https://accounts.example.com", got!!.origin)
    }

    @Test fun httpIframeMismatchAndLateMessagesDropped() {
        bind()
        coord.onPageStarted("t", "https://example.com/login", 2_000L)
        now = 2_100L
        host.deliver(view, "http://example.com", true, cred())
        assertFalse("http 丢弃", coord.hasPending("t"))
        host.deliver(view, "https://example.com", false, cred())
        assertFalse("iframe 丢弃", coord.hasPending("t"))
        host.deliver(view, "https://evil.com", true, cred())
        assertFalse("origin 不一致丢弃", coord.hasPending("t"))
        // 晚到：时间早于本次导航开始
        coord.onMessage("t", "https://example.com", true, cred(), now = 1_500L)
        assertFalse("早于本次导航的消息丢弃", coord.hasPending("t"))
        host.deliver(view, "https://example.com", true, cred())
        assertTrue(coord.hasPending("t"))
    }

    @Test fun lateFinishedFromPreviousPageDoesNotOverwriteCurrentUrl() {
        bind()
        coord.onPageStarted("t", "https://example.com/login", now)
        coord.onLoadInitiated("t")
        coord.onPageFinished("t", "https://evil.com/old")
        assertEquals("https://example.com/login", coord.currentUrl("t"))
        assertTrue(coord.awaitingStart("t"))
        now += 10
        // 旧页 finished 改写后会误收 evil 或拒收最终源；这里必须仍按旧跟踪地址拒绝 evil
        host.deliver(view, "https://evil.com", true, cred())
        assertFalse(coord.hasPending("t"))
        coord.onPageStarted("t", "https://accounts.example.com/signin", now)
        host.deliver(view, "https://accounts.example.com", true, cred())
        assertTrue(coord.hasPending("t"))
        assertEquals(1, host.messageBinds.size)
    }

    @Test fun floodCappedBySlidingWindowOnly() {
        bind()
        coord.onPageStarted("t", "https://a.com/login", now)
        now += 1
        val cap = LoginCaptureCoordinator.MAX_MESSAGES_WINDOW
        repeat(cap) { host.deliver(view, "https://a.com", true, cred(u = "u$it")) }
        assertTrue(coord.hasPending("t"))
        host.deliver(view, "https://a.com", true, cred(u = "flood", p = "xx"))
        val blocked = coord.onNavigated("t", "https://a.com/home")
        assertEquals("u${cap - 1}", blocked!!.username)
        assertFalse(blocked.username == "flood")
    }

    @Test fun repeatedFailedLoginsAfterWindowStillCaptured() {
        bind()
        coord.onPageStarted("t", "https://a.com/login", now)
        now += 1
        // 同一页反复失败登录，先打满滑动窗
        repeat(LoginCaptureCoordinator.MAX_MESSAGES_WINDOW + 2) {
            host.deliver(view, "https://a.com", true, cred(u = "early$it"))
        }
        now += LoginCaptureCoordinator.MESSAGE_WINDOW_MS + 1
        host.deliver(view, "https://a.com", true, cred(u = "later", p = "ok"))
        assertTrue(coord.hasPending("t"))
        val got = coord.onNavigated("t", "https://a.com/home")
        assertEquals("later", got!!.username)
    }

    @Test fun clearPendingKeepsNavSoSamePageCanCaptureAgain() {
        bind()
        coord.onPageStarted("t", "https://example.com/login", now)
        now += 10
        host.deliver(view, "https://example.com", true, cred("first", "p1"))
        assertTrue(coord.hasPending("t"))
        val gen = coord.generation("t")
        assertTrue(gen > 0)
        // 相当于离开浏览页（打开设置/历史再回来）：只清待定，不清导航状态
        coord.clearPending()
        assertFalse(coord.hasPending("t"))
        assertEquals("https://example.com/login", coord.currentUrl("t"))
        assertEquals(gen, coord.generation("t"))
        now += 10
        host.deliver(view, "https://example.com", true, cred("after", "back"))
        assertTrue(coord.hasPending("t"))
        val got = coord.onNavigated("t", "https://example.com/home")
        assertEquals("after", got!!.username)
        assertEquals("back", got.password)
        assertEquals("https://example.com", got.origin)
    }

    // ---------- 0.3.19：自动填充（LoginFill） ----------

    @Test fun fillScriptEscapesCredentials() {
        // 含引号、反斜杠、换行、</script> 的凭证必须 JSON 转义进脚本，不得打断字符串字面量。
        val user = "a\"b\\c\nd"
        val pw = "p</script>\"'\\"
        val script = com.seleneling.browser.vault.LoginFill.buildScript(user, pw)
        assertTrue(script.contains(org.json.JSONObject.quote(user)))
        assertTrue(script.contains(org.json.JSONObject.quote(pw)))
        // 原始凭证不得原样出现在脚本里（引号/反斜杠/换行都已转义）。
        assertFalse(script.contains(user))
        assertFalse(script.contains(pw))
    }

    @Test fun fillScriptSelectsFieldsAndOnlyFills() {
        val script = com.seleneling.browser.vault.LoginFill.buildScript("u", "p")
        // 找账号框：优先 autocomplete=username/email，其次密码框前最近的可见文本框。
        assertTrue(script.contains("autocomplete"))
        assertTrue(script.contains("username"))
        assertTrue(script.contains("input[type=password]"))
        // 原生 setter + input/change 事件（React/Vue 才能感知），再 focus 密码框。
        assertTrue(script.contains("Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set"))
        assertTrue(script.contains("new Event('input'"))
        assertTrue(script.contains("new Event('change'"))
        assertTrue(script.contains("pw.focus()"))
        // 只填不提交：脚本里没有任何提交动作。
        assertFalse(script.contains(".submit("))
        assertFalse(script.contains("requestSubmit"))
        // 只在 https 主框架执行。
        assertTrue(script.contains("location.protocol !== 'https:'"))
        assertTrue(script.contains("window.top !== window"))
    }

    @Test fun fillOfferOnlyHttpsNonIncognitoWithSavedAccounts() {
        val key = javax.crypto.KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val file = java.io.File(tmp.root, "vault/passwords.json")
        val v = com.seleneling.browser.vault.PasswordVault(
            file, com.seleneling.browser.vault.AesGcmVaultCipher { key },
        ) { 1_795_852_800_000L }
        v.save("https://github.com", "https://github.com/login", "ling55", "s3cret")
        val fill = com.seleneling.browser.vault.LoginFill
        assertEquals(listOf("ling55"), fill.offerFor("https://github.com/login", false, v).map { it.username })
        assertTrue(fill.offerFor("https://other.com/", false, v).isEmpty())
        assertTrue(fill.offerFor("http://github.com/login", false, v).isEmpty())
        assertTrue(fill.offerFor("https://github.com/login", true, v).isEmpty())
        assertTrue(fill.offerFor(null, false, v).isEmpty())
    }

    @Test fun fillRevealsEvaluatesAndMarksUsed() {
        val key = javax.crypto.KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        var now = 1_795_852_800_000L
        val file = java.io.File(tmp.root, "vault/passwords.json")
        val v = com.seleneling.browser.vault.PasswordVault(
            file, com.seleneling.browser.vault.AesGcmVaultCipher { key },
        ) { now }
        val e = v.save("https://github.com", "https://github.com/login", "ling55", "s3cret-PW!")
        assertNull(v.get(e.id)!!.lastUsedAt)
        val scripts = mutableListOf<String>()
        now += 60_000
        assertTrue(com.seleneling.browser.vault.LoginFill.fill(v, e) { scripts += it })
        assertEquals(1, scripts.size)
        assertTrue(scripts.single().contains(org.json.JSONObject.quote("ling55")))
        assertTrue(scripts.single().contains(org.json.JSONObject.quote("s3cret-PW!")))
        assertEquals(now, v.get(e.id)!!.lastUsedAt)
        // 不存在的条目不注入、不崩
        val ghost = com.seleneling.browser.vault.VaultEntry(
            "nope", "https://github.com", "github.com", "https://github.com/login", "x",
            ByteArray(0), 0L, 0L,
        )
        assertFalse(com.seleneling.browser.vault.LoginFill.fill(v, ghost) { scripts += it })
        assertEquals(1, scripts.size)
    }
}
