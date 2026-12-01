package com.seleneling.browser

import com.seleneling.browser.settings.BrowserSettings
import com.seleneling.browser.settings.CapsuleAction
import com.seleneling.browser.settings.CapsuleGesture
import com.seleneling.browser.settings.IslandPosition
import com.seleneling.browser.settings.ToolbarChoice
import com.seleneling.browser.settings.ToolbarChoices
import com.seleneling.browser.settings.ToolbarPosition
import com.seleneling.browser.ui.chrome.ChromeCollapseController
import com.seleneling.browser.ui.chrome.IslandGesture
import com.seleneling.browser.ui.chrome.IslandGestures
import com.seleneling.browser.ui.chrome.IslandLayout
import com.seleneling.browser.ui.chrome.IslandRect
import com.seleneling.browser.ui.chrome.IslandText
import com.seleneling.browser.ui.chrome.capsuleDragEndKind
import com.seleneling.browser.ui.chrome.shouldPerformCapsuleAction
import com.seleneling.browser.settings.IslandStyle
import com.seleneling.browser.settings.IslandTuning
import com.seleneling.browser.settings.IslandHeights
import com.seleneling.browser.settings.IslandHeightPreset
import com.seleneling.browser.ui.chrome.HandlePull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.2.9 灵动工具栏：默认设置、挖孔布局、手势阈值、收起状态机。 */
class DynamicToolbarTest {
    // 1dp = 3px（xxhdpi），屏宽 393dp
    private val dp = 3f
    private val w = 393f * dp
    /** 居中挖孔：直径 26dp，上边 10dp。 */
    private val centerHole = IslandRect(w / 2 - 13 * dp, 10 * dp, w / 2 + 13 * dp, 36 * dp)
    /** 左上角挖孔。 */
    private val leftHole = IslandRect(20 * dp, 10 * dp, 46 * dp, 36 * dp)
    private val text = 80f * dp
    private val inset = 38f * dp
    private fun eq(expected: Float, actual: Float) = assertEquals(expected, actual, 0.5f)

    // —— 默认设置 / 数据驱动的工具栏选项 ——
    @Test fun toolbarDefaultsToTopWithDynamicToolbarOn() {
        val s = BrowserSettings()
        assertEquals(ToolbarPosition.TOP, s.toolbarPosition)
        assertTrue(s.dynamicToolbar)
        assertTrue(s.dynamicToolbarActive)
        // 方案 A：位置显示「顶部」，灵动工具栏是顶部下的开关
        assertEquals(ToolbarChoice.TOP, s.toolbarChoice)
        assertEquals(IslandPosition.FOLLOW_CAMERA, s.islandPosition)
        assertEquals(listOf("跟随摄像头", "偏左", "偏右"), IslandPosition.entries.map { it.label })
        assertEquals(IslandStyle.FOLLOW_THEME, s.islandStyle)
        assertEquals(listOf("跟随主题", "浅色", "深色"), IslandStyle.entries.map { it.label })
    }

    @Test fun planAModelMatchesDesign24() {
        assertEquals(listOf("顶部", "底部"), ToolbarChoices.OPTIONS.map { it.label })
        assertFalse(ToolbarChoices.dynamicIsOption)
        // 开关模型：选「顶部」不动灵动开关
        val off = BrowserSettings(dynamicToolbar = false)
        assertFalse(off.withToolbarChoice(ToolbarChoice.TOP).dynamicToolbarActive)
        assertTrue(BrowserSettings().withToolbarChoice(ToolbarChoice.BOTTOM).withToolbarChoice(ToolbarChoice.TOP).dynamicToolbarActive)
    }

    @Test fun toolbarChoiceRoundTrips() {
        val base = BrowserSettings()
        for (c in ToolbarChoices.OPTIONS) assertEquals(c, base.withToolbarChoice(c).toolbarChoice)
        val top = base.withToolbarChoice(ToolbarChoice.TOP)
        assertEquals(ToolbarPosition.TOP, top.toolbarPosition)
        assertTrue(top.dynamicToolbarActive) // 方案 A：开关默认开
        val bottom = base.withToolbarChoice(ToolbarChoice.BOTTOM)
        assertEquals(ToolbarPosition.BOTTOM, bottom.toolbarPosition)
        assertFalse(bottom.dynamicToolbarActive)
        // 方案 B 的 DYNAMIC 仍可用（数据驱动切回三选一）
        assertTrue(bottom.withToolbarChoice(ToolbarChoice.DYNAMIC).dynamicToolbarActive)
    }

    // —— 文字拆分与截断（零的规则） ——
    /** 假字宽：ASCII 每字 7px，CJK 每字 13px。 */
    private val measure: (String) -> Float = { t -> t.codePoints().toArray().sumOf { if (it >= 0x2E80) 13 else 7 }.toFloat() }

