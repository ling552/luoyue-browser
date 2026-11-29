package com.seleneling.browser.ui.scripts

import android.content.Context
import android.webkit.CookieManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seleneling.browser.download.DownloadPresentation
import com.seleneling.browser.script.InstalledScript
import com.seleneling.browser.script.ScriptFetcher
import com.seleneling.browser.script.ScriptGrants
import com.seleneling.browser.script.ScriptLinkKind
import com.seleneling.browser.script.ScriptLinks
import com.seleneling.browser.script.UserScriptMeta
import com.seleneling.browser.script.UserScriptStore
import com.seleneling.browser.ui.components.LyCardStyle
import com.seleneling.browser.ui.components.LySheetColors
import com.seleneling.browser.ui.components.currentCardStyle
import com.seleneling.browser.ui.icons.LyIcon
import com.seleneling.browser.ui.icons.LyIcons
import com.seleneling.browser.ui.theme.LyAccent
import com.seleneling.browser.ui.theme.LyText
import com.seleneling.browser.ui.theme.LyTextSecondary
import com.seleneling.browser.ui.theme.LyTextTertiary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/** 「适用网站」：从 @match/@include 取主机，最多 3 个，超出显示「等 N 个」。 */
object ScriptSites {
    const val MAX_SHOWN = 3

    fun hosts(meta: UserScriptMeta): List<String> = (meta.matches + meta.includes).map { p ->
        val t = p.trim()
        when {
            t == "<all_urls>" || t == "*" || t == "*://*/*" || t == "http*://*/*" -> "所有网站"
            t.contains("://") -> t.substringAfter("://").substringBefore('/').ifEmpty { t }
            else -> t
        }
    }.distinct()

    fun summary(meta: UserScriptMeta): String {
        val all = hosts(meta)
        if (all.isEmpty()) return "未声明（不会自动运行）"
        val shown = all.take(MAX_SHOWN).joinToString("、")
        return if (all.size > MAX_SHOWN) "$shown 等 ${all.size} 个" else shown
    }
}

