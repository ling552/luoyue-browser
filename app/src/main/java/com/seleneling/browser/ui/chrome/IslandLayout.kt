package com.seleneling.browser.ui.chrome

import com.seleneling.browser.settings.IslandHeights
import com.seleneling.browser.settings.IslandPosition
import com.seleneling.browser.settings.IslandTuning
import kotlin.math.abs

/** 与 Android 无关的矩形（像素，窗口坐标），方便在 JVM 单元测试里算布局。 */
data class IslandRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
    fun overlapsX(l: Float, r: Float): Boolean = left < r && right > l
}

/**
 * 「灵动工具栏」收起态的几何结果（像素，窗口坐标）。零定稿：**一整条连续胶囊**，不画任何分隔线。
 *  - [main]：整条胶囊。[gap] 宽的空白留给摄像头：有挖孔时（居中、偏左、偏右、角落都一样）空白正好落在摄像头上。
 *  - 左半宽 [leftWidth]、右半宽 [rightWidth]。空间够时两半**等宽**；摄像头靠边时两半按各自可用空间算，保证包住摄像头且不出屏。
 *  - [leftLabel] / [rightLabel]：两半各自显示的文字（按零的规则，含 `..` 中间截断）；锁图标在 [lockOnLeft] 那一半。
 *    一侧放不下文字时那一侧只是圆头，域名 + 路径都放到另一侧。
 *  - [text]：用于计算的原始拆分结果，见 [IslandText]。
 *  - [reserveBottom]：网页顶部让出的条带高度。胶囊完全在这条带里，不压网页内容。
 */
data class IslandGeometry(
    val main: IslandRect,
    val gap: Float = 0f,
    val reserveBottom: Float,
    val text: IslandText.Fit = IslandText.Fit("", "", 0f, 0f),
    val leftWidth: Float = (main.width - gap) / 2f,
    val leftLabel: String = text.left,
    val rightLabel: String = text.right,
    val lockOnLeft: Boolean = true,
) {
    val rightWidth: Float get() = main.width - gap - leftWidth
    val leftHalf: IslandRect get() = main.copy(right = main.left + leftWidth)
    val rightHalf: IslandRect get() = main.copy(left = main.right - rightWidth)
    /** 空白区（摄像头应在其中）。 */
    val gapRect: IslandRect get() = main.copy(left = main.left + leftWidth, right = main.right - rightWidth)
    val symmetric: Boolean get() = abs(leftWidth - rightWidth) < 0.5f
}

/**
 * 灵动工具栏的布局计算。全部用像素，[dp] = 1dp 的像素数。
 *
 * 垂直：有顶部挖孔时胶囊与摄像头同心，没有时贴顶 4dp；高 = 用户档位（默认 34dp），不低于摄像头直径 + 8dp；再加用户的垂直偏移。
 * 水平：有挖孔时胶囊中心 = 挖孔中心（不论挖孔在哪），无挖孔 = 屏幕中心；再加用户的水平偏移。
 * 中间空白：自动 = 本机挖孔实测宽 + 两侧各 5dp（无挖孔 = 0）；用户可改（[IslandTuning.gap]）。
 * 条带高度 = max(系统顶部 inset, 胶囊底 + 6dp（设计稿 39）)。
 */
object IslandLayout {
    const val MIN_HEIGHT_DP = 32f
    /** 胶囊比摄像头高出的量（上下各一半）。 */
    const val CAMERA_EXTRA_DP = 10f
    const val PLAIN_HEIGHT_DP = 34f
    const val PLAIN_TOP_DP = 4f
    const val SIDE_MARGIN_DP = 12f
    /** 摄像头靠边时，胶囊离屏幕边最少留这么多（比常规边距窄）。 */
    const val EDGE_DP = 4f
    /** 胶囊底边到网页顶边。 */
    const val PAGE_GAP_DP = 6f
    /** 每半左右内边距（各）。 */
    const val PAD_DP = 12f
    /** 锁图标 14dp + 与文字间距 6dp。 */
    const val LOCK_DP = 20f
    /** 整条胶囊最大宽度（含中间空白）。 */
    const val SINGLE_MAX_DP = 340f
    /** 一半里至少要能放下这么宽的文字，否则那一半只做圆头、文字挪到另一半。 */
    const val SIDE_TEXT_MIN_DP = 28f
    /** 不放文字的那一半（圆头）宽度。 */
    const val CAP_DP = 14f
    /** 左半与右半文字之间（同一半里放域名 + 路径时）的间距。 */
    const val JOIN_DP = 6f
    /** 摄像头离水平中心在屏宽的这个比例内算「居中挖孔」。 */
    const val CENTERED_FRACTION = 0.12f

