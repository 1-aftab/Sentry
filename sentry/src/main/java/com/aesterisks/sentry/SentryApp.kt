package com.aesterisks.sentry

import android.app.Application
import android.content.Context
import com.aesterisks.sentry.data.activity.ActivityLog
import com.aesterisks.sentry.data.activity.DailyReport
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.data.automation.LiveFeed
import com.aesterisks.sentry.data.service.ListenerGuard
import com.aesterisks.sentry.data.service.SentryForegroundService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Initializes preferences once, early, so any thread can read them. */
class SentryApp : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate() {
        super.onCreate()
        SentryPreferences.init(this)
        ActivityLog.init(this)
        // Android drops alarms when an app is force-stopped or updated, so set it on every start.
        appScope.launch(Dispatchers.IO) { DailyReport.run(this@SentryApp) }
        appScope.launch(Dispatchers.IO) { LiveFeed.load() }
        appScope.launch { ListenerGuard.watch(this@SentryApp) }
        // Background protection: the foreground service (with its Pause action)
        // starts/stops with the auto-reply switch, on every process start.
        appScope.launch {
            SentryPreferences.autoReplyEnabled.state.collect {
                SentryForegroundService.sync(this@SentryApp)
            }
        }
    }

    companion object {
        @Volatile
        var appContext: Context? = null
            private set
    }

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        appContext = base
    }
}
