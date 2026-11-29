package com.seleneling.browser.settings

/**
 * 灵动胶囊上可自定义的手势（0.3.5，设计稿 41）。
 * 单击固定为展开地址栏，不能改。
 */
enum class CapsuleGesture(val label: String) {
    LEFT("左滑"),
    RIGHT("右滑"),
    DOWN("下滑"),
    DOUBLE_TAP("双击"),
}

/**
 * 胶囊手势可绑定的动作。展示文案统一在 [label]。
 */
enum class CapsuleAction(val label: String) {
    NONE("无操作"),
    BACK("后退"),
    FORWARD("前进"),
    REFRESH("刷新"),
    NEW_TAB("新标签页"),
    TAB_OVERVIEW("标签页"),
    HISTORY("历史记录"),
    DOWNLOADS("下载"),
    BOOKMARKS("书签"),
    SHARE("分享"),
    COPY_LINK("复制链接"),
    SCROLL_TOP("回到顶部"),
    HOME("回到主页"),
    CLOSE_TAB("关闭标签"),
    REOPEN("重开页面"),
    FIND_IN_PAGE("页内查找"),
    NEW_INCOGNITO("隐身窗口"),
    MENU("菜单"),
    NIGHT_MODE("夜间模式"),
    TRANSLATE("翻译网页"),
    ;

    /** 动作完成后在胶囊里闪现 0.8 秒的短句。 */
    val doneFlash: String? get() = when (this) {
        NONE -> null
        BACK -> "已后退"
        FORWARD -> "已前进"
        REFRESH -> "已刷新"
        NEW_TAB -> "已新建标签页"
        TAB_OVERVIEW -> "标签页"
        HISTORY -> "历史记录"
        DOWNLOADS -> "下载"
        BOOKMARKS -> "书签"
        SHARE -> "分享"
        COPY_LINK -> "已复制链接"
        SCROLL_TOP -> "已回到顶部"
        HOME -> "已回到主页"
        CLOSE_TAB -> "已关闭标签"
        REOPEN -> "已重开页面"
        FIND_IN_PAGE -> "页内查找"
        NEW_INCOGNITO -> "隐身窗口"
        MENU -> "菜单"
        NIGHT_MODE -> "夜间模式"
        TRANSLATE -> "网页翻译"
    }
}

/**
 * 设计稿 41b：选择面板里的 18 个动作（不含「回到主页」）。文案均不超过 4 个汉字。
 */
val CapsuleActionPickerItems: List<CapsuleAction> = listOf(
    CapsuleAction.NONE, CapsuleAction.BACK, CapsuleAction.FORWARD, CapsuleAction.REFRESH, CapsuleAction.NEW_TAB,
    CapsuleAction.TAB_OVERVIEW, CapsuleAction.HISTORY, CapsuleAction.DOWNLOADS, CapsuleAction.BOOKMARKS, CapsuleAction.SHARE,
    CapsuleAction.COPY_LINK, CapsuleAction.SCROLL_TOP, CapsuleAction.CLOSE_TAB, CapsuleAction.REOPEN, CapsuleAction.FIND_IN_PAGE,
    CapsuleAction.NEW_INCOGNITO, CapsuleAction.MENU, CapsuleAction.NIGHT_MODE, CapsuleAction.TRANSLATE,
)

/** 手势动作执行结果：不可用时胶囊左右轻抖，不弹提示。 */
enum class CapsuleActionResult { OK, UNAVAILABLE, IGNORED }

/**
 * 四种手势的动作映射。方向按手指移动（同 iOS）：右滑（手指从左到右）= 后退，左滑 = 前进，
 * 下滑 = 刷新，双击 = 标签页。
 */
data class CapsuleGestureMap(
    val left: CapsuleAction = CapsuleAction.FORWARD,
    val right: CapsuleAction = CapsuleAction.BACK,
    val down: CapsuleAction = CapsuleAction.REFRESH,
    val doubleTap: CapsuleAction = CapsuleAction.TAB_OVERVIEW,
) {
    fun action(gesture: CapsuleGesture): CapsuleAction = when (gesture) {
        CapsuleGesture.LEFT -> left
        CapsuleGesture.RIGHT -> right
        CapsuleGesture.DOWN -> down
        CapsuleGesture.DOUBLE_TAP -> doubleTap
    }

    fun with(gesture: CapsuleGesture, action: CapsuleAction): CapsuleGestureMap = when (gesture) {
        CapsuleGesture.LEFT -> copy(left = action)
        CapsuleGesture.RIGHT -> copy(right = action)
        CapsuleGesture.DOWN -> copy(down = action)
        CapsuleGesture.DOUBLE_TAP -> copy(doubleTap = action)
    }

    val isDefault: Boolean get() = this == DEFAULT

    /** 双击设为「无操作」时，单击展开不必等待 250ms。 */
    val waitForDoubleTap: Boolean get() = doubleTap != CapsuleAction.NONE

    companion object {
        val DEFAULT = CapsuleGestureMap()
        const val DOUBLE_TAP_TIMEOUT_MS = 250L

        fun fromNames(left: String?, right: String?, down: String?, doubleTap: String?): CapsuleGestureMap {
            fun parse(raw: String?, fallback: CapsuleAction): CapsuleAction =
                CapsuleAction.entries.firstOrNull { it.name == raw } ?: fallback
            return CapsuleGestureMap(
                left = parse(left, CapsuleAction.FORWARD),
                right = parse(right, CapsuleAction.BACK),
                down = parse(down, CapsuleAction.REFRESH),
                doubleTap = parse(doubleTap, CapsuleAction.TAB_OVERVIEW),
            )
        }
    }
}