    /** 取最可能是前置摄像头的顶部挖孔：靠近顶部、宽度不到屏宽一半、离水平中心最近。 */
    fun topCamera(screenWidth: Float, cutouts: List<IslandRect>, dp: Float): IslandRect? =
        cutouts.filter { it.top < 80f * dp && it.bottom <= 120f * dp && it.width > 0f && it.width < screenWidth / 2f }
            .minByOrNull { abs(it.centerX - screenWidth / 2f) }
            ?.let { normalizeHole(it, dp) }

    /**
     * 0.3.1 修「调高度没效果」：很多机型（Pixel、部分国产 ROM）给圆形挖孔报的 boundingRect 是从屏幕顶边 y=0
     * 一直到孔的底边（窄而高的竖条），把它当成摄像头会把「挖孔直径」算成整条高度（常见 45–55dp），
     * 于是「高度不低于挖孔直径 + 8dp」把紧凑 30 / 标准 34 / 宽松 38 / 自定义 ≤44 全部抬成同一个值，看起来调了没反应，
     * 胶囊中心也偏上。这里把「贴顶、明显高于宽」的矩形还原成贴着底边、边长 = 宽度的正方形（真实圆孔）。
     * 刘海（宽 > 高）和本来就贴合的圆孔矩形不变。
     */
    fun normalizeHole(rect: IslandRect, dp: Float): IslandRect =
        if (rect.top <= 2f * dp && rect.height > rect.width * 1.05f) IslandRect(rect.left, rect.bottom - rect.width, rect.right, rect.bottom)
        else rect

    fun isCentered(camera: IslandRect, screenWidth: Float): Boolean =
        abs(camera.centerX - screenWidth / 2f) <= screenWidth * CENTERED_FRACTION

    /** 自动中间空白（像素）：本机挖孔实测宽 + 两侧余量；无挖孔 0。 */
    fun autoGap(screenWidth: Float, cutouts: List<IslandRect>, dp: Float): Float {
        val cam = topCamera(screenWidth, cutouts, dp) ?: return 0f
        return cam.width + 2 * IslandTuning.AUTO_GAP_PAD_DP * dp
    }

    /**
     * 胶囊的上边和高度（不依赖文字宽度，网页留白用它就能先算出来）。
     * 0.3.0（设计稿 29）：高度 = 用户档位（默认标准 34dp，可 28–44dp），但不低于挖孔直径 + 8dp；有挖孔时与摄像头同心。
     */
    fun vertical(camera: IslandRect?, dp: Float, tuning: IslandTuning = IslandTuning.AUTO): Pair<Float, Float> {
        val h = IslandHeights.effective(tuning.height, camera?.let { it.height / dp }) * dp
        val top = if (camera == null) PLAIN_TOP_DP * dp else maxOf(1f * dp, camera.centerY - h / 2f)
        return maxOf(0f, top + tuning.offsetY * dp) to h
    }

    /** 实际高度（dp，四舍五入），设置页显示用。 */
    fun effectiveHeightDp(screenWidth: Float, cutouts: List<IslandRect>, dp: Float, tuning: IslandTuning = IslandTuning.AUTO): Int =
        Math.round(vertical(topCamera(screenWidth, cutouts, dp), dp, tuning).second / dp)

    /** 本机允许的最低高度（dp）：挖孔直径 + 8dp，无挖孔为 0。 */
    fun cameraMinHeightDp(screenWidth: Float, cutouts: List<IslandRect>, dp: Float): Int =
        topCamera(screenWidth, cutouts, dp)?.let { Math.round(it.height / dp + IslandHeights.CAMERA_MARGIN_DP) } ?: 0

