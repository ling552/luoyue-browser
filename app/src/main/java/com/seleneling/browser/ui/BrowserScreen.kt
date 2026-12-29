package com.seleneling.browser.ui

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.platform.testTag
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import com.seleneling.browser.ui.vault.findFragmentActivity
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.viewinterop.AndroidView
import com.seleneling.browser.data.AppData
import com.seleneling.browser.data.Bookmark
import com.seleneling.browser.data.HistoryEntry
import com.seleneling.browser.data.Removed
import com.seleneling.browser.ui.components.UndoBar
import com.seleneling.browser.ui.components.LocalFaviconNetworkEnabled
import com.seleneling.browser.data.SuggestionEngine
import com.seleneling.browser.download.DownloadBridge
import com.seleneling.browser.download.DownloadEnqueueDecision
import com.seleneling.browser.download.DownloadItem
import com.seleneling.browser.download.DownloadRequest
import com.seleneling.browser.find.FindInPageController
import com.seleneling.browser.identity.DesktopModeApplier
import com.seleneling.browser.identity.IdentityResolver
import com.seleneling.browser.identity.IdentitySettings
import com.seleneling.browser.identity.ResolvedIdentity
import com.seleneling.browser.identity.UserAgentPresets
import com.seleneling.browser.incognito.IncognitoSession
import com.seleneling.browser.navigation.AddressInput
import com.seleneling.browser.privacy.BuiltInTrackerHosts
import com.seleneling.browser.privacy.HostBlocker
import com.seleneling.browser.settings.DesktopModePolicy
import com.seleneling.browser.settings.SettingsStore
import com.seleneling.browser.settings.planBrowsingDataClear
import com.seleneling.browser.tab.BrowserTab
import com.seleneling.browser.tab.TabGroup
import com.seleneling.browser.tab.TabGroups
import com.seleneling.browser.tab.TabSelection
import com.seleneling.browser.tab.TabSleepPolicy
import com.seleneling.browser.tab.TabsStore
import com.seleneling.browser.script.ScriptRuntime
import com.seleneling.browser.script.UserScriptStore
import com.seleneling.browser.settings.HomePageMode
import com.seleneling.browser.settings.ToolbarPosition
import com.seleneling.browser.ui.chrome.BottomCapsule
import com.seleneling.browser.ui.chrome.CapsuleActions
import com.seleneling.browser.ui.chrome.CapsuleState
import com.seleneling.browser.ui.chrome.EditingCapsule
import com.seleneling.browser.ui.chrome.EditingPanel
import com.seleneling.browser.ui.chrome.FindBar
import com.seleneling.browser.ui.chrome.Security
import com.seleneling.browser.ui.chrome.SuggestionCard
import com.seleneling.browser.ui.components.ListRow
import com.seleneling.browser.ui.components.LyBottomSheet
import com.seleneling.browser.ui.glass.GlassBackdrop
import com.seleneling.browser.ui.glass.GlassConfig
import com.seleneling.browser.ui.glass.ProvideBackdrop
import com.seleneling.browser.ui.glass.ProvideGlass
import com.seleneling.browser.ui.glass.WallpaperLayer
import com.seleneling.browser.ui.glass.WebSnapshot
import com.seleneling.browser.ui.glass.captureViewSnapshot
import com.seleneling.browser.ui.glass.rememberWallpaperImage
import com.seleneling.browser.ui.glass.rememberWallpaperBackdrop
import com.seleneling.browser.ui.glass.captureBlurredSnapshot
import com.seleneling.browser.ui.glass.overlaid
import com.seleneling.browser.ui.glass.webBackdrop
import com.seleneling.browser.ui.home.FavoritesHome
import com.seleneling.browser.ui.hub.HubEntry
import com.seleneling.browser.ui.hub.QuickHubScreen
import com.seleneling.browser.ui.menu.MainMenuActions
import com.seleneling.browser.ui.menu.MainMenuSheet
import com.seleneling.browser.ui.menu.MainMenuState
import com.seleneling.browser.ui.menu.mainMenuCells
import com.seleneling.browser.ui.pages.BookmarksPage
import com.seleneling.browser.ui.pages.DownloadsPage
import com.seleneling.browser.ui.pages.FrequentPage
import com.seleneling.browser.ui.pages.HistoryPage
import com.seleneling.browser.ui.pages.ReadingListPage
import com.seleneling.browser.ui.pages.RecentPage
import com.seleneling.browser.ui.scripts.ScriptManagerFlow
import com.seleneling.browser.ui.tabs.TabGroupManageDialog
import com.seleneling.browser.ui.tabs.TabOverview
import com.seleneling.browser.ui.settings.SettingsActions
import com.seleneling.browser.ui.settings.SettingsOption
import com.seleneling.browser.ui.settings.SettingsOptionSheet
import com.seleneling.browser.ui.settings.SettingsScreen
import com.seleneling.browser.ui.theme.LyAccent
import com.seleneling.browser.ui.theme.LyBackground
import com.seleneling.browser.ui.theme.LyIncognitoBackground
import com.seleneling.browser.ui.wallpaper.WallpaperPickerScreen
import com.seleneling.browser.ui.wallpaper.WallpaperPreviewScreen
import com.seleneling.browser.wallpaper.WallpaperChoice
import com.seleneling.browser.wallpaper.WallpaperStore
import kotlinx.coroutines.launch
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import com.seleneling.browser.ui.chrome.ChromeCollapseController
import com.seleneling.browser.ui.chrome.CollapsedCapsule
import com.seleneling.browser.ui.chrome.WebChromeScaffold
import com.seleneling.browser.ui.components.floatingBottomInset
import com.seleneling.browser.ui.components.imeTargetBottom
import com.seleneling.browser.ui.components.topBarInset
import kotlinx.coroutines.delay
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.seleneling.browser.ui.chrome.DynamicToolbarPill
import com.seleneling.browser.ui.chrome.DynamicToolbarExpanded
import com.seleneling.browser.ui.chrome.TopCompactToolbar
import com.seleneling.browser.ui.chrome.IslandActions
import com.seleneling.browser.settings.TextZoom
import com.seleneling.browser.ui.chrome.IslandLayout
import com.seleneling.browser.ui.chrome.rememberTopCutouts

/** 浏览器内的页面栈（WebView 一直保留在底层，不随页面切换销毁）。 */
sealed interface Route {
    data object Hub : Route
    data object Settings : Route
    data object Wallpaper : Route
    data class WallpaperPreview(val choice: WallpaperChoice) : Route
    data object Bookmarks : Route
    data object History : Route
    data object Recent : Route
    data object RecentlyClosed : Route
    data object Frequent : Route
    data object Downloads : Route
    data object ReadingList : Route
    data object Scripts : Route
    /** 0.3.7 设置 > 隐私与防护 > 密码保险箱（设计稿 43/43b/44）。 */
    data object Vault : Route
    /** 0.3.7 设置 > 数据 > 导出数据（设计稿 45）。 */
    data object ExportData : Route
    /** 0.3.16 设置 > 数据 > 导入数据。 */
    data object ImportData : Route
    /** 0.3.9 菜单「网页源码」。 */
    data object ViewSource : Route
    /** 0.3.11 设置 > 外观 > 主页自定义。 */
    data object HomeCustomize : Route
    data object TranslateSettings : Route
}

/** 应用内页面栈：一次只弹出一层，不得直接跳回主页。 */
object BrowserRoutes {
    fun pop(routes: List<Route>): List<Route> = if (routes.isEmpty()) routes else routes.dropLast(1)
}

/** 资料页删除后可撤销的一项。 */
private sealed class LibraryUndo(val message: String) {
    class OfBookmark(val removed: Removed<Bookmark>) :
        LibraryUndo("已删除「${removed.item.title.ifBlank { removed.item.url }}」")
    class OfHistory(val removed: Removed<HistoryEntry>) :
        LibraryUndo("已删除「${removed.item.title.ifBlank { removed.item.url }}」")
}

private enum class Sheet { MENU, SHIELD, TEXT_SIZE, SITE_ADBLOCK }

/** 0.3.20：全屏双击返回的时间窗口（毫秒）——2 秒内按两次返回键才退出全屏。 */
private const val FULLSCREEN_BACK_DOUBLE_MS = 2_000L

/** 0.3.23：渲染进程死亡诊断记录的风暴去重窗口——共享渲染进程下一死全死，各标签回调几乎同时到达，5 秒内只记一条。 */
private const val RENDER_GONE_LOG_BURST_MS = 5_000L

/**
 * 0.3.20：全屏双击返回判定（纯逻辑，便于单测）。第一次按返回键只提示、留在全屏，
 * 2 秒内第二次按才退出；窗口过期后重新开始计。时钟可注入，测试不用真的 sleep。
 */
internal class FullscreenBackPress(
    private val clock: () -> Long = { android.os.SystemClock.uptimeMillis() },
) {
    private var lastPressMs: Long? = null

    /** 返回 true = 退出全屏；false = 只提示，留在全屏。 */
    fun onBackPressed(): Boolean {
        val now = clock()
        val last = lastPressMs
        return if (last != null && now - last <= FULLSCREEN_BACK_DOUBLE_MS) {
            lastPressMs = null
            true
        } else {
            lastPressMs = now
            false
        }
    }

    /** 进入 / 退出全屏时清零，避免上一次的按键被误判成双击。 */
    fun reset() {
        lastPressMs = null
    }
}

/**
 * 0.3.20：灵动工具栏展开后无操作自动收回。展开时启动计时，时长到就收回；展开条上的
 * 任何触摸（interactionTick）或时长设置变更都会重启计时；选“永不”（0 秒）不启动。
 * 只在浏览网页时跑（主页强制展开、弹层打开时不计时）。
 * 抽成独立 Composable，便于用 Compose 测试的虚拟时钟验证（不用真的等 5 秒）。
 */
@Composable
internal fun IslandAutoCollapseEffect(
    islandMode: Boolean,
    collapseAllowed: Boolean,
    collapsed: Boolean,
    seconds: Int,
    interactionTick: Int,
    onCollapse: () -> Unit,
) {
    LaunchedEffect(islandMode, collapseAllowed, collapsed, seconds, interactionTick) {
        if (!islandMode || !collapseAllowed || collapsed || seconds <= 0) return@LaunchedEffect
        delay(seconds * 1_000L)
        onCollapse()
    }
}

