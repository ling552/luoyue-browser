package com.seleneling.browser

import android.content.Context
import android.graphics.Bitmap
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.seleneling.browser.contextmenu.HitBridge
import com.seleneling.browser.preview.LongPressPreview
import com.seleneling.browser.preview.PreviewDecoder
import com.seleneling.browser.script.InstalledScript
import com.seleneling.browser.script.RunAt
import com.seleneling.browser.script.UserScriptMeta
import com.seleneling.browser.settings.BrowserSettings
import com.seleneling.browser.tab.BrowserTab
import com.seleneling.browser.tab.NavCover
import com.seleneling.browser.translate.TranslateAccentColor
import com.seleneling.browser.translate.TranslateKeyStore
import com.seleneling.browser.translate.TranslateStore
import com.seleneling.browser.translate.TranslateTextStyle
import com.seleneling.browser.translate.WebPageTranslator
import com.seleneling.browser.ui.chrome.HandlePull
import com.seleneling.browser.ui.chrome.HandleZoneFrame
import com.seleneling.browser.ui.chrome.IslandGestures
import com.seleneling.browser.ui.chrome.IslandRect
import com.seleneling.browser.ui.scripts.scriptCorsHosts
import com.seleneling.browser.ui.settings.SettingsActions
import com.seleneling.browser.ui.settings.SettingsScreen
import com.seleneling.browser.ui.theme.LuoyueTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Release0313Test {
    @get:Rule val composeRule = createComposeRule()

    // 1. 网页翻译设置入口点击可达
    @Test fun settingsTranslateRowInvokesCallbackAndShowsSummary() {
        var clicked = false
        composeRule.setContent {
            LuoyueTheme(dark = false) {
                SettingsScreen(
                    settings = BrowserSettings(),
                    wallpaperName = "默认",
                    onWallpaper = false,
                    actions = SettingsActions(
                        onBack = {},
                        onOption = {},
                        onUpdate = {},
                        onWallpaper = {},
                        onScripts = {},
                        onTranslate = { clicked = true },
                        translateSummary = "DeepSeek",
                    ),
                )
            }
        }
        composeRule.onNodeWithText("DeepSeek").assertExists()
        composeRule.onNodeWithText("网页翻译").performScrollTo().performClick()
        assertTrue("点击设置页「网页翻译」必须触发回调", clicked)
    }

    // 2. 译文样式与强调色持久化 + 动态 CSS 覆盖浅色/深色/夜间模式
    @Test fun translateStyleAndAccentPersistAndBuildCss() {
        val ctx = RuntimeEnvironment.getApplication()
        val prefs = ctx.getSharedPreferences("tr_0313_test", Context.MODE_PRIVATE)
        prefs.edit().clear().apply()
        val ks = TranslateKeyStore(ctx.getSharedPreferences("tr_0313_keys", Context.MODE_PRIVATE))
        val store = TranslateStore(prefs, ks)
        store.setTextStyle(TranslateTextStyle.DASHED)
        store.setAccentColor(TranslateAccentColor.TEAL)
        val reloaded = TranslateStore(prefs, ks)
        assertEquals(TranslateTextStyle.DASHED, reloaded.current.textStyle)
        assertEquals(TranslateAccentColor.TEAL, reloaded.current.accentColor)

        val bgCss = WebPageTranslator.buildStyleCss(TranslateTextStyle.BACKGROUND, TranslateAccentColor.BLUE)
        assertTrue(bgCss.contains("background:"))
        assertTrue(bgCss.contains("prefers-color-scheme: dark"))
        assertTrue(bgCss.contains("html.ly-night"))

        val dashedCss = WebPageTranslator.buildStyleCss(TranslateTextStyle.DASHED, TranslateAccentColor.TEAL)
        assertTrue(dashedCss.contains("dashed"))

        val solidCss = WebPageTranslator.buildStyleCss(TranslateTextStyle.SOLID, TranslateAccentColor.AMBER)
        assertTrue(solidCss.contains("solid"))

        val dottedCss = WebPageTranslator.buildStyleCss(TranslateTextStyle.DOTTED, TranslateAccentColor.VIOLET)
        assertTrue(dottedCss.contains("dotted"))

        val barCss = WebPageTranslator.buildStyleCss(TranslateTextStyle.LEFT_BAR, TranslateAccentColor.CORAL)
        assertTrue(barCss.contains("border-left:"))

        val noneCss = WebPageTranslator.buildStyleCss(TranslateTextStyle.NONE, TranslateAccentColor.GREEN)
        assertFalse(noneCss.contains("border-left:"))
        assertFalse(noneCss.contains("dashed"))

        val script = WebPageTranslator.buildStartScript("tok", "bilingual", 1, TranslateTextStyle.DASHED, TranslateAccentColor.TEAL)
        assertTrue("启动脚本应支持动态 setStyle 更新样式而不重拉翻译", script.contains("setStyle"))
    }

    // 3. 单脚本跨域域名提取
    @Test fun perScriptCorsHostsExtractsUniqueNormalizedHosts() {
        val withCors = InstalledScript(
            id = "s1",
            source = "// ==UserScript==",
            meta = UserScriptMeta(
                name = "测试脚本",
                version = "1.0",
                description = "",
                matches = listOf("https://example.com/*"),
                runAt = RunAt.DOCUMENT_END,
                connects = listOf("api.example.com", "API.EXAMPLE.COM", "cdn.test.org", "  "),
            ),
            enabled = true,
            grantedHosts = setOf("api.example.com"),
        )
        val noCors = withCors.copy(id = "s2", meta = withCors.meta.copy(connects = emptyList()), grantedHosts = emptySet())
        assertEquals(listOf("api.example.com", "cdn.test.org"), scriptCorsHosts(withCors))
        assertTrue(scriptCorsHosts(noCors).isEmpty())
    }

    // 4. NavCover 漏回调兜底 + BrowserTab 延迟加载字段
    @Test fun navCoverUncoversOnFinishedOrFullProgressWhenUrlChanged() {
        val c = NavCover().beginLoad(now = 100L, fromUrl = "https://old.example.com/", targetUrl = "https://new.example.com/")
        assertTrue(c.covering)
        assertTrue(c.awaitingStart)
        // 旧文档自己的完成不揭开
        assertTrue(c.onPageFinished("https://old.example.com/").covering)
        // 0.3.20：新文档完成即使漏了 onPageStarted，首帧未提交时也不揭开（等 onPageCommitVisible）。
        // 0.3.21：等 visual-ready 再揭开；commit 只记数。
        assertTrue(c.onPageFinished("https://new.example.com/").covering)
        // 进度 100% 且地址切到新文档时，首帧未提交也不揭开
        assertTrue(c.onProgress(1f, "https://new.example.com/").covering)
        assertTrue(c.onProgress(0.8f, "https://new.example.com/").covering)
        // 视觉状态就绪后揭开
        assertFalse(c.onPageFinished("https://new.example.com/").onVisualStateReady().covering)

        val tab = BrowserTab(isIncognito = false)
        assertNull(tab.deferredLoadUrl)
        tab.deferredLoadUrl = "https://example.com/"
        assertEquals("https://example.com/", tab.deferredLoadUrl)
    }

    // 5 & 7. 把手区下拉刷新 72dp 门槛 + 松手才触发 + 拖回取消 + HitBridge 滚动祖先检测
    @Test fun handlePullRequires72dpAndReleaseWhileArmed() {
        val ctx = RuntimeEnvironment.getApplication()
        val d = ctx.resources.displayMetrics.density
        assertEquals(72f, IslandGestures.HANDLE_PULL_TRIGGER_DP, 0.01f)
        assertEquals(HandlePull.PENDING, IslandGestures.handlePull(0f, 40f * d, d))
        assertEquals(HandlePull.TRIGGER, IslandGestures.handlePull(0f, 72f * d, d))

        val frame = HandleZoneFrame(ctx)
        val child = View(ctx)
        frame.addView(child, FrameLayout.LayoutParams(400, 800))
        frame.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY))
        frame.layout(0, 0, 400, 800)
        frame.zone = IslandRect(0f, 0f, 400f, 44f * d)
        frame.canPull = { true }

        var pulls = 0
        frame.onPull = { pulls++ }

        fun send(action: Int, xDp: Float, yDp: Float) {
            val ev = MotionEvent.obtain(0L, 0L, action, xDp * d, yDp * d, 0)
            frame.dispatchTouchEvent(ev)
            ev.recycle()
        }

        // 下拉 80dp 但未松手前不触发；再拖回 10dp 松手则取消，不触发刷新
        send(MotionEvent.ACTION_DOWN, 100f, 10f)
        send(MotionEvent.ACTION_MOVE, 100f, 90f)
        assertEquals("未松手不应提前刷新", 0, pulls)
        send(MotionEvent.ACTION_MOVE, 100f, 20f)
        send(MotionEvent.ACTION_UP, 100f, 20f)
        assertEquals("拖回门槛以内松手应取消刷新", 0, pulls)

        // 下拉 80dp 并直接松手 → 触发 1 次刷新
        send(MotionEvent.ACTION_DOWN, 100f, 10f)
        send(MotionEvent.ACTION_MOVE, 100f, 90f)
        send(MotionEvent.ACTION_UP, 100f, 90f)
        assertEquals(1, pulls)

        // HitBridge 记录触点内嵌滚动容器状态
        val hb = HitBridge()
        assertTrue(hb.touchScrollAtTop)
        hb.reportTouchAtTop(false)
        assertFalse(hb.touchScrollAtTop)
        hb.onNavigation()
        assertTrue(hb.touchScrollAtTop)
    }

    // 6. 大图预览快速缩略 JS 与内存 LRU 缓存
    @Test fun previewThumbJsAndMemoryCacheWork() {
        val js = LongPressPreview.captureImgThumbJs("https://img.example.com/big.jpg", 480)
        assertTrue(js.contains("img.example.com") && js.contains("big.jpg"))
        assertTrue(js.contains("toDataURL('image/jpeg'"))

        PreviewDecoder.clearCache()
        val url = "https://img.example.com/cache-test.jpg"
        assertNull(PreviewDecoder.getCached(url))
        val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        PreviewDecoder.putCached(url, bmp, 12345L, "image/jpeg")
        val cached = PreviewDecoder.getCached(url)
        assertNotNull(cached)
        assertEquals(12345L, cached?.bytes)
        PreviewDecoder.clearCache()
        assertNull(PreviewDecoder.getCached(url))
    }

    // 7b. 回归：上一击在页面中部留下 touchScrollAtTop=false 后滑回顶部，再次下拉刷新不应被旧值卡死
    @Test fun staleTouchScrollAtTopDoesNotBlockPullAfterReturningToTop() {
        val ctx = RuntimeEnvironment.getApplication()
        val d = ctx.resources.displayMetrics.density
        val hb = HitBridge()
        // 模拟上一击在页面中部
        hb.reportTouchAtTop(false)
        assertFalse(hb.touchScrollAtTop)

        val frame = HandleZoneFrame(ctx)
        val child = View(ctx)
        // 模拟 WebView 的 onTouchListener：ACTION_DOWN 到达 child 时调用 bridge.onTouchDown 复位
        child.setOnTouchListener { _, ev ->
            if (ev.actionMasked == MotionEvent.ACTION_DOWN) hb.onTouchDown(ev.x, ev.y)
            false
        }
        frame.addView(child, FrameLayout.LayoutParams(400, 800))
        frame.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY))
        frame.layout(0, 0, 400, 800)
        frame.zone = IslandRect(0f, 0f, 400f, 44f * d)
        frame.canPullOnDown = { true } // 原生已回顶
        frame.canPull = { hb.touchScrollAtTop }

        var pulls = 0
        frame.onPull = { pulls++ }

        fun send(action: Int, xDp: Float, yDp: Float) {
            val ev = MotionEvent.obtain(0L, 0L, action, xDp * d, yDp * d, 0)
            frame.dispatchTouchEvent(ev)
            ev.recycle()
        }

        // ACTION_DOWN 时虽有上一击旧 false，但 canPullOnDown=true 启动 tracking，且 child 收到 DOWN 后复位 touchScrollAtTop=true
        send(MotionEvent.ACTION_DOWN, 100f, 10f)
        assertTrue(hb.touchScrollAtTop)
        send(MotionEvent.ACTION_MOVE, 100f, 90f)
        send(MotionEvent.ACTION_UP, 100f, 90f)
        assertEquals("滑回顶部后再次下拉应正常触发刷新", 1, pulls)

        // 若本击在 MOVE 前 JS 报告内嵌滚动容器不在顶部（false），则应取消下拉刷新
        send(MotionEvent.ACTION_DOWN, 100f, 10f)
        hb.reportTouchAtTop(false)
        send(MotionEvent.ACTION_MOVE, 100f, 90f)
        send(MotionEvent.ACTION_UP, 100f, 90f)
        assertEquals("内嵌容器未回顶不应触发刷新", 1, pulls)
    }
}