    /** 浏览时网页顶部要让出的条带高度。[topInset] = 系统顶部 inset（状态栏隐藏后通常只剩挖孔安全区）。 */
    fun reserve(screenWidth: Float, topInset: Float, cutouts: List<IslandRect>, dp: Float, tuning: IslandTuning = IslandTuning.AUTO): Float {
        val camera = topCamera(screenWidth, cutouts, dp)
        val (top, h) = vertical(camera, dp, tuning)
        return reserveFor(camera, top + h, topInset, dp)
    }

    /**
     * 网页顶边（条带底）。0.3.1：有摄像头时只跟胶囊走（胶囊底 + 6dp（设计稿 39），且至少在孔底下方 2dp），
     * 不再被系统挖孔安全区（状态栏隐藏后通常 ≈ 状态栏高度）兜底抬高——否则改胶囊高度时网页顶边和条带纹丝不动。
     * 没识别到摄像头时仍取系统 inset 兜底，避免网页压到未知的挖孔。
     */
    fun reserveFor(camera: IslandRect?, pillBottom: Float, topInset: Float, dp: Float): Float =
        if (camera != null) maxOf(pillBottom + PAGE_GAP_DP * dp, camera.bottom + 2f * dp)
        else maxOf(pillBottom + PAGE_GAP_DP * dp, topInset)

