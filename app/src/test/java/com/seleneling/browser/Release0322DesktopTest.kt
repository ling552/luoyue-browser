package com.seleneling.browser

import android.webkit.WebView
import androidx.webkit.UserAgentMetadata
import com.seleneling.browser.identity.DesktopModeApplier
import com.seleneling.browser.identity.DesktopUserAgentMetadataHost
import com.seleneling.browser.identity.DesktopViewportBinder
import com.seleneling.browser.identity.DesktopViewportHost
import com.seleneling.browser.identity.IdentityResolver
import com.seleneling.browser.identity.IdentitySettings
import com.seleneling.browser.identity.SiteIdentityRule
import com.seleneling.browser.identity.UserAgentPresetId
import com.seleneling.browser.identity.UserAgentPresets
import com.seleneling.browser.tab.BrowserTab
import com.seleneling.browser.tab.PersistedTab
import com.seleneling.browser.tab.PersistedTabs
import com.seleneling.browser.tab.PersistedTabsCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 可记录登记 / 拆除的 document-start 替身。 */
private class FakeDesktopViewportHost : DesktopViewportHost {
    var supported = true
    val binds = mutableListOf<Triple<Any, String, Set<String>>>()
    val removed = mutableListOf<Any>()
    private var nextHandle = 0

    override fun isDocumentStartScriptSupported(): Boolean = supported

    override fun addDocumentStartJavaScript(view: Any, script: String, allowedOriginRules: Set<String>): Any? {
        val handle = "handle-${nextHandle++}"
        binds += Triple(view, script, allowedOriginRules)
        return handle
    }

    override fun removeDocumentStartJavaScript(handle: Any) {
        removed += handle
    }
}

