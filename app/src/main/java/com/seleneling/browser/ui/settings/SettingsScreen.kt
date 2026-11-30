package com.seleneling.browser.ui.settings

import com.seleneling.browser.ui.components.LyInsets
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.unit.dp
import com.seleneling.browser.settings.BrowserSettings
import kotlinx.coroutines.launch
import com.seleneling.browser.ui.components.FullPage
import com.seleneling.browser.ui.components.SectionLabel
import com.seleneling.browser.ui.components.SettingsCard
import com.seleneling.browser.ui.components.SettingsDivider
import com.seleneling.browser.ui.components.SettingsSwitchRow
import com.seleneling.browser.ui.components.SettingsCaption
import com.seleneling.browser.ui.components.SettingsValueRow

/** 多选项设置的弹层种类（设计稿 05）。内容见 [SettingsOptionSheet]。 */
enum class SettingsOption(val title: String) {
    SEARCH_ENGINE("默认搜索引擎"),
    HOME_PAGE("主页"),
    DESKTOP_MODE("电脑模式"),
    THEME("主题"),
    TOOLBAR_POSITION("工具栏位置"),
    ISLAND_POSITION("灵动工具栏位置"),
    ISLAND_STYLE("灵动工具栏样式"),
    CLEAR_DATA("清除浏览数据"),
}

class SettingsActions(
    val onBack: () -> Unit,
    val onOption: (SettingsOption) -> Unit,
    val onUpdate: ((BrowserSettings) -> BrowserSettings) -> Unit,
    val onWallpaper: () -> Unit,
    val onScripts: () -> Unit,
    val onTranslate: () -> Unit = {},
    val translateSummary: String = "谷歌翻译（免费）",
    /** 0.3.3：「设为默认浏览器」。 */
    val onDefaultBrowser: () -> Unit = {},
    /** 0.3.4：浏览器识别自检（复制 / 从外部打开测试链接由页面自己处理也可以经此回调）。 */
    val onDiagnostics: () -> Unit = {},
    /** 0.3.7：设置 > 隐私与防护 > 密码保险箱（设计稿 43）。null = 不显示（隐身窗口）。 */
    val onVault: (() -> Unit)? = null,
    /** 0.3.7：设置 > 数据 > 导出数据（设计稿 45）。null = 不显示（隐身窗口）。 */
    val onExport: (() -> Unit)? = null,
    /** 0.3.16：设置 > 数据 > 导入数据。null = 不显示（隐身窗口）。 */
    val onImport: (() -> Unit)? = null,
    /** 0.3.11：设置 > 外观 > 主页自定义。 */
    val onHomeCustomize: () -> Unit = {},
)

/**
 * 设置首页（设计稿 04 / 13）：全屏页、分组卡片。
 * 开/关项一律行内开关，不再进下一层；多选项点开底部选项弹层。
 */