/** 面板显示所需的全部数据（纯数据，截图和单测直接构造）。 */
data class ScriptInstallUi(
    val url: String,
    val meta: UserScriptMeta? = null,
    /** 已下载字节。 */
    val readBytes: Long = 0L,
    /** 总字节，未知为 -1。 */
    val totalBytes: Long = -1L,
    /** 下载完成、可以安装。 */
    val ready: Boolean = false,
    val error: String? = null,
    /** 已装同名同命名空间脚本的版本（非 null = 更新）。 */
    val existingVersion: String? = null,
    val isUpdate: Boolean = false,
) {
    val domain: String get() = ScriptLinks.domain(url)
    val sizeText: String get() = when {
        ready -> DownloadPresentation.formatBytes(readBytes)
        totalBytes > 0 -> DownloadPresentation.formatBytes(totalBytes)
        readBytes > 0 -> "已下载 ${DownloadPresentation.formatBytes(readBytes)}（总大小未知）"
        else -> "大小未知"
    }
    val progress: Float? get() = if (totalBytes > 0) (readBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else null
    val versionText: String get() {
        val new = meta?.version?.ifBlank { null } ?: "未标注"
        return if (isUpdate) "${existingVersion?.ifBlank { null } ?: "未标注"} → $new" else new
    }
    val confirmLabel: String get() = if (isUpdate) "更新" else "解析并安装"
    /** 0.3.2（Sunny）：http（非加密）来源 → 面板显示醒目提示，照样可以安装。 */
    val insecureSource: Boolean get() = url.trim().startsWith("http://", ignoreCase = true)
    /** 网址里的文件名（31 进度态显示）。 */
    val fileName: String get() = url.substringBefore('#').substringBefore('?').substringAfterLast('/').ifBlank { domain }
}

/**
 * 一次「点开脚本链接」的会话：流式下载到私有临时文件，边下边更新面板。
 * 普通 .js 在拿到元数据头之前不显示面板（[visible] = false）；确认没有头就回调照常打开。
 */
class ScriptInstallSession(
    val url: String,
    val kind: ScriptLinkKind,
    val referer: String?,
    val userAgent: String?,
) {
    var meta by mutableStateOf<UserScriptMeta?>(null); private set
    var readBytes by mutableLongStateOf(0L); private set
    var totalBytes by mutableLongStateOf(-1L); private set
    var file by mutableStateOf<File?>(null); private set
    var error by mutableStateOf<String?>(null); private set
    var existing by mutableStateOf<InstalledScript?>(null); private set
    /** 已确认安装后等候跨域授权（声明了 GM_xmlhttpRequest 且有 @connect）。 */
    var granting by mutableStateOf(false)
    @Volatile var cancelled = false; private set

    val visible: Boolean get() = kind == ScriptLinkKind.USER_SCRIPT || meta != null || error != null

    fun ui() = ScriptInstallUi(
        url = url, meta = meta, readBytes = readBytes, totalBytes = totalBytes, ready = file != null, error = error,
        existingVersion = existing?.meta?.version, isUpdate = existing != null,
    )

    fun cancel() {
        cancelled = true
        file?.delete()
    }

    /** 开始（或重试）下载。[onNotScript]：普通 .js 没有用户脚本头 → 照常打开。 */
    fun start(context: Context, store: UserScriptStore, scope: CoroutineScope, onNotScript: () -> Unit) {
        error = null; file = null; readBytes = 0L; totalBytes = -1L
        val out = File(store.tmpDir(), "${UUID.randomUUID()}.user.js")
        val cookie = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                ScriptFetcher.fetch(url, ScriptFetcher.Headers(userAgent, cookie, referer), out, object : ScriptFetcher.Listener {
                    override fun onMeta(meta: UserScriptMeta, totalBytes: Long) {
                        scope.launch(Dispatchers.Main) { setMeta(meta, store); this@ScriptInstallSession.totalBytes = totalBytes }
                    }
                    override fun onProgress(readBytes: Long, totalBytes: Long) {
                        scope.launch(Dispatchers.Main) { this@ScriptInstallSession.readBytes = readBytes; this@ScriptInstallSession.totalBytes = totalBytes }
                    }
                }, cancelled = { cancelled },
                    // 每一跳按当前网址重新取 Cookie（跨域跳转不会带上原站 Cookie）
                    cookieFor = { u -> runCatching { CookieManager.getInstance().getCookie(u) }.getOrNull() })
            }
            if (cancelled) { out.delete(); return@launch }
            when (result) {
                is ScriptFetcher.Result.Done -> { setMeta(result.meta, store); readBytes = result.bytes; file = result.file }
                ScriptFetcher.Result.NotUserScript ->
                    if (kind == ScriptLinkKind.PLAIN_JS) onNotScript() else error = "这不是用户脚本（缺少 // ==UserScript== 头）"
                ScriptFetcher.Result.Cancelled -> Unit
                is ScriptFetcher.Result.Failed -> error = result.reason
            }
        }
    }

    private fun setMeta(m: UserScriptMeta, store: UserScriptStore) {
        if (meta == null) { meta = m; existing = store.existing(m) }
    }

    /** 安装（后台线程移动文件、写索引）。返回提示文案。 */
    suspend fun install(store: UserScriptStore, hosts: Set<String>): String {
        val f = file ?: return "脚本还没下载完"
        val m = meta ?: return "脚本缺少元数据"
        val update = existing != null
        withContext(Dispatchers.IO) { store.installFile(f, m, hosts, url) }
        file = null
        return if (update) "已更新「${m.name}」" else "已安装「${m.name}」"
    }
}

/** 是否需要在安装前逐个域名授权（沿用 0.2.x 的授权流程，默认全部关闭）。 */
fun needsGrantStep(meta: UserScriptMeta): Boolean =
    ScriptGrants.wants(meta.grants, ScriptGrants.GM_XML_HTTP_REQUEST) && meta.connects.isNotEmpty()

/**
 * 脚本链接的整套界面：「安装脚本？」面板 →（需要时）按域名授权 → 安装。
 * 「取消」= 照常打开 / 下载这个网址（[onOpenNormally]）；滑走面板只是关闭。
 */
@Composable
fun ScriptLinkHost(
    session: ScriptInstallSession,
    store: UserScriptStore,
    scope: CoroutineScope,
    context: Context,
    onOpenNormally: (String) -> Unit,
    onMessage: (String) -> Unit,
    onClose: () -> Unit,
) {
    val meta = session.meta
    if (session.granting && meta != null) {
        val defaultAllow = com.seleneling.browser.settings.SettingsStore.get(context).current.scriptCrossOriginDefaultAllow
        ScriptInstallSheet(
            meta = meta, sourceUrl = session.url,
            onInstall = { hosts -> scope.launch { onMessage(session.install(store, hosts)); onClose() } },
            onDismiss = { session.cancel(); onClose() },
            defaultAllowCrossOrigin = defaultAllow,
        )
        return
    }
    if (!session.visible) return
    ScriptInstallPanel(
        ui = session.ui(),
        onCancel = { session.cancel(); onClose(); onOpenNormally(session.url) },
        onConfirm = {
            if (session.error != null) {
                session.start(context, store, scope) { onClose(); onOpenNormally(session.url) }
            } else if (meta != null && session.file != null) {
                if (needsGrantStep(meta)) session.granting = true
                else scope.launch { onMessage(session.install(store, emptySet())); onClose() }
            }
        },
        onDismiss = { session.cancel(); onClose() },
    )
}

