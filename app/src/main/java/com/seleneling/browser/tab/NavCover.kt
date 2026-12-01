package com.seleneling.browser.tab

/**
 * 0.3.7：新导航时盖住上一页残留画面（零：「每次搜索或打开网页，先显示上一次的界面」）。
 *
 * 根因：一个标签复用同一个 WebView。地址栏搜索 / 主页点收藏 / 恢复标签时，界面立刻把 WebView 设为可见，
 * 但 WebView 在新导航**提交**（onPageStarted，要等到服务器响应）并**首次绘制**（onPageCommitVisible）之前
 * 一直显示上一份文档的最后一帧——从主页进入时尤其明显。
 *
 * 做法：应用发起的加载（含标签恢复）在 loadUrl 当下就盖上；网页内部跳转在 onPageStarted 盖上。
 * 前进 / 后退：先不盖；onPageStarted 之后若 [HISTORY_MISS_MS] 内没有 onPageCommitVisible，视为缓存未命中再盖。
 * 刷新始终不盖。盖板色用新页背景色（拿不到就浅色白 / 深色 #16181E）+ 顶部进度条。
 *
 * 揭开：视觉状态就绪（onVisualStateReady，主信号）；主框架出错页；用户停止加载；
 * onPageFinished + 进度 100% 后 2.5 秒仍无 visual-ready（漏信号兜底）；渲染进程崩溃；
 * 关闭或切走该标签；以及 20 秒超时。等待 onPageStarted 期间，旧页的 finish / commit / 错误不能揭开。
 *
 * 0.3.22：兜底计时放宽——进度卡在 0.99（挂起的子资源、长连接、流式响应）时也能计时，
 * 不再要求恰好 1.0f；onPageFinished 迟迟不来时，进度到 0.99 后另起一条 5 秒计时。
 * 自动重载由「只一次」放宽到每个导航最多两次，且自动重载重新盖板、重新武装兜底，
 * 否则重载的那一次撞上同样的空白竞态就再无补救。
 *
 * 0.3.19：0.3.17 的「进度 100% 直接揭开」把「加载完成」当成「内容可见」——慢网页
 * 资源跑完（进度 100%）但首帧还没提交（onPageCommitVisible 未到），盖板揭早了，
 * 露出白底 WebView，非得再刷新才显示。因此再加一个 committed（首帧已提交）：
 * 正常导航下，进度 100% 与 onPageFinished 都要等首帧提交才揭开；onPageStarted 漏掉
 * 时（awaitingStart）仍保留 0.3.17 的兜底，进度 100% / 完成事件可以直接揭开。
 *
 * 0.3.20：0.3.19 的兜底仍有缺口——慢网页上 onPageStarted 被漏掉时，进度 100% /
 * 完成事件照样直接揭开，首帧没提交就露出白底，进度条也随之隐藏。awaitingStart
 * 分支也要等首帧提交：进度 100% / 完成事件到达、但首帧还没提交时不揭开，等
 * onPageCommitVisible 或 20 秒超时。首帧提交是唯一的揭开信号（超时除外）。
 *
 * 0.3.21：首帧提交（onPageCommitVisible）也不是「内容可见」——官方文档原话，
 * commit 只保证「旧页内容不再被画出来」，下一次绘制显示的是 WebView 背景色或新页的
 * 部分内容；commit 触发时露出来的完全可能是纯白底。这就是用户说的「瞬间加载」：
 * 加载 UI 瞬间没了，内容并没有跟着出来。更严重的是 Chromium 有一类已知 bug 会同时
 * 漏掉 onPageStarted 和 onPageCommitVisible，新页完全不显示，再 loadUrl 一次就好。
 * 因此揭开信号改成 WebView.postVisualStateCallback 的 visual-ready（视觉状态已就绪、
 * 可在下一帧绘制），commit 降为次要信号，只记 committed，不再单独揭开（前进 / 后退
 * 缓存命中除外——那页早已画好）。进度 100% 与完成事件同样只记数，不揭开。
 * 兜底：onPageFinished + 进度 100% 后 2.5 秒仍无 visual-ready，视为漏信号，揭开盖板
 * 并让界面强制重绘 / 确认空白后重载一次（只一次，避免循环）。
 */
