package com.aesterisks.sentry.data.activity

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.aesterisks.sentry.MainActivity
import com.aesterisks.sentry.R
import com.aesterisks.sentry.data.boot.SentryBootReceiver
import com.aesterisks.sentry.data.prefs.SentryPreferences
import java.util.Calendar
import java.util.TimeZone

/** The daily report notification: one per finished quota day, at the time the user picked. */
object DailyReport {
    private const val TAG = "SentryReport"
    private const val CHANNEL_ID = "sentry_daily_report"
    private const val NOTIFICATION_ID = 45
    const val EXTRA_DAY = "sentry_report_day"

    /**
     * Sends the report if its time has come, then sets the next alarm. Safe to call at any time:
     * the database allows only one notification per quota day. A report missed while the phone
     * was off is sent on the next start.
     */
    suspend fun run(context: Context) {
        runCatching { sendIfDue(context) }.onFailure { Log.e(TAG, "report failed", it) }
        runCatching { ActivityLog.purgeOld() }
        schedule(context)
    }

    /** Applies a new time or switch. The first report comes at the next slot, not immediately. */
    fun update(context: Context, enabled: Boolean, minuteOfDay: Int) {
        SentryPreferences.reportSince.set(System.currentTimeMillis())
        SentryPreferences.reportTime.set(minuteOfDay)
        SentryPreferences.reportEnabled.set(enabled)
        schedule(context)
    }

    private suspend fun sendIfDue(context: Context) {
        if (!SentryPreferences.reportEnabled.value) return
        val now = System.currentTimeMillis()
        val slot = lastSlot(now, SentryPreferences.reportTime.value)
        if (slot <= SentryPreferences.reportSince.value) return
        val notifications = NotificationManagerCompat.from(context)
        if (!notifications.areNotificationsEnabled()) return

        ActivityLog.awaitReady()
        val day = QuotaClock.lastCompletedDay(slot)
        if (ActivityLog.dao.insert(DailyReportRow(day, now)) == -1L) return
        val stats = DayStats.from(ActivityLog.dao.counts(day))
        notifications.notify(NOTIFICATION_ID, build(context, day, stats))
    }

    private fun build(context: Context, day: String, stats: DayStats) =
        NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Daily report")
            .setContentText(summary(stats))
            .setStyle(NotificationCompat.BigTextStyle().bigText(summary(stats)))
            .setContentIntent(
                PendingIntent.getActivity(
                    context, 12,
                    Intent(context, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        .putExtra(EXTRA_DAY, day),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            .setAutoCancel(true)
            // Its own group: a tap on a mixed group would open the app instead of the report.
            .setGroup(CHANNEL_ID)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .also { createChannel(context) }
            .build()

    fun summary(s: DayStats): String {
        if (s.isEmpty) return "No activity recorded."
        fun n(count: Int, one: String, many: String) = "$count ${if (count == 1) one else many}"
        return listOfNotNull(
            n(s.aiReplies, "AI reply", "AI replies"),
            n(s.apiRequests, "API request", "API requests"),
            n(s.fallbackReplies, "fallback reply", "fallback replies").takeIf { s.fallbackReplies > 0 },
            n(s.failedAttempts, "failed attempt", "failed attempts").takeIf { s.failedAttempts > 0 },
            n(s.flagged, "flagged message", "flagged messages").takeIf { s.flagged > 0 },
            "${s.skipped} skipped".takeIf { s.skipped > 0 },
            "${s.safetyBlocked} left for you".takeIf { s.safetyBlocked > 0 },
            "${s.sendFailed} not answered".takeIf { s.sendFailed > 0 },
        ).joinToString(" · ")
    }

    private fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Daily report", NotificationManager.IMPORTANCE_DEFAULT),
        )
    }

    /** The alarm also applies the retention setting, so it stays on when the report is off. */
    @SuppressLint("MissingPermission")
    private fun schedule(context: Context) {
        val alarms = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val at = nextSlot(System.currentTimeMillis(), SentryPreferences.reportTime.value)
        val intent = PendingIntent.getBroadcast(
            context, 13, Intent(context, SentryBootReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        runCatching {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
        }.onFailure {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
        }
    }

    /** The most recent moment the clock showed [minuteOfDay]. */
    fun lastSlot(now: Long, minuteOfDay: Int, zone: TimeZone = TimeZone.getDefault()): Long {
        val slot = slotOn(now, minuteOfDay, zone)
        if (slot.timeInMillis > now) slot.add(Calendar.DAY_OF_MONTH, -1)
        return slot.timeInMillis
    }

    fun nextSlot(now: Long, minuteOfDay: Int, zone: TimeZone = TimeZone.getDefault()): Long {
        val slot = slotOn(now, minuteOfDay, zone)
        if (slot.timeInMillis <= now) slot.add(Calendar.DAY_OF_MONTH, 1)
        return slot.timeInMillis
    }

    private fun slotOn(now: Long, minuteOfDay: Int, zone: TimeZone): Calendar = Calendar.getInstance(zone).apply {
        timeInMillis = now
        set(Calendar.HOUR_OF_DAY, minuteOfDay / 60)
        set(Calendar.MINUTE, minuteOfDay % 60)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
}
