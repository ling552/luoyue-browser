package com.seleneling.browser.ui.scripts

import com.seleneling.browser.ui.components.LyInsets
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.IconButton
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import com.seleneling.browser.ui.glass.GlassStyle
import com.seleneling.browser.ui.glass.GlassSurface
import com.seleneling.browser.ui.glass.LocalGlass
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seleneling.browser.script.DeletedScript
import com.seleneling.browser.script.InstalledScript
import com.seleneling.browser.script.RunAt
import com.seleneling.browser.script.ScriptGrants
import com.seleneling.browser.script.UserScriptMeta
import com.seleneling.browser.script.UserScriptParser
import com.seleneling.browser.script.UserScriptStore
import com.seleneling.browser.settings.BrowserSettings
import com.seleneling.browser.settings.SettingsStore
import com.seleneling.browser.ui.components.EmptyHint
import com.seleneling.browser.ui.components.FullPage
import com.seleneling.browser.ui.components.LyBottomSheet
import com.seleneling.browser.ui.components.SectionLabel
import com.seleneling.browser.ui.components.SettingsCard
import com.seleneling.browser.ui.components.SettingsDivider
import com.seleneling.browser.ui.components.SettingsSwitchRow
import com.seleneling.browser.ui.components.UndoBar
import com.seleneling.browser.ui.components.lySwitchColors
import com.seleneling.browser.ui.icons.LyIcon
import com.seleneling.browser.ui.icons.LyIcons
import com.seleneling.browser.ui.theme.LocalLyPalette
import com.seleneling.browser.ui.theme.LyAccent
import com.seleneling.browser.ui.theme.LyField
import com.seleneling.browser.ui.theme.LyText
import com.seleneling.browser.ui.theme.LyTextSecondary
import com.seleneling.browser.ui.theme.LyTextTertiary
import kotlinx.coroutines.launch

private val Danger = Color(0xFFD93A32)