    /**
     * @param parts 网址拆成的「域名 / 路径」（[IslandText.parts]）
     * @param measure 量一段文字的像素宽（与绘制同字号）
     * @param tuning 用户的精确位置微调（默认全自动）
     */
    fun compute(
        screenWidth: Float,
        topInset: Float,
        cutouts: List<IslandRect>,
        position: IslandPosition,
        parts: IslandText.Parts,
        measure: (String) -> Float,
        dp: Float,
        hostStrategy: IslandText.HostStrategy = IslandText.HOST_STRATEGY,
        tuning: IslandTuning = IslandTuning.AUTO,
    ): IslandGeometry {
        val camera = topCamera(screenWidth, cutouts, dp)
        val (top, h) = vertical(camera, dp, tuning)
        val bottom = top + h
        val reserve = reserveFor(camera, bottom, topInset, dp)
        val m = SIDE_MARGIN_DP * dp
        val edge = EDGE_DP * dp
        val pad = PAD_DP * dp
        val lock = LOCK_DP * dp
        val maxOuter = minOf(SINGLE_MAX_DP * dp, screenWidth - 2 * m)
        val ox = tuning.offsetX * dp
        val userGap = tuning.gap?.let { it * dp }
        val ideal = IslandText.fit(parts, screenWidth, measure, lock, hostStrategy)

        /**
         * 以 [cx] 为中心、正中留 [gap]。两侧可用外宽 [roomL] / [roomR]。
         * 空间够、文字不用比理想状态多截断时两半等宽；否则两半按各自空间算。
         */
        fun around(cx: Float, gap: Float, roomL: Float, roomR: Float): IslandGeometry {
            fun rect(lw: Float, rw: Float) = IslandRect(cx - gap / 2f - lw, top, cx + gap / 2f + rw, bottom)
            val minHalf = h * 1.5f
            val sym = minOf(roomL, roomR, (maxOuter - gap) / 2f)
            if (sym - 2 * pad - lock >= SIDE_TEXT_MIN_DP * dp) {
                val fit = IslandText.fit(parts, sym - 2 * pad, measure, lock, hostStrategy)
                val equalRooms = abs(roomL - roomR) < 1f * dp
                if (equalRooms || fit == ideal) {
                    val half = (fit.segmentWidth + 2 * pad).coerceIn(minOf(minHalf, sym), sym)
                    return IslandGeometry(rect(half, half), gap, reserve, fit, leftWidth = half)
                }
            }
            // 两半不等宽：各自按可用空间
            val cap = CAP_DP * dp
            val textMin = SIDE_TEXT_MIN_DP * dp
            val join = JOIN_DP * dp
            fun hostIn(space: Float): String {
                val host = if (hostStrategy == IslandText.HostStrategy.REGISTRABLE_DOMAIN && measure(parts.host) > space)
                    IslandText.registrableDomain(parts.host) else parts.host
                return IslandText.middleTruncate(host, space, measure)
            }
            val leftText = roomL - 2 * pad - lock
            val rightText = roomR - 2 * pad
            val needHost = measure(parts.host)
            // 域名放哪一半：优先放左边；左边放不下完整域名而右边放得下时，左半只做圆头、文字都放右边
            val hostLeft = when {
                leftText >= needHost -> true
                rightText - lock >= needHost -> false
                else -> leftText >= textMin && leftText >= rightText - lock
            }
            return if (hostLeft) {
                val host = hostIn(leftText)
                val lw = measure(host)
                if (rightText >= textMin && parts.rest.isNotEmpty()) {
                    val right = IslandText.middleTruncate(parts.rest, minOf(measure(parts.rest), IslandText.RIGHT_RATIO * lw, rightText), measure)
                    val l = lock + lw + 2 * pad
                    val r = (measure(right) + 2 * pad).coerceAtLeast(minOf(minHalf, roomR))
                    IslandGeometry(rect(l, r), gap, reserve, IslandText.Fit(host, right, lw, measure(right), lock), leftWidth = l)
                } else {
                    // 右侧太窄：右半只做圆头，路径接在域名后面
                    val rest = leftText - lw - join
                    val path = if (parts.rest.isNotEmpty() && rest >= textMin)
                        IslandText.middleTruncate(parts.rest, minOf(measure(parts.rest), IslandText.RIGHT_RATIO * lw, rest), measure) else ""
                    val label = if (path.isEmpty()) host else "$host $path"
                    val l = lock + measure(label) + 2 * pad
                    val r = minOf(cap, maxOf(roomR, 0f) + edge)
                    IslandGeometry(rect(l, r), gap, reserve, IslandText.Fit(host, path, lw, measure(path), lock), leftWidth = l,
                        leftLabel = label, rightLabel = "")
                }
            } else {
                // 左侧太窄（摄像头靠左边 / 左上角）：左半只做圆头，锁 + 域名 + 路径都在右半
                val space = roomR - 2 * pad - lock
                val host = hostIn(maxOf(space, 0f))
                val lw = measure(host)
                val rest = space - lw - join
                val path = if (parts.rest.isNotEmpty() && rest >= textMin)
                    IslandText.middleTruncate(parts.rest, minOf(measure(parts.rest), IslandText.RIGHT_RATIO * lw, rest), measure) else ""
                val label = if (path.isEmpty()) host else "$host $path"
                val l = minOf(cap, maxOf(roomL, 0f) + edge)
                val r = lock + measure(label) + 2 * pad
                IslandGeometry(rect(l, r), gap, reserve, IslandText.Fit(host, path, lw, measure(path), lock), leftWidth = l,
                    leftLabel = "", rightLabel = label, lockOnLeft = false)
            }
        }

        /** 把胶囊整体平移 [dx]，并保持在屏幕左右边距内。 */
        fun IslandGeometry.shift(dx: Float): IslandGeometry {
            val l = (main.left + dx).coerceIn(m / 2f, maxOf(m / 2f, screenWidth - m / 2f - main.width))
            return copy(main = main.copy(left = l, right = l + main.width))
        }

        /** 不以摄像头为中心的胶囊（偏左 / 偏右设置项；界面上已不提供）：[anchor] 给出左边位置，碰到摄像头就挪到旁边。 */
        fun free(anchor: (width: Float) -> Float): IslandGeometry {
            val gap = userGap ?: 0f
            val half = (maxOuter - gap) / 2f
            var g = around(screenWidth / 2f, gap, half, half)
            g = g.shift(anchor(g.main.width) - g.main.left)
            if (camera != null && camera.overlapsX(g.main.left, g.main.right) && gap < camera.width) {
                val rightRoom = screenWidth - m - (camera.right + 5 * dp)
                val leftRoom = camera.left - 5 * dp - m
                val room = maxOf(rightRoom, leftRoom)
                val fitted = if (g.main.width > room) around(0f, gap, (room - gap) / 2f, (room - gap) / 2f) else g
                val left = if (rightRoom >= leftRoom) camera.right + 5 * dp else camera.left - 5 * dp - fitted.main.width
                g = fitted.shift(left - fitted.main.left)
            }
            return g.shift(ox)
        }

        return when (position) {
            IslandPosition.FOLLOW_CAMERA -> {
                // 有挖孔（不论在哪）：胶囊按挖孔中心定位、包住摄像头；无挖孔：屏幕居中
                val cx = (camera?.centerX ?: (screenWidth / 2f)) + ox
                val gap = userGap ?: autoGap(screenWidth, cutouts, dp)
                val lim = if (camera != null) edge else m
                around(cx, gap, cx - gap / 2f - lim, screenWidth - lim - cx - gap / 2f)
            }
            IslandPosition.LEFT -> free { m }
            IslandPosition.RIGHT -> free { screenWidth - m - it }
        }
    }
}

