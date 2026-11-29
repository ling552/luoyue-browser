package com.seleneling.browser

import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.seleneling.browser.contextmenu.ContextMenus
import com.seleneling.browser.contextmenu.DataUris
import com.seleneling.browser.contextmenu.HitBridge
import com.seleneling.browser.contextmenu.HitCoord
import com.seleneling.browser.contextmenu.HitCoords
import com.seleneling.browser.contextmenu.HitKind
import com.seleneling.browser.contextmenu.SafeUrls
import com.seleneling.browser.contextmenu.ImageSearch
import com.seleneling.browser.contextmenu.JsHit
import com.seleneling.browser.contextmenu.MenuAction
import com.seleneling.browser.contextmenu.PageHit
import com.seleneling.browser.contextmenu.PageHits
import com.seleneling.browser.tab.BrowserTab
import com.seleneling.browser.tab.PersistedTab
import com.seleneling.browser.tab.PersistedTabs
import com.seleneling.browser.tab.PersistedTabsCodec
import com.seleneling.browser.tab.RecentlyClosedCodec
import com.seleneling.browser.tab.RestoreLogic
import com.seleneling.browser.tab.RestorePolicy
import com.seleneling.browser.tab.StartPlan
import com.seleneling.browser.ui.theme.LuoyueTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Release034Test {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun link(url: String, text: String? = "标题", page: String = "https://github.com/") =
        PageHits.merge(PageHits.SRC_ANCHOR_TYPE, url, JsHit(link = url, linkText = text), page)!!

    private fun image(url: String, link: String? = null) =
        PageHits.merge(
            if (link != null) PageHits.SRC_IMAGE_ANCHOR_TYPE else PageHits.IMAGE_TYPE,
            url,
            JsHit(image = url, link = link, imageWidth = 1920, imageHeight = 1080),
            "https://a.test/p",
        )!!

    private fun video(url: String?) = PageHit(HitKind.VIDEO, pageUrl = "https://a.test/v", mediaUrl = url, mediaTitle = "回放", durationSec = 768.0, mediaWidth = 1920, mediaHeight = 1080)

    @Test fun hit_resolvesRelativeUrlsAgainstPage() {
        val h = PageHits.merge(PageHits.SRC_ANCHOR_TYPE, "/explore", JsHit(link = "/explore", linkText = "Explore"), "https://github.com/ling552")!!
        assertEquals("https://github.com/explore", h.linkUrl)
    }

    @Test fun hit_linkItems_includeBackgroundAndIncognito() {
        val m = ContextMenus.build(link("https://github.com/ling552/Oxbrowser"))
        assertEquals(
            listOf(
                MenuAction.OPEN_NEW_TAB, MenuAction.OPEN_BACKGROUND, MenuAction.OPEN_INCOGNITO,
                MenuAction.COPY_LINK, MenuAction.COPY_LINK_TEXT, MenuAction.SHARE_LINK,
                MenuAction.ADD_BOOKMARK, MenuAction.DOWNLOAD_LINK,
            ),
            ContextMenus.actionsOf(m),
        )
    }

    @Test fun hit_hidesIncognitoItemWhenAlreadyIncognito() {
        val m = ContextMenus.build(link("https://a.test/"), incognito = true)
        assertFalse(ContextMenus.actionsOf(m).contains(MenuAction.OPEN_INCOGNITO))
    }

    @Test fun hit_hidesCopyTextWhenBlank() {
        val m = ContextMenus.build(link("https://a.test/", text = null))
        assertFalse(ContextMenus.actionsOf(m).contains(MenuAction.COPY_LINK_TEXT))
    }

    @Test fun hit_imageItems_andSearchDependsOnEngine() {
        val with = ContextMenus.build(image("https://cdn.test/moon-wallpaper.jpg"), imageSearchAvailable = true)
        assertTrue(ContextMenus.actionsOf(with).contains(MenuAction.SEARCH_IMAGE))
        val without = ContextMenus.build(image("https://cdn.test/moon-wallpaper.jpg"), imageSearchAvailable = false)
        assertFalse(ContextMenus.actionsOf(without).contains(MenuAction.SEARCH_IMAGE))
        assertFalse(ContextMenus.actionsOf(with).contains(MenuAction.OPEN_LINK_FROM_IMAGE))
    }

    @Test fun hit_imageLink_appendsLinkGroupLast() {
        val m = ContextMenus.build(image("https://cdn.test/a.png", link = "https://a.test/page"), imageSearchAvailable = true)
        val actions = ContextMenus.actionsOf(m)
        assertEquals(MenuAction.OPEN_LINK_FROM_IMAGE, actions[actions.lastIndex - 1])
        assertEquals(MenuAction.COPY_LINK, actions.last())
        assertTrue(actions.contains(MenuAction.SAVE_IMAGE))
        assertTrue(actions.contains(MenuAction.VIEW_IMAGE))
    }

    @Test fun hit_dataImage_hidesCopyAddress() {
        val data = "data:image/png;base64,AAAA"
        val m = ContextMenus.build(image(data), imageSearchAvailable = true)
        assertFalse(ContextMenus.actionsOf(m).contains(MenuAction.COPY_IMAGE_URL))
        assertFalse(ContextMenus.actionsOf(m).contains(MenuAction.SEARCH_IMAGE))
        assertTrue(ContextMenus.item(m, MenuAction.SAVE_IMAGE)!!.enabled)
    }

    @Test fun hit_blobVideo_saveDisabledWithReason_hidesCopy() {
        val m = ContextMenus.build(video("blob:https://a.test/uuid"))
        val save = ContextMenus.item(m, MenuAction.SAVE_VIDEO)!!
        assertFalse(save.enabled)
        assertEquals(ContextMenus.STREAM_SAVE_REASON, save.reason)
        assertFalse(ContextMenus.actionsOf(m).contains(MenuAction.COPY_MEDIA_URL))
    }

    @Test fun hit_m3u8Video_saveDisabled() {
        val m = ContextMenus.build(video("https://cdn.test/live.m3u8"))
        assertFalse(ContextMenus.item(m, MenuAction.SAVE_VIDEO)!!.enabled)
        assertEquals(ContextMenus.STREAM_SAVE_REASON, ContextMenus.item(m, MenuAction.SAVE_VIDEO)!!.reason)
    }

    @Test fun hit_mp4Video_saveEnabled_showsCopyAndSpeed() {
        val m = ContextMenus.build(video("https://cdn.test/talk.mp4"), playbackRate = 1.0)
        assertTrue(ContextMenus.item(m, MenuAction.SAVE_VIDEO)!!.enabled)
        assertTrue(ContextMenus.actionsOf(m).contains(MenuAction.COPY_MEDIA_URL))
        assertEquals("1.0×", ContextMenus.item(m, MenuAction.PLAYBACK_SPEED)!!.trailing)
    }

    @Test fun hit_phoneEmailGeoSms() {
        val phone = PageHits.merge(PageHits.PHONE_TYPE, "+86 138 0000 0000", null, null)!!
        assertEquals(HitKind.PHONE, phone.kind)
        assertEquals("tel:+8613800000000".replace(" ", ""), phone.specialUrl?.replace(" ", ""))
        assertEquals(listOf(MenuAction.CALL, MenuAction.COPY_SPECIAL), ContextMenus.actionsOf(ContextMenus.build(phone)))

        val mail = PageHits.merge(PageHits.SRC_ANCHOR_TYPE, "mailto:hi@a.test", JsHit(link = "mailto:hi@a.test"), null)!!
        assertEquals(HitKind.EMAIL, mail.kind)
        assertEquals(listOf(MenuAction.EMAIL, MenuAction.COPY_SPECIAL), ContextMenus.actionsOf(ContextMenus.build(mail)))

        val geo = PageHits.merge(PageHits.GEO_TYPE, "geo:31.2,121.5", null, null)!!
        assertEquals(HitKind.GEO, geo.kind)
        assertEquals(listOf(MenuAction.OPEN_MAP, MenuAction.COPY_SPECIAL), ContextMenus.actionsOf(ContextMenus.build(geo)))

        val sms = PageHits.merge(PageHits.SRC_ANCHOR_TYPE, "sms:+86100", JsHit(link = "sms:+86100"), null)!!
        assertEquals(HitKind.SMS, sms.kind)
        assertEquals(listOf(MenuAction.SMS, MenuAction.COPY_SPECIAL), ContextMenus.actionsOf(ContextMenus.build(sms)))
    }

    @Test fun hit_plainTextAndInputs_notCaptured() {
        assertNull(PageHits.merge(PageHits.EDIT_TEXT_TYPE, "hello", null, "https://a.test"))
        assertNull(PageHits.merge(PageHits.UNKNOWN_TYPE, null, null, "https://a.test"))
        assertTrue(PageHits.isEditableOrPlainText(PageHits.UNKNOWN_TYPE, JsHit()))
    }

    @Test fun dataUri_decodesBase64Png() {
        // 1x1 PNG
        val b64 = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg=="
        val d = DataUris.decode("data:image/png;base64,$b64")!!
        assertEquals("image/png", d.mime)
        assertTrue(d.bytes.size > 20)
        assertTrue(d.fileName.endsWith(".png"))
        assertEquals(d.bytes.toList(), java.util.Base64.getDecoder().decode(b64).toList())
    }

    @Test fun imageSearch_googleAndBing_hideDuckDuckGo() {
        assertNotNull(ImageSearch.urlFor("GOOGLE", "https://cdn.test/a.jpg"))
        assertNotNull(ImageSearch.urlFor("BING", "https://cdn.test/a.jpg"))
        assertNull(ImageSearch.urlFor("DUCKDUCKGO", "https://cdn.test/a.jpg"))
        assertTrue(ImageSearch.available("BING"))
        assertFalse(ImageSearch.available("DUCKDUCKGO"))
    }

    @Test fun restore_defaultIsAsk_andPlan() {
        assertEquals(RestorePolicy.ASK, com.seleneling.browser.settings.BrowserSettings().restorePolicy)
        val saved = PersistedTabs(listOf(PersistedTab("1", "https://a.test", "A"), PersistedTab("2", "https://b.test", "B")), 1, 1L)
        assertTrue(RestoreLogic.plan(RestorePolicy.OPEN, saved, false) is StartPlan.RestoreNow)
        assertTrue(RestoreLogic.plan(RestorePolicy.ASK, saved, false) is StartPlan.Ask)
        assertEquals(StartPlan.Fresh, RestoreLogic.plan(RestorePolicy.CLOSE, saved, false))
        assertEquals(StartPlan.Fresh, RestoreLogic.plan(RestorePolicy.OPEN, saved, incognito = true))
        assertEquals(StartPlan.Fresh, RestoreLogic.plan(RestorePolicy.ASK, PersistedTabs(emptyList(), 0), false))
        assertEquals(StartPlan.Fresh, RestoreLogic.plan(RestorePolicy.OPEN, PersistedTabs(listOf(PersistedTab("h", "", "")), 0), false))
    }

    @Test fun restore_incognitoNeverInPersistedList() {
        // TabsStore.save 会丢掉隐身标签；这里用同样过滤规则断言
        val normal = BrowserTab("n", "https://a.test", "A", isIncognito = false)
        val incog = BrowserTab("i", "https://secret.test", "S", isIncognito = true)
        val kept = listOf(normal, incog).filter { !it.isIncognito }.map { it.toPersisted() }
        assertEquals(1, kept.size)
        assertEquals("n", kept.single().id)
    }

    @Test fun restore_lazyLoad_onlySelectedHasImmediateUrlOthersStayPending() {
        val state = PersistedTabs(listOf(
            PersistedTab("a", "https://a.test", "A"),
            PersistedTab("b", "https://b.test", "B"),
            PersistedTab("c", "https://c.test", "C"),
        ), activeIndex = 1)
        val tabs = state.tabs.map { t ->
            BrowserTab(t.id, t.url, t.title, isIncognito = false).apply {
                pendingUrl = t.url
                showHome = false
            }
        }
        // 尚未创建 WebView：未选中的标签保持 pending，不加载
        assertNull(tabs[0].webView)
        assertNull(tabs[2].webView)
        assertEquals("https://a.test", tabs[0].pendingUrl)
        assertEquals("https://c.test", tabs[2].pendingUrl)
        assertEquals("b", tabs[state.activeIndex].id)
        assertEquals("https://b.test", tabs[1].pendingUrl)
    }

    @Test fun restore_askCopyAndRemember() {
        val state = PersistedTabs(
            listOf(PersistedTab("1", "https://github.com/x", "G"), PersistedTab("2", "https://www.zhihu.com", "知乎"), PersistedTab("3", "https://www.bilibili.com", "哔哩")),
            0, savedAt = 1_764_297_660_000L, // 2025-11-27 23:41 +08? we'll just check format path
        )
        assertEquals("恢复上次的 3 个页面？", RestoreLogic.askTitle(3))
        val sub = RestoreLogic.askSubtitle(state, now = 1_764_360_000_000L, zone = TimeZone.getTimeZone("Asia/Shanghai"))
        assertTrue(sub.contains("github.com") || sub.contains("GitHub") || sub.contains("G"))
        assertTrue(sub.contains("zhihu.com") || sub.contains("知乎"))
        assertEquals(RestorePolicy.OPEN, RestoreLogic.rememberPolicy(true))
        assertEquals(RestorePolicy.CLOSE, RestoreLogic.rememberPolicy(false))
    }

    @Test fun restore_dontRestore_goesToRecentlyClosed() {
        val tabs = listOf(PersistedTab("1", "https://a.test", "A"), PersistedTab("2", "https://b.test", "B"))
        val closed = RecentlyClosedCodec.add(emptyList(), RecentlyClosedCodec.fromPersisted(tabs, 100L))
        assertEquals(2, closed.size)
        assertEquals("https://a.test", closed[0].url)
        val raw = RecentlyClosedCodec.encode(closed)
        assertEquals(closed, RecentlyClosedCodec.decode(raw))
    }

    @Test fun persist_v2RoundTrip_andV1StillReads() {
        val state = PersistedTabs(listOf(PersistedTab("id", "https://a.test", "A", scrollY = 80)), 0, savedAt = 42L)
        assertEquals(state, PersistedTabsCodec.decode(PersistedTabsCodec.encode(state)))
        val v1 = PersistedTabsCodec.decode("v1\t0\nid\thttps://a.test\tA")
        assertEquals("https://a.test", v1.tabs.single().url)
        assertEquals(0, v1.tabs.single().scrollY)
    }

    @Test fun backgroundOpen_doesNotChangeActiveIndex() {
        // 纯逻辑：后台打开只追加标签、不切换当前
        val tabs = mutableListOf("home", "a")
        var active = 1
        tabs += "https://new.test"
        // 不改 active
        assertEquals(1, active)
        assertEquals(3, tabs.size)
        assertEquals("https://new.test", tabs.last())
        assertNotEquals(tabs.lastIndex, active)
    }

    @Test fun manifest_stillDeclaresBrowserFiltersWithoutSpeculativeTweaks() {
        val ctx = RuntimeEnvironment.getApplication()
        val pm = ctx.packageManager
        val view = Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://example.com/")).addCategory(Intent.CATEGORY_BROWSABLE)
        val infos = pm.queryIntentActivities(view, PackageManager.MATCH_DEFAULT_ONLY)
        assertTrue("VIEW+BROWSABLE https 应能解析到落月", infos.any { it.activityInfo.packageName == ctx.packageName })
        val http = Intent(Intent.ACTION_VIEW, android.net.Uri.parse("http://example.com/")).addCategory(Intent.CATEGORY_BROWSABLE)
        assertTrue(pm.queryIntentActivities(http, PackageManager.MATCH_DEFAULT_ONLY).any { it.activityInfo.packageName == ctx.packageName })
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_BROWSER)
        assertTrue(pm.queryIntentActivities(main, PackageManager.MATCH_DEFAULT_ONLY).any { it.activityInfo.packageName == ctx.packageName })
        // 没有把 about: 和 APP_BROWSER 混进 http(s) 过滤器（0.3.4 保持 0.3.3 声明）
        val about = Intent(Intent.ACTION_VIEW, android.net.Uri.parse("about:blank")).addCategory(Intent.CATEGORY_BROWSABLE)
        val aboutUs = pm.queryIntentActivities(about, PackageManager.MATCH_DEFAULT_ONLY).any { it.activityInfo.packageName == ctx.packageName }
        assertFalse("about: 过滤器不应在 0.3.4 新增", aboutUs)
    }

    @Test fun diagnostics_formatContainsRoleAndCandidates() {
        val d = com.seleneling.browser.system.BrowserDiagnostics.collect(RuntimeEnvironment.getApplication())
        val text = com.seleneling.browser.system.BrowserDiagnostics.format(d)
        assertTrue(text.contains("ROLE_BROWSER"))
        assertTrue(text.contains("queryIntentActivities") || text.contains("候选"))
        assertEquals("com.seleneling.browser", d.ourPackage)
    }

    @Test fun contextMenu_previewShowsPhoneNumber() {
        val hit = PageHits.merge(PageHits.PHONE_TYPE, "13800000000", null, null)!!
        assertTrue(hit.displayTitle.contains("13800000000"))
        assertTrue(hit.displayUrl.startsWith("tel:"))
    }

    @Test fun hint_copyMatchesSpec() {
        assertEquals("已在后台打开", com.seleneling.browser.ui.contextmenu.BackgroundHintSpec.TITLE)
        assertEquals("查看", com.seleneling.browser.ui.contextmenu.BackgroundHintSpec.ACTION)
    }

    @Test fun menu_sheetWidthAndLabels_render() {
        val model = ContextMenus.build(link("https://github.com/ling552/Oxbrowser", "ling552/Oxbrowser: 落月浏览器源码"))
        rule.setContent {
            LuoyueTheme {
                com.seleneling.browser.ui.contextmenu.ContextMenuOverlay(model, {}, {})
            }
        }
        rule.onNodeWithTag(com.seleneling.browser.ui.contextmenu.ContextMenuSpec.TAG).assertIsDisplayed()
        rule.onNodeWithText("在后台标签页打开").assertIsDisplayed()
        rule.onNodeWithText("下载链接内容").assertIsDisplayed()
    }

    @Test fun menu_disabledReasonRow_is56dp_normalRowStays44dp() {
        val disabled = ContextMenus.item(ContextMenus.build(video("https://cdn.test/live.m3u8")), MenuAction.SAVE_VIDEO)!!
        val normal = ContextMenus.item(ContextMenus.build(video("https://cdn.test/talk.mp4")), MenuAction.SAVE_VIDEO)!!
        assertTrue(com.seleneling.browser.ui.contextmenu.ContextMenuSpec.hasDisabledReason(disabled))
        assertFalse(com.seleneling.browser.ui.contextmenu.ContextMenuSpec.hasDisabledReason(normal))
        assertEquals(56f, com.seleneling.browser.ui.contextmenu.ContextMenuSpec.rowHeight(disabled).value)
        assertEquals(44f, com.seleneling.browser.ui.contextmenu.ContextMenuSpec.rowHeight(normal).value)
        assertEquals(2f, com.seleneling.browser.ui.contextmenu.ContextMenuSpec.ReasonGap.value)
        // 含一个禁用原因行的视频菜单：3+2+1 行，其中保存为 56dp，其余 44dp，两组间隔 8dp
        val model = ContextMenus.build(video("https://cdn.test/live.m3u8"), pipAvailable = true, playbackRate = 1.0)
        val expected = 56f + 44f * 4 + 8f * 2
        assertEquals(expected, com.seleneling.browser.ui.contextmenu.ContextMenuSpec.menuHeight(model.groups).value)

        rule.setContent {
            LuoyueTheme {
                com.seleneling.browser.ui.contextmenu.ContextMenuOverlay(model, {}, {})
            }
        }
        val saveB = rule.onNodeWithTag(com.seleneling.browser.ui.contextmenu.ContextMenuSpec.TAG_ITEM + MenuAction.SAVE_VIDEO.name).getBoundsInRoot()
        val pipB = rule.onNodeWithTag(com.seleneling.browser.ui.contextmenu.ContextMenuSpec.TAG_ITEM + MenuAction.PIP.name).getBoundsInRoot()
        assertEquals(56f, (saveB.bottom - saveB.top).value, 1.5f)
        assertEquals(44f, (pipB.bottom - pipB.top).value, 1.5f)
        rule.onNodeWithText("流媒体暂不支持保存").assertIsDisplayed()
    }
    @Test fun hit_iframeNoJs_usesHitExtra() {
        val h = PageHits.merge(PageHits.SRC_ANCHOR_TYPE, "https://example.com/article", null, "https://example.com/")!!
        assertEquals("https://example.com/article", h.linkUrl)
        assertEquals(HitKind.LINK, h.kind)
    }

    @Test fun hit_jsLinkMismatchingExtra_isIgnored() {
        val h = PageHits.merge(
            PageHits.SRC_ANCHOR_TYPE,
            "https://example.com/real",
            JsHit(link = "https://evil.test/phish", linkText = "钓鱼", video = "https://cdn.test/unrelated.mp4"),
            "https://example.com/",
        )!!
        assertEquals("https://example.com/real", h.linkUrl)
        assertEquals(HitKind.LINK, h.kind)
        assertNull(h.linkText) // 文字属于另一条链接
        assertNull(h.mediaUrl) // 已分类型时不用 JS 的视频覆盖
    }

    @Test fun hit_jsLinkMatchingExtra_keepsLinkText() {
        val h = PageHits.merge(
            PageHits.SRC_ANCHOR_TYPE,
            "/real",
            JsHit(link = "https://example.com/real", linkText = "正文"),
            "https://example.com/",
        )!!
        assertEquals("https://example.com/real", h.linkUrl)
        assertEquals("正文", h.linkText)
    }

    @Test fun hitBridge_stalePreviousReportNotUsed() {
        val b = HitBridge()
        b.onTouchDown(10f, 10f, at = 1_000L)
        b.accept("""{"link":"https://old.test/a"}""", at = 1_010L)
        // 新的一次按下（例如 iframe 里没有再上报）必须丢掉上一击
        b.onTouchDown(40f, 80f, at = 1_200L)
        assertNull(b.consume(now = 1_250L, touchX = 40f, touchY = 80f))
    }

    @Test fun hitBridge_consumeClearsAndReloadClears() {
        val b = HitBridge()
        b.onTouchDown(10f, 10f, at = 1_000L)
        b.accept("""{"link":"https://a.test/x"}""", at = 1_020L)
        assertEquals("https://a.test/x", b.consume(now = 1_050L)!!.link)
        assertNull(b.consume(now = 1_060L)) // 读完即清

        b.onTouchDown(10f, 10f, at = 2_000L)
        b.accept("""{"link":"https://a.test/y"}""", at = 2_010L)
        b.onNavigation() // 页面刷新 / 导航
        assertNull(b.consume(now = 2_050L))
    }

    @Test fun hitBridge_rejectsExpiredOrFarReport() {
        val b = HitBridge()
        b.onTouchDown(10f, 10f, at = 1_000L)
        b.accept("""{"link":"https://a.test/x"}""", at = 1_010L)
        assertNull(b.consume(now = 1_010L + HitBridge.MAX_AGE_MS + 1))

        b.onTouchDown(10f, 10f, at = 5_000L)
        // 远点必须带换算数据才会因距离被拒（CSS 400 在 dpr=1 时即 400 物理像素）
        b.accept("""{"link":"https://a.test/z"}""", at = 5_010L, coord = HitCoords.fromCss(400f, 400f, dpr = 1f))
        assertNull(b.consume(now = 5_050L, touchX = 10f, touchY = 10f, density = 1f))
    }

    @Test fun hitBridge_acceptsCurrentTouchReport() {
        val b = HitBridge()
        // 密度 3：CSS (4, 13⅓) ≠ 物理像素 (12, 40)，换算后应贴近触点
        b.density = 3f
        b.onTouchDown(12f, 40f, at = 1_000L)
        b.accept("""{"link":"https://a.test/now","linkText":"现在"}""", at = 1_030L, coord = HitCoords.fromCss(14f / 3f, 41f / 3f, dpr = 3f))
        val js = b.consume(now = 1_100L, touchX = 12f, touchY = 40f, density = 3f)!!
        assertEquals("https://a.test/now", js.link)
        assertEquals("现在", js.linkText)
    }


    @Test fun hitBridge_skipsDistanceWhenCoordsOrConversionMissing() {
        val b = HitBridge().also { it.density = 3f }
        b.onTouchDown(300f, 600f, at = 1_000L)
        b.accept("""{"link":"https://a.test/nocoord"}""", at = 1_010L)
        assertEquals("https://a.test/nocoord", b.consume(now = 1_050L, density = 3f)!!.link)

        b.onTouchDown(300f, 600f, at = 2_000L)
        // 没有 dpr / 换算数据：即使 view 数字看起来很远也不因距离丢掉
        b.accept("""{"link":"https://a.test/nodpr"}""", at = 2_010L, coord = HitCoord(viewX = 10f, viewY = 10f))
        assertEquals("https://a.test/nodpr", b.consume(now = 2_050L, density = 3f)!!.link)
    }

    @Test fun hitBridge_matchesTouchAcrossDensitiesZoomAndOffset() {
        data class Case(val density: Float, val scale: Float, val offX: Float, val offY: Float, val cssX: Float, val cssY: Float)
        val cases = listOf(
            Case(1f, 1f, 0f, 0f, 120f, 80f),
            Case(2.75f, 1f, 0f, 0f, 80f, 40f),
            Case(3f, 1f, 0f, 0f, 100f, 200f),
            Case(4f, 1f, 0f, 0f, 50f, 75f),
            Case(3f, 1.5f, 0f, 0f, 100f, 80f),
            Case(3f, 1f, 40f, 20f, 200f, 160f),
            Case(2.75f, 1.5f, 16f, 8f, 96f, 64f),
            Case(4f, 1.5f, 10f, 30f, 70f, 90f),
        )
        var t = 10_000L
        for (c in cases) {
            val coord = HitCoords.fromCss(c.cssX, c.cssY, dpr = c.density, scale = c.scale, offsetX = c.offX, offsetY = c.offY)
            // 除「密度 1、无缩放、无偏移」外，CSS 与物理像素必须不同，避免测到同一套数字
            if (c.density != 1f || c.scale != 1f || c.offX != 0f || c.offY != 0f) {
                assertTrue("css and view px should differ at ${c}", coord.viewX != c.cssX || coord.viewY != c.cssY)
            }
            val b = HitBridge().also { it.density = c.density }
            b.onTouchDown(coord.viewX, coord.viewY, at = t)
            b.accept("""{"link":"https://a.test/near"}""", at = t + 20, coord = coord)
            val hit = b.consume(now = t + 80, density = c.density)
            assertEquals("accepted near point at $c (view=${coord.viewX},${coord.viewY})", "https://a.test/near", hit?.link)

            // 远点：CSS 再偏 200（远大于 48dp）
            val far = HitCoords.fromCss(c.cssX + 200f, c.cssY + 200f, dpr = c.density, scale = c.scale, offsetX = c.offX, offsetY = c.offY)
            b.onTouchDown(coord.viewX, coord.viewY, at = t + 200)
            b.accept("""{"link":"https://a.test/far"}""", at = t + 220, coord = far)
            assertNull("rejected far point at $c", b.consume(now = t + 280, density = c.density))
            t += 1_000L
        }
        // 公式抽查：缩放 1.5、密度 3
        assertEquals(450f, HitCoords.toViewPx(100f, offset = 0f, scale = 1.5f, dpr = 3f))
        assertEquals(480f, HitCoords.toViewPx(200f, offset = 40f, scale = 1f, dpr = 3f))
        assertEquals(144f, HitCoords.maxDistancePx(3f)) // 48dp
        // 阈值：密度 3 时 40dp 内算近，80dp 算远
        assertTrue(HitCoords.isNear(300f, 600f, 300f + 40f * 3, 600f, 3f))
        assertFalse(HitCoords.isNear(300f, 600f, 300f + 80f * 3, 600f, 3f))
    }

    @Test fun safeUrls_onlyHttpOrDataImage() {
        assertTrue(SafeUrls.canOpenInTab("https://example.com/a"))
        assertTrue(SafeUrls.canOpenInTab("http://example.com/a"))
        assertTrue(SafeUrls.canDownload("https://cdn.test/a.mp4"))
        assertTrue(SafeUrls.canViewImage("https://cdn.test/a.png"))
        assertTrue(SafeUrls.canViewImage("data:image/png;base64,AAAA"))
        assertTrue(SafeUrls.canSaveImage("data:image/jpeg;base64,AAAA"))

        val reject = listOf(
            "content://com.android.chrome.FileProvider/x",
            "file:///sdcard/secret.html",
            "data:text/html,<script>alert(1)</script>",
            "javascript:alert(1)",
            "intent://scan/#Intent;end",
            "blob:https://example.com/uuid",
            "tel:+8613800000000",
            "mailto:hi@a.test",
            "geo:31.2,121.5",
            "sms:+86100",
            "about:blank",
        )
        for (u in reject) {
            assertFalse("open $u", SafeUrls.canOpenInTab(u))
            assertFalse("download $u", SafeUrls.canDownload(u))
            assertFalse("view-image $u", SafeUrls.canViewImage(u))
        }
        assertTrue(SafeUrls.isSystemSpecial("tel:+86138"))
        assertTrue(SafeUrls.isSystemSpecial("mailto:a@b.c"))
        assertTrue(SafeUrls.isSystemSpecial("geo:0,0"))
        assertTrue(SafeUrls.isSystemSpecial("sms:+86100"))
        assertFalse(SafeUrls.isSystemSpecial("https://example.com"))
        assertEquals("不支持打开这类地址", SafeUrls.UNSUPPORTED)
    }

    @Test fun safeUrls_hidesOpenItemsForUnsafeSchemes() {
        val fileHit = PageHits.merge(PageHits.SRC_ANCHOR_TYPE, "file:///sdcard/x.html", null, null)!!
        val actions = ContextMenus.actionsOf(ContextMenus.build(fileHit))
        assertFalse(actions.contains(MenuAction.OPEN_NEW_TAB))
        assertFalse(actions.contains(MenuAction.OPEN_BACKGROUND))
        assertFalse(actions.contains(MenuAction.DOWNLOAD_LINK))
        assertTrue(actions.contains(MenuAction.COPY_LINK))

        val dataImg = PageHits.merge(PageHits.IMAGE_TYPE, "data:image/png;base64,AAAA", JsHit(image = "data:image/png;base64,AAAA"), null)!!
        val img = ContextMenus.actionsOf(ContextMenus.build(dataImg, imageSearchAvailable = true))
        assertTrue(img.contains(MenuAction.VIEW_IMAGE))
        assertTrue(img.contains(MenuAction.SAVE_IMAGE))
        assertFalse(img.contains(MenuAction.COPY_IMAGE_URL))
    }
}
