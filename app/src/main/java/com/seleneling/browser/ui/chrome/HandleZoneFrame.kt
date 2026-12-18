package com.seleneling.browser.ui.chrome

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.FrameLayout
import kotlin.math.abs

/**
 * 网页容器（包住当前标签的 WebView）。灵动工具栏收起时，胶囊正下方 0–44dp 是「下拉刷新区」。
 *
 * 0.3.13 优化（解决浏览途中误刷新与滑动误点击）：
 * - 提高下拉刷新门槛至 [IslandGestures.HANDLE_PULL_TRIGGER_DP]（72dp），并改为松手（ACTION_UP）且仍达门槛才触发，
 *   拖回去则自动取消，不再在滑动中途直接刷新；
 * - 严格检查 [canPull]（须位于根 WebView 及内嵌滚动容器顶部）与系统 touchSlop；
 * - 仅在确定进入下拉刷新锁定后才向 WebView 发送一次 ACTION_CANCEL，绝不半途丢弃事件导致网页误判点击。
 * 0.3.15：[canPull] 只能用本次触点已收到的 JS 报告（见 HitBridge.atTopForPull），未收到报告时
 * [pullReady] 为 false，ACTION_MOVE 不判断、不取消，等下一帧——否则内嵌滚动容器里的滑动、
 * iframe 里的触摸会在 JS 报告到达前就用复位默认值把刷新锁死，松手即误刷新。
 */
class HandleZoneFrame(context: Context) : FrameLayout(context) {
    /** 把手区（窗口坐标，像素）；null = 当前没有灵动胶囊（展开中 / 非灵动模式）。 */
    var zone: IslandRect? = null
    var onPull: () -> Unit = {}
    /** 起手与松手时询问：网页（含内嵌滚动容器）已滚到顶部才允许下拉刷新。 */
    var canPull: () -> Boolean = { true }
    /**
     * 0.3.15：本次触点的 JS 滚动位置报告是否已到达（见 HitBridge.pullVerdictReady）。
     * 未到达时 ACTION_MOVE 不判断、不取消，只把事件交给网页，等下一帧再算——否则内嵌滚动容器里的滑动、
     * iframe 里的触摸会在 JS 报告到达前就用复位默认值把刷新锁死，松手即误刷新。
     * 默认 true，兼容不设此回调的调用方（此时 [canPull] 自己负责）。
     */
    var pullReady: () -> Boolean = { true }
    /** 0.3.13：ACTION_DOWN 时的同步顶部检查（不读上一击残留的异步 JS 标志）；默认复用 [canPull]。 */
    var canPullOnDown: (() -> Boolean)? = null

    private val loc = IntArray(2)
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private var tracking = false
    private var pullLocked = false
    private var armed = false
    private var startX = 0f
    private var startY = 0f

    @SuppressLint("ClickableViewAccessibility")
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pullLocked = false
                armed = false
                getLocationInWindow(loc)
                val wx = loc[0] + ev.x
                val wy = loc[1] + ev.y
                val z = zone
                val downCheck = canPullOnDown ?: canPull
                tracking = z != null && wx >= z.left && wx <= z.right && wy >= z.top && wy <= z.bottom && downCheck()
                startX = ev.x
                startY = ev.y
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                val wasLocked = pullLocked
                tracking = false
                armed = false
                pullLocked = false
                // 下拉刷新曾向网页发送 CANCEL。第二指到来时恢复首指 DOWN，随后把原始
                // POINTER_DOWN/MOVE/UP 原样交回网页，不能继续吞掉整段双指缩放。
                if (wasLocked) {
                    val first = if (ev.actionIndex == 0) 1 else 0
                    val properties = MotionEvent.PointerProperties().also { ev.getPointerProperties(first, it) }
                    val coords = MotionEvent.PointerCoords().also { ev.getPointerCoords(first, it) }
                    val down = MotionEvent.obtain(
                        ev.downTime, ev.eventTime, MotionEvent.ACTION_DOWN, 1,
                        arrayOf(properties), arrayOf(coords), ev.metaState, ev.buttonState,
                        ev.xPrecision, ev.yPrecision, ev.deviceId, ev.edgeFlags, ev.source, ev.flags,
                    )
                    super.dispatchTouchEvent(down)
                    down.recycle()
                }
            }
            MotionEvent.ACTION_MOVE -> if (tracking) {
                val dx = ev.x - startX
                val dy = ev.y - startY
                val dp = resources.displayMetrics.density
                if (!pullReady()) {
                    // JS 尚未报告本次触点的滚动位置：不判断、不取消，等下一帧再算；事件照常交给网页
                } else if (!canPull()) {
                    tracking = false
                    armed = false
                } else {
                    when (IslandGestures.handlePull(dx, dy, dp)) {
                        HandlePull.TRIGGER -> {
                            if (!pullLocked) {
                                pullLocked = true
                                val cancel = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                                super.dispatchTouchEvent(cancel)
                                cancel.recycle()
                            }
                            armed = true
                            return true
                        }
                        HandlePull.REJECT -> {
                            tracking = false
                            armed = false
                        }
                        HandlePull.PENDING -> {
                            if (pullLocked) {
                                armed = dy >= IslandGestures.HANDLE_PULL_TRIGGER_DP * dp &&
                                    abs(dx) <= dy * IslandGestures.PULL_MAX_TAN
                                return true
                            }
                            if (abs(dx) > touchSlop && abs(dx) > abs(dy)) {
                                tracking = false
                            }
                        }
                    }
                }
            }
            MotionEvent.ACTION_UP -> {
                // 0.3.21：松手时净位移向上（手指最终落点在起手点上方）绝不触发刷新——
                // 快速甩动时 MOVE 事件可能被合并，armed 还停留在上一次下拉的位置，
                // 只靠 armed 会把「先下拉再甩回上方」的松手误判成刷新。
                val netDy = ev.y - startY
                val fire = pullLocked && armed && netDy >= 0f && canPull()
                val wasLocked = pullLocked
                tracking = false
                pullLocked = false
                armed = false
                if (wasLocked) {
                    if (fire) onPull()
                    return true
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                val wasLocked = pullLocked
                tracking = false
                pullLocked = false
                armed = false
                if (wasLocked) return true
            }
        }
        if (pullLocked) return true
        return super.dispatchTouchEvent(ev)
    }
}