/** 灵动工具栏上的手势结果。 */
enum class IslandGesture { NONE, BACK, FORWARD, REFRESH }

/**
 * 手势判定（0.3.1，零 11-26 反馈 + 安卓设计新稿，取代稿 28 的「下拉展开」）：
 * 点胶囊 = 展开（唯一的展开方式）；胶囊上右滑 = 后退，左滑 = 前进；
 * 下拉 = 刷新（竖直位移 ≥72dp 且夹角 < 30°），起手点在系统状态栏下拉区时交给系统、不响应；
 * 胶囊下方 0–44dp 的把手区同样可以下拉刷新（仅网页已在顶部时；不在顶部时整次交给网页滚动），横滑 / 上滑 / 点按不触发，照常交给网页。
 */
object IslandGestures {
    /** 胶囊上左右滑的阈值（0.3.5 设计稿 41：24dp，夹角 < 30°）。 */
    const val THRESHOLD_DP = 24f
    /** 竖直下拉 ≥72dp 即刷新（0.3.1 安卓设计新稿是 16dp；0.3.20 与把手区统一成 72dp——
     * 16dp 太灵敏，滑动时手指落在胶囊上轻微下滑就误刷新）。 */
    const val PULL_DP = 72f
    /** 设计稿 28：下拉方向与竖直方向夹角 < 30° 才算下拉（tan 30° ≈ 0.577）。 */
    const val PULL_MAX_TAN = 0.5774f
    /** 设计稿 28：屏幕顶部 0–24dp（或状态栏原高度，取大者）是系统下拉区，从这里起手的下拉一律交给系统。 */
    const val SYSTEM_ZONE_DP = 24f
    /** 胶囊下方 0–44dp 是下拉刷新区（有 40×4dp 小把手提示）。 */
    const val HANDLE_ZONE_DP = 44f
    const val HANDLE_W_DP = 40f
    const val HANDLE_H_DP = 4f
    /** 把手在胶囊底边下方的距离。 */
    const val HANDLE_GAP_DP = 5f
    /** 判定为「横滑 / 上滑」从而放弃的最小移动量。 */
    const val REJECT_SLOP_DP = 8f

    /** 是否竖直下拉（≥ [PULL_DP]、夹角 < 30°）。 */
    fun isPull(dx: Float, dy: Float, dp: Float): Boolean =
        dy >= PULL_DP * dp && abs(dx) <= dy * PULL_MAX_TAN

    /**
     * 胶囊本体上的手势：横向超过 [thresholdPx] = 后退 / 前进；竖直下拉（[isPull]）= 刷新，
     * 但起手点在系统下拉区（[pullAllowed] = false）时不响应下拉，交给系统。
     */
    /** 左右滑与水平方向夹角 < 30°（tan 30° ≈ 0.577）。 */
    fun isHorizontalSwipe(dx: Float, dy: Float, thresholdPx: Float): Boolean =
        abs(dx) >= thresholdPx && abs(dy) <= abs(dx) * PULL_MAX_TAN

    fun classify(dx: Float, dy: Float, thresholdPx: Float, pullAllowed: Boolean = true, dp: Float = thresholdPx / THRESHOLD_DP): IslandGesture = when {
        isHorizontalSwipe(dx, dy, thresholdPx) -> if (dx > 0f) IslandGesture.BACK else IslandGesture.FORWARD
        pullAllowed && isPull(dx, dy, dp) -> IslandGesture.REFRESH
        else -> IslandGesture.NONE
    }