    @Test fun partsSplitHostAndPathOnly() {
        assertEquals(IslandText.Parts("github.com", "/openai/repo"), IslandText.parts("https://www.github.com/openai/repo?x=1#top"))
        assertEquals(IslandText.Parts("example.com", "/"), IslandText.parts("https://example.com"))
        assertEquals(IslandText.Parts("example.com", "/"), IslandText.parts("http://user@example.com:8080/?q=1"))
        assertEquals(IslandText.Parts("m.zhihu.com", "/question/1"), IslandText.parts("https://m.zhihu.com/question/1"))
        assertEquals(IslandText.Parts("", ""), IslandText.parts(""))
    }

    @Test fun partsDecodeIdnAndPercentPath() {
        // 例子.中国 的 punycode
        val p = IslandText.parts("https://www.xn--fsqu00a.xn--fiqs8s/%E6%96%87%E7%AB%A0/1")
        assertEquals("例子.中国", p.host)
        assertEquals("/文章/1", p.rest)
        // 非法百分号序列原样保留
        assertEquals("/a%ZZb", IslandText.parts("https://a.com/a%ZZb").rest)
    }

    @Test fun middleTruncateKeepsHeadAndTailWithTwoAsciiDots() {
        assertEquals("..", IslandText.ELLIPSIS)
        assertEquals("abcdef", IslandText.middleTruncate("abcdef", 100f, measure))
        // 最多 7 个字宽（49px）：3 头 + .. + 2 尾
        assertEquals("/op..ab", IslandText.middleTruncate("/openai/repo/ab", 49f, measure))
        val t = IslandText.middleTruncate("/very/long/path/that/goes/on", 70f, measure)
        assertTrue(t.length <= 10)
        assertTrue(t.startsWith("/ve") && t.endsWith("on") && ".." in t)
        assertFalse("…" in t)
        // 再窄也至少保留首尾各一个字符
        assertEquals("a..z", IslandText.middleTruncate("abcdefz", 1f, measure))
    }

    /** 省略号两边紧挨的字符都不是点，且整串没有三个连点。 */
    private fun assertNoDotNextToEllipsis(r: String, ctx: String = r) {
        val i = r.indexOf("..")
        assertTrue(ctx, i >= 0)
        assertFalse(ctx, "..." in r)
        if (i > 0) assertTrue(ctx, r[i - 1] != '.')
        if (i + 2 < r.length) assertTrue(ctx, r[i + 2] != '.')
    }

    @Test fun tailStartingWithDotKeepsOneMoreNonDotChar() {
        // 稿 122h2：不要 /op...md，要 /op..e.md
        assertEquals("/op..E.md", IslandText.middleTruncate("/openai/repo/README.md", 63f, measure))
        // 多留一个字超宽 → 头部少留一个来平衡，不溢出
        val r = IslandText.middleTruncate("/openai/repo/README.md", 56f, measure)
        assertEquals("/o..E.md", r)
        assertTrue(measure(r) <= 56f)
    }

    @Test fun headEndingWithDotStopsAtANonDotChar() {
        val r = IslandText.middleTruncate("ab.cdefghijxyz", 56f, measure)
        assertEquals("ab..xyz", r)
        assertNoDotNextToEllipsis(r)
        assertTrue(measure(r) <= 56f)
    }

    @Test fun bothEndsNextToDotsAreFixed() {
        val r = IslandText.middleTruncate("ab.cdefghij.yz", 56f, measure)
        assertEquals("ab..j.yz", r)
        assertTrue(measure(r) <= 56f)
        // 连续多个点也跳过
        assertNoDotNextToEllipsis(IslandText.middleTruncate("abc...defghij...xyz", 63f, measure))
    }

    @Test fun hostTruncationAlsoAvoidsDotsNextToEllipsis() {
        assertEquals("docs..e.com", IslandText.middleTruncate("docs.verylongsubdomain.example.com", 84f, measure))
        val hosts = listOf("docs.verylongsubdomain.example.com", "a.b.c.d.e.f.g.h.example.com", "verylongregistrablename.com.cn", "x.y.z.w.co.uk")
        val paths = listOf("/openai/repo/README.md", "/a.b.c.d.e.f/g.h", "/v1.2.3/.config/.env")
        for (strategy in IslandText.HostStrategy.entries) for (host in hosts) for (path in paths) for (seg in 40..200 step 3) {
            val f = IslandText.fit(IslandText.Parts(host, path), seg.toFloat(), measure, hostStrategy = strategy)
            val ctx = "$strategy $host $path $seg → $f"
            if (".." in f.left) assertNoDotNextToEllipsis(f.left, ctx)
            if (".." in f.right) assertNoDotNextToEllipsis(f.right, ctx)
        }
        for (s in listOf("docs.verylongsubdomain.example.com", "/v1.2.3/.config/.env", "a.b.c.d.e.f.g.h.i.j")) for (w in 28..200) {
            val r = IslandText.middleTruncate(s, w.toFloat(), measure)
            if (r == s) continue
            assertNoDotNextToEllipsis(r, "$s $w → $r")
            if (w >= 42) assertTrue("$s $w → $r", measure(r) <= w)
        }
    }