@Composable
fun BrowserScreen(
    isIncognito: Boolean,
    onOpenIncognito: (String?) -> Unit,
    initialNotice: String? = null,
    incognitoSession: IncognitoSession? = null,
    /** 隐身窗口里从标签总览切回普通标签时调用（把主窗口带到前台）。 */
    onOpenNormal: () -> Unit = {},
    /** 当前所有已创建的 WebView（隐身窗口关闭时用来清理）。 */
    onWebViewsChanged: (List<WebView>) -> Unit = {},
    /** 外部要求打开的网址（主屏快捷方式 / 系统 VIEW intent），处理后调用 [onOpenUrlHandled]。 */
    openUrlRequest: String? = null,
    onOpenUrlHandled: () -> Unit = {},
    /** 0.3.2：点下载通知要求打开下载页。 */
    openDownloadsRequest: Boolean = false,
    onOpenDownloadsHandled: () -> Unit = {},
) {
    val context = LocalContext.current
    com.seleneling.browser.ui.vault.VaultSession.attach(context)
    val density = LocalDensity.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()

    val settingsStore = remember { SettingsStore.get(context) }
    val settings by settingsStore.state.collectAsState()
    // 0.3.27：只在策略真正变化时重载当前页，避免首帧 LaunchedEffect 触发无谓 reload。
    var lastDesktopPolicy by remember { mutableStateOf(settings.desktopModePolicy) }
    // Chip-selected search engines are one-shot. Future address-bar searches always use settings.searchEngine.
    val activeSearchEngine = settings.searchEngine
    val activeSearchTemplate = when {
        activeSearchEngine != com.seleneling.browser.settings.SearchEngine.CUSTOM -> activeSearchEngine.template
        com.seleneling.browser.settings.CustomSearchTemplate.isValid(settings.customSearchTemplate) -> settings.customSearchTemplate.trim()
        else -> com.seleneling.browser.settings.SearchEngine.FALLBACK.template
    }
    val wallpaperStore = remember { WallpaperStore.get(context) }
    val wallpaper by wallpaperStore.current.collectAsState()
    val wallpaperImage by rememberWallpaperImage(wallpaper)
    val bookmarkRepo = remember { AppData.bookmarks(context) }
    val historyRepo = remember { AppData.history(context) }
    val readingRepo = remember { AppData.readingList(context) }
    val bookmarks by bookmarkRepo.bookmarks.collectAsState()
    val bookmarkFolders by bookmarkRepo.folders.collectAsState()
    val history by historyRepo.entries.collectAsState()
    val readingList by readingRepo.items.collectAsState()
    val favorites = remember(bookmarks) { bookmarks.filter { it.isFavorite }.sortedWith(compareBy({ it.favoriteOrder }, { it.id })) }
    val scriptStore = remember { UserScriptStore.get(context) }
    val installedScripts by scriptStore.scripts.collectAsState()

    val session = remember(incognitoSession) { incognitoSession ?: IncognitoSession() }
    val downloads = remember { DownloadBridge(context.applicationContext) }
    val downloadItems by downloads.store.items.collectAsState()
    val blocker = remember { HostBlocker(BuiltInTrackerHosts.standard, BuiltInTrackerHosts.strictExtras) }
    var defaultUserAgent by remember { mutableStateOf<String?>(null) }

    // —— 标签页 ——
    val tabsStore = remember { TabsStore(context) }
    val closedStore = remember { com.seleneling.browser.tab.RecentlyClosedStore(context) }
    val tabs = remember { mutableStateListOf<BrowserTab>() }
    // 0.3.23：标签组（与 tabs 同一个 key "open_tabs" 落盘，保证原子一致；隐身窗口里恒为空）。
    val groups = remember { mutableStateListOf<TabGroup>() }
    var activeId by remember { mutableStateOf<String?>(null) }
    var showOverview by remember { mutableStateOf(false) }
    /** 0.3.23：总览页底部栏「标签组」打开的管理对话框。 */
    var showGroupSheet by remember { mutableStateOf(false) }
    var pendingRestore by remember { mutableStateOf<com.seleneling.browser.tab.PersistedTabs?>(null) }
    var restoreRemember by remember { mutableStateOf(false) }
    var backgroundHintId by remember { mutableStateOf<String?>(null) }
    var contextMenu by remember { mutableStateOf<com.seleneling.browser.contextmenu.ContextMenuModel?>(null) }
    var contextTouch by remember { mutableStateOf<androidx.compose.ui.geometry.Offset?>(null) }
    var contextBackdrop by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var previewBmp by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var previewAnim by remember { mutableStateOf<android.graphics.drawable.Drawable?>(null) }
    var previewLoading by remember { mutableStateOf(false) }
    var previewFailed by remember { mutableStateOf(false) }
    var previewBytes by remember { mutableStateOf<Long?>(null) }
    var previewHint by remember { mutableStateOf<String?>(null) }
    var showSpeedPicker by remember { mutableStateOf(false) }
    val undoClose = remember { com.seleneling.browser.tab.UndoCloseController() }
    val heldForUndo = remember { mutableMapOf<String, BrowserTab>() }
    var undoPrompt by remember { mutableStateOf<com.seleneling.browser.tab.UndoClosePrompt?>(null) }
    var pageSource by remember { mutableStateOf<com.seleneling.browser.source.PageSource?>(null) }
    val hitBridges = remember { mutableMapOf<String, com.seleneling.browser.contextmenu.HitBridge>() }

    fun makeTab(inheritFrom: BrowserTab? = null, groupId: String? = null): BrowserTab {
        val home = settingsStore.current.newTabUrl()
        return BrowserTab(isIncognito = isIncognito).apply {
            // 0.3.22：从电脑模式的标签开新标签，新标签继承电脑模式（链接新标签 / 新窗口同理）；
            // 点「+」开的空白新标签不传打开者，保持默认手机版（策略为「始终电脑版」时
            // applyIdentity 仍会强制桌面，不受这里影响）。
            if (inheritFrom != null) desktopMode = inheritFrom.desktopMode
            // 0.3.23：从组内标签开新标签（链接新标签 / 新窗口）继承分组；显式 groupId 优先于
            // 继承；隐身标签永不进组；点「+」开的空白新标签不传打开者，保持未分组。
            if (!isIncognito) this.groupId = groupId ?: inheritFrom?.groupId
            if (home != null) { pendingUrl = home; showHome = false }
        }
    }
    fun tabFromPersisted(t: com.seleneling.browser.tab.PersistedTab): BrowserTab =
        BrowserTab(t.id, t.url, t.title, isIncognito = false, openerId = t.openerId, groupId = t.groupId.ifBlank { null }).apply {
            pendingUrl = t.url.ifBlank { null }
            showHome = t.showHome || t.url.isBlank()
            pendingScrollY = t.scrollY
            desktopMode = t.desktopMode
        }
    remember {
        if (!isIncognito) {
            val saved = tabsStore.load()
            when (val plan = com.seleneling.browser.tab.RestoreLogic.plan(settingsStore.current.restorePolicy, saved, false)) {
                is com.seleneling.browser.tab.StartPlan.RestoreNow -> {
                    // 0.3.23：先恢复分组，再恢复标签；groupId 指向不存在的组 → 归未分组；空组保留。
                    groups.addAll(plan.state.groups)
                    val cleanTabs = com.seleneling.browser.tab.TabGroups.sanitizeTabGroupIds(plan.state.tabs, plan.state.groups)
                    cleanTabs.forEach { tabs += tabFromPersisted(it) }
                    activeId = tabs.getOrNull(plan.state.activeIndex)?.id
                }
                is com.seleneling.browser.tab.StartPlan.Ask -> pendingRestore = plan.state
                com.seleneling.browser.tab.StartPlan.Fresh -> Unit
            }
        }
        if (tabs.isEmpty()) makeTab().also { tabs += it; activeId = it.id }
        if (!isIncognito) {
            com.seleneling.browser.tab.TabStateStore.of(context.filesDir).prune(
                com.seleneling.browser.tab.TabRestorePolicy.liveIdsForStartupPrune(
                    tabs.map { it.id }.toSet(),
                    pendingRestore?.tabs?.map { it.id }?.toSet().orEmpty(),
                ),
            )
        }
        true
    }
    val tabStateStore = remember { com.seleneling.browser.tab.TabStateStore.of(context.filesDir) }
    val translateStore = remember { com.seleneling.browser.translate.TranslateStore.get(context) }
    val translateConfig by translateStore.state.collectAsState()
    val translateClient = remember { com.seleneling.browser.translate.TranslateClient() }
    val translateMemory = remember { com.seleneling.browser.translate.TranslateMemoryCache.get(context) }
    var translateMemoryGen by remember { mutableIntStateOf(0) }
    val translators = remember { mutableMapOf<String, com.seleneling.browser.translate.WebPageTranslator>() }
    val tabTranslateStates = remember { androidx.compose.runtime.mutableStateMapOf<String, com.seleneling.browser.translate.PageTranslateState>() }
    val tabStateMemory = remember { com.seleneling.browser.tab.TabStateMemory() }
    var bookmarkEditor by remember { mutableStateOf<com.seleneling.browser.ui.home.BookmarkEditorRequest?>(null) }
    var externalPrompt by remember { mutableStateOf<com.seleneling.browser.nav.ExternalAppLinks.Decision.ConfirmLaunch?>(null) }
    var pendingSiteAccess by remember { mutableStateOf<PendingSitePermission?>(null) }
    val pendingRuntimeAccess = remember { arrayOfNulls<PendingSitePermission>(1) }
    fun captureWebState(target: BrowserTab) {
        val view = target.webView ?: return
        val bytes = com.seleneling.browser.tab.TabStateCodec.capture(view) ?: return
        tabStateMemory.put(target.id, bytes)
        if (!isIncognito && !target.isIncognito) tabStateStore.save(target.id, bytes)
    }
    fun restoreWebState(target: BrowserTab, view: android.webkit.WebView): com.seleneling.browser.tab.TabStateCodec.RestoredHistory? {
        if (target.showHome) return null
        val bytes = tabStateMemory.get(target.id)
            ?: if (!isIncognito && !target.isIncognito) tabStateStore.load(target.id) else null
        return bytes?.let { com.seleneling.browser.tab.TabStateCodec.restoreWithHistory(view, it) }
    }
    fun forgetWebState(id: String) {
        tabStateMemory.remove(id)
        if (!isIncognito) tabStateStore.delete(id)
    }
    fun activeTab(): BrowserTab = tabs.firstOrNull { it.id == activeId } ?: tabs.first()
    val tab = activeTab()
    val webView = tab.webView

    val finder = remember { FindInPageController { activeTab().webView } }
    val findState by finder.state.collectAsState()

    var routes by remember { mutableStateOf(listOf<Route>()) }
    var sheet by remember { mutableStateOf<Sheet?>(null) }
    var option by remember { mutableStateOf<SettingsOption?>(null) }
    var showFind by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    /** 0.4.0（Issue #21）：快捷切换引擎前的中央二次确认（目标引擎, 是否新标签）。 */
    var pendingQuickEngine by remember { mutableStateOf<Pair<com.seleneling.browser.settings.SearchEngine, Boolean>?>(null) }
    var field by remember { mutableStateOf(TextFieldValue("")) }
    var scanOpen by remember { mutableStateOf(false) }
    var scanAlbumOnly by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf(initialNotice) }
    var libraryUndo by remember { mutableStateOf<LibraryUndo?>(null) }
    // 0.3.3：每次下载先弹「下载文件？」底部面板（取代 0.3.2 的「请自行判断」/ 隐身 / 移动网络三个对话框）
    var pendingSheet by remember { mutableStateOf<Triple<DownloadItem, DownloadRequest, com.seleneling.browser.ui.downloads.DownloadSheetUi>?>(null) }
    /** 0.3.0 菜单「全屏」：隐藏系统栏和工具栏，返回键 / 从边缘滑出系统栏后返回退出。 */
    var fullscreen by remember { mutableStateOf(false) }
    /** 0.3.20：全屏双击返回判定（第一次按只提示，2 秒内第二次按才退出）。 */
    val fullscreenBackPress = remember { FullscreenBackPress() }
    /** 灵动胶囊矩形（窗口像素），用来算胶囊下方的把手区。 */
    var islandPill by remember { mutableStateOf<com.seleneling.browser.ui.chrome.IslandRect?>(null) }
    // 0.3.1：下拉刷新后胶囊下方显示转圈，直到页面加载完（至少 0.7 秒，最多 10 秒）
    var pullRefreshing by remember { mutableStateOf(false) }
    /** 0.3.2：胶囊正下方网页的平均亮度（低频采样）；null = 还没采到，用 theme-color / 主题兜底。 */
    var downloadPermissionAsked by remember { mutableStateOf(false) }
    var islandLum by remember { mutableStateOf<Float?>(null) }
    var pageCssBg by remember { mutableStateOf<Color?>(null) }
    // 0.3.7 密码保险箱：登录捕获只在普通窗口（隐身里根本不创建）
    val loginCapture = remember { if (isIncognito) null else com.seleneling.browser.vault.LoginCaptureCoordinator() }
    var captureGen by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val vaultLazy = remember { lazy { com.seleneling.browser.vault.PasswordVault.get(context) } }
    var savePrompt by remember { mutableStateOf<Pair<com.seleneling.browser.vault.CapturedLogin, com.seleneling.browser.ui.vault.SavePromptUi>?>(null) }
    /** 0.3.19：已保存账号的填充提示（底部账号条），与保存卡片互斥。 */
    var fillOffer by remember { mutableStateOf<List<com.seleneling.browser.vault.VaultEntry>?>(null) }
    // 热滚动值不放进 Compose state：每个像素回调只更新普通引用，避免整屏重组。
    val pageScrollYRef = remember { intArrayOf(0) }
    val islandPageSnap = remember { mutableStateOf(com.seleneling.browser.ui.chrome.IslandTransparent.PageSnap()) }
    val islandExpandAnim = remember { androidx.compose.animation.core.Animatable(1f) }
    val islandBandPxRef = remember { floatArrayOf(0f) }
    val islandDensityRef = remember { floatArrayOf(1f) }
    val islandExpandProgressRef = remember { floatArrayOf(1f) }
    val lastPageHeightRef = remember { intArrayOf(-1) }
    val islandCanCollapseRef = remember { booleanArrayOf(false) }
    val islandUserScrollRef = remember { booleanArrayOf(false) }
    val islandRelayoutGuard = remember { booleanArrayOf(false) }
    fun refreshIslandRange(view: android.webkit.WebView?) {
        val range = (view as? com.seleneling.browser.ui.LuoYueWebView)?.verticalScrollRangePx() ?: 0f
        val growth = com.seleneling.browser.ui.chrome.IslandTransparent.PageSnap.remainingGrowthPx(
            islandBandPxRef[0], islandExpandProgressRef[0],
        )
        val can = com.seleneling.browser.ui.chrome.IslandTransparent.PageSnap.canCollapse(
            range, growth, islandDensityRef[0],
        )
        islandCanCollapseRef[0] = can
        islandPageSnap.value = islandPageSnap.value.onRangeChanged(can)
    }
    val themeIsDarkRef = remember { booleanArrayOf(false) }
    // 0.3.3：默认浏览器状态（回到前台 / 系统对话框返回时刷新）
    var isDefaultBrowser by remember { mutableStateOf(com.seleneling.browser.system.DefaultBrowser.isDefault(context)) }
    val defaultBrowserLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(),
    ) { isDefaultBrowser = com.seleneling.browser.system.DefaultBrowser.isDefault(context) }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val filePickerCoordinatorRef = remember { arrayOfNulls<LatestRequestCoordinator<PendingFileChooser, Array<android.net.Uri>>>(1) }
    val filePickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        filePickerCoordinatorRef[0]?.finish(webFileChooserResult(result.resultCode, result.data))
    }
    val fileChooserCoordinator = remember {
        LatestRequestCoordinator<PendingFileChooser, Array<android.net.Uri>>(
            cancel = { request -> request.completion.complete(null) },
            launch = { request ->
                val picker = createWebFilePickerIntent(request.params)
                    ?: throw IllegalArgumentException("Unsupported WebView file chooser mode")
                filePickerLauncher.launch(picker)
            },
            onResult = { request, uris ->
                val stillSamePage = request.webView.url == request.pageUrl
                request.completion.complete(uris?.takeIf { stillSamePage })
            },
        )
    }
    androidx.compose.runtime.SideEffect { filePickerCoordinatorRef[0] = fileChooserCoordinator }

    val sitePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { _ ->
        val request = pendingRuntimeAccess[0] ?: return@rememberLauncherForActivityResult
        pendingRuntimeAccess[0] = null
        val stillCurrent = tabs.any { it.webView === request.webView } &&
            activeTab().webView === request.webView &&
            WebPermissionPolicy.matchesCurrentOrigin(request.origin, request.webView.url)
        val granted = if (request.geolocationCallback != null) {
            androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.ACCESS_COARSE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
        } else {
            request.androidPermissions.all { permission ->
                androidx.core.content.ContextCompat.checkSelfPermission(context, permission) == android.content.pm.PackageManager.PERMISSION_GRANTED
            }
        }
        val webRtcStillAllowed = request.mediaRequest == null || !settingsStore.current.blockWebRtc
        request.finish(stillCurrent && granted && webRtcStillAllowed)
    }

    fun isCurrentSitePermission(request: PendingSitePermission): Boolean =
        tabs.any { it.webView === request.webView } && activeTab().webView === request.webView &&
            WebPermissionPolicy.matchesCurrentOrigin(request.origin, request.webView.url)

    fun denySitePermission(request: PendingSitePermission) {
        if (pendingSiteAccess === request) pendingSiteAccess = null
        if (pendingRuntimeAccess[0] === request) pendingRuntimeAccess[0] = null
        request.finish(false)
    }

    fun cancelPendingWebAccess(view: WebView? = null) {
        fileChooserCoordinator.cancelWhere { view == null || it.webView === view }
        pendingSiteAccess?.takeIf { view == null || it.webView === view }?.let(::denySitePermission)
        pendingRuntimeAccess[0]?.takeIf { view == null || it.webView === view }?.let(::denySitePermission)
    }

    fun requestWebMediaPermission(view: WebView, request: android.webkit.PermissionRequest) {
        val resources = WebPermissionPolicy.allowedMediaResources(request.resources?.toList())
        val origin = WebPermissionPolicy.httpsOrigin(request.origin.toString())
        if (resources == null || origin == null ||
            !WebPermissionPolicy.matchesCurrentOrigin(origin, view.url) ||
            tabs.none { it.webView === view } || activeTab().webView !== view ||
            com.seleneling.browser.privacy.WebRtcShield.shouldDenyPermission(settingsStore.current.blockWebRtc, request.resources)
        ) {
            runCatching { request.deny() }
            return
        }
        // Do not stack prompts; a second concurrent request is denied rather than implicitly grouped.
        if (pendingRuntimeAccess[0] != null) {
            runCatching { request.deny() }
            return
        }
        pendingSiteAccess?.let(::denySitePermission)
        val androidPermissions = buildSet {
            if (WebPermissionPolicy.VIDEO_CAPTURE in resources) add(android.Manifest.permission.CAMERA)
            if (WebPermissionPolicy.AUDIO_CAPTURE in resources) add(android.Manifest.permission.RECORD_AUDIO)
        }
        val accessNames = buildList {
            if (WebPermissionPolicy.VIDEO_CAPTURE in resources) add("摄像头")
            if (WebPermissionPolicy.AUDIO_CAPTURE in resources) add("麦克风")
        }.joinToString("和")
        pendingSiteAccess = PendingSitePermission(
            webView = view,
            origin = origin,
            androidPermissions = androidPermissions,
            description = "该网站请求访问$accessNames。允许后还需通过 Android 系统权限确认。",
            mediaRequest = request,
            mediaResources = resources,
        )
    }

    fun requestWebGeolocation(view: WebView, originValue: String, callback: android.webkit.GeolocationPermissions.Callback) {
        val origin = WebPermissionPolicy.httpsOrigin(originValue)
        if (origin == null || !WebPermissionPolicy.matchesCurrentOrigin(origin, view.url) ||
            tabs.none { it.webView === view } || activeTab().webView !== view
        ) {
            runCatching { callback.invoke(originValue, false, false) }
            return
        }
        if (pendingRuntimeAccess[0] != null) {
            runCatching { callback.invoke(originValue, false, false) }
            return
        }
        pendingSiteAccess?.let(::denySitePermission)
        pendingSiteAccess = PendingSitePermission(
            webView = view,
            origin = origin,
            androidPermissions = setOf(android.Manifest.permission.ACCESS_COARSE_LOCATION),
            description = "该网站请求获取设备位置。允许后还需通过 Android 系统权限确认。",
            callbackOrigin = originValue,
            geolocationCallback = callback,
        )
    }

    fun approveSitePermission(request: PendingSitePermission) {
        if (pendingSiteAccess !== request) return
        pendingSiteAccess = null
        if (pendingRuntimeAccess[0] != null || !isCurrentSitePermission(request)) {
            denySitePermission(request)
            return
        }
        pendingRuntimeAccess[0] = request
        try {
            sitePermissionLauncher.launch(request.androidPermissions.toTypedArray())
        } catch (_: Exception) {
            pendingRuntimeAccess[0] = null
            request.finish(false)
        }
    }
    val persistOnStop = remember { arrayOfNulls<() -> Unit>(1) }
    androidx.compose.runtime.LaunchedEffect(loginCapture, captureGen) {
        val cap = loginCapture ?: return@LaunchedEffect
        while (true) {
            val wait = cap.nextExpiryIn() ?: break
            kotlinx.coroutines.delay(wait + 1)
            cap.prune()
        }
    }
    DisposableEffect(lifecycleOwner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) isDefaultBrowser = com.seleneling.browser.system.DefaultBrowser.isDefault(context)
            if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP) {
                persistOnStop[0]?.invoke()
                savePrompt = null
            }
            if (e == androidx.lifecycle.Lifecycle.Event.ON_DESTROY) cancelPendingWebAccess()
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose {
            cancelPendingWebAccess()
            lifecycleOwner.lifecycle.removeObserver(obs)
        }
    }
    var pillFlash by remember { mutableStateOf<String?>(null) }
    /** 0.3.2：正在处理的脚本链接（「安装脚本？」面板）。 */
    var scriptSession by remember { mutableStateOf<com.seleneling.browser.ui.scripts.ScriptInstallSession?>(null) }
    /** 0.3.2：底部下载提示（开始 / 完成 / 失败，新的替换旧的）。 */
    var downloadPrompt by remember { mutableStateOf<com.seleneling.browser.download.DownloadEvent?>(null) }
    val downloader = remember { com.seleneling.browser.download.InAppDownloader.get(context) }

    var rootSize by remember { mutableStateOf(Size.Zero) }
    val collapser = remember { ChromeCollapseController(thresholdPx = with(density) { 36.dp.toPx() }) }
    /** 0.3.20：灵动工具栏展开条上的交互计数——每次触摸自增一次，重启自动收回计时。 */
    var islandInteractionTick by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val collapseAnim = remember { Animatable(0f) }
    var reserveCollapsed by remember { mutableStateOf(false) }
    var webTopLeft by remember { mutableStateOf(Offset.Zero) }
    var webSnapshot by remember { mutableStateOf<WebSnapshot?>(null) }

    val route = routes.lastOrNull()
    val glassOn = settings.liquidGlass
    val atTop = settings.toolbarPosition == ToolbarPosition.TOP
    val currentUrl = tab.url
    val pageTitle = tab.title
    val progress = tab.progress
    val hasPage = tab.hasPage
    val showHome = tab.showHome
    /** 0.3.22：菜单口径的 hasPage（主页 / 二级路由上都没有当前页面），菜单显示与点击共用。 */
    val menuHasPage = hasPage && route == null && !showHome
    val webVisible = route == null && !showHome && !showOverview
    val currentHost = AddressInput.hostOf(currentUrl)
    val scriptsAllowed = settings.scriptsAllowed(isIncognito)

    fun clearSaveCredentials() {
        savePrompt = null
        // 只清待定明文和保存卡片，不能 clear() 掉各标签导航状态，否则 generation 归零后同一页再登录不会出卡片
        loginCapture?.clearPending()
    }
    fun push(r: Route) {
        // 先隐藏原生 WebView，再呈现 app route，避免透明路由/壁纸窗口短暂透出旧网页。
        tab.webView?.visibility = android.view.View.INVISIBLE
        // 离开浏览页（设置等）时清掉保存卡片及待定明文，避免停在内存里
        clearSaveCredentials()
        routes = routes + r
    }
    fun pop() { routes = BrowserRoutes.pop(routes) }
    fun hidePageForHome(t: BrowserTab) {
        t.webView?.visibility = android.view.View.INVISIBLE
        t.showHome = true
    }

    fun persistTabs() {
        tabs.forEach { captureWebState(it) }
        if (isIncognito) return
        if (pendingRestore != null) return
        tabsStore.save(tabs, activeId, groups)
    }
    persistOnStop[0] = {
        persistTabs()
        if (!isIncognito) tabStateStore.flush(timeoutMs = 300)
    }
    val laterSwitch = remember { arrayOfNulls<(BrowserTab) -> Unit>(1) }
    val laterCapture = remember { arrayOfNulls<(android.view.View) -> android.graphics.Bitmap?>(1) }
    val laterDownload = remember { arrayOfNulls<(DownloadRequest) -> Unit>(1) }
    // 0.3.21：渲染进程消失时把 RenderProcessGoneDetail 一起透传（didCrash 区分真崩溃与被系统杀掉）。
    val laterRenderGone = remember { arrayOfNulls<(android.webkit.WebView, android.webkit.RenderProcessGoneDetail?) -> Unit>(1) }
    // 0.3.21：onCloseWindow 在 ensureWebView 里创建（closeTab 声明在它后面，直接调不到），走同一套延后绑定。
    val laterCloseTab = remember { arrayOfNulls<(BrowserTab) -> Unit>(1) }
    val laterDispatch = remember { arrayOfNulls<(com.seleneling.browser.settings.CapsuleAction) -> com.seleneling.browser.settings.CapsuleActionResult>(1) }
    val laterNavigate = remember { arrayOfNulls<(String) -> Unit>(1) }
    val laterScheduleTabState = remember { arrayOfNulls<(com.seleneling.browser.tab.BrowserTab) -> Unit>(1) }
    fun skipRestore(fromTimeout: Boolean = false) {
        val held = pendingRestore ?: return
        pendingRestore = null
        closedStore.add(held.tabs, held.savedAt.takeIf { it > 0L } ?: System.currentTimeMillis())
        held.tabs.forEach { tabStateStore.delete(it.id) }
        // 超时不算「记住」：即使勾了「记住我的选择」也不改设置
        if (!fromTimeout && restoreRemember) settingsStore.update { it.copy(restorePolicy = com.seleneling.browser.tab.RestorePolicy.CLOSE) }
        restoreRemember = false
        persistTabs()
        toast(context, "已移入最近关闭")
    }

    fun applyRestore() {
        val held = pendingRestore ?: return
        pendingRestore = null
        val keep = tabs.toList()
        val freshHome = keep.size == 1 && !keep[0].hasPage && keep[0].webView == null
        // 0.3.23：恢复询问卡片里确认的分组（groupId 指向不存在的组 → 归未分组；空组保留）。
        groups.clear()
        groups.addAll(held.groups)
        val cleanTabs = com.seleneling.browser.tab.TabGroups.sanitizeTabGroupIds(held.tabs, held.groups)
        val restored = cleanTabs.map { tabFromPersisted(it) }
        tabs.clear()
        tabs.addAll(restored)
        if (freshHome) {
            activeId = tabs.getOrNull(held.activeIndex)?.id ?: tabs.firstOrNull()?.id
        } else {
            keep.forEach { t -> if (tabs.none { it.id == t.id }) tabs += t }
            activeId = keep.lastOrNull()?.id ?: tabs.getOrNull(held.activeIndex)?.id
        }
        if (restoreRemember) settingsStore.update { it.copy(restorePolicy = com.seleneling.browser.tab.RestorePolicy.OPEN) }
        restoreRemember = false
        persistTabs()
    }

    fun openInNewTab(url: String, background: Boolean = false, incognitoWindow: Boolean = false, allowDataImage: Boolean = false) {
        val allowed = if (allowDataImage) com.seleneling.browser.contextmenu.SafeUrls.canViewImage(url)
            else com.seleneling.browser.contextmenu.SafeUrls.canOpenInTab(url)
        if (!allowed) { toast(context, com.seleneling.browser.contextmenu.SafeUrls.UNSUPPORTED); return }
        if (incognitoWindow && !isIncognito) { onOpenIncognito(url); return }
        val t = makeTab(inheritFrom = activeTab())
        t.showHome = false
        t.pendingUrl = url
        t.url = url
        t.openerId = activeTab().id
        // 0.3.23：从组内标签开出的新标签继承分组，插到组内最后一页之后（不是列表末尾）。
        if (t.groupId != null) tabs.add(TabGroups.insertIndexForGroup(tabs, t.groupId!!), t) else tabs += t
        if (background) {
            persistTabs()
            backgroundHintId = t.id
        } else {
            laterSwitch[0]?.invoke(t)
        }
        showOverview = false
        routes = emptyList()
    }

    fun attachContextMenu(t: BrowserTab, view: android.webkit.WebView) {
        val bridge = hitBridges.getOrPut(t.id) { com.seleneling.browser.contextmenu.HitBridge() }
        com.seleneling.browser.contextmenu.HitBridge.attach(view, bridge)
        view.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN,
                android.view.MotionEvent.ACTION_MOVE,
                android.view.MotionEvent.ACTION_POINTER_DOWN,
                -> islandUserScrollRef[0] = true
                android.view.MotionEvent.ACTION_UP,
                android.view.MotionEvent.ACTION_CANCEL,
                -> {
                    // 单击或取消手势未触发滚动时，短延时复核 scrollY 未变则立即复位，避免后续布局等待 600ms
                    val yAtEnd = v.scrollY
                    v.postDelayed({
                        if (t.id == activeId && v.scrollY == yAtEnd) islandUserScrollRef[0] = false
                    }, 120L)
                }
            }
            if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
                bridge.onTouchDown(e.x, e.y)
            }
            if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN || e.actionMasked == android.view.MotionEvent.ACTION_MOVE) {
                contextTouch = androidx.compose.ui.geometry.Offset(e.rawX, e.rawY)
            }
            false
        }
        view.setOnLongClickListener { v ->
            val hit = (v as android.webkit.WebView).hitTestResult
            val type = hit.type
            if (type == android.webkit.WebView.HitTestResult.EDIT_TEXT_TYPE) return@setOnLongClickListener false
            val js = bridge.consume()
            if (com.seleneling.browser.contextmenu.PageHits.isEditableOrPlainText(type, js)) return@setOnLongClickListener false
            val page = com.seleneling.browser.contextmenu.PageHits.merge(type, hit.extra, js, v.url) ?: return@setOnLongClickListener false
            v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            if (contextTouch == null) {
                val loc = IntArray(2); v.getLocationInWindow(loc)
                // 0.3.6：条带位移改回布局 padding，getLocationInWindow 已含顶边，不再另加偏移。
                contextTouch = androidx.compose.ui.geometry.Offset(
                    loc[0] + v.width / 2f,
                    loc[1] + v.height * 0.35f,
                )
            }
            contextBackdrop = laterCapture[0]?.invoke(v)
            val engine = activeSearchEngine
            val model = com.seleneling.browser.contextmenu.ContextMenus.build(
                page,
                incognito = isIncognito,
                imageSearchAvailable = com.seleneling.browser.contextmenu.ImageSearch.available(engine.name, settingsStore.current.customSearchTemplate),
                pipAvailable = true,
                playbackRate = 1.0,
            )
            showSpeedPicker = false
            contextMenu = model
            true
        }
    }

    fun captureWindow(from: android.view.View): android.graphics.Bitmap? {
        val root = (context as? android.app.Activity)?.window?.decorView ?: from.rootView ?: return null
        if (root.width <= 0 || root.height <= 0) return null
        return runCatching {
            val bmp = android.graphics.Bitmap.createBitmap(root.width, root.height, android.graphics.Bitmap.Config.ARGB_8888)
            val c = android.graphics.Canvas(bmp)
            root.draw(c)
            bmp
        }.getOrNull()
    }

    fun handleContextAction(action: com.seleneling.browser.contextmenu.MenuAction) {
        val model = contextMenu ?: return
        val hit = model.hit
        fun copy(text: String?) {
            if (text.isNullOrBlank()) return
            val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("落月", text))
            toast(context, "已复制")
        }
        fun share(text: String?, title: String = "分享") {
            val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                type = "text/plain"; putExtra(android.content.Intent.EXTRA_TEXT, text.orEmpty()); putExtra(android.content.Intent.EXTRA_SUBJECT, title)
            }
            runCatching { context.startActivity(android.content.Intent.createChooser(send, title)) }
                .onFailure { toast(context, "暂时无法分享") }
        }
        fun viewUri(uri: String) {
            runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(uri))) }
                .onFailure { toast(context, "没有应用可以打开") }
        }
        fun download(url: String?, mime: String? = null, pictures: Boolean = false) {
            if (url.isNullOrBlank()) return
            val ok = if (pictures) com.seleneling.browser.contextmenu.SafeUrls.canSaveImage(url)
                else com.seleneling.browser.contextmenu.SafeUrls.canDownload(url)
            if (!ok) { toast(context, com.seleneling.browser.contextmenu.SafeUrls.UNSUPPORTED); return }
            val ua = defaultUserAgent ?: activeTab().webView?.settings?.userAgentString
            laterDownload[0]?.invoke(
                com.seleneling.browser.download.DownloadRequest(
                    url = url, userAgent = ua, mimeType = mime, referer = hit.pageUrl, isIncognito = isIncognito,
                    folder = if (pictures) com.seleneling.browser.download.DownloadFolder.PICTURES else com.seleneling.browser.download.DownloadFolder.DOWNLOADS,
                ),
            )
        }
        when (action) {
            com.seleneling.browser.contextmenu.MenuAction.OPEN_NEW_TAB -> hit.linkUrl?.let { openInNewTab(it) }
            com.seleneling.browser.contextmenu.MenuAction.OPEN_BACKGROUND -> hit.linkUrl?.let { openInNewTab(it, background = true) }
            com.seleneling.browser.contextmenu.MenuAction.OPEN_INCOGNITO -> hit.linkUrl?.let { openInNewTab(it, incognitoWindow = true) }
            com.seleneling.browser.contextmenu.MenuAction.COPY_LINK, com.seleneling.browser.contextmenu.MenuAction.COPY_LINK_TEXT ->
                copy(if (action == com.seleneling.browser.contextmenu.MenuAction.COPY_LINK_TEXT) hit.linkText else hit.linkUrl)
            com.seleneling.browser.contextmenu.MenuAction.SHARE_LINK -> share(hit.linkUrl, hit.displayTitle)
            com.seleneling.browser.contextmenu.MenuAction.ADD_BOOKMARK -> {
                val url = hit.linkUrl ?: return
                bookmarkRepo.add(hit.displayTitle.ifBlank { url }, url, favorite = false)
                toast(context, "已添加到书签")
            }
            com.seleneling.browser.contextmenu.MenuAction.DOWNLOAD_LINK -> download(hit.linkUrl)
            com.seleneling.browser.contextmenu.MenuAction.SAVE_IMAGE -> download(hit.imageUrl, pictures = true)
            com.seleneling.browser.contextmenu.MenuAction.VIEW_IMAGE -> hit.imageUrl?.let { openInNewTab(it, allowDataImage = true) }
            com.seleneling.browser.contextmenu.MenuAction.COPY_IMAGE_URL -> copy(hit.imageUrl)
            com.seleneling.browser.contextmenu.MenuAction.SEARCH_IMAGE -> {
                val u = com.seleneling.browser.contextmenu.ImageSearch.urlFor(
                    activeSearchEngine.name, hit.imageUrl.orEmpty(), settings.customSearchTemplate,
                )
                if (u != null) openInNewTab(u) else toast(context, "当前搜索引擎不支持以图搜图")
            }
            com.seleneling.browser.contextmenu.MenuAction.OPEN_LINK_FROM_IMAGE -> hit.linkUrl?.let { openInNewTab(it) }
            com.seleneling.browser.contextmenu.MenuAction.SAVE_VIDEO, com.seleneling.browser.contextmenu.MenuAction.SAVE_AUDIO -> download(hit.mediaUrl)
            com.seleneling.browser.contextmenu.MenuAction.PLAY_NEW_TAB, com.seleneling.browser.contextmenu.MenuAction.PLAY_AUDIO_NEW_TAB ->
                (hit.mediaUrl ?: hit.pageUrl)?.let { openInNewTab(it) }
            com.seleneling.browser.contextmenu.MenuAction.COPY_MEDIA_URL, com.seleneling.browser.contextmenu.MenuAction.COPY_AUDIO_URL -> copy(hit.mediaUrl)
            com.seleneling.browser.contextmenu.MenuAction.SHARE_MEDIA, com.seleneling.browser.contextmenu.MenuAction.SHARE_AUDIO -> share(hit.mediaUrl ?: hit.pageUrl, hit.displayTitle)
            com.seleneling.browser.contextmenu.MenuAction.COPY_IMAGE, com.seleneling.browser.contextmenu.MenuAction.SHARE_IMAGE -> {
                val url = hit.imageUrl ?: return
                toast(context, "正在准备图片…")
                scope.launch {
                    val uri = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        cacheMedia(context, url, hit.pageUrl)
                    }
                    if (uri == null) { toast(context, "无法获取这张图片"); return@launch }
                    if (action == com.seleneling.browser.contextmenu.MenuAction.COPY_IMAGE) {
                        val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        cm.setPrimaryClip(android.content.ClipData.newUri(context.contentResolver, "image", uri))
                        toast(context, "已复制图片")
                    } else {
                        val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                            type = "image/*"; putExtra(android.content.Intent.EXTRA_STREAM, uri); addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        runCatching { context.startActivity(android.content.Intent.createChooser(send, "分享图片")) }
                            .onFailure { toast(context, "暂时无法分享") }
                    }
                }
            }
            com.seleneling.browser.contextmenu.MenuAction.PIP -> {
                val src = hit.mediaUrl?.replace("\\", "\\\\")?.replace("'", "\\'") ?: ""
                val js = """
                    (function(){
                      var nodes=document.querySelectorAll('video');
                      var v=null;
                      for (var i=0;i<nodes.length;i++){
                        var s=nodes[i].currentSrc||nodes[i].src||'';
                        if(!v) v=nodes[i];
                        if('$src' && s.indexOf('$src')>=0) { v=nodes[i]; break; }
                      }
                      if(!v) return 'none';
                      v.requestPictureInPicture().catch(function(e){ return e.message; });
                      return 'ok';
                    })()
                """.trimIndent()
                activeTab().webView?.evaluateJavascript(js) { r ->
                    if (r != null && r.contains("none")) toast(context, "当前页面不支持画中画")
                }
            }
            com.seleneling.browser.contextmenu.MenuAction.PLAYBACK_SPEED -> { showSpeedPicker = true; return }
            com.seleneling.browser.contextmenu.MenuAction.CALL,
            com.seleneling.browser.contextmenu.MenuAction.EMAIL,
            com.seleneling.browser.contextmenu.MenuAction.OPEN_MAP,
            com.seleneling.browser.contextmenu.MenuAction.SMS -> hit.specialUrl?.let { viewUri(it) }
            com.seleneling.browser.contextmenu.MenuAction.COPY_SPECIAL -> copy(hit.specialUrl)
        }
        contextMenu = null
        showSpeedPicker = false
        contextBackdrop = null
    }

    fun refreshSnapshot() {
        val view = activeTab().webView ?: return
        // WebView 回调持有首次组合的闭包：这里只读 store / state，不读组合期的普通 val
        if (!settingsStore.current.liquidGlass || !GlassConfig(true).blurSupported || view.visibility != View.VISIBLE) return
        captureBlurredSnapshot(view)?.let {
            webSnapshot = WebSnapshot(it, webTopLeft, Size(view.width.toFloat(), view.height.toFloat()))
        }
    }

    /** 0.3.2：采样胶囊下方网页亮度（滚动中节流 200ms；加载完 / 滚动停下强制采一次）。 */
    fun sampleIsland(force: Boolean) {
        if (!settingsStore.current.dynamicToolbarActive) return
        val view = activeTab().webView ?: return
        val pill = islandPill ?: return
        if (view.visibility != View.VISIBLE || !view.isAttachedToWindow) return
        if (!com.seleneling.browser.ui.chrome.IslandLuminanceSampler.due(force = force)) return
        val bandPx = islandPill?.let { it.bottom + com.seleneling.browser.ui.chrome.IslandLayout.PAGE_GAP_DP * density.density } ?: 0f
        val underStrip = islandExpandProgressRef[0] <= 0f
        if (bandPx > 0f && underStrip) {
            // 网页已铺到条带下：采胶囊区域亮度，只给状态栏图标用。绝不取顶边像素平均去涂条带。
            com.seleneling.browser.ui.chrome.IslandLuminanceSampler.sample(
                view, pill.left - webTopLeft.x, pill.top - webTopLeft.y, pill.width, pill.height,
            )?.let { islandLum = it }
        } else {
            // 静止：条带空隙只用 CSS 纯色亮度。
            val band = com.seleneling.browser.ui.chrome.IslandTransparent.restBandColor(pageCssBg, themeIsDarkRef[0])
            islandLum = com.seleneling.browser.ui.chrome.IslandTransparent.relativeLuminance(pageCssBg ?: band)
        }
    }

    fun captureThumbnail(t: BrowserTab) {
        val view = t.webView ?: return
        if (t.showHome || !t.hasPage || !view.isAttachedToWindow || view.visibility != View.VISIBLE) return
        captureViewSnapshot(view, 3)?.let { t.thumbnail = it }
    }

    fun closeFind() {
        finder.dismiss()
        showFind = false
        keyboard?.hide()
        focusManager.clearFocus()
        activeTab().webView?.requestFocus()
    }

    fun stopEditing() {
        editing = false
        pendingQuickEngine = null
        keyboard?.hide()
        focusManager.clearFocus()
    }

    fun shareLink(text: String, title: String = "分享") {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            putExtra(Intent.EXTRA_SUBJECT, title)
        }
        runCatching { context.startActivity(Intent.createChooser(send, title)) }
            .onFailure { toast(context, "暂时无法分享") }
    }
    fun sharePage() {
        if (!hasPage) return
        shareLink(currentUrl, pageTitle.ifBlank { "分享网页" })
    }

    /** 当前标签 + 目标网址的身份判定（菜单电脑模式 / 始终电脑版策略 / 站点规则）。 */
    fun resolveIdentity(t: BrowserTab, url: String?): ResolvedIdentity {
        return IdentityResolver.resolve(
            host = AddressInput.hostOf(url),
            settings = IdentitySettings(
                desktopModeForCurrentTab = t.desktopMode || settingsStore.current.desktopModePolicy == DesktopModePolicy.ALWAYS,
            ),
            // 0.3.22：桌面版 UA 的 Chrome 版本号取设备 WebView 真实版本，别再写死 131。
            chromeMajor = UserAgentPresets.chromeMajorFromUserAgent(defaultUserAgent) ?: "131",
        )
    }

    fun applyIdentity(t: BrowserTab, view: WebView, url: String?) {
        DesktopModeApplier.apply(view, resolveIdentity(t, url), defaultUserAgent.orEmpty())
    }

    fun syncNavigation(t: BrowserTab, view: WebView) {
        t.canGoBack = view.canGoBack()
        t.canGoForward = view.canGoForward()
        t.url = view.url.orEmpty()
        // 0.3.9：用户已回主页时，WebView 回调不得把页面再揭开（切后台再回来 / 从新界面返回会复现已关页面）。
        if (com.seleneling.browser.tab.TabHomePolicy.shouldRevealFromNavigation(t.showHome)
            && !t.url.startsWith("about:blank") && t.url.isNotBlank()) t.showHome = false
    }

    fun ensureDownloadPermissions() {
        val activity = context.findActivity() ?: return
        val need = buildList {
            if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q &&
                androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED
            ) add(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
            if (android.os.Build.VERSION.SDK_INT >= 33 &&
                androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
            ) add(android.Manifest.permission.POST_NOTIFICATIONS)
        }
        if (need.isNotEmpty() && !downloadPermissionAsked) {
            downloadPermissionAsked = true
            androidx.core.app.ActivityCompat.requestPermissions(activity, need.toTypedArray(), 0x32)
        }
    }

    fun startConfirmedDownload(item: DownloadItem, request: DownloadRequest) {
        ensureDownloadPermissions()
        val error = downloads.start(item, request, keepFromIncognito = request.isIncognito)
        // 0.3.2：http(s) 的开始 / 完成 / 失败由底部下载提示显示；data: 当场写完，直接给完成提示
        if (error != null) toast(context, error)
        else downloads.store.get(item.id)?.takeIf { it.status == com.seleneling.browser.download.DownloadStatus.COMPLETED }
            ?.let { if (settingsStore.current.notifyOnDownloadComplete) downloadPrompt = com.seleneling.browser.download.DownloadEvent.Completed(it) }
    }

    fun handleDownload(request: DownloadRequest) {
        val decision = downloads.prepare(request)
        val item = when (decision) {
            is DownloadEnqueueDecision.Enqueue -> decision.item
            is DownloadEnqueueDecision.NeedsDangerPrompt -> decision.item
            is DownloadEnqueueDecision.NeedsIncognitoKeepPrompt -> decision.item
            is DownloadEnqueueDecision.NeedsMobileDataConfirm -> decision.item
            is DownloadEnqueueDecision.Rejected -> { toast(context, decision.reason); return }
        }
        val notes = buildList {
            if (request.isIncognito) add(com.seleneling.browser.download.DownloadSheetInfo.INCOGNITO_NOTE)
            if (decision is DownloadEnqueueDecision.NeedsMobileDataConfirm) add(com.seleneling.browser.download.DownloadSheetInfo.mobileNote(request.contentLength ?: 0L))
        }
        val ui = com.seleneling.browser.ui.downloads.DownloadSheetUi(
            item.fileName, item.mimeType, request.contentLength?.takeIf { it > 0 }, item.url, request.referer, notes,
        )
        pendingSheet = Triple(item, request, ui)
        // 触发时没有大小：后台发一次 HEAD 取 Content-Length（2.5s 超时），面板先显示「大小未知」不等待
        if (ui.sizeBytes == null && (item.url.startsWith("http://", true) || item.url.startsWith("https://", true))) {
            scope.launch {
                val len = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    com.seleneling.browser.download.DownloadSheetInfo.probeLength(
                        item.url,
                        com.seleneling.browser.download.DownloadHeaders(request.userAgent, runCatching { CookieManager.getInstance().getCookie(item.url) }.getOrNull(), request.referer),
                        cookieFor = { u -> runCatching { CookieManager.getInstance().getCookie(u) }.getOrNull() },
                    )
                }
                val cur = pendingSheet
                if (len != null && cur != null && cur.first.id == item.id) {
                    pendingSheet = Triple(cur.first.copy(totalBytes = len), cur.second, cur.third.copy(sizeBytes = len))
                }
            }
        }
    }

    val openNormallyRef = remember { arrayOfNulls<(WebView?, String, String?) -> Unit>(1) }

    fun startScriptLink(view: WebView?, url: String, kind: com.seleneling.browser.script.ScriptLinkKind, referer: String?) {
        scriptSession?.cancel()
        val ua = view?.settings?.userAgentString ?: defaultUserAgent
        val s = com.seleneling.browser.ui.scripts.ScriptInstallSession(url, kind, referer, ua)
        scriptSession = s
        s.start(context, scriptStore, scope) {
            if (scriptSession === s) scriptSession = null
            openNormallyRef[0]?.invoke(view, url, referer)
        }
    }

    fun reportWebViews() = onWebViewsChanged(tabs.mapNotNull { it.webView })

    /** 0.3.7：应用发起的新地址加载，loadUrl 当下就盖住旧页残留画面（见 NavCover）。 */
    fun coverLoad(t: BrowserTab, newUrl: String? = null) {
        val current = t.webView?.url ?: t.url
        if (newUrl != null && com.seleneling.browser.tab.NavCover.sameDocument(current, newUrl)) return
        loginCapture?.onLoadInitiated(t.id)
        t.navCover = t.navCover.beginLoad(android.os.SystemClock.uptimeMillis(), fromUrl = current, targetUrl = newUrl)
        // 0.3.20：新导航开始，进度从 0 起（旧页残留的 1.0 会在新导航一开始就把进度条藏起来）。
        t.progress = 0f
        if (t.id == activeId) webSnapshot = null
    }

    /** 0.3.7：前进 / 后退先不盖（缓存命中）；刷新始终不盖。 */
    fun expectNav(t: BrowserTab, intent: com.seleneling.browser.tab.NavCover.NavIntent) {
        t.navCover = t.navCover.expect(intent, android.os.SystemClock.uptimeMillis())
    }

    /**
     * 0.3.20：下拉刷新（胶囊本体 + 把手区）共用的「页面在顶部」门：根 WebView 与内嵌滚动
     * 容器都在顶部，且 JS 报告的本次触点滚动位置也在顶部。任一不满足都不刷新。
     */
    fun capsuleCanPullRefresh(): Boolean {
        val at = activeTab()
        val v = at.webView
        return v != null && v.scrollY <= 0 && !v.canScrollVertically(-1) &&
            pageScrollYRef[0] <= 0 && (hitBridges[at.id]?.atTopForPull() != false)
    }
    fun webViewLiveCanGoBack(v: WebView): Boolean =
        v.canGoBack() || runCatching { v.copyBackForwardList().currentIndex > 0 }.getOrDefault(false)
    fun webViewLiveCanGoForward(v: WebView): Boolean =
        v.canGoForward() || runCatching { val l = v.copyBackForwardList(); l.currentIndex >= 0 && l.currentIndex < l.size - 1 }.getOrDefault(false)
    fun liveCanGoBack(t: BrowserTab): Boolean =
        com.seleneling.browser.tab.TabBackPolicy.liveCanGoBack(t.canGoBack, t.webView?.let(::webViewLiveCanGoBack))
    fun liveCanGoForward(t: BrowserTab): Boolean =
        com.seleneling.browser.tab.TabBackPolicy.liveCanGoForward(t.canGoForward, t.webView?.let(::webViewLiveCanGoForward))
    val tabStateSaveHandler = remember { android.os.Handler(android.os.Looper.getMainLooper()) }
    val tabStateSaveTasks = remember { java.util.concurrent.ConcurrentHashMap<String, Runnable>() }
    fun cancelPendingTabStateSave(tabId: String) {
        tabStateSaveTasks.remove(tabId)?.let { tabStateSaveHandler.removeCallbacks(it) }
    }
    fun schedulePersistTabState(t: BrowserTab) {
        if (isIncognito || t.isIncognito) return
        val id = t.id
        tabStateSaveTasks.remove(id)?.let { tabStateSaveHandler.removeCallbacks(it) }
        val task = Runnable {
            tabStateSaveTasks.remove(id)
            tabs.firstOrNull { it.id == id }?.let { captureWebState(it) }
        }
        tabStateSaveTasks[id] = task
        tabStateSaveHandler.postDelayed(task, 400L)
    }
    laterScheduleTabState[0] = { schedulePersistTabState(it) }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            tabStateSaveTasks.values.forEach { tabStateSaveHandler.removeCallbacks(it) }
            tabStateSaveTasks.clear()
        }
    }
    fun goForwardIn(t: BrowserTab) { t.webView?.let { expectNav(t, com.seleneling.browser.tab.NavCover.NavIntent.HISTORY); it.goForward() } }
    fun reloadIn(t: BrowserTab) {
        // 0.3.22：手动刷新是新的一轮——自动重载预算清零（与自动重载分开记）。
        t.navCover = t.navCover.resetAutoReloads()
        t.webView?.let { expectNav(t, com.seleneling.browser.tab.NavCover.NavIntent.RELOAD); it.reload() }
    }
    fun stopIn(t: BrowserTab) { t.navCover = t.navCover.onStop(); t.webView?.stopLoading() }

    /** 0.3.7：登录后的跳转 → 需要时弹保存卡片（设计稿 42）。只在当前标签、https、普通窗口。 */
    fun offerSave(t: BrowserTab, c: com.seleneling.browser.vault.CapturedLogin) {
        if (isIncognito || !settingsStore.current.askSavePasswords || t.id != activeId) return
        val vault = runCatching { vaultLazy.value }.getOrNull() ?: return
        val check = runCatching { vault.check(c.origin, c.username, c.password) }.getOrNull() ?: return
        val update = when (check) {
            com.seleneling.browser.vault.SaveCheck.NEW -> false
            com.seleneling.browser.vault.SaveCheck.UPDATE -> true
            else -> return
        }
        savePrompt = c to com.seleneling.browser.ui.vault.SavePromptUi(c.host, c.pageUrl, c.username, c.password, update)
    }

    /**
     * 0.3.19：当前页有已保存账号时，显示底部账号条（与保存卡片互斥）。
     * 门控复用 askSavePasswords（关掉保存询问即关掉填充提示）；隐身永不显示。
     */
    /**
     * 0.3.20：只在页面确实有登录表单时才显示已保存账号的胶囊。
     * 先查保险箱（有账号才继续），再用 [com.seleneling.browser.vault.LoginFill.buildProbeScript]
     * 异步探测页面 DOM 是否有可见密码框，回调返回 true 才置 [fillOffer]。回调里校验
     * 标签与 origin，过期回调丢弃；同一 origin 且胶囊已在显示时不再重复探测；
     * 只在页面加载完成 / 导航时触发一次，不轮询。
     */
    fun refreshFillOffer(t: BrowserTab) {
        if (t.id != activeId) return
        if (isIncognito || !settingsStore.current.askSavePasswords) { fillOffer = null; return }
        val vault = runCatching { vaultLazy.value }.getOrNull() ?: run { fillOffer = null; return }
        val url = loginCapture?.currentUrl(t.id) ?: t.url
        val origin = com.seleneling.browser.vault.VaultOrigins.of(url) ?: run { fillOffer = null; return }
        val entries = com.seleneling.browser.vault.LoginFill.offerFor(url, isIncognito, vault)
        if (entries.isEmpty()) { fillOffer = null; return }
        // 同一 origin 且胶囊已在显示，不再重复探测（SPA 多次导航 / onNavigation 与 onPageFinished 各调一次）。
        if (fillOffer != null && fillOffer?.firstOrNull()?.origin == origin) return
        val view = t.webView ?: run { fillOffer = null; return }
        view.evaluateJavascript(com.seleneling.browser.vault.LoginFill.buildProbeScript()) { result ->
            // 回调执行时再读一次 activeId（委托属性不能 smart cast，先取到局部 val）。
            val currentActiveId = activeId ?: return@evaluateJavascript
            val currentUrl = loginCapture?.currentUrl(t.id) ?: t.url
            val decision = com.seleneling.browser.vault.LoginFill.resolveProbeResult(
                tabId = t.id,
                activeTabId = currentActiveId,
                probedOrigin = origin,
                currentUrl = currentUrl,
                probeResult = result,
                entries = entries,
            ) ?: return@evaluateJavascript // 过期回调，丢弃，不动 fillOffer
            fillOffer = decision.ifEmpty { null }
        }
    }

    /**
     * 0.3.19：点底部账号条 → 验证后自动填充。
     * 30 秒内刚验证过免验证（复用 [VaultSession.lock.revealAllowed]）；否则弹系统
     * 指纹 / 锁屏验证（指纹开关开则指纹 + 锁屏兜底）。验证通过才解密、注入、记最近使用。
     */
    fun fillWith(entry: com.seleneling.browser.vault.VaultEntry) {
        val t = activeTab()
        val view = t.webView ?: return
        val vault = runCatching { vaultLazy.value }.getOrNull() ?: return
        fun doFill() {
            val ok = runCatching {
                com.seleneling.browser.vault.LoginFill.fill(vault, entry) { script ->
                    view.evaluateJavascript(script, null)
                }
            }.getOrDefault(false)
            if (ok) {
                fillOffer = null
                toast(context, "已填充账号密码")
            } else {
                toast(context, "填充失败")
            }
        }
        if (com.seleneling.browser.ui.vault.VaultSession.lock.revealAllowed()) { doFill(); return }
        val act = context.findFragmentActivity() ?: return
        com.seleneling.browser.vault.VaultAuthenticator.authenticate(
            act, "填充账号密码", entry.host, settingsStore.current.vaultFingerprint,
        ) { ok ->
            if (!ok) return@authenticate
            com.seleneling.browser.ui.vault.VaultSession.lock.onVerified()
            doFill()
        }
    }

    fun injectWebRtc(view: WebView) {
        if (com.seleneling.browser.script.ScriptRuntime.documentStartScriptSupported()) {
            runCatching {
                androidx.webkit.WebViewCompat.addDocumentStartJavaScript(
                    view, com.seleneling.browser.privacy.WebRtcShield.SCRIPT, setOf("*"),
                )
            }
        } else {
            view.evaluateJavascript(com.seleneling.browser.privacy.WebRtcShield.SCRIPT, null)
        }
    }

    fun capturePageSource(t: BrowserTab = activeTab()) {
        val v = t.webView ?: return
        val url = t.url
        val title = t.title
        v.evaluateJavascript(com.seleneling.browser.source.ViewSource.CAPTURE_JS) { raw ->
            scope.launch(kotlinx.coroutines.Dispatchers.Default) {
                val src = com.seleneling.browser.source.ViewSource.fromJsResult(raw, url, title)
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                    pageSource = src
                    push(Route.ViewSource)
                }
            }
        }
    }

    /** 按需为标签创建 WebView（恢复的标签首次切到前台才创建）。 */
    fun ensureWebView(t: BrowserTab): WebView {
        t.webView?.let { return it }
        val view = createBrowserWebView(
            context = context,
            isIncognito = isIncognito,
            session = session,
            blocker = blocker,
            protectionActive = { host -> settingsStore.current.isProtectionActive(host) },
            blockThirdPartyCookiesInIncognito = settingsStore.current.incognitoBlockThirdPartyCookies,
            contentPrefs = { settingsStore.current.let { WebContentPrefs(it.nightMode, it.noImages, it.textZoom) } },
            adblock = { com.seleneling.browser.privacy.adblock.AdblockEngine.get(context) },
            pageUrlForAdblock = { t.url },
            blockWebRtc = { settingsStore.current.blockWebRtc },
            desktopViewportActive = { url -> resolveIdentity(t, url).useDesktopViewport },
            cb = WebCallbacks(
                onBlocked = { hosts -> t.blockedHosts = hosts },
                onAdblockHit = { t.adblockBlockedCount += 1 },
                onFileChooserRequest = { view, callback, params ->
                    if (t.id != activeId || t.webView !== view || view.url.isNullOrBlank()) {
                        callback.onReceiveValue(null)
                    } else {
                        fileChooserCoordinator.submit(PendingFileChooser(view, params, view.url.orEmpty(), callback))
                    }
                },
                onWebPermissionRequest = { view, request -> requestWebMediaPermission(view, request) },
                onWebPermissionRequestCanceled = { view, request ->
                    pendingSiteAccess?.takeIf { it.webView === view && it.mediaRequest === request }?.let(::denySitePermission)
                    pendingRuntimeAccess[0]?.takeIf { it.webView === view && it.mediaRequest === request }?.let(::denySitePermission)
                },
                onGeolocationPermissionsRequest = { view, origin, callback -> requestWebGeolocation(view, origin, callback) },
                onCancelWebAccess = { view -> cancelPendingWebAccess(view) },
                onProgress = {
                    t.progress = it
                    if (it >= 0.99f) t.navCover = t.navCover.onProgress(it, t.webView?.url, android.os.SystemClock.uptimeMillis())
                },
                onTitle = { title ->
                    t.title = title
                    if (!isIncognito) t.webView?.url?.let { historyRepo.updateTitle(it, title) }
                },
                onThemeColor = { parsed -> t.themeTint = parsed },
                onNavigation = { v ->
                    syncNavigation(t, v)
                    loginCapture?.onNavigated(t.id, v.url)?.let { offerSave(t, it) }
                    refreshFillOffer(t)
                },
                onPageStart = { url ->
                    // 0.3.22：标签内首次用户导航（已提交页面出发去往新地址）即清掉 openerId，
                    // 此后后退到头不再关掉本标签跳回来源标签。
                    if (!t.isPopupWindow && com.seleneling.browser.tab.TabBackPolicy.shouldClearOpener(t.openerId, t.hasCommittedPage, url, t.url)) {
                        t.openerId = ""
                        persistTabs()
                    }
                    t.adblockBlockedCount = 0
                    t.navCover = t.navCover.onPageStarted(android.os.SystemClock.uptimeMillis())
                    // 0.3.20：新导航开始，进度从 0 起。
                    t.progress = 0f
                    loginCapture?.onPageStarted(t.id, url)
                    translators[t.id]?.resetOnNavigation()
                    hitBridges[t.id]?.onNavigation()
                    t.webView?.let { v ->
                        com.seleneling.browser.contextmenu.HitBridge.inject(v)
                        if (settingsStore.current.blockWebRtc &&
                            !com.seleneling.browser.script.ScriptRuntime.documentStartScriptSupported()) {
                            v.evaluateJavascript(com.seleneling.browser.privacy.WebRtcShield.SCRIPT, null)
                        }
                    }
                    if (savePrompt?.first?.tabId == t.id) savePrompt = null
                    if (t.id == activeId) fillOffer = null
                    if (t.id == activeId) {
                        collapser.reset()
                        pageScrollYRef[0] = 0
                        if (showFind) closeFind()
                        pageCssBg = null
                    }
                    t.renderCrashed = false
                    t.renderKilled = false
                },
                onPageFinished = { v, url ->
                    val finishedUrlEarly = url ?: v.url
                    // 0.3.22：真实页面提交完成，该标签此后出发的导航即“用户导航”。
                    if (!finishedUrlEarly.isNullOrBlank() && !finishedUrlEarly.startsWith("about:blank")) t.hasCommittedPage = true
                    t.navCover = t.navCover.onPageFinished(finishedUrlEarly, v.url, android.os.SystemClock.uptimeMillis())
                    v.invalidate()
                    v.postInvalidateOnAnimation()
                    if (!isIncognito && url != null) { // 隐身不写历史（IncognitoPolicy.shouldRecordHistory）
                        historyRepo.record(url, v.title.orEmpty())
                    }
                    t.scripts?.onPageFinished()
                    com.seleneling.browser.contextmenu.HitBridge.inject(v)
                    val finishedUrl = url ?: v.url
                    loginCapture?.onPageFinished(t.id, finishedUrl)
                    // 仅当设备没有 document-start 脚本时，在当前导航的最终文档上补注入（晚到的旧页 finished 已被 coordinator 忽略）
                    if (loginCapture != null && !loginCapture.awaitingStart(t.id)
                        && settingsStore.current.askSavePasswords
                        && com.seleneling.browser.vault.LoginCaptureBridge.needsFinishInject(v)
                        && com.seleneling.browser.vault.LoginCaptureBridge.shouldInject(finishedUrl)
                    ) {
                        runCatching { v.evaluateJavascript(com.seleneling.browser.vault.LoginCaptureBridge.SCRIPT, null) }
                    }
                    val trAuto = translators[t.id]
                    if (trAuto != null && trAuto.shouldAutoTranslateNextPage() && !trAuto.isActive()
                        && finishedUrl != null && (finishedUrl.startsWith("http://") || finishedUrl.startsWith("https://"))
                    ) {
                        trAuto.start(v, finishedUrl)
                    }
                    if (t.pendingScrollY > 0) {
                        val y = t.pendingScrollY; t.pendingScrollY = 0
                        v.post {
                            v.scrollTo(0, y)
                            if (t.id == activeId) pageScrollYRef[0] = v.scrollY
                        }
                    }
                    if (t.id == activeId) v.postDelayed({
                        refreshIslandRange(v)
                        refreshSnapshot()
                        sampleIsland(force = true)
                    }, 300)
                    persistTabs()
                    refreshFillOffer(t)
                },
                onDownload = { t.navCover = t.navCover.abort(); handleDownload(it.copy(isIncognito = isIncognito)) },
                onScrollSettled = {
                    if (t.id == activeId) {
                        islandUserScrollRef[0] = false
                        refreshIslandRange(t.webView)
                        refreshSnapshot()
                        sampleIsland(force = true)
                    }
                },
                onScroll = { dy, top, bottom ->
                    if (t.id == activeId) {
                        val previousScrollY = pageScrollYRef[0]
                        pageScrollYRef[0] = t.webView?.scrollY ?: 0
                        val fromRelayout = islandRelayoutGuard[0]
                        if (fromRelayout) islandRelayoutGuard[0] = false
                        islandPageSnap.value = islandPageSnap.value.onScroll(
                            pageScrollYRef[0].toFloat(),
                            islandDensityRef[0],
                            islandCanCollapseRef[0],
                            userDriven = islandUserScrollRef[0] && !fromRelayout,
                            fromRelayout = fromRelayout,
                            updateScrollBaseline = false,
                            previousScrollYPx = previousScrollY.toFloat(),
                        )
                        collapser.onScroll(dy, top, bottom)
                        // 不在 fling/滚动热路径里同步 draw WebView；停稳后 onScrollSettled 采样。
                    }
                },
                onPageBackground = { c -> if (t.id == activeId) pageCssBg = c },
                onPageCommitVisible = { url ->
                    t.navCover = t.navCover.onCommitVisible(url, t.webView?.url)
                    t.webView?.let { wv -> wv.invalidate(); wv.postInvalidateOnAnimation() }
                    loginCapture?.onPageCommitVisible(t.id, url)
                },
                onVisualStateReady = {
                    // 0.3.21：视觉状态已就绪，内容可在下一帧画出来——揭开盖板的主信号。
                    // 0.3.23：visual-ready 本身已是「内容可画」的信号，不再揭开后 1.2 秒
                    // 用空白探针复查——慢页面首帧多是骨架屏，1.2 秒内容还没到就判空白→
                    // 整页重载→重载又从零拉数据→再误判→再重载，一次导航最多变 3 次加载，
                    // 是全局退化点（schedulePostReadyBlankCheck / checkBlankThenReload 已删）。
                    // 空白探针只在 visual-ready 漏信号兜底触发后探一次（见 visualMissed
                    // 的 LaunchedEffect），SPA 内跳的 visual-ready 同样不进探针。
                    t.navCover = t.navCover.onVisualStateReady()
                    t.webView?.let { wv -> wv.invalidate(); wv.postInvalidateOnAnimation() }
                },
                onCreateWindow = { _, isUserGesture, resultMsg ->
                    // 仅接受明确用户手势触发的窗口，避免脚本/广告自动创建无限标签。
                    if (isUserGesture) {
                        // 0.3.21：target=_blank / window.open()——建新标签页，把新 WebView 交给 transport。
                        // 目标地址由 transport 驱动新 WebView 加载，建标签时还不知道，不做 SafeUrls 校验
                        // （后续导航仍走 shouldOverrideUrlLoading）。
                        val nt = makeTab(inheritFrom = t)
                        nt.showHome = false
                        // makeTab 可能带上自定义新标签页地址；窗口的地址由 transport 驱动加载，
                        // 必须清掉 pendingUrl，否则 ensureWebView 会先加载新标签页地址、与 transport 打架。
                        nt.pendingUrl = null
                        nt.openerId = t.id
                        nt.isPopupWindow = true
                        nt.popupOpenerId = t.id
                        // 0.3.23：新窗口继承打开者分组，插到组内最后一页之后。
                        if (nt.groupId != null) tabs.add(TabGroups.insertIndexForGroup(tabs, nt.groupId!!), nt) else tabs += nt
                        val newView = ensureWebView(nt)
                        val transport = resultMsg.obj as android.webkit.WebView.WebViewTransport
                        transport.setWebView(newView)
                        resultMsg.sendToTarget()
                        laterSwitch[0]?.invoke(nt)
                        true
                    } else false
                },
                onCloseWindow = { closedView ->
                    // Closing an OAuth popup must bring its original page back to the foreground.
                    tabs.firstOrNull { it.webView === closedView }?.let { popup ->
                        val openerId = popup.popupOpenerId.takeIf { popup.isPopupWindow && it.isNotBlank() }
                        laterCloseTab[0]?.invoke(popup)
                        if (openerId != null) tabs.firstOrNull { it.id == openerId }?.let { laterSwitch[0]?.invoke(it) }
                    }
                },
                onVisitedHistory = { url ->
                    t.navCover = t.navCover.onVisitedHistory(url)
                    loginCapture?.onVisitedHistory(t.id, url)
                    laterScheduleTabState[0]?.invoke(t)
                },
                onMainFrameError = { t.navCover = t.navCover.onMainFrameError() },
                onRenderProcessGone = { view, detail -> laterRenderGone[0]?.invoke(view, detail) },
                onScriptLink = { v, url, kind, referer ->
                    // 0.3.2：.user.js / 普通 .js 主框架导航 → 不显示网页，流式读取后弹「安装脚本？」（普通 .js 没头就照常打开）
                    t.navCover = t.navCover.abort()
                    startScriptLink(v, url, kind, referer)
                    true
                },
                onExternalUrl = { _, url ->
                    when (val decision = com.seleneling.browser.nav.ExternalAppLinks.decide(
                        url,
                        com.seleneling.browser.nav.ExternalAppLinks.packageResolver(context.packageManager),
                    )) {
                        is com.seleneling.browser.nav.ExternalAppLinks.Decision.ConfirmLaunch -> {
                            externalPrompt = decision
                        }
                        is com.seleneling.browser.nav.ExternalAppLinks.Decision.FallbackUrl -> {
                            laterNavigate[0]?.invoke(decision.fallbackUrl)
                        }
                        is com.seleneling.browser.nav.ExternalAppLinks.Decision.NotInstalled -> {
                            toast(context, com.seleneling.browser.nav.ExternalAppLinks.TOAST_NOT_INSTALLED)
                        }
                        null -> Unit
                    }
                    true
                },
            ),
        )
        if (defaultUserAgent == null) defaultUserAgent = view.settings.userAgentString
        if (loginCapture != null) {
            // 每个标签只绑一次，规则 "*"；隐身不会走到这里。回调里再过滤 origin / 主框架 / 时序。
            runCatching {
                com.seleneling.browser.vault.LoginCaptureBridge.bindOnce(view, isIncognito = false) { origin, mainFrame, data ->
                    if (loginCapture.onMessage(t.id, origin, mainFrame, data)) captureGen++
                }
            }
        }
        t.scripts = ScriptRuntime(view, scriptStore).also {
            it.apply(scriptStore.scripts.value, settingsStore.current.scriptsAllowed(isIncognito))
        }
        if (settingsStore.current.blockWebRtc) injectWebRtc(view)
        val translator = com.seleneling.browser.translate.WebPageTranslator(
            client = translateClient,
            configProvider = { translateStore.current },
            keyProvider = { id -> translateStore.keyStore.readKey(id) },
            onState = { st -> tabTranslateStates[t.id] = st },
            memoryCache = translateMemory,
            isIncognito = isIncognito,
        )
        translator.attach(view)
        translators[t.id] = translator
        t.webView = view
        attachContextMenu(t, view)
        // 0.3.22：恢复的标签也要在 restoreState 触发加载前套上身份（含桌面视口脚本），
        // 否则进程被杀 / 渲染进程崩溃重建后，标签悄悄变回手机版 UA 与窄视口。
        // 待加载标签的分支下面还会再调一次 applyIdentity（按 pendingUrl 的主机判定），
        // 两次调用幂等（设置相同、视口脚本只登记一次）。
        applyIdentity(t, view, t.url.ifBlank { t.pendingUrl })
        val restored = restoreWebState(t, view)
        if (restored != null) {
            t.pendingUrl = null
            syncNavigation(t, view)
            // 0.3.22：恢复出真实页面时，该标签已有已提交页面，其后的导航即用户导航。
            if (restored.currentUrl.isNotBlank() && !restored.currentUrl.startsWith("about:blank")) t.hasCommittedPage = true
            t.canGoBack = view.canGoBack() || restored.canGoBack
            t.canGoForward = view.canGoForward() || restored.canGoForward
            if (t.url.isBlank() && restored.currentUrl.isNotBlank()) t.url = restored.currentUrl
            if (t.title.isBlank() && restored.currentTitle.isNotBlank()) t.title = restored.currentTitle
        } else if (com.seleneling.browser.tab.TabHomePolicy.shouldLoadPending(t.showHome, t.pendingUrl)) {
            val url = t.pendingUrl!!
            t.pendingUrl = null
            applyIdentity(t, view, url)
            coverLoad(t, url)
            t.deferredLoadGen += 1
            if (view.isAttachedToWindow) {
                t.deferredLoadUrl = null
                view.loadUrl(url)
            } else {
                t.deferredLoadUrl = url
                t.deferredLoadHeaders = emptyMap()
            }
        }
        reportWebViews()
        return view
    }

    /**
     * 0.3.22：从主页发起导航前记下会话边界：新页将追加到当前下标之后，
     * 其下标（当前下标 + 1）即边界，后退不得越过它回到主页前的旧页。
     * 必须在 loadUrl 之前、ensureWebView（可能恢复历史）之后调用；
     * 边界一旦记下便保留到下一次从主页发起的导航才覆盖——回主页后按前进键
     * 重新揭开该会话的页面，再后退仍受同一边界约束。
     */
    fun markHomeBoundary(t: BrowserTab) {
        val v = t.webView ?: run { t.homeBoundaryIndex = -1; return }
        t.homeBoundaryIndex = runCatching { v.copyBackForwardList().currentIndex + 1 }.getOrDefault(-1)
    }

    /** 0.3.22：应用发起的用户导航（地址栏 / 书签 / 历史 / 搜索 / 快捷引擎）即清掉 openerId。 */
    fun clearOpenerOnUserNavigation(t: BrowserTab) {
        if (t.isPopupWindow) return
        if (t.openerId.isNotBlank()) {
            t.openerId = ""
            persistTabs()
        }
    }

    /** 0.3.2：「取消」/ 普通 .js 没有用户脚本头 → 照常打开（放行一次，不再拦截）。 */
    fun openScriptLinkNormally(view: WebView?, url: String, referer: String?) {
        val t = activeTab()
        val wasHome = t.showHome
        val v = view ?: ensureWebView(t)
        com.seleneling.browser.script.ScriptLinks.allowOnce(v, url)
        if (wasHome) markHomeBoundary(t)
        clearOpenerOnUserNavigation(t)
        t.showHome = false
        val headers = referer?.takeIf { it.startsWith("http") }?.let { mapOf("Referer" to it) }.orEmpty()
        coverLoad(t, url)
        v.loadUrl(url, headers)
    }

    openNormallyRef[0] = ::openScriptLinkNormally

    fun navigate(raw: String) {
        if (pendingRestore != null) skipRestore()
        val target = AddressInput.resolve(raw, activeSearchTemplate) ?: return
        val t = activeTab()
        // 0.3.2：地址栏直接打开脚本链接也走安装面板（loadUrl 不经过 shouldOverrideUrlLoading）
        val kind = com.seleneling.browser.script.ScriptLinks.classify(target)
        if (kind != com.seleneling.browser.script.ScriptLinkKind.NONE &&
            !com.seleneling.browser.script.ScriptLinks.consumeAllowance(null, target)) {
            stopEditing()
            routes = emptyList()
            startScriptLink(t.webView, target, kind, t.webView?.url)
            return
        }
        val wasHome = t.showHome
        t.showHome = false
        routes = emptyList()
        val view = ensureWebView(t)
        if (wasHome) markHomeBoundary(t)
        clearOpenerOnUserNavigation(t)
        applyIdentity(t, view, target)
        coverLoad(t, target)
        t.deferredLoadGen += 1
        if (view.isAttachedToWindow) {
            t.deferredLoadUrl = null
            view.loadUrl(target)
        } else {
            t.deferredLoadUrl = target
            t.deferredLoadHeaders = emptyMap()
        }
        stopEditing()
    }

    /** 明确的搜索动作：始终按当前引擎模板编码关键词，不把输入当成网址打开。 */
    fun search(query: String) {
        val url = com.seleneling.browser.navigation.AddressInput.search(query, activeSearchTemplate) ?: return
        navigate(url)
    }

    fun switchTo(t: BrowserTab) {
        val current = activeTab()
        if (current.id != t.id) {
            current.webView?.let(::cancelPendingWebAccess)
            current.webView?.visibility = android.view.View.INVISIBLE
            current.navCover = current.navCover.onLeaveTab()
            captureThumbnail(current)
            val keepsOpenerAlive = com.seleneling.browser.tab.PopupOpenerPolicy.keepsOpenerAwake(
                t.isPopupWindow, t.popupOpenerId, current.id,
            )
            if (!keepsOpenerAlive) current.webView?.let { TabSleepPolicy.sleep(it) }
            if (showFind) closeFind()
            savePrompt = null
            activeId = t.id
            refreshFillOffer(t)
            t.webView?.let { TabSleepPolicy.wake(it) }
            webSnapshot = null
        }
        routes = emptyList()
        stopEditing()
        persistTabs()
    }

    laterSwitch[0] = { switchTo(it) }
    laterNavigate[0] = { navigate(it) }
    laterCapture[0] = { captureWindow(it) }
    laterDownload[0] = { handleDownload(it) }

    fun newTab() {
        val t = makeTab()
        tabs += t
        switchTo(t)
        showOverview = false
    }

    // —— 0.3.23 标签组操作 ——
    fun updateGroups(next: List<TabGroup>) {
        groups.clear()
        groups.addAll(next)
        persistTabs()
    }

    fun createTabGroup(name: String, colorArgb: Int) {
        groups += TabGroups.create(name, colorArgb)
        persistTabs()
    }

    fun renameTabGroup(group: TabGroup, name: String) { updateGroups(TabGroups.rename(groups, group.id, name)) }

    fun recolorTabGroup(group: TabGroup, colorArgb: Int) { updateGroups(TabGroups.recolor(groups, group.id, colorArgb)) }

    fun toggleTabGroupCollapsed(group: TabGroup) { updateGroups(TabGroups.toggleCollapsed(groups, group.id)) }

    /** 解散分组：组内标签保留、groupId 清空。 */
    fun dissolveTabGroup(group: TabGroup) { updateGroups(TabGroups.dissolve(groups, tabs, group.id)) }

    /**
     * 关闭分组内全部标签：逐个走 [closeTab]（closeTab 声明在后，走延后绑定；
     * 撤销复用 promptUndoOnCloseTab，开启撤销时只有最后一个可撤销，
     * 其余按单关逻辑立即落盘）；组本身保留为空组。
     */
    fun closeTabGroup(group: TabGroup) {
        TabGroups.tabsInGroup(tabs, group.id).forEach { laterCloseTab[0]?.invoke(it) }
    }

    fun moveTabToGroup(tab: BrowserTab, groupId: String?) {
        if (isIncognito || tab.isIncognito) return
        if (groupId != null) TabGroups.moveIn(tab, groupId) else TabGroups.moveOut(tab)
        persistTabs()
    }

    /** 在组内新建标签：插到组内最后一页之后并切过去。 */
    fun newTabInGroup(group: TabGroup) {
        val t = makeTab(groupId = group.id)
        tabs.add(TabGroups.insertIndexForGroup(tabs, group.id), t)
        switchTo(t)
        showOverview = false
    }

    fun finalizeClosedTab(t: BrowserTab) {
        translators.remove(t.id)?.shutdown()
        tabTranslateStates.remove(t.id)
        cancelPendingTabStateSave(t.id)
        if (!isIncognito && t.hasPage) closedStore.add(t.toPersisted())
        t.webView?.let { v ->
            (v.parent as? ViewGroup)?.removeView(v)
            runCatching { v.stopLoading(); v.destroy() }
        }
        t.deferredLoadGen += 1
        t.deferredLoadUrl = null
        t.webView = null
        t.scripts = null
        forgetWebState(t.id)
    }

    fun closeTab(t: BrowserTab) {
        t.webView?.let(::cancelPendingWebAccess)
        cancelPendingTabStateSave(t.id)
        captureWebState(t)
        loginCapture?.drop(t.id)
        if (savePrompt?.first?.tabId == t.id) savePrompt = null
        if (t.id == activeId) fillOffer = null
        t.navCover = t.navCover.onLeaveTab()
        val index = tabs.indexOfFirst { it.id == t.id }
        if (index < 0) return
        val replaced = undoClose.onClosed(t.id, t.title.ifBlank { t.url }, index, isIncognito, settingsStore.current.promptUndoOnCloseTab, url = t.url)
        replaced?.let { prev ->
            heldForUndo[prev.tabId]?.let { finalizeClosedTab(it) }
            heldForUndo.remove(prev.tabId)
        }
        val prompt = settingsStore.current.promptUndoOnCloseTab
        if (prompt) {
            heldForUndo[t.id] = t
            undoPrompt = undoClose.current
        } else {
            finalizeClosedTab(t)
        }
        val activeIndex = tabs.indexOfFirst { it.id == activeId }
        val next = TabSelection.afterClose(index, activeIndex, tabs.size)
        tabs.removeAt(index)
        // 关掉的标签立刻从恢复记录里去掉并落盘（commit 在 TabsStore.save）
        if (next < 0) {
            makeTab().also { tabs += it; activeId = it.id }
        } else if (t.id == activeId) {
            activeId = tabs[next].id
            tabs[next].webView?.let { TabSleepPolicy.wake(it) }
        }
        webSnapshot = null
        reportWebViews()
        persistTabs()
    }

    laterCloseTab[0] = { closeTab(it) }

    fun undoLastClose() {
        val p = undoClose.consumeUndo() ?: return
        undoPrompt = null
        val held = heldForUndo.remove(p.tabId) ?: return
        val i = p.index.coerceIn(0, tabs.size)
        tabs.add(i, held)
        switchTo(held)
        persistTabs()
    }

    fun openOverview() {
        stopEditing()
        sheet = null
        activeTab().webView?.visibility = android.view.View.INVISIBLE
        captureThumbnail(activeTab())
        showOverview = true
    }

    fun startEditing() {
        val full = if (hasPage && route == null && !showHome) currentUrl else ""
        field = TextFieldValue(full, selection = TextRange(0, full.length))
        sheet = null
        refreshSnapshot()
        editing = true
    }

    /** 工具栏主页按钮：回到主页（收藏页 / 空白页）。快捷中心改由主页的落月图标进入。 */

    val cameraPermissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { granted ->
        scanAlbumOnly = !granted
        scanOpen = true
    }

    fun openScanner() {
        if (com.seleneling.browser.ui.scan.hasCameraPermission(context)) {
            scanAlbumOnly = false
            scanOpen = true
        } else {
            cameraPermissionLauncher.launch(android.Manifest.permission.CAMERA)
        }
    }

    fun useQuickEngine(engine: com.seleneling.browser.settings.SearchEngine, newTab: Boolean) {
        // A chip click uses this query only; never persist it as session or default selection.
        val pageUrl = if (!showHome && tab.hasPage) tab.url else null
        val typed = field.text.takeIf { editing && it.isNotBlank() && it != pageUrl }.orEmpty()
        val keyword = com.seleneling.browser.search.SearchKeyword.quickEngineQuery(
            typed, pageUrl, settings.customSearchTemplate,
        )
        val template = engine.template
        val url = if (keyword.isNullOrBlank()) engine.homepageOf(settingsStore.current.customSearchTemplate)
            else com.seleneling.browser.navigation.AddressInput.search(keyword, template)
        if (url.isNullOrBlank()) return
        if (newTab) openInNewTab(url) else {
            val t = activeTab()
            val wasHome = t.showHome
            t.showHome = false
            routes = emptyList()
            val view = ensureWebView(t)
            if (wasHome) markHomeBoundary(t)
            clearOpenerOnUserNavigation(t)
            applyIdentity(t, view, url)
            coverLoad(t, url)
            t.deferredLoadGen += 1
            if (view.isAttachedToWindow) {
                t.deferredLoadUrl = null
                view.loadUrl(url)
            } else {
                t.deferredLoadUrl = url
                t.deferredLoadHeaders = emptyMap()
            }
            stopEditing()
        }
        collapser.collapse()
    }

    fun goHome() {
        stopEditing()
        sheet = null
        if (showFind) closeFind()
        routes = emptyList()
        hidePageForHome(activeTab())
        persistTabs()
    }

    fun openDownloads() {
        sheet = null
        downloads.refreshSystemDownloads()
        push(Route.Downloads)
    }


    fun liveBackSteps(v: WebView?, minIndex: Int = 0): Int {
        if (v == null) return 0
        val list = runCatching { v.copyBackForwardList() }.getOrNull()
            ?: return if (webViewLiveCanGoBack(v)) -1 else 0
        if (list.size > 0 && list.currentIndex > 0) {
            val urls = (0 until list.size).map { idx -> list.getItemAtIndex(idx)?.url.orEmpty() }
            val steps = com.seleneling.browser.tab.TabBackPolicy.backStepsToPreviousEntry(urls, list.currentIndex, minIndex)
            if (steps < 0) return steps
        }
        // 0.3.22：上一页找不到有效项（前面全是 about:blank，或已被主页会话边界封存）
        // 时直接返回 0，不再因 canGoBack() 为真兜底返回 -1——那会一路退到空白页。
        return 0
    }

    /** 0.3.22：后退耗尽历史时关掉当前标签、回到来源标签，并给一个轻提示，不静默切标签。 */
    fun returnToOpener(t: BrowserTab, opener: BrowserTab) {
        val label = opener.title.ifBlank { opener.url }
        closeTab(t)
        switchTo(opener)
        if (label.isNotBlank()) toast(context, com.seleneling.browser.tab.TabBackPolicy.returnToOpenerMessage(label))
    }

    fun isTabLoading(t: BrowserTab): Boolean = t.progress in 0.01f..0.99f || t.navCover.covering

    fun goBackIn(t: BrowserTab) {
        val v = t.webView
        val steps = liveBackSteps(v, t.homeBoundaryIndex.coerceAtLeast(0))
        if (v != null && steps < 0) {
            expectNav(t, com.seleneling.browser.tab.NavCover.NavIntent.HISTORY)
            if (steps == -1) v.goBack() else v.goBackOrForward(steps)
            return
        }
        // 页面正在加载中且无更早历史时：先停止加载，不直接跳回主页
        if (v != null && isTabLoading(t)) {
            runCatching { v.stopLoading() }
            t.progress = 1f
            t.navCover = t.navCover.abort()
            return
        }
        t.canGoBack = false
        val opener = t.openerId.takeIf { it.isNotBlank() }?.let { id -> tabs.firstOrNull { it.id == id } }
        if (opener != null) {
            returnToOpener(t, opener)
        } else if (!t.showHome) {
            hidePageForHome(t)
            persistTabs()
        }
    }

    fun toggleTranslate(t: BrowserTab) {
        if (t.showHome || !t.hasPage) {
            toast(context, "当前不在网页中")
            return
        }
        val v = t.webView ?: ensureWebView(t)
        val tr = translators[t.id] ?: return
        val cur = tabTranslateStates[t.id]
        if (cur != null && cur.active) {
            tr.restore(v)
        } else {
            tr.start(v, t.url)
        }
    }

    fun destroyTabWebView(tab: BrowserTab) {
        cancelPendingTabStateSave(tab.id)
        tab.webView?.let { v ->
            (v.parent as? ViewGroup)?.removeView(v)
            runCatching { v.stopLoading(); v.destroy() }
        }
        tab.webView = null
        tab.scripts = null
        hitBridges.remove(tab.id)
        translators.remove(tab.id)?.shutdown()
        tabTranslateStates.remove(tab.id)
    }

    /** 0.3.23：内存紧张时销毁后台标签的 WebView。先保存前进后退栈、把当前地址留进 pendingUrl，
     * 切回该标签时按原样重建并加载。当前标签不动；后台标签本就处于休眠态，只丢少量状态。
     * 不依赖 NavCover 的空白探针预算（第 3 项会把预算改回 1 次、删每次导航后复查），
     * 这里只管内存释放。 */
    fun releaseBackgroundWebViews() {
        tabs.filter { it.id != activeId && it.webView != null }.forEach { t ->
            runCatching { captureWebState(t) }
            if (t.pendingUrl == null && t.hasPage) t.pendingUrl = t.url
            destroyTabWebView(t)
        }
        reportWebViews()
    }

    /** 0.3.23：渲染进程死亡诊断记录。共享渲染进程下一死全死，各标签回调几乎同时到达，
     * [RENDER_GONE_LOG_BURST_MS] 内的风暴只记一条（标签数能反映波及面）。隐身标签不记主机名。 */
    var lastRenderGoneLoggedAt by remember { mutableStateOf(0L) }
    fun logRenderGone(didCrash: Boolean, url: String?, autoReload: Boolean) {
        val now = System.currentTimeMillis()
        if (now - lastRenderGoneLoggedAt < RENDER_GONE_LOG_BURST_MS) return
        lastRenderGoneLoggedAt = now
        runCatching {
            com.seleneling.browser.crash.CrashLogStore.get(context).recordRenderGone(
                now = now,
                didCrash = didCrash,
                host = com.seleneling.browser.crash.CrashLogStore.redactPageUrl(url),
                tabCount = tabs.size,
                autoReload = autoReload,
                incognito = isIncognito,
            )
        }
    }

    fun handleRenderProcessGone(view: android.webkit.WebView, detail: android.webkit.RenderProcessGoneDetail? = null) {
        val tab = tabs.firstOrNull { it.webView === view }
        if (tab == null) {
            // 对不上任何标签：只卸下并销毁这个 view，绝不改当前标签里还活着的 WebView
            (view.parent as? ViewGroup)?.removeView(view)
            runCatching { view.stopLoading(); view.destroy() }
            logRenderGone(detail?.didCrash() ?: true, null, false)
            return
        }
        val now = System.currentTimeMillis()
        // 0.3.21：区分真崩溃与被系统杀掉（didCrash()==false 是系统因内存不足杀掉渲染进程，
        // 快速上滑时最容易发生）。被杀时不自动重载——自动重载会让页面回到顶部、表单丢失，
        // 看起来就像「上滑自动重新加载」；改为显示恢复界面、等用户点重新加载。
        // 0.3.23：kill 与 crash 分开记——kill 只记 lastRenderKillAt，不进真崩溃的 8 秒循环窗口，
        // 一次被杀不应剥夺下一次真崩溃的自动重载；同一页面累计第 2 次真崩溃起不再自动重载
        // （换页后重新计数），避免反复崩溃的页面自动重载死循环。
        val didCrash = detail?.didCrash() ?: true
        val priorCrashCount = if (didCrash && tab.lastCrashPageUrl == tab.url && tab.url.isNotBlank()) {
            tab.renderCrashCount
        } else 0
        android.util.Log.d("Luoyue", "render process gone tab=${tab.id} didCrash=$didCrash priorCrashCount=$priorCrashCount")
        val decision = com.seleneling.browser.crash.RenderProcessRecovery.decide(
            matched = com.seleneling.browser.crash.RenderProcessRecovery.MatchedTab(
                id = tab.id,
                isCurrent = tab.id == activeId,
                url = tab.url,
                title = tab.title,
            ),
            now = now,
            lastCrashAtMs = tab.lastRenderCrashAt,
            didCrash = didCrash,
            priorCrashCount = priorCrashCount,
            lastNotifiedAtMs = tab.lastRenderGoneNotifiedAt,
        )
        if (didCrash) {
            tab.lastRenderCrashAt = now
            tab.lastCrashPageUrl = tab.url
            tab.renderCrashCount = priorCrashCount + 1
        } else {
            tab.lastRenderKillAt = now
        }
        if (decision.notify) tab.lastRenderGoneNotifiedAt = now
        tab.navCover = tab.navCover.onRenderProcessGone()
        // 0.3.15：渲染进程退出前先保存当前滚动位置与页面状态，否则新 WebView 重载后回到顶部、表单清空。
        // saveState 读的是浏览器进程侧的前进后退栈，渲染进程已死也不影响；失败时只丢状态，不阻塞恢复。
        tab.pendingScrollY = view.scrollY
        runCatching { captureWebState(tab) }
        destroyTabWebView(tab)
        tab.pendingUrl = decision.pendingUrl
        tab.renderCrashUrl = decision.recoveryUrl
        tab.renderKilled = !didCrash
        tab.renderCrashed = decision.showRecovery
        logRenderGone(didCrash, tab.url, decision.autoReload)
        if (decision.autoReload && decision.recoveryUrl.isNotEmpty()) {
            val fresh = ensureWebView(tab)
            val restoredHistory = runCatching { fresh.copyBackForwardList().size > 0 }.getOrDefault(false)
            if (!restoredHistory) {
                coverLoad(tab, decision.recoveryUrl)
                runCatching { fresh.loadUrl(decision.recoveryUrl) }
            }
            tab.renderCrashed = false
            // 0.3.21：真崩溃自动重载时给用户一个轻提示（否则页面突然回到顶部、原因不明）。
            // 0.3.23：同一标签 30 秒内重复死亡只提示一次。
            if (decision.notify) toast(context, "页面崩溃，已自动重新加载")
        }
        if (tab.id == activeId) webSnapshot = null
        reportWebViews()
    }

    // 0.3.23：内存紧张时主动释放后台标签 WebView（见 releaseBackgroundWebViews）。
    DisposableEffect(context) {
        val appContext = context.applicationContext
        val callbacks = object : android.content.ComponentCallbacks2 {
            override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {}
            override fun onLowMemory() { releaseBackgroundWebViews() }
            override fun onTrimMemory(level: Int) {
                if (com.seleneling.browser.tab.TabMemoryPolicy.shouldReleaseBackgroundWebViews(level)) {
                    releaseBackgroundWebViews()
                }
            }
        }
        appContext.registerComponentCallbacks(callbacks)
        onDispose { appContext.unregisterComponentCallbacks(callbacks) }
    }

    fun reloadAfterRenderCrash() {
        val tab = activeTab()
        tab.renderCrashed = false
        tab.renderKilled = false
        val url = tab.renderCrashUrl.ifBlank { tab.url }
        if (url.isBlank()) return
        val view = tab.webView ?: ensureWebView(tab)
        tab.showHome = false
        coverLoad(tab, url)
        runCatching { view.loadUrl(url) }
    }

    fun dispatchCapsule(action: com.seleneling.browser.settings.CapsuleAction): com.seleneling.browser.settings.CapsuleActionResult {
        val t = activeTab()
        val view = t.webView
        val result = when (action) {
            com.seleneling.browser.settings.CapsuleAction.NONE -> com.seleneling.browser.settings.CapsuleActionResult.IGNORED
            com.seleneling.browser.settings.CapsuleAction.BACK -> {
                val openerOk = t.openerId.isNotBlank() && tabs.any { it.id == t.openerId }
                when (
                    com.seleneling.browser.tab.TabBackPolicy.decideWithNavigation(
                        editing = false, showFind = false, showHome = t.showHome,
                        canGoBack = liveBackSteps(t.webView, t.homeBoundaryIndex.coerceAtLeast(0)) < 0, openerStillOpen = openerOk, loadingPendingNavigation = isTabLoading(t),
                    )
                ) {
                    com.seleneling.browser.tab.TabBackAction.GO_BACK_IN_PAGE,
                    com.seleneling.browser.tab.TabBackAction.STOP_LOADING,
                    -> { goBackIn(t); com.seleneling.browser.settings.CapsuleActionResult.OK }
                    com.seleneling.browser.tab.TabBackAction.GO_HOME -> { hidePageForHome(t); persistTabs(); com.seleneling.browser.settings.CapsuleActionResult.OK }
                    com.seleneling.browser.tab.TabBackAction.CLOSE_AND_RETURN_TO_OPENER -> {
                        val opener = tabs.firstOrNull { it.id == t.openerId }
                        if (opener != null) returnToOpener(t, opener) else closeTab(t)
                        com.seleneling.browser.settings.CapsuleActionResult.OK
                    }
                    else -> if (t.hasPage && !t.showHome) { hidePageForHome(t); persistTabs(); com.seleneling.browser.settings.CapsuleActionResult.OK } else com.seleneling.browser.settings.CapsuleActionResult.UNAVAILABLE
                }
            }
            com.seleneling.browser.settings.CapsuleAction.FORWARD -> {
                if (liveCanGoForward(t)) { goForwardIn(t); com.seleneling.browser.settings.CapsuleActionResult.OK }
                else com.seleneling.browser.settings.CapsuleActionResult.UNAVAILABLE
            }
            com.seleneling.browser.settings.CapsuleAction.REFRESH -> {
                if (view != null && t.hasPage) { reloadIn(t); pullRefreshing = true; com.seleneling.browser.settings.CapsuleActionResult.OK }
                else com.seleneling.browser.settings.CapsuleActionResult.UNAVAILABLE
            }
            com.seleneling.browser.settings.CapsuleAction.NEW_TAB -> { newTab(); com.seleneling.browser.settings.CapsuleActionResult.OK }
            com.seleneling.browser.settings.CapsuleAction.TAB_OVERVIEW -> { openOverview(); com.seleneling.browser.settings.CapsuleActionResult.OK }
            com.seleneling.browser.settings.CapsuleAction.HISTORY -> { push(Route.History); com.seleneling.browser.settings.CapsuleActionResult.OK }
            com.seleneling.browser.settings.CapsuleAction.DOWNLOADS -> { openDownloads(); com.seleneling.browser.settings.CapsuleActionResult.OK }
            com.seleneling.browser.settings.CapsuleAction.TRANSLATE -> {
                if (!t.hasPage || t.showHome) com.seleneling.browser.settings.CapsuleActionResult.UNAVAILABLE
                else { toggleTranslate(t); com.seleneling.browser.settings.CapsuleActionResult.OK }
            }
            com.seleneling.browser.settings.CapsuleAction.BOOKMARKS -> { push(Route.Bookmarks); com.seleneling.browser.settings.CapsuleActionResult.OK }
            com.seleneling.browser.settings.CapsuleAction.SHARE -> {
                if (t.hasPage) { sharePage(); com.seleneling.browser.settings.CapsuleActionResult.OK }
                else com.seleneling.browser.settings.CapsuleActionResult.UNAVAILABLE
            }
            com.seleneling.browser.settings.CapsuleAction.COPY_LINK -> {
                val url = t.url.takeIf { it.isNotBlank() }
                if (url != null) {
                    val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("落月", url))
                    com.seleneling.browser.settings.CapsuleActionResult.OK
                } else com.seleneling.browser.settings.CapsuleActionResult.UNAVAILABLE
            }
            com.seleneling.browser.settings.CapsuleAction.SCROLL_TOP -> {
                if (view != null) {
                    view.scrollTo(0, 0)
                    runCatching { view.evaluateJavascript("window.scrollTo(0,0)", null) }
                    pageScrollYRef[0] = 0
                    islandPageSnap.value = islandPageSnap.value.onScroll(
                        0f,
                        islandDensityRef[0],
                        islandCanCollapseRef[0],
                        userDriven = true,
                    )
                    com.seleneling.browser.settings.CapsuleActionResult.OK
                } else com.seleneling.browser.settings.CapsuleActionResult.UNAVAILABLE
            }
            com.seleneling.browser.settings.CapsuleAction.HOME -> { goHome(); com.seleneling.browser.settings.CapsuleActionResult.OK }
            com.seleneling.browser.settings.CapsuleAction.CLOSE_TAB -> { closeTab(t); com.seleneling.browser.settings.CapsuleActionResult.OK }
            com.seleneling.browser.settings.CapsuleAction.REOPEN -> {
                val url = t.url.takeIf { it.isNotBlank() }
                if (url != null) { runCatching { val v = view ?: ensureWebView(t); coverLoad(t, url); v.loadUrl(url) }; com.seleneling.browser.settings.CapsuleActionResult.OK }
                else com.seleneling.browser.settings.CapsuleActionResult.UNAVAILABLE
            }
            com.seleneling.browser.settings.CapsuleAction.FIND_IN_PAGE -> {
                if (t.hasPage) { showFind = true; com.seleneling.browser.settings.CapsuleActionResult.OK }
                else com.seleneling.browser.settings.CapsuleActionResult.UNAVAILABLE
            }
            com.seleneling.browser.settings.CapsuleAction.NEW_INCOGNITO -> { onOpenIncognito(null); com.seleneling.browser.settings.CapsuleActionResult.OK }
            com.seleneling.browser.settings.CapsuleAction.MENU -> { focusManager.clearFocus(); refreshSnapshot(); sheet = Sheet.MENU; com.seleneling.browser.settings.CapsuleActionResult.OK }
            com.seleneling.browser.settings.CapsuleAction.NIGHT_MODE -> {
                settingsStore.update { it.copy(nightMode = !it.nightMode) }
                com.seleneling.browser.settings.CapsuleActionResult.OK
            }
        }
        if (result == com.seleneling.browser.settings.CapsuleActionResult.OK) {
            action.doneFlash?.let { msg ->
                pillFlash = msg
                scope.launch {
                    kotlinx.coroutines.delay(800)
                    if (pillFlash == msg) pillFlash = null
                }
            }
        }
        return result
    }

    laterRenderGone[0] = { view, detail -> handleRenderProcessGone(view, detail) }
    laterDispatch[0] = { dispatchCapsule(it) }

    fun openDownloadFile(item: DownloadItem) {
        downloads.open(item)?.let { toast(context, it) }
    }

    val pickMedia = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val edge = context.resources.displayMetrics.let { maxOf(it.widthPixels, it.heightPixels) }
            val picked = wallpaperStore.importFromPicker(uri, edge)
            if (picked != null) push(Route.WallpaperPreview(picked)) else toast(context, "无法读取这张图片")
        }
    }

    // 活动标签：没有 WebView 但要显示网页（恢复的标签 / 自定义主页）时创建
    LaunchedEffect(tab.id, tab.showHome, tab.pendingUrl, tab.renderCrashed) {
        if (tab.renderCrashed) return@LaunchedEffect
        if (tab.webView == null && !tab.showHome) ensureWebView(tab)
    }
    // 0.3.2：应用内下载器的开始 / 完成 / 失败 → 底部提示
    LaunchedEffect(downloader) { downloader.events.collect { downloadPrompt = it } }
    LaunchedEffect(backgroundHintId) {
        if (backgroundHintId != null) {
            kotlinx.coroutines.delay(2000)
            backgroundHintId = null
        }
    }
    LaunchedEffect(openDownloadsRequest) {
        if (openDownloadsRequest) { onOpenDownloadsHandled(); openDownloads() }
    }
    LaunchedEffect(undoPrompt) {
        val p = undoPrompt ?: return@LaunchedEffect
        val wait = (p.expiresAt - System.currentTimeMillis()).coerceAtLeast(0L)
        kotlinx.coroutines.delay(wait + 1)
        undoClose.expire()?.let { exp ->
            heldForUndo.remove(exp.tabId)?.let { finalizeClosedTab(it) }
            undoPrompt = null
        }
    }
    fun releasePreviewDrawables() {
        val d = previewAnim
        previewAnim = null
        (d as? android.graphics.drawable.Animatable)?.stop()
        if (android.os.Build.VERSION.SDK_INT >= 28 && d is android.graphics.drawable.AnimatedImageDrawable) {
            d.clearAnimationCallbacks()
        }
    }
    LaunchedEffect(contextMenu) {
        val model = contextMenu
        if (model == null) {
            releasePreviewDrawables()
            previewBmp = null; previewLoading = false; previewFailed = false; previewBytes = null; previewHint = null
            return@LaunchedEffect
        }
        releasePreviewDrawables()
        previewBmp = null; previewFailed = false; previewBytes = null; previewHint = null
        val hit = model.hit
        val plan = com.seleneling.browser.preview.LongPressPreview.fromHit(hit, isIncognito)
            ?: hit.posterUrl?.takeIf { it.isNotBlank() }?.let {
                com.seleneling.browser.preview.MediaPreview.VideoPoster(it, hit.mediaUrl)
            }
        when (plan) {
            is com.seleneling.browser.preview.MediaPreview.Placeholder -> {
                previewLoading = false
                previewFailed = true
                previewHint = plan.reason
                return@LaunchedEffect
            }
            is com.seleneling.browser.preview.MediaPreview.VideoFrameRequest -> {
                previewLoading = true
                val ua = defaultUserAgent ?: activeTab().webView?.settings?.userAgentString
                val cookie = if (!isIncognito) {
                    runCatching { android.webkit.CookieManager.getInstance().getCookie(plan.videoUrl) }.getOrNull()
                } else null
                val headers = com.seleneling.browser.preview.VideoFrameExtractor.headers(ua, cookie, isIncognito)
                val result = com.seleneling.browser.preview.VideoFrameExtractor.grab(plan.videoUrl, headers, 900, 1200)
                if (contextMenu !== model) return@LaunchedEffect
                previewLoading = false
                when (result) {
                    is com.seleneling.browser.preview.LongPressPreview.FrameResult.FrameReady -> {
                        previewBmp = result.bitmap
                        previewFailed = false
                    }
                    else -> {
                        previewFailed = true
                    }
                }
                return@LaunchedEffect
            }
            is com.seleneling.browser.preview.MediaPreview.Image,
            is com.seleneling.browser.preview.MediaPreview.VideoPoster -> {
                val url = when (plan) {
                    is com.seleneling.browser.preview.MediaPreview.Image -> plan.url
                    is com.seleneling.browser.preview.MediaPreview.VideoPoster -> plan.posterUrl
                    else -> null
                }
                if (url.isNullOrBlank()) {
                    previewLoading = false
                    previewFailed = true
                    return@LaunchedEffect
                }
                // 0.3.13：① 命中内存 LRU 缓存（无痕模式不读不写缓存）直接瞬时出图
                if (!isIncognito) {
                    val cached = com.seleneling.browser.preview.PreviewDecoder.getCached(url)
                    if (cached != null) {
                        previewBmp = cached.bitmap
                        previewBytes = cached.bytes
                        previewLoading = false
                        previewFailed = false
                        return@LaunchedEffect
                    }
                }
                previewLoading = true
                // 0.3.13：② 优先从页面已渲染 <img> 离屏缩放取缩略图（同源/CORS 大图毫秒级出预览，避免重复拉原图）
                val wv = tab.webView
                if (wv != null && plan is com.seleneling.browser.preview.MediaPreview.Image) {
                    val dataUrl = kotlinx.coroutines.withTimeoutOrNull(450L) {
                        kotlinx.coroutines.suspendCancellableCoroutine<String?> { cont ->
                            runCatching {
                                wv.evaluateJavascript(
                                    com.seleneling.browser.preview.LongPressPreview.captureImgThumbJs(url, 480)
                                ) { raw ->
                                    if (!cont.isActive) return@evaluateJavascript
                                    val unquoted = runCatching {
                                        if (raw != null && raw.startsWith("\"")) org.json.JSONTokener(raw).nextValue() as? String else raw
                                    }.getOrNull()
                                    cont.resume(unquoted?.takeIf { it.startsWith("data:image/") }, null)
                                }
                            }.onFailure { if (cont.isActive) cont.resume(null, null) }
                        }
                    }
                    if (contextMenu !== model) return@LaunchedEffect
                    if (!dataUrl.isNullOrBlank() && dataUrl.length <= 2 * 1024 * 1024) {
                        val b64 = dataUrl.substringAfter("base64,", "")
                        val decodedFast = if (b64.isNotBlank()) {
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                runCatching {
                                    val arr = android.util.Base64.decode(b64, android.util.Base64.DEFAULT)
                                    com.seleneling.browser.preview.PreviewDecoder.decodePreview(
                                        arr,
                                        com.seleneling.browser.preview.PreviewDecoder.PREVIEW_MAX_W,
                                        com.seleneling.browser.preview.PreviewDecoder.PREVIEW_MAX_H,
                                        mime = "image/jpeg",
                                    )
                                }.getOrNull()
                            }
                        } else null
                        if (contextMenu !== model) return@LaunchedEffect
                        if (decodedFast?.bitmap != null) {
                            if (!isIncognito) {
                                com.seleneling.browser.preview.PreviewDecoder.putCached(url, decodedFast.bitmap, null, "image/jpeg")
                            }
                            previewBmp = decodedFast.bitmap
                            previewLoading = false
                            previewFailed = false
                            return@LaunchedEffect
                        }
                    }
                }
                // 0.3.13：③ 跨域受限或视频封面回退原生流式拉取 + 降采样解码（720×960）并写入缓存
                val cookie = if (!isIncognito) {
                    runCatching { android.webkit.CookieManager.getInstance().getCookie(url) }.getOrNull()
                } else null
                val ua = defaultUserAgent ?: activeTab().webView?.settings?.userAgentString
                val referer = model.hit.pageUrl?.takeIf { it.isNotBlank() } ?: tab.url
                val fetched = kotlinx.coroutines.withTimeoutOrNull(com.seleneling.browser.preview.LongPressPreview.IMAGE_TIMEOUT_MS) {
                    com.seleneling.browser.preview.PreviewDecoder.fetch(
                        url = url,
                        cookie = cookie,
                        referer = referer,
                        userAgent = ua,
                        sendCookie = !isIncognito,
                        timeoutMs = com.seleneling.browser.preview.LongPressPreview.IMAGE_TIMEOUT_MS.toInt(),
                    )
                }
                if (contextMenu !== model) return@LaunchedEffect
                if (fetched == null) {
                    previewLoading = false
                    previewFailed = true
                    return@LaunchedEffect
                }
                val (bytes, mime) = fetched
                previewBytes = bytes.size.toLong()
                val decoded = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    com.seleneling.browser.preview.PreviewDecoder.decodePreview(
                        bytes,
                        com.seleneling.browser.preview.PreviewDecoder.PREVIEW_MAX_W,
                        com.seleneling.browser.preview.PreviewDecoder.PREVIEW_MAX_H,
                        mime = mime,
                    )
                }
                if (contextMenu !== model) {
                    (decoded.animated as? android.graphics.drawable.Animatable)?.stop()
                    return@LaunchedEffect
                }
                if (!isIncognito && decoded.bitmap != null && decoded.animated == null) {
                    com.seleneling.browser.preview.PreviewDecoder.putCached(url, decoded.bitmap, bytes.size.toLong(), mime)
                }
                previewBmp = decoded.bitmap
                previewAnim = decoded.animated
                previewLoading = false
                previewFailed = decoded.bitmap == null && decoded.animated == null
            }
            null -> {
                previewLoading = false
            }
        }
    }
    LaunchedEffect(lifecycleOwner) {
        if (!isIncognito) {
            val adb = com.seleneling.browser.privacy.adblock.AdblockEngine.get(context)
            adb.checkUpdatesIfDue(
                (context.applicationContext as? com.seleneling.browser.LuoYueApplication)?.appScope
                    ?: kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO),
                onWifi = com.seleneling.browser.privacy.adblock.AdblockCatalog.isWifi(context),
            )
        }
    }
    var lastWebRtc by remember { mutableStateOf(settings.blockWebRtc) }
    LaunchedEffect(settings.blockWebRtc) {
        val on = settings.blockWebRtc
        if (on == lastWebRtc) { lastWebRtc = on; return@LaunchedEffect }
        lastWebRtc = on
        if (on) {
            tabs.forEach { tab ->
                tab.webView?.let { injectWebRtc(it); runCatching { it.reload() } }
            }
        } else {
            // document-start 脚本卸不掉，只能重建 WebView
            tabs.forEach { tab ->
                val url = tab.url
                if (tab.webView != null && url.isNotBlank()) {
                    destroyTabWebView(tab)
                    tab.pendingUrl = url
                    if (tab.id == activeId && !tab.showHome) ensureWebView(tab)
                }
            }
        }
    }
    // 0.3.2：胶囊位置变了（布局 / 切标签）重新采一次亮度
    LaunchedEffect(islandPill, activeId) { sampleIsland(force = true) }
    // 脚本或开关变化：所有已创建的标签重新登记（下一次导航生效）
    LaunchedEffect(installedScripts, scriptsAllowed) {
        tabs.forEach { it.scripts?.apply(installedScripts, scriptsAllowed) }
    }

    // 夜间 / 无图 / 文字大小：改了立即作用到所有已创建的标签
    LaunchedEffect(settings.nightMode, settings.noImages, settings.textZoom) {
        val prefs = WebContentPrefs(settings.nightMode, settings.noImages, settings.textZoom)
        tabs.forEach { t -> t.webView?.let { WebContentPrefsApplier.apply(it, prefs) } }
    }
    // 0.3.27：电脑模式策略（按站点/始终电脑版）改了要立即作用当前页，不能等下一次导航。
    LaunchedEffect(settings.desktopModePolicy) {
        val previous = lastDesktopPolicy
        lastDesktopPolicy = settings.desktopModePolicy
        if (previous == settings.desktopModePolicy) return@LaunchedEffect
        val t = activeTab()
        t.webView?.let { applyIdentity(t, it, it.url) }
        if (t.hasPage && !t.showHome) reloadIn(t)
    }
    // 主屏快捷方式 / 外部链接：新开一个标签打开
    LaunchedEffect(openUrlRequest) {
        val url = openUrlRequest ?: return@LaunchedEffect
        onOpenUrlHandled()
        if (PageActions.isOpenableUrl(url)) {
            val t = makeTab()
            tabs += t
            switchTo(t)
            showOverview = false
            navigate(url)
        } else if (url.startsWith("content://", true)) {
            // 0.3.3：其它应用发来的本地网页（text/html）：新标签直接加载
            val t = makeTab()
            tabs += t
            switchTo(t)
            showOverview = false
            t.showHome = false
            routes = emptyList()
            val v = ensureWebView(t)
            coverLoad(t, url)
            v.loadUrl(url)
        }
    }

    // 浏览层的返回：编辑 > 查找 > 网页后退 > 来源标签 / 主页。已在主页时不要再走 WebView 历史（会揭开已关页面）。
    val openerStillOpen = tab.openerId.isNotBlank() && tabs.any { it.id == tab.openerId }
    val browseBack = com.seleneling.browser.tab.TabBackPolicy.decideWithNavigation(
        editing = editing, showFind = showFind, showHome = showHome,
        canGoBack = liveBackSteps(tab.webView, tab.homeBoundaryIndex.coerceAtLeast(0)) < 0, openerStillOpen = openerStillOpen, loadingPendingNavigation = isTabLoading(tab),
    )
    // 先声明：应用内页面栈一次只 pop 一层。各页自己的 BackHandler（设置子页、书签文件夹等）后声明、优先处理。
    BackHandler(enabled = routes.isNotEmpty()) { pop() }
    BackHandler(enabled = route == null && browseBack != com.seleneling.browser.tab.TabBackAction.LEAVE) {
        val t = activeTab()
        when (
            com.seleneling.browser.tab.TabBackPolicy.decideWithNavigation(
                editing = editing, showFind = showFind, showHome = t.showHome,
                canGoBack = liveBackSteps(t.webView, t.homeBoundaryIndex.coerceAtLeast(0)) < 0,
                openerStillOpen = t.openerId.isNotBlank() && tabs.any { it.id == t.openerId },
                loadingPendingNavigation = isTabLoading(t),
            )
        ) {
            com.seleneling.browser.tab.TabBackAction.STOP_EDITING -> stopEditing()
            com.seleneling.browser.tab.TabBackAction.CLOSE_FIND -> closeFind()
            com.seleneling.browser.tab.TabBackAction.GO_BACK_IN_PAGE,
            com.seleneling.browser.tab.TabBackAction.STOP_LOADING,
            -> goBackIn(t)
            com.seleneling.browser.tab.TabBackAction.GO_HOME -> { hidePageForHome(t); persistTabs() }
            com.seleneling.browser.tab.TabBackAction.CLOSE_AND_RETURN_TO_OPENER -> {
                val opener = tabs.firstOrNull { it.id == t.openerId }
                if (opener != null) returnToOpener(t, opener) else closeTab(t)
            }
            com.seleneling.browser.tab.TabBackAction.LEAVE -> Unit
        }
    }

    DisposableEffect(Unit) {
        onDispose { tabs.forEach { t -> t.webView?.let { TabSleepPolicy.sleep(it) } } }
    }
    // 全屏的返回优先级最高（后声明的 BackHandler 先收到）
    // 0.3.20：双击返回键退出全屏——第一次按只提示，2 秒内第二次按才真正退出。
    BackHandler(enabled = fullscreen) {
        if (fullscreenBackPress.onBackPressed()) {
            fullscreen = false
        } else {
            toast(context, "再按一次退出全屏")
        }
    }

    // 背景源：有页面时用网页快照（已模糊的小图）；主页、搜索编辑界面及下载/书签/设置等应用内页面用壁纸（预先模糊）。
    // 0.4.0（Issue #20）：进入普通网页后不显示壁纸。
    val onWallpaperScreen = PageBackdrop.usesWallpaper(route, showHome = showHome, editing = editing)
    val hasWallpaper = wallpaper !is WallpaperChoice.None
    val wallpaperGlass by rememberWallpaperBackdrop(wallpaper, wallpaperImage, rootSize)
    val baseColor = if (isIncognito) LyIncognitoBackground else LyBackground
    val backdrop: GlassBackdrop? = when {
        onWallpaperScreen && hasWallpaper -> wallpaperGlass
        webVisible && webSnapshot != null -> webBackdrop(webSnapshot, baseColor)
        else -> null
    }
    val statusBarDp = topBarInset()
    val floatBottomDp = floatingBottomInset()

    // —— Safari 式滚动收起（只在显示网页、没有编辑/查找/弹层/键盘时） ——
    val pageKeyboard = imeTargetBottom() > 0.dp && !editing && !showFind && route == null
    val collapseAllowed = webVisible && !editing && !showFind && sheet == null && option == null &&
        (!pageKeyboard || (settings.dynamicToolbarActive && webVisible)) // 灵动工具栏不受网页键盘影响
    // 0.2.9 灵动工具栏：工具栏在顶部、正在看网页时，工具栏常态收成灵动岛，状态栏隐藏（下滑可临时呼出）
    // 主页也用展开的灵动工具栏（设计稿 46 / 49 扫码与编辑态）；收起只发生在浏览网页时
    val islandMode = settings.dynamicToolbarActive && !fullscreen && route == null && !showOverview
    // 离开网页（主页 / 二级页 / 标签总览）就退出全屏
    LaunchedEffect(webVisible) { if (!webVisible) { fullscreen = false; fullscreenBackPress.reset() } }
    SideEffect {
        // AndroidView is a native layer; hide it in the same apply pass as home/route/overview state.
        // 搜索/编辑态以壁纸为背景：暂时隐藏原生 WebView，提交进入网页后再恢复显示。
        if (!webVisible || tab.renderCrashed || editing) tab.webView?.visibility = android.view.View.INVISIBLE
        collapser.islandMode = islandMode
        collapser.enabled = collapseAllowed
        com.seleneling.browser.crash.CrashLogStore.noteCurrentPage(
            tab.url.takeIf { tab.hasPage && !tab.showHome },
            incognito = isIncognito || tab.isIncognito,
        )
    }
    val hostView = LocalView.current
    DisposableEffect(islandMode, fullscreen) {
        val window = hostView.context.findActivity()?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, hostView)
            when {
                fullscreen -> {
                    controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    controller.hide(WindowInsetsCompat.Type.systemBars())
                }
                islandMode -> {
                    controller.show(WindowInsetsCompat.Type.navigationBars())
                    controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    controller.hide(WindowInsetsCompat.Type.statusBars())
                }
                else -> controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose { }
    }
    // 0.3.2：状态栏图标深浅不再固定（以前启动时 SystemBarStyle.light 定死深色图标，深色主题 / 深色壁纸上看不清）：
    // 灵动工具栏 → 跟胶囊下方网页亮度；壁纸页 → 跟壁纸顶部亮度；其它 → 跟主题。isAppearanceLightStatusBars = true 是深色图标。
    val wallpaperTopLum = remember(wallpaperImage) {
        wallpaperImage?.let { com.seleneling.browser.ui.chrome.wallpaperTopLuminance(it.asAndroidBitmap()) }
    }
    val themeDark = com.seleneling.browser.ui.theme.LocalLyPalette.current.isDark
    themeIsDarkRef[0] = themeDark
    val darkStatusIcons = when {
        islandMode -> com.seleneling.browser.ui.chrome.IslandTransparent.darkInk(
            islandLum ?: com.seleneling.browser.ui.chrome.IslandTransparent.fallbackLuminance(tab.themeTint, themeDark),
        )
        isIncognito -> false
        onWallpaperScreen && hasWallpaper && wallpaperTopLum != null -> wallpaperTopLum > com.seleneling.browser.ui.chrome.IslandTransparent.THRESHOLD
        else -> !themeDark
    }
    SideEffect {
        val window = hostView.context.findActivity()?.window
        if (window != null) WindowCompat.getInsetsController(window, hostView).isAppearanceLightStatusBars = darkStatusIcons
    }
    val topCutouts = rememberTopCutouts()

    val chipBandGeometry = if (rootSize.width > 0f) {
        com.seleneling.browser.search.QuickSwitch.bandGeometry(
            rootSize.width, density.density, topCutouts.firstOrNull()?.left, topCutouts.firstOrNull()?.right,
        )
    } else null
    val chipSides = if (rootSize.width > 0f) {
        com.seleneling.browser.search.QuickSwitch.sideSlotsFromWindow(
            rootSize.width, density.density, topCutouts.firstOrNull()?.left, topCutouts.firstOrNull()?.right,
        )
    } else com.seleneling.browser.search.QuickSwitch.SideSlots(3, 3)
    // 设计稿 28：系统状态栏下拉区（max(24dp, 状态栏原高度)），把手区不伸进这里
    @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
    val systemZonePx = com.seleneling.browser.ui.chrome.IslandGestures.systemZoneBottom(
        androidx.compose.foundation.layout.WindowInsets.statusBarsIgnoringVisibility.getTop(density).toFloat(), density.density,
    )
    val topInsetPx = with(density) { statusBarDp.toPx() }
    val islandReserve = if (islandMode && rootSize.width > 0f) {
        with(density) { IslandLayout.reserve(rootSize.width, topInsetPx, topCutouts, density.density, settings.islandTuning).toDp() }
    } else {
        null
    }
    val islandBandPx = islandReserve?.let { with(density) { it.toPx() } } ?: 0f
    islandBandPxRef[0] = islandBandPx
    islandDensityRef[0] = density.density
    islandExpandProgressRef[0] = islandExpandAnim.value
    val islandPageTop = islandReserve?.let { it * islandExpandAnim.value }
    LaunchedEffect(tab.id) {
        collapser.reset()
        pullRefreshing = false
        pageScrollYRef[0] = activeTab().webView?.scrollY ?: 0
        islandPageSnap.value = com.seleneling.browser.ui.chrome.IslandTransparent.PageSnap()
        islandExpandAnim.snapTo(1f)
        lastPageHeightRef[0] = -1
        islandCanCollapseRef[0] = false
        islandUserScrollRef[0] = false
        islandRelayoutGuard[0] = false
    }
    LaunchedEffect(islandPageSnap.value.chrome, islandPageSnap.value.animating) {
        if (!islandPageSnap.value.animating) return@LaunchedEffect
        val target = if (islandPageSnap.value.chrome == com.seleneling.browser.ui.chrome.IslandTransparent.PageChrome.EXPANDED) 1f else 0f
        islandExpandAnim.animateTo(
            target,
            androidx.compose.animation.core.tween(com.seleneling.browser.ui.chrome.IslandTransparent.PageSnap.ANIM_MS),
        )
        islandPageSnap.value = islandPageSnap.value.onAnimationFinished()
    }
    LaunchedEffect(pullRefreshing, progress) {
        if (pullRefreshing && progress !in 0.01f..0.99f) { delay(700); pullRefreshing = false }
    }
    LaunchedEffect(pullRefreshing) { if (pullRefreshing) { delay(10_000); pullRefreshing = false } }
    // 0.3.23：进度条永远只渲染确定态——进度长时间不动也不切不定态（0.3.20 的 2 秒
    // LaunchedEffect 检测与不定态分支已删）；「正在等待响应」如需提示只用文字，
    // 绝不切条的形态。
    IslandAutoCollapseEffect(
        islandMode = islandMode,
        collapseAllowed = collapseAllowed,
        collapsed = collapser.collapsed,
        seconds = settings.islandAutoCollapseSeconds,
        interactionTick = islandInteractionTick,
        onCollapse = { collapser.collapse() },
    )
    LaunchedEffect(collapser.collapsed) {
        if (collapser.collapsed) {
            collapseAnim.animateTo(1f, tween(240))
            // 0.3.13：手指仍在滚动时延后变更 WebView 容器 padding，避免网页坐标在手指下突跳造成误点击
            var waited = 0
            while (islandUserScrollRef[0] && waited < 600) {
                delay(40)
                waited += 40
            }
            reserveCollapsed = true // 动画且手势稳定后再放大网页区域
        } else {
            var waited = 0
            while (islandUserScrollRef[0] && waited < 400) {
                delay(40)
                waited += 40
            }
            reserveCollapsed = false // 展开：网页区域让回来，工具栏再淡入
            collapseAnim.animateTo(0f, tween(200))
        }
        collapser.markLayoutChanged()
        delay(450)
        refreshSnapshot()
    }

    ProvideGlass(enabled = glassOn, backdrop = backdrop, rootSize = rootSize) {
        Box(
            Modifier
                .fillMaxSize()
                .background(baseColor)
                .onSizeChanged { rootSize = it.toSize() },
        ) {
            if (onWallpaperScreen && hasWallpaper) WallpaperLayer(wallpaper, wallpaperImage, Modifier.fillMaxSize())

            // —— 网页层 + 主页/快捷中心 + 工具栏（0.2.6：网页永远不铺到工具栏/导航栏下面，见 WebChromeScaffold） ——
            val chromeVisible = route == null || route == Route.Hub
            val findOpen = showFind && route == null
            val onPage = route == null && !showHome
            val pageTint = if (webVisible) tab.themeTint else null
            val lightIslandBand = islandMode && !isIncognito && !com.seleneling.browser.ui.theme.LocalLyPalette.current.isDark
            val stripBackdrop = if (glassOn && webVisible && webSnapshot != null) webBackdrop(webSnapshot, baseColor) else null
            val pageSecurity = when {
                currentUrl.startsWith("https://", true) -> Security.SECURE
                currentUrl.startsWith("http://", true) -> Security.INSECURE
                else -> Security.NONE
            }
            val pageHost = if (onPage && hasPage) AddressInput.displayHost(currentUrl) else ""
            WebChromeScaffold(
                atTop = atTop,
                webVisible = webVisible,
                collapse = collapseAnim.value,
                reserveCollapsed = reserveCollapsed,
                pageKeyboard = pageKeyboard,
                showChrome = chromeVisible && !editing && !fullscreen,
                fullscreen = fullscreen && webVisible,
                stripFill = { root, pageTopPx, _ ->
                    val homeClear = showHome && route == null && (glassOn || hasWallpaper)
                    if (homeClear) {
                        // 0.3.11 设计稿 61：透明 / 玻璃 / 壁纸主页不要在条带上铺底色，把壁纸露出来。
                    } else if (islandMode) {
                        // 0.3.5（设计稿 39）：条带 0 模糊、不取顶边像素平均。
                        // 静止时空隙只用 html/body 的 CSS 纯色；滚动后 pageTop 收到 0，条带不再涂色，网页从条带下经过。
                        drawRect(baseColor, size = root)
                        if (pageTopPx > 0f) {
                            val darkPage = (pageCssBg?.let { com.seleneling.browser.ui.chrome.IslandTransparent.relativeLuminance(it) } ?: if (themeIsDarkRef[0]) 0f else 1f) < 0.5f
                            val fill = com.seleneling.browser.ui.chrome.IslandTransparent.restBandColor(pageCssBg, darkPage)
                            drawRect(fill, size = Size(root.width, pageTopPx))
                        }
                    } else if (lightIslandBand) {
                        // 安卓设计复核：浅色主题灵动工具栏背后的顶部条带 = #F6F8FC（与网页一样亮，不淡染网页主题色）；玻璃时同样
                        if (stripBackdrop != null) stripBackdrop.draw(this, root) else drawRect(baseColor, size = root)
                        drawRect(com.seleneling.browser.ui.chrome.IslandBandLight, size = Size(root.width, pageTopPx))
                    } else if (stripBackdrop != null) {
                        // 玻璃：模糊网页快照（上下镜像延伸）+ 网页主题色淡染，胶囊后面仍是「玻璃里的网页」
                        stripBackdrop.draw(this, root)
                        pageTint?.let { drawRect(it.copy(alpha = 0.18f), size = root) }
                    } else {
                        drawRect(baseColor, size = root)
                        if (!atTop || islandMode) { // 状态栏条 / 灵动岛那一条：网页主题色淡染
                            val statusTint = pageTint?.copy(alpha = 0.18f)?.compositeOver(baseColor)
                            if (statusTint != null) drawRect(statusTint, size = Size(root.width, pageTopPx))
                        }
                    }
                },
                onPagePositioned = {
                    webTopLeft = it.positionInRoot()
                    val h = it.size.height
                    if (h != lastPageHeightRef[0]) {
                        lastPageHeightRef[0] = h
                        val view = activeTab().webView
                        val y = (view?.scrollY ?: pageScrollYRef[0]).toFloat()
                        pageScrollYRef[0] = y.toInt()
                        islandRelayoutGuard[0] = true
                        islandPageSnap.value = islandPageSnap.value.acknowledgeRelayout(y)
                        refreshIslandRange(view)
                    }
                },
                page = {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx -> com.seleneling.browser.ui.chrome.HandleZoneFrame(ctx) },
                        update = { frame ->
                            // 0.3.1：胶囊下方 0–44dp 把手区下拉刷新——只在网页已滚到顶部时（DSH：页面中间往下拉是往回翻，刷新会丢掉阅读位置）；
                            // 只拦 30° 内的竖直下拉并取消网页那边的触摸；不在顶部 / 横滑 / 上滑 / 点按照常给网页
                            val pill = islandPill
                            frame.zone = if (islandMode && collapser.collapsed && pill != null) {
                                com.seleneling.browser.ui.chrome.IslandGestures.handleZone(pill, density.density, systemZonePx)
                            } else {
                                null
                            }
                            frame.onPull = { laterDispatch[0]?.invoke(settings.capsuleGestures.down) }
                            frame.canPullOnDown = {
                                val at = activeTab()
                                val v = at.webView
                                v != null && v.scrollY <= 0 && !v.canScrollVertically(-1) && pageScrollYRef[0] <= 0
                            }
                            // 0.3.20：把手区与胶囊本体共用同一套「页面在顶部」门。
                            frame.canPull = { capsuleCanPullRefresh() }
                            // 0.3.15：本次触点的 JS 滚动位置报告是否已到达；未到达时把手区不判断、不取消，等下一帧。
                            // 0.3.20：没给当前标签建过桥（不应发生）时 fail-closed，不放行——桥不存在就
                            // 无法确认内嵌滚动容器是否在顶部，放行可能误刷新。
                            frame.pullReady = { hitBridges[activeTab().id]?.pullVerdictReady() ?: false }
                            val view = tab.webView
                            if (view == null || tab.renderCrashed) {
                                // 渲染崩溃页：卸下 WebView，避免旧页从半透明层透出
                                frame.removeAllViews()
                                if (view != null) {
                                    (view.parent as? ViewGroup)?.removeView(view)
                                    view.visibility = View.GONE
                                }
                            } else {
                                // A reveal veil is a native sibling of the WebView in this frame.
                                // Do not use childCount here: the veil is an intentional second child.
                                val newlyAttached = frame.indexOfChild(view) < 0
                                if (newlyAttached) {
                                    frame.removeAllViews()
                                    (view.parent as? ViewGroup)?.removeView(view)
                                    frame.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                                    finder.attach()
                                }
                                val revealTag = "luoyue-page-reveal-cover"
                                val existingVeil = frame.findViewWithTag<View>(revealTag)
                                val wasVisible = view.visibility == View.VISIBLE
                                if (!webVisible || editing) {
                                    existingVeil?.let { frame.removeView(it) }
                                    view.visibility = View.INVISIBLE
                                } else if ((newlyAttached || !wasVisible) && tab.hasPage && !tab.navCover.covering) {
                                    // Cover the retained document with a native opaque sibling before revealing it.
                                    tab.navCover = tab.navCover.onRevealStart(android.os.SystemClock.uptimeMillis())
                                    existingVeil?.let { frame.removeView(it) }
                                    val veil = View(frame.context).apply {
                                        tag = revealTag
                                        setBackgroundColor(com.seleneling.browser.tab.NavCover.coverArgb(themeDark || settings.nightMode).toInt())
                                        elevation = 1f
                                    }
                                    frame.addView(veil, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                                    view.visibility = View.VISIBLE
                                    runCatching { view.onResume() }
                                    view.invalidate()
                                    view.postInvalidateOnAnimation()
                                    (view as? LuoYueWebView)?.let { wv ->
                                        wv.beginVisualStateGeneration()
                                        wv.requestVisualState {
                                            if (tab.webView === view && view.isShown && veil.parent === frame) {
                                                view.invalidate()
                                                view.postInvalidateOnAnimation()
                                                tab.navCover = tab.navCover.onVisualStateReady()
                                                frame.removeView(veil)
                                            }
                                        }
                                    }
                                    // If Chromium never reports visual-ready, don't leave the opaque veil forever.
                                    frame.postDelayed({
                                        if (veil.parent === frame && tab.webView === view) {
                                            frame.removeView(veil)
                                            if (tab.navCover.covering) tab.navCover = tab.navCover.onStop()
                                        }
                                    }, com.seleneling.browser.tab.NavCover.REVEAL_FALLBACK_MS)
                                } else {
                                    view.visibility = if (webVisible) View.VISIBLE else View.INVISIBLE
                                }
                                // 0.3.21：INVISIBLE→VISIBLE 翻转时即使已附着也要重绘。
                                if (webVisible && !editing && view.visibility == View.VISIBLE && (newlyAttached || !wasVisible) && !tab.navCover.covering) {
                                    runCatching { view.onResume() }
                                    view.invalidate()
                                    view.postInvalidateOnAnimation()
                                }
                                // 0.3.13：新建 WebView 附着窗口后再发起首帧加载，避免 0x0 未附着导致首屏白屏
                                val deferred = tab.deferredLoadUrl
                                if (deferred != null) {
                                    val headers = tab.deferredLoadHeaders
                                    val gen = tab.deferredLoadGen
                                    tab.deferredLoadUrl = null
                                    tab.deferredLoadHeaders = emptyMap()
                                    view.post {
                                        if (tab.webView === view && tab.deferredLoadGen == gen && view.isAttachedToWindow) {
                                            if (headers.isEmpty()) view.loadUrl(deferred) else view.loadUrl(deferred, headers)
                                        }
                                    }
                                }
                            }
                        },
                    )
                    // 0.3.7：新导航提交并首帧可见前，盖住 WebView 里残留的上一页画面（见 NavCover）
                    val covering = tab.navCover.covering && webVisible && !tab.renderCrashed
                    if (covering) {
                        val coverColor = (if (tab.navCover.awaitingStart) null else pageCssBg) ?: Color(com.seleneling.browser.tab.NavCover.coverArgb(themeDark || settings.nightMode))
                        Box(
                            Modifier.fillMaxSize().background(coverColor)
                                .testTag(NavCoverSpec.TAG),
                        )
                    }
                    LaunchedEffect(tab.id, tab.navCover.shouldPoll, tab.navCover.waitingHistoryCommit) {
                        while (tab.navCover.shouldPoll) {
                            val wait = tab.navCover.nextPollDelay(android.os.SystemClock.uptimeMillis())
                            kotlinx.coroutines.delay(wait)
                            tab.navCover = tab.navCover.tick(android.os.SystemClock.uptimeMillis())
                            // 0.3.23：20 秒超时只揭开、不重载、不探空白（此前超时揭开后做一次
                            // 空白复查，白页就重载；超时本身多是网络慢，重载只会更慢）。
                        }
                    }
                    // A visual-state timeout only reveals the page. Do not infer an empty document from
                    // short text/DOM signals and restart a slow SPA while its asynchronous content is arriving.
                    LaunchedEffect(tab.id, tab.navCover.visualMissed) {
                        if (tab.navCover.visualMissed) tab.navCover = tab.navCover.clearVisualMissed()
                    }
                    // 0.3.20：首帧未提交时进度条不消失（停在最后一格）。
                    // 0.3.21：门改成 visualReady——内容真正可画之前进度条不消失。
                    // 0.3.23：永远只渲染确定态 LinearProgressIndicator(progress = { barProgress })，
                    // 进度长时间不动也不切不定态（不定态分支已删）。
                    val barProgress = com.seleneling.browser.tab.NavCover.shownProgress(covering, progress, tab.navCover.visualReady)
                    if (barProgress != null && webVisible && !tab.renderCrashed && !settings.dynamicToolbarActive) {
                        LinearProgressIndicator(
                            progress = { barProgress },
                            modifier = Modifier.fillMaxWidth().height(2.dp).align(Alignment.TopCenter),
                            color = LyAccent, trackColor = Color.Transparent,
                        )
                    }
                    if (tab.renderCrashed && webVisible) {
                        com.seleneling.browser.ui.crash.RenderCrashOverlay(
                            onReload = { reloadAfterRenderCrash() },
                            modifier = Modifier.fillMaxSize(),
                            killed = tab.renderKilled,
                        )
                    }
                },
                middle = { chromeTop, chromeBottom ->
                    val homePadding = if (atTop) {
                        PaddingValues(top = (chromeTop - statusBarDp).coerceAtLeast(0.dp) + 8.dp, bottom = floatBottomDp + 8.dp)
                    } else {
                        PaddingValues(bottom = chromeBottom + 8.dp)
                    }
                    // —— 主页：收藏 / 空白（自定义网址模式下新标签直接加载网页） ——
                    // 搜索/编辑态只显示壁纸背景，不把主页收藏透在搜索界面后面。
                    if (route == null && showHome && !editing && settings.homePageMode != HomePageMode.BLANK) {
                        FavoritesHome(
                            favorites = favorites, isIncognito = isIncognito, onWallpaper = hasWallpaper,
                            transparent = glassOn || hasWallpaper,
                            logoCornerPercent = settings.homeLogoCornerPercent,
                            favoriteCornerPercent = settings.homeFavoriteCornerPercent,
                            onOpen = { navigate(it.url) }, onSearch = { navigate(it) }, contentPadding = homePadding,
                            onLogoClick = { push(Route.Hub) },
                            onEdit = { bookmarkEditor = com.seleneling.browser.ui.home.BookmarkEditorRequest.edit(it) },
                            onCopyLink = { b ->
                                toast(context, if (PageActions.copyLink(context, b.url)) "已复制链接" else "复制失败")
                            },
                            onShare = { b -> shareLink(b.url, b.title.ifBlank { "分享" }) },
                            onRemoveFromHome = { b ->
                                bookmarkRepo.updateBookmark(b.id, b.title, b.url, isFavorite = false)
                                toast(context, "已移出主页")
                            },
                            onDelete = { b ->
                                bookmarkRepo.remove(b.id)
                                toast(context, "已删除书签")
                            },
                            onReorder = { ids -> bookmarkRepo.reorderFavorites(ids) },
                        )
                    }
                    // —— 快捷中心（胶囊保留在其上方/下方） ——
                    if (route == Route.Hub) {
                        Box(Modifier.fillMaxSize().padding(top = if (atTop) (chromeTop - statusBarDp).coerceAtLeast(0.dp) else 0.dp)) {
                            QuickHubScreen(
                                onWallpaper = hasWallpaper,
                                    onBack = { pop() },
                                contentPadding = if (atTop) PaddingValues(bottom = floatBottomDp + 8.dp) else PaddingValues(bottom = chromeBottom + 8.dp),
                                onOpen = { entry ->
                                    when (entry) {
                                        HubEntry.FREQUENT -> push(Route.Frequent)
                                        HubEntry.RECENT -> push(Route.Recent)
                                        HubEntry.BOOKMARKS -> push(Route.Bookmarks)
                                        HubEntry.HISTORY -> push(Route.History)
                                        HubEntry.DOWNLOADS -> openDownloads()
                                        HubEntry.READING_LIST -> push(Route.ReadingList)
                                    }
                                },
                            )
                        }
                    }
                },
                chrome = {
                    val capsuleState = CapsuleState(
                        host = pageHost,
                        security = pageSecurity,
                        loading = progress in 0.01f..0.99f,
                        canBack = onPage && liveCanGoBack(tab),
                        canForward = if (onPage) liveCanGoForward(tab) else route == null && showHome && hasPage,
                        canShare = onPage && hasPage,
                        tabCount = tabs.size,
                        homeSelected = route == null && showHome,
                        isIncognito = isIncognito,
                        transparentBacking = route == null && showHome && (glassOn || hasWallpaper),
                    )
                    val capsuleActions = CapsuleActions(
                        onHome = { goHome() },
                        onStartEdit = { startEditing() },
                        onSecurity = { sheet = Sheet.SHIELD },
                        onReload = { if (progress in 0.01f..0.99f) stopIn(tab) else reloadIn(tab) },
                        // 0.3.22：工具栏后退与系统返回键 / 胶囊后退走同一决策入口
                        // （TabBackPolicy.decideWithNavigation + goBackIn），不再直接调 goBackIn。
                        onBack = { dispatchCapsule(com.seleneling.browser.settings.CapsuleAction.BACK) },
                        onForward = {
                            if (showHome && hasPage) tab.showHome = false else goForwardIn(tab)
                        },
                        onShare = { sharePage() },
                        onTabs = { openOverview() },
                        onMenu = { focusManager.clearFocus(); refreshSnapshot(); sheet = Sheet.MENU },
                    )
                    val chromeTint = if (onPage) tab.themeTint else null
                    when {
                        // 0.2.9：灵动工具栏展开态（设计稿 23）
                        islandMode && islandReserve != null -> {
                            val trState = if (!showHome && hasPage) tabTranslateStates[tab.id] else null
                            val trColor = if (trState?.active == true) androidx.compose.ui.graphics.Color(translateConfig.effectiveMarkPalette().swatchArgb) else null
                            DynamicToolbarExpanded(
                                capsuleState, capsuleActions, cameraBand = islandReserve, style = settings.islandStyle,
                                isHome = showHome && route == null,
                                onScan = { openScanner() },
                                chipLayout = com.seleneling.browser.search.QuickSwitch.layout(
                                    settings.quickSwitchEngines, activeSearchEngine, chipSides,
                                ),
                                onEngineTap = { e -> pendingQuickEngine = e to false },
                                onEngineLongPress = { e -> pendingQuickEngine = e to true },
                                cutoutCenterWindowPx = topCutouts.firstOrNull()?.let { (it.left + it.right) / 2f },
                                cutoutWidthPx = topCutouts.firstOrNull()?.let { it.right - it.left } ?: 0f,
                                bandGeometry = chipBandGeometry,
                                translateProgress = trState?.progressFraction,
                                translateColor = trColor,
                                // 0.3.20：展开条上的任何触摸都重置自动收回计时。
                                onInteract = { islandInteractionTick++ },
                            )
                        }
                        // 顶部紧凑工具栏（设计稿 21）：主页 / 快捷中心 / 「顶部」模式浏览
                        atTop -> TopCompactToolbar(capsuleState, capsuleActions, tint = chromeTint)
                        else -> BottomCapsule(state = capsuleState, actions = capsuleActions, tint = chromeTint, atTop = false)
                    }
                },
                collapsedChrome = {
                    if (islandMode) {
                        val trState = if (!showHome && hasPage) tabTranslateStates[tab.id] else null
                        val trColor = if (trState?.active == true) androidx.compose.ui.graphics.Color(translateConfig.effectiveMarkPalette().swatchArgb) else null
                        DynamicToolbarPill(
                            url = if (onPage && hasPage) currentUrl else "", security = pageSecurity,
                            style = settings.islandStyle, tuning = settings.islandTuning,
                            progress = progress.takeIf { it in 0.01f..0.99f },
                            cutouts = topCutouts, topInset = topInsetPx, position = settings.islandPosition,
                            onPillRect = { r -> if (islandPill != r) islandPill = r },
                            actions = IslandActions(
                                onExpand = { collapser.expand() },
                                onBack = { dispatchCapsule(com.seleneling.browser.settings.CapsuleAction.BACK) },
                                onForward = { dispatchCapsule(com.seleneling.browser.settings.CapsuleAction.FORWARD) },
                                onRefresh = { dispatchCapsule(com.seleneling.browser.settings.CapsuleAction.REFRESH) },
                                // 0.3.20：胶囊下拉刷新接上「页面在顶部」门（与把手区同一套判断）。
                                canPullRefresh = { capsuleCanPullRefresh() },
                                mapping = settings.capsuleGestures,
                                onPerform = { dispatchCapsule(it) },
                                flash = pillFlash,
                            ),
                            refreshing = pullRefreshing,
                            translateProgress = trState?.progressFraction,
                            translateColor = trColor,
                            // Issue #8 / 落月：胶囊下方的 40×4dp 蓝色把手不再显示（只关绘制，
                            // 下拉刷新触摸区仍由网页层 HandleZoneFrame 判定，功能不变）。
                            showHandle = false,
                        )
                    } else {
                        CollapsedCapsule(
                            host = pageHost, security = pageSecurity,
                            onExpand = { collapser.expand() },
                            tint = if (onPage) tab.themeTint else null,
                        )
                    }
                },
                islandReserve = islandReserve,
                islandEdgeToEdge = false,
                islandPageTop = islandPageTop,
                onDismissExpanded = if (islandMode && collapseAllowed) ({ collapser.collapse() }) else null,
                bottomAccessory = if (findOpen) {
                    {
                        FindBar(
                            query = findState.query, count = findState.matchCount, index = findState.activeIndex,
                            onQuery = { finder.updateQuery(it) }, onNext = { finder.next() },
                            onPrevious = { finder.previous() }, onClose = { closeFind() },
                        )
                    }
                } else {
                    null
                },
                overlay = {
                    if (editing && chromeVisible) {
                        var suggestions by remember { mutableStateOf(emptyList<com.seleneling.browser.data.Suggestion>()) }
                        LaunchedEffect(field.text, history, bookmarks, isIncognito, settings.onlineSuggestions, activeSearchEngine) {
                            val q = field.text
                            val local = com.seleneling.browser.search.SearchSuggestions.local(q, history, bookmarks)
                            suggestions = local
                            val engine = activeSearchEngine
                            if (!com.seleneling.browser.search.SearchSuggestions.canFetchOnline(q, engine, settings.onlineSuggestions, isIncognito)) return@LaunchedEffect
                            kotlinx.coroutines.delay(com.seleneling.browser.search.SearchSuggestions.DEBOUNCE_MS)
                            val online = kotlinx.coroutines.withTimeoutOrNull(com.seleneling.browser.search.SearchSuggestions.TIMEOUT_MS.toLong()) {
                                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                    com.seleneling.browser.search.SearchSuggestions.fetch(engine, q, com.seleneling.browser.search.HttpsSuggestFetcher)
                                }
                            }
                            if (online != null) suggestions = com.seleneling.browser.search.SearchSuggestions.merge(q, local, online)
                        }
                        EditingPanel(
                            atTop = atTop,
                            baseColor = if (islandMode || (hasWallpaper && onWallpaperScreen)) androidx.compose.ui.graphics.Color.Transparent else baseColor,
                            modifier = Modifier.align(if (atTop) Alignment.TopCenter else Alignment.BottomCenter),
                            flushTop = islandMode,
                            suggestions = { SuggestionCard(field.text, suggestions, onPick = { s ->
                                if (s.kind == com.seleneling.browser.data.SuggestionKind.SEARCH) search(s.target) else navigate(s.target)
                            }, onFill = { filled ->
                                field = field.copy(text = filled, selection = androidx.compose.ui.text.TextRange(filled.length))
                            }) },
                            capsule = {
                                if (islandMode && islandReserve != null) {
                                    com.seleneling.browser.ui.chrome.DynamicToolbarEditing(
                                        field = field, isIncognito = isIncognito,
                                        onFieldChange = { field = it },
                                        onGo = { AddressInput.submit(field.text, activeSearchTemplate)?.let(::navigate) },
                                        onCancel = { stopEditing() },
                                        cameraBand = islandReserve,
                                        style = settings.islandStyle,
                                        chipLayout = com.seleneling.browser.search.QuickSwitch.layout(
                                            settings.quickSwitchEngines, activeSearchEngine, chipSides,
                                        ),
                                        onEngineTap = { e -> pendingQuickEngine = e to false },
                                        onEngineLongPress = { e -> pendingQuickEngine = e to true },
                                        cutoutCenterWindowPx = topCutouts.firstOrNull()?.let { (it.left + it.right) / 2f },
                                        cutoutWidthPx = topCutouts.firstOrNull()?.let { it.right - it.left } ?: 0f,
                                        bandGeometry = chipBandGeometry,
                                    )
                                } else {
                                    EditingCapsule(
                                        field = field, isIncognito = isIncognito,
                                        onFieldChange = { field = it },
                                        onGo = { AddressInput.submit(field.text, activeSearchTemplate)?.let(::navigate) },
                                        onCancel = { stopEditing() },
                                    )
                                }
                            },
                        )
                    }
                },
            )

            // —— 全屏页面 ——
            when (val r = route) {
                null, Route.Hub -> Unit
                Route.ViewSource -> {
                    val src = pageSource
                    if (src == null) {
                        pop()
                    } else {
                        com.seleneling.browser.ui.source.ViewSourceScreen(
                            source = src,
                            onBack = { pop(); pageSource = null },
                            onFind = { pop(); pageSource = null; showFind = true; finder.attach() },
                            onWallpaper = hasWallpaper,
                        )
                    }
                }
                Route.HomeCustomize -> com.seleneling.browser.ui.settings.HomeCustomizeScreen(
                    logoPercent = settings.homeLogoCornerPercent,
                    favoritePercent = settings.homeFavoriteCornerPercent,
                    onLogoChange = { p -> settingsStore.update { it.copy(homeLogoCornerPercent = com.seleneling.browser.ui.home.HomeIconShape.clamp(p)) } },
                    onFavoriteChange = { p -> settingsStore.update { it.copy(homeFavoriteCornerPercent = com.seleneling.browser.ui.home.HomeIconShape.clamp(p)) } },
                    onReset = {
                        settingsStore.update {
                            it.copy(
                                homeLogoCornerPercent = com.seleneling.browser.ui.home.HomeIconShape.DEFAULT_LOGO,
                                homeFavoriteCornerPercent = com.seleneling.browser.ui.home.HomeIconShape.DEFAULT_FAVORITE,
                            )
                        }
                    },
                    onBack = { pop() },
                    onWallpaper = hasWallpaper,
                )
                Route.Settings -> SettingsScreen(
                    settings = settings,
                    wallpaperName = wallpaper.name,
                    onWallpaper = hasWallpaper,
                    actions = SettingsActions(
                        onBack = { pop() },
                        onOption = { option = it },
                        onUpdate = { settingsStore.update(it) },
                        onWallpaper = { push(Route.Wallpaper) },
                        onScripts = { push(Route.Scripts) },
                        onVault = if (isIncognito) null else ({ push(Route.Vault) }),
                        onExport = if (isIncognito) null else ({ push(Route.ExportData) }),
                        onImport = if (isIncognito) null else ({ push(Route.ImportData) }),
                        onHomeCustomize = { push(Route.HomeCustomize) },
                        onTranslate = { push(Route.TranslateSettings) },
                        translateSummary = translateConfig.activeFreeEngine()?.let { "${it.label}（免费）" }
                            ?: translateConfig.activeAiProvider()?.name
                            ?: "谷歌翻译（免费）",
                        onDefaultBrowser = {
                            val intents = com.seleneling.browser.system.DefaultBrowser.requestIntents(context)
                            val first = intents.firstOrNull()
                            if (first != null && first.action == "android.app.role.action.REQUEST_ROLE") {
                                runCatching { defaultBrowserLauncher.launch(first) }.onFailure {
                                    com.seleneling.browser.system.DefaultBrowser.launch(context) { i -> context.startActivity(i) }
                                }
                            } else if (!com.seleneling.browser.system.DefaultBrowser.launch(context) { i -> context.startActivity(i) }) {
                                toast(context, "没有找到系统的默认应用设置")
                            }
                        },
                    ),
                    isDefaultBrowser = isDefaultBrowser,
                    restorePolicy = settings.restorePolicy,
                )
                // 0.3.7：与设置页同层（有壁纸 / 玻璃时透出背景，设计稿 43–45 glass）
                Route.Vault -> com.seleneling.browser.ui.vault.VaultFlow(
                    settings = settings,
                    onUpdateSettings = { settingsStore.update(it) },
                    onBack = { pop() },
                    onOpenUrl = { openInNewTab(it) },
                    onWallpaper = hasWallpaper,
                )
                Route.ExportData -> com.seleneling.browser.ui.export.ExportFlow(
                    fingerprintSetting = settings.vaultFingerprint,
                    onBack = { pop() },
                    onWallpaper = hasWallpaper,
                )
                Route.ImportData -> com.seleneling.browser.ui.export.ImportFlow(
                    fingerprintSetting = settings.vaultFingerprint,
                    onBack = { pop() },
                    onWallpaper = hasWallpaper,
                )
                else -> Box(Modifier.fillMaxSize()) {
                    ProvideBackdrop(null) {
                        when (r) {
                            Route.Wallpaper -> WallpaperPickerScreen(
                                current = wallpaper,
                                onBack = { pop() },
                                onPreview = { push(Route.WallpaperPreview(it)) },
                                onPickFromGallery = {
                                    pickMedia.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                },
                            )
                            is Route.WallpaperPreview -> WallpaperPreviewScreen(
                                choice = r.choice, favorites = favorites,
                                onCancel = { wallpaperStore.discardPending(r.choice); pop() },
                                onApply = { wallpaperStore.apply(r.choice); pop(); toast(context, "已应用壁纸「${r.choice.name}」") },
                            )
                            Route.Bookmarks -> CompositionLocalProvider(LocalFaviconNetworkEnabled provides !isIncognito) {
                                BookmarksPage(
                                    undoVisible = libraryUndo != null,
                                    onWallpaper = hasWallpaper,
                                    items = bookmarks,
                                    onBack = { pop() },
                                    onOpen = { navigate(it) },
                                    onUpdate = { bookmarkRepo.update(it) },
                                    onDelete = { id -> bookmarkRepo.removeForUndo(id)?.let { libraryUndo = LibraryUndo.OfBookmark(it) } },
                                    folders = bookmarkFolders,
                                    onCreateFolder = { name, parentId -> bookmarkRepo.createFolder(name, parentId) },
                                    onRenameFolder = { id, name -> bookmarkRepo.renameFolder(id, name) },
                                    onMoveFolder = { id, parentId -> bookmarkRepo.moveFolder(id, parentId) },
                                    onMoveBookmark = { id, folderId -> bookmarkRepo.moveBookmark(id, folderId) },
                                    onDeleteFolder = { id -> bookmarkRepo.deleteFolder(id) },
                                )
                            }
                            Route.History -> HistoryPage(
                                undoVisible = libraryUndo != null,
                                onWallpaper = hasWallpaper,
                                items = history,
                                onBack = { pop() },
                                onOpen = { navigate(it) },
                                onDelete = { url -> historyRepo.removeForUndo(url)?.let { libraryUndo = LibraryUndo.OfHistory(it) } },
                                onClear = { historyRepo.clear() },
                            )
                            Route.Recent -> RecentPage(
                                undoVisible = libraryUndo != null,
                                onWallpaper = hasWallpaper,
                                items = historyRepo.recent(20),
                                onBack = { pop() },
                                onOpen = { navigate(it) },
                                onDelete = { url -> historyRepo.removeForUndo(url)?.let { libraryUndo = LibraryUndo.OfHistory(it) } },
                            )
                            Route.RecentlyClosed -> com.seleneling.browser.ui.pages.RecentlyClosedPage(
                                items = closedStore.load(),
                                onBack = { pop() },
                                onWallpaper = hasWallpaper,
                                onOpen = { t ->
                                    pop()
                                    closedStore.remove(t.id)
                                    openInNewTab(t.url)
                                },
                            )
                            Route.Frequent -> FrequentPage(
                                undoVisible = libraryUndo != null,
                                onWallpaper = hasWallpaper,
                                items = historyRepo.frequent(20),
                                onBack = { pop() },
                                onOpen = { navigate(it) },
                                onDelete = { url -> historyRepo.removeForUndo(url)?.let { libraryUndo = LibraryUndo.OfHistory(it) } },
                            )
                            Route.Downloads -> DownloadsPage(
                                items = downloadItems,
                                onBack = { pop() },
                                onWallpaper = hasWallpaper,
                                onOpenFile = { openDownloadFile(it) },
                                onDelete = { downloads.store.remove(it) },
                                onRefresh = { downloads.refreshSystemDownloads() },
                                onRetry = { item -> downloads.retry(item)?.let { toast(context, it) } },
                                onCancel = { item -> downloads.cancel(item) },
                                onPause = { item -> downloads.pause(item) },
                                onResume = { item -> downloads.resume(item) },
                                onRename = { item, name -> downloads.rename(item, name)?.let { toast(context, it) } },
                                onRedownload = { item -> downloads.redownload(item)?.let { toast(context, it) } },
                                onCopyLink = { item ->
                                    val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
                                    clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("下载链接", item.url))
                                    toast(context, "已复制下载链接")
                                },
                                onShare = { item -> downloads.share(item)?.let { toast(context, it) } },
                                onDeleteConfirmed = { item, deleteLocal -> downloads.delete(item, deleteLocal) },
                            )
                            Route.ReadingList -> ReadingListPage(
                                items = readingList,
                                onBack = { pop() },
                                onWallpaper = hasWallpaper,
                                onOpen = { navigate(it) },
                                onMarkRead = { url, read -> readingRepo.markRead(url, read) },
                                onDelete = { readingRepo.remove(it) },
                            )
                            Route.Scripts -> ScriptManagerFlow(
                                onBack = { pop() },
                                documentStartSupported = ScriptRuntime.documentStartScriptSupported(),
                                onWallpaper = hasWallpaper,
                            )
                            Route.TranslateSettings -> com.seleneling.browser.ui.translate.TranslateSettingsScreen(
                    config = translateConfig,
                    maskedKeyFor = { id ->
                        val raw = translateStore.keyStore.readKey(id).orEmpty()
                        if (raw.isBlank()) "" else com.seleneling.browser.translate.TranslateUrlPolicy.maskApiKey(raw)
                    },
                    onBack = { pop() },
                    onSelectEngine = { translateStore.setActiveEngine(it) },
                    onChangeDisplayMode = { translateStore.setDisplayMode(it) },
                    onChangeTargetLang = { translateStore.setTargetLang(it) },
                    onChangeTextStyle = { style ->
                        translateStore.setTextStyle(style)
                        val cur = translateStore.current
                        tabs.forEach { t ->
                            t.webView?.let { wv -> translators[t.id]?.updateStyle(wv, style, cur.accentColor, cur.customMarkColorHex) }
                        }
                    },
                    onChangeAccentColor = { accent ->
                        translateStore.setAccentColor(accent)
                        val cur = translateStore.current
                        tabs.forEach { t ->
                            t.webView?.let { wv -> translators[t.id]?.updateStyle(wv, cur.textStyle, accent, null) }
                        }
                    },
                    onChangeCustomMarkColor = { hex ->
                        translateStore.setCustomMarkColor(hex)
                        val cur = translateStore.current
                        tabs.forEach { t ->
                            t.webView?.let { wv -> translators[t.id]?.updateStyle(wv, cur.textStyle, cur.accentColor, cur.customMarkColorHex) }
                        }
                    },
                    onChangeAutoTranslateDynamic = { enabled ->
                        translateStore.setAutoTranslateDynamic(enabled)
                        tabs.forEach { t ->
                            t.webView?.let { wv -> translators[t.id]?.updateAutoObserve(wv, enabled) }
                        }
                    },
                    onChangeRememberSiteTranslations = { enabled ->
                        translateStore.setRememberSiteTranslations(enabled)
                    },
                    onChangeMyMemoryEmail = { email ->
                        translateStore.setMyMemoryEmail(email)
                    },
                    onChangeConcurrency = { value -> translateStore.setConcurrency(value) },
                    onChangeFallbackEngines = { ids -> translateStore.setFallbackEngines(ids) },
                    memoryStats = remember(translateMemoryGen) { translateMemory.stats() },
                    onClearMemory = {
                        translateMemory.clearAll()
                        translateMemoryGen++
                    },
                    onSavePreset = { id, baseUrl, model, key -> translateStore.savePresetOverride(id, baseUrl, model, key) },
                    onSaveCustom = { existingId, name, baseUrl, model, proto, key ->
                        translateStore.saveCustomProvider(existingId, name, baseUrl, model, proto, key) != null
                    },
                    onDeleteCustom = { translateStore.deleteCustomProvider(it) },
                    onClearKey = { translateStore.clearProviderKey(it) },
                    onTestConnection = { provider, typedKey ->
                        val key = typedKey.ifBlank { translateStore.keyStore.readKey(provider.id).orEmpty() }
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            translateClient.testConnection(provider, key)
                        }
                    },
                    onWallpaper = hasWallpaper,
                )
                Route.Hub, Route.Settings, Route.Vault, Route.ExportData, Route.ViewSource, Route.HomeCustomize -> Unit
                        }
                    }
                }
            }

            // —— 书签 / 历史左滑删除后的撤销条（约 5 秒） ——
            libraryUndo?.let { u ->
                if (route == Route.Bookmarks || route == Route.History || route == Route.Recent || route == Route.Frequent) {
                    Box(Modifier.fillMaxSize()) {
                        UndoBar(
                            message = u.message, key = u,
                            onUndo = {
                                when (u) {
                                    is LibraryUndo.OfBookmark -> bookmarkRepo.restore(u.removed)
                                    is LibraryUndo.OfHistory -> historyRepo.restore(u.removed)
                                }
                                libraryUndo = null
                            },
                            onTimeout = { if (libraryUndo === u) libraryUndo = null },
                            modifier = Modifier.align(Alignment.BottomCenter),
                        )
                    }
                }
            }

            // —— 0.3.9 关闭标签撤销条（设计稿 54） ——
            undoPrompt?.let { p ->
                if (route == null && !showOverview) {
                    Box(Modifier.fillMaxSize()) {
                        com.seleneling.browser.ui.components.TabUndoBar(
                            message = p.label(),
                            key = p,
                            url = p.url,
                            title = p.title,
                            onUndo = { undoLastClose() },
                            onTimeout = { /* LaunchedEffect(undoPrompt) 到期清理 */ },
                            modifier = Modifier.align(Alignment.BottomCenter),
                        )
                    }
                }
            }

            // —— 0.3.2 下载提示（设计稿 32）：底栏上方 12dp，三态共用一个位置，新提示替换旧提示 ——
            downloadPrompt?.let { ev ->
                val ui = com.seleneling.browser.ui.downloads.DownloadPromptUi.from(ev)
                LaunchedEffect(ev) {
                    kotlinx.coroutines.delay(ui.durationMs)
                    if (downloadPrompt === ev) downloadPrompt = null
                }
                val barGap = if (!atTop && route == null && !showOverview) 76.dp else 12.dp
                Box(Modifier.fillMaxSize()) {
                    com.seleneling.browser.ui.downloads.DownloadPromptBar(
                        ui = ui,
                        onClick = { downloadPrompt = null; openDownloads() },
                        onAction = {
                            downloadPrompt = null
                            when (ev) {
                                is com.seleneling.browser.download.DownloadEvent.Started -> openDownloads()
                                is com.seleneling.browser.download.DownloadEvent.Completed ->
                                    downloads.store.get(ev.item.id)?.let { openDownloadFile(it) }
                                is com.seleneling.browser.download.DownloadEvent.Failed ->
                                    downloads.retry(ev.item)?.let { toast(context, it) }
                            }
                        },
                        modifier = Modifier.align(Alignment.BottomCenter)
                            .padding(horizontal = 12.dp)
                            .padding(bottom = com.seleneling.browser.ui.components.floatingBottomInset() + barGap),
                    )
                }
            }

            // —— 0.3.2 脚本链接：「安装脚本？」面板（设计稿 30 / 30b / 31） ——
            scriptSession?.let { s ->
                com.seleneling.browser.ui.scripts.ScriptLinkHost(
                    session = s, store = scriptStore, scope = scope, context = context,
                    onOpenNormally = { url -> openScriptLinkNormally(activeTab().webView, url, s.referer) },
                    onMessage = { toast(context, it) },
                    onClose = { if (scriptSession === s) scriptSession = null },
                )
            }

            // —— 标签总览 ——
            if (showOverview) ProvideBackdrop(if (hasWallpaper) wallpaperGlass else null) {
                TabOverview(
                    tabs = tabs, activeId = activeId, isIncognito = isIncognito,
                    onSelect = { switchTo(it); showOverview = false },
                    onClose = { closeTab(it) },
                    onNewTab = { newTab() },
                    onDone = { showOverview = false },
                    onSwitchMode = { incognito ->
                        showOverview = false
                        if (incognito) onOpenIncognito(null) else onOpenNormal()
                    },
                    onTabGroups = { showGroupSheet = true },
                    onWallpaper = hasWallpaper,
                    wallpaper = { WallpaperLayer(wallpaper, wallpaperImage, Modifier.fillMaxSize()) },
                    // 0.3.23 标签组：隐身窗口不传分组（总览页内也按无分组渲染、隐藏入口）。
                    groups = if (isIncognito) emptyList() else groups,
                    onToggleGroupCollapsed = { toggleTabGroupCollapsed(it) },
                    onNewTabInGroup = { newTabInGroup(it) },
                    onRenameGroup = { g, name -> renameTabGroup(g, name) },
                    onRecolorGroup = { g, color -> recolorTabGroup(g, color) },
                    onDissolveGroup = { dissolveTabGroup(it) },
                    onCloseGroup = { closeTabGroup(it) },
                    onMoveTabToGroup = { tab, gid -> moveTabToGroup(tab, gid) },
                )
                // 0.3.23：标签组管理（新建分组 + 分组列表），叠在总览页之上。
                if (showGroupSheet) {
                    TabGroupManageDialog(
                        groups = groups,
                        tabCounts = tabs.filter { it.groupId != null }.groupingBy { it.groupId!! }.eachCount(),
                        onCreate = { name, color -> createTabGroup(name, color) },
                        onRename = { g, name -> renameTabGroup(g, name) },
                        onRecolor = { g, color -> recolorTabGroup(g, color) },
                        onDissolve = { dissolveTabGroup(it) },
                        onCloseGroup = { closeTabGroup(it) },
                        onNewTabInGroup = { newTabInGroup(it); showGroupSheet = false },
                        onDismiss = { showGroupSheet = false },
                    )
                }
            }

            // —— 弹层 ——
            when (sheet) {
                Sheet.MENU -> MainMenuSheet(
                    cells = mainMenuCells(
                        MainMenuState(
                            isIncognito = isIncognito,
                            desktopMode = tab.desktopMode || settings.desktopModePolicy == DesktopModePolicy.ALWAYS,
                            siteProtection = hasPage && settings.isProtectionActive(currentHost),
                            hasPage = menuHasPage,
                            nightMode = settings.nightMode,
                            noImages = settings.noImages,
                            include039Cells = true,
                            httpPage = com.seleneling.browser.source.ViewSource.isHttpPage(currentUrl) && hasPage && route == null && !showHome,
                            adblockBadge = com.seleneling.browser.privacy.adblock.AdblockCatalog.menuBadge(
                                com.seleneling.browser.privacy.adblock.AdblockEngine.get(context).easylistReady(),
                                tab.adblockBlockedCount,
                            ),
                            includeTranslateCell = true,
                            translating = tabTranslateStates[tab.id]?.active == true,
                            // 0.3.21：与 onAddBookmark 同一口径（findByUrl 精确匹配），菜单打开时实时查
                            // 0.3.22：主页上强制 false——tab.url 仍是上一页地址，不能把上一页的收藏状态带到主页
                            isBookmarked = menuHasPage && bookmarkRepo.findByUrl(currentUrl) != null,
                            isHome = showHome,
                        ),
                        MainMenuActions(
                            onIncognito = {
                                if (isIncognito) toast(context, "当前已是隐身窗口")
                                else { sheet = null; onOpenIncognito(null) }
                            },
                            onDesktopMode = {
                                if (settings.desktopModePolicy == DesktopModePolicy.ALWAYS) {
                                    toast(context, "设置里电脑模式为「始终电脑版」")
                                } else {
                                    tab.desktopMode = !tab.desktopMode
                                    webView?.let { applyIdentity(tab, it, it.url); if (hasPage) reloadIn(tab) }
                                }
                            },
                            onSiteProtection = {
                                val host = currentHost ?: return@MainMenuActions
                                if (!settings.blockTrackers) {
                                    settingsStore.update { it.copy(blockTrackers = true, protectionExemptHosts = it.protectionExemptHosts - host) }
                                } else {
                                    settingsStore.setSiteProtection(host, !settings.isProtectionActive(host))
                                }
                                reloadIn(tab)
                            },
                            onFindInPage = { sheet = null; showFind = true; finder.attach() },
                            onAddBookmark = {
                                sheet = null
                                if (showHome) {
                                    // 0.3.22：主页没有当前页面，点书签格开空白编辑器新增；不删上一页的书签
                                    bookmarkEditor = com.seleneling.browser.ui.home.BookmarkEditorRequest.add("", "", isFavorite = true)
                                } else {
                                    // 0.3.21：已收藏时点菜单取消书签，否则打开编辑器新增；与菜单显示同一口径
                                    val existing = bookmarkRepo.findByUrl(currentUrl)
                                    if (existing != null) {
                                        bookmarkRepo.remove(existing.id)
                                        toast(context, "已取消书签")
                                    } else bookmarkEditor = com.seleneling.browser.ui.home.BookmarkEditorRequest.add(
                                        pageTitle, currentUrl, isFavorite = true,
                                    )
                                }
                            },
                            onNightMode = {
                                val on = !settings.nightMode
                                settingsStore.update { it.copy(nightMode = on) }
                                toast(context, if (on) "已开启夜间模式" else "已关闭夜间模式")
                            },
                            onNoImages = {
                                val on = !settings.noImages
                                settingsStore.update { it.copy(noImages = on) }
                                toast(context, if (on) "已开启无图模式，网页图片不再加载" else "已关闭无图模式")
                            },
                            onShare = { sheet = null; sharePage() },
                            onCopyLink = {
                                sheet = null
                                toast(context, if (PageActions.copyLink(context, currentUrl)) "已复制链接" else "复制失败")
                            },
                            onRefresh = { sheet = null; reloadIn(tab) },
                            onFullscreen = {
                                sheet = null
                                fullscreen = true
                                fullscreenBackPress.reset()
                                toast(context, "已进入全屏，双击返回键退出")
                            },
                            onTextSize = { sheet = Sheet.TEXT_SIZE },
                            onSavePage = {
                                sheet = null
                                val v = webView
                                if (v == null) toast(context, "没有可保存的网页")
                                else PageActions.savePage(context, v, pageTitle, currentUrl, isIncognito) { msg -> toast(context, msg) }
                            },
                            onAddToHome = {
                                sheet = null
                                val url = currentUrl
                                val title = pageTitle
                                scope.launch {
                                    // 隐身窗口不为快捷方式去联网取站点图标，直接用首字图块
                                    val icon = if (isIncognito) null else kotlinx.coroutines.withTimeoutOrNull(2500) {
                                        runCatching { com.seleneling.browser.data.favicon.FaviconRepository.from(context).load(url) }.getOrNull()
                                    }
                                    PageActions.addToHome(context, title, url, icon)?.let { toast(context, it) }
                                }
                            },
                            onScripts = { sheet = null; push(Route.Scripts) },
                            onBookmarks = { sheet = null; push(Route.Bookmarks) },
                            onHistory = { sheet = null; push(Route.History) },
                            onDownloads = { openDownloads() },
                            onTranslate = { sheet = null; toggleTranslate(tab) },
                            onTranslateSettings = { sheet = null; push(Route.TranslateSettings) },
                            onSettings = { sheet = null; push(Route.Settings) },
                            onViewSource = {
                                sheet = null
                                capturePageSource()
                            },
                            onAdblock = { sheet = Sheet.SITE_ADBLOCK },
                            onExit = {
                                sheet = null
                                context.findActivity()?.finishAndRemoveTask()
                            },
                        ),
                    ),
                    onDismiss = { sheet = null },
                    host = if (hasPage && route == null && !showHome) AddressInput.displayHost(currentUrl) else null,
                )
                Sheet.SITE_ADBLOCK -> {
                    val host = currentHost.orEmpty()
                    val engine = com.seleneling.browser.privacy.adblock.AdblockEngine.get(context)
                    com.seleneling.browser.ui.adblock.SiteAdblockSheet(
                        host = host.ifBlank { "此网站" },
                        blocking = host.isNotBlank() && !engine.isSiteAllowed(host) && engine.isEnabled(),
                        onToggle = { on ->
                            if (host.isNotBlank()) {
                                engine.setAllowHost(host, allow = !on)
                                if (on && !engine.isEnabled()) engine.setEnabled(true)
                                reloadIn(tab)
                            }
                        },
                        onDismiss = { sheet = null },
                    )
                }
                Sheet.TEXT_SIZE -> TextSizeSheet(
                    zoom = settings.textZoom,
                    onZoom = { z -> settingsStore.update { it.copy(textZoom = TextZoom.clamp(z)) } },
                    onPageZoomOut = { tab.webView?.zoomOut() },
                    onPageZoomIn = { tab.webView?.zoomIn() },
                    onDismiss = { sheet = null },
                )
                Sheet.SHIELD -> LyBottomSheet(title = "拦截明细", onDismiss = { sheet = null }) {
                    val active = settings.isProtectionActive(currentHost)
                    val blockedHosts = tab.blockedHosts
                    ListRow(
                        if (active) "本页已拦截 ${blockedHosts.size} 个跟踪主机" else "本站已关闭站点防护",
                        if (currentUrl.startsWith("https://", true)) "安全连接（HTTPS）" else "非安全连接",
                    ) {}
                    if (active && blockedHosts.isEmpty()) ListRow("本页还没有拦截记录", null) {}
                    blockedHosts.forEach { ListRow(it, null) {} }
                }
                null -> Unit
            }
            option?.let { opt ->
                SettingsOptionSheet(
                    option = opt,
                    settings = settings,
                    onUpdate = { settingsStore.update(it) },
                    onDismiss = { option = null },
                    onClearData = { selection ->
                        val plan = planBrowsingDataClear(selection, isIncognito)
                        if (plan.history) {
                            historyRepo.clear()
                            tabs.forEach { it.webView?.clearHistory() }
                        }
                        if (plan.cache) tabs.forEach { it.webView?.clearCache(true) }
                        // Cookie / 网站数据只清普通配置：隐身进程绝不调用这两个 API，
                        // 隐身数据由独立 Profile / 独立进程关闭时自行丢弃。
                        if (plan.cookies) {
                            CookieManager.getInstance().removeAllCookies(null)
                            CookieManager.getInstance().flush()
                        }
                        if (plan.siteData) WebStorage.getInstance().deleteAllData()
                        toast(context, "已清除所选数据")
                    },
                )
            }

            // 0.3.7 设计稿 42：登录后保存密码卡片（与恢复卡片同一位置、同一套样式）
            val offer = savePrompt
            val showSave = offer != null && offer.first.tabId == activeId && pendingRestore == null && route == null && !showOverview && !isIncognito
            val saveActivity = remember(context) { context.findFragmentActivity() }
            var saveRevealed by remember { mutableStateOf(false) }
            androidx.compose.runtime.DisposableEffect(saveActivity, showSave, saveRevealed) {
                com.seleneling.browser.vault.SecureWindow.set(saveActivity, showSave && saveRevealed, "save-card")
                onDispose { com.seleneling.browser.vault.SecureWindow.set(saveActivity, false, "save-card") }
            }
            if (showSave && offer != null) {
                Box(Modifier.align(Alignment.BottomCenter).padding(bottom = com.seleneling.browser.ui.components.floatingBottomInset())) {
                    com.seleneling.browser.ui.vault.SavePasswordCard(
                        prompt = offer.second,
                        onSave = { username ->
                            val c = offer.first
                            runCatching { vaultLazy.value.save(c.origin, c.pageUrl, username, c.password) }
                                .onSuccess { toast(context, if (offer.second.isUpdate) "已更新密码" else "已保存到密码保险箱") }
                            savePrompt = null
                        },
                        onDismiss = { if (savePrompt === offer) savePrompt = null },
                        onNever = {
                            runCatching { vaultLazy.value.addNever(offer.first.origin) }
                            savePrompt = null
                        },
                        onRevealedChange = { saveRevealed = it },
                    )
                }
            }
            // 0.3.20：已保存账号的小胶囊（只显示账号名，与保存卡片 / 恢复卡片同一位置，互斥）。
            // 只在页面确实有登录表单时显示（refreshFillOffer 里已用 JS 探测过）；多账号只显示
            // 最近使用的一个（entries.first()，entriesFor 已按 lastUsedAt 倒序排），不展开。
            val fillEntries = fillOffer
            val showFill = fillEntries != null && fillEntries.isNotEmpty() && !showSave && pendingRestore == null && route == null && !showOverview && !isIncognito
            if (showFill && fillEntries != null) {
                // 点胶囊外空白处关闭：全屏透明层只观察触摸、不消费事件，网页照常响应；
                // 胶囊在它上面，点胶囊本身不会落到这层上（点中胶囊走填充）。
                Box(
                    Modifier.fillMaxSize().pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                if (event.type == PointerEventType.Press) fillOffer = null
                            }
                        }
                    },
                )
                val first = fillEntries.first()
                Box(Modifier.align(Alignment.BottomCenter).padding(bottom = com.seleneling.browser.ui.components.floatingBottomInset())) {
                    com.seleneling.browser.ui.vault.FillAccountCapsule(
                        username = first.username,
                        onFill = { fillWith(first) },
                    )
                }
            }
            val held = pendingRestore
            if (held != null && route == null && !showOverview) {
                Box(Modifier.align(Alignment.BottomCenter).padding(bottom = com.seleneling.browser.ui.components.floatingBottomInset())) {
                    com.seleneling.browser.ui.contextmenu.RestoreAskCard(
                        state = held,
                        rememberChoice = restoreRemember,
                        onRememberChange = { restoreRemember = it },
                        onRestore = { applyRestore() },
                        onSkip = { skipRestore() },
                        onTimeout = { skipRestore(fromTimeout = true) },
                    )
                }
            }

            if (scanOpen) {
                com.seleneling.browser.ui.scan.ScanScreen(
                    hasCamera = !scanAlbumOnly,
                    onClose = { scanOpen = false },
                    onOpenUrl = { u -> scanOpen = false; navigate(u) },
                    onSearch = { q -> scanOpen = false; search(q) },
                    onCopy = { text ->
                        com.seleneling.browser.ui.settings.copyText(context, text)
                        toast(context, "已复制")
                    },
                )
            }

                        backgroundHintId?.let { hid ->
                if (contextMenu == null) {
                    Box(Modifier.align(Alignment.BottomCenter).padding(bottom = com.seleneling.browser.ui.components.floatingBottomInset() + 8.dp)) {
                        com.seleneling.browser.ui.contextmenu.BackgroundOpenHint(
                            onView = {
                                tabs.find { it.id == hid }?.let { switchTo(it) }
                                backgroundHintId = null
                            },
                            subtitle = tabs.find { it.id == hid }?.let { com.seleneling.browser.tab.RestoreLogic.siteName(it.url, it.title) },
                        )
                    }
                }
            }
            contextMenu?.let { model ->
                com.seleneling.browser.ui.contextmenu.ContextMenuOverlay(
                    model = model,
                    onAction = { handleContextAction(it) },
                    onDismiss = { contextMenu = null; showSpeedPicker = false; contextBackdrop = null; releasePreviewDrawables(); previewBmp = null; previewHint = null },
                    touchPx = contextTouch,
                    backdrop = contextBackdrop,
                    imagePreview = previewBmp,
                    animatedPreview = previewAnim,
                    previewLoading = previewLoading,
                    previewFailed = previewFailed,
                    previewBytes = previewBytes,
                    previewHint = previewHint,
                    onPreviewClick = {
                        when (model.hit.kind) {
                            com.seleneling.browser.contextmenu.HitKind.IMAGE,
                            com.seleneling.browser.contextmenu.HitKind.IMAGE_LINK ->
                                model.hit.imageUrl?.let { openInNewTab(it, allowDataImage = true) }
                            com.seleneling.browser.contextmenu.HitKind.VIDEO,
                            com.seleneling.browser.contextmenu.HitKind.AUDIO ->
                                model.hit.mediaUrl?.let { openInNewTab(it) }
                            else -> Unit
                        }
                        contextMenu = null
                        showSpeedPicker = false
                        contextBackdrop = null
                        releasePreviewDrawables()
                        previewBmp = null
                        previewHint = null
                    },
                    glass = glassOn,
                    showSpeedPicker = showSpeedPicker,
                    onPickRate = { rate ->
                        val js = "document.querySelectorAll('video,audio').forEach(function(v){v.playbackRate=$rate;});"
                        activeTab().webView?.evaluateJavascript(js, null)
                        showSpeedPicker = false
                        contextMenu = null
                        contextBackdrop = null
                    },
                    playbackRate = 1.0,
                )
            }
            pendingSiteAccess?.let { access ->
                AlertDialog(
                    onDismissRequest = { denySitePermission(access) },
                    title = { Text("允许网站访问？") },
                    text = {
                        Column {
                            Text(access.origin, color = com.seleneling.browser.ui.theme.LyText)
                            Spacer(Modifier.height(8.dp))
                            Text(access.description, color = com.seleneling.browser.ui.theme.LyTextSecondary)
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { approveSitePermission(access) }) { Text("继续") }
                    },
                    dismissButton = {
                        TextButton(onClick = { denySitePermission(access) }) { Text("拒绝") }
                    },
                )
            }
            externalPrompt?.let { prompt ->
                com.seleneling.browser.ui.home.ExternalAppDialog(
                    appLabel = prompt.appLabel,
                    url = prompt.url,
                    onCancel = { externalPrompt = null },
                    onOpen = {
                        val intent = prompt.intent
                        val fallback = prompt.fallbackUrl
                        externalPrompt = null
                        when (val result = com.seleneling.browser.nav.ExternalAppLinks.attemptLaunch(intent, fallback) { context.startActivity(it) }) {
                            is com.seleneling.browser.nav.ExternalAppLinks.LaunchResult.Started -> Unit
                            is com.seleneling.browser.nav.ExternalAppLinks.LaunchResult.Fallback -> laterNavigate[0]?.invoke(result.url)
                            com.seleneling.browser.nav.ExternalAppLinks.LaunchResult.NotInstalled ->
                                toast(context, com.seleneling.browser.nav.ExternalAppLinks.TOAST_NOT_INSTALLED)
                        }
                    },
                )
            }
            bookmarkEditor?.let { req ->
                com.seleneling.browser.ui.home.BookmarkEditorDialog(
                    request = req,
                    onDismiss = { bookmarkEditor = null },
                    onSave = { title, url, favorite ->
                        bookmarkEditor = null
                        if (req.id != null) {
                            bookmarkRepo.updateBookmark(req.id, title, url, favorite)
                            toast(context, "已保存")
                        } else {
                            // 0.3.22：空白弹窗里手填了已收藏的网址时不重复添加
                            if (bookmarkRepo.findByUrl(url) != null) {
                                toast(context, "该网址已在收藏中")
                            } else {
                                bookmarkRepo.add(title, url, favorite = favorite)
                                toast(context, "已添加到收藏")
                            }
                        }
                    },
                )
            }
        }
    }

    // 0.4.0（Issue #21）：快捷切换引擎以中央弹窗二次确认，避免展开灵动工具栏时误触直接切换。
    pendingQuickEngine?.let { (engine, newTab) ->
        ConfirmDialog(
            title = "切换搜索引擎？",
            text = if (newTab) {
                "将在新标签页使用「${engine.label}」搜索。仅对本次搜索生效，不会修改默认搜索引擎。"
            } else {
                "将使用「${engine.label}」搜索。仅对本次搜索生效，不会修改默认搜索引擎。"
            },
            confirm = "切换",
            onConfirm = {
                pendingQuickEngine = null
                useQuickEngine(engine, newTab)
            },
            onDismiss = { pendingQuickEngine = null },
        )
    }
    pendingSheet?.let { (item, request, ui) ->
        com.seleneling.browser.ui.downloads.DownloadConfirmSheet(
            ui,
            onCancel = { pendingSheet = null },
            onConfirm = { name ->
                pendingSheet = null
                val finalName = if (name == item.fileName) item.fileName
                else com.seleneling.browser.download.DownloadNames.uniquify(name, downloads.store.existingFileNamesLowercase())
                startConfirmedDownload(item.copy(fileName = finalName), request)
            },
        )
    }
    notice?.let { message ->
        ConfirmDialog(
            title = "隐身模式",
            text = message,
            confirm = "知道了",
            dismissVisible = false,
            onConfirm = { notice = null },
            onDismiss = { notice = null },
        )
    }
}