/** Material3 ModalBottomSheet 版「安装脚本？」面板。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScriptInstallPanel(ui: ScriptInstallUi, onCancel: () -> Unit, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val style = currentCardStyle()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = LySheetColors.container(style),
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
        dragHandle = {
            Box(Modifier.padding(top = 8.dp, bottom = 14.dp).size(width = 40.dp, height = 4.dp)
                .background(LySheetColors.stroke(style), RoundedCornerShape(2.dp)))
        },
    ) {
        ScriptInstallPanelContent(ui, onCancel, onConfirm)
    }
}

private val ErrorRed = Color(0xFFE64646)

/** 面板配色（设计稿 30 / 31）：图标块 / 信息框 / 次按钮底色，三套主题。 */
object ScriptPanelColors {
    val Blue = Color(0xFF0A84FF)
    fun tile(style: LyCardStyle): Color = when (style) {
        LyCardStyle.LIGHT -> Color(0xFFEAF2FF)
        LyCardStyle.DARK -> Color(0xFF1E2C42)
        LyCardStyle.GLASS_LIGHT -> Color(0x99FFFFFF)
        LyCardStyle.GLASS_DARK -> Color(0x33FFFFFF)
    }
    fun tileText(style: LyCardStyle): Color = when (style) {
        LyCardStyle.DARK, LyCardStyle.GLASS_DARK -> Color(0xFF78B4FF)
        else -> Color(0xFF0A6EE6)
    }
    fun infoBox(style: LyCardStyle): Color = when (style) {
        LyCardStyle.LIGHT -> Color(0xFFF6F9FF)
        else -> tile(style)
    }
}

/** http 来源提示：橙红色字 + 浅色底，三套主题都不用灰底。 */
object InsecureSourceColors {
    const val TEXT = "非加密链接，脚本内容可能被篡改"
    fun background(style: LyCardStyle): Color = when (style) {
        LyCardStyle.LIGHT -> Color(0xFFFFF1E6)
        LyCardStyle.DARK -> Color(0xFF3A2618)
        LyCardStyle.GLASS_LIGHT -> Color(0xE6FFF1E6)
        LyCardStyle.GLASS_DARK -> Color(0xD93A2618)
    }
    fun content(style: LyCardStyle): Color = when (style) {
        LyCardStyle.DARK, LyCardStyle.GLASS_DARK -> Color(0xFFFFB27A)
        else -> Color(0xFFC2410C)
    }
}