data class NavCover(
    val covering: Boolean = false,
    /** 已经 loadUrl，但新导航还没提交（onPageStarted 未到）。此时旧页的 finish / commit / 错误不能揭开盖板。 */
    val awaitingStart: Boolean = false,
    val since: Long = 0L,
    /** 下一次 onPageStarted 来自哪种用户操作；[intentAt] 后 [INTENT_TTL_MS] 内有效。 */
    val pendingIntent: NavIntent = NavIntent.NONE,
    val intentAt: Long = 0L,
    /** 前进 / 后退已提交，等待首帧或 [HISTORY_MISS_MS] 超时（超时视为缓存未命中，再盖板）。 */
    val waitingHistoryCommit: Boolean = false,
    val historyStartedAt: Long = 0L,
    /** beginLoad 时的当前页（旧文档）。 */
    val fromUrl: String? = null,
    /** beginLoad 的目标地址。 */
    val targetUrl: String? = null,
    /** 0.3.16：本次加载的进度是否已到 100%（见 [onProgress]）。 */
    val progressDone: Boolean = false,
    /** 0.3.19：本次导航的首帧是否已提交（见 [onCommitVisible]）。慢网页资源跑完但首帧
     * 未提交时，进度 100% 与 onPageFinished 都不揭开，等首帧提交或 20 秒超时。
     * 0.3.21：commit 只保证旧页不再被画，不代表新页内容已画好，降为次要信号——
     * 只记数，不再单独揭开盖板（前进 / 后退缓存命中除外）。 */
    val committed: Boolean = false,
    /** 0.3.21：本次导航的视觉状态是否已就绪（WebView.postVisualStateCallback）。
     * 揭开盖板的主信号：内容可在下一帧画出来。 */
    val visualReady: Boolean = false,
    /** 0.3.21：本次导航的 onPageFinished 是否已到达（属于新页的完成事件）。 */
    val finished: Boolean = false,
    /** 0.3.21：完成事件与进度 100% 都满足的时间（uptime ms）；0 = 未满足。
     * visual-ready 漏信号兜底的计时起点。
     * 0.3.22：进度 ≥ 0.99 即满足，不再要求恰好 1.0f（进度常卡在 0.99）。 */
    val finishedAt: Long = 0L,
    /** 0.3.22：进度首次到 0.99 的时间（uptime ms）；0 = 未到。onPageFinished 迟迟不来时，
     * 兜底改以它计时（见 [NO_FINISH_MS]），而不是永远等不到完成事件。 */
    val progressDoneAt: Long = 0L,
    /** 0.3.21：visual-ready 漏信号兜底已揭开盖板，界面应强制重绘并确认空白后重载一次。 */
    val visualMissed: Boolean = false,
    /** 0.3.22：本次导航链已触发的自动重载次数（上限 [MAX_AUTO_RELOADS]）。手动刷新
     * （[resetAutoReloads]）与新导航（[beginLoad]）会清零。 */
    val reloadCount: Int = 0,
    /** 0.3.22：一次自动重载已发起、等 onPageStarted 到达。onPageStarted 的通用分支
     * 见到它时保留 reloadCount（否则新导航分支会把计数清零，兜底无限重载）；其余
     * 导航（手动刷新、前进 / 后退、页面内跳转）不走这条路。 */
    val autoReloadArmed: Boolean = false,
    /** 0.3.22：20 秒超时已揭开盖板，界面应做一次空白复查（超时揭开后此前没有任何后续动作）。 */
    val timeoutUncovered: Boolean = false,
) {
    /** 0.3.21：visual-ready 兜底已触发过自动重载（至少一次）。 */
    val reloadAttempted: Boolean get() = reloadCount > 0
    enum class NavIntent { NONE, HISTORY, RELOAD }

    val shouldPoll: Boolean get() = covering || waitingHistoryCommit

    /** 应用发起的新地址加载（搜索、打开收藏、恢复标签、在新标签打开……）。始终盖板。 */
    fun beginLoad(now: Long, fromUrl: String? = null, targetUrl: String? = null): NavCover = copy(
        covering = true, awaitingStart = true, since = now,
        pendingIntent = NavIntent.NONE, waitingHistoryCommit = false,
        fromUrl = fromUrl, targetUrl = targetUrl, progressDone = false, committed = false,
        visualReady = false, finished = false, finishedAt = 0L, progressDoneAt = 0L,
        visualMissed = false, reloadCount = 0, autoReloadArmed = false, timeoutUncovered = false,
    )

    /** 前进 / 后退 / 刷新之前调用。 */
    fun expect(intent: NavIntent, now: Long): NavCover = copy(pendingIntent = intent, intentAt = now)

    fun onPageStarted(now: Long): NavCover {
        val intent = if (pendingIntent != NavIntent.NONE && now - intentAt <= INTENT_TTL_MS) pendingIntent else NavIntent.NONE
        return when {
            intent == NavIntent.HISTORY && !awaitingStart -> copy(
                covering = false, awaitingStart = false, pendingIntent = NavIntent.NONE,
                waitingHistoryCommit = true, historyStartedAt = now, progressDone = false, committed = false,
                visualReady = false, finished = false, finishedAt = 0L, progressDoneAt = 0L,
                visualMissed = false, reloadCount = 0, autoReloadArmed = false, timeoutUncovered = false,
            )
            intent == NavIntent.RELOAD && !awaitingStart -> copy(
                covering = false, awaitingStart = false, pendingIntent = NavIntent.NONE,
                waitingHistoryCommit = false, progressDone = false, committed = false,
                visualReady = false, finished = false, finishedAt = 0L, progressDoneAt = 0L,
                visualMissed = false, timeoutUncovered = false,
            )
            // 0.3.22：自动重载（onAutoReload 发起）走通用分支：保留 reloadCount，
            // 只清掉武装标记；其余新导航是新的一轮，清零计数。
            else -> copy(
                covering = true, awaitingStart = false,
                since = if (covering) since else now,
                pendingIntent = NavIntent.NONE, waitingHistoryCommit = false, progressDone = false, committed = false,
                visualReady = false, finished = false, finishedAt = 0L, progressDoneAt = 0L,
                visualMissed = false, timeoutUncovered = false,
                reloadCount = if (autoReloadArmed) reloadCount else 0, autoReloadArmed = false,
            )
        }
    }

    /**
     * 0.3.22：空白探针确认后的自动重载——重新盖板、重新武装兜底（RELOAD 意图本身从不盖板，
     * 自动重载若沿用它，重载的那一次再空白就没有任何兜底）。调用方随后直接调 WebView.reload()
     * （不走 expectNav(RELOAD)），onPageStarted 的通用分支凭 [autoReloadArmed] 保留计数。
     * 计数保留在 [reloadCount] 里，达到 [MAX_AUTO_RELOADS] 后不再自动重载。
     */
    fun onAutoReload(now: Long): NavCover = copy(
        covering = true, awaitingStart = true, since = now,
        pendingIntent = NavIntent.NONE, waitingHistoryCommit = false,
        progressDone = false, committed = false,
        visualReady = false, finished = false, finishedAt = 0L, progressDoneAt = 0L,
        visualMissed = false, autoReloadArmed = true, timeoutUncovered = false,
    )

    /** 0.3.22：用户手动刷新是新的一轮——自动重载预算清零（与自动重载分开记）。 */
    fun resetAutoReloads(): NavCover = copy(reloadCount = 0)

    /**
     * 新页第一帧提交（含缓存命中的前进 / 后退）。
     * 0.3.16：等待 onPageStarted 期间也揭开——只要提交的地址是本次目标、或已不是旧页，
     * 那就是新页的首帧，不是旧页残留；地址拿不到或仍是旧页时继续等。
     * 0.3.17：提交地址与 WebView 当前地址一致时也揭开——提交的就是当前正显示的文档；
     * 重定向回旧页时当前地址也是旧页，正好揭开；旧页残留的提交到达时当前地址已是新页，不误揭。
     * 0.3.19：揭开时置 committed=true，进度 100% 与 onPageFinished 才能跟进揭开。
     * 0.3.21：commit 只保证旧页不再被画，不代表新页内容已画好（白底也算「提交」），
     * 降为次要信号：只记 committed，不再单独揭开——揭开只由 visual-ready 做。
     * 唯一例外是前进 / 后退缓存命中（waitingHistoryCommit）：那页早已画好，commit
     * 到达即清掉等待态（本来就没盖板）。awaitingStart 下仍按地址过滤，旧页残留的提交
     * 不得把 committed 置真。
     */
    fun onCommitVisible(committedUrl: String? = null, currentUrl: String? = null): NavCover {
        if (waitingHistoryCommit) return copy(committed = true, waitingHistoryCommit = false)
        if (!awaitingStart) return copy(committed = true)
        if (committedUrl.isNullOrBlank()) return this
        if (!currentUrl.isNullOrBlank() && sameDocument(committedUrl, currentUrl)) return copy(committed = true)
        if (sameDocument(targetUrl, committedUrl)) return copy(committed = true)
        if (!sameDocument(fromUrl, committedUrl)) return copy(committed = true)
        return this
    }

    /**
     * 0.3.21：视觉状态已就绪（WebView.postVisualStateCallback）——内容可在下一帧画出来，
     * 揭开盖板的主信号。awaitingStart 下也揭开：回调与本次导航绑定（requestId 过滤过期回调），
     * 到达即说明当前文档的视觉状态已就绪。
     */
    fun onVisualStateReady(): NavCover {
        // 内容已画好，前进 / 后退的缓存等待也不再需要（否则 150ms 后会误盖）。
        val marked = copy(visualReady = true, waitingHistoryCommit = false)
        return if (covering) marked.uncover() else marked
    }

    /**
     * 兜底：加载结束（含出错页）。
     * 0.3.16：等待 onPageStarted 期间，完成地址是本次目标、或本次进度已到 100% 时也揭开
     * （目标页重定向回旧页地址、或完成地址拿不到的旧逻辑会永久盖住，见类注释）。
     * 0.3.17：先看 progressDone 再看地址是否为空（地址拿不到但进度已到 100% 也要揭开）；
     * 完成地址与 WebView 当前地址一致时揭开——完成的就是当前正显示的文档。
     * 0.3.19：正常导航（已 onPageStarted）下，首帧未提交时完成事件不揭开——慢网页
     * 资源跑完但首帧还没提交，揭开会露出白底；等 onCommitVisible 或 20 秒超时。
     * 0.3.20：等待 onPageStarted 期间也一样——完成事件不代表首帧已提交，首帧未提交
     * 时不揭开，等 onPageCommitVisible 或 20 秒超时。下面 0.3.16/0.3.17 的地址兜底
     * 只在已提交时才走到（此时盖板其实已由 onPageCommitVisible 揭开）。
     * 0.3.21：完成事件只记数，不揭开——揭开只由 visual-ready / 漏信号兜底做。
     * 属于新页的完成事件置 finished=true；完成与进度 ≥ 0.99 都满足时记下 finishedAt，
     * 供 [tick] 的 visual-ready 漏信号兜底计时（0.3.22：不再要求恰好 1.0f，进度卡在
     * 0.99 时完成事件已到也一样记）。awaitingStart 下用地址判断这次完成
     * 是否属于新页（旧页残留的完成不记数）。
     */
    fun onPageFinished(finishedUrl: String? = null, currentUrl: String? = null, now: Long = 0L): NavCover {
        val isNew = if (!awaitingStart) true else isNewPageFinish(finishedUrl, currentUrl)
        if (!isNew) return this
        val at = if (progressDone && finishedAt == 0L && now > 0L) now else finishedAt
        return copy(finished = true, finishedAt = at)
    }

    /** awaitingStart 下：这次完成事件是否属于本次导航的新页（不是旧页残留）。 */
    private fun isNewPageFinish(finishedUrl: String?, currentUrl: String?): Boolean {
        if (finishedUrl.isNullOrBlank()) return false
        if (!currentUrl.isNullOrBlank() && sameDocument(finishedUrl, currentUrl)) return true
        if (sameDocument(targetUrl, finishedUrl)) return true
        if (!sameDocument(fromUrl, finishedUrl)) return true
        return false
    }

    /**
     * 0.3.13：进度已达 100% 且主文档已切离旧页时，兜底揭开盖板。
     * 0.3.17：进度到 100% 直接揭开——进度是本次加载自己的信号，与地址无关；目标页重定向
     * 回旧页、且 onPageFinished 先于进度 100% 到达时，只有这一条能揭开盖板。
     * 0.3.19：进度到 100% 只代表资源跑完，不代表首帧已提交。正常导航下首帧未提交
     * 时只记 progressDone，不揭开，等 onCommitVisible；仍在等 onPageStarted 时
     * （awaitingStart）保留 0.3.17 的兜底——onPageStarted 漏掉时进度是唯一信号。
     * 0.3.20：awaitingStart 下也不再把进度当揭开信号——慢网页上 onPageStarted 被漏掉
     * 时，进度 100% 照样不代表首帧已提交；只记 progressDone，等 onCommitVisible
     * 或 20 秒超时。
     * 0.3.21：[0.99, 1.0) 的分支也不再揭开——那是 0.3.13 的残留，与「内容可见才揭开」
     * 自相矛盾（进度经常在 99% 停一会儿，盖板会在首帧未提交时消失、露出白底）。
     * 进度只记数：到 0.99 且已完成时记下 finishedAt，供 [tick] 的漏信号兜底计时；
     * 0.3.22：首次到 0.99 时记下 progressDoneAt——onPageFinished 迟迟不来时兜底
     * 改以它计时（见 [NO_FINISH_MS]），而不是永远等不到完成事件。记时 ≠ 揭开，
     * 0.99 本身仍不揭开盖板。
     */
    fun onProgress(progress: Float, currentUrl: String? = null, now: Long = 0L): NavCover {
        if (!covering || progress < 0.99f) return this
        val doneAt = if (progressDoneAt == 0L && now > 0L) now else progressDoneAt
        val done = copy(progressDone = true, progressDoneAt = doneAt)
        if (progress >= 0.99f && finished && finishedAt == 0L && now > 0L) return done.copy(finishedAt = now)
        return done
    }

    /** 主框架网络 / HTTP 错误，将显示错误页。 */
    fun onMainFrameError(): NavCover = if (awaitingStart) this else uncover()

    /**
     * 仅 fragment 变化的同文档导航不会走 onPageStarted。
     * 只有这次更新相对旧页、且相对目标都只差 #fragment 时才揭开（误盖的 hash 导航）。
     * 旧页的 pushState（即使只改 hash）在目标是另一份文档时不得揭开。
     */
    fun onVisitedHistory(newUrl: String? = null): NavCover {
        if (!awaitingStart) return this
        val fragmentOnly = sameDocument(fromUrl, newUrl) &&
            (targetUrl == null || sameDocument(targetUrl, newUrl))
        // 未记下 from/target 时：保守起见不把任意 history 更新当成同文档（避免旧页 pushState 揭开）
        if (fromUrl == null && targetUrl == null) return this
        return if (fragmentOnly) abort() else this
    }

    /** 用户点停止加载。 */
    fun onStop(): NavCover = abort()

    /** 渲染进程崩溃。 */
    fun onRenderProcessGone(): NavCover = abort()

    /** 关闭该标签或切到别的标签，避免盖板串到其它标签。 */
    fun onLeaveTab(): NavCover = abort()

    /** 导航被下载 / 脚本安装 / 外部应用接走，页面不会换。 */
    fun abort(): NavCover = copy(
        covering = false, awaitingStart = false,
        pendingIntent = NavIntent.NONE, waitingHistoryCommit = false, progressDone = false,
        finished = false, finishedAt = 0L, progressDoneAt = 0L, visualMissed = false,
        autoReloadArmed = false, timeoutUncovered = false,
    )

    /** 0.3.21：visual-ready 兜底已确认（内容已画好或已重载一次），清掉漏信号标记。 */
    fun clearVisualMissed(): NavCover = copy(visualMissed = false)

    /** 0.3.22：20 秒超时揭开后的空白复查已处理（或已认领），清掉超时标记。 */
    fun clearTimeoutUncovered(): NavCover = copy(timeoutUncovered = false)

    /** 0.3.21：visual-ready 兜底已触发自动重载，清掉标记并记下已重载过一次。
     * 0.3.22：计数制——每次调用 reloadCount + 1，上限见 [MAX_AUTO_RELOADS]。 */
    fun markReloadAttempted(): NavCover = copy(visualMissed = false, reloadCount = reloadCount + 1)

    /**
     * 前进 / 后退在 [HISTORY_MISS_MS] 内未提交首帧 → 视为缓存未命中，盖上；
     * 已盖住超过 [TIMEOUT_MS] → 强制揭开。
     */
    /**
     * 轮询间隔：前进/后退等缓存命中时按 [HISTORY_MISS_MS] 剩余时间，
     * 不要沿用盖板超时那档最多 1 秒的间隔（否则后退补盖会晚最多 1 秒）。
     * 0.3.21：visual-ready 漏信号兜底计时中时，按兜底剩余时间轮询，别晚于宽限。
     */
    fun nextPollDelay(now: Long): Long = when {
        waitingHistoryCommit && !covering ->
            (HISTORY_MISS_MS - (now - historyStartedAt)).coerceAtLeast(1L)
        covering && !visualReady && reloadCount < MAX_AUTO_RELOADS && visualMissDeadline() > 0L ->
            (visualMissDeadline() - now).coerceAtLeast(1L).coerceAtMost(1_000L)
        covering ->
            (TIMEOUT_MS - (now - since)).coerceAtLeast(1L).coerceAtMost(1_000L)
        else -> 1_000L
    }

    /**
     * 0.3.22：visual-ready 漏信号兜底的触发时刻（uptime ms）；0 = 未武装。
     * 两条计时线，取先到的那条：完成 + 进度 ≥ 0.99 后 [VISUAL_MISS_MS]；
     * 只有进度 ≥ 0.99、完成事件迟迟不来时，进度到 0.99 后 [NO_FINISH_MS]。
     */
    fun visualMissDeadline(): Long = when {
        finished && progressDone && finishedAt > 0L -> finishedAt + VISUAL_MISS_MS
        progressDone && !finished && progressDoneAt > 0L -> progressDoneAt + NO_FINISH_MS
        else -> 0L
    }

    fun tick(now: Long): NavCover = when {
        waitingHistoryCommit && now - historyStartedAt >= HISTORY_MISS_MS ->
            copy(covering = true, since = now, waitingHistoryCommit = false)
        // 0.3.21：visual-ready 漏信号兜底——完成 + 进度 100% 后 2.5 秒仍无 visual-ready，
        // 视为 commit/visual-ready 双双漏掉的 Chromium bug：揭开盖板并置 visualMissed，
        // 界面强制重绘、确认空白后重载一次（只一次）。只在本次导航没重载过时触发。
        // 0.3.22：进度 ≥ 0.99 即武装（不再要求恰好 1.0f）；完成事件迟迟不来时以
        // progressDoneAt 计时；每个导航链最多重载 [MAX_AUTO_RELOADS] 次，自动重载
        // 后重新盖板（见 [onAutoReload]），兜底随之重新武装。
        covering && !visualReady && reloadCount < MAX_AUTO_RELOADS &&
            visualMissDeadline() > 0L && now >= visualMissDeadline() ->
            copy(
                covering = false, awaitingStart = false, waitingHistoryCommit = false,
                pendingIntent = NavIntent.NONE, progressDone = false, finishedAt = 0L,
                progressDoneAt = 0L, visualMissed = true,
            )
        covering && now - since > TIMEOUT_MS -> abort().copy(timeoutUncovered = true)
        else -> this
    }

    private fun uncover(): NavCover = copy(covering = false, waitingHistoryCommit = false, pendingIntent = NavIntent.NONE, progressDone = false)

    override fun toString(): String =
        "NavCover(covering=$covering, awaitingStart=$awaitingStart, intent=$pendingIntent, waitingHistory=$waitingHistoryCommit)"

    companion object {
        const val INTENT_TTL_MS = 3_000L
        const val HISTORY_MISS_MS = 150L
        const val TIMEOUT_MS = 20_000L
        /** 0.3.21：完成 + 进度 100% 后等 visual-ready 的宽限（Chromium 漏信号 workaround 的 2.5 秒判定）。 */
        const val VISUAL_MISS_MS = 2_500L
        /** 0.3.22：只有进度 ≥ 0.99、onPageFinished 迟迟不来时的兜底宽限。比完成线长：
         * 流式响应 / 长连接的页面进度到 0.99 后完成事件可能还要等一阵，5 秒内不来才视为漏信号。 */
        const val NO_FINISH_MS = 5_000L
        /** 0.3.22：每个导航链最多自动重载两次（0.3.21 只一次：重载的那一次再空白就再无补救）。 */
        const val MAX_AUTO_RELOADS = 2
        /** 拿不到新页背景色时的盖板颜色（与条带兜底一致）。 */
        const val FALLBACK_LIGHT = 0xFFFFFFFF
        const val FALLBACK_DARK = 0xFF16181E
        fun coverArgb(dark: Boolean): Long = if (dark) FALLBACK_DARK else FALLBACK_LIGHT
        /** 盖板期间进度条至少露一点，表示已开始加载。 */
        /** 只改 #fragment 的同文档导航：不盖板。 */
        fun sameDocument(a: String?, b: String?): Boolean {
            if (a.isNullOrBlank() || b.isNullOrBlank()) return false
            fun base(s: String) = s.substringBefore('#').trimEnd('/')
            return base(a) == base(b)
        }

        /**
         * 0.3.20：资源跑完（进度 > 0.99）但首帧未提交时，进度条停在最后一格，别消失——
         * 内容还没可见，进度条消失会让用户以为加载完了。首帧提交后才隐藏。
         * 0.3.21：门改成 visualReady——内容真正可画之前进度条不消失。
         */
        fun shownProgress(covering: Boolean, progress: Float, visualReady: Boolean = true): Float? = when {
            progress in 0.01f..0.99f -> progress
            progress > 0.99f && !visualReady -> 0.99f
            covering -> 0.08f
            else -> null
        }
    }
}
