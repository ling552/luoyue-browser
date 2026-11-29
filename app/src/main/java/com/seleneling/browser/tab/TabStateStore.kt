package com.seleneling.browser.tab

import android.os.Bundle
import android.os.Parcel
import android.webkit.WebView
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * 0.3.10：WebView 前进后退历史。普通标签写成 [filesDir]/tab-states/&lt;tabId&gt;.bin；
 * 隐身标签只允许放进内存撤销缓冲，到期立即丢掉，绝不落盘。
 */
object TabStateCodec {
    const val MAX_BYTES = 2 * 1024 * 1024

    fun toBytes(bundle: Bundle, maxBytes: Int = MAX_BYTES): ByteArray? = runCatching {
        val parcel = Parcel.obtain()
        try {
            parcel.writeBundle(bundle)
            val data = parcel.marshall()
            if (data.size > maxBytes) null else data
        } finally {
            parcel.recycle()
        }
    }.getOrNull()

    fun fromBytes(bytes: ByteArray, maxBytes: Int = MAX_BYTES): Bundle? {
        if (bytes.isEmpty() || bytes.size > maxBytes) return null
        return runCatching {
            val parcel = Parcel.obtain()
            try {
                parcel.unmarshall(bytes, 0, bytes.size)
                parcel.setDataPosition(0)
                parcel.readBundle(TabStateCodec::class.java.classLoader)
            } finally {
                parcel.recycle()
            }
        }.getOrNull()
    }

    fun capture(view: WebView, maxBytes: Int = MAX_BYTES): ByteArray? {
        val bundle = Bundle()
        val list = runCatching { view.saveState(bundle) }.getOrNull() ?: return null
        if (list.size == 0 && bundle.isEmpty) return null
        return toBytes(bundle, maxBytes)
    }

    data class RestoredHistory(
        val size: Int,
        val currentIndex: Int,
        val currentUrl: String = "",
        val currentTitle: String = "",
    ) {
        val canGoBack: Boolean get() = currentIndex > 0
        val canGoForward: Boolean get() = currentIndex >= 0 && currentIndex < size - 1
    }

    fun restoreWithHistory(view: WebView, bytes: ByteArray, maxBytes: Int = MAX_BYTES): RestoredHistory? {
        val bundle = fromBytes(bytes, maxBytes) ?: return null
        val list = runCatching { view.restoreState(bundle) }.getOrNull() ?: return null
        if (list.size <= 0) return null
        val item = runCatching { list.currentItem }.getOrNull()
        return RestoredHistory(
            size = list.size,
            currentIndex = list.currentIndex,
            currentUrl = item?.url.orEmpty(),
            currentTitle = item?.title.orEmpty(),
        )
    }

    fun restore(view: WebView, bytes: ByteArray, maxBytes: Int = MAX_BYTES): Boolean =
        restoreWithHistory(view, bytes, maxBytes) != null
}

/** 隐身与普通标签关闭后 5 秒撤销用的内存缓冲；不是磁盘。 */
class TabStateMemory {
    private val map = ConcurrentHashMap<String, ByteArray>()

    fun put(tabId: String, bytes: ByteArray?) {
        if (bytes == null || bytes.isEmpty()) {
            map.remove(tabId)
        } else {
            map[tabId] = bytes
        }
    }

    fun get(tabId: String): ByteArray? = map[tabId]

    fun take(tabId: String): ByteArray? = map.remove(tabId)

    fun remove(tabId: String) { map.remove(tabId) }

    fun clear() { map.clear() }

    fun size(): Int = map.size
}