@Composable
private fun InsecureSourceWarning(style: LyCardStyle) {
    val fg = InsecureSourceColors.content(style)
    Row(
        Modifier.fillMaxWidth().background(InsecureSourceColors.background(style), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .semantics { contentDescription = "安全提示：" + InsecureSourceColors.TEXT },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LyIcon(LyIcons.Warning, null, fg, size = 18.dp)
        Spacer(Modifier.width(8.dp))
        Text(InsecureSourceColors.TEXT, color = fg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** 「名称…权限」信息框里的「权限」一行：@grant 列表，没有写「无」。 */
fun grantsLabel(meta: UserScriptMeta): String =
    meta.grants.filter { it.isNotBlank() && !it.equals("none", true) }.joinToString("、").ifEmpty { "无" }

/** 来自 xx · 大小 */
private fun sourceLine(ui: ScriptInstallUi): String = "来自 ${ui.domain} · ${ui.sizeText}"

/** 进度文字「3.2 / 7.6 MB」。 */
fun progressPair(read: Long, total: Long): String {
    if (total <= 0) return DownloadPresentation.formatBytes(read)
    val mb = 1024.0 * 1024.0
    return if (total >= mb) String.format(java.util.Locale.US, "%.1f / %.1f MB", read / mb, total / mb)
    else "${DownloadPresentation.formatBytes(read)} / ${DownloadPresentation.formatBytes(total)}"
}

@Composable
fun ScriptInstallPanelContent(ui: ScriptInstallUi, onCancel: () -> Unit, onConfirm: () -> Unit) {
    val style = currentCardStyle()
    val meta = ui.meta
    Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 24.dp).semantics { contentDescription = "安装脚本面板" }) {
        if (meta == null && ui.error == null) {
            // 设计稿 31：元数据头还没到 → 只有进度和取消
            Text("正在解析脚本…", color = LyText, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 4.dp, top = 6.dp))
            Spacer(Modifier.height(10.dp))
            if (ui.insecureSource) { InsecureSourceWarning(style); Spacer(Modifier.height(10.dp)) }
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                Text(ui.fileName, color = LyTextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Text(progressPair(ui.readBytes, ui.totalBytes), color = LyTextSecondary, fontSize = 13.sp)
            }
            Spacer(Modifier.height(12.dp))
            ProgressBar(ui, style)
            Spacer(Modifier.height(10.dp))
            Text("边下载边写入文件，不占用大量内存，可随时取消", color = LyTextSecondary, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 4.dp))
            Spacer(Modifier.height(20.dp))
            SecondaryButton("取消", style, onCancel, Modifier.fillMaxWidth())
            return@Column
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
            Box(Modifier.size(48.dp).background(ScriptPanelColors.tile(style), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                LyIcon(LyIcons.Script, null, ScriptPanelColors.tileText(style), size = 24.dp)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(if (ui.isUpdate) "更新脚本？" else "安装脚本？", color = LyText, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(sourceLine(ui), color = LyTextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.height(16.dp))
        if (ui.insecureSource) { InsecureSourceWarning(style); Spacer(Modifier.height(10.dp)) }
        if (meta != null) {
            Column(
                Modifier.fillMaxWidth().background(ScriptPanelColors.infoBox(style), RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                InfoText("名称", meta.name, bold = true)
                InfoText("版本", ui.versionText)
                InfoText("作者", meta.author?.ifBlank { null } ?: "未标注")
                InfoText("简介", meta.description?.ifBlank { null } ?: "未提供", maxLines = 3)
                InfoText("生效网站", ScriptSites.summary(meta))
                InfoText("权限", grantsLabel(meta))
            }
            Spacer(Modifier.height(12.dp))
            Text("脚本会在上面的网站运行，请只安装信任来源的脚本。", color = LyTextSecondary, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 4.dp))
        }
        if (!ui.ready && ui.error == null) {
            Spacer(Modifier.height(12.dp))
            ProgressBar(ui, style)
            Spacer(Modifier.height(6.dp))
            Text("正在下载 ${progressPair(ui.readBytes, ui.totalBytes)}，下载完才能安装", color = LyTextSecondary, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 4.dp))
        }
        ui.error?.let { msg ->
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
                LyIcon(LyIcons.Error, null, ErrorRed, size = 18.dp)
                Spacer(Modifier.width(6.dp))
                Text(msg, color = ErrorRed, fontSize = 14.sp)
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SecondaryButton("取消", style, onCancel, Modifier.weight(1f))
            Button(
                onClick = onConfirm, enabled = ui.ready || ui.error != null,
                modifier = Modifier.weight(2f).height(52.dp), shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ScriptPanelColors.Blue, contentColor = Color.White,
                    disabledContainerColor = ScriptPanelColors.Blue.copy(alpha = 0.40f), disabledContentColor = Color.White.copy(alpha = 0.9f)),
            ) {
                val label = when {
                    ui.error != null -> "重试"
                    !ui.ready -> "下载中 ${((ui.progress ?: 0f) * 100).toInt()}%".takeIf { ui.progress != null } ?: "下载中…"
                    else -> ui.confirmLabel
                }
                Text(label, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun ProgressBar(ui: ScriptInstallUi, style: LyCardStyle) {
    val p = ui.progress
    val track = ScriptPanelColors.tile(style)
    val mod = Modifier.fillMaxWidth().height(6.dp)
    if (p != null) LinearProgressIndicator(progress = { p }, modifier = mod, color = ScriptPanelColors.Blue, trackColor = track,
        strokeCap = androidx.compose.ui.graphics.StrokeCap.Round, gapSize = 0.dp, drawStopIndicator = {})
    else LinearProgressIndicator(modifier = mod, color = ScriptPanelColors.Blue, trackColor = track, strokeCap = androidx.compose.ui.graphics.StrokeCap.Round)
}

@Composable
private fun SecondaryButton(label: String, style: LyCardStyle, onClick: () -> Unit, modifier: Modifier) {
    Button(
        onClick = onClick, modifier = modifier.height(52.dp), shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = ScriptPanelColors.tile(style), contentColor = ScriptPanelColors.tileText(style)),
        elevation = null,
    ) { Text(label, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
}

@Composable
private fun InfoText(label: String, value: String, maxLines: Int = 2, bold: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Text(label, color = LyTextSecondary, fontSize = 13.sp, modifier = Modifier.width(72.dp))
        Text(value, color = LyText, fontSize = 13.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            maxLines = maxLines, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    }
}
