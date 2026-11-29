package com.seleneling.browser.ui.contextmenu

import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seleneling.browser.tab.PersistedTabs
import com.seleneling.browser.tab.RestoreCountdown
import com.seleneling.browser.tab.RestoreLogic
import com.seleneling.browser.ui.components.SiteIcon
import com.seleneling.browser.ui.components.floatingBottomInset
import com.seleneling.browser.ui.scripts.ScriptPanelColors
import com.seleneling.browser.ui.theme.LyAccent
import com.seleneling.browser.ui.theme.LocalLyPalette
import com.seleneling.browser.ui.theme.LyText
import com.seleneling.browser.ui.theme.LyTextSecondary
import com.seleneling.browser.ui.components.LyCardStyle
import com.seleneling.browser.ui.components.currentCardStyle
import com.seleneling.browser.ui.components.faintShadow
import com.seleneling.browser.ui.home.FavoritesCardColors

object RestoreAskSpec {
    val Radius = 20.dp
    val ButtonHeight = 48.dp
    const val TAG = "restore-ask-card"
    const val TAG_RESTORE = "restore-ask-restore"
    const val TAG_SKIP = "restore-ask-skip"
    const val TAG_REMEMBER = "restore-ask-remember"
}

@Composable
fun RestoreAskCard(
    state: PersistedTabs,
    rememberChoice: Boolean,
    onRememberChange: (Boolean) -> Unit,
    onRestore: () -> Unit,
    onSkip: () -> Unit,
    now: Long = System.currentTimeMillis(),
    modifier: Modifier = Modifier,
    /** 超时按「不恢复」处理，且不得写入「记住」。 */
    onTimeout: () -> Unit = onSkip,
    /** 截图时传入已跑到某一秒的倒计时（不自动 tick）。null = 自动 5 秒倒计时。 */
    countdown: RestoreCountdown? = null,
    autoStart: Boolean = true,
) {
    val fill = contextMenuFill()
    val shape = RoundedCornerShape(RestoreAskSpec.Radius)
    val style = currentCardStyle()
    val light = style == LyCardStyle.LIGHT
    val context = androidx.compose.ui.platform.LocalContext.current
    val talkBack = remember {
        val am = context.getSystemService(android.content.Context.ACCESSIBILITY_SERVICE) as? android.view.accessibility.AccessibilityManager
        am?.isTouchExplorationEnabled == true
    }
    val clock = remember { countdown ?: RestoreCountdown() }
    var seconds by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(clock.secondsLeft) }
    var progress by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(clock.progress) }
    var showRing by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf((!talkBack && clock.status != RestoreCountdown.Status.IDLE) || countdown != null) }
    androidx.compose.runtime.LaunchedEffect(autoStart, talkBack) {
        if (countdown != null || !autoStart) {
            seconds = clock.secondsLeft
            progress = clock.progress
            showRing = !talkBack && (countdown != null || clock.running || clock.paused || clock.timedOut)
            return@LaunchedEffect
        }
        if (talkBack) { showRing = false; return@LaunchedEffect }
        clock.start(talkBackOn = false)
        showRing = true
        while (clock.running || clock.status == RestoreCountdown.Status.PAUSED) {
            kotlinx.coroutines.delay(50)
            if (clock.tick()) { onTimeout(); break }
            seconds = clock.secondsLeft
            progress = clock.progress
        }
    }
    Column(
        modifier
            .padding(horizontal = 12.dp)
            .then(
                if (light) Modifier.faintShadow(shape)
                else Modifier.shadow(16.dp, shape, ambientColor = Color.Black.copy(0.16f), spotColor = Color.Black.copy(0.16f))
            )
            .clip(shape)
            .background(fill)
            .then(if (light) Modifier.border(FavoritesCardColors.StrokeWidth, FavoritesCardColors.LightStroke, shape) else Modifier)
            .pointerInput(clock) {
                awaitPointerEventScope {
                    while (true) {
                        val ev = awaitPointerEvent()
                        val pressed = ev.changes.any { it.pressed }
                        if (pressed) {
                            if (clock.press()) onTimeout()
                        } else clock.release()
                    }
                }
            }
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 16.dp)
            .testTag(RestoreAskSpec.TAG),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StackedSiteIcons(state, Modifier.padding(end = 12.dp))
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(RestoreLogic.askTitle(state.tabs.size), color = LyText, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(RestoreLogic.askSubtitle(state, now), color = LyTextSecondary, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (showRing && seconds > 0) {
                RestoreCountdownRing(seconds = seconds, progress = progress)
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(
            Modifier.fillMaxWidth().clickable { onRememberChange(!rememberChoice) }.testTag(RestoreAskSpec.TAG_REMEMBER).padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val box = RoundedCornerShape(5.dp)
            Box(
                Modifier.size(18.dp).border(1.6.dp, if (rememberChoice) ScriptPanelColors.Blue else LyTextSecondary, box)
                    .background(if (rememberChoice) ScriptPanelColors.Blue else Color.Transparent, box),
                contentAlignment = Alignment.Center,
            ) {
                if (rememberChoice) Text("✓", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(10.dp))
            Text(RestoreLogic.REMEMBER, color = LyText, fontSize = 13.sp)
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = { clock.cancel(); onSkip() },
                modifier = Modifier.weight(0.38f).height(RestoreAskSpec.ButtonHeight).testTag(RestoreAskSpec.TAG_SKIP),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ScriptPanelColors.tile(style), contentColor = ScriptPanelColors.tileText(style)),
                elevation = null,
            ) { Text(RestoreLogic.DONT_RESTORE, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
            Button(
                onClick = { clock.cancel(); onRestore() },
                modifier = Modifier.weight(0.62f).height(RestoreAskSpec.ButtonHeight).testTag(RestoreAskSpec.TAG_RESTORE),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ScriptPanelColors.Blue, contentColor = Color.White),
                elevation = null,
            ) { Text(RestoreLogic.RESTORE, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
        }
    }
}


@Composable
fun RestoreCountdownRing(seconds: Int, progress: Float, modifier: Modifier = Modifier) {
    val dark = LocalLyPalette.current.isDark
    val accent = LyAccent
    val track = if (dark) Color(RestoreCountdown.TRACK_DARK) else Color(RestoreCountdown.TRACK_LIGHT)
    val size = RestoreCountdown.RING_DP.dp
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val stroke = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
            drawCircle(track, radius = size.toPx() / 2f - stroke.width / 2f, style = stroke)
            drawArc(
                color = accent,
                startAngle = -90f,
                sweepAngle = 360f * progress.coerceIn(0f, 1f),
                useCenter = false,
                style = stroke,
            )
        }
        Text("$seconds", color = LyAccent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun StackedSiteIcons(state: PersistedTabs, modifier: Modifier = Modifier) {
    val tabs = state.tabs.take(3)
    val width = 28.dp + 20.dp * (tabs.size - 1).coerceAtLeast(0)
    Box(modifier.size(width, 28.dp)) {
        tabs.forEachIndexed { i, t ->
            Box(
                Modifier.align(Alignment.CenterStart).padding(start = 20.dp * i).size(28.dp)
                    .border(2.dp, contextMenuFill(), CircleShape).clip(CircleShape)
                    .background(letterIconColor(t.url)),
            ) {
                SiteIcon(t.url, t.title, 28.dp)
            }
        }
    }
}


object BackgroundHintSpec {
    const val TAG = "background-open-hint"
    const val TITLE = "已在后台打开"
    const val ACTION = "查看"
}

@Composable
fun BackgroundOpenHint(onView: () -> Unit, subtitle: String? = null, modifier: Modifier = Modifier) {
    val style = currentCardStyle()
    com.seleneling.browser.ui.components.LyCardSurface(
        modifier.fillMaxWidth().padding(horizontal = 12.dp).testTag(BackgroundHintSpec.TAG),
        shape = com.seleneling.browser.ui.downloads.DownloadPromptColors.Shape,
    ) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onView)
                .padding(start = 12.dp, end = 6.dp, top = 11.dp, bottom = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(36.dp).background(
                    com.seleneling.browser.ui.downloads.DownloadPromptColors.tile(style),
                    androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
                ),
                contentAlignment = Alignment.Center,
            ) {
                com.seleneling.browser.ui.icons.LyIcon(
                    com.seleneling.browser.ui.icons.LyIcons.BackgroundTab,
                    null,
                    com.seleneling.browser.ui.downloads.DownloadPromptColors.tileIcon(style),
                    size = 20.dp,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(BackgroundHintSpec.TITLE, color = LyText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                if (!subtitle.isNullOrBlank()) {
                    Text(subtitle, color = LyTextSecondary, fontSize = 12.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.width(8.dp))
            Text(
                BackgroundHintSpec.ACTION,
                color = com.seleneling.browser.ui.downloads.DownloadPromptColors.Blue,
                fontSize = 14.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clickable(onClick = onView).padding(horizontal = 10.dp, vertical = 8.dp),
            )
        }
    }
}