@Composable
private fun ConfirmDialog(
    title: String,
    text: String,
    confirm: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    dismissVisible: Boolean = true,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirm) } },
        dismissButton = if (dismissVisible) {
            { TextButton(onClick = onDismiss) { Text("取消") } }
        } else {
            null
        },
    )
}

/** 菜单「文字大小」：底部弹层滑块 50%–200%（步进 10%），实时作用到所有标签，持久化。 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun TextSizeSheet(
    zoom: Int,
    onZoom: (Int) -> Unit,
    onPageZoomOut: () -> Unit,
    onPageZoomIn: () -> Unit,
    onDismiss: () -> Unit,
) {
    LyBottomSheet(title = "文字大小", onDismiss = onDismiss, trailing = "$zoom%") {
        Text(
            "落月浏览器 · 预览文字大小", color = com.seleneling.browser.ui.theme.LyText,
            fontSize = (15f * zoom / 100f).sp, modifier = Modifier.padding(start = 6.dp, bottom = 8.dp),
        )
        androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
            Text("A", color = com.seleneling.browser.ui.theme.LyTextSecondary, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 6.dp))
            androidx.compose.material3.Slider(
                value = zoom.toFloat(),
                onValueChange = { onZoom(Math.round(it)) },
                valueRange = TextZoom.MIN.toFloat()..TextZoom.MAX.toFloat(),
                steps = (TextZoom.MAX - TextZoom.MIN) / TextZoom.STEP - 1,
                modifier = Modifier.weight(1f),
                colors = androidx.compose.material3.SliderDefaults.colors(
                    thumbColor = Color.White, activeTrackColor = Color(0xFF0A84FF),
                    inactiveTrackColor = Color(0xFF0A84FF).copy(alpha = 0.15f),
                    activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent,
                ),
            )
            Text("A", color = com.seleneling.browser.ui.theme.LyTextSecondary, fontSize = 20.sp, modifier = Modifier.padding(horizontal = 6.dp))
        }
        TextButton(onClick = { onZoom(TextZoom.DEFAULT) }, enabled = zoom != TextZoom.DEFAULT, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Text("恢复默认 100%")
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "页面缩放", color = com.seleneling.browser.ui.theme.LyText,
            fontSize = 14.sp, modifier = Modifier.padding(start = 6.dp),
        )
        androidx.compose.foundation.layout.Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onPageZoomOut, modifier = Modifier.testTag("page-zoom-out")) {
                Text("− 缩小")
            }
            Text(
                "双指也可缩放", color = com.seleneling.browser.ui.theme.LyTextSecondary,
                fontSize = 12.sp, modifier = Modifier.padding(horizontal = 12.dp),
            )
            TextButton(onClick = onPageZoomIn, modifier = Modifier.testTag("page-zoom-in")) {
                Text("+ 放大")
            }
        }
    }
}

private fun toast(context: android.content.Context, message: String) {
    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
}

private tailrec fun android.content.Context.findActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}


/** 把图片写到 cache/share，返回 FileProvider Uri（复制到剪贴板 / 分享用）。 */
private fun cacheMedia(context: android.content.Context, url: String, referer: String?): android.net.Uri? {
    val dir = java.io.File(context.cacheDir, "share").apply { mkdirs() }
    val name = (com.seleneling.browser.contextmenu.PageHits.fileNameOf(url) ?: "image").substringAfterLast('/').ifBlank { "image" }
    val file = java.io.File(dir, System.currentTimeMillis().toString() + "-" + name.filter { it.isLetterOrDigit() || it == '.' || it == '-' }.ifBlank { "image" })
    try {
        if (url.startsWith("data:", true)) {
            val decoded = com.seleneling.browser.contextmenu.DataUris.decode(url) ?: return null
            file.writeBytes(decoded.bytes)
        } else if (url.startsWith("http://", true) || url.startsWith("https://", true)) {
            val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
            conn.instanceFollowRedirects = true
            conn.connectTimeout = 15_000
            conn.readTimeout = 20_000
            referer?.takeIf { it.startsWith("http") }?.let { conn.setRequestProperty("Referer", it) }
            runCatching { android.webkit.CookieManager.getInstance().getCookie(url) }.getOrNull()?.let { conn.setRequestProperty("Cookie", it) }
            conn.inputStream.use { input -> file.outputStream().use { input.copyTo(it) } }
        } else return null
        return androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
    } catch (_: Exception) {
        file.delete()
        return null
    }
}

/** 0.3.7：盖板测试标签。 */
object NavCoverSpec {
    const val TAG = "nav-cover"
}
