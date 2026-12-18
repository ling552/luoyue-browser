package com.seleneling.browser

import android.content.ComponentCallbacks2
import com.seleneling.browser.crash.CrashLogStore
import com.seleneling.browser.crash.RenderProcessRecovery
import com.seleneling.browser.identity.DesktopModeApplier
import com.seleneling.browser.tab.TabMemoryPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 0.3.23 第 1 项：减少页面崩溃。
 *
 * 背景：v0.3.21 把静默重载改成挡页面的「页面已崩溃」提示，死多少全看见了；
 * v0.3.22 空白探针误判慢页面→自动重载→内存压力上升→死得更多，成循环；
 * 所有标签共用一个渲染进程，从无任何内存缓解措施。
 *
 * 本项只做 b/c/d（止住误判重载的空白探针收紧由第 3 项做，这里不碰 NavCover）：
 *  - 内存：largeHeap（清单）+ onTrimMemory 释放后台 WebView（级别判定见
 *    [TabMemoryPolicy]）+ 视口脚本只监听 head、缓存 meta 节点；
 *  - 提示去重与文案：同一标签 30 秒内重复死亡只提示一次；kill 与 crash 分开记，
 *    kill 不进真崩溃的循环窗口；同一页面累计第 2 次真崩溃起只显示恢复界面；
 *  - 诊断：渲染进程死亡事件持久记录（见 [CrashLogStore.recordRenderGone]）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class Release0323Test {
    private val now = 100_000L
    private fun tab(url: String = "https://a.test/page", current: Boolean = true) =
        RenderProcessRecovery.MatchedTab("t1", current, url, "A")

    @get:Rule
    val tmp = TemporaryFolder()

    // ---------- 提示节流：同一标签 30 秒内重复死亡只提示一次 ----------

    @Test fun notifyFirstDeath() {
        assertTrue(RenderProcessRecovery.shouldNotify(now, null))
    }

    @Test fun notifyThrottledWithinThirtySeconds() {
        assertFalse(RenderProcessRecovery.shouldNotify(now, now - 29_999L))
        assertTrue(RenderProcessRecovery.shouldNotify(now, now - 30_000L))
        assertTrue(RenderProcessRecovery.shouldNotify(now, now - 60_000L))
    }

    @Test fun decidePassesNotifyThrough() {
        val throttled = RenderProcessRecovery.decide(tab(), now = now, lastCrashAtMs = null, didCrash = true, lastNotifiedAtMs = now - 1_000L)
        assertFalse("30 秒内已提示过，不再重复 Toast", throttled.notify)
        assertTrue("节流只影响提示，自动重载本身不受影响", throttled.autoReload)
        val fresh = RenderProcessRecovery.decide(tab(), now = now, lastCrashAtMs = null, didCrash = true, lastNotifiedAtMs = null)
        assertTrue(fresh.notify)
    }

    // ---------- kill 与 crash 分开计数 ----------

    @Test fun killDoesNotStartCrashLoopWindow() {
        // 被杀只记 lastRenderKillAt，不进 lastRenderCrashAt：调用方传给 plan 的
        // lastCrashAtMs 仍是 null，所以随后一次真崩溃照常自动重载。
        val d = RenderProcessRecovery.decide(tab(), now = now, lastCrashAtMs = null, didCrash = true)
        assertTrue("一次被杀不应剥夺下一次真崩溃的自动重载", d.autoReload)
        // 对照：上一次是真崩溃且在 8 秒窗口内，真崩溃不自动重载。
        val blocked = RenderProcessRecovery.decide(tab(), now = now, lastCrashAtMs = now - 1_000L, didCrash = true)
        assertFalse(blocked.autoReload)
    }

    @Test fun killedTabStillShowsRecoveryWithoutAutoReload() {
        val d = RenderProcessRecovery.decide(tab(), now = now, lastCrashAtMs = null, didCrash = false)
        assertFalse(d.autoReload)
        assertTrue(d.showRecovery)
        assertEquals("https://a.test/page", d.pendingUrl)
    }

    // ---------- 同一页面累计第 2 次真崩溃起只显示恢复界面 ----------

    @Test fun secondCrashOfSamePageDoesNotAutoReload() {
        val first = RenderProcessRecovery.plan("https://a.test/page", "A", now = now, didCrash = true, priorCrashCount = 0)
        assertTrue("同一页面第 1 次真崩溃自动重载", first.autoReload)
        val second = RenderProcessRecovery.plan("https://a.test/page", "A", now = now + 60_000L, didCrash = true, priorCrashCount = 1)
        assertFalse("累计第 2 次真崩溃（即使已过 8 秒窗口）只显示恢复界面", second.autoReload)
        assertTrue(second.showRecovery)
        val d = RenderProcessRecovery.decide(tab(), now = now, didCrash = true, priorCrashCount = 2)
        assertFalse(d.autoReload)
        assertTrue(d.showRecovery)
        assertEquals("https://a.test/page", d.pendingUrl)
    }

    @Test fun crashOnDifferentPageCountsFromZero() {
        // 换到别的页面后计数从 0 起：priorCrashCount 由调用方按页面地址重置。
        val d = RenderProcessRecovery.decide(tab(url = "https://b.test/other"), now = now, didCrash = true, priorCrashCount = 0)
        assertTrue(d.autoReload)
    }

    // ---------- 恢复界面文案分支 ----------

    @Test fun overlayCopyForRealCrash() {
        val copy = RenderProcessRecovery.overlayCopy(didCrash = true)
        assertEquals("页面已崩溃", copy.title)
        assertTrue(copy.subtitle.contains("渲染进程意外退出"))
        assertFalse("共享渲染进程，一死全死，不再写其他标签页不受影响", copy.subtitle.contains("其他标签页不受影响"))
    }

    @Test fun overlayCopyForSystemKill() {
        val copy = RenderProcessRecovery.overlayCopy(didCrash = false)
        assertEquals("页面已关闭", copy.title)
        assertEquals("系统为释放内存关闭了页面。", copy.subtitle)
        assertFalse(copy.subtitle.contains("其他标签页不受影响"))
    }

    // ---------- onTrimMemory：内存紧张才释放后台 WebView ----------

    @Test fun trimMemoryReleasesBackgroundWebViewsOnlyWhenTight() {
        assertFalse("RUNNING_MODERATE 只是后台多了点，不动", TabMemoryPolicy.shouldReleaseBackgroundWebViews(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE))
        assertTrue(TabMemoryPolicy.shouldReleaseBackgroundWebViews(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW))
        assertTrue(TabMemoryPolicy.shouldReleaseBackgroundWebViews(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL))
        assertTrue("退到后台也释放", TabMemoryPolicy.shouldReleaseBackgroundWebViews(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN))
        assertTrue(TabMemoryPolicy.shouldReleaseBackgroundWebViews(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND))
        assertTrue(TabMemoryPolicy.shouldReleaseBackgroundWebViews(ComponentCallbacks2.TRIM_MEMORY_MODERATE))
        assertTrue(TabMemoryPolicy.shouldReleaseBackgroundWebViews(ComponentCallbacks2.TRIM_MEMORY_COMPLETE))
    }

    // ---------- 诊断：渲染进程死亡事件持久记录 ----------

    @Test fun renderGoneLogRecordsCrashAndKill() {
        val store = CrashLogStore(tmp.newFolder("render-gone"))
        val crash = store.recordRenderGone(now = now, didCrash = true, host = "a.test", tabCount = 3, autoReload = true)
        val text = crash.readText()
        assertTrue(text.contains("渲染进程崩溃"))
        assertTrue(text.contains("a.test"))
        assertTrue(text.contains("标签数：3"))
        assertTrue(text.contains("自动重载：是"))

        val kill = store.recordRenderGone(now = now + 1_000L, didCrash = false, host = "b.test", tabCount = 5, autoReload = false)
        val killText = kill.readText()
        assertTrue(killText.contains("被系统杀掉"))
        assertTrue(killText.contains("标签数：5"))
        assertTrue(killText.contains("自动重载：否"))
        assertEquals(2, store.listRenderGone().size)
        assertTrue(store.latestRenderGoneText()!!.contains("被系统杀掉"))
    }

    @Test fun renderGoneLogKeepsLastTwentyAndSkipsHostInIncognito() {
        val store = CrashLogStore(tmp.newFolder("render-gone-keep"))
        repeat(22) { i ->
            store.recordRenderGone(now = now + i * 1_000L, didCrash = i % 2 == 0, host = "h$i.test", tabCount = 1, autoReload = false)
        }
        assertEquals(CrashLogStore.RENDER_GONE_KEEP, store.listRenderGone().size)

        val incognito = store.recordRenderGone(now = now + 100_000L, didCrash = false, host = "secret.test", tabCount = 1, autoReload = false, incognito = true)
        assertFalse("隐身标签不记主机名", incognito.readText().contains("secret.test"))
    }

    // ---------- 视口脚本：只监听 head，缓存全部 viewport 节点 ----------

    @Test fun desktopViewportScriptScopesObserversAndCachesAllViewportNodes() {
        val js = DesktopModeApplier.desktopViewportScript()
        assertTrue(js.contains("width=1280"))
        assertTrue(js.contains("MutationObserver"))
        assertTrue(js.contains("setAttribute('content', TARGET)"))
        assertFalse("不扫描整份文档", js.contains("document.querySelectorAll"))
        assertTrue("缓存全部声明而非只缓存第一个", js.contains("if (cachedMetas) return cachedMetas"))
        assertTrue("新增/重命名声明会使缓存失效", js.contains("records[i].attributeName === 'name'"))
        assertTrue("属性/子树观察只限 head", js.contains("headObserver.observe(head,"))
        assertTrue("根节点只监听 head 替换，不监听整页子树", js.contains("rootObserver.observe(document.documentElement, {childList:true})"))
        assertFalse(js.contains("observe(document.documentElement, {childList:true, subtree:true"))
        assertTrue("重复注入只重用当前文档实例", js.contains("window[key].apply(); return"))
    }
}
