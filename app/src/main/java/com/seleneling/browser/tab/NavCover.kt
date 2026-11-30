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
 * 揭开：onPageCommitVisible；主框架出错页；用户停止加载；onPageFinished；渲染进程崩溃；
 * 关闭或切走该标签；以及 20 秒超时。等待 onPageStarted 期间，旧页的 finish / commit / 错误不能揭开。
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
     * 未提交时，进度 100% 与 onPageFinished 都不揭开，等首帧提交或 20 秒超时。 */
    val committed: Boolean = false,
) {
    enum class NavIntent { NONE, HISTORY, RELOAD }

    val shouldPoll: Boolean get() = covering || waitingHistoryCommit

    /** 应用发起的新地址加载（搜索、打开收藏、恢复标签、在新标签打开……）。始终盖板。 */
    fun beginLoad(now: Long, fromUrl: String? = null, targetUrl: String? = null): NavCover = copy(
        covering = true, awaitingStart = true, since = now,
        pendingIntent = NavIntent.NONE, waitingHistoryCommit = false,
        fromUrl = fromUrl, targetUrl = targetUrl, progressDone = false, committed = false,
    )

    /** 前进 / 后退 / 刷新之前调用。 */
    fun expect(intent: NavIntent, now: Long): NavCover = copy(pendingIntent = intent, intentAt = now)

    fun onPageStarted(now: Long): NavCover {
        val intent = if (pendingIntent != NavIntent.NONE && now - intentAt <= INTENT_TTL_MS) pendingIntent else NavIntent.NONE
        return when {
            intent == NavIntent.HISTORY && !awaitingStart -> copy(
                covering = false, awaitingStart = false, pendingIntent = NavIntent.NONE,
                waitingHistoryCommit = true, historyStartedAt = now, progressDone = false, committed = false,
            )
            intent == NavIntent.RELOAD && !awaitingStart -> copy(
                covering = false, awaitingStart = false, pendingIntent = NavIntent.NONE,
                waitingHistoryCommit = false, progressDone = false, committed = false,
            )
            else -> copy(
                covering = true, awaitingStart = false,
                since = if (covering) since else now,
                pendingIntent = NavIntent.NONE, waitingHistoryCommit = false, progressDone = false, committed = false,
            )
        }
    }

    /**
     * 新页第一帧可见（含缓存命中的前进 / 后退）。
     * 0.3.16：等待 onPageStarted 期间也揭开——只要提交的地址是本次目标、或已不是旧页，
     * 那就是新页的首帧，不是旧页残留；地址拿不到或仍是旧页时继续等。
     * 0.3.17：提交地址与 WebView 当前地址一致时也揭开——提交的就是当前正显示的文档；
     * 重定向回旧页时当前地址也是旧页，正好揭开；旧页残留的提交到达时当前地址已是新页，不误揭。
     * 0.3.19：揭开时置 committed=true，进度 100% 与 onPageFinished 才能跟进揭开。
     */
    fun onCommitVisible(committedUrl: String? = null, currentUrl: String? = null): NavCover {
        if (!awaitingStart) return commitAndUncover()
        if (committedUrl.isNullOrBlank()) return this
        if (!currentUrl.isNullOrBlank() && sameDocument(committedUrl, currentUrl)) return commitAndUncover()
        if (sameDocument(targetUrl, committedUrl)) return commitAndUncover()
        if (!sameDocument(fromUrl, committedUrl)) return commitAndUncover()
        return this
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
     */
    fun onPageFinished(finishedUrl: String? = null, currentUrl: String? = null): NavCover {
        if (!awaitingStart) {
            if (!committed) return this
            return uncover()
        }
        if (!committed) return this
        if (progressDone) return uncover()
        if (finishedUrl.isNullOrBlank()) return this
        // 0.3.13：部分真机 WebView 偶发漏掉 onPageStarted，若完成地址已不是旧文档，立即揭开盖板避免永久白屏
        if (!currentUrl.isNullOrBlank() && sameDocument(finishedUrl, currentUrl)) return uncover()
        if (sameDocument(targetUrl, finishedUrl)) return uncover()
        if (!sameDocument(fromUrl, finishedUrl)) return uncover()
        return this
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
     */
    fun onProgress(progress: Float, currentUrl: String? = null): NavCover {
        if (!covering || progress < 0.99f) return this
        val done = copy(progressDone = true)
        if (progress >= 1.0f) {
            if (committed) return done.uncover()
            return done
        }
        if (!awaitingStart) return done.uncover()
        if (!committed) return done
        if (!currentUrl.isNullOrBlank() && sameDocument(targetUrl, currentUrl)) return done.uncover()
        if (!currentUrl.isNullOrBlank() && !sameDocument(fromUrl, currentUrl)) return done.uncover()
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
    )

    /**
     * 前进 / 后退在 [HISTORY_MISS_MS] 内未提交首帧 → 视为缓存未命中，盖上；
     * 已盖住超过 [TIMEOUT_MS] → 强制揭开。
     */
    /**
     * 轮询间隔：前进/后退等缓存命中时按 [HISTORY_MISS_MS] 剩余时间，
     * 不要沿用盖板超时那档最多 1 秒的间隔（否则后退补盖会晚最多 1 秒）。
     */
    fun nextPollDelay(now: Long): Long = when {
        waitingHistoryCommit && !covering ->
            (HISTORY_MISS_MS - (now - historyStartedAt)).coerceAtLeast(1L)
        covering ->
            (TIMEOUT_MS - (now - since)).coerceAtLeast(1L).coerceAtMost(1_000L)
        else -> 1_000L
    }

    fun tick(now: Long): NavCover = when {
        waitingHistoryCommit && now - historyStartedAt >= HISTORY_MISS_MS ->
            copy(covering = true, since = now, waitingHistoryCommit = false)
        covering && now - since > TIMEOUT_MS -> abort()
        else -> this
    }

    private fun uncover(): NavCover = copy(covering = false, waitingHistoryCommit = false, pendingIntent = NavIntent.NONE, progressDone = false)

    /** 首帧已提交并揭开盖板（0.3.19）：记下 committed，进度 100% 与 onPageFinished 才能跟进揭开。 */
    private fun commitAndUncover(): NavCover = uncover().copy(committed = true)

    override fun toString(): String =
        "NavCover(covering=$covering, awaitingStart=$awaitingStart, intent=$pendingIntent, waitingHistory=$waitingHistoryCommit)"

    companion object {
        const val INTENT_TTL_MS = 3_000L
        const val HISTORY_MISS_MS = 150L
        const val TIMEOUT_MS = 20_000L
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
         */
        fun shownProgress(covering: Boolean, progress: Float, committed: Boolean = true): Float? = when {
            progress in 0.01f..0.99f -> progress
            progress > 0.99f && !committed -> 0.99f
            covering -> 0.08f
            else -> null
        }
    }
}