@Composable
fun SettingsScreen(
    settings: BrowserSettings,
    wallpaperName: String,
    onWallpaper: Boolean,
    actions: SettingsActions,
    /** 截图 / 深链用：直接打开某个子页。 */
    initialSubPage: SettingsSubPage? = null,
    /** 0.3.3：落月当前是否是默认浏览器（显示「已是默认浏览器」）。 */
    isDefaultBrowser: Boolean = false,
    restorePolicy: com.seleneling.browser.tab.RestorePolicy = com.seleneling.browser.tab.RestorePolicy.ASK,
    diagnostic: com.seleneling.browser.system.BrowserDiagnostic? = null,
) {
    var sub by rememberSaveable { mutableStateOf(initialSubPage) }
    when (sub) {
        SettingsSubPage.TOOLBAR_POSITION -> {
            ToolbarPositionPage(settings, onWallpaper, actions.onUpdate, onBack = { sub = null }, onTune = { sub = SettingsSubPage.ISLAND_TUNING }, onGestures = { sub = SettingsSubPage.CAPSULE_GESTURES })
            return
        }
        SettingsSubPage.ISLAND_TUNING -> {
            IslandTuningPage(settings, onWallpaper, actions.onUpdate, onBack = { sub = SettingsSubPage.TOOLBAR_POSITION })
            return
        }
        SettingsSubPage.CAPSULE_GESTURES -> {
            CapsuleGesturePage(settings, onWallpaper, actions.onUpdate, onBack = { sub = SettingsSubPage.TOOLBAR_POSITION })
            return
        }
        SettingsSubPage.CRASH_LOG -> {
            val ctx = androidx.compose.ui.platform.LocalContext.current
            val text = com.seleneling.browser.crash.CrashLogStore.get(ctx).latestText()
            com.seleneling.browser.ui.crash.CrashLogPage(
                text, onWallpaper, onBack = { sub = null },
                onCopy = { copyText(ctx, it) },
            )
            return
        }
        SettingsSubPage.SEARCH_ENGINES -> {
            SearchEnginePage(
                settings, onWallpaper, actions.onUpdate,
                onBack = { sub = null },
                onPickDefault = { actions.onOption(SettingsOption.SEARCH_ENGINE) },
                onQuickSwitch = { sub = SettingsSubPage.QUICK_SWITCH },
            )
            return
        }
        SettingsSubPage.QUICK_SWITCH -> {
            QuickSwitchPage(settings, onWallpaper, actions.onUpdate, onBack = { sub = SettingsSubPage.SEARCH_ENGINES })
            return
        }
        SettingsSubPage.BROWSER_DIAGNOSTICS -> {
            val ctx = androidx.compose.ui.platform.LocalContext.current
            val report = diagnostic ?: com.seleneling.browser.system.BrowserDiagnostics.collect(ctx)
            BrowserDiagnosticsPage(
                report, onWallpaper, onBack = { sub = null },
                onCopy = { copyText(ctx, it) },
                onOpenTest = { launchTestLink(ctx) },
                onDefaultBrowser = actions.onDefaultBrowser,
            )
            return
        }
        SettingsSubPage.PRIVACY -> {
            com.seleneling.browser.ui.adblock.PrivacyWebRtcUndoPage(
                adblockOn = com.seleneling.browser.privacy.adblock.AdblockEngine.get(androidx.compose.ui.platform.LocalContext.current).isEnabled(),
                siteProtectionOn = settings.blockTrackers,
                blockWebRtc = settings.blockWebRtc,
                onWebRtc = { on -> actions.onUpdate { it.copy(blockWebRtc = on) } },
                promptUndo = settings.promptUndoOnCloseTab,
                onUndo = { on -> actions.onUpdate { it.copy(promptUndoOnCloseTab = on) } },
                onAdblock = { sub = SettingsSubPage.ADBLOCK },
                onSiteProtection = { sub = SettingsSubPage.SITE_PROTECTION },
                onVault = actions.onVault,
                onBack = { sub = null },
                onWallpaper = onWallpaper,
            )
            return
        }
        SettingsSubPage.SITE_PROTECTION -> {
            com.seleneling.browser.ui.adblock.SiteProtectionPage(
                blockTrackers = settings.blockTrackers,
                onBlockTrackers = { on -> actions.onUpdate { it.copy(blockTrackers = on) } },
                incognitoBlockThirdPartyCookies = settings.incognitoBlockThirdPartyCookies,
                onIncognitoCookies = { on -> actions.onUpdate { it.copy(incognitoBlockThirdPartyCookies = on) } },
                onClearData = { actions.onOption(SettingsOption.CLEAR_DATA) },
                onBack = { sub = SettingsSubPage.PRIVACY },
                onWallpaper = onWallpaper,
            )
            return
        }
        SettingsSubPage.DOWNLOAD -> {
            val ctx = androidx.compose.ui.platform.LocalContext.current
            var showDir by remember { mutableStateOf(false) }
            val pickTreeSub = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
                if (uri == null) return@rememberLauncherForActivityResult
                runCatching {
                    ctx.contentResolver.takePersistableUriPermission(
                        uri,
                        com.seleneling.browser.download.DownloadDirectory.TREE_PERM,
                    )
                }
                actions.onUpdate { it.copy(downloadTreeUri = uri.toString(), downloadTreeInvalidNotified = false) }
                showDir = false
            }
            DownloadSettingsPage(
                settings = settings,
                onPickLocation = { showDir = true },
                onNotify = { on -> actions.onUpdate { it.copy(notifyOnDownloadComplete = on) } },
                onBack = { sub = null },
                onWallpaper = onWallpaper,
            )
            if (showDir) {
                com.seleneling.browser.ui.download.DownloadDirSheet(
                    customTreeUri = settings.downloadTreeUri.ifBlank { null },
                    onDefault = {
                        actions.onUpdate { it.copy(downloadTreeUri = "", downloadTreeInvalidNotified = false) }
                        showDir = false
                    },
                    onOther = { pickTreeSub.launch(null) },
                    onDismiss = { showDir = false },
                )
            }
            return
        }
        SettingsSubPage.ADBLOCK, SettingsSubPage.CUSTOM_RULES -> {
            val ctx = androidx.compose.ui.platform.LocalContext.current
            val engine = remember { com.seleneling.browser.privacy.adblock.AdblockEngine.get(ctx) }
            var adb by remember { mutableStateOf(engine.state) }
            fun bump() { adb = engine.state }
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            var showAddSub by remember { mutableStateOf(false) }
            var addError by remember { mutableStateOf<String?>(null) }
            var addBusy by remember { mutableStateOf(false) }
            val importRules = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                if (uri == null) return@rememberLauncherForActivityResult
                scope.launch {
                    val err = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        val cr = ctx.contentResolver
                        val len = runCatching {
                            cr.query(uri, arrayOf(android.provider.OpenableColumns.SIZE), null, null, null)?.use { q ->
                                if (q.moveToFirst()) q.getLong(0) else -1L
                            } ?: -1L
                        }.getOrDefault(-1L)
                        if (len > com.seleneling.browser.privacy.adblock.UserRules.IMPORT_MAX_BYTES) return@withContext "文件超过 2MB"
                        val bytes = cr.openInputStream(uri)?.use { it.readBytes() } ?: return@withContext "无法读取文件"
                        if (bytes.size > com.seleneling.browser.privacy.adblock.UserRules.IMPORT_MAX_BYTES) return@withContext "文件超过 2MB"
                        val imported = String(bytes, Charsets.UTF_8)
                        val (next, n) = com.seleneling.browser.privacy.adblock.UserRules.mergeImport(engine.state.userRules, imported)
                        engine.setUserRules(next)
                        null
                    }
                    bump()
                    if (err != null) addError = err
                }
            }
            if (sub == SettingsSubPage.CUSTOM_RULES) {
                com.seleneling.browser.ui.adblock.CustomRulesPage(
                    text = adb.userRules,
                    onChange = { engine.setUserRules(it); bump() },
                    onBack = { sub = SettingsSubPage.ADBLOCK },
                    onImport = { importRules.launch(arrayOf("text/plain", "text/*")) },
                    onAddSubscription = { showAddSub = true; addError = null },
                    onWallpaper = onWallpaper,
                )
            } else {
                com.seleneling.browser.ui.adblock.AdblockSettingsPage(
                    state = adb,
                    todayBlocked = engine.todayBlocked(),
                    pageBlocked = 0,
                    actions = com.seleneling.browser.ui.adblock.AdblockScreenActions(
                        onEnabled = { engine.setEnabled(it); bump() },
                        onWifiOnly = { engine.setWifiOnly(it); bump() },
                        onInterval = { engine.setInterval(it); bump() },
                        onToggleSub = { id, on -> engine.setSubscriptionEnabled(id, on); bump() },
                        onRemoveSub = { engine.removeSubscription(it); bump() },
                        onRestoreEasyList = { engine.restoreEasyList(); bump() },
                        onRefresh = { scope.launch { engine.refresh(force = true); bump() } },
                        onOpenRules = { sub = SettingsSubPage.CUSTOM_RULES },
                        onAddSubscription = { showAddSub = true; addError = null },
                    ),
                    onBack = { sub = SettingsSubPage.PRIVACY },
                    onWallpaper = onWallpaper,
                )
            }
            if (showAddSub) {
                com.seleneling.browser.ui.adblock.AddSubscriptionSheet(
                    error = addError,
                    busy = addBusy,
                    onSubmit = { url ->
                        val err = engine.addSubscription(url)
                        if (err != null) { addError = err; return@AddSubscriptionSheet }
                        addBusy = true
                        scope.launch {
                            engine.refresh(force = true)
                            bump()
                            addBusy = false
                            showAddSub = false
                        }
                    },
                    onDismiss = { if (!addBusy) showAddSub = false },
                )
            }
            return
        }
        null -> Unit

    }
    val settingsContext = androidx.compose.ui.platform.LocalContext.current
    var adblockOn by androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf(com.seleneling.browser.privacy.adblock.AdblockEngine.get(settingsContext).isEnabled())
    }
    var showDirSheet by remember { mutableStateOf(false) }
    val pickTree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            settingsContext.contentResolver.takePersistableUriPermission(
                uri,
                com.seleneling.browser.download.DownloadDirectory.TREE_PERM,
            )
        }
        actions.onUpdate { it.copy(downloadTreeUri = uri.toString(), downloadTreeInvalidNotified = false) }
        showDirSheet = false
    }
    FullPage("设置", actions.onBack, onWallpaper) {
        Column(Modifier.verticalScroll(rememberScrollState()).windowInsetsPadding(LyInsets.bottomBars)) {
            SectionLabel(com.seleneling.browser.tab.RestoreLogic.SETTING_GROUP, onWallpaper)
            StartupSettingsCard(restorePolicy) { p -> actions.onUpdate { it.copy(restorePolicy = p) } }
            SectionLabel("浏览", onWallpaper)
            SettingsCard {
                SettingsValueRow(com.seleneling.browser.system.DefaultBrowser.LABEL, com.seleneling.browser.system.DefaultBrowser.statusLabel(isDefaultBrowser)) { actions.onDefaultBrowser() }
                SettingsDivider()
                SettingsValueRow(com.seleneling.browser.system.BrowserDiagnostics.LABEL, null) { sub = SettingsSubPage.BROWSER_DIAGNOSTICS; actions.onDiagnostics() }
                SettingsDivider()
                SettingsValueRow("搜索引擎", settings.searchEngineLabel()) { sub = SettingsSubPage.SEARCH_ENGINES }
                SettingsDivider()
                SettingsValueRow("主页", settings.homePageLabel()) { actions.onOption(SettingsOption.HOME_PAGE) }
                SettingsDivider()
                SettingsValueRow("电脑模式", settings.desktopModePolicy.label) { actions.onOption(SettingsOption.DESKTOP_MODE) }
            }
            SectionLabel(com.seleneling.browser.download.DownloadDirectory.PAGE_TITLE, onWallpaper)
            SettingsCard {
                SettingsValueRow(
                    com.seleneling.browser.download.DownloadDirectory.PAGE_TITLE,
                    null,
                ) { sub = SettingsSubPage.DOWNLOAD }
            }
            SectionLabel("隐私与防护", onWallpaper)
            SettingsCard {
                SettingsValueRow("隐私与防护", null) { sub = SettingsSubPage.PRIVACY }
            }
            SectionLabel("外观", onWallpaper)
            SettingsCard {
                SettingsValueRow("主题", settings.themeMode.label) { actions.onOption(SettingsOption.THEME) }
                SettingsDivider()
                SettingsValueRow("工具栏位置", toolbarSummary(settings)) { sub = SettingsSubPage.TOOLBAR_POSITION }
                SettingsDivider()
                SettingsSwitchRow("液态玻璃效果", settings.liquidGlass) { on -> actions.onUpdate { it.copy(liquidGlass = on) } }
                SettingsDivider()
                SettingsValueRow("自定义壁纸", wallpaperName, onClick = actions.onWallpaper)
                SettingsDivider()
                SettingsValueRow("主页自定义", null, onClick = actions.onHomeCustomize)
                SettingsDivider()
                SettingsSwitchRow("视觉效果", settings.visualEffects) { on -> actions.onUpdate { it.copy(visualEffects = on) } }
            }
            if (actions.onExport != null || actions.onImport != null) {
                SectionLabel("数据", onWallpaper)
                SettingsCard {
                    actions.onImport?.let { open ->
                        SettingsValueRow("导入数据", null, onClick = open)
                        if (actions.onExport != null) SettingsDivider()
                    }
                    actions.onExport?.let { open ->
                        SettingsValueRow("导出数据", null, onClick = open)
                    }
                }
            }
            SectionLabel("高级", onWallpaper)
            SettingsCard {
                SettingsValueRow("脚本管理", null, onClick = actions.onScripts)
                SettingsDivider()
                SettingsValueRow("网页翻译", actions.translateSummary, onClick = actions.onTranslate)
                SettingsDivider()
                SettingsValueRow(com.seleneling.browser.crash.CrashLogStore.SETTING_LABEL, null) { sub = SettingsSubPage.CRASH_LOG }
            }
            Spacer(Modifier.height(28.dp))
        }
    }
    if (showDirSheet) {
        com.seleneling.browser.ui.download.DownloadDirSheet(
            customTreeUri = settings.downloadTreeUri.ifBlank { null },
            onDefault = {
                actions.onUpdate { it.copy(downloadTreeUri = "", downloadTreeInvalidNotified = false) }
                showDirSheet = false
            },
            onOther = { pickTree.launch(null) },
            onDismiss = { showDirSheet = false },
        )
    }
}

/** 设置里的二级页（设计稿 24 / 24b）。 */
enum class SettingsSubPage { TOOLBAR_POSITION, ISLAND_TUNING, CAPSULE_GESTURES, BROWSER_DIAGNOSTICS, CRASH_LOG, SEARCH_ENGINES, QUICK_SWITCH, ADBLOCK, CUSTOM_RULES, PRIVACY, SITE_PROTECTION, DOWNLOAD }

/** 设置首页「工具栏位置」一行右侧的摘要。 */
fun toolbarSummary(s: BrowserSettings): String =
    if (s.dynamicToolbarActive && !com.seleneling.browser.settings.ToolbarChoices.dynamicIsOption) "顶部 · 灵动" else s.toolbarChoice.label
