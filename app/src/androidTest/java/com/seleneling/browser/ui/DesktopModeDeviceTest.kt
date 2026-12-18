package com.seleneling.browser.ui

import android.app.Activity
import android.content.Intent
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.ViewGroup
import android.webkit.WebView
import androidx.test.platform.app.InstrumentationRegistry
import com.seleneling.browser.MainActivity
import com.seleneling.browser.identity.DesktopModeApplier
import com.seleneling.browser.identity.IdentityResolver
import com.seleneling.browser.identity.IdentitySettings
import com.seleneling.browser.incognito.IncognitoSession
import com.seleneling.browser.privacy.HostBlocker
import com.seleneling.browser.ui.chrome.HandleZoneFrame
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** 真正的 Android WebView 回归；本地 HTML 夹具，无外网、账号或供应商请求。 */
class DesktopModeDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var activity: Activity
    private lateinit var view: WebView
    private lateinit var frame: HandleZoneFrame
    private var desktop = true
    private lateinit var defaultUa: String

    @Before fun setup() {
        val context = instrumentation.targetContext
        activity = instrumentation.startActivitySync(Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        instrumentation.runOnMainSync {
            frame = HandleZoneFrame(activity)
            view = createBrowserWebView(
                context = activity, isIncognito = false, session = IncognitoSession(),
                blocker = HostBlocker(emptySet()), protectionActive = { false },
                blockThirdPartyCookiesInIncognito = false, desktopViewportActive = { desktop },
                cb = WebCallbacks(onBlocked = {}, onProgress = {}, onTitle = {}, onThemeColor = {},
                    onNavigation = {}, onPageStart = {}, onPageFinished = { _, _ -> },
                    onDownload = {}, onScrollSettled = {}),
            )
            defaultUa = view.settings.userAgentString
            activity.setContentView(frame)
            frame.addView(view, ViewGroup.LayoutParams(-1, -1))
        }
        instrumentation.waitForIdleSync()
    }
    @After fun cleanup() {
        instrumentation.runOnMainSync {
            if (::view.isInitialized) { frame.removeView(view); view.destroy() }
            if (::activity.isInitialized) activity.finish()
        }
    }
    private fun evaluate(script: String): String {
        val latch = CountDownLatch(1)
        val result = AtomicReference<String>()
        instrumentation.runOnMainSync { view.evaluateJavascript(script) { result.set(it); latch.countDown() } }
        assertTrue("JavaScript callback timed out", latch.await(10, TimeUnit.SECONDS))
        return result.get()
    }
    private fun probe(): JSONObject = JSONObject(evaluate("""
        JSON.stringify({width:innerWidth, desktop:matchMedia('(min-width:1000px)').matches,
          columns:getComputedStyle(document.getElementById('layout')).gridTemplateColumns,
          scale:visualViewport.scale, mobile:/Mobile/.test(navigator.userAgent),
          metas:Array.from(document.querySelectorAll('meta')).filter(m=>(m.name||'').toLowerCase()==='viewport').map(m=>m.content)})
    """.trimIndent()).let { org.json.JSONTokener(it).nextValue() as String })
    private fun awaitProbe(message: String, condition: (JSONObject) -> Boolean): JSONObject {
        val end = SystemClock.uptimeMillis() + 20000
        var state = JSONObject()
        while (SystemClock.uptimeMillis() < end) {
            runCatching { probe() }.getOrNull()?.let { state = it; if (condition(it)) return it }
            SystemClock.sleep(100)
        }
        fail("$message: $state")
        return state
    }
    private fun load(enabled: Boolean) {
        desktop = enabled
        instrumentation.runOnMainSync {
            val identity = IdentityResolver.resolve("desktop-test.example", IdentitySettings(desktopModeForCurrentTab = enabled))
            DesktopModeApplier.apply(view, identity, defaultUa)
            view.loadDataWithBaseURL("https://desktop-test.example/", """
                <!doctype html><html><head>
                <meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no">
                <meta name="Viewport" content="width=device-width,initial-scale=1,user-scalable=no">
                <style>html,body{margin:0}#layout{display:grid;grid-template-columns:1fr;min-height:2000px}
                @media(min-width:1000px){#layout{grid-template-columns:1fr 1fr 1fr}}</style>
                </head><body><main id="layout"><div>One</div><div>Two</div><div>Three</div></main></body></html>
            """.trimIndent(), "text/html", "UTF-8", null)
        }
    }
    @Test fun desktopLayoutChangesAndMobileModeRestoresAfterReload() {
        load(true)
        val d = awaitProbe("Desktop media query did not activate") { it.optInt("width") >= 1200 && it.optBoolean("desktop") }
        assertFalse(d.getBoolean("mobile"))
        assertEquals(3, d.getString("columns").trim().split(Regex("\\s+")).size)
        assertEquals(2, d.getJSONArray("metas").length())
        assertTrue(d.getJSONArray("metas").getString(1).contains("user-scalable=yes"))
        evaluate("document.querySelector('meta[name=Viewport]').content='width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no'")
        awaitProbe("Late site viewport overwrote desktop mode") { it.getJSONArray("metas").getString(1).contains("width=1280") }
        load(false)
        val m = awaitProbe("Mobile mode did not restore") { it.optInt("width") in 200..999 && !it.optBoolean("desktop") }
        assertTrue(m.getBoolean("mobile"))
    }
    private fun pinch(expand: Boolean) {
        val bounds = FloatArray(4)
        instrumentation.runOnMainSync {
            val at = IntArray(2); frame.getLocationOnScreen(at)
            bounds[0] = at[0].toFloat(); bounds[1] = at[1].toFloat()
            bounds[2] = frame.width.toFloat(); bounds[3] = frame.height.toFloat()
        }
        val downTime = SystemClock.uptimeMillis()
        fun send(action: Int, count: Int, span: Float) {
            val props = Array(count) { i -> MotionEvent.PointerProperties().apply { id = i; toolType = MotionEvent.TOOL_TYPE_FINGER } }
            val coords = Array(count) { i -> MotionEvent.PointerCoords().apply {
                x = bounds[0] + bounds[2] * (0.5f + (if (i == 0) -span else span))
                y = bounds[1] + bounds[3] * 0.5f; pressure = 1f; size = 1f
            } }
            val e = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, count, props, coords,
                0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
            instrumentation.sendPointerSync(e); e.recycle(); SystemClock.sleep(25)
        }
        val start = if (expand) 0.12f else 0.40f
        val end = if (expand) 0.40f else 0.12f
        send(MotionEvent.ACTION_DOWN, 1, start)
        send(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 2, start)
        for (i in 1..16) send(MotionEvent.ACTION_MOVE, 2, start + (end - start) * i / 16f)
        send(MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 2, end)
        send(MotionEvent.ACTION_UP, 1, end)
    }
    @Test fun nativePinchZoomsInAndOutDespiteSiteZoomLock() {
        load(true)
        val before = awaitProbe("Desktop page was not ready") { it.optInt("width") >= 1200 }.getDouble("scale")
        SystemClock.sleep(500)
        pinch(true)
        val expanded = awaitProbe("Two fingers did not zoom in") { it.optDouble("scale") > before * 1.2 }.getDouble("scale")
        pinch(false)
        awaitProbe("Two fingers did not zoom out") { it.optDouble("scale") < expanded * 0.85 }
    }
}
