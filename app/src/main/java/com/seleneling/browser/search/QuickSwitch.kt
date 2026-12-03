package com.seleneling.browser.search

import kotlin.math.roundToInt

import com.seleneling.browser.settings.SearchEngine
import java.util.ArrayDeque

/**
 * 灵动工具栏快捷切换引擎的格子模型与选择逻辑（设计稿 48 / 48b）。
 *
 * 1 格 = 48dp，2 格 = 102dp（含 6dp 间距）。每侧最多 3 格。
 * 引擎名宽 + 左右各 8dp 放得下 1 格就占 1 格（谷歌、必应、360），否则 2 格（DuckDuckGo）。
 * 左侧按顺序先排满再换右侧，一个引擎不跨摄像头。存储列表里当前默认引擎固定勾选并排第一个；
 * 工具栏条带不显示当前引擎，空位按目录顺序自动补齐（见 [displayList]）。
 */
object QuickSwitch {
    const val SLOT_DP = 48
    const val GAP_DP = 6
    const val TWO_SLOT_DP = 102 // 48 + 6 + 48
    const val CHIP_HEIGHT_DP = 28
    const val SIDE_PADDING_DP = 8
    const val FONT_SP = 12.5f
    const val SLOTS_PER_SIDE = 3
    const val TOTAL_SLOTS = 6
    /** 无挖孔时，左右分界处留白。 */
    const val CENTER_GAP_DP = 12
    /** 挖孔左右各留的最小空隙（dp）。排除区宽度 = 实测挖孔宽 + 两侧各此值。 */
    const val CUTOUT_MARGIN_DP = 5
    /** 灵动工具栏水平内边距（与展开态一致），算两侧格数时用带宽而非整屏。 */
    const val BAND_INSET_DP = 8
    const val LABEL = "快捷切换引擎"
    const val USED_FORMAT = "已用 %d / %d 格"
    const val DRAG_HINT = "拖动 ≡ 调整顺序"
    const val DEFAULT_TAG = "当前默认"
    const val SHORT_N = "%d 格"
    const val SHORTFALL = "还差 %d 格"

    val CATALOG: List<SearchEngine> = SearchEngine.entries.filter { it.quickSwitchable }

    /**
     * 默认引擎之后优先按谷歌、必应、DuckDuckGo、搜狗、百度填格，再按目录补足空位；
     * 默认引擎自身不占格，最多可配置六格其它引擎。
     */
    val FILL_AFTER_DEFAULT: List<SearchEngine> = listOf(
        SearchEngine.GOOGLE, SearchEngine.BING,
        SearchEngine.DUCKDUCKGO, SearchEngine.SOGOU, SearchEngine.BAIDU,
    )

    /**
     * 仅供单元测试与截图使用的固定样例（默认百度时的列表：百度、谷歌、必应 | DuckDuckGo、搜狗）。
     * 运行时的缺省列表一律走 [defaultListFor]（默认引擎为必应），不要在生产代码里引用它。
     */
    val FACTORY: List<SearchEngine> = listOf(
        SearchEngine.BAIDU, SearchEngine.GOOGLE, SearchEngine.BING,
        SearchEngine.DUCKDUCKGO, SearchEngine.SOGOU,
    )

    /** ASCII / 数字近似宽度（相对 1em）；选 0.62 使 Brave / Yahoo 按设计占 2 格。 */
    const val LATIN_EM = 0.62f

    fun slotCost(engine: SearchEngine): Int = slotCost(engine.label)

    fun slotCost(label: String): Int {
        val textDp = textWidthEm(label) * FONT_SP
        return if (textDp + SIDE_PADDING_DP * 2f <= SLOT_DP + 0.01f) 1 else 2
    }

    fun chipWidthDp(cost: Int): Int = if (cost >= 2) TWO_SLOT_DP else SLOT_DP

    fun textWidthEm(text: String): Float {
        var w = 0f
        for (ch in text) {
            w += when {
                ch == ' ' || ch == '\u00A0' -> 0.33f
                ch.code in 0x0021..0x007E -> LATIN_EM
                else -> 1f // CJK / 全角 / 其它宽字
            }
        }
        return w
    }

