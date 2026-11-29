package com.seleneling.browser.tab

/**
 * 恢复询问卡片的 5 秒倒计时（设计稿 47）。
 * 归零视为「不恢复」：页面进最近关闭，不改「记住我的选择」设置。
 * 按住卡片或按住「记住我的选择」时暂停，松手从剩余时间继续。
 * 读屏（TalkBack）开启时不跑倒计时。
 */
class RestoreCountdown(
    private val durationMs: Long = DURATION_MS,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    enum class Status { IDLE, RUNNING, PAUSED, TIMED_OUT, CANCELLED }

    var status: Status = Status.IDLE
        private set
    /** 还剩多少毫秒；归零时为 0。 */
    var remainingMs: Long = durationMs
        private set
    private var deadline: Long = 0L

    val running: Boolean get() = status == Status.RUNNING
    val paused: Boolean get() = status == Status.PAUSED
    val timedOut: Boolean get() = status == Status.TIMED_OUT
    val finished: Boolean get() = status == Status.TIMED_OUT || status == Status.CANCELLED

    /** 圆环进度 0..1（已走过的比例）。 */
    val progress: Float get() = ((durationMs - remainingMs).toFloat() / durationMs).coerceIn(0f, 1f)

    /** 环心数字 5..1；归零后为 0。 */
    val secondsLeft: Int get() = ((remainingMs + 999) / 1000).toInt().coerceIn(0, 5)

    fun start(talkBackOn: Boolean = false) {
        if (talkBackOn) {
            status = Status.IDLE
            remainingMs = durationMs
            return
        }
        remainingMs = durationMs
        deadline = clock() + durationMs
        status = Status.RUNNING
    }

    /**
     * 按住暂停。若按下时已经到期，进入 [Status.TIMED_OUT] 并返回 true，
     * 便于界面走「不恢复」回调（避免卡在超时态却没有通知）。
     */
    fun press(): Boolean {
        if (status != Status.RUNNING) return false
        remainingMs = (deadline - clock()).coerceAtLeast(0L)
        if (remainingMs <= 0L) {
            status = Status.TIMED_OUT
            remainingMs = 0L
            return true
        }
        status = Status.PAUSED
        return false
    }

    fun release() {
        if (status != Status.PAUSED) return
        deadline = clock() + remainingMs
        status = Status.RUNNING
    }

    /** 用户点了「恢复」或「不恢复」：倒计时取消，不再超时。 */
    fun cancel() {
        if (finished) return
        status = Status.CANCELLED
    }

    /**
     * 推进到 [now]（默认当前时钟）。
     * @return 若本次刚好归零则 true（调用方按「不恢复」处理，且不得写入「记住」）。
     */
    fun tick(now: Long = clock()): Boolean {
        if (status != Status.RUNNING) return false
        remainingMs = (deadline - now).coerceAtLeast(0L)
        if (remainingMs <= 0L) {
            status = Status.TIMED_OUT
            remainingMs = 0L
            return true
        }
        return false
    }

    companion object {
        const val DURATION_MS = 5_000L
        const val RING_DP = 28
        val TRACK_LIGHT = 0xFFDCEBFF.toInt()
        val TRACK_DARK = 0xFF28405F.toInt()
    }
}