    @Test fun ellipsisIsAParameterWithAtLeastTwoDots() {
        assertEquals("/o...ab", IslandText.middleTruncate("/openai/repo/ab", 49f, measure, "..."))
        for (bad in listOf(".", "", "…", "-."))
            assertTrue(runCatching { IslandText.middleTruncate("abcdefghij", 10f, measure, bad) }.isFailure)
        assertEquals("/o...es", IslandText.fit(IslandText.Parts("x.com", "/openai/repository/issues"), 200f, measure, ellipsis = "...").right)
    }

    @Test fun fitShortHostLongPath() {
        val f = IslandText.fit(IslandText.Parts("x.com", "/openai/repository/issues"), 200f, measure)
        assertEquals("x.com", f.left)
        assertEquals(35f, f.leftWidth)
        // 右宽 ≤ 1.5 × 左宽 = 52.5px → 7 个字
        assertTrue(f.rightWidth <= 52.5f)
        assertEquals("/op..es", f.right)
        // 两段同宽 = max(左, 右)
        assertEquals(maxOf(f.leftWidth, f.rightWidth), f.segmentWidth)
    }

    @Test fun fitRightKeptWhenShorterThanRatio() {
        val f = IslandText.fit(IslandText.Parts("github.com", "/openai"), 200f, measure)
        assertEquals("/openai", f.right) // 49px < 1.5 × 70px
        assertEquals(70f, f.segmentWidth)
    }

    @Test fun fitLongHostIsTruncatedToMaxSegment() {
        val f = IslandText.fit(IslandText.Parts("very-long-subdomain.example-shop.com.cn", "/a"), 98f, measure)
        assertTrue(f.leftWidth <= 98f)
        assertTrue(f.left.startsWith("very") && f.left.endsWith(".cn") && f.left.count { it == '.' } >= 1)
        assertEquals("/a", f.right)
    }

    @Test fun fitEmptyPathShowsSlash() {
        val f = IslandText.fit(IslandText.parts("https://www.example.com/"), 200f, measure)
        assertEquals("example.com", f.left)
        assertEquals("/", f.right)
        assertEquals(f.leftWidth, f.segmentWidth)
    }

    @Test fun fitCjkIdnHost() {
        val f = IslandText.fit(IslandText.parts("https://xn--fsqu00a.xn--fiqs8s/%E6%96%87%E7%AB%A0%E5%88%97%E8%A1%A8/2026"), 200f, measure)
        assertEquals("例子.中国", f.left)
        assertEquals(59f, f.leftWidth) // 4 × 13 + 7
        assertTrue(f.rightWidth <= 1.5f * 59f)
        assertTrue(f.right.startsWith("/文") && f.right.endsWith("6"))
    }

    @Test fun rightLimitExcludesTheLockIcon() {
        // 定稿：右段最长 = 1.5 × 左段文字宽（不含锁）；锁只算进左段占宽
        val f = IslandText.fit(IslandText.Parts("example.com", "/articles/design-system/tokens"), 300f, measure, leadWidth = 20f)
        assertEquals(77f, f.leftWidth) // 11 × 7
        assertEquals(97f, f.leftContent)
        assertTrue(f.rightWidth <= 1.5f * 77f && f.rightWidth > 1.5f * 77f - 7f)
        assertTrue(f.right.startsWith("/art") && f.right.endsWith("kens") && ".." in f.right)
        assertEquals(maxOf(f.leftContent, f.rightWidth), f.segmentWidth)
    }

    @Test fun longHostMiddleDotIsDefault() {
        assertEquals(IslandText.HostStrategy.MIDDLE_DOT, IslandText.HOST_STRATEGY)
        val p = IslandText.Parts("docs.verylongsubdomain.example.com", "/guide")
        val f = IslandText.fit(p, 15 * 7f, measure) // 放得下 15 个字符
        assertEquals("docs.ve..le.com", f.left)
    }

    @Test fun longHostRegistrableDomainStrategy() {
        val p = IslandText.Parts("docs.verylongsubdomain.example.com", "/guide")
        val s = IslandText.HostStrategy.REGISTRABLE_DOMAIN
        assertEquals("example.com", IslandText.fit(p, 15 * 7f, measure, hostStrategy = s).left)
        // 仍放不下：再中间省略
        assertEquals("exa..om", IslandText.fit(p, 7 * 7f, measure, hostStrategy = s).left)
        // 放得下就不动
        assertEquals("docs.verylongsubdomain.example.com", IslandText.fit(p, 400f, measure, hostStrategy = s).left)
        // 布局函数也接受该参数
        val g = IslandLayout.compute(393 * dp, 30 * dp, emptyList(), IslandPosition.FOLLOW_CAMERA,
            IslandText.Parts("a.b.c.d.e.f.g.h.i.j.k.l.m.n.o.p.q.r.s.t.u.v.w.x.y.z.example.com", "/x"), measure, dp, s)
        assertEquals("example.com", g.leftLabel)
    }

