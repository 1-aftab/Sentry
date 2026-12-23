package com.aesterisks.sentry.data.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.aesterisks.sentry.R
import com.aesterisks.sentry.data.prefs.SentryPreferences

/** Home-screen pause widget: shows auto-reply state and toggles it in one tap. */
class SentryWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        SentryPreferences.init(context.applicationContext)
        appWidgetIds.forEach { id ->
            appWidgetManager.updateAppWidget(id, buildViews(context, appWidgetManager, id))
        }
    }

    companion object {
        fun buildViews(
            context: Context,
            manager: AppWidgetManager,
            widgetId: Int,
        ): RemoteViews {
            SentryPreferences.init(context.applicationContext)
            val on = SentryPreferences.autoReplyEnabled.value
            val views = RemoteViews(context.packageName, R.layout.sentry_widget)
            views.setTextViewText(
                R.id.widget_status,
                if (on) "Auto-reply on — ready to text back" else "Auto-reply off",
            )
            views.setTextViewText(R.id.widget_toggle, if (on) "Pause" else "Turn on")
            val intent = Intent(context, SentryWidgetToggleReceiver::class.java)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            val pi = PendingIntent.getBroadcast(
                context,
                widgetId,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_toggle, pi)
            views.setOnClickPendingIntent(R.id.widget_root, pi)
            return views
        }

        fun updateAll(context: Context) {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, SentryWidgetProvider::class.java))
            if (ids.isEmpty()) return
            val views = buildViews(context, mgr, ids[0])
            ids.forEach { mgr.updateAppWidget(it, views) }
        }
    }
}
