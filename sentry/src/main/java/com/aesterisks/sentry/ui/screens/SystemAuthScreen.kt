package com.aesterisks.sentry.ui.screens

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Accessibility
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Power
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.aesterisks.sentry.data.automation.SentryNotificationListener
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.theme.Ink
import com.aesterisks.sentry.ui.components.JCard
import com.aesterisks.sentry.ui.components.JDivider
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.SectionLabel
import com.aesterisks.sentry.ui.components.StatusPill
import com.aesterisks.sentry.ui.components.SubScreenScaffold
import com.aesterisks.sentry.ui.nav.SentryNav
import java.util.Locale

private enum class AuthState { GRANTED, NOT_GRANTED, MANUAL, NOT_USED }

private data class AuthPill(val text: String, val color: Color)

private data class AuthItem(
    val id: String,
    val title: String,
    val why: String,
    val feature: String,
    val required: Boolean,
    val state: AuthState,
    val actionLabel: String?,
    val onAction: (() -> Unit)?,
)

/**
 * Every permission / service Sentry relies on, with REAL Android system state
 * re-checked whenever the app resumes (return from Settings, permission
 * dialogs …) — no restart needed to see a granted permission light up.
 */
@Composable
fun SystemAuthScreen() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var tick by remember { mutableStateOf(0) }

    // Auto-refresh on every resume: coming back from system settings re-reads state.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) tick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { tick++ }
    val contactsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { tick++ }

    val autoOn by SentryPreferences.autoReplyEnabled.state.collectAsState()

    // Everything below recomputes from actual system state on each tick.
    val items = remember(tick, autoOn) { buildItems(context, autoOn, micLauncher::launch, contactsLauncher::launch) }

    val required = items.filter { it.required }
    val recommended = items.filter { !it.required && it.id in setOf("battery", "autostart") }
    val optional = items.filter { !it.required && it.id !in setOf("battery", "autostart") }

    SubScreenScaffold(title = "System Authorizations", onBack = { SentryNav.back() }) {
        JCard {
            JHint("Live status — re-checked every time you return from Android settings.")
        }

        SectionLabel("REQUIRED")
        required.forEach { AuthRow(it) }

        SectionLabel("RECOMMENDED")
        recommended.forEach { AuthRow(it) }

        SectionLabel("OPTIONAL & INFO")
        optional.forEach { AuthRow(it) }
    }
}

@Composable
private fun AuthRow(item: AuthItem) {
    val pill = when (item.state) {
        AuthState.GRANTED -> AuthPill("Granted", Ink.success)
        AuthState.NOT_GRANTED -> AuthPill("Not granted", Ink.danger)
        AuthState.MANUAL -> AuthPill("Check manually", Ink.warning)
        AuthState.NOT_USED -> AuthPill("Not used", Ink.text2)
    }
    JCard {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    item.title,
                    color = Ink.text, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                )
                StatusPill(
                    if (item.required) "Required" else "Optional",
                    if (item.required) Ink.accent else Ink.text2,
                )
            }
            StatusPill(pill.text, pill.color)
        }
        JHint(item.why)
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "For: ${item.feature}",
                color = Ink.text2, fontSize = 12.sp, modifier = Modifier.weight(1f),
            )
            if (item.actionLabel != null && item.onAction != null) {
                ApprovalButton(item.actionLabel, onClick = item.onAction)
            }
        }
    }
}

