package com.seleneling.browser.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seleneling.browser.system.BrowserDiagnostic
import com.seleneling.browser.system.BrowserDiagnostics
import com.seleneling.browser.tab.RestorePolicy
import com.seleneling.browser.ui.components.FullPage
import com.seleneling.browser.ui.components.SettingsCard
import com.seleneling.browser.ui.components.SettingsDivider
import com.seleneling.browser.ui.components.SettingsValueRow
import com.seleneling.browser.ui.components.currentCardStyle
import com.seleneling.browser.ui.scripts.ScriptPanelColors
import com.seleneling.browser.ui.theme.LyText
import com.seleneling.browser.ui.theme.LyTextSecondary
import com.seleneling.browser.ui.theme.LyTextTertiary

object StartupSpec {
    val SegmentHeight = 32.dp
    const val TAG = "restore-setting"
    const val TAG_SEGMENT = "restore-setting-segment"
    const val TAG_DIAG = "browser-diagnostics"
}

@Composable
fun RestorePolicySegment(value: RestorePolicy, onChange: (RestorePolicy) -> Unit) {
    val style = currentCardStyle()
    val track = ScriptPanelColors.tile(style)
    val unselected = ScriptPanelColors.tileText(style)
    Row(
        Modifier.fillMaxWidth().height(StartupSpec.SegmentHeight)
            .clip(RoundedCornerShape(10.dp)).background(track)
            .testTag(StartupSpec.TAG_SEGMENT),
    ) {
        RestorePolicy.entries.forEach { p ->
            val selected = p == value
            Box(
                Modifier.weight(1f).padding(2.dp).clip(RoundedCornerShape(8.dp))
                    .background(if (selected) ScriptPanelColors.Blue else Color.Transparent)
                    .clickable { onChange(p) },
                contentAlignment = Alignment.Center,
            ) {
                Text(p.label, color = if (selected) Color.White else unselected, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun StartupSettingsCard(policy: RestorePolicy, onChange: (RestorePolicy) -> Unit) {
    SettingsCard(Modifier.testTag(StartupSpec.TAG)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp)) {
            Text(com.seleneling.browser.tab.RestoreLogic.SETTING_LABEL, color = LyText, fontSize = 15.sp)
            Spacer(Modifier.height(8.dp))
            RestorePolicySegment(policy, onChange)
            Spacer(Modifier.height(10.dp))
            Text(policy.caption(), color = LyTextSecondary, fontSize = 12.sp)
        }
        SettingsDivider()
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(com.seleneling.browser.tab.RestoreLogic.INCOGNITO_ROW, color = LyText, fontSize = 15.sp, modifier = Modifier.weight(1f))
            Text(com.seleneling.browser.tab.RestoreLogic.INCOGNITO_VALUE, color = LyTextSecondary, fontSize = 13.sp)
        }
    }
}

@Composable
fun BrowserDiagnosticsPage(
    report: BrowserDiagnostic,
    onWallpaper: Boolean,
    onBack: () -> Unit,
    onCopy: (String) -> Unit,
    onOpenTest: () -> Unit,
    onDefaultBrowser: () -> Unit = {},
) {
    val text = remember(report) { BrowserDiagnostics.format(report) }
    val yn = { v: Boolean? -> if (v == null) "本机不支持" else if (v) "是" else "否" }
    FullPage(BrowserDiagnostics.LABEL, onBack, onWallpaper) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp).testTag(StartupSpec.TAG_DIAG)) {
            SettingsCard {
                DiagRow("ROLE_BROWSER 可用", yn(report.roleAvailable))
                SettingsDivider()
                DiagRow("已是默认浏览器", yn(report.roleHeld ?: (report.defaultPackage == report.ourPackage)))
                SettingsDivider()
                DiagRow("默认打开 https 的应用", report.defaultPackage ?: "无")
            }
            Spacer(Modifier.height(16.dp))
            Text("能处理 http(s) 链接的应用", color = LyTextSecondary, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
            SettingsCard {
                if (report.candidates.isEmpty()) {
                    Text("（没有找到候选应用）", color = LyTextSecondary, fontSize = 14.sp, modifier = Modifier.padding(16.dp))
                } else {
                    report.candidates.forEachIndexed { i, name ->
                        if (i > 0) SettingsDivider()
                        val ours = name.startsWith(report.ourPackage + "/")
                        Text(
                            (if (ours) "落月 · " else "") + name,
                            color = LyText, fontSize = 13.sp,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text("落月在候选里：${if (report.weAreCandidate) "是" else "否"}", color = LyTextSecondary, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp))
            Spacer(Modifier.height(6.dp))
            Text("${report.manufacturer} ${report.model} · Android ${report.androidRelease}（SDK ${report.sdk}）\n${report.rom}\n${report.display}", color = LyTextTertiary, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp))
            Spacer(Modifier.height(20.dp))
            val style = currentCardStyle()
            Button(
                onClick = { onCopy(text) },
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ScriptPanelColors.tile(style), contentColor = ScriptPanelColors.tileText(style)),
                elevation = null,
            ) { Text(BrowserDiagnostics.COPY, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = onDefaultBrowser,
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ScriptPanelColors.tile(style), contentColor = ScriptPanelColors.tileText(style)),
                elevation = null,
            ) { Text(com.seleneling.browser.system.DefaultBrowser.LABEL, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = onOpenTest,
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ScriptPanelColors.Blue, contentColor = Color.White),
                elevation = null,
            ) { Text(BrowserDiagnostics.OPEN_TEST, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
private fun DiagRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = LyText, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, softWrap = false)
        Text(
            value, color = LyTextSecondary, fontSize = 13.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End,
            modifier = Modifier.weight(1f, fill = true).padding(start = 12.dp),
        )
    }
}

fun copyText(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("落月诊断信息", text))
}

fun launchTestLink(context: Context) {
    runCatching { context.startActivity(BrowserDiagnostics.chooserIntent().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