    /** 0.3.5：把判定结果映射到可自定义的手势槽。 */
    fun kind(dx: Float, dy: Float, thresholdPx: Float, pullAllowed: Boolean = true, dp: Float = thresholdPx / THRESHOLD_DP): com.seleneling.browser.settings.CapsuleGesture? =
        when (classify(dx, dy, thresholdPx, pullAllowed, dp)) {
            IslandGesture.BACK -> com.seleneling.browser.settings.CapsuleGesture.RIGHT
            IslandGesture.FORWARD -> com.seleneling.browser.settings.CapsuleGesture.LEFT
            IslandGesture.REFRESH -> com.seleneling.browser.settings.CapsuleGesture.DOWN
            IslandGesture.NONE -> null
        }

    /** 胶囊触控区：比胶囊左右各宽 [HIT_SIDE_DP]，不向下延伸（下方由把手区处理，不挡网页点按）。 */
    const val HIT_SIDE_DP = 4f

    fun hitRect(pill: IslandRect, dp: Float): IslandRect =
        IslandRect(pill.left - HIT_SIDE_DP * dp, pill.top, pill.right + HIT_SIDE_DP * dp, pill.bottom)

    /** 系统下拉区底边（窗口 y，像素）：max(24dp, 状态栏原高度)。 */
    fun systemZoneBottom(statusBarPx: Float, dp: Float): Float = maxOf(SYSTEM_ZONE_DP * dp, statusBarPx)

    /** 下拉是否允许：起手点（窗口 y）在系统下拉区里时不允许。 */
    fun pullAllowedFrom(startY: Float, systemZoneBottomPx: Float): Boolean = startY >= systemZoneBottomPx

    /** 把手区（窗口坐标）：胶囊正下方 0–44dp，宽同胶囊触控区。整块在系统下拉区以下才有意义，上沿取两者较低者。 */
    fun handleZone(pill: IslandRect, dp: Float, systemZoneBottomPx: Float = 0f): IslandRect {
        val top = maxOf(pill.bottom, systemZoneBottomPx)
        return IslandRect(pill.left - HIT_SIDE_DP * dp, top, pill.right + HIT_SIDE_DP * dp, pill.bottom + HANDLE_ZONE_DP * dp)
    }

    /** 把手小横条（窗口坐标）。 */
    fun handleBar(pill: IslandRect, dp: Float): IslandRect {
        val top = pill.bottom + HANDLE_GAP_DP * dp
        return IslandRect(pill.centerX - HANDLE_W_DP * dp / 2f, top, pill.centerX + HANDLE_W_DP * dp / 2f, top + HANDLE_H_DP * dp)
    }

    /**
     * 把手区里一次触摸的进展：[HandlePull.TRIGGER] = 刷新（并取消网页那边的这次触摸）；
     * [HandlePull.REJECT] = 横滑 / 上滑，交还网页，本次不再判断；[HandlePull.PENDING] = 还不确定，网页照常收到事件。
     */
    /** 0.3.13：网页区把手下拉刷新门槛（72dp，避免浏览页面时轻微下拉就误刷新）。 */
    const val HANDLE_PULL_TRIGGER_DP = 72f

    fun handlePull(dx: Float, dy: Float, dp: Float): HandlePull = when {
        dy >= HANDLE_PULL_TRIGGER_DP * dp && abs(dx) <= dy * PULL_MAX_TAN -> HandlePull.TRIGGER
        dy <= -REJECT_SLOP_DP * dp -> HandlePull.REJECT
        abs(dx) >= REJECT_SLOP_DP * dp && abs(dx) > maxOf(dy, 0f) * PULL_MAX_TAN -> HandlePull.REJECT
        else -> HandlePull.PENDING
    }

    /** 拖动时胶囊跟手的位移（阻尼 0.3，最多 [maxPx]；不往上走）。 */
    fun feedback(dx: Float, dy: Float, maxPx: Float): Pair<Float, Float> =
        (dx * 0.3f).coerceIn(-maxPx, maxPx) to (dy * 0.3f).coerceIn(0f, maxPx * 0.75f)
}

enum class HandlePull { PENDING, TRIGGER, REJECT }
