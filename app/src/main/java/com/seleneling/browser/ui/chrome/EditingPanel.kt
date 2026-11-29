package com.seleneling.browser.ui.chrome

import com.seleneling.browser.ui.components.LyInsets
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.seleneling.browser.ui.glass.GlassBackdrop
import com.seleneling.browser.ui.glass.LocalGlassBackdrop
import com.seleneling.browser.ui.glass.ProvideBackdrop
import com.seleneling.browser.ui.glass.overlaid

/**
 * 编辑态面板（设计稿 03 / 12）：输入胶囊 + 建议卡片外面整块铺页面底色，
 * 网页内容不会从输入框两侧和建议卡片后面透出来。普通编辑态玻璃取样叠 90% 底色，避免透字。
 * 灵动工具栏编辑态（flushTop、底色透明）不叠灰/黑层，建议卡片按白磨砂玻璃取样壁纸。
 */
@Composable
fun EditingPanel(
    atTop: Boolean,
    baseColor: Color,
    modifier: Modifier = Modifier,
    suggestions: @Composable () -> Unit,
    capsule: @Composable () -> Unit,
    /** 灵动工具栏编辑态贴顶，好让芯片行对准摄像头（设计稿 49）。 */
    flushTop: Boolean = false,
) {
    val outer = LocalGlassBackdrop.current
    Column(
        modifier
            .fillMaxWidth()
            .background(baseColor)
            // 0.2.6：键盘收起时也让出手势区/三键导航栏（外层 imePadding 已消费键盘部分，这里只补差值）
            .then(
                when {
                    flushTop -> Modifier
                    atTop -> Modifier.windowInsetsPadding(LyInsets.topBars).padding(top = 6.dp)
                    else -> Modifier.windowInsetsPadding(LyInsets.floatingBottom).padding(bottom = 8.dp)
                }
            ),
    ) {
        val backdrop = if (flushTop && baseColor.alpha < 0.01f) {
            outer ?: GlassBackdrop { _ -> }
        } else {
            outer?.overlaid(baseColor.copy(alpha = 0.9f)) ?: GlassBackdrop { root -> drawRect(baseColor, size = root) }
        }
        ProvideBackdrop(backdrop) {
            if (atTop) {
                capsule()
                Spacer(Modifier.height(10.dp))
                suggestions()
                Spacer(Modifier.height(12.dp))
            } else {
                Spacer(Modifier.height(12.dp))
                suggestions()
                Spacer(Modifier.height(10.dp))
                capsule()
            }
        }
    }
}
