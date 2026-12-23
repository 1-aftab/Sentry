package com.aesterisks.sentry.data.service

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.util.Log
import com.aesterisks.sentry.data.automation.SentryAutoReplyManager
import com.aesterisks.sentry.data.automation.SentryNotificationListener
import com.aesterisks.sentry.data.boot.SentryBootReceiver
import com.aesterisks.sentry.data.prefs.SentryPreferences
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine

/** Keeps Sentry connected to Android's notifications for as long as auto-reply is on. */
object ListenerGuard {
    private const val TAG = "SentryGuard"
    private const val CHECK_EVERY_MS = 20 * 60_000L
    private const val ALERT_AFTER_MS = 3 * 60_000L
    private val WAITS_MS = longArrayOf(20_000, 40_000, 60_000, 60_000, 5 * 60_000)

    /** Runs for the life of the process. */
    suspend fun watch(context: Context) {
        combine(SentryPreferences.autoReplyEnabled.state, SentryAutoReplyManager.listenerConnected) { on, connected ->
            on to connected
        }.collectLatest { (on, connected) ->
            scheduleCheck(context, on)
            if (!on || connected) {
                ProblemAlerts.clear(ProblemAlerts.Problem.LISTENER)
                return@collectLatest
            }
            val since = SystemClock.elapsedRealtime()
            // Android normally connects by itself within a few seconds of the app starting.
            delay(10_000)
            var attempt = 0
            while (true) {
                if (!SentryAutoReplyManager.isNotificationListenerEnabled(context)) {
                    ProblemAlerts.accessMissing()
                } else {
                    reconnect(context, nudge = attempt > 0)
                    if (SystemClock.elapsedRealtime() - since > ALERT_AFTER_MS) ProblemAlerts.disconnected()
                }
                delay(WAITS_MS[attempt.coerceAtMost(WAITS_MS.lastIndex)])
                attempt++
            }
        }
    }

    /** One attempt, for the regular check that also runs while the phone sleeps. */
    fun checkNow(context: Context) {
        val on = SentryPreferences.autoReplyEnabled.value
        scheduleCheck(context, on)
        if (on && !SentryAutoReplyManager.listenerConnected.value &&
            SentryAutoReplyManager.isNotificationListenerEnabled(context)
        ) {
            reconnect(context, nudge = true)
        }
    }

    private fun reconnect(context: Context, nudge: Boolean) {
        Log.w(TAG, "not connected, asking Android again")
        runCatching {
            NotificationListenerService.requestRebind(ComponentName(context, SentryNotificationListener::class.java))
        }
        if (nudge) nudge(context)
    }

    /**
     * Android looks at its listeners again whenever a part of an app is switched on or off. Switching
     * the unused [NudgeReceiver] triggers that without touching the listener, which could lose its access.
     */
    private fun nudge(context: Context) {
        runCatching {
            val part = ComponentName(context, NudgeReceiver::class.java)
            val on = context.packageManager.getComponentEnabledSetting(part) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            context.packageManager.setComponentEnabledSetting(
                part,
                if (on) PackageManager.COMPONENT_ENABLED_STATE_DISABLED else PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP,
            )
        }.onFailure { Log.w(TAG, "nudge failed", it) }
    }

    /** Also starts Sentry again if the phone's battery saver killed it. */
    @SuppressLint("MissingPermission")
    private fun scheduleCheck(context: Context, on: Boolean) {
        val alarms = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = PendingIntent.getBroadcast(
            context, 14, Intent(context, SentryBootReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        runCatching {
            if (on) {
                alarms.setAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + CHECK_EVERY_MS, intent,
                )
            } else {
                alarms.cancel(intent)
            }
        }
    }
}

/** Does nothing. See [ListenerGuard]. */
class NudgeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Unit
}
