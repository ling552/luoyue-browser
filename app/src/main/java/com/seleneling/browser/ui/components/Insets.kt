package com.seleneling.browser.ui.components

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.mandatorySystemGestures
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * 统一的系统栏安全区（0.2.6，「底部被遮挡」修复）。
 *
 * 以前各页面各自用 navigationBars，部分页面完全没处理。现在一律用这里的值：
 *  - [LyInsets.bars]：系统栏（状态栏 + 导航栏/三键/手势条）∪ 可点区域 ∪ 刘海，不含键盘。
 *  - [floatingBottomInset]：浮动控件（底栏胶囊、撤销条、弹层、按钮条）离屏幕底边至少要让出的高度：
 *    在 [bars] 的基础上再并上「导航栏（忽略隐藏状态）」和「系统强制手势区」，并保证不小于 [MIN_FLOATING_GAP]。
 *    这样某些国产 ROM（隐藏式虚拟键、手势提示条不上报 inset、上滑临时呼出的导航栏）也不会把按钮压住。
 *  - [imeBottom]：键盘高度。网页区用 [imeTargetBottom]（动画终点值），只重排一次，不跟着键盘逐帧重排。
 */
object LyInsets {
    val bars: WindowInsets
        @Composable get() = WindowInsets.systemBars.union(WindowInsets.displayCutout).union(WindowInsets.tappableElement)

    val bottomBars: WindowInsets
        @Composable get() = bars.only(WindowInsetsSides.Bottom)

    val topBars: WindowInsets
        @Composable get() = bars.only(WindowInsetsSides.Top)

    /** 浮动控件用：再并上隐藏中的导航栏和系统手势区。 */
    @OptIn(ExperimentalLayoutApi::class)
    val floatingBottom: WindowInsets
        @Composable get() = bottomBars
            .union(WindowInsets.navigationBarsIgnoringVisibility.only(WindowInsetsSides.Bottom))
            .union(WindowInsets.mandatorySystemGestures.only(WindowInsetsSides.Bottom))
}

/** 浮动控件离底边的最小净空：系统没报 inset 时也不贴边。 */
val MIN_FLOATING_GAP: Dp = 12.dp

@Composable
fun topBarInset(): Dp = LyInsets.topBars.asPaddingValues().calculateTopPadding()

@Composable
fun bottomBarInset(): Dp = LyInsets.bottomBars.asPaddingValues().calculateBottomPadding()

/** 浮动控件（胶囊、撤销条、弹层、按钮条）底部要让出的高度，至少 [MIN_FLOATING_GAP]。 */
@Composable
fun floatingBottomInset(): Dp = maxOf(LyInsets.floatingBottom.asPaddingValues().calculateBottomPadding(), MIN_FLOATING_GAP)

@Composable
fun imeBottom(): Dp = WindowInsets.ime.asPaddingValues().calculateBottomPadding()

/** 键盘动画的终点高度（打开时立即是整块键盘高度，关闭时立即为 0）。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun imeTargetBottom(): Dp = WindowInsets.imeAnimationTarget.asPaddingValues().calculateBottomPadding()