/** 脚本管理（含详情页、安装预览、跨域按域名授权）。数据来自 [UserScriptStore]。 */
@Composable
fun ScriptManagerFlow(onBack: () -> Unit, documentStartSupported: Boolean) {
    val context = LocalContext.current
    val store = remember { UserScriptStore.get(context) }
    val settingsStore = remember { SettingsStore.get(context) }
    val scripts by store.scripts.collectAsState()
    val settings by settingsStore.state.collectAsState()
    var detailId by remember { mutableStateOf<String?>(null) }
    var install by remember { mutableStateOf<Pair<String, String?>?>(null) } // 源码, 来源网址
    var urlDialog by remember { mutableStateOf(false) }
    var pasteDialog by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var undo by remember { mutableStateOf<DeletedScript?>(null) }
    val scope = rememberCoroutineScope()

    val detail = scripts.firstOrNull { it.id == detailId }
    if (detail != null) {
        ScriptDetailScreen(
            script = detail,
            onBack = { detailId = null },
            onToggle = { store.setEnabled(detail.id, it) },
            onGrant = { host, on -> store.setHostGranted(detail.id, host, on) },
            onDelete = { undo = store.delete(detail.id); detailId = null },
        )
    } else {
        ScriptListScreen(
            scripts = scripts, settings = settings, documentStartSupported = documentStartSupported,
            onBack = onBack,
            onUpdate = { settingsStore.update(it) },
            onToggle = { id, on -> store.setEnabled(id, on) },
            onOpen = { detailId = it },
            onAddFromUrl = { urlDialog = true },
            onPaste = { pasteDialog = true },
            onDelete = { undo = store.delete(it) },
            onGrant = { id, host, on -> store.setHostGranted(id, host, on) },
        )
    }

    var linkSession by remember { mutableStateOf<ScriptInstallSession?>(null) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    if (urlDialog) {
        var url by remember { mutableStateOf("https://") }
        AlertDialog(
            onDismissRequest = { urlDialog = false },
            title = { Text("从网址安装") },
            text = {
                OutlinedTextField(url, { url = it }, singleLine = true, label = { Text("脚本网址（.user.js）") })
            },
            confirmButton = {
                val target = url.trim()
                TextButton(enabled = (target.startsWith("https://") || target.startsWith("http://")) && target.length > 10, onClick = {
                    // 0.3.2：与网页里点脚本链接同一套面板（流式下载、边下边显示元数据、可取消）
                    linkSession = ScriptInstallSession(target, com.seleneling.browser.script.ScriptLinkKind.USER_SCRIPT, null, null)
                        .also { it.start(ctx, store, scope) { } }
                    urlDialog = false
                }) { Text("下一步") }
            },
            dismissButton = { TextButton(onClick = { urlDialog = false }) { Text("取消") } },
        )
    }
    linkSession?.let { session ->
        ScriptLinkHost(
            session = session, store = store, scope = scope, context = ctx,
            onOpenNormally = { },
            onMessage = { msg -> android.widget.Toast.makeText(ctx, msg, android.widget.Toast.LENGTH_SHORT).show() },
            onClose = { if (linkSession === session) linkSession = null },
        )
    }
    if (pasteDialog) {
        var code by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { pasteDialog = false },
            title = { Text("粘贴代码") },
            text = {
                OutlinedTextField(
                    code, { code = it }, modifier = Modifier.fillMaxWidth().heightIn(min = 200.dp, max = 360.dp),
                    textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                    placeholder = { Text("// ==UserScript==\n// @name  …\n// @match https://example.com/*\n// ==/UserScript==") },
                )
            },
            confirmButton = {
                TextButton(enabled = code.contains("==UserScript=="), onClick = { install = code to null; pasteDialog = false }) { Text("下一步") }
            },
            dismissButton = { TextButton(onClick = { pasteDialog = false }) { Text("取消") } },
        )
    }
    install?.let { (source, url) ->
        ScriptInstallSheet(
            meta = remember(source) { UserScriptParser.parse(source) },
            sourceUrl = url,
            onInstall = { hosts -> scope.launch { withContext(Dispatchers.IO) { store.install(source, hosts, url) }; install = null } },
            onDismiss = { install = null },
        )
    }
    undo?.let { d ->
        // 「已删除「×××」· 撤销」约 5 秒（UndoBar 自己计时；新的删除换 key 重新计时）
        Box(Modifier.fillMaxSize()) {
            UndoBar(
                message = "已删除「${d.script.meta.name}」", key = d,
                onUndo = { scope.launch { withContext(Dispatchers.IO) { store.restore(d) }; undo = null } },
                onTimeout = { if (undo === d) undo = null },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
    error?.let { msg ->
        AlertDialog(
            onDismissRequest = { error = null }, title = { Text("无法安装") }, text = { Text(msg) },
            confirmButton = { TextButton(onClick = { error = null }) { Text("知道了") } },
        )
    }
}

@Composable
fun ScriptListScreen(
    scripts: List<InstalledScript>,
    settings: BrowserSettings,
    documentStartSupported: Boolean,
    onBack: () -> Unit,
    onUpdate: ((BrowserSettings) -> BrowserSettings) -> Unit,
    onToggle: (String, Boolean) -> Unit,
    onOpen: (String) -> Unit,
    onAddFromUrl: () -> Unit,
    onPaste: () -> Unit,
    onDelete: (String) -> Unit = {},
    onGrant: (scriptId: String, host: String, granted: Boolean) -> Unit = { _, _, _ -> },
    /** 截图用：让某一行停在「已左滑露出删除」的状态。 */
    revealedId: String? = null,
    /** 截图用：控制指定脚本的内嵌跨域授权叠卡初始是否展开（默认全部折叠）。 */
    corsInitiallyExpanded: Boolean = false,
    expandedCorsScriptIds: Set<String> = emptySet(),
) {
    var addSheet by remember { mutableStateOf(false) }
    FullPage("脚本管理", onBack, action = {
        IconButton(onClick = { addSheet = true }) { LyIcon(LyIcons.Add, "添加脚本", LyAccent, size = 28.dp) }
    }) {
        Column(Modifier.verticalScroll(rememberScrollState()).windowInsetsPadding(LyInsets.bottomBars).padding(horizontal = 12.dp)) {
            ScriptCard(Modifier.padding(top = 8.dp)) {
                Row(Modifier.fillMaxWidth().height(56.dp).clickable { onUpdate { it.copy(allowUserScripts = !it.allowUserScripts) } }
                    .padding(start = 16.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("启用用户脚本", color = LyText, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Switch(settings.allowUserScripts, { on -> onUpdate { it.copy(allowUserScripts = on) } }, colors = lySwitchColors())
                }
            }
            if (!documentStartSupported) {
                Text("当前 WebView 不支持 document-start，脚本会在页面加载完成后运行。", color = LyTextSecondary,
                    fontSize = 12.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
            }
            val countLabel = if (scripts.isEmpty()) "已安装 · 0" else "已安装 · ${scripts.size}（跨域授权随各自脚本显示与折叠）"
            Text(countLabel, color = LyTextTertiary, fontSize = 12.sp,
                modifier = Modifier.padding(start = 12.dp, top = 14.dp, bottom = 8.dp))
            scripts.forEach { s ->
                val initExpanded = corsInitiallyExpanded || (s.id in expandedCorsScriptIds)
                SwipeToDeleteRow(initiallyRevealed = s.id == revealedId, onDelete = { onDelete(s.id) }) {
                    ScriptRow(
                        s = s,
                        defaultAllow = settings.scriptCrossOriginDefaultAllow,
                        onToggle = { onToggle(s.id, it) },
                        onMore = { onOpen(s.id) },
                        onGrant = { host, granted -> onGrant(s.id, host, granted) },
                        corsInitiallyExpanded = initExpanded,
                    )
                }
                Spacer(Modifier.height(10.dp))
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp).clickable { addSheet = true }.padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
            ) {
                LyIcon(LyIcons.Add, null, LyTextSecondary, size = 14.dp)
                Text("  从网址或粘贴安装 .user.js", color = LyTextSecondary, fontSize = 12.sp)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
    if (addSheet) {
        LyBottomSheet(title = "添加脚本", onDismiss = { addSheet = false }) {
            AddRow(LyIcons.Link, "从网址安装") { addSheet = false; onAddFromUrl() }
            AddRow(LyIcons.Paste, "粘贴代码") { addSheet = false; onPaste() }
            Text("已声明的 @connect 跨域域名默认开启，可随时在「脚本跨域授权」中按域名开关。只安装你信任的来源。", color = LyTextTertiary, fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp))
        }
    }
}

@Composable
private fun ScriptCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val glass = LocalGlass.current.enabled
    GlassSurface(modifier.fillMaxWidth(), RoundedCornerShape(14.dp), if (glass) GlassStyle.Sheet else GlassStyle.Card) { content() }
}

@Composable
private fun ScriptRow(
    s: InstalledScript,
    defaultAllow: Boolean,
    onToggle: (Boolean) -> Unit,
    onMore: () -> Unit,
    onGrant: (host: String, granted: Boolean) -> Unit,
    corsInitiallyExpanded: Boolean = false,
) {
    val corsHosts = remember(s.id, s.meta.connects, s.grantedHosts) { scriptCorsHosts(s) }
    ScriptCard {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().height(72.dp).clickable(onClick = onMore).padding(start = 16.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(s.meta.name, color = LyText, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(scopeSummary(s.meta) + (s.meta.description?.let { "  ·  $it" } ?: ""), color = LyTextSecondary, fontSize = 11.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
                }
                IconButton(onClick = onMore, modifier = Modifier.size(36.dp)) {
                    LyIcon(LyIcons.More, "脚本详情与授权", LyTextSecondary, size = 18.dp)
                }
                Switch(checked = s.enabled, onCheckedChange = onToggle, colors = lySwitchColors())
            }
            if (corsHosts.isNotEmpty()) {
                Box(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 14.dp)) {
                    PerScriptCorsStackCard(
                        hosts = corsHosts,
                        grantedHosts = s.grantedHosts,
                        defaultAllow = defaultAllow,
                        onGrant = onGrant,
                        initiallyExpanded = corsInitiallyExpanded,
                    )
                }
            }
        }
    }
}

/** 左滑露出红色「删除」（设计稿 17 最后一行）。 */
@Composable
private fun SwipeToDeleteRow(initiallyRevealed: Boolean, onDelete: () -> Unit, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val revealPx = with(density) { 78.dp.toPx() }
    val offset = remember { Animatable(if (initiallyRevealed) -revealPx else 0f) }
    val scope = rememberCoroutineScope()
    Box(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        if (offset.value < -1f) {
            Box(
                Modifier.align(Alignment.CenterEnd).width(66.dp).fillMaxHeight().clip(RoundedCornerShape(14.dp))
                    .background(Danger).clickable(onClick = onDelete),
                contentAlignment = Alignment.Center,
            ) { Text("删除", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
        }
        Box(
            // 卡片整体收窄让出删除键（同设计稿 17），内容不被推出屏幕
            Modifier.fillMaxSize()
                .padding(end = with(density) { (-offset.value).toDp() })
                .draggable(
                    orientation = Orientation.Horizontal,
                    state = rememberDraggableState { d -> scope.launch { offset.snapTo((offset.value + d).coerceIn(-revealPx, 0f)) } },
                    onDragStopped = { scope.launch { offset.animateTo(if (offset.value < -revealPx / 2) -revealPx else 0f) } },
                ),
        ) { content() }
    }
}

@Composable
private fun AddRow(icon: Int, label: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(58.dp).clickable(onClick = onClick).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        LyIcon(icon, null, LyAccent, size = 22.dp)
        Text(label, color = LyText, fontSize = 17.sp, modifier = Modifier.weight(1f).padding(start = 14.dp))
        LyIcon(LyIcons.Chevron, null, LyTextTertiary, size = 20.dp)
    }
}

@Composable
private fun ActionRow(icon: Int, label: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(60.dp).clickable(onClick = onClick).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        LyIcon(icon, null, LyAccent, size = 22.dp)
        Text(label, color = LyAccent, fontSize = 17.sp, modifier = Modifier.weight(1f).padding(start = 14.dp))
        LyIcon(LyIcons.Chevron, null, LyTextTertiary, size = 20.dp)
    }
}

@Composable
fun ScriptDetailScreen(
    script: InstalledScript,
    onBack: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onGrant: (String, Boolean) -> Unit,
    onDelete: () -> Unit,
) {
    var addHost by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val meta = script.meta
    val wantsXhr = ScriptGrants.wants(meta.grants, ScriptGrants.GM_XML_HTTP_REQUEST)
    FullPage(meta.name, onBack) {
        Column(Modifier.verticalScroll(rememberScrollState()).windowInsetsPadding(LyInsets.bottomBars)) {
            SettingsCard(Modifier.padding(top = 8.dp)) { SettingsSwitchRow("启用", script.enabled, onToggle) }
            SectionLabel("信息")
            SettingsCard { MetaRows(meta, script.sourceUrl) }
            if (wantsXhr) {
                SectionLabel("跨域授权（GM_xmlhttpRequest）")
                SettingsCard {
                    val hosts = (meta.connects.filter { it != "*" } + script.grantedHosts).distinct()
                    if (hosts.isEmpty()) EmptyHint("脚本没有声明 @connect 域名")
                    hosts.forEachIndexed { i, h ->
                        SettingsSwitchRow(h, h in script.grantedHosts) { onGrant(h, it) }
                        if (i < hosts.lastIndex) SettingsDivider()
                    }
                    SettingsDivider()
                    ActionRow(LyIcons.Add, "添加授权域名") { addHost = true }
                }
            }
            Spacer(Modifier.height(16.dp))
            SettingsCard {
                Row(Modifier.fillMaxWidth().height(58.dp).clickable { confirmDelete = true }.padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    LyIcon(LyIcons.Delete, null, Danger, size = 22.dp)
                    Text("删除脚本", color = Danger, fontSize = 17.sp, modifier = Modifier.padding(start = 14.dp))
                }
            }
            Spacer(Modifier.height(28.dp))
        }
    }
    if (addHost) {
        var host by remember { mutableStateOf("") }
        val clean = host.trim().lowercase().removePrefix("https://").removePrefix("http://").substringBefore('/')
        AlertDialog(
            onDismissRequest = { addHost = false },
            title = { Text("授权域名") },
            text = { OutlinedTextField(host, { host = it }, singleLine = true, label = { Text("例如 api.example.com") }) },
            confirmButton = {
                TextButton(enabled = clean.contains('.') && !clean.contains('*'), onClick = { onGrant(clean, true); addHost = false }) { Text("授权") }
            },
            dismissButton = { TextButton(onClick = { addHost = false }) { Text("取消") } },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除「${meta.name}」？") },
            text = { Text("脚本和它保存的数据都会被删除。") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete() }) { Text("删除", color = Danger) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun MetaRows(meta: UserScriptMeta, sourceUrl: String?) {
    Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        meta.description?.let { Text(it, color = LyText, fontSize = 15.sp) }
        MetaLine("版本", meta.version ?: "—")
        MetaLine("运行时机", runAtLabel(meta.runAt))
        MetaLine("匹配", (meta.matches + meta.includes).ifEmpty { listOf("（无，不会运行）") }.joinToString("\n"))
        if (meta.excludes.isNotEmpty()) MetaLine("排除", meta.excludes.joinToString("\n"))
        MetaLine("权限", permissionsLabel(meta))
        sourceUrl?.let { MetaLine("来源", it) }
    }
}

@Composable
private fun MetaLine(label: String, value: String) {
    Row {
        Text(label, color = LyTextSecondary, fontSize = 14.sp, modifier = Modifier.size(width = 72.dp, height = 20.dp))
        Text(value, color = LyText, fontSize = 14.sp, modifier = Modifier.weight(1f))
    }
}

/** 安装预览：名称、匹配、权限；声明了 GM_xmlhttpRequest 时按设置默认开启已声明域名授权。 */
@Composable
fun ScriptInstallSheet(
    meta: UserScriptMeta,
    sourceUrl: String?,
    onInstall: (Set<String>) -> Unit,
    onDismiss: () -> Unit,
    defaultAllowCrossOrigin: Boolean = true,
) {
    val wantsXhr = ScriptGrants.wants(meta.grants, ScriptGrants.GM_XML_HTTP_REQUEST)
    val declaredHosts = remember(meta.connects) { meta.connects.filter { it != "*" } }
    var granted by remember(meta.connects, defaultAllowCrossOrigin) {
        mutableStateOf(if (defaultAllowCrossOrigin) declaredHosts.toSet() else emptySet())
    }
    LyBottomSheet(title = "安装脚本", onDismiss = onDismiss, maxHeightFraction = 0.8f) {
        Text(meta.name, color = LyText, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp))
        MetaRows(meta, sourceUrl)
        if (wantsXhr) {
            val hint = if (defaultAllowCrossOrigin) "允许跨域访问以下域名（默认开启）：" else "允许跨域访问以下域名（默认关闭）："
            Text(hint, color = LyTextSecondary, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp))
            val hosts = meta.connects.filter { it != "*" }
            if (hosts.isEmpty()) Text("脚本未声明 @connect，安装后可在详情页手动授权。", color = LyTextTertiary, fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 6.dp))
            if ("*" in meta.connects) Text("脚本请求访问任意域名（@connect *），落月不支持整体授权，只能逐个域名授权。", color = Danger,
                fontSize = 13.sp, modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp))
            hosts.forEach { h ->
                SettingsSwitchRow(h, h in granted) { on -> granted = if (on) granted + h else granted - h }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Button(onClick = onDismiss, modifier = Modifier.weight(1f).height(50.dp), shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = LyField, contentColor = LyText)) { Text("取消", fontSize = 17.sp) }
            Button(onClick = { onInstall(granted) }, modifier = Modifier.weight(1f).height(50.dp), shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = LyAccent, contentColor = Color.White)) { Text("安装", fontSize = 17.sp) }
        }
    }
}

fun runAtLabel(r: RunAt) = when (r) {
    RunAt.DOCUMENT_START -> "document-start"
    RunAt.DOCUMENT_END -> "document-end"
    RunAt.DOCUMENT_IDLE -> "document-idle（默认）"
}

fun permissionsLabel(meta: UserScriptMeta): String {
    val out = mutableListOf("存储（GM_getValue/SetValue）", "样式（GM_addStyle）")
    if (ScriptGrants.wants(meta.grants, ScriptGrants.GM_NOTIFICATION)) out += "通知"
    if (ScriptGrants.wants(meta.grants, ScriptGrants.GM_XML_HTTP_REQUEST)) out += "跨域请求（需按域名授权）"
    return out.joinToString("、")
}

fun scopeSummary(meta: UserScriptMeta): String {
    val all = meta.matches + meta.includes
    if (all.isEmpty()) return "无匹配规则"
    val first = all.first().substringAfter("://").substringBefore('/')
    return if (all.size == 1) first else "$first 等 ${all.size} 条"
}

/** 收集所有已安装脚本声明或已授权的跨域域名条目（用于脚本页三层叠卡展示）。 */
data class ScriptCorsEntry(
    val scriptId: String,
    val scriptName: String,
    val host: String,
    val granted: Boolean,
)

fun scriptCorsHosts(script: InstalledScript): List<String> =
    (script.meta.connects + script.grantedHosts).map { it.trim().lowercase() }.filter { it.isNotBlank() && it != "*" }.distinct()

fun collectScriptCorsEntries(scripts: List<InstalledScript>): List<ScriptCorsEntry> = buildList {
    scripts.forEach { s ->
        scriptCorsHosts(s).forEach { h ->
            add(ScriptCorsEntry(s.id, s.meta.name, h, h in s.grantedHosts))
        }
    }
}

/**
 * 0.3.13（设计稿 68）：单脚本卡片内嵌的跨域授权三层叠卡组件。
 * - 默认折叠态：主卡下方露出 2 层逐级内缩 10dp/20dp、下移 9dp/18dp 的浅蓝/深蓝描边底卡；
 * - 展开态：仅展开该脚本自己的 @connect 域名列表，右上角提供蓝色「收拢」按钮。
 */
@Composable
fun PerScriptCorsStackCard(
    hosts: List<String>,
    grantedHosts: Set<String>,
    defaultAllow: Boolean,
    onGrant: (host: String, granted: Boolean) -> Unit,
    initiallyExpanded: Boolean = false,
) {
    var expanded by remember(initiallyExpanded) { mutableStateOf(initiallyExpanded) }
    val grantedCount = hosts.count { it in grantedHosts }
    val allGranted = hosts.isNotEmpty() && grantedCount == hosts.size
    val palette = LocalLyPalette.current
    val glass = LocalGlass.current.enabled
    val stackShape = RoundedCornerShape(14.dp)
    val layerBorder = if (palette.isDark) Color(0xFF3A5680) else Color(0xFFB5D4FF)
    val frontFill = if (palette.isDark) {
        if (glass) Color(0xCC1A2438) else Color(0xFF1A2436)
    } else {
        if (glass) Color(0xEAF5F9FF) else Color(0xFFFAFCFF)
    }
    val layer2Fill = if (palette.isDark) {
        if (glass) Color(0xB81E2B42) else Color(0xFF1E293B)
    } else {
        if (glass) Color(0xDCF2F7FF) else Color(0xFFF2F7FF)
    }
    val layer3Fill = if (palette.isDark) {
        if (glass) Color(0xA8182336) else Color(0xFF182232)
    } else {
        if (glass) Color(0xC8E8F2FF) else Color(0xFFE9F2FF)
    }
    val expandedFill = if (palette.isDark) {
        if (glass) Color(0xC8192438) else Color(0xFF182335)
    } else {
        if (glass) Color(0xDFF0F7FF) else Color(0xFFF3F8FF)
    }

    if (!expanded) {
        Box(Modifier.fillMaxWidth().padding(bottom = 18.dp)) {
            Box(
                Modifier
                    .matchParentSize()
                    .padding(horizontal = 20.dp)
                    .offset(y = 18.dp)
                    .clip(stackShape)
                    .background(layer3Fill)
                    .border(1.dp, layerBorder, stackShape),
            )
            Box(
                Modifier
                    .matchParentSize()
                    .padding(horizontal = 10.dp)
                    .offset(y = 9.dp)
                    .clip(stackShape)
                    .background(layer2Fill)
                    .border(1.dp, layerBorder, stackShape),
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(stackShape)
                    .background(frontFill)
                    .border(1.dp, layerBorder, stackShape)
                    .clickable { expanded = true }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("跨域授权", color = LyText, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        if (defaultAllow) {
                            Spacer(Modifier.width(7.dp))
                            Text(
                                "默认开启",
                                color = LyAccent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(LyAccent.copy(alpha = 0.14f))
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Text(
                        "已授权 $grantedCount/${hosts.size} 个域名 · 点击展开",
                        color = LyTextSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                Switch(
                    checked = allGranted,
                    onCheckedChange = { enableAll ->
                        hosts.forEach { h -> onGrant(h, enableAll) }
                    },
                    colors = lySwitchColors(),
                )
            }
        }
    } else {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(stackShape)
                .background(expandedFill)
                .border(1.dp, layerBorder, stackShape)
                .padding(bottom = 4.dp),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 12.dp, top = 11.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "跨域授权（${hosts.size} 条）",
                    color = LyText,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (palette.isDark) Color(0xFF1F324F) else Color.White)
                        .border(1.dp, layerBorder, RoundedCornerShape(10.dp))
                        .clickable { expanded = false }
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Text("收拢", color = LyAccent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            hosts.forEach { host ->
                val granted = host in grantedHosts
                SettingsDivider()
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onGrant(host, !granted) }
                        .padding(start = 14.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(host, color = LyText, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (granted) "@connect 已授权" else "@connect 未授权",
                            color = if (granted) LyAccent else LyTextSecondary,
                            fontSize = 11.sp,
                        )
                    }
                    Switch(
                        checked = granted,
                        onCheckedChange = { onGrant(host, it) },
                        colors = lySwitchColors(),
                    )
                }
            }
        }
    }
}

/**
 * 0.3.12（设计稿 66）：脚本跨域授权三层叠卡折叠组件。
 * - 默认折叠态：主卡在前，下方露出两层逐级缩窄 11dp、下移 9dp 的圆角卡片底边，点击展开；
 * - 展开态：右上角出现蓝色「收拢」按钮，下方列出默认开关与每条脚本域名授权开关。
 */
@Composable
fun ScriptCorsStackCard(
    scripts: List<InstalledScript>,
    defaultAllow: Boolean,
    onToggleDefault: (Boolean) -> Unit,
    onGrant: (scriptId: String, host: String, granted: Boolean) -> Unit,
    initiallyExpanded: Boolean = false,
) {
    var expanded by remember(initiallyExpanded) { mutableStateOf(initiallyExpanded) }
    val entries = remember(scripts) { collectScriptCorsEntries(scripts) }
    val grantedCount = entries.count { it.granted }
    val palette = LocalLyPalette.current
    val glass = LocalGlass.current.enabled
    val stackShape = RoundedCornerShape(16.dp)
    val layerBorder = if (palette.isDark) Color(0xFF3A5680) else Color(0xFFB5D4FF)
    val layer2Fill = if (palette.isDark) {
        if (glass) Color(0xCC1E2B42) else Color(0xFF1E293B)
    } else {
        if (glass) Color(0xDCF2F7FF) else Color(0xFFF3F8FF)
    }
    val layer3Fill = if (palette.isDark) {
        if (glass) Color(0xB3182336) else Color(0xFF182232)
    } else {
        if (glass) Color(0xC8E8F2FF) else Color(0xFFEAF2FF)
    }

    if (!expanded) {
        // 用 Column+matchParentSize 保证两层底卡相对主卡底边稳定露出 9dp 与 18dp（共 18dp），不受主卡文字高度影响
        Box(Modifier.fillMaxWidth().padding(bottom = 20.dp)) {
            // 第三层（最底层）：左右各内缩 22dp，相对主卡底边下移 18dp
            Box(
                Modifier
                    .matchParentSize()
                    .padding(horizontal = 22.dp)
                    .offset(y = 18.dp)
                    .clip(stackShape)
                    .background(layer3Fill)
                    .border(1.dp, layerBorder, stackShape),
            )
            // 第二层（中层）：左右各内缩 11dp，相对主卡底边下移 9dp
            Box(
                Modifier
                    .matchParentSize()
                    .padding(horizontal = 11.dp)
                    .offset(y = 9.dp)
                    .clip(stackShape)
                    .background(layer2Fill)
                    .border(1.dp, layerBorder, stackShape),
            )
            // 第一层（主卡）
            GlassSurface(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, layerBorder, stackShape),
                shape = stackShape,
                style = if (glass) GlassStyle.Sheet else GlassStyle.Card,
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { expanded = true }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("脚本跨域授权", color = LyText, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (defaultAllow) "默认开启" else "默认关闭",
                                color = if (defaultAllow) LyAccent else LyTextSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background((if (defaultAllow) LyAccent else LyTextSecondary).copy(alpha = 0.14f))
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                        val sub = if (entries.isEmpty()) {
                            "安装含 @connect 脚本时自动生效 · 点击展开管理"
                        } else {
                            "已授权 $grantedCount/${entries.size} 条声明域名 · 点击展开管理"
                        }
                        Text(sub, color = LyTextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                    }
                    Switch(checked = defaultAllow, onCheckedChange = onToggleDefault, colors = lySwitchColors())
                }
            }
        }
    } else {
        GlassSurface(
            modifier = Modifier.fillMaxWidth().border(0.75.dp, layerBorder, stackShape),
            shape = stackShape,
            style = if (glass) GlassStyle.Sheet else GlassStyle.Card,
        ) {
            Column(Modifier.fillMaxWidth()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("脚本跨域授权", color = LyText, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(LyAccent.copy(alpha = 0.14f))
                            .clickable { expanded = false }
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                    ) {
                        Text("收拢", color = LyAccent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                SettingsDivider()
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onToggleDefault(!defaultAllow) }
                        .padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("默认允许脚本跨域请求", color = LyText, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Switch(checked = defaultAllow, onCheckedChange = onToggleDefault, colors = lySwitchColors())
                }
                if (entries.isEmpty()) {
                    SettingsDivider()
                    Text(
                        "当前已安装脚本未声明 @connect 域名",
                        color = LyTextTertiary,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                } else {
                    entries.forEach { item ->
                        SettingsDivider()
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { onGrant(item.scriptId, item.host, !item.granted) }
                                .padding(start = 16.dp, end = 12.dp, top = 9.dp, bottom = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(item.host, color = LyText, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${item.scriptName} · ${if (item.granted) "已授权" else "未授权"}",
                                    color = if (item.granted) LyAccent else LyTextSecondary,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Switch(
                                checked = item.granted,
                                onCheckedChange = { onGrant(item.scriptId, item.host, it) },
                                colors = lySwitchColors(),
                            )
                        }
                    }
                }
            }
        }
    }
}
