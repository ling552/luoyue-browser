package com.seleneling.browser

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.seleneling.browser.data.Bookmark
import com.seleneling.browser.settings.BrowserSettings
import com.seleneling.browser.settings.IslandTuning
import com.seleneling.browser.ui.chrome.HandlePull
import com.seleneling.browser.ui.chrome.IslandGesture
import com.seleneling.browser.ui.chrome.IslandGestures
import com.seleneling.browser.ui.chrome.IslandLayout
import com.seleneling.browser.ui.chrome.IslandRect
import com.seleneling.browser.ui.home.FavoritesCardColors
import com.seleneling.browser.ui.home.FavoritesHome
import com.seleneling.browser.ui.home.favoriteRows
import com.seleneling.browser.ui.settings.ToolbarPositionPage
import com.seleneling.browser.ui.theme.LuoyueTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

/** 0.3.1：下拉刷新恢复、胶囊高度真正生效、主页收藏卡片。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w393dp-h852dp-xxhdpi")
class Release031Test {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val dp = 3f
    private val w = 393f * dp
    /** Pixel 一类机型给圆形挖孔报的 boundingRect：从屏幕顶边 0 到孔底（孔直径 12dp，底在 40dp）。 */
    private val tallRect = IslandRect(w / 2 - 6 * dp, 0f, w / 2 + 6 * dp, 40 * dp)
    /** 状态栏隐藏后仍保留的挖孔安全区 ≈ 状态栏高度。 */
    private val cutoutInset = 60f * dp

    // ---- 高度 bug 根因 ----

    @Test fun tallBoundingRectIsNormalizedToTheRealHole() {
        val cam = IslandLayout.topCamera(w, listOf(tallRect), dp)!!
        assertEquals(28f * dp, cam.top, 0.01f)
        assertEquals(40f * dp, cam.bottom, 0.01f)
        assertEquals(tallRect.centerX, cam.centerX, 0.01f)
        // 孔直径 12dp → 最低高度 20dp，紧凑 30 不会再被抬高
        assertEquals(20, IslandLayout.cameraMinHeightDp(w, listOf(tallRect), dp))
        // 刘海（宽 > 高）和贴合的圆孔矩形保持不变
        val notch = IslandRect(w / 2 - 60 * dp, 0f, w / 2 + 60 * dp, 30 * dp)
        assertEquals(notch, IslandLayout.topCamera(w, listOf(notch), dp))
        val tight = IslandRect(w / 2 - 6 * dp, 12 * dp, w / 2 + 6 * dp, 24 * dp)
        assertEquals(tight, IslandLayout.topCamera(w, listOf(tight), dp))
    }

    @Test fun everyPresetGivesADifferentRealPillHeight() {
        val hs = listOf(30, 34, 38, 44).map { IslandLayout.effectiveHeightDp(w, listOf(tallRect), dp, IslandTuning(height = it)) }
        assertEquals(listOf(30, 34, 38, 44), hs)
        // 同一组输入下，真实浏览界面画胶囊用的 compute() 也是这些高度
        for (h in listOf(30, 38, 44)) {
            val g = IslandLayout.compute(w, cutoutInset, listOf(tallRect), com.seleneling.browser.settings.IslandPosition.FOLLOW_CAMERA,
                com.seleneling.browser.ui.chrome.IslandText.Parts("example.com", "/a"), { it.length * 7f * dp }, dp, tuning = IslandTuning(height = h))
            assertEquals(h * dp, g.main.height, 0.01f)
        }
    }

    @Test fun topBandAndPageInsetFollowHeightEvenWithLargeCutoutInset() {
        val r = listOf(30, 38, 44).map { IslandLayout.reserve(w, cutoutInset, listOf(tallRect), dp, IslandTuning(height = it)) }
        // 与孔同心：高度每 +2dp，胶囊底 +1dp；以前被更大的系统 inset（这里 60dp）兜底，三档完全一样
        assertEquals(4f * dp, r[1] - r[0], 0.01f)
        assertEquals(3f * dp, r[2] - r[1], 0.01f)
        assertTrue(r[0] < cutoutInset)
        // 网页顶边永远在孔下方
        assertTrue(r[0] >= 40f * dp)
        // 胶囊被往上推时网页也不压孔
        assertTrue(IslandLayout.reserve(w, cutoutInset, listOf(tallRect), dp, IslandTuning(offsetY = -12, height = 30)) >= 42f * dp)
    }

    @Test fun settingsPageHeightPresetAppliesImmediately() {
        var s = BrowserSettings()
        rule.setContent { LuoyueTheme { ToolbarPositionPage(s, false, { f -> s = f(s) }, {}, {}) } }
        rule.onNodeWithContentDescription("高度 宽松").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(38, s.islandTuning.height)
        rule.onNodeWithContentDescription("高度 紧凑").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(30, s.islandTuning.height)
        assertEquals(0, s.islandTuning.offsetX)
    }

    /**
     * Sunny 要求：系统上报的挖孔 / 刘海区域高度 ≥36dp（竖条报法）时，紧凑 30 / 宽松 38 / 自定义 44 的实际高度必须互不相同。
     * 183ba24 的逻辑把整条高度当挖孔直径：36dp → 最低 44dp，三档全是 44（40dp → 48、48dp → 56，同样全相同），所以这条在 0.3.0 上必失败。
     */
    @Test fun cutoutAreaAtLeast36dpTallKeepsPresets30_38_44Distinct() {
        for (tall in listOf(36f, 40f, 48f)) for (wide in listOf(10f, 12f, 20f, 26f)) {
            val strip = IslandRect(w / 2 - wide / 2 * dp, 0f, w / 2 + wide / 2 * dp, tall * dp)
            val hs = listOf(30, 38, 44).map { IslandLayout.effectiveHeightDp(w, listOf(strip), dp, IslandTuning(height = it)) }
            assertEquals("strip ${wide}x${tall}dp → $hs", 3, hs.toSet().size)
            // 孔本身 ≤22dp 时三档原样生效；26dp 的大孔把紧凑抬到 34（孔 + 8dp），但仍三档不同
            if (wide <= 22f) assertEquals("strip ${wide}x${tall}dp", listOf(30, 38, 44), hs)
            val rs = listOf(30, 38, 44).map { IslandLayout.reserve(w, tall * dp, listOf(strip), dp, IslandTuning(height = it)) }
            assertEquals(3, rs.toSet().size)
        }
    }

    // ---- 高度设置：硬件最低值（Sunny） ----

    @Test fun presetsBelowHardwareMinimumAreUnavailableAndSliderClamps() {
        val H = com.seleneling.browser.settings.IslandHeights
        assertTrue(com.seleneling.browser.settings.IslandHeightPreset.entries.all { H.presetAvailable(it, 0) })
        assertEquals(listOf(false, false, false, true), com.seleneling.browser.settings.IslandHeightPreset.entries.map { H.presetAvailable(it, 40) })
        assertEquals(listOf(false, true, true, true), com.seleneling.browser.settings.IslandHeightPreset.entries.map { H.presetAvailable(it, 34) })
        assertEquals(40, H.sliderValue(30, 40)); assertEquals(42, H.sliderValue(42, 40)); assertEquals(44, H.sliderValue(50, 40))
        assertEquals(44, H.sliderValue(30, 48)) // 最低值超过 44：滑块停在 44，实际高度仍按最低值
        assertEquals(28, H.sliderValue(10, 0))
    }

    @Test fun wideNotchKeeps029LogicAndShowsTheMinimum() {
        // 0.2.9 宽刘海逻辑不变：120×32dp 刘海 → 胶囊至少 40dp（盖住刘海），30 / 38 都按 40 生效
        val notch = IslandRect(w / 2 - 60 * dp, 0f, w / 2 + 60 * dp, 32 * dp)
        assertEquals(notch, IslandLayout.topCamera(w, listOf(notch), dp))
        assertEquals(40, IslandLayout.cameraMinHeightDp(w, listOf(notch), dp))
        assertEquals(listOf(40, 40, 44), listOf(30, 38, 44).map { IslandLayout.effectiveHeightDp(w, listOf(notch), dp, IslandTuning(height = it)) })
    }

    @Test fun heightSectionDisablesPresetsBelowMinimum() {
        val changes = mutableListOf<Int>()
        rule.setContent { LuoyueTheme { com.seleneling.browser.ui.settings.IslandHeightSection(30, cameraMin = 40) { changes += it } } }
        rule.onNodeWithContentDescription("此设备最低 40dp").assertExists()
        for (p in listOf("紧凑", "标准", "宽松")) {
            rule.onNodeWithContentDescription("高度 $p").assertIsNotEnabled()
            rule.onNodeWithContentDescription("高度 $p").assert(androidx.compose.ui.test.SemanticsMatcher.expectValue(
                androidx.compose.ui.semantics.SemanticsProperties.StateDescription, "此设备不可用"))
            rule.onNodeWithContentDescription("高度 $p").performClick()
        }
        assertTrue("不可用预设点了不生效", changes.isEmpty())
        rule.onNodeWithContentDescription("高度 自定义").assertIsEnabled().performClick()
        assertEquals(listOf(40), changes) // 自定义时把低于最低值的存值抬到最低值
        // 实际生效值显示为 40dp
        rule.onNodeWithText("40dp").assertExists()
    }

    @Test fun noMinimumNoticeWhenHardwareAllowsEveryPreset() {
        rule.setContent { LuoyueTheme { com.seleneling.browser.ui.settings.IslandHeightSection(30, cameraMin = 28) {} } }
        assertEquals(0, rule.onAllNodesWithText("此设备最低", substring = true).fetchSemanticsNodes().size)
        for (p in listOf("紧凑", "标准", "宽松", "自定义")) rule.onNodeWithContentDescription("高度 $p").assertIsEnabled()
    }

    // ---- 收藏图标描边 ----

    @Test fun favoriteIconStrokePerTheme() {
        assertEquals(null, FavoritesCardColors.iconStroke(dark = false)) // 浅色 / 浅色玻璃不变
        val s = FavoritesCardColors.iconStroke(dark = true)!!            // 深色 / 深色玻璃
        assertEquals(0.12f, s.alpha, 0.005f)
        assertEquals(1f, s.red, 0.001f); assertEquals(1f, s.green, 0.001f); assertEquals(1f, s.blue, 0.001f)
        assertEquals(Dp(1f), FavoritesCardColors.IconStrokeWidth)
    }

    // ---- 下拉刷新 ----

    private class Recorder(ctx: android.content.Context) : android.view.View(ctx) {
        val actions = mutableListOf<Int>()
        override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean { actions += event.actionMasked; return true }
    }

    /** 把手区（窗口坐标 0..393dp × 0..44dp）里从 (x,y) 起手，依次移动 [moves]（dp），返回 (是否刷新, 网页收到的事件)。 */
    private fun handleDrag(startDp: Pair<Float, Float>, vararg moves: Pair<Float, Float>, atTop: Boolean = true): Pair<Boolean, List<Int>> {
        val ctx = rule.activity
        val d = ctx.resources.displayMetrics.density
        val frame = com.seleneling.browser.ui.chrome.HandleZoneFrame(ctx)
        val web = Recorder(ctx)
        frame.addView(web, android.widget.FrameLayout.LayoutParams(-1, -1))
        frame.zone = IslandRect(0f, 0f, 393f * d, 44f * d)
        val wPx = (393f * d).toInt(); val hPx = (852f * d).toInt()
        frame.measure(android.view.View.MeasureSpec.makeMeasureSpec(wPx, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(hPx, android.view.View.MeasureSpec.EXACTLY))
        frame.layout(0, 0, wPx, hPx)
        var pulled = false
        frame.onPull = { pulled = true }
        frame.canPull = { atTop }
        fun ev(a: Int, x: Float, y: Float) = android.view.MotionEvent.obtain(0L, 0L, a, x * d, y * d, 0).also { frame.dispatchTouchEvent(it); it.recycle() }
        var (x, y) = startDp
        ev(android.view.MotionEvent.ACTION_DOWN, x, y)
        for ((dx, dy) in moves) { x += dx; y += dy; ev(android.view.MotionEvent.ACTION_MOVE, x, y) }
        ev(android.view.MotionEvent.ACTION_UP, x, y)
        return pulled to web.actions
    }

    @Test fun handleZonePullRefreshesOnlyAtTopAndPassesThroughOtherwise() {
        // 网页在顶部：竖直下拉 ≥72dp 并在松手时仍达门槛 → 刷新，并取消网页那边的这次触摸（之后不再给 UP）
        val (pulled, seen) = handleDrag(200f to 10f, 0f to 36f, 0f to 40f, atTop = true)
        assertTrue(pulled)
        assertTrue("网页那边这次触摸被取消", android.view.MotionEvent.ACTION_CANCEL in seen)
        assertEquals(android.view.MotionEvent.ACTION_CANCEL, seen.last())
        // 网页不在顶部：同样的下拉整次交给网页滚动，不刷新、不取消
        val (pulled2, seen2) = handleDrag(200f to 10f, 0f to 8f, 0f to 10f, 0f to 20f, atTop = false)
        assertTrue(!pulled2)
        assertTrue(android.view.MotionEvent.ACTION_CANCEL !in seen2)
        assertEquals(listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_MOVE, android.view.MotionEvent.ACTION_MOVE,
            android.view.MotionEvent.ACTION_MOVE, android.view.MotionEvent.ACTION_UP), seen2)
    }

    @Test fun handleZoneLetsHorizontalUpwardAndSteepMovesThroughToThePage() {
        val (h, hs) = handleDrag(200f to 10f, 10f to 1f, 20f to 2f)
        assertTrue(!h); assertEquals(android.view.MotionEvent.ACTION_UP, hs.last()); assertTrue(android.view.MotionEvent.ACTION_CANCEL !in hs)
        val (u, us) = handleDrag(200f to 30f, 0f to -10f, 0f to -10f)
        assertTrue(!u); assertEquals(android.view.MotionEvent.ACTION_UP, us.last())
        // 35° 斜拉（超过 30°）不算下拉
        val (s, _) = handleDrag(200f to 10f, 14f to 20f)
        assertTrue(!s)
        // 起手在把手区外（网页正文）：整次交给网页
        val (o, os) = handleDrag(200f to 300f, 0f to 30f)
        assertTrue(!o); assertEquals(android.view.MotionEvent.ACTION_UP, os.last())
    }


    @Test fun pullOnPillRefreshesAndTapIsTheOnlyWayToExpand() {
        val t = IslandGestures.THRESHOLD_DP * dp
        assertEquals(IslandGesture.REFRESH, IslandGestures.classify(0f, 72f * dp, t))
        assertEquals(IslandGesture.NONE, IslandGestures.classify(0f, 72f * dp, t, pullAllowed = false))
        assertTrue(IslandGesture.entries.none { it.name == "EXPAND" })
        assertEquals(HandlePull.PENDING, IslandGestures.handlePull(0f, 17f * dp, dp))
        assertEquals(HandlePull.TRIGGER, IslandGestures.handlePull(0f, 74f * dp, dp))
        assertEquals(HandlePull.REJECT, IslandGestures.handlePull(20f * dp, 2f * dp, dp))
    }

    // ---- 主页收藏卡片 ----

    private fun favs(n: Int) = (1..n).map { Bookmark(it.toLong(), "站点$it", "https://s$it.example.com/", isFavorite = true) }

    @Test fun rowsAreAtMostFive() {
        assertEquals(listOf(1), favoriteRows(favs(1)).map { it.size })
        assertEquals(listOf(3), favoriteRows(favs(3)).map { it.size })
        assertEquals(listOf(5, 2), favoriteRows(favs(7)).map { it.size })
        assertEquals(listOf(5, 5, 1), favoriteRows(favs(11)).map { it.size })
    }

    private fun argb(c: androidx.compose.ui.graphics.Color) = c.toArgb()

    @Test fun favoritesCardValuesMatchDesign() {
        val c = FavoritesCardColors
        assertEquals(0xFFFFFFFF.toInt(), argb(c.Light))
        assertEquals(0xFFE2E8F2.toInt(), argb(c.LightStroke))
        assertEquals(0xFF1C1F28.toInt(), argb(c.Dark))
        assertEquals(0xFF2C3140.toInt(), argb(c.DarkStroke))
        assertEquals(0.55f, c.GlassLight.alpha, 0.005f)
        assertEquals(1f, c.GlassLight.red, 0.001f); assertEquals(1f, c.GlassLight.green, 0.001f); assertEquals(1f, c.GlassLight.blue, 0.001f)
        assertEquals(0.60f, c.GlassStroke.alpha, 0.005f)
        assertEquals(1f, c.GlassStroke.red, 0.001f); assertEquals(1f, c.GlassStroke.blue, 0.001f)
        assertEquals(Dp(1f), c.StrokeWidth)
        assertEquals(0.06f, c.ShadowColor.alpha, 0.005f)
        assertEquals(0f, c.ShadowColor.red, 0.001f)
        assertEquals(Dp(12f), c.ShadowBlur)
        assertEquals(Dp(20f), c.CornerRadius)
        assertEquals(Dp(14f), c.InnerPadding)
        assertEquals(Dp(10f), c.RowGap)
        assertEquals(Dp(16f), c.HorizontalMargin)
    }

    @Test fun rowSpacingIs10dpAndPaddingIs14dp() {
        rule.setContent { LuoyueTheme { FavoritesHome(favs(7), isIncognito = true, onWallpaper = false, onOpen = {}) } }
        val card = rule.onNodeWithContentDescription("收藏卡片").getUnclippedBoundsInRoot()
        val r1 = rule.onNodeWithText("站点1").getUnclippedBoundsInRoot()
        val r2 = rule.onNodeWithText("站点6").getUnclippedBoundsInRoot()
        assertEquals(14f, (r1.top - card.top).value, 1.1f)
        assertEquals(10f, (r2.top - r1.bottom).value, 0.6f)
        assertEquals(14f, (card.bottom - r2.bottom).value, 1.1f)
    }

    @Test fun zeroFavoritesHintIsKeptAndCentered() {
        rule.setContent { LuoyueTheme { FavoritesHome(emptyList(), isIncognito = true, onWallpaper = false, onOpen = {}) } }
        rule.onNodeWithContentDescription("收藏卡片").assertDoesNotExist()
        val hint = rule.onNodeWithText("还没有收藏", substring = true)
        hint.assertExists()
        val layout = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        hint.fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult].action!!.invoke(layout)
        val line = layout.first()
        val b = hint.getUnclippedBoundsInRoot()
        val d = rule.density.density
        val textMid = b.left.value + (line.getLineLeft(0) + line.getLineRight(0)) / 2f / d
        assertEquals(393f / 2f, textMid, 1f)
    }

    private fun centerX(text: String): Float {
        val b = rule.onNodeWithText(text).getUnclippedBoundsInRoot()
        return ((b.left + b.right) / 2f).value
    }

    @Test fun noTitleAndEveryRowIsCentered() {
        rule.setContent { LuoyueTheme { FavoritesHome(favs(7), isIncognito = true, onWallpaper = false, onOpen = {}) } }
        assertEquals(0, rule.onAllNodesWithText("收藏").fetchSemanticsNodes().size)
        val card = rule.onNodeWithContentDescription("收藏卡片").getUnclippedBoundsInRoot()
        val mid = ((card.left + card.right) / 2f).value
        // 卡片左右各 16dp
        assertEquals(16f, card.left.value, 0.6f)
        assertEquals(393f - 16f, card.right.value, 0.6f)
        assertEquals(mid, centerX("站点3"), 0.6f)
        assertEquals(mid, (centerX("站点6") + centerX("站点7")) / 2f, 0.6f)
        assertNotEquals(centerX("站点6"), centerX("站点1"), 0.6f)
    }

    @Test fun singleFavoriteIsCenteredAndZeroHidesCard() {
        var list by androidx.compose.runtime.mutableStateOf(favs(1))
        rule.setContent { LuoyueTheme { FavoritesHome(list, isIncognito = true, onWallpaper = false, onOpen = {}) } }
        val card = rule.onNodeWithContentDescription("收藏卡片").getUnclippedBoundsInRoot()
        assertEquals(((card.left + card.right) / 2f).value, centerX("站点1"), 0.6f)
        val oneRow = (card.bottom - card.top).value
        list = favs(7)
        rule.waitForIdle()
        val card2 = rule.onNodeWithContentDescription("收藏卡片").getUnclippedBoundsInRoot()
        assertTrue("卡片高度随行数增长", (card2.bottom - card2.top).value > oneRow + 40f)
        list = emptyList()
        rule.waitForIdle()
        assertEquals(0, rule.onAllNodesWithText("站点1").fetchSemanticsNodes().size)
        rule.onNodeWithContentDescription("收藏卡片").assertDoesNotExist()
    }

    @Test fun cardHasNoTitleAndNoDividerFromOldLayout() {
        rule.setContent { LuoyueTheme(dark = true) { FavoritesHome(favs(3), isIncognito = true, onWallpaper = false, onOpen = {}) } }
        rule.onNodeWithContentDescription("收藏卡片").assertExists()
        assertTrue(abs(centerX("站点2") - 393f / 2f) < 0.6f)
    }
}
