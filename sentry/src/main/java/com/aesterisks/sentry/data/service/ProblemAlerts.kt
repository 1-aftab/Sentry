package com.aesterisks.sentry.data.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.aesterisks.sentry.MainActivity
import com.aesterisks.sentry.R
import com.aesterisks.sentry.SentryApp
import com.aesterisks.sentry.data.activity.QuotaClock
import com.aesterisks.sentry.data.ai.Providers
import com.aesterisks.sentry.data.prefs.SentryPreferences
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Tells the user when Sentry can't do its job, instead of going quiet. Each problem is announced
 * once, stays announced across restarts, and disappears by itself when it is solved.
 */
object ProblemAlerts {
    private const val CHANNEL_ID = "sentry_problems"
    const val EXTRA_SCREEN = "sentry_screen"
    const val SCREEN_PERMISSIONS = "permissions"
    const val SCREEN_AI = "ai"

    enum class Problem(val id: Int, val screen: String) {
        LISTENER(46, SCREEN_PERMISSIONS),
        GEMINI(47, SCREEN_AI),
        QUOTA(48, SCREEN_AI),
    }

    fun accessMissing() = raise(
        Problem.LISTENER, "access", "Sentry can't see your messages",
        "Notification access is off, so nobody gets a reply. Tap to turn it on.",
    )

    fun disconnected() = raise(
        Problem.LISTENER, "connection", "Sentry is disconnected",
        "Android stopped passing on your notifications. Sentry keeps trying. If this stays, turn notification access off and on again.",
    )

    fun keyRejected(keyTag: String) = raise(
        Problem.GEMINI, "key $keyTag", "Your Gemini key stopped working",
        "Google rejected it, so ${withoutGemini()}. Tap to change the key.",
    )

    private fun withoutGemini() =
        if (Providers.usable.isEmpty()) "Sentry can't answer messages" else "only your backup providers answer messages"

    fun modelsMissing(models: List<String>) = raise(
        Problem.GEMINI, "models ${models.joinToString()}", "Gemini models are not available",
        "Google no longer offers the models Sentry uses, so ${withoutGemini()}. Tap to choose others.",
    )

    /** Not a problem while a backup provider can take over. */
    fun quotaUsedUp() {
        if (Providers.usable.isNotEmpty()) return
        val now = System.currentTimeMillis()
        val reset = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(QuotaClock.nextReset(now)))
        raise(
            Problem.QUOTA, QuotaClock.dayKey(now), "Gemini quota used up for today",
            "Sentry can't answer messages until the quota resets at $reset. It tells you which ones it left.",
        )
    }

    @Synchronized
    private fun raise(problem: Problem, signature: String, title: String, text: String) {
        val context = SentryApp.appContext ?: return
        if (!SentryPreferences.problemAlerts.value) return
        val open = saved()
        if (open.optString(problem.name) == signature) return
        val notifications = NotificationManagerCompat.from(context)
        if (!notifications.areNotificationsEnabled()) return
        SentryPreferences.openAlerts.set(open.put(problem.name, signature).toString())

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Problems", NotificationManager.IMPORTANCE_DEFAULT)
                    .apply { description = "When Sentry can't see messages or can't use Gemini" },
            )
        }
        val openScreen = PendingIntent.getActivity(
            context, problem.id,
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(EXTRA_SCREEN, problem.screen),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        runCatching {
            notifications.notify(
                problem.id,
                NotificationCompat.Builder(context, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                    .setContentIntent(openScreen)
                    .setAutoCancel(true)
                    .setGroup("$CHANNEL_ID.${problem.id}")
                    .build(),
            )
        }
    }

    @Synchronized
    fun clear(problem: Problem) {
        val open = saved()
        if (!open.has(problem.name)) return
        open.remove(problem.name)
        SentryPreferences.openAlerts.set(open.toString())
        SentryApp.appContext?.let { NotificationManagerCompat.from(it).cancel(problem.id) }
    }

    fun clearAll() = Problem.entries.forEach(::clear)

    private fun saved(): JSONObject =
        runCatching { JSONObject(SentryPreferences.openAlerts.value) }.getOrElse { JSONObject() }
}
