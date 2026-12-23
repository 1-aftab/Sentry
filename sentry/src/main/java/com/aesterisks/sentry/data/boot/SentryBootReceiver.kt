package com.aesterisks.sentry.data.boot

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.aesterisks.sentry.data.activity.DailyReport
import com.aesterisks.sentry.data.service.ListenerGuard
import com.aesterisks.sentry.data.service.SentryForegroundService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Runs for the daily report alarm and the regular connection check, and after a reboot, an app
 * update or a clock or timezone change, all of which can cancel or move those alarms.
 */
class SentryBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                SentryForegroundService.sync(app)
                ListenerGuard.checkNow(app)
                DailyReport.run(app)
            } finally {
                pending.finish()
            }
        }
    }
}