    @Test fun registrableDomainRules() {
        assertEquals("example.com", IslandText.registrableDomain("a.b.example.com"))
        assertEquals("example.com.cn", IslandText.registrableDomain("www.news.example.com.cn"))
        assertEquals("bbc.co.uk", IslandText.registrableDomain("news.bbc.co.uk"))
        assertEquals("github.io", IslandText.registrableDomain("user.github.io")) // 不带公共后缀表，已知局限
        assertEquals("192.168.1.1", IslandText.registrableDomain("192.168.1.1"))
        assertEquals("localhost", IslandText.registrableDomain("localhost"))
        assertEquals("例子.中国", IslandText.registrableDomain("www.例子.中国"))
    }

    @Test fun availableWidthIsAParameter() {
        // 同一网址，有挖孔（每段窄）和无挖孔（每半宽）结果不同
        val p = IslandText.Parts("docs.very-long-example-company.com", "/guide")
        val narrow = IslandText.fit(p, 120f, measure, 20f)
        val wide = IslandText.fit(p, 260f, measure, 20f)
        assertTrue(narrow.left.contains('.') && narrow.leftContent <= 120f)
        assertEquals("docs.very-long-example-company.com", wide.left)
    }

    // —— 布局 ——
    private val gh = IslandText.Parts("github.com", "/openai/repo")
    private fun layout(holes: List<IslandRect>, pos: IslandPosition = IslandPosition.FOLLOW_CAMERA, topInset: Float = inset, parts: IslandText.Parts = gh) =
        IslandLayout.compute(w, topInset, holes, pos, parts, measure, dp)

    /** 摄像头完整落在胶囊的留空里。 */
    private fun assertCameraInGap(g: com.seleneling.browser.ui.chrome.IslandGeometry, h: IslandRect, ctx: String = "$g") {
        assertTrue(ctx, g.gapRect.left <= h.left + 0.5f && g.gapRect.right >= h.right - 0.5f)
    }
    private fun assertOnScreen(g: com.seleneling.browser.ui.chrome.IslandGeometry, ctx: String = "$g") {
        assertTrue(ctx, g.main.left >= -0.5f && g.main.right <= w + 0.5f)
    }

    /** 接近真机的字宽：每字 7dp（13sp 半粗约 7dp）。 */
    private val measureReal: (String) -> Float = { t -> t.codePoints().toArray().sumOf { if (it >= 0x2E80) 13 else 7 } * dp }
    private fun hole(cxDp: Float, d: Float = 20f) = IslandRect((cxDp - d / 2) * dp, 12 * dp, (cxDp + d / 2) * dp, (12 + d) * dp)

    @Test fun centeredHoleSitsInsideOneContinuousPill() {
        val g = layout(listOf(centerHole))
        // 一整条胶囊，摄像头在正中：中心对齐摄像头，空白 = 挖孔宽 + 两侧各 5dp
        eq(centerHole.centerX, g.main.centerX)
        eq(centerHole.width + 10 * dp, g.gap)
        assertCameraInGap(g, centerHole)
        assertTrue(g.symmetric)
        // 两半等宽，半宽 = max(锁 + 左文字, 右文字) + 两侧内边距
        eq(maxOf(g.text.leftWidth + IslandLayout.LOCK_DP * dp, g.text.rightWidth) + 2 * IslandLayout.PAD_DP * dp, g.leftWidth)
        eq(2 * g.leftWidth + g.gap, g.main.width)
        // 与摄像头同心，高度 = 标准 34dp（= 摄像头 26dp + 8dp，不低于最小值）
        eq(centerHole.centerY, g.main.centerY)
        eq(34 * dp, g.main.height)
    }

    @Test fun pillsStayInsideTheReservedTopBandAndOnScreen() {
        val longParts = IslandText.Parts("very-long-subdomain.example-shop.com.cn", "/a/very/long/path/indeed/index.html")
        val holesList = listOf(listOf(centerHole), listOf(leftHole), listOf(hole(96f)), listOf(hole(297f)), listOf(hole(372f)), emptyList())
        for (holes in holesList) for (parts in listOf(gh, longParts)) for (m in listOf(measure, measureReal)) {
            val topInset = if (holes.isEmpty()) 0f else inset
            val g = IslandLayout.compute(w, topInset, holes, IslandPosition.FOLLOW_CAMERA, parts, m, dp)
            val ctx = "$holes ${parts.host} → $g"
            assertTrue(ctx, g.main.bottom <= g.reserveBottom)
            assertOnScreen(g, ctx)
            holes.firstOrNull()?.let { assertCameraInGap(g, it, ctx) }
            eq(IslandLayout.reserve(w, topInset, holes, dp), g.reserveBottom)
        }
    }

