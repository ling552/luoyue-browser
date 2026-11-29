package com.seleneling.browser

import android.app.Application
import com.seleneling.browser.crash.CrashLogStore
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 进程入口：安装未捕获异常日志（主进程与 `:incognito` 都会走到这里）。
 */
class LuoYueApplication : Application() {
    val appScope: CoroutineScope by lazy {
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + CoroutineExceptionHandler { _, e ->
            runCatching {
                val incognito = CrashLogStore.isIncognitoProcess(this) || CrashLogStore.currentIsIncognito
                CrashLogStore.get(this).record(
                    e,
                    CrashLogStore.deviceInfo(this),
                    pageUrl = if (incognito) null else CrashLogStore.currentPageUrl,
                    incognito = incognito,
                )
            }
        })
    }

    override fun onCreate() {
        super.onCreate()
        CrashLogStore.install(this)
        // 广告拦截：订阅解析和更新都放到 IO，避免 onCreate 卡住主线程。
        val app = this
        appScope.launch(Dispatchers.IO) {
            runCatching {
                val engine = com.seleneling.browser.privacy.adblock.AdblockEngine.get(app)
                engine.checkUpdatesIfDue(appScope, onWifi = com.seleneling.browser.privacy.adblock.AdblockCatalog.isWifi(app))
            }
        }
    }
}
