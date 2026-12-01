package com.seleneling.browser.crash

import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 未捕获异常日志：写入应用私有目录，保留最近 [KEEP] 份，设置里可查看 / 复制最近一份。
 * 当前页地址只记主机名（域名），不写路径、查询、片段或 Cookie。
 * 隐身进程或隐身标签：不记录页面（不写「页面：」、也不记下当前网址），只保留堆栈。
 */
class CrashLogStore(private val dir: File) {

    fun record(
        throwable: Throwable,
        deviceInfo: String = "",
        now: Long = System.currentTimeMillis(),
        pageUrl: String? = currentPageUrl,
        incognito: Boolean = currentIsIncognito,
    ): File {
        dir.mkdirs()
        val name = "crash-$now.txt"
        val file = File(dir, name)
        file.writeText(format(throwable, deviceInfo, now, pageUrl, incognito))
        file.setLastModified(now)
        prune()
        return file
    }

    fun latest(): File? = files().maxByOrNull { it.lastModified() }

    fun latestText(): String? = latest()?.let { runCatching { it.readText() }.getOrNull() }

    /**
     * 0.3.23：渲染进程死亡事件诊断记录。每次渲染进程消失记一行文件，
     * 含时间、真崩溃还是被系统杀掉、页面主机名（只记域名）、当时标签数、
     * 是否自动重载。隐身标签不记主机名。调用方应对一次死亡风暴去重
     * （共享渲染进程下一死全死，各标签回调几乎同时到达）。
     */
    fun recordRenderGone(
        now: Long = System.currentTimeMillis(),
        didCrash: Boolean,
        host: String?,
        tabCount: Int,
        autoReload: Boolean,
        incognito: Boolean = false,
    ): File {
        dir.mkdirs()
        val name = "render-gone-$now.txt"
        val file = File(dir, name)
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date(now))
        file.writeText(buildString {
            appendLine("时间：$time")
            appendLine("类型：${if (didCrash) "渲染进程崩溃" else "被系统杀掉（释放内存）"}")
            if (!incognito) host?.takeIf { it.isNotBlank() }?.let { appendLine("页面主机：$it") }
            appendLine("标签数：$tabCount")
            appendLine("自动重载：${if (autoReload) "是" else "否"}")
        })
        file.setLastModified(now)
        pruneRenderGone()
        return file
    }

    fun latestRenderGoneText(): String? =
        renderGoneFiles().maxByOrNull { it.lastModified() }?.let { runCatching { it.readText() }.getOrNull() }

    fun listRenderGone(): List<File> = renderGoneFiles().sortedByDescending { it.lastModified() }

    private fun renderGoneFiles(): List<File> =
        dir.listFiles { f -> f.isFile && f.name.startsWith("render-gone-") && f.name.endsWith(".txt") }
            ?.toList().orEmpty()

    private fun pruneRenderGone() {
        val keep = renderGoneFiles().sortedWith(compareByDescending<File> { it.lastModified() }.thenByDescending { it.name })
        keep.drop(RENDER_GONE_KEEP).forEach { it.delete() }
    }

    fun list(): List<File> = files().sortedByDescending { it.lastModified() }

    fun format(
        throwable: Throwable,
        deviceInfo: String,
        now: Long,
        pageUrl: String? = currentPageUrl,
        incognito: Boolean = currentIsIncognito,
    ): String {
        val stack = StringWriter().also { throwable.printStackTrace(PrintWriter(it)) }.toString()
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date(now))
        return buildString {
            appendLine("时间：$time")
            if (!incognito) {
                redactPageUrl(pageUrl)?.let { appendLine("页面：$it") }
            }
            if (deviceInfo.isNotBlank()) {
                appendLine(redactText(deviceInfo.trim(), incognito = incognito))
                appendLine()
            }
            append(redactText(stack.trimEnd(), incognito = incognito))
            appendLine()
        }
    }

    private fun files(): List<File> = dir.listFiles { f -> f.isFile && f.name.startsWith("crash-") && f.name.endsWith(".txt") }
        ?.toList().orEmpty()

    private fun prune() {
        val keep = files().sortedWith(compareByDescending<File> { it.lastModified() }.thenByDescending { it.name })
        keep.drop(KEEP).forEach { it.delete() }
    }

    companion object {
        const val KEEP = 5
        /** 渲染进程死亡事件保留份数（一次死亡风暴会产生多条，20 份约够记几次风暴）。 */
        const val RENDER_GONE_KEEP = 20
        const val SETTING_LABEL = "崩溃日志"

        @Volatile
        var currentPageUrl: String? = null
            private set

        @Volatile
        var currentIsIncognito: Boolean = false
            private set

        /**
         * 由前台记下当前页地址，未捕获异常时只把域名写进日志。
         * 隐身进程或隐身标签：不记下页面（[currentPageUrl] 置空），崩溃时只写堆栈。
         */
        fun noteCurrentPage(url: String?, incognito: Boolean = false) {
            currentIsIncognito = incognito
            currentPageUrl = if (incognito) null else url
        }

        /**
         * 崩溃日志只保留当前页的主机名（域名），不要路径、查询、片段或用户信息。
         * 解析不到主机时整段丢掉，避免把路径写进去。
         */
        fun redactPageUrl(url: String?): String? {
            val raw = url?.trim()?.trim { it in "<>().,;" || it.code == 34 || it.code == 39 } ?: return null
            if (raw.isEmpty()) return null
            val host = runCatching { android.net.Uri.parse(raw).host }.getOrNull()
                ?: runCatching { java.net.URI(raw).host }.getOrNull()
            return host?.takeIf { it.isNotBlank() }
        }

        /** 把正文里出现的网址收成域名，并去掉 Cookie / Set-Cookie 的值。隐身模式不保留主机名。 */
        fun redactText(text: String, incognito: Boolean = false): String {
            var out = URL_IN_TEXT.replace(text) { match ->
                if (incognito) "[url]" else (redactPageUrl(match.value) ?: "[url]")
            }
            out = COOKIE_IN_TEXT.replace(out) { it.groupValues[1] + "[redacted]" }
            return out
        }

        // word-boundary + URL; trailing punctuation is stripped in redactPageUrl
        private val URL_IN_TEXT = Regex("""(?i)\b(?:https?|ftp|file)://[^\s<>"')]+""")
        private val COOKIE_IN_TEXT = Regex("""(?i)((?:set-)?cookie\s*[:=]\s*)[^\r\n]*""")

        fun dir(context: Context): File = File(context.applicationContext.filesDir, "crash-logs")

        fun get(context: Context): CrashLogStore = CrashLogStore(dir(context))

        fun deviceInfo(context: Context): String {
            val p = context.packageManager.getPackageInfo(context.packageName, 0)
            val version = p.versionName ?: "?"
            val code = if (Build.VERSION.SDK_INT >= 28) p.longVersionCode else @Suppress("DEPRECATION") p.versionCode.toLong()
            return buildString {
                appendLine("应用：落月 $version ($code)")
                appendLine("包名：${context.packageName}")
                appendLine("设备：${Build.MANUFACTURER} ${Build.MODEL}")
                appendLine("Android：${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                appendLine("指纹：${Build.FINGERPRINT}")
            }
        }

        /**
         * 安装进程级未捕获异常处理器。先前的处理器会在写完日志后被继续调用（系统默认会结束进程）。
         */
        fun install(context: Context) {
            val app = context.applicationContext
            val incognitoProcess = isIncognitoProcess(app)
            if (incognitoProcess) {
                currentIsIncognito = true
                currentPageUrl = null
            }
            val store = get(app)
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, error ->
                val incognito = incognitoProcess || currentIsIncognito
                runCatching {
                    store.record(
                        error,
                        deviceInfo(app),
                        pageUrl = if (incognito) null else currentPageUrl,
                        incognito = incognito,
                    )
                }
                previous?.uncaughtException(thread, error)
            }
        }

        /** 当前进程是否为 `:incognito`（与主进程共用 filesDir，故绝不可把隐身页地址写进去）。 */
        fun isIncognitoProcess(context: Context): Boolean {
            val name = context.applicationInfo.processName ?: return false
            return name.endsWith(com.seleneling.browser.incognito.IncognitoPolicy.PROCESS_NAME)
        }
    }
}
