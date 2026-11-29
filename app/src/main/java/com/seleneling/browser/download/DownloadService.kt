package com.seleneling.browser.download

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.seleneling.browser.MainActivity
import com.seleneling.browser.R

/**
 * 0.3.2：下载前台服务（dataSync）。只负责让进程在下载期间保持前台并显示通知：
 * 文件名 + 已下载 / 总大小（未知写「大小未知」）+ 进度条；没有进行中的下载就退出。
 */
class DownloadService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() { super.onCreate(); current = this }

    override fun onDestroy() { if (current === this) current = null; started = false; super.onDestroy() }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val downloader = InAppDownloader.get(this)
        val running = downloader.runningIds()
        val notification = progressNotification(this, running)
        runCatching {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, notification,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
            )
        }
        if (running.isEmpty()) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    companion object {
        const val CHANNEL_ID = "luoyue_downloads"
        const val CHANNEL_DONE_ID = "luoyue_downloads_done"
        const val NOTIFICATION_ID = 0x1d0
        @Volatile private var lastRefresh = 0L
        @Volatile private var started = false
        @Volatile private var current: DownloadService? = null
        private val main by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }

        /** 有下载在跑：启动 / 更新前台服务通知（节流）；没有了：服务自己退出。 */
        fun refresh(context: Context) {
            val app = context.applicationContext
            val running = InAppDownloader.get(app).runningIds()
            val now = android.os.SystemClock.uptimeMillis()
            if (running.isNotEmpty() && started && now - lastRefresh < 900) return
            lastRefresh = now
            if (running.isEmpty()) {
                if (started) {
                    started = false
                    main.post {
                        current?.let { svc ->
                            ServiceCompat.stopForeground(svc, ServiceCompat.STOP_FOREGROUND_REMOVE)
                            svc.stopSelf()
                        }
                    }
                }
                return
            }
            ensureChannels(app)
            if (!started) {
                started = true
                runCatching { ContextCompat.startForegroundService(app, Intent(app, DownloadService::class.java)) }
                    .onFailure { started = false }
            } else {
                runCatching { app.getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, progressNotification(app, running)) }
            }
        }

        /** 完成 / 失败各发一条普通通知（点开进下载页）。 */
        fun notifyFinished(context: Context, item: DownloadItem) {
            val allow = runCatching {
                com.seleneling.browser.settings.SettingsStore.get(context).current.notifyOnDownloadComplete
            }.getOrDefault(true)
            if (!allow) return
            val app = context.applicationContext
            ensureChannels(app)
            val ok = item.status == DownloadStatus.COMPLETED
            val n = NotificationCompat.Builder(app, CHANNEL_DONE_ID)
                .setSmallIcon(if (ok) R.drawable.msr_download else R.drawable.msr_error)
                .setContentTitle(if (ok) "已下载 · ${item.fileName}" else "下载失败 · ${item.fileName}")
                .setContentText(if (ok) "${DownloadPresentation.formatBytes(item.downloadedBytes)} · 已保存到 下载/落月" else item.failureReason ?: "下载失败")
                .setContentIntent(openDownloadsIntent(app))
                .setAutoCancel(true)
                .build()
            runCatching { app.getSystemService(NotificationManager::class.java).notify(item.id.hashCode(), n) }
        }

        fun progressNotification(context: Context, running: Set<String>): Notification {
            ensureChannels(context)
            val store = PrefsDownloadStore.get(context)
            val items = running.mapNotNull { store.get(it) }
            val first = items.firstOrNull()
            val b = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.msr_download)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(openDownloadsIntent(context))
            if (first == null) return b.setContentTitle("落月下载").build()
            val total = first.totalBytes?.takeIf { it > 0 }
            val speed = DownloadSpeedTracker.view(first, store.all()).bytesPerSec
            val sizes = if (total != null) "${DownloadPresentation.formatBytes(first.downloadedBytes)} / ${DownloadPresentation.formatBytes(total)}"
            else "${DownloadPresentation.formatBytes(first.downloadedBytes)} · 大小未知"
            val rate = speed?.let { " · ${DownloadSpeeds.formatRate(it)}" }.orEmpty()
            b.setContentTitle(first.fileName)
                .setContentText(if (items.size > 1) "$sizes$rate · 另有 ${items.size - 1} 个下载" else sizes + rate)
            if (total != null) b.setProgress(1000, ((first.downloadedBytes * 1000) / total).toInt().coerceIn(0, 1000), false)
            else b.setProgress(0, 0, true)
            return b.build()
        }

        fun openDownloadsIntent(context: Context): PendingIntent = PendingIntent.getActivity(
            context, 17,
            Intent(context, MainActivity::class.java).setAction(ACTION_SHOW_DOWNLOADS).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        const val ACTION_SHOW_DOWNLOADS = "com.seleneling.browser.SHOW_DOWNLOADS"

        private fun ensureChannels(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val nm = context.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, "下载进度", NotificationManager.IMPORTANCE_LOW))
            }
            if (nm.getNotificationChannel(CHANNEL_DONE_ID) == null) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL_DONE_ID, "下载完成", NotificationManager.IMPORTANCE_DEFAULT))
            }
        }
    }
}