    @Test fun noCutoutIsOnePillWithNoGapAndNoDivider() {
        val g = layout(emptyList(), topInset = 0f)
        eq(0f, g.gap)
        eq(g.leftHalf.right, g.rightHalf.left) // 两半直接相接，中间什么都没有
        eq(w / 2, g.main.centerX)
        eq(4 * dp, g.main.top)
        eq(34 * dp, g.main.height)
        eq((4 + 34 + IslandLayout.PAGE_GAP_DP) * dp, g.reserveBottom)
        assertEquals("github.com", g.leftLabel)
        assertEquals("/openai/repo", g.rightLabel)
        eq(2 * (g.text.segmentWidth + 2 * IslandLayout.PAD_DP * dp), g.main.width)
    }

    @Test fun offCenterHolesAreWrappedAtTheCameraCenter() {
        for (cx in listOf(96f, 297f, 60f, 340f)) {
            val h = hole(cx)
            val g = IslandLayout.compute(w, inset, listOf(h), IslandPosition.FOLLOW_CAMERA, gh, measureReal, dp)
            val ctx = "cx=$cx → $g"
            eq(h.centerX, g.gapRect.centerX) // 留空中心 = 挖孔中心
            eq(h.width + 10 * dp, g.gap)
            assertCameraInGap(g, h, ctx)
            assertOnScreen(g, ctx)
        }
    }

    @Test fun shortHostIsNeverTruncatedNearTheEdge() {
        val ex = IslandText.Parts("example.com", "/")
        for (h in listOf(hole(297f), hole(340f), hole(96f), hole(60f), leftHole, centerHole)) {
            val g = IslandLayout.compute(w, inset, listOf(h), IslandPosition.FOLLOW_CAMERA, ex, measureReal, dp)
            val label = if (g.lockOnLeft) g.leftLabel else g.rightLabel
            assertTrue("$h → $g", label.startsWith("example.com"))
            assertFalse("$h → $g", ".." in label)
        }
        // 偏右挖孔：域名在摄像头左边完整显示
        val right = IslandLayout.compute(w, inset, listOf(hole(297f)), IslandPosition.FOLLOW_CAMERA,
            IslandText.Parts("example.com", "/articles/design-system"), measureReal, dp)
        assertTrue(right.lockOnLeft)
        assertEquals("example.com", right.leftLabel)
    }

    @Test fun cornerHoleLeftSideIsJustACapAndTextGoesRight() {
        val g = IslandLayout.compute(w, inset, listOf(leftHole), IslandPosition.FOLLOW_CAMERA, gh, measureReal, dp)
        assertCameraInGap(g, leftHole)
        assertOnScreen(g)
        assertFalse(g.lockOnLeft)
        assertEquals("", g.leftLabel)
        assertTrue(g.rightLabel.startsWith("github.com"))
        assertTrue(g.leftWidth <= IslandLayout.CAP_DP * dp + 0.5f)
    }

    @Test fun leftAndRightModesAvoidTheCamera() {
        val left = layout(listOf(leftHole), IslandPosition.LEFT)
        eq(leftHole.right + 5 * dp, left.main.left)
        eq(12 * dp, layout(emptyList(), IslandPosition.LEFT, 0f).main.left)
        val rightHole = IslandRect(w - 46 * dp, 10 * dp, w - 20 * dp, 36 * dp)
        val right = layout(listOf(rightHole), IslandPosition.RIGHT)
        eq(rightHole.left - 5 * dp, right.main.right)
        eq(w - 12 * dp, layout(listOf(centerHole), IslandPosition.RIGHT).main.right)
    }

    // —— 精确位置微调 ——
    private fun tuned(holes: List<IslandRect>, t: IslandTuning, topInset: Float = inset) =
        IslandLayout.compute(w, topInset, holes, IslandPosition.FOLLOW_CAMERA, gh, measure, dp, tuning = t)

    @Test fun tuningDefaultsToAutoAndPersistsAsIntKeys() {
        val s = BrowserSettings()
        assertEquals(IslandTuning.AUTO, s.islandTuning)
        assertTrue(s.islandTuning.isAuto)
        assertNull(s.islandTuning.gap)
        assertFalse(IslandTuning(gap = 30).isAuto)
        assertFalse(IslandTuning(offsetX = -1).isAuto)
    }

    @Test fun offsetsMoveThePillAndTheReservedBand() {
        val auto = tuned(listOf(centerHole), IslandTuning.AUTO)
        val moved = tuned(listOf(centerHole), IslandTuning(offsetX = 3, offsetY = 2))
        eq(auto.main.centerX + 3 * dp, moved.main.centerX)
        eq(auto.main.top + 2 * dp, moved.main.top)
        eq(auto.reserveBottom + 2 * dp, moved.reserveBottom)
        eq(IslandLayout.reserve(w, inset, listOf(centerHole), dp, IslandTuning(offsetY = 2)), moved.reserveBottom)
        assertTrue(tuned(listOf(centerHole), IslandTuning(offsetY = -12)).main.top >= 0f)
        val far = tuned(listOf(centerHole), IslandTuning(offsetX = 80))
        assertTrue(far.main.right <= w + 0.5f)
    }