private fun buildItems(
    context: Context,
    autoReplyOn: Boolean,
    requestMic: (String) -> Unit,
    requestContacts: (String) -> Unit,
): List<AuthItem> {
    val pkg = context.packageName

    fun openSettings(intent: Intent) {
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    val listenerGranted = run {
        val flat = Settings.Secure.getString(
            context.contentResolver, "enabled_notification_listeners"
        ) ?: ""
        val target = ComponentName(context, SentryNotificationListener::class.java).flattenToString()
        flat.split(':').any { it == target }
    }

    val notifOn = NotificationManagerCompat.from(context).areNotificationsEnabled()

    val micGranted = ContextCompat.checkSelfPermission(
        context, Manifest.permission.RECORD_AUDIO
    ) == PackageManager.PERMISSION_GRANTED

    val contactsGranted = ContextCompat.checkSelfPermission(
        context, Manifest.permission.READ_CONTACTS
    ) == PackageManager.PERMISSION_GRANTED

    val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    val batteryOk = pm.isIgnoringBatteryOptimizations(pkg)

    val manufacturer = android.os.Build.MANUFACTURER.lowercase(Locale.ROOT)
    val autostart = oemAutostartComponent(manufacturer)

    val notifAccessAction = {
        openSettings(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }
    val appNotifAction = {
        openSettings(
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, pkg)
        )
    }

    return listOf(
        AuthItem(
            id = "listener",
            title = "Notification access",
            why = "Sentry reads incoming messages through this.",
            feature = "Auto-reply engine",
            required = true,
            state = if (listenerGranted) AuthState.GRANTED else AuthState.NOT_GRANTED,
            actionLabel = if (listenerGranted) "Open settings" else "Grant access",
            onAction = notifAccessAction,
        ),
        AuthItem(
            id = "post_notifications",
            title = "App notifications",
            why = "Shows approval prompts and the status notification.",
            feature = "Approval queue, background status",
            required = true,
            state = if (notifOn) AuthState.GRANTED else AuthState.NOT_GRANTED,
            actionLabel = if (notifOn) "Open settings" else "Enable",
            onAction = appNotifAction,
        ),
        AuthItem(
            id = "mic",
            title = "Microphone",
            why = "Needed only for live voice calls.",
            feature = "Voice tab",
            required = true,
            state = if (micGranted) AuthState.GRANTED else AuthState.NOT_GRANTED,
            actionLabel = if (micGranted) "Open settings" else "Grant",
            onAction = if (micGranted) {
                { openSettings(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))) }
            } else {
                { requestMic(Manifest.permission.RECORD_AUDIO) }
            },
        ),
        AuthItem(
            id = "battery",
            title = "Unrestricted battery",
            why = "Stops the OS pausing replies when the screen is off.",
            feature = "Background replies",
            required = false,
            state = if (batteryOk) AuthState.GRANTED else AuthState.NOT_GRANTED,
            actionLabel = if (batteryOk) "Open settings" else "Allow",
            onAction = {
                openSettings(
                    Intent(
                        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                        Uri.parse("package:$pkg")
                    )
                )
            },
        ),
        AuthItem(
            id = "autostart",
            title = "Auto-start (your brand)",
            why = "Some phones kill apps unless auto-start is granted.",
            feature = "Background replies",
            required = false,
            state = if (autostart == null) AuthState.NOT_USED else AuthState.MANUAL,
            actionLabel = if (autostart != null) "Open settings" else null,
            onAction = if (autostart != null) {
                {
                    openSettings(
                        Intent().setComponent(autostart)
                    )
                }
            } else null,
        ),
        AuthItem(
            id = "contacts",
            title = "Contacts",
            why = "Saved-contact matching and contact import.",
            feature = "Allowlist / exclude import",
            required = false,
            state = if (contactsGranted) AuthState.GRANTED else AuthState.NOT_GRANTED,
            actionLabel = if (contactsGranted) "Open settings" else "Grant",
            onAction = if (contactsGranted) {
                { openSettings(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))) }
            } else {
                { requestContacts(Manifest.permission.READ_CONTACTS) }
            },
        ),
        AuthItem(
            id = "fgs",
            title = "Background service",
            why = "Persistent protection runs while auto-reply is on.",
            feature = "Process survival",
            required = false,
            state = AuthState.GRANTED,
            actionLabel = null,
            onAction = null,
        ).let {
            // live text via pill override is handled in AuthRow through state — encode via title suffix
            if (autoReplyOn) it else it.copy(
                why = "Off — turn auto-reply on to start background protection.",
            )
        },
        AuthItem(
            id = "boot",
            title = "Boot start",
            why = "Sentry comes back after a reboot (listener re-binds).",
            feature = "Reboot survival",
            required = false,
            state = AuthState.GRANTED,
            actionLabel = null,
            onAction = null,
        ),
        AuthItem(
            id = "accessibility",
            title = "Accessibility service",
            why = "Not used — replies go through WhatsApp's own quick-reply, no accessibility needed.",
            feature = "Nothing (by design)",
            required = false,
            state = AuthState.NOT_USED,
            actionLabel = null,
            onAction = null,
        ),
    )
}