    fun serialize(list: List<SearchEngine>, defaultEngine: SearchEngine): String =
        sanitize(list, defaultEngine).joinToString(",") { it.name }

    /**
     * [stored] = null 表示旧版没有该键，按当前默认引擎迁移；
     * 空字符串表示用户清空了列表（仍会强制纳入默认引擎）。
     */
    fun migrate(stored: String?, defaultEngine: SearchEngine): List<SearchEngine> {
        if (stored == null) return defaultListFor(defaultEngine)
        val parsed = stored.split(',').mapNotNull { raw ->
            val name = raw.trim()
            if (name.isEmpty()) null else SearchEngine.entries.firstOrNull { it.name == name }
        }
        return sanitize(parsed, defaultEngine)
    }

    fun defaultListFor(
        defaultEngine: SearchEngine,
        sides: SideSlots = SideSlots(SLOTS_PER_SIDE, SLOTS_PER_SIDE),
    ): List<SearchEngine> {
        val seed = buildList {
            if (defaultEngine.quickSwitchable) add(defaultEngine)
            FILL_AFTER_DEFAULT.forEach { if (it != defaultEngine) add(it) }
            CATALOG.forEach { if (it != defaultEngine && it !in this) add(it) }
        }
        val placed = mutableListOf<SearchEngine>()
        for (e in seed) {
            if (e in place(placed + e, defaultEngine, sides, freeDefault = true).fitted) placed += e
        }
        return placed
    }

    /** 新默认置顶；超出 [TOTAL_SLOTS] 的从末尾去掉。 */
    fun promoteDefault(list: List<SearchEngine>, defaultEngine: SearchEngine): List<SearchEngine> {
        val rest = list.filter { it != defaultEngine && it.quickSwitchable }
        val seed = if (defaultEngine.quickSwitchable) listOf(defaultEngine) + rest else rest
        return fitFromFront(seed, defaultEngine = defaultEngine)
    }

    fun sanitize(list: List<SearchEngine>, defaultEngine: SearchEngine): List<SearchEngine> {
        val unique = linkedSetOf<SearchEngine>()
        if (defaultEngine.quickSwitchable) unique += defaultEngine
        list.filter { it.quickSwitchable }.forEach { unique += it }
        return fitFromFront(unique.toList(), defaultEngine = defaultEngine)
    }

    fun fitFromFront(
        list: List<SearchEngine>,
        total: Int = TOTAL_SLOTS,
        defaultEngine: SearchEngine? = list.firstOrNull(),
    ): List<SearchEngine> {
        val out = mutableListOf<SearchEngine>()
        var used = 0
        for (e in list) {
            if (e == defaultEngine) { out += e; continue }
            val c = slotCost(e)
            if (used + c > total) continue
            out += e
            used += c
        }
        return out
    }

    data class SideSlots(val left: Int, val right: Int) {
        val total: Int get() = left + right
    }

    /** 挖孔排除区宽度（dp）= 实测挖孔宽 + 两侧各 [CUTOUT_MARGIN_DP]。 */
    fun exclusionWidthDp(cutoutWidthDp: Float): Float =
        cutoutWidthDp.coerceAtLeast(0f) + CUTOUT_MARGIN_DP * 2f

    /**
     * 根据挖孔计算每侧可排格数（最多 3）。
     * [cutoutCenterXDp] 为 null 时以正中为界，左右各 3 格，中间留 [CENTER_GAP_DP]（不受挖孔余量影响）。
     * 有挖孔时排除区为 [exclusionWidthDp]，可用宽度不够则该侧少排，不压缩芯片。
     */
    fun sideSlots(
        screenWidthDp: Float,
        cutoutCenterXDp: Float?,
        cutoutWidthDp: Float = 0f,
    ): SideSlots {
        if (cutoutCenterXDp == null) return SideSlots(SLOTS_PER_SIDE, SLOTS_PER_SIDE)
        val mid = cutoutCenterXDp
        val halfGap = exclusionWidthDp(cutoutWidthDp) / 2f
        val leftW = (mid - halfGap).coerceAtLeast(0f)
        val rightW = (screenWidthDp - mid - halfGap).coerceAtLeast(0f)
        return SideSlots(slotsFitting(leftW), slotsFitting(rightW))
    }

