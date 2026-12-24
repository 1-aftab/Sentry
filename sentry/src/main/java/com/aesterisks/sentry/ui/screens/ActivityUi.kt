package com.aesterisks.sentry.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import com.aesterisks.sentry.data.activity.EventType
import com.aesterisks.sentry.data.activity.QuotaClock
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The current time, updated every second while the screen is visible. */
@Composable
internal fun rememberNow(): State<Long> {
    val now = remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now.longValue = System.currentTimeMillis()
            delay(1_000L - now.longValue % 1_000L)
        }
    }
    return now
}

internal fun clockTime(ms: Long): String = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(ms))

internal fun countdown(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%dh %02dm %02ds".format(s / 3600, s / 60 % 60, s % 60)
}

/** A quota day runs from midday to midday in India, so it is named by the local date it starts on. */
internal fun dayTitle(day: String): String {
    val start = QuotaClock.range(day)?.first ?: return day
    return SimpleDateFormat("EEE, d MMM", Locale.getDefault()).format(Date(start))
}

internal fun daySpan(day: String): String {
    val range = QuotaClock.range(day) ?: return ""
    val format = SimpleDateFormat("d MMM, h:mm a", Locale.getDefault())
    return "${format.format(Date(range.first))} to ${format.format(Date(range.last + 1))}"
}

internal fun eventLabel(type: String): String = when (type) {
    EventType.AI_REPLY -> "AI reply"
    EventType.FALLBACK_REPLY -> "Fallback reply"
    EventType.SAFETY_REPLY -> "Deflected"
    EventType.API_REQUEST -> "API request"
    EventType.BACKUP_REQUEST -> "Backup AI request"
    EventType.FLAGGED -> "Flagged"
    EventType.SAFETY_BLOCKED -> "Left for you"
    EventType.SKIPPED -> "Skipped"
    EventType.SEND_FAILED -> "Not answered"
    EventType.VOICE_CALL -> "Voice call"
    else -> type
}

internal fun dateTime(ms: Long): String = SimpleDateFormat("d MMM, h:mm a", Locale.getDefault()).format(Date(ms))
