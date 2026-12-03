package com.seleneling.browser

import android.content.Context
import androidx.compose.ui.graphics.toArgb
import androidx.test.core.app.ApplicationProvider

import com.seleneling.browser.data.Bookmark
import com.seleneling.browser.data.HistoryEntry
import com.seleneling.browser.data.SuggestionKind
import com.seleneling.browser.navigation.AddressInput
import com.seleneling.browser.search.HttpsSuggestFetcher
import com.seleneling.browser.search.QuickSwitch
import com.seleneling.browser.search.SearchKeyword
import com.seleneling.browser.search.SearchSuggestions
import com.seleneling.browser.search.SuggestFetcher
import com.seleneling.browser.settings.BrowserSettings
import com.seleneling.browser.settings.CustomSearchTemplate
import com.seleneling.browser.settings.SettingsStore
import com.seleneling.browser.settings.SearchEngine
import com.seleneling.browser.ui.search.EngineChipColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Search038Test {
    @Test fun catalogHasTwelveBuiltInsPlusCustom() {
        val built = SearchEngine.entries.filter { it.quickSwitchable }
        assertEquals(12, built.size)
        assertEquals(
            listOf("百度", "必应", "谷歌", "搜狗", "360", "夸克", "DuckDuckGo", "Yandex", "Brave", "Startpage", "Ecosia", "Yahoo"),
            built.map { it.label },
        )
        assertTrue(SearchEngine.entries.contains(SearchEngine.CUSTOM))
        assertFalse(SearchEngine.CUSTOM.quickSwitchable)
        built.forEach { e ->
            assertTrue(e.template.contains("%s"))
            assertTrue(e.homepage.startsWith("https://"))
            assertNotNull(e.suggestTemplate)
            assertTrue(e.suggestTemplate!!.startsWith("https://"))
            assertTrue(e.suggestUrl("落月")!!.startsWith("https://"))
        }
        assertNull(SearchEngine.CUSTOM.suggestUrl("x"))
    }

    @Test fun slotCostsMatchDesignExamples() {
        assertEquals(1, QuickSwitch.slotCost("谷歌"))
        assertEquals(1, QuickSwitch.slotCost("必应"))
        assertEquals(1, QuickSwitch.slotCost("百度"))
        assertEquals(1, QuickSwitch.slotCost("搜狗"))
        assertEquals(1, QuickSwitch.slotCost("夸克"))
        assertEquals(2, QuickSwitch.slotCost("DuckDuckGo"))
        assertEquals(1, QuickSwitch.slotCost("360"))
        assertEquals(1, QuickSwitch.slotCost(SearchEngine.SO360))
        assertEquals(2, QuickSwitch.slotCost("Yandex"))
        assertEquals(2, QuickSwitch.slotCost("Brave"))
        assertEquals(2, QuickSwitch.slotCost("Startpage"))
        assertEquals(2, QuickSwitch.slotCost("Ecosia"))
        assertEquals(2, QuickSwitch.slotCost("Yahoo"))
        assertEquals(102, QuickSwitch.chipWidthDp(2))
        assertEquals(48, QuickSwitch.chipWidthDp(1))
    }

    @Test fun factoryFitsExactlySixAndFillsLeftThenRight() {
        val lay = QuickSwitch.layout(QuickSwitch.FACTORY, SearchEngine.BAIDU)
        assertEquals(6, lay.used)
        assertEquals(0, lay.remaining)
        assertEquals(listOf("谷歌", "必应", "搜狗"), lay.left.map { it.label })
        assertEquals(listOf("DuckDuckGo", "360"), lay.right.map { it.label })
        // 当前引擎不显示，条带里没有高亮芯片；空位按目录顺序补齐
        assertFalse(lay.left.any { it.isCurrent } || lay.right.any { it.isCurrent })
        assertFalse(lay.fitted.contains(SearchEngine.BAIDU))
        assertTrue(lay.fitted.contains(SearchEngine.SO360))
    }

    @Test fun quickSwitchSwapsCurrentWithTarget() {
        val stored = listOf(SearchEngine.BING, SearchEngine.GOOGLE, SearchEngine.DUCKDUCKGO, SearchEngine.SOGOU)
        // 点 DuckDuckGo：下标 0 的必应与它对调，其余顺序不变
        assertEquals(
            listOf(SearchEngine.DUCKDUCKGO, SearchEngine.GOOGLE, SearchEngine.BING, SearchEngine.SOGOU),
            QuickSwitch.switchTo(stored, SearchEngine.BING, SearchEngine.DUCKDUCKGO),
        )
        val switched = BrowserSettings(
            searchEngine = SearchEngine.BING, quickSwitchEngines = stored,
        ).withQuickEngine(SearchEngine.DUCKDUCKGO)
        assertEquals(SearchEngine.DUCKDUCKGO, switched.searchEngine)
        assertEquals(
            listOf(SearchEngine.DUCKDUCKGO, SearchEngine.GOOGLE, SearchEngine.BING, SearchEngine.SOGOU),
            switched.quickSwitchEngines,
        )
        // 点当前引擎本身：不动
        assertEquals(stored, QuickSwitch.switchTo(stored, SearchEngine.BING, SearchEngine.BING))
        // 点不在列表里的引擎：置顶，旧默认紧随其后
        assertEquals(
            listOf(SearchEngine.SOGOU, SearchEngine.BING, SearchEngine.GOOGLE),
            QuickSwitch.switchTo(listOf(SearchEngine.BING, SearchEngine.GOOGLE), SearchEngine.BING, SearchEngine.SOGOU),
        )
        // 写盘再读盘不打乱互换后的顺序
        val serialized = QuickSwitch.serialize(switched.quickSwitchEngines, switched.searchEngine)
        assertEquals(switched.quickSwitchEngines, QuickSwitch.migrate(serialized, switched.searchEngine))
    }

    @Test fun quickSwitchFromCustomOnlyChangesDefault() {
        val stored = listOf(SearchEngine.BING, SearchEngine.GOOGLE, SearchEngine.DUCKDUCKGO)
        val settings = BrowserSettings(
            searchEngine = SearchEngine.CUSTOM,
            customSearchTemplate = "https://example.com/s?q=%s",
            quickSwitchEngines = stored,
        ).withQuickEngine(SearchEngine.GOOGLE)
        assertEquals(SearchEngine.GOOGLE, settings.searchEngine)
        // 自定义不在存表里，无可互换：只改默认（新默认置顶，其余顺序不变）
        assertEquals(listOf(SearchEngine.GOOGLE, SearchEngine.BING, SearchEngine.DUCKDUCKGO), settings.quickSwitchEngines)
        assertEquals(settings.quickSwitchEngines, QuickSwitch.switchTo(stored, SearchEngine.CUSTOM, SearchEngine.GOOGLE))
    }

    @Test fun bandHidesCurrentEngineAndAutoFillsInCatalogOrder() {
        // 存表只有 2 个引擎：滤掉当前必应后，谷歌 1 格，按目录顺序补百度、搜狗、360、夸克
        val lay = QuickSwitch.layout(listOf(SearchEngine.BING, SearchEngine.GOOGLE), SearchEngine.BING)
        assertFalse(lay.fitted.contains(SearchEngine.BING))
        assertFalse(lay.left.any { it.isCurrent } || lay.right.any { it.isCurrent })
        assertEquals(
            listOf(SearchEngine.GOOGLE, SearchEngine.BAIDU, SearchEngine.SOGOU, SearchEngine.SO360, SearchEngine.QUARK, SearchEngine.YANDEX),
            lay.fitted,
        )
        assertEquals(5, lay.used)
        assertEquals(1, lay.remaining)
        assertEquals(listOf(SearchEngine.GOOGLE, SearchEngine.BAIDU, SearchEngine.SOGOU), lay.left.map { it.engine })
        assertEquals(listOf(SearchEngine.SO360, SearchEngine.QUARK), lay.right.map { it.engine })
        // 窄容量（2+2）同样补到满格为止
        val narrow = QuickSwitch.layout(
            listOf(SearchEngine.BING, SearchEngine.GOOGLE), SearchEngine.BING, QuickSwitch.SideSlots(2, 2),
        )
        assertEquals(listOf(SearchEngine.GOOGLE, SearchEngine.BAIDU, SearchEngine.SOGOU, SearchEngine.SO360), narrow.fitted)
        assertEquals(4, narrow.used)
        assertEquals(0, narrow.remaining)
        // displayList 本身：补进来的是显示，不是存储
        assertEquals(
            listOf(SearchEngine.GOOGLE, SearchEngine.BAIDU, SearchEngine.SOGOU, SearchEngine.SO360, SearchEngine.QUARK, SearchEngine.YANDEX),
            QuickSwitch.displayList(listOf(SearchEngine.BING, SearchEngine.GOOGLE), SearchEngine.BING),
        )
    }

    @Test fun so360CostsOneSlotAfterRename() {
        assertEquals("360", SearchEngine.SO360.label)
        assertEquals(1, QuickSwitch.slotCost(SearchEngine.SO360))
        assertEquals(1, QuickSwitch.slotCost("360"))
        val lay = QuickSwitch.layout(listOf(SearchEngine.BING, SearchEngine.SO360), SearchEngine.BING)
        assertEquals(1, lay.left.first { it.engine == SearchEngine.SO360 }.cost)
        assertEquals(48, lay.left.first { it.engine == SearchEngine.SO360 }.widthDp)
    }

    @Test fun editorPreviewHidesCurrentButCountsStoredSlots() {
        val ed = QuickSwitch.editor(QuickSwitch.FACTORY, SearchEngine.BAIDU)
        // 预览条是工具栏同款：不显示百度，空位补 360
        assertFalse(ed.layout.fitted.contains(SearchEngine.BAIDU))
        assertTrue(ed.layout.fitted.contains(SearchEngine.SO360))
        assertEquals(6, ed.layout.used)
        // 默认引擎百度不占格；预览自动补进来的 360 不算作已选
        assertEquals(5, ed.used)
        assertEquals(1, ed.remaining)
        // 存表只有 2 个引擎时：预览补到 5 格，已用仍是存表的 2 格
        val small = QuickSwitch.editor(listOf(SearchEngine.BING, SearchEngine.GOOGLE), SearchEngine.BING)
        assertEquals(1, small.used)
        assertEquals(5, small.remaining)
        assertEquals(5, small.layout.used)
        assertFalse(small.layout.fitted.contains(SearchEngine.BING))
    }

    @Test fun noCutoutSplitsAtCenterThreePerSide() {
        val sides = QuickSwitch.sideSlots(screenWidthDp = 390f, cutoutCenterXDp = null)
        assertEquals(3, sides.left)
        assertEquals(3, sides.right)
        assertEquals(6, sides.total)
    }

    @Test fun engineNeverStraddlesWhenOnlyOneSlotLeftOnASide() {
        // 左侧已排 1+1+1，DuckDuckGo(2) 必须去右侧，不能拆成 1+1
        val list = listOf(SearchEngine.BAIDU, SearchEngine.GOOGLE, SearchEngine.BING, SearchEngine.DUCKDUCKGO)
        val lay = QuickSwitch.layout(list, SearchEngine.BAIDU)
        assertEquals(3, lay.left.sumOf { it.cost })
        assertTrue(lay.right.any { it.engine == SearchEngine.DUCKDUCKGO })
        assertEquals(2, lay.right.single { it.engine == SearchEngine.DUCKDUCKGO }.cost)
    }

    @Test fun fullListDisablesNonFittingWithShortfallReason() {
        val ed = QuickSwitch.editor(QuickSwitch.FACTORY, SearchEngine.BAIDU)
        assertEquals(5, ed.used)
        val quark = ed.options.first { it.engine == SearchEngine.QUARK }
        assertFalse(quark.selected)
        assertTrue(quark.enabled)
        assertEquals("1 格", quark.detail)
        val ddgUnselected = QuickSwitch.editor(listOf(SearchEngine.BAIDU, SearchEngine.GOOGLE, SearchEngine.BING, SearchEngine.SOGOU), SearchEngine.BAIDU)
        // 默认百度不占格；其余已选项仍按两侧连续空位核算
        val ddg = ddgUnselected.options.first { it.engine == SearchEngine.DUCKDUCKGO }
        // 左 3 已满（百度谷歌必应），右已用 1（搜狗）剩 2，DuckDuckGo 可以放右侧
        assertTrue(ddg.enabled)
        val so360 = ed.options.first { it.engine == SearchEngine.SO360 }
        assertTrue(so360.enabled)
        assertEquals("1 格", so360.detail)
        val def = ed.options.first { it.isDefault }
        assertEquals(SearchEngine.BAIDU, def.engine)
        assertFalse(def.enabled)
        assertEquals(0, def.cost)
        assertTrue(def.detail.contains("当前默认"))
    }

    @Test fun cannotUncheckDefaultAndPromoteDropsFromEnd() {
        val same = QuickSwitch.toggle(QuickSwitch.FACTORY, SearchEngine.BAIDU, SearchEngine.BAIDU)
        assertEquals(QuickSwitch.FACTORY, same)
        val promoted = QuickSwitch.promoteDefault(QuickSwitch.FACTORY, SearchEngine.YAHOO)
        assertEquals(SearchEngine.YAHOO, promoted.first())
        assertTrue(promoted.filter { it != SearchEngine.YAHOO }.sumOf { QuickSwitch.slotCost(it) } <= 6)
        // Yahoo 占 2 格置顶后，末尾放不下的被去掉
        assertFalse(promoted.contains(SearchEngine.SOGOU) && promoted.contains(SearchEngine.DUCKDUCKGO) && promoted.contains(SearchEngine.BING) && promoted.contains(SearchEngine.GOOGLE) && promoted.contains(SearchEngine.BAIDU))
        assertEquals(SearchEngine.YAHOO, BrowserSettings().withDefaultEngine(SearchEngine.YAHOO).searchEngine)
        assertEquals(SearchEngine.YAHOO, BrowserSettings().withDefaultEngine(SearchEngine.YAHOO).quickSwitchEngines.first())
    }

    @Test fun migrateOldInstallUsesCurrentDefaultFirst() {
        val migrated = QuickSwitch.migrate(stored = null, defaultEngine = SearchEngine.BING)
        assertEquals(SearchEngine.BING, migrated.first())
        assertTrue(migrated.contains(SearchEngine.BAIDU))
        assertTrue(migrated.filter { it != SearchEngine.BING }.sumOf { QuickSwitch.slotCost(it) } <= 6)
        val parsed = QuickSwitch.migrate("GOOGLE,SOGOU,UNKNOWN", SearchEngine.GOOGLE)
        assertEquals(listOf(SearchEngine.GOOGLE, SearchEngine.SOGOU), parsed)
    }

    @Test fun suggestionsRawThenOnlineThenLocalAndOpenUrl() {
        val history = listOf(HistoryEntry("https://github.com/luoyue", "落月浏览器 0.3.7 更新说明", 1L, 4))
        val bookmarks = listOf(Bookmark(1, "落月浏览器 · 项目主页", "https://dev.example.com"))
        val local = SearchSuggestions.local("落月浏览", history, bookmarks)
        assertEquals(SuggestionKind.SEARCH, local.first().kind)
        assertEquals("落月浏览", local.first().text)
        assertTrue(local.any { it.kind == SuggestionKind.HISTORY })
        assertTrue(local.any { it.kind == SuggestionKind.BOOKMARK })
        val merged = SearchSuggestions.merge(
            "落月浏览", local,
            listOf("落月浏览", "落月浏览器", "落月浏览器 下载", "落月浏览器 安卓", "其它", "a", "b", "c", "d", "e", "f"),
        )
        val engine = merged.filter { it.kind == SuggestionKind.SEARCH }
        assertEquals("落月浏览", engine.first().text)
        assertEquals("", engine.first().completion)
        assertEquals("器", engine[1].completion)
        assertTrue(engine.size <= 1 + 8)
        assertFalse(engine.drop(1).any { it.text == "落月浏览" }) // 去重
        val urlLocal = SearchSuggestions.local("luoyue.app", emptyList(), emptyList())
        assertTrue(urlLocal.any { it.kind == SuggestionKind.OPEN_URL && it.subtitle == "打开网址" })
        assertFalse(SearchSuggestions.canFetchOnline("luoyue.app", SearchEngine.BAIDU, onlineEnabled = true, incognito = false))
        assertFalse(SearchSuggestions.canFetchOnline("落月", SearchEngine.BAIDU, onlineEnabled = true, incognito = true))
        assertFalse(SearchSuggestions.canFetchOnline("落月", SearchEngine.BAIDU, onlineEnabled = false, incognito = false))
        assertTrue(SearchSuggestions.canFetchOnline("落月", SearchEngine.BAIDU, onlineEnabled = true, incognito = false))
    }

    @Test fun parseOpenSearchAndJsonpAndObjects() {
        assertEquals(listOf("落月浏览器", "落月下载"), SearchSuggestions.parse("""["落月",["落月浏览器","落月下载"]]"""))
        assertEquals(listOf("hello"), SearchSuggestions.parse("""window.sogou.sug(["x",["hello"]],[]);"""))
        assertEquals(listOf("aa", "bb"), SearchSuggestions.parse("""{"suggestions":["aa","bb"]}"""))
        assertEquals(listOf("ww"), SearchSuggestions.parse("""{"result":[{"word":"ww"}]}"""))
        assertEquals(listOf("ph"), SearchSuggestions.parse("""[{"phrase":"ph"}]"""))
        assertEquals(listOf("k1"), SearchSuggestions.parse("""{"gossip":{"results":[{"key":"k1"}]}}"""))
        assertEquals(listOf("quark one", "quark two"), SearchSuggestions.parse("""{"r":[{"w":"quark one"},{"w":"quark two"}]}"""))
        assertEquals(listOf("yahoo one"), SearchSuggestions.parse("""{"r":[{"k":"yahoo one"}]}"""))
        assertTrue(SearchSuggestions.parse(null).isEmpty())
    }

    @Test fun fakeHttpAndHttpsOnlyAndCancelStale() {
        val calls = mutableListOf<String>()
        val fetcher = SuggestFetcher { url, _ ->
            calls += url
            if (!url.startsWith("https://")) error("must be https")
            """["落月",["落月浏览器","落月下载"]]"""
        }
        val phrases = SearchSuggestions.fetch(SearchEngine.BAIDU, "落月", fetcher)
        assertEquals(listOf("落月浏览器", "落月下载"), phrases)
        assertTrue(calls.single().startsWith("https://"))
        assertTrue(calls.single().contains("suggestion.baidu.com") || calls.single().contains("wd="))
        // http 模板被 suggestUrl 拦下：把自定义当作无接口
        assertNull(SearchEngine.CUSTOM.suggestUrl("x"))
    }

    @Test fun dragToReorderKeepsDefaultFirst() {
        val factory = QuickSwitch.FACTORY
        assertEquals(
            listOf(SearchEngine.BAIDU, SearchEngine.GOOGLE, SearchEngine.BING, SearchEngine.DUCKDUCKGO, SearchEngine.SOGOU),
            factory,
        )
        assertEquals(
            listOf(SearchEngine.GOOGLE, SearchEngine.BING, SearchEngine.DUCKDUCKGO, SearchEngine.SOGOU),
            QuickSwitch.draggable(factory, SearchEngine.BAIDU),
        )
        // 把「谷歌」(可拖动下标 0) 拖到 DuckDuckGo 之后（下标 2）
        val moved = QuickSwitch.reorder(factory, SearchEngine.BAIDU, from = 0, to = 2)
        assertEquals(
            listOf(SearchEngine.BAIDU, SearchEngine.BING, SearchEngine.DUCKDUCKGO, SearchEngine.GOOGLE, SearchEngine.SOGOU),
            moved,
        )
        assertEquals(SearchEngine.BAIDU, moved.first())
        // 原位、非法下标都不改
        assertEquals(factory, QuickSwitch.reorder(factory, SearchEngine.BAIDU, 1, 1))
        assertEquals(factory, QuickSwitch.reorder(factory, SearchEngine.BAIDU, -1, 0))
        assertEquals(factory, QuickSwitch.reorder(factory, SearchEngine.BAIDU, 0, 99))
        // 默认引擎不在可拖动列里，reorder 不会把它挪走
        assertEquals(SearchEngine.BAIDU, QuickSwitch.reorder(factory, SearchEngine.BAIDU, 3, 0).first())
    }

    @Test fun dragDestinationFollowsOffsetAndClamps() {
        assertEquals(0, QuickSwitch.dragDestination(from = 0, offsetPx = 40f, rowHeightPx = 100f, count = 4))
        assertEquals(1, QuickSwitch.dragDestination(from = 0, offsetPx = 50f, rowHeightPx = 100f, count = 4))
        assertEquals(2, QuickSwitch.dragDestination(from = 1, offsetPx = 100f, rowHeightPx = 100f, count = 4))
        assertEquals(0, QuickSwitch.dragDestination(from = 1, offsetPx = -1000f, rowHeightPx = 100f, count = 4))
        assertEquals(3, QuickSwitch.dragDestination(from = 1, offsetPx = 1000f, rowHeightPx = 100f, count = 4))
        assertEquals(2, QuickSwitch.dragDestination(from = 2, offsetPx = 0f, rowHeightPx = 100f, count = 4))
        assertEquals(0, QuickSwitch.dragDestination(from = 0, offsetPx = 50f, rowHeightPx = 0f, count = 4))
        assertEquals(0, QuickSwitch.dragDestination(from = 0, offsetPx = 50f, rowHeightPx = 100f, count = 0))
    }

    @Test fun extractKeywordFromEngineResultUrl() {
        assertEquals("落月浏览器 下载", SearchKeyword.extract("https://www.baidu.com/s?wd=%E8%90%BD%E6%9C%88%E6%B5%8F%E8%A7%88%E5%99%A8%20%E4%B8%8B%E8%BD%BD"))
        assertEquals("hello", SearchKeyword.extract("https://www.bing.com/search?q=hello"))
        assertNull(SearchKeyword.extract("https://example.com/docs"))
        assertNull(SearchKeyword.extract(null))
    }

    @Test fun cutoutExclusionIsMeasuredWidthPlusFiveDpEachSide() {
        assertEquals(5, QuickSwitch.CUTOUT_MARGIN_DP)
        assertEquals(30f, QuickSwitch.exclusionWidthDp(20f), 0.01f)
        assertEquals(10f, QuickSwitch.exclusionWidthDp(0f), 0.01f)
    }

    @Test fun noCutoutCapacityUnchangedByMargin() {
        val sides = QuickSwitch.sideSlots(screenWidthDp = 390f, cutoutCenterXDp = null)
        assertEquals(3, sides.left)
        assertEquals(3, sides.right)
        assertEquals(6, sides.total)
    }

    @Test fun cutoutMarginReducesCapacityWhenItIsTheTippingPoint() {
        // 400dp 宽、挖孔居中 80dp：无 5dp 余量时左侧 200-40=160 ≥ 156 可排 3 格；
        // 加上两侧各 5dp 后左侧 155 < 156，降为 2 格。不压缩文字。
        val tight = QuickSwitch.sideSlots(400f, 200f, 80f)
        assertEquals(2, tight.left)
        assertEquals(2, tight.right)
        assertEquals(4, tight.total)
        val stillThree = QuickSwitch.sideSlots(400f, 200f, 20f)
        assertEquals(3, stillThree.left)
        assertEquals(3, stillThree.right)
    }

    @Test fun factoryLayoutAndEditorUseReducedCutoutCapacity() {
        val sides = QuickSwitch.sideSlots(400f, 200f, 80f) // 2+2
        val lay = QuickSwitch.layout(QuickSwitch.FACTORY, SearchEngine.BAIDU, sides)
        assertEquals(4, lay.total)
        assertTrue(lay.used <= 4)
        assertFalse(lay.fitted.size > 4)
        // 左先排 谷歌+必应，DuckDuckGo(2) 占右侧，搜狗放不下被丢掉；当前引擎百度不显示
        assertEquals(listOf(SearchEngine.GOOGLE, SearchEngine.BING), lay.left.map { it.engine })
        assertEquals(listOf(SearchEngine.DUCKDUCKGO), lay.right.map { it.engine })
        assertFalse(lay.fitted.contains(SearchEngine.BAIDU))
        assertFalse(lay.fitted.contains(SearchEngine.SOGOU))
        val ed = QuickSwitch.editor(QuickSwitch.FACTORY, SearchEngine.BAIDU, sides)
        assertEquals(4, ed.total)
        assertEquals(lay.used, ed.used)
        // 存表含零格的默认百度；编辑器容量只按其它所选引擎计算
        assertEquals(listOf(SearchEngine.BAIDU, SearchEngine.GOOGLE, SearchEngine.BING, SearchEngine.SOGOU), ed.selected)
        assertEquals(listOf(SearchEngine.GOOGLE, SearchEngine.BING, SearchEngine.DUCKDUCKGO), lay.fitted)
        val ddg = ed.options.first { it.engine == SearchEngine.DUCKDUCKGO }
        assertFalse(ddg.selected)
        assertFalse(ddg.enabled)
        assertEquals("2 格", ddg.detail)
    }

    @Test fun serializeUsesPassedDefaultEngine() {
        val list = listOf(SearchEngine.GOOGLE, SearchEngine.SOGOU)
        assertEquals("BING,GOOGLE,SOGOU", QuickSwitch.serialize(list, SearchEngine.BING))
        assertEquals("GOOGLE,SOGOU", QuickSwitch.serialize(list, SearchEngine.GOOGLE))
    }

    @Test fun factoryFillOrderPutsDefaultFirstThenGoogleBingDdgSogouBaidu() {
        assertEquals(
            listOf(SearchEngine.BAIDU, SearchEngine.GOOGLE, SearchEngine.BING, SearchEngine.DUCKDUCKGO, SearchEngine.SOGOU, SearchEngine.SO360),
            QuickSwitch.defaultListFor(SearchEngine.BAIDU),
        )
        assertEquals(
            listOf(SearchEngine.BING, SearchEngine.GOOGLE, SearchEngine.DUCKDUCKGO, SearchEngine.SOGOU, SearchEngine.BAIDU, SearchEngine.SO360),
            QuickSwitch.defaultListFor(SearchEngine.BING),
        )
        assertEquals(
            listOf(SearchEngine.GOOGLE, SearchEngine.BING, SearchEngine.DUCKDUCKGO, SearchEngine.SOGOU, SearchEngine.BAIDU, SearchEngine.SO360),
            QuickSwitch.defaultListFor(SearchEngine.GOOGLE),
        )
        val sides = QuickSwitch.sideSlots(400f, 200f, 80f) // 2+2
        val reduced = QuickSwitch.defaultListFor(SearchEngine.BING, sides)
        assertEquals(SearchEngine.BING, reduced.first())
        assertTrue(reduced.filter { it != SearchEngine.BING }.sumOf { QuickSwitch.slotCost(it) } <= sides.total)
        assertEquals(listOf(SearchEngine.BING, SearchEngine.GOOGLE, SearchEngine.DUCKDUCKGO, SearchEngine.SOGOU), reduced)
        assertTrue(reduced.contains(SearchEngine.SOGOU))
        assertFalse(reduced.contains(SearchEngine.BAIDU))
    }

    @Test fun missingSavedEngineFallsBackToBing() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val prefs = ctx.getSharedPreferences("luoyue_test_engine_fallback", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val loaded = SettingsStore.loadFromPrefs(prefs)
        assertEquals(SearchEngine.BING, loaded.searchEngine)
        assertEquals(SearchEngine.BING, loaded.quickSwitchEngines.first())
    }

    @Test fun explicitSearchNeverOpensUrlLikeQuery() {
        val template = "https://www.bing.com/search?q=%s"
        val url = AddressInput.search("github.com", template)
        assertEquals("https://www.bing.com/search?q=github.com", url)
        val evil = AddressInput.search("evil.com/x", template)
        assertEquals("https://www.bing.com/search?q=evil.com%2Fx", evil)
        assertFalse(AddressInput.search("github.com", template)!!.startsWith("https://github.com"))
        // 地址栏 resolve 仍可把纯主机名当网址；搜索路径不行
        assertEquals("https://github.com", AddressInput.resolve("github.com", template))
    }

    @Test fun customTemplateValidationRequiresHttpsHostAndPlaceholder() {
        assertTrue(CustomSearchTemplate.isValid("https://example.com/search?q=%s"))
        assertTrue(CustomSearchTemplate.isValid("http://example.com/s?q=%s"))
        assertFalse(CustomSearchTemplate.isValid("https://example.com/search"))
        assertFalse(CustomSearchTemplate.isValid("ftp://example.com/?q=%s"))
        assertFalse(CustomSearchTemplate.isValid("javascript:%s"))
        assertFalse(CustomSearchTemplate.isValid("https:///nohost?q=%s"))
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val prefs = ctx.getSharedPreferences("luoyue_test_custom_engine", Context.MODE_PRIVATE)
        prefs.edit().clear()
            .putString("search_engine", "CUSTOM")
            .putString("search_engine_custom", "javascript:%s")
            .commit()
        val loaded = SettingsStore.loadFromPrefs(prefs)
        assertEquals(SearchEngine.BING, loaded.searchEngine)
        assertEquals("", loaded.customSearchTemplate)
    }

    @Test fun suggestFetcherHonorsByteLimitAndContentTypeCharset() {
        assertEquals(Charsets.UTF_8, HttpsSuggestFetcher.charsetFromContentType(null))
        assertEquals(Charsets.UTF_8, HttpsSuggestFetcher.charsetFromContentType("application/json"))
        assertEquals(charset("GBK"), HttpsSuggestFetcher.charsetFromContentType("text/plain; charset=GBK"))
        assertEquals(charset("GBK"), HttpsSuggestFetcher.charsetFromContentType("application/json;charset=\"GBK\""))
        val ok = "hello".toByteArray()
        assertEquals("hello", HttpsSuggestFetcher.readAtMost(ok.inputStream(), Charsets.UTF_8, 64))
        val over = ByteArray(HttpsSuggestFetcher.MAX_BODY + 1) { 'a'.code.toByte() }
        assertNull(HttpsSuggestFetcher.readAtMost(over.inputStream(), Charsets.UTF_8, HttpsSuggestFetcher.MAX_BODY))
        val gbk = "落月".toByteArray(charset("GBK"))
        assertEquals("落月", HttpsSuggestFetcher.readAtMost(gbk.inputStream(), charset("GBK"), 64))
    }

    @Test fun fallbackConstantIsBingAndUsedEverywhere() {
        assertEquals(SearchEngine.BING, SearchEngine.FALLBACK)
        assertEquals(SearchEngine.FALLBACK, BrowserSettings().searchEngine)
        assertEquals(SearchEngine.FALLBACK, BrowserSettings().quickSwitchEngines.first())
        assertEquals(
            listOf(SearchEngine.BING, SearchEngine.GOOGLE, SearchEngine.DUCKDUCKGO, SearchEngine.SOGOU, SearchEngine.BAIDU, SearchEngine.SO360),
            BrowserSettings().quickSwitchEngines,
        )
        assertEquals(
            listOf(SearchEngine.BING, SearchEngine.GOOGLE, SearchEngine.DUCKDUCKGO, SearchEngine.SOGOU, SearchEngine.BAIDU, SearchEngine.SO360),
            QuickSwitch.defaultListFor(SearchEngine.FALLBACK),
        )
        assertEquals(SearchEngine.FALLBACK.template, AddressInput.DEFAULT_SEARCH_TEMPLATE)
        val invalid = BrowserSettings(searchEngine = SearchEngine.CUSTOM, customSearchTemplate = "https://x.test/")
        assertEquals(SearchEngine.FALLBACK.template, invalid.searchTemplate())
        val used = QuickSwitch.remainingSides(emptyList(), QuickSwitch.SideSlots(3, 3))
        assertEquals(3 to 3, used)
    }

    @Test fun dragReorderMapsVisibleIndicesWhenHiddenItemInMiddle() {
        val sides = QuickSwitch.SideSlots(2, 1)
        // 2+1：百度(1)、谷歌(1)占满左侧，DuckDuckGo(2)两侧都不够被隐藏在中间，必应(1)在右侧。
        val stored = listOf(SearchEngine.BAIDU, SearchEngine.GOOGLE, SearchEngine.DUCKDUCKGO, SearchEngine.BING)
        val visible = QuickSwitch.editor(stored, SearchEngine.BAIDU, sides).selected
        assertEquals(listOf(SearchEngine.BAIDU, SearchEngine.GOOGLE, SearchEngine.BING), visible)
        val drag = QuickSwitch.draggable(visible, SearchEngine.BAIDU)
        assertEquals(listOf(SearchEngine.GOOGLE, SearchEngine.BING), drag)
        // 把可见第二项「必应」(下标 1) 拖到「谷歌」前（下标 0），不能误动隐藏的 DuckDuckGo
        val moved = QuickSwitch.reorder(stored, SearchEngine.BAIDU, from = 1, to = 0, sides = sides)
        assertEquals(
            listOf(SearchEngine.BAIDU, SearchEngine.BING, SearchEngine.DUCKDUCKGO, SearchEngine.GOOGLE),
            moved,
        )
        // 3+3 全可见时，行为与原先一致
        val factory = QuickSwitch.FACTORY
        assertEquals(
            listOf(SearchEngine.BAIDU, SearchEngine.BING, SearchEngine.DUCKDUCKGO, SearchEngine.GOOGLE, SearchEngine.SOGOU),
            QuickSwitch.reorder(factory, SearchEngine.BAIDU, from = 0, to = 2),
        )
    }

    @Test fun settingsPreviewCapacityUsesWindowNotFakeCutout() {
        // 无挖孔：就是 (3, 3)，不能用预览条宽或假 12dp 挖孔去减格。
        assertEquals(QuickSwitch.SideSlots(3, 3), QuickSwitch.sideSlotsFromWindow(200f * 3, 3f, null, null))
        assertEquals(QuickSwitch.SideSlots(3, 3), QuickSwitch.sideSlotsFromWindow(400f * 3, 3f, null, null))
        // 有挖孔时按窗口宽 + 真实挖孔矩形，与工具栏同一函数
        val inset = QuickSwitch.BAND_INSET_DP.toFloat()
        val windowDp = 400f + inset * 2f
        val cutoutLeft = inset + 200f - 40f
        val cutoutRight = cutoutLeft + 80f
        assertEquals(
            QuickSwitch.sideSlots(400f, 200f, 80f),
            QuickSwitch.sideSlotsFromWindow(windowDp * 3f, 3f, cutoutLeft * 3f, cutoutRight * 3f),
        )
        assertEquals(QuickSwitch.SideSlots(2, 2), QuickSwitch.sideSlots(400f, 200f, 80f))
    }

    @Test fun customTemplateAcceptsIdnUnderscoreAndKeepsPort() {
        assertTrue(CustomSearchTemplate.isValid("http://localhost:8080/search?q=%s"))
        assertEquals("http://localhost:8080/", SearchEngine.CUSTOM.homepageOf("http://localhost:8080/search?q=%s"))
        assertEquals("http://localhost/", SearchEngine.CUSTOM.homepageOf("http://localhost/search?q=%s"))
        assertTrue(CustomSearchTemplate.isValid("https://foo_bar.example/s?q=%s"))
        assertEquals("https://foo_bar.example/", SearchEngine.CUSTOM.homepageOf("https://foo_bar.example/s?q=%s"))
        assertTrue(CustomSearchTemplate.isValid("https://例子.中国/search?q=%s"))
        assertEquals("https://例子.中国/", SearchEngine.CUSTOM.homepageOf("https://例子.中国/search?q=%s"))
        assertFalse(CustomSearchTemplate.isValid("https:///nohost?q=%s"))
    }

    @Test fun customTemplateRejectsPlaceholderInAuthority() {
        assertFalse(CustomSearchTemplate.isValid("https://%s/"))
        assertFalse(CustomSearchTemplate.isValid("https://%s.example.com/"))
        assertFalse(CustomSearchTemplate.isValid("https://example.com%s"))
        assertFalse(CustomSearchTemplate.isValid("https://user@%s/x"))
        assertFalse(CustomSearchTemplate.isValid("https://a.com:%s/x"))
        assertFalse(CustomSearchTemplate.isValid("https://%s"))
        assertTrue(CustomSearchTemplate.isValid("https://example.com/%s"))
        assertTrue(CustomSearchTemplate.isValid("https://example.com/s?q=%s"))
        assertTrue(CustomSearchTemplate.isValid("https://example.com?q=%s"))
        assertTrue(CustomSearchTemplate.isValid("https://example.com#%s"))
    }

    @Test fun customTemplateRejectsBadPortsHostsAndBackslash() {
        // 端口 1–65535，纯 ASCII 数字
        for (bad in listOf("0", "99999", "-1", "65536", "", "80a", "８０")) {
            assertFalse("port '$bad'", CustomSearchTemplate.isValid("https://a.com:$bad/?q=%s"))
        }
        for (ok in listOf("1", "80", "8080", "65535")) {
            assertTrue("port '$ok'", CustomSearchTemplate.isValid("https://a.com:$ok/?q=%s"))
        }
        assertEquals("https://a.com:65535/", SearchEngine.CUSTOM.homepageOf("https://a.com:65535/?q=%s"))
        // 多个冒号不当 IPv6
        assertFalse(CustomSearchTemplate.isValid("https://a.com:8080:9/?q=%s"))
        assertFalse(CustomSearchTemplate.isValid("http://::1/?q=%s"))
        // 方括号 IPv6
        assertTrue(CustomSearchTemplate.isValid("http://[::1]/?q=%s"))
        assertEquals("http://[::1]:8080/", SearchEngine.CUSTOM.homepageOf("http://[::1]:8080/?q=%s"))
        assertTrue(CustomSearchTemplate.isValid("http://[fe80::1]/?q=%s"))
        assertFalse(CustomSearchTemplate.isValid("http://[::1/?q=%s"))
        assertFalse(CustomSearchTemplate.isValid("http://[xyz::1]/?q=%s"))
        assertFalse(CustomSearchTemplate.isValid("http://[1.2.3.4]/?q=%s"))
        assertFalse(CustomSearchTemplate.isValid("http://[::1]:0/?q=%s"))
        assertFalse(CustomSearchTemplate.isValid("http://[::1]x/?q=%s"))
        // 反斜杠：任何位置
        assertFalse(CustomSearchTemplate.isValid("https://a.com\\evil.com/?q=%s"))
        assertFalse(CustomSearchTemplate.isValid("https://a.com/path\\?q=%s"))
        assertFalse(CustomSearchTemplate.isValid("https://a.com/?q=%s\\"))
        // 主机字符白名单
        assertFalse(CustomSearchTemplate.isValid("https://a<b>.com/?q=%s"))
        assertFalse(CustomSearchTemplate.isValid("https://a\"b.com/?q=%s"))
        assertFalse(CustomSearchTemplate.isValid("https://a b.com/?q=%s"))
        assertFalse(CustomSearchTemplate.isValid("https://a.com%2F.evil.com/?q=%s"))
        assertFalse(CustomSearchTemplate.isValid("https://a!b.com/?q=%s"))
        assertFalse(CustomSearchTemplate.isValid("https://.a.com/?q=%s"))
        assertFalse(CustomSearchTemplate.isValid("https://a..com/?q=%s"))
        assertFalse(CustomSearchTemplate.isValid("https://@/?q=%s"))
        assertFalse(CustomSearchTemplate.isValid("https://a.com@/?q=%s"))
        // userinfo 按最后一个 @ 拆：真正的主机是最后一个 @ 之后
        assertTrue(CustomSearchTemplate.isValid("https://user:pw@a.com/?q=%s"))
        assertEquals("https://evil.com/", SearchEngine.CUSTOM.homepageOf("https://a.com@evil.com/?q=%s"))
        assertEquals("https://b.com/", SearchEngine.CUSTOM.homepageOf("https://x@y@b.com/?q=%s"))
        // 仍然有效：IDN、下划线、端口
        assertTrue(CustomSearchTemplate.isValid("https://例子.中国:8443/s?q=%s"))
        assertEquals("https://例子.中国:8443/", SearchEngine.CUSTOM.homepageOf("https://例子.中国:8443/s?q=%s"))
        assertTrue(CustomSearchTemplate.isValid("http://foo_bar.example:8080/s?q=%s"))
        assertTrue(CustomSearchTemplate.isValid("HTTPS://Example.COM/s?q=%s"))
        // 写盘后读盘同样丢弃
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        for (bad in listOf("https://%s/", "https://a.com:99999/?q=%s", "https://a.com\\x/?q=%s", "https://a.com:8080:9/?q=%s")) {
            val prefs = ctx.getSharedPreferences("luoyue_test_custom_bad", Context.MODE_PRIVATE)
            prefs.edit().clear().putString("search_engine", "CUSTOM").putString("search_engine_custom", bad).commit()
            val loaded = SettingsStore.loadFromPrefs(prefs)
            assertEquals(bad, SearchEngine.FALLBACK, loaded.searchEngine)
            assertEquals(bad, "", loaded.customSearchTemplate)
        }
        val prefs = ctx.getSharedPreferences("luoyue_test_custom_good", Context.MODE_PRIVATE)
        prefs.edit().clear().putString("search_engine", "CUSTOM").putString("search_engine_custom", "http://localhost:8080/s?q=%s").commit()
        val good = SettingsStore.loadFromPrefs(prefs)
        assertEquals(SearchEngine.CUSTOM, good.searchEngine)
        assertEquals("http://localhost:8080/s?q=%s", good.customSearchTemplate)
    }

    @Test fun previewBandMatchesRealToolbarOn360dpWindow() {
        val d = 3f
        fun check(windowDp: Float, hole: Pair<Float, Float>?) {
            val left = hole?.let { it.first * d }
            val right = hole?.let { it.second * d }
            val sides = QuickSwitch.sideSlotsFromWindow(windowDp * d, d, left, right)
            val g = QuickSwitch.bandGeometry(windowDp * d, d, left, right)
            val bandDp = g.widthPx / d
            assertEquals(windowDp - 2f * QuickSwitch.BAND_INSET_DP, bandDp, 0.01f)
            val half = if (g.centerPx == null) QuickSwitch.CENTER_GAP_DP / 2f
            else QuickSwitch.exclusionWidthDp(g.cutoutWidthPx / d) / 2f
            val midDp = g.centerPx?.let { it / d } ?: (bandDp / 2f)
            val engines = QuickSwitch.defaultListFor(SearchEngine.BING)
            val lay = QuickSwitch.layout(engines, SearchEngine.BING, sides)
            fun width(chips: List<QuickSwitch.Chip>) = chips.sumOf { it.widthDp.toDouble() }.toFloat() +
                QuickSwitch.GAP_DP * (chips.size - 1).coerceAtLeast(0)
            assertTrue("左侧 ${width(lay.left)} ≤ ${midDp - half}", width(lay.left) <= midDp - half + 0.01f)
            assertTrue("右侧 ${width(lay.right)} ≤ ${bandDp - midDp - half}", width(lay.right) <= bandDp - midDp - half + 0.01f)
        }
        check(360f, null)
        check(360f, 170f to 190f)
        check(360f, 160f to 184f)   // 偏左的 24dp 挖孔
        check(360f, 150f to 210f)   // 很宽的挖孔：只会少显示，不会溢出
        check(393f, 186.5f to 206.5f)
        check(320f, 150f to 170f)
        // 无挖孔时容量固定 3+3，不受窗口宽影响
        assertEquals(QuickSwitch.SideSlots(3, 3), QuickSwitch.sideSlotsFromWindow(360f * d, d, null, null))
    }

    @Test fun previewChipsKeepFiveDpClearOfCameraAndTwelveDpWhenNoCutout() {
        val d = 3f
        val engines = QuickSwitch.FACTORY
        // 真工具栏无挖孔：正中 12dp 缝，不画摄像头
        run {
            val g = QuickSwitch.bandGeometry(393f * d, d, null, null)
            val bandDp = g.widthPx / d
            val lay = QuickSwitch.layout(engines, SearchEngine.BAIDU, QuickSwitch.SideSlots(3, 3))
            val p = QuickSwitch.bandPlacement(lay, bandDp, g.centerPx?.div(d), g.cutoutWidthPx / d)
            assertEquals(12f, p.centerGapDp, 0.01f)
            assertNull(p.cameraLeftDp)
            assertNull(p.leftCameraGapDp)
        }
        fun preview(windowDp: Float, realHole: Pair<Float, Float>?) {
            val (l, r) = QuickSwitch.previewCutoutInWindow(
                windowDp * d, d, realHole?.first?.times(d), realHole?.second?.times(d),
            )
            val g = QuickSwitch.bandGeometry(windowDp * d, d, l, r)
            val sides = QuickSwitch.sideSlotsFromWindow(windowDp * d, d, l, r)
            val lay = QuickSwitch.layout(engines, SearchEngine.BAIDU, sides)
            val bandDp = g.widthPx / d
            val p = QuickSwitch.bandPlacement(lay, bandDp, g.centerPx!! / d, g.cutoutWidthPx / d)
            val cam = (r - l) / d
            assertEquals(QuickSwitch.exclusionWidthDp(cam), p.centerGapDp, 0.01f)
            assertNotNull(p.leftCameraGapDp)
            assertTrue("左间隙 ${p.leftCameraGapDp} < 5dp @ ${windowDp}dp", p.leftCameraGapDp!! + 0.01f >= QuickSwitch.CUTOUT_MARGIN_DP)
            assertTrue("右间隙 ${p.rightCameraGapDp} < 5dp @ ${windowDp}dp", p.rightCameraGapDp!! + 0.01f >= QuickSwitch.CUTOUT_MARGIN_DP)
            // 示意摄像头（无真实挖孔）直径 12dp 时，排除区 22dp，间隙正好 5dp
            if (realHole == null) {
                assertEquals(12f, cam, 0.01f)
                assertEquals(5f, p.leftCameraGapDp!!, 0.01f)
                assertEquals(5f, p.rightCameraGapDp!!, 0.01f)
            }
        }
        preview(393f, null)
        preview(360f, null)
        preview(393f, 186.5f to 206.5f) // 与截图 46/48 相同的 20dp 挖孔
        preview(360f, 170f to 190f)
        preview(360f, 160f to 184f)
    }

    @Test fun previewInactiveChipColorsMatchToolbarLightAndDark() {
        assertEquals(0xFFEAF2FF.toInt(), EngineChipColors.FieldLight.toArgb())
        assertEquals(0xFF1E2C42.toInt(), EngineChipColors.FieldDark.toArgb())
        assertEquals(EngineChipColors.FieldLight, EngineChipColors.previewInactive(isDark = false))
        assertEquals(EngineChipColors.FieldDark, EngineChipColors.previewInactive(isDark = true))
        // 玻璃预览跟浅色走同一浅蓝（不走真工具栏玻璃条上的半透明白）
        assertEquals(EngineChipColors.FieldLight, EngineChipColors.previewInactive(isDark = false))
    }

    @Test fun bandGeometryMatchesEightDpInsetAndMeasuredLeftEdge() {
        val d = 3f
        val inset = QuickSwitch.BAND_INSET_DP * d
        assertEquals(8f, QuickSwitch.BAND_INSET_DP.toFloat(), 0f)
        for (windowDp in listOf(360f, 393f, 412f)) {
            val window = windowDp * d
            // 无挖孔
            val none = QuickSwitch.bandGeometry(window, d, null, null)
            assertEquals(window - inset * 2f, none.widthPx, 0.01f)
            assertNull(none.centerPx)
            // 有挖孔：带内中心 = 窗口挖孔中心 − 8dp（即测量到的条带左缘）
            val holeL = (windowDp / 2f - 10f) * d
            val holeR = (windowDp / 2f + 10f) * d
            val g = QuickSwitch.bandGeometry(window, d, holeL, holeR)
            val measuredLeft = inset // 真工具栏 IslandSurface 水平 padding = BAND_INSET_DP
            assertEquals(window - measuredLeft * 2f, g.widthPx, 0.01f)
            assertEquals((holeL + holeR) / 2f - measuredLeft, g.centerPx!!, 0.01f)
            assertEquals(20f * d, g.cutoutWidthPx, 0.01f)
            // 与 sideSlotsFromWindow 使用同一套输入
            val sides = QuickSwitch.sideSlotsFromWindow(window, d, holeL, holeR)
            val midDp = g.centerPx!! / d
            val half = QuickSwitch.exclusionWidthDp(g.cutoutWidthPx / d) / 2f
            assertTrue(sides.left >= 0 && sides.right >= 0)
            assertEquals(measuredLeft / d, 8f, 0.01f)
            assertEquals((windowDp / 2f) - 8f, midDp, 0.01f)
        }
    }

    @Test fun customTemplateHostLabelsAndInvisibleChars() {
        assertFalse(CustomSearchTemplate.isValid("https://-bad-.com/?q=%s"))
        assertFalse(CustomSearchTemplate.isValid("https://-bad.com/?q=%s"))
        assertFalse(CustomSearchTemplate.isValid("https://bad-.com/?q=%s"))
        assertFalse(CustomSearchTemplate.isValid("https://a.-b.com/?q=%s"))
        assertFalse(CustomSearchTemplate.isValid("https://a.b-.com/?q=%s"))
        // 允许一个尾随点（FQDN）
        assertTrue(CustomSearchTemplate.isValid("https://a.com./?q=%s"))
        assertEquals("https://a.com./", SearchEngine.CUSTOM.homepageOf("https://a.com./?q=%s"))
        assertFalse(CustomSearchTemplate.isValid("https://.a.com/?q=%s"))
        assertFalse(CustomSearchTemplate.isValid("https://a..com/?q=%s"))
        assertFalse(CustomSearchTemplate.isValid("https://a.com../?q=%s"))
        // NBSP / ZWSP / 任何 Cf、Zs 出现在模板任何位置都不行
        assertFalse(CustomSearchTemplate.isValid("https://a.com/?q=%s\u00A0"))
        assertFalse(CustomSearchTemplate.isValid("https://a.com/\u200B?q=%s"))
        assertFalse(CustomSearchTemplate.isValid("https://a\u00A0.com/?q=%s"))
        assertFalse(CustomSearchTemplate.isValid("https://a.com/?q=%s\u200B"))
        assertFalse(CustomSearchTemplate.isValid("https://a.com/\u3000s?q=%s"))
        assertTrue(CustomSearchTemplate.isValid("https://a.com/?q=%s"))
    }

    @Test fun customTemplateRejectsWhitespaceInTheMiddle() {
        assertFalse(CustomSearchTemplate.isValid("https://a.com/sea rch?q=%s"))
        assertFalse(CustomSearchTemplate.isValid("https://a.com/\n%s"))
        assertFalse(CustomSearchTemplate.isValid("https://a.com/sea\trch?q=%s"))
        assertFalse(CustomSearchTemplate.isValid("https://a.com/sea\rrch?q=%s"))
        // 两端空白仍可 trim 掉
        assertTrue(CustomSearchTemplate.isValid("  https://a.com/?q=%s  "))
        // 读盘走同一套校验
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        for (bad in listOf(
            "https://a.com/sea rch?q=%s",
            "https://a.com/\n%s",
            "https://a.com/sea\trch?q=%s",
            "https://a.com/sea\rrch?q=%s",
        )) {
            val prefs = ctx.getSharedPreferences("luoyue_test_custom_ws", Context.MODE_PRIVATE)
            prefs.edit().clear().putString("search_engine", "CUSTOM").putString("search_engine_custom", bad).commit()
            val loaded = SettingsStore.loadFromPrefs(prefs)
            assertEquals(bad, SearchEngine.FALLBACK, loaded.searchEngine)
            assertEquals(bad, "", loaded.customSearchTemplate)
        }
    }
}