    /** 设置预览在无真实挖孔时画的示意摄像头直径（dp）。排除区仍是直径 + 两侧各 [CUTOUT_MARGIN_DP]。 */
    const val PREVIEW_MOCK_CAMERA_DP = 12

    /**
     * 预览与真工具栏共用的挖孔窗口坐标。
     * 有真实挖孔就用它；没有时，预览仍要画示意摄像头，则在窗口正中放一个 [PREVIEW_MOCK_CAMERA_DP] 宽的矩形，
     * 让容量和绘制都走「挖孔宽 + 两侧各 5dp」。真工具栏无挖孔时不要调用此函数（应传 null，走 12dp 中缝）。
     */
    fun previewCutoutInWindow(
        windowWidthPx: Float,
        density: Float,
        cutoutLeftPx: Float?,
        cutoutRightPx: Float?,
        mockCameraDp: Float = PREVIEW_MOCK_CAMERA_DP.toFloat(),
    ): Pair<Float, Float> {
        if (cutoutLeftPx != null && cutoutRightPx != null) return cutoutLeftPx to cutoutRightPx
        val w = mockCameraDp * density
        val mid = windowWidthPx / 2f
        return (mid - w / 2f) to (mid + w / 2f)
    }

    /**
     * 芯片在带内的摆放：无挖孔时左右芯片之间留 [CENTER_GAP_DP]；
     * 有挖孔时排除区 = [exclusionWidthDp]，左芯片右缘贴排除区左缘、右芯片左缘贴排除区右缘，
     * 因此芯片与摄像头边缘的间隙就是 [CUTOUT_MARGIN_DP]。
     */
    data class BandPlacement(
        val leftChipRightDp: Float,
        val rightChipLeftDp: Float,
        val cameraLeftDp: Float?,
        val cameraRightDp: Float?,
        val centerGapDp: Float,
        val leftCameraGapDp: Float?,
        val rightCameraGapDp: Float?,
    )

    fun bandPlacement(
        layout: Layout,
        bandWidthDp: Float,
        cutoutCenterXDp: Float?,
        cutoutWidthDp: Float = 0f,
    ): BandPlacement {
        val mid = cutoutCenterXDp ?: (bandWidthDp / 2f)
        val half = if (cutoutCenterXDp == null) CENTER_GAP_DP / 2f else exclusionWidthDp(cutoutWidthDp) / 2f
        val leftEdge = (mid - half).coerceAtLeast(0f)
        val rightStart = (mid + half).coerceAtMost(bandWidthDp)
        fun width(chips: List<Chip>) = chips.sumOf { it.widthDp.toDouble() }.toFloat() +
            GAP_DP * (chips.size - 1).coerceAtLeast(0)
        // 左侧右对齐到排除区，右侧从排除区右边起排
        val leftChipRight = leftEdge
        val rightChipLeft = rightStart
        val camL = cutoutCenterXDp?.let { it - cutoutWidthDp / 2f }
        val camR = cutoutCenterXDp?.let { it + cutoutWidthDp / 2f }
        return BandPlacement(
            leftChipRightDp = leftChipRight,
            rightChipLeftDp = rightChipLeft,
            cameraLeftDp = camL,
            cameraRightDp = camR,
            centerGapDp = rightStart - leftEdge,
            leftCameraGapDp = camL?.let { it - leftChipRight },
            rightCameraGapDp = camR?.let { rightChipLeft - it },
        )
    }

    /** 芯片带几何：带宽 = 窗口宽 − 两侧 [BAND_INSET_DP]；挖孔中心相对带左缘，无挖孔为 null（中间留 [CENTER_GAP_DP]）。 */
    data class BandGeometry(val widthPx: Float, val centerPx: Float?, val cutoutWidthPx: Float)

    /** 真工具栏与设置预览共用：全部由真实窗口宽与真实挖孔矩形算出。 */
    fun bandGeometry(
        windowWidthPx: Float,
        density: Float,
        cutoutLeftPx: Float?,
        cutoutRightPx: Float?,
        bandInsetDp: Float = BAND_INSET_DP.toFloat(),
    ): BandGeometry {
        val insetPx = bandInsetDp * density
        val width = (windowWidthPx - insetPx * 2f).coerceAtLeast(0f)
        if (cutoutLeftPx == null || cutoutRightPx == null) return BandGeometry(width, null, 0f)
        return BandGeometry(width, (cutoutLeftPx + cutoutRightPx) / 2f - insetPx, (cutoutRightPx - cutoutLeftPx).coerceAtLeast(0f))
    }

