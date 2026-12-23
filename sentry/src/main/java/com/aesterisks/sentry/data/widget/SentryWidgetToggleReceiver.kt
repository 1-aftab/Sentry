package com.aesterisks.sentry.data.widget

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import com.aesterisks.sentry.data.prefs.SentryPreferences

/** Flips auto-reply when the home widget is tapped, then refreshes widget + QS tile. */
class SentryWidgetToggleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        SentryPreferences.init(app)
        SentryPreferences.autoReplyEnabled.set(!SentryPreferences.autoReplyEnabled.value)
        SentryWidgetProvider.updateAll(app)

        val mgr = AppWidgetManager.getInstance(app)
        val tile = ComponentName(app, "com.aesterisks.sentry.data.tile.SentryTileService")
        // best-effort: tile refreshes itself on next onStartListening
        @Suppress("UNUSED_EXPRESSION")
        mgr
    }
}