/**
 * 0.3.22：电脑模式与普通模式没有区别。
 * 根因是生效后只改了 UA，而响应式网站的版式由布局视口宽度决定——手机上
 * viewport meta 仍按 width=device-width 出布局。修复为桌面模式同时改写视口
 * （document-start 脚本 + 页面开始 / 完成补注入），并补齐 UA 版本号取真实值、
 * 新标签继承、跨重启持久化。这里只测可单测的部分：解析、脚本、登记、设置应用、
 * 持久化编解码；真机上的版式变化（网站是否按 1280 出布局）需真机验证。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])


class Release0322DesktopTest {

    private class FakeDesktopUserAgentMetadataHost(
        var current: UserAgentMetadata,
        var formFactors: Boolean = false,
    ) : DesktopUserAgentMetadataHost {
        override fun isSupported(settings: android.webkit.WebSettings) = true
        override fun supportsFormFactors(settings: android.webkit.WebSettings) = formFactors
        override fun read(settings: android.webkit.WebSettings) = current
        override fun write(settings: android.webkit.WebSettings, metadata: UserAgentMetadata) { current = metadata }
    }

    // —— IdentityResolver ——

    @Test fun desktopModeResolvesToDesktopChromeUaAndViewport() {
        val id = IdentityResolver.resolve("example.com", IdentitySettings(desktopModeForCurrentTab = true))
        assertEquals(UserAgentPresetId.CHROME_DESKTOP, id.presetId)
        assertTrue(id.useDesktopViewport)
        assertNotNull(id.userAgent)
        assertTrue(id.userAgent!!.contains("Windows NT 10.0"))
        assertFalse(id.userAgent.contains("Mobile"))
        assertTrue(id.userAgent.contains("Chrome/131.0.0.0"))
    }

    @Test fun alwaysDesktopPolicyResolvesDesktopUaAndViewport() {
        val id = IdentityResolver.resolve(
            "example.com",
            IdentitySettings(desktopModeAlwaysForHost = true),
        )
        assertEquals(UserAgentPresetId.CHROME_DESKTOP, id.presetId)
        assertTrue(id.useDesktopViewport)
        assertTrue(id.userAgent!!.contains("Windows NT 10.0"))
    }

    @Test fun normalModeKeepsSystemUaAndNoDesktopViewport() {
        val id = IdentityResolver.resolve("example.com", IdentitySettings())
        assertNull(id.userAgent)
        assertFalse(id.useDesktopViewport)
        assertEquals(UserAgentPresetId.DEFAULT, id.presetId)
    }

    @Test fun siteRuleWinsOverTabDesktopMode() {
        val rule = SiteIdentityRule("*.example.com", UserAgentPresetId.SAFARI_MAC)
        val id = IdentityResolver.resolve("www.example.com", IdentitySettings(siteRules = listOf(rule)))
        assertEquals(UserAgentPresetId.SAFARI_MAC, id.presetId)
        assertTrue(id.useDesktopViewport)
        assertTrue(id.userAgent!!.contains("Macintosh"))
    }

    @Test fun siteRuleForceDesktopViewportWithoutDesktopUa() {
        val rule = SiteIdentityRule("example.com", UserAgentPresetId.DEFAULT, forceDesktopViewport = true)
        val id = IdentityResolver.resolve("example.com", IdentitySettings(siteRules = listOf(rule)))
        assertTrue(id.useDesktopViewport)
        assertNull(id.userAgent)
    }

    @Test fun chromeMajorComesFromRealUserAgentNotHardcoded131() {
        val realUa = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/139.0.0.0 Mobile Safari/537.36"
        assertEquals("139", UserAgentPresets.chromeMajorFromUserAgent(realUa))
        val id = IdentityResolver.resolve(
            "example.com", IdentitySettings(desktopModeForCurrentTab = true), chromeMajor = "139",
        )
        assertTrue(id.userAgent!!.contains("Chrome/139.0.0.0"))
        assertFalse(id.userAgent.contains("Chrome/131."))
        assertNull(UserAgentPresets.chromeMajorFromUserAgent(null))
        assertNull(UserAgentPresets.chromeMajorFromUserAgent(""))
        assertNull(UserAgentPresets.chromeMajorFromUserAgent("Mozilla/5.0 (compatible; Bot/1.0)"))
    }

    // —— 视口改写脚本 ——

    @Test fun desktopViewportScriptRewritesViewportMetaToWide() {
        val js = DesktopModeApplier.desktopViewportScript()
        assertTrue(js.contains("width=1280"))
        assertTrue(js.contains("querySelectorAll('meta')"))
        assertTrue(js.contains("user-scalable=yes"))
        assertTrue(js.contains("maximum-scale=5"))
        assertTrue(js.contains("MutationObserver"))
        assertTrue(js.contains("setAttribute('content', TARGET)"))
        assertTrue(js.contains("window.top !== window"))
        assertFalse(js.contains("width=device-width"))
        assertTrue(DesktopModeApplier.desktopViewportScript(1920).contains("width=1920"))
        // 与常量同一来源：改了常量，脚本默认宽度跟着变
        assertTrue(js.contains("width=${UserAgentPresets.DESKTOP_VIEWPORT_WIDTH}"))
    }

    // —— document-start 登记 ——

    @Test fun viewportBinderBindsOnceAndUnbindsOnDesktopOff() {
        val host = FakeDesktopViewportHost()
        val binder = DesktopViewportBinder(host)
        val view = Any()
        assertTrue(binder.sync(view, true))
        assertTrue(binder.sync(view, true))
        assertEquals(1, host.binds.size)
        assertEquals(setOf("*"), host.binds.single().third)
        assertTrue(host.binds.single().second.contains("width=1280"))
        assertTrue(binder.isBound(view))
        assertEquals(1280, binder.boundWidth(view))
        assertFalse(binder.sync(view, false))
        assertFalse(binder.isBound(view))
        assertEquals(1, host.removed.size)
        assertEquals("handle-0", host.removed.single())
    }

    @Test fun viewportBinderDoesNothingWhenDocumentStartUnsupported() {
        val host = FakeDesktopViewportHost().apply { supported = false }
        val binder = DesktopViewportBinder(host)
        val view = Any()
        assertFalse(binder.sync(view, true))
        assertFalse(binder.isBound(view))
        assertTrue(host.binds.isEmpty())
        assertFalse(binder.sync(view, false))
    }

    @Test fun viewportBinderRebindsWhenWidthChanges() {
        val host = FakeDesktopViewportHost()
        val binder = DesktopViewportBinder(host)
        val view = Any()
        assertTrue(binder.sync(view, true, 1280))
        assertTrue(binder.sync(view, true, 1920))
        assertEquals(2, host.binds.size)
        assertEquals(1, host.removed.size)
        assertEquals(1920, binder.boundWidth(view))
        assertTrue(host.binds.last().second.contains("width=1920"))
    }

    // —— DesktopModeApplier.apply：UA 与 WebSettings ——

    private fun webViewWithDefaultUa(): Pair<WebView, String> {
        val view = WebView(RuntimeEnvironment.getApplication())
        return view to (view.settings.userAgentString ?: "")
    }

    @Test fun applyDesktopSetsDesktopUaAndBindsViewportScript() {
        val (view, defaultUa) = webViewWithDefaultUa()
        val host = FakeDesktopViewportHost()
        val binder = DesktopViewportBinder(host)
        val identity = IdentityResolver.resolve("example.com", IdentitySettings(desktopModeForCurrentTab = true))
        DesktopModeApplier.apply(view, identity, defaultUa, binder)
        assertEquals(identity.userAgent, view.settings.userAgentString)
        assertTrue(view.settings.useWideViewPort)
        assertTrue(view.settings.loadWithOverviewMode)
        assertTrue("页面缩放必须开启", view.settings.supportZoom())
        assertTrue("内置缩放控件必须开启（双指/±入口的基础）", view.settings.builtInZoomControls)
        assertTrue(binder.isBound(view))
        assertEquals(1, host.binds.size)
    }

    @Test fun applyNormalFallsBackToDefaultUaAndUnbindsViewportScript() {
        val (view, defaultUa) = webViewWithDefaultUa()
        val host = FakeDesktopViewportHost()
        val binder = DesktopViewportBinder(host)
        val desktop = IdentityResolver.resolve("example.com", IdentitySettings(desktopModeForCurrentTab = true))
        DesktopModeApplier.apply(view, desktop, defaultUa, binder)
        assertTrue(binder.isBound(view))
        val normal = IdentityResolver.resolve("example.com", IdentitySettings())
        DesktopModeApplier.apply(view, normal, defaultUa, binder)
        assertEquals(defaultUa, view.settings.userAgentString)
        assertFalse(view.settings.loadWithOverviewMode)
        assertFalse(binder.isBound(view))
        assertEquals(1, host.removed.size)
    }

    @Test fun applyWithRealHostDoesNotCrashWhenDocumentStartUnsupported() {
        val (view, defaultUa) = webViewWithDefaultUa()
        val identity = IdentityResolver.resolve("example.com", IdentitySettings(desktopModeForCurrentTab = true))
        DesktopModeApplier.apply(view, identity, defaultUa)
        assertEquals(identity.userAgent, view.settings.userAgentString)
        assertTrue(view.settings.loadWithOverviewMode)
    }


    @Test fun desktopUaClientHintsMatchDesktopAndRestoreDefaultsOnMobile() {
        val (view, defaultUa) = webViewWithDefaultUa()
        val initial = UserAgentMetadata.Builder().setMobile(true).setPlatform("Android").setPlatformVersion("15").build()
        val host = FakeDesktopUserAgentMetadataHost(initial)
        val binder = DesktopViewportBinder(FakeDesktopViewportHost())
        val desktop = IdentityResolver.resolve("example.com", IdentitySettings(desktopModeForCurrentTab = true))
        DesktopModeApplier.apply(view, desktop, defaultUa, binder, host)
        assertFalse(host.current.isMobile())
        assertEquals("Windows", host.current.platform)
        assertEquals("10.0.0", host.current.platformVersion)
        assertEquals(initial.formFactors, host.current.formFactors)
        assertEquals("15", initial.platformVersion)
        DesktopModeApplier.apply(view, IdentityResolver.resolve("example.com", IdentitySettings()), defaultUa, binder, host)
        assertEquals(initial, host.current)
    }

    @Test fun desktopUaClientHintsUseMacPlatformForMacPreset() {
        val (view, defaultUa) = webViewWithDefaultUa()
        val host = FakeDesktopUserAgentMetadataHost(UserAgentMetadata.Builder().setMobile(true).setPlatform("Android").build())
        val mac = IdentityResolver.resolve(
            "example.com",
            IdentitySettings(siteRules = listOf(SiteIdentityRule("example.com", UserAgentPresetId.SAFARI_MAC))),
        )
        DesktopModeApplier.apply(view, mac, defaultUa, DesktopViewportBinder(FakeDesktopViewportHost()), host)
        assertFalse(host.current.isMobile())
        assertEquals("macOS", host.current.platform)
        assertEquals("14.0.0", host.current.platformVersion)
    }


    @Test fun desktopViewportOnlyRuleDoesNotRewriteMobileClientHints() {
        val (view, defaultUa) = webViewWithDefaultUa()
        val initial = UserAgentMetadata.Builder().setMobile(true).setPlatform("Android").build()
        val host = FakeDesktopUserAgentMetadataHost(initial)
        val identity = IdentityResolver.resolve(
            "example.com",
            IdentitySettings(siteRules = listOf(SiteIdentityRule("example.com", UserAgentPresetId.DEFAULT, forceDesktopViewport = true))),
        )

        DesktopModeApplier.apply(view, identity, defaultUa, DesktopViewportBinder(FakeDesktopViewportHost()), host)

        assertTrue(host.current.isMobile())
        assertEquals("Android", host.current.platform)
    }


    @Test fun mobileUaAfterDesktopRestoresMobileHintsWithoutLosingBaseline() {
        val (view, defaultUa) = webViewWithDefaultUa()
        val initial = UserAgentMetadata.Builder().setMobile(true).setPlatform("Android").setPlatformVersion("15").build()
        val host = FakeDesktopUserAgentMetadataHost(initial)
        val binder = DesktopViewportBinder(FakeDesktopViewportHost())
        val desktop = IdentityResolver.resolve("example.com", IdentitySettings(desktopModeForCurrentTab = true))
        DesktopModeApplier.apply(view, desktop, defaultUa, binder, host)
        assertFalse(host.current.isMobile())

        DesktopModeApplier.apply(view, IdentityResolver.resolve("example.com", IdentitySettings()), defaultUa, binder, host)

        assertTrue(host.current.isMobile())
        assertEquals("Android", host.current.platform)
        assertEquals("15", host.current.platformVersion)
        assertEquals(initial.formFactors, host.current.formFactors)
    }

    // —— 持久化：电脑模式跨重启不丢失 ——

    @Test fun codecV4PersistsDesktopModeAndReadsV3WithoutIt() {
        val state = PersistedTabs(
            listOf(
                PersistedTab("a", "https://a.example/", "A", desktopMode = true),
                PersistedTab("b", "https://b.example/", "B"),
            ),
            0, 7L,
        )
        assertEquals(state, PersistedTabsCodec.decode(PersistedTabsCodec.encode(state)))
        val v3 = "v3\t0\t7\na\thttps://a.example/\tA\t0\t0\t"
        assertFalse(PersistedTabsCodec.decode(v3).tabs.single().desktopMode)
        val v4 = "v4\t0\t7\na\thttps://a.example/\tA\t0\t0\t\t1"
        assertTrue(PersistedTabsCodec.decode(v4).tabs.single().desktopMode)
        val v1 = PersistedTabsCodec.decode("v1\t0\na\thttps://a.example/\tA")
        assertFalse(v1.tabs.single().desktopMode)
    }

    @Test fun browserTabPersistsDesktopMode() {
        val tab = BrowserTab("t", "https://a.example/", "A", isIncognito = false)
        assertFalse(tab.toPersisted().desktopMode)
        tab.desktopMode = true
        assertTrue(tab.toPersisted().desktopMode)
    }
}