    /**
     * 按窗口像素与工具栏带宽计算两侧格数。
     * 挖孔为窗口坐标；带宽 = 窗口宽 − 两侧 [bandInsetDp]（默认 [BAND_INSET_DP]）。
     */
    fun sideSlotsFromWindow(
        windowWidthPx: Float,
        density: Float,
        cutoutLeftPx: Float?,
        cutoutRightPx: Float?,
        bandInsetDp: Float = BAND_INSET_DP.toFloat(),
    ): SideSlots {
        if (density <= 0f || windowWidthPx <= 0f) return SideSlots(SLOTS_PER_SIDE, SLOTS_PER_SIDE)
        val insetPx = bandInsetDp * density
        val bandWidthDp = (windowWidthPx - insetPx * 2f).coerceAtLeast(0f) / density
        if (cutoutLeftPx == null || cutoutRightPx == null) return sideSlots(bandWidthDp, null)
        val centerInBandDp = ((cutoutLeftPx + cutoutRightPx) / 2f - insetPx) / density
        val widthDp = (cutoutRightPx - cutoutLeftPx).coerceAtLeast(0f) / density
        return sideSlots(bandWidthDp, centerInBandDp, widthDp)
    }

    fun slotsFitting(widthDp: Float): Int {
        // 3 格 = 48*3 + 6*2 = 156
        val three = SLOT_DP * 3 + GAP_DP * 2
        val two = TWO_SLOT_DP
        return when {
            widthDp >= three - 0.5f -> 3
            widthDp >= two - 0.5f -> 2
            widthDp >= SLOT_DP - 0.5f -> 1
            else -> 0
        }.coerceAtMost(SLOTS_PER_SIDE)
    }

    data class Chip(val engine: SearchEngine, val cost: Int, val isCurrent: Boolean) {
        val widthDp: Int get() = chipWidthDp(cost)
        val label: String get() = engine.label
    }

    data class Layout(
        val left: List<Chip>,
        val right: List<Chip>,
        val used: Int,
        val total: Int,
        val remaining: Int,
        val current: SearchEngine,
    ) {
        val fitted: List<SearchEngine> get() = left.map { it.engine } + right.map { it.engine }
    }

    /**
     * 快捷切换：把 [target] 与当前引擎互换，并把 [target] 变成新默认。
     * 存储列表里当前引擎恒在第一位，所以互换就是下标 0 与 [target] 所在下标对调，
     * 其余顺序不变；例如 [必应, 谷歌, DuckDuckGo, 搜狗] 点 DuckDuckGo 后变成
     * [DuckDuckGo, 谷歌, 必应, 搜狗]。
     * [target] 不在列表里时退化为置顶（与 [promoteDefault] 一致）；
     * 当前引擎是自定义（不进快捷切换、存表里没有它）时只改默认、不互换。
     */
    fun switchTo(
        list: List<SearchEngine>,
        current: SearchEngine,
        target: SearchEngine,
    ): List<SearchEngine> {
        if (!target.quickSwitchable) return sanitize(list, current)
        if (target == current) return sanitize(list, current)
        if (!current.quickSwitchable) return promoteDefault(list, target)
        val packed = sanitize(list, current)
        val idx = packed.indexOf(target)
        if (idx < 0) return promoteDefault(packed, target)
        if (idx == 0) return packed
        val swapped = packed.toMutableList()
        swapped[0] = target
        swapped[idx] = current
        return fitFromFront(swapped, defaultEngine = target)
    }

