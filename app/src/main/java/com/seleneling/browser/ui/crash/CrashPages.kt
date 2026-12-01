package com.seleneling.browser.ui.crash

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seleneling.browser.ui.components.FullPage
import com.seleneling.browser.ui.components.LyInsets
import com.seleneling.browser.ui.theme.LocalLyPalette
import com.seleneling.browser.ui.theme.LyAccent
import com.seleneling.browser.ui.theme.LyBackground
import com.seleneling.browser.ui.theme.LySurface
import com.seleneling.browser.ui.theme.LyText
import com.seleneling.browser.ui.theme.LyTextSecondary

/** 设置 · 崩溃日志：展示最近一份，可复制。 */
@Composable
fun CrashLogPage(
    text: String?,
    onWallpaper: Boolean,
    onBack: () -> Unit,
    onCopy: (String) -> Unit,
) {
    FullPage(com.seleneling.browser.crash.CrashLogStore.SETTING_LABEL, onBack, onWallpaper) {
        if (text.isNullOrBlank()) {
            Box(Modifier.fillMaxSize().windowInsetsPadding(LyInsets.bottomBars), contentAlignment = Alignment.Center) {
                Text("还没有崩溃日志", color = LyTextSecondary, fontSize = 15.sp)
            }
        } else {
            Column(Modifier.fillMaxSize().windowInsetsPadding(LyInsets.bottomBars).padding(horizontal = 16.dp)) {
                Text(
                    "最近一次未捕获异常。可复制后发给开发者。日志只保存在本机，保留最近 5 份。",
                    color = LyTextSecondary, fontSize = 13.sp, lineHeight = 18.sp,
                )
                Spacer(Modifier.height(12.dp))
                Box(
                    Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(LySurface)
                        .verticalScroll(rememberScrollState()).padding(14.dp),
                ) {
                    Text(text, color = LyText, fontSize = 12.sp, lineHeight = 17.sp, fontFamily = FontFamily.Monospace)
                }
                TextButton(onClick = { onCopy(text) }, modifier = Modifier.align(Alignment.End)) {
                    Text("复制日志", color = LyAccent, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

fun copyCrashLog(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("落月崩溃日志", text))
}

/**
 * 网页渲染进程崩溃后的可恢复整页。不透明，不露出旧网页；胶囊仍由外层工具栏负责。
 * 0.3.23：[killed] = 渲染进程是被系统为释放内存杀掉的（didCrash=false），
 * 文案与真崩溃不同；所有标签共用一个渲染进程，一死全死，不再写「其他标签页不受影响」。
 */
@Composable
fun RenderCrashOverlay(
    onReload: () -> Unit,
    modifier: Modifier = Modifier,
    killed: Boolean = false,
) {
    val copy = com.seleneling.browser.crash.RenderProcessRecovery.overlayCopy(didCrash = !killed)
    val bg = if (LocalLyPalette.current.isDark) Color(0xFF111318) else Color(0xFFF5F7FB)
    Box(
        modifier
            .fillMaxSize()
            .background(bg)
            .windowInsetsPadding(LyInsets.bottomBars)
            .padding(28.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(copy.title, color = LyText, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Text(
                copy.subtitle,
                color = LyTextSecondary, fontSize = 14.sp, lineHeight = 20.sp,
            )
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onReload) {
                Text("重新加载", color = LyAccent, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