class TabStateStore(
    private val dir: File,
    private val maxBytes: Int = TabStateCodec.MAX_BYTES,
    private val disk: java.util.concurrent.Executor = defaultDisk,
) {
    init {
        dir.mkdirs()
    }

    private val generations = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicLong>()

    fun fileOf(tabId: String): File = File(dir, "$tabId.bin")

    private fun nextGen(id: String): Long =
        generations.getOrPut(id) { java.util.concurrent.atomic.AtomicLong(0L) }.incrementAndGet()

    private fun isCurrent(id: String, gen: Long): Boolean =
        generations[id]?.get() == gen

    /** 只给非隐身标签调用。隐身必须走 [TabStateMemory]。落盘在单线程执行器上，不阻塞主线程。 */
    fun save(tabId: String, bytes: ByteArray?): Boolean {
        if (tabId.isBlank()) return false
        val id = safeId(tabId)
        val file = fileOf(id)
        val gen = nextGen(id)
        if (bytes == null || bytes.isEmpty() || bytes.size > maxBytes) {
            disk.execute { if (isCurrent(id, gen)) file.delete() }
            return false
        }
        val payload = bytes.copyOf()
        disk.execute {
            if (!isCurrent(id, gen)) return@execute
            runCatching {
                dir.mkdirs()
                val tmp = File(dir, "$id.bin.tmp")
                tmp.writeBytes(payload)
                if (!tmp.renameTo(file)) {
                    file.delete()
                    tmp.renameTo(file)
                }
            }.onFailure { runCatching { File(dir, "$id.bin.tmp").delete() } }
        }
        return true
    }

    fun load(tabId: String): ByteArray? {
        val file = fileOf(safeId(tabId))
        if (!file.isFile) return null
        return runCatching {
            val bytes = file.readBytes()
            if (bytes.isEmpty() || bytes.size > maxBytes) {
                file.delete()
                null
            } else bytes
        }.getOrNull()
    }

    fun delete(tabId: String) {
        val id = safeId(tabId)
        val file = fileOf(id)
        val gen = nextGen(id)
        disk.execute { if (isCurrent(id, gen)) file.delete() }
    }

    /** 启动时清掉已关闭标签留下的孤儿文件。在同一磁盘执行器上排队并等待完成。 */
    fun prune(liveIds: Set<String>): Int {
        val future = java.util.concurrent.CompletableFuture<Int>()
        disk.execute {
            try {
                future.complete(pruneNow(liveIds))
            } catch (e: Throwable) {
                future.completeExceptionally(e)
            }
        }
        return runCatching { future.get() }.getOrDefault(0)
    }

    private fun pruneNow(liveIds: Set<String>): Int {
        val live = liveIds.map { safeId(it) }.toSet()
        val files = dir.listFiles { _, name -> name.endsWith(".bin") } ?: return 0
        var n = 0
        for (f in files) {
            val id = f.name.removeSuffix(".bin")
            if (id !in live) {
                if (f.delete()) n++
            }
        }
        return n
    }

    /**
     * 等到此前已排队的保存 / 删除 / 清理全部完成。
     * [timeoutMs] 小于 0 表示一直等；ON_STOP 时用 300ms，避免后台被杀前写盘没落完。
     * @return 是否在时限内排空。
     */
    fun flush(timeoutMs: Long = -1L): Boolean {
        val done = java.util.concurrent.CountDownLatch(1)
        disk.execute { done.countDown() }
        return if (timeoutMs < 0L) {
            done.await()
            true
        } else {
            done.await(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
        }
    }

    companion object {
        const val DIR_NAME = "tab-states"

        private val defaultDisk: java.util.concurrent.ExecutorService =
            java.util.concurrent.Executors.newSingleThreadExecutor { r ->
                Thread(r, "luoyue-tab-state").apply { isDaemon = true }
            }

        fun of(filesDir: File): TabStateStore = TabStateStore(File(filesDir, DIR_NAME), disk = defaultDisk)

        fun safeId(tabId: String): String = tabId.replace(Regex("[^A-Za-z0-9._-]"), "_")
    }
}

/** 恢复策略：成功 restoreState 后不再 loadUrl，以免冲掉历史。 */
object TabRestorePolicy {
    fun mayPersistToDisk(isIncognito: Boolean): Boolean = !isIncognito

    /** 已 restoreState 成功则不再 loadUrl，避免冲掉历史；主页标签不恢复进 WebView。 */
    fun shouldLoadUrl(showHome: Boolean, pendingUrl: String?, restored: Boolean): Boolean =
        !showHome && !restored && !pendingUrl.isNullOrBlank()

    fun shouldRestore(showHome: Boolean, isIncognito: Boolean, hasMemory: Boolean, hasDisk: Boolean): Boolean {
        if (showHome) return false
        return hasMemory || (!isIncognito && hasDisk)
    }

    /**
     * 0.3.12：启动时若恢复策略为 ASK，待恢复标签尚未加入当前 tabs，
     * 清理磁盘 .bin 时必须保留待恢复标签的 id，避免用户点「恢复」前历史栈被删光。
     */
    fun liveIdsForStartupPrune(currentIds: Set<String>, pendingRestoreIds: Set<String>): Set<String> =
        currentIds + pendingRestoreIds
}