    /**
     * 工具栏条带实际显示的列表：先滤掉当前引擎，再按目录顺序（[CATALOG]，
     * 即枚举声明顺序）逐个试放补齐空位，跳过当前引擎和已在列表里的，
     * 放不下的跳过（与 [fitFromFront] / [place] 的贪心一致）。
     * 补的是显示，不是存储：补进来的引擎不会写入存储列表。
     */
    fun displayList(
        list: List<SearchEngine>,
        current: SearchEngine,
        sides: SideSlots = SideSlots(SLOTS_PER_SIDE, SLOTS_PER_SIDE),
    ): List<SearchEngine> {
        val shown = sanitize(list, current).filter { it != current }.toMutableList()
        for (candidate in CATALOG) {
            if (candidate == current || candidate in shown) continue
            if (candidate in place(shown + candidate, current, sides).fitted) shown += candidate
        }
        return shown
    }

    /** 不补空位的原始摆放：默认引擎免费，其它引擎按实际格数核算。 */
    private fun place(
        chosen: List<SearchEngine>,
        current: SearchEngine,
        sides: SideSlots = SideSlots(SLOTS_PER_SIDE, SLOTS_PER_SIDE),
        freeDefault: Boolean = false,
    ): Layout {
        val left = mutableListOf<Chip>()
        val right = mutableListOf<Chip>()
        var leftUsed = 0
        var rightUsed = 0
        for (e in chosen.filter { it.quickSwitchable }) {
            if (freeDefault && e == current) {
                left += Chip(e, 0, true)
                continue
            }
            val cost = slotCost(e)
            val chip = Chip(e, cost, e == current)
            when {
                leftUsed + cost <= sides.left -> { left += chip; leftUsed += cost }
                rightUsed + cost <= sides.right -> { right += chip; rightUsed += cost }
                else -> Unit
            }
        }
        val used = leftUsed + rightUsed
        val total = sides.total
        return Layout(left, right, used, total, (total - used).coerceAtLeast(0), current)
    }

    /**
     * 工具栏条带布局：不显示当前引擎，空位按目录顺序自动补齐（见 [displayList]）。
     * 左侧先排满再换右侧；放不下的引擎跳过（不截断名字、不跨摄像头）。
     * 因此条带里永远没有 isCurrent 的芯片；[Chip.isCurrent] 的高亮分支保留，
     * 供仍直接画存储列表的地方使用。
     */
    fun layout(
        chosen: List<SearchEngine>,
        current: SearchEngine,
        sides: SideSlots = SideSlots(SLOTS_PER_SIDE, SLOTS_PER_SIDE),
    ): Layout = place(displayList(chosen, current, sides), current, sides, freeDefault = true)

    data class Option(
        val engine: SearchEngine,
        val cost: Int,
        val selected: Boolean,
        val enabled: Boolean,
        val isDefault: Boolean,
        val detail: String,
        val shortfall: Int = 0,
    )

    data class Editor(
        val selected: List<SearchEngine>,
        val used: Int,
        val total: Int,
        val remaining: Int,
        val options: List<Option>,
        val layout: Layout,
    )

    /**
     * 设置页选择模型：已用格子、每个未选引擎若加入还差几格、默认引擎不可取消。
     * 「还差 N 格」的 N 是该引擎的占格（一侧连续空位不够时不能拆到两侧）。
     */
    fun editor(
        selected: List<SearchEngine>,
        defaultEngine: SearchEngine,
        sides: SideSlots = SideSlots(SLOTS_PER_SIDE, SLOTS_PER_SIDE),
    ): Editor {
        val packed = sanitize(selected, defaultEngine)
        // 默认引擎保持选中但不占格；只有显式选择的其它引擎计入容量。
        val storedLay = place(packed, defaultEngine, sides, freeDefault = true)
        // 预览条是工具栏同款：不显示当前引擎、空位自动补齐。
        val lay = layout(packed, defaultEngine, sides)
        val fittedSet = storedLay.fitted.toSet()
        val list = packed.filter { it in fittedSet }
        val remainingBySide = remainingSides(list, sides, defaultEngine)
        val options = buildList {
            // 已选（用户顺序，默认已在第一）
            for (e in list) {
                val cost = slotCost(e)
                val isDef = e == defaultEngine && defaultEngine.quickSwitchable
                add(Option(
                    engine = e, cost = if (isDef) 0 else cost, selected = true,
                    enabled = !isDef, isDefault = isDef,
                    detail = if (isDef) "免费 · $DEFAULT_TAG" else "$cost 格",
                ))
            }
            // 未选：按目录顺序
            for (e in CATALOG) {
                if (e in list) continue
                val cost = slotCost(e)
                val can = cost <= remainingBySide.first || cost <= remainingBySide.second
                val short = if (can) 0 else cost
                add(Option(
                    engine = e, cost = cost, selected = false,
                    enabled = can, isDefault = false,
                    detail = if (can) "$cost 格" else "还差 $cost 格",
                    shortfall = short,
                ))
            }
        }
        return Editor(list, storedLay.used, storedLay.total, storedLay.remaining, options, lay)
    }

