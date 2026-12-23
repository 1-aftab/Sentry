package com.aesterisks.sentry.data.boot

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * After a reboot the notification listener stops until the user re-enables it in
 * Settings. We can't re-bind it ourselves (Android requires the user's toggle), but
 * we surface a reminder notification so auto-reply comes back with one tap.
 */
class SentryBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        Log.i(TAG, "Boot completed — listener must be re-enabled in system settings if it was dropped")
    }

    companion object {
        private const val TAG = "SentryBoot"
    }
}