    @Test fun gapIsMeasuredFromTheDeviceCutoutOrUserValue() {
        // 自动留空 = 本机挖孔实测宽 + 两侧各 5dp，不是写死的数
        eq(centerHole.width + 10 * dp, IslandLayout.autoGap(w, listOf(centerHole), dp))
        eq(30 * dp, IslandLayout.autoGap(w, listOf(hole(196.5f, 20f)), dp))
        eq(42 * dp, IslandLayout.autoGap(w, listOf(hole(196.5f, 32f)), dp))
        eq(leftHole.width + 10 * dp, IslandLayout.autoGap(w, listOf(leftHole), dp)) // 角落挖孔同样包住
        eq(0f, IslandLayout.autoGap(w, emptyList(), dp))
        val wide = tuned(listOf(centerHole), IslandTuning(gap = 50))
        eq(50 * dp, wide.gap)
        eq(2 * wide.leftWidth + 50 * dp, wide.main.width)
        val noHole = tuned(emptyList(), IslandTuning(gap = 20), 0f)
        eq(20 * dp, noHole.gap)
        eq(0f, tuned(listOf(centerHole), IslandTuning(gap = 0)).gap)
    }

    @Test fun reserveIsAboutOneStatusBarHigh() {
        // 挖孔：胶囊高 34dp（标准），底 = 中心 23dp + 17dp = 40dp，再加 6dp（设计稿 39）= 46dp
        eq((40 + IslandLayout.PAGE_GAP_DP) * dp, IslandLayout.reserve(w, inset, listOf(centerHole), dp))
        // 0.3.1：识别到摄像头时网页顶边只跟胶囊走，不再被系统挖孔安全区抬高（否则改高度没反应）
        eq((40 + IslandLayout.PAGE_GAP_DP) * dp, IslandLayout.reserve(w, 60 * dp, listOf(centerHole), dp))
        // 没识别到摄像头时仍用系统 inset 兜底
        eq(60 * dp, IslandLayout.reserve(w, 60 * dp, emptyList(), dp))
    }

    @Test fun topCameraIgnoresBottomAndHugeCutouts() {
        val bottom = IslandRect(w / 2 - 20, 2000f, w / 2 + 20, 2040f)
        val huge = IslandRect(0f, 0f, w * 0.8f, 30 * dp)
        assertNull(IslandLayout.topCamera(w, listOf(bottom, huge), dp))
        assertEquals(centerHole, IslandLayout.topCamera(w, listOf(leftHole, centerHole), dp))
    }

    @Test fun wideNotchStillWrapsTheCamera() {
        val notch = IslandRect(w / 2 - 60 * dp, 0f, w / 2 + 60 * dp, 30 * dp)
        val g = IslandLayout.compute(w, 30 * dp, listOf(notch), IslandPosition.FOLLOW_CAMERA, gh, measure, dp)
        assertCameraInGap(g, notch)
        eq(38 * dp, g.main.height) // 刘海 30dp + 8dp，自动抬过标准 34dp
    }

    // —— 手势 ——
    private val t = IslandGestures.THRESHOLD_DP * dp

    @Test fun swipeRightIsBackSwipeLeftIsForward() {
        assertEquals(IslandGesture.BACK, IslandGestures.classify(t, 10f, t))
        assertEquals(IslandGesture.FORWARD, IslandGestures.classify(-t, -10f, t))
        assertEquals(IslandGesture.NONE, IslandGestures.classify(t - 1f, 0f, t))
        assertEquals(IslandGesture.NONE, IslandGestures.classify(-(t - 1f), 0f, t))
    }

    @Test fun pullDownRefreshesPast72dpWithin30Degrees() {
        assertEquals(IslandGesture.NONE, IslandGestures.classify(0f, 71f * dp, t))
        assertEquals(IslandGesture.REFRESH, IslandGestures.classify(0f, 72f * dp, t))
        assertEquals(IslandGesture.REFRESH, IslandGestures.classify(10f * dp, 80f * dp, t)) // 约 7°，夹角够小
        assertEquals(IslandGesture.NONE, IslandGestures.classify(60f * dp, 80f * dp, t)) // 约 37°，太斜
        assertEquals(IslandGesture.NONE, IslandGestures.classify(0f, -3 * t, t)) // 上滑不做事
    }

    @Test fun capsulePullRefreshNeedsPageAtTop() {
        // 0.3.20：页面不在顶部时胶囊下拉不刷新、在顶部时刷新；横滑后退 / 前进不受影响
        assertFalse(shouldPerformCapsuleAction(CapsuleAction.REFRESH) { false })
        assertTrue(shouldPerformCapsuleAction(CapsuleAction.REFRESH) { true })
        assertTrue(shouldPerformCapsuleAction(CapsuleAction.BACK) { false })
        assertTrue(shouldPerformCapsuleAction(CapsuleAction.FORWARD) { false })
    }