    /** 当前左右两侧分别还剩几格（按存储列表算，不含条带补位）。 */
    fun remainingSides(
        selected: List<SearchEngine>,
        sides: SideSlots,
        defaultEngine: SearchEngine = selected.firstOrNull() ?: SearchEngine.FALLBACK,
    ): Pair<Int, Int> {
        val lay = place(selected, defaultEngine, sides, freeDefault = true)
        val leftUsed = lay.left.sumOf { it.cost }
        val rightUsed = lay.right.sumOf { it.cost }
        return (sides.left - leftUsed).coerceAtLeast(0) to (sides.right - rightUsed).coerceAtLeast(0)
    }

    fun toggle(selected: List<SearchEngine>, engine: SearchEngine, defaultEngine: SearchEngine, sides: SideSlots = SideSlots(SLOTS_PER_SIDE, SLOTS_PER_SIDE)): List<SearchEngine> {
        if (engine == defaultEngine && defaultEngine.quickSwitchable) return sanitize(selected, defaultEngine)
        if (!engine.quickSwitchable) return sanitize(selected, defaultEngine)
        val cur = sanitize(selected, defaultEngine)
        return if (engine in cur) {
            sanitize(cur.filter { it != engine }, defaultEngine)
        } else {
            val next = cur + engine
            val ed = editor(next, defaultEngine, sides)
            if (engine in ed.selected) ed.selected else cur
        }
    }

    /**
     * 跟手拖动时，根据纵向位移算出应落到的可拖动下标。
     * [from] 是拖动开始时在可拖动子列表（不含默认引擎）中的下标；位移以行为单位四舍五入，并夹在 [0, count)。
     */
    fun dragDestination(from: Int, offsetPx: Float, rowHeightPx: Float, count: Int): Int {
        if (count <= 0) return 0
        val start = from.coerceIn(0, count - 1)
        if (rowHeightPx <= 0f) return start
        return (start + (offsetPx / rowHeightPx).roundToInt()).coerceIn(0, count - 1)
    }

    /** 已选列表里可跟手拖动的引擎（默认引擎始终第一、不在此列）。 */
    fun draggable(selected: List<SearchEngine>, defaultEngine: SearchEngine): List<SearchEngine> {
        val list = sanitize(selected, defaultEngine)
        return if (defaultEngine.quickSwitchable && list.firstOrNull() == defaultEngine) list.drop(1) else list
    }

    /**
     * 已选（不含默认引擎）拖动排序；[from]/[to] 是「可见」可拖动子列表中的下标。
     * 格子不够而未显示的引擎仍留在存储列表里，不能用可见下标直接改整表，否则会拖错项。
     * 隐藏项保持原来的相对位置，可见项在它们周围重排。
     */
    fun reorder(
        selected: List<SearchEngine>,
        defaultEngine: SearchEngine,
        from: Int,
        to: Int,
        sides: SideSlots = SideSlots(SLOTS_PER_SIDE, SLOTS_PER_SIDE),
    ): List<SearchEngine> {
        val packed = sanitize(selected, defaultEngine)
        val visible = editor(packed, defaultEngine, sides).selected
        val visibleSet = visible.toSet()
        val drag = draggable(visible, defaultEngine).toMutableList()
        if (from !in drag.indices || to !in drag.indices) return packed
        val item = drag.removeAt(from)
        drag.add(to, item)
        val newVisible = if (defaultEngine.quickSwitchable) {
            listOf(defaultEngine) + drag.filter { it != defaultEngine }
        } else {
            drag
        }
        val queue = ArrayDeque(newVisible)
        return sanitize(packed.map { e -> if (e in visibleSet) queue.removeFirst() else e }, defaultEngine)
    }
}
