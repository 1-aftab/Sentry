package com.aesterisks.sentry.ui.screens

import android.content.ComponentName
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aesterisks.sentry.theme.Ink
import com.aesterisks.sentry.ui.components.JHint

/** Flat pill CTA — white for primary, red for destructive. No outlines. */
@Composable
fun ApprovalButton(label: String, danger: Boolean = false, onClick: () -> Unit) {
    Text(
        label,
        color = if (danger) Color.White else Ink.bg,
        fontSize = 13.5.sp,
        fontWeight = FontWeight.SemiBold,
        softWrap = false,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (danger) Ink.danger else Ink.text)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 9.dp),
    )
}

/** Segmented single-choice row (group mode, tone …). */
@Composable
fun SegmentedRow(options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        options.forEach { (key, label) ->
            val isSel = key == selected
            Text(
                label,
                color = if (isSel) Ink.onAccent else Ink.text2,
                fontSize = 13.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isSel) Ink.accent else Ink.fill)
                    .border(
                        BorderStroke(1.dp, if (isSel) Ink.accent else Ink.cardBorder),
                        RoundedCornerShape(8.dp),
                    )
                    .clickable { onSelect(key) }
                    .padding(vertical = 8.dp),
            )
        }
    }
}

/** Hour stepper for quiet-hours window. */
@Composable
fun HourPicker(label: String, hour: Int, onChange: (Int) -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        JHint("$label: ${String.format("%02d:00", hour)}")
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                "−", color = Ink.text, fontSize = 16.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(Ink.fill)
                    .border(BorderStroke(1.dp, Ink.cardBorder), RoundedCornerShape(6.dp))
                    .clickable { onChange((hour + 23) % 24) }
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            )
            Text(
                "+", color = Ink.text, fontSize = 16.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(Ink.fill)
                    .border(BorderStroke(1.dp, Ink.cardBorder), RoundedCornerShape(6.dp))
                    .clickable { onChange((hour + 1) % 24) }
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }
    }
}

/** "Everyone" or "Everyone except 3", for the People row. */
fun peopleLabel(excluded: Int): String = if (excluded == 0) "Everyone" else "Everyone except $excluded"

/** The quiet-hours window as one short line. */
@Composable
fun quietHoursLabel(): String {
    val on by com.aesterisks.sentry.data.prefs.SentryPreferences.scheduleEnabled.state.collectAsState()
    val start by com.aesterisks.sentry.data.prefs.SentryPreferences.scheduleStart.state.collectAsState()
    val end by com.aesterisks.sentry.data.prefs.SentryPreferences.scheduleEnd.state.collectAsState()
    return if (on) "%02d:00 to %02d:00".format(start, end) else "Off"
}

/** Best-effort OEM autostart screens; null when the brand has no known panel. */
fun oemAutostartComponent(manufacturer: String): ComponentName? = when {
    manufacturer.contains("xiaomi") || manufacturer.contains("redmi") ||
        manufacturer.contains("poco") ->
        ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")
    manufacturer.contains("vivo") ->
        ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity")
    manufacturer.contains("oppo") || manufacturer.contains("realme") || manufacturer.contains("oneplus") ->
        ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity")
    manufacturer.contains("huawei") || manufacturer.contains("honor") ->
        ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity")
    manufacturer.contains("meizu") ->
        ComponentName("com.meizu.safe", "com.meizu.safe.permission.SmartBGActivity")
    else -> null
}