    @Test fun capsuleFastSwipeUpDoesNothing() {
        // 0.3.21：胶囊上快速上滑（大负 dy）→ 无动作，绝不走刷新
        assertNull(capsuleDragEndKind(0f to -300f * dp, t, true, dp))
        assertNull(capsuleDragEndKind(10f * dp to -80f * dp, t, true, dp))
        // 以水平为主、只带一点上漂的横滑仍是后退 / 前进（不被上滑门误杀）
        assertEquals(CapsuleGesture.RIGHT, capsuleDragEndKind(t * 1.5f to -10f, t, true, dp))
        assertEquals(CapsuleGesture.LEFT, capsuleDragEndKind(-t * 1.5f to -10f, t, true, dp))
        // 下拉刷新与横滑本身不受影响
        assertEquals(CapsuleGesture.DOWN, capsuleDragEndKind(0f to 80f * dp, t, true, dp))
        assertEquals(CapsuleGesture.RIGHT, capsuleDragEndKind(t * 1.5f to 0f, t, true, dp))
    }

    @Test fun pullFromSystemZoneIsLeftToSystem() {
        assertEquals(IslandGesture.NONE, IslandGestures.classify(0f, 3 * t, t, pullAllowed = false))
        // 横滑不受影响
        assertEquals(IslandGesture.BACK, IslandGestures.classify(t, 0f, t, pullAllowed = false))
    }

    @Test fun dominantAxisWins() {
        // 0.3.5：左右滑还需夹角 < 30°；1.5/1.4 ≈ 43°，不再算后退
        assertEquals(IslandGesture.NONE, IslandGestures.classify(t * 1.5f, t * 1.4f, t))
        // 夹角约 17° 且达到阈值 → 后退
        assertEquals(IslandGesture.BACK, IslandGestures.classify(t * 1.5f, t * 0.4f, t))
        // 竖向更大但夹角 > 30° → 不展开
        assertEquals(IslandGesture.NONE, IslandGestures.classify(t * 1.1f, t * 1.5f, t))
    }

    @Test fun dragFeedbackIsDampedAndClamped() {
        val (x1, y1) = IslandGestures.feedback(100f, -50f, 48f)
        eq(30f, x1); eq(0f, y1)
        val (x2, y2) = IslandGestures.feedback(-500f, 500f, 48f)
        eq(-48f, x2); eq(36f, y2)
    }

    // —— 收起状态机 ——
    private var now = 1_000L
    private fun controller() = ChromeCollapseController(thresholdPx = 100f, cooldownMs = 300L, clock = { now })

    @Test fun islandModeCollapsesImmediatelyAndOnlyExpandsOnTap() {
        val c = controller()
        c.islandMode = true
        assertTrue(c.collapsed)
        now += 400
        c.onScroll(-500, atTop = true, atBottom = false) // 滚到顶也不展开
        assertTrue(c.collapsed)
        c.expand()
        assertFalse(c.collapsed)
    }

    @Test fun islandExpandedRecollapsesOnScrollEitherDirection() {
        val c = controller()
        c.islandMode = true
        c.expand()
        now += 400
        c.onScroll(-60, false, false)
        assertFalse(c.collapsed)
        c.onScroll(60, false, false)
        assertTrue(c.collapsed)
    }

    @Test fun islandRecollapsesWhenReEnabledAndOnPageStart() {
        val c = controller()
        c.islandMode = true
        c.enabled = false // 打开菜单 / 编辑
        assertFalse(c.collapsed)
        c.enabled = false
        c.enabled = true
        assertTrue(c.collapsed)
        c.enabled = true // 重复设置（每次重组）不会改变状态
        c.expand()
        c.enabled = true
        assertFalse(c.collapsed)
        c.reset()
        assertTrue(c.collapsed)
    }

    @Test fun leavingIslandModeExpandsAndNormalResetExpands() {
        val c = controller()
        c.islandMode = true
        c.islandMode = false
        assertFalse(c.collapsed)
        c.collapse()
        c.reset()
        assertFalse(c.collapsed)
    }

    // ---- 0.3.0：胶囊高度（设计稿 29）、把手区与系统下拉区（设计稿 28） ----

    @Test fun defaultHeightIsStandard34AndPresetsApply() {
        val (_, plain) = IslandLayout.vertical(null, dp)
        assertEquals(34f * dp, plain, 0.01f)
        for ((h, expect) in listOf(30 to 30f, 34 to 34f, 38 to 38f, 28 to 28f, 44 to 44f)) {
            assertEquals(expect * dp, IslandLayout.vertical(null, dp, IslandTuning(height = h)).second, 0.01f)
        }
    }

    @Test fun heightNeverBelowCameraPlus8AndStaysConcentric() {
        // 26dp 挖孔：紧凑 30 → 自动抬到 34
        val (_, h30) = IslandLayout.vertical(centerHole, dp, IslandTuning(height = 30))
        assertEquals(34f * dp, h30, 0.01f)
        val (top, h) = IslandLayout.vertical(centerHole, dp, IslandTuning(height = 44))
        assertEquals(44f * dp, h, 0.01f)
        assertEquals(centerHole.centerY, top + h / 2f, 0.01f)
        assertEquals(34, IslandLayout.cameraMinHeightDp(w, listOf(centerHole), dp))
        assertEquals(0, IslandLayout.cameraMinHeightDp(w, emptyList(), dp))
        assertEquals(38, IslandLayout.effectiveHeightDp(w, listOf(centerHole), dp, IslandTuning(height = 38)))
    }

