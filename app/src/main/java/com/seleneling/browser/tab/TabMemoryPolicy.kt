package com.seleneling.browser.tab

import android.content.ComponentCallbacks2

/**
 * 0.3.23：内存紧张时主动释放后台标签的 WebView。
 *
 * 所有标签共用一个渲染进程，从无任何内存缓解措施；空白探针误判重载又会
 * 推高内存，死循环。系统回调 [ComponentCallbacks2.onTrimMemory] 时，
 * 内存已紧张到需要立刻还内存的级别，就销毁非当前标签的 WebView
 * （调用方先保存前进后退栈、把当前地址留进 pendingUrl，
 * 切回该标签时按原样重建并加载，用户只丢滚动位置以外的少量状态）。
 *
 * 级别取舍：[ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE]（5）只是
 * 「后台进程多了点」，前台还在正常用，不动；从 RUNNING_LOW（10）起——
 * 前台运行中系统已缺内存、RUNNING_CRITICAL（15）、UI_HIDDEN（20，
 * 应用退到后台）、BACKGROUND（40）及以上——一律释放后台 WebView。
 */
object TabMemoryPolicy {
    fun shouldReleaseBackgroundWebViews(level: Int): Boolean =
        level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW
}