    @Test fun reserveFollowsHeight() {
        val r1 = IslandLayout.reserve(w, 0f, emptyList(), dp)
        val r2 = IslandLayout.reserve(w, 0f, emptyList(), dp, IslandTuning(height = 44))
        assertEquals(10f * dp, r2 - r1, 0.01f)
    }

    @Test fun heightPresetsAndFont() {
        assertEquals(IslandHeightPreset.STANDARD, IslandHeights.presetOf(null))
        assertEquals(IslandHeightPreset.COMPACT, IslandHeights.presetOf(30))
        assertEquals(IslandHeightPreset.LOOSE, IslandHeights.presetOf(38))
        assertEquals(IslandHeightPreset.CUSTOM, IslandHeights.presetOf(41))
        assertEquals(28..44, IslandTuning.HEIGHT_RANGE)
        assertEquals(12, IslandHeights.fontSp(31f))
        assertEquals(13, IslandHeights.fontSp(32f))
        assertEquals("标准 34 dp", IslandHeights.label(null))
        assertEquals("自定义 41 dp", IslandHeights.label(41))
        assertEquals(36f, IslandHeights.effective(30, 28f), 0.01f)
    }

    @Test fun heightDraftClampedAndCountsAsCustom() {
        val d = com.seleneling.browser.settings.IslandTuningDraft(IslandTuning.AUTO)
        d.update { it.copy(height = 200) }
        assertEquals(44, d.value.height)
        d.update { it.copy(height = 1) }
        assertEquals(28, d.value.height)
        assertFalse(d.value.isAuto)
        d.restoreAuto()
        assertNull(d.value.height)
        d.update { it.copy(offsetY = 99) }
        assertEquals(40, d.value.offsetY)
    }

    @Test fun systemZoneIsAtLeast24dp() {
        assertEquals(24f * dp, IslandGestures.systemZoneBottom(0f, dp), 0.01f)
        assertEquals(40f * dp, IslandGestures.systemZoneBottom(40f * dp, dp), 0.01f)
        val zone = IslandGestures.systemZoneBottom(0f, dp)
        assertFalse(IslandGestures.pullAllowedFrom(10f * dp, zone))
        assertTrue(IslandGestures.pullAllowedFrom(30f * dp, zone))
    }

    @Test fun hitAreaDoesNotExtendBelowPill() {
        val pill = IslandRect(100f, 30f, 400f, 130f)
        val hit = IslandGestures.hitRect(pill, dp)
        assertEquals(pill.top, hit.top, 0.01f)
        assertEquals(pill.bottom, hit.bottom, 0.01f)
        assertEquals(pill.left - IslandGestures.HIT_SIDE_DP * dp, hit.left, 0.01f)
    }

    @Test fun handleZoneIs44dpBelowPillWithCenteredBar() {
        val pill = IslandRect(100f, 30f, 400f, 130f)
        val z = IslandGestures.handleZone(pill, dp)
        assertEquals(pill.bottom, z.top, 0.01f)
        assertEquals(pill.bottom + 44f * dp, z.bottom, 0.01f)
        // 胶囊整体下移到系统区以下之前，把手区的上沿不进入系统下拉区
        val z2 = IslandGestures.handleZone(pill, dp, systemZoneBottomPx = pill.bottom + 10f)
        assertEquals(pill.bottom + 10f, z2.top, 0.01f)
        val bar = IslandGestures.handleBar(pill, dp)
        assertEquals(pill.centerX, bar.centerX, 0.01f)
        assertEquals(40f * dp, bar.width, 0.01f)
        assertEquals(4f * dp, bar.height, 0.01f)
        assertTrue(bar.top > pill.bottom && bar.bottom < z.bottom)
    }

    @Test fun handlePullOnlyForVerticalDownDrag() {
        assertEquals(HandlePull.PENDING, IslandGestures.handlePull(0f, 5f * dp, dp))
        assertEquals(HandlePull.PENDING, IslandGestures.handlePull(2f * dp, 16f * dp, dp))
        assertEquals(HandlePull.TRIGGER, IslandGestures.handlePull(2f * dp, 72f * dp, dp))
        assertEquals(HandlePull.REJECT, IslandGestures.handlePull(12f * dp, 2f * dp, dp)) // 横滑交给网页
        assertEquals(HandlePull.REJECT, IslandGestures.handlePull(0f, -9f * dp, dp)) // 上滑交给网页
        assertEquals(HandlePull.PENDING, IslandGestures.handlePull(3f * dp, 3f * dp, dp)) // 点按抖动，不决定
        assertEquals(HandlePull.REJECT, IslandGestures.handlePull(14f * dp, 18f * dp, dp)) // 太斜
    }
}
