package com.aesterisks.sentry.ui.screens

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aesterisks.sentry.theme.Ink
import com.aesterisks.sentry.ui.components.JCard
import com.aesterisks.sentry.ui.components.JHint
import java.util.Locale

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

/** Multi-choice chip grid (supported apps). */
@Composable
fun FlowCheckRow(
    options: List<Pair<String, String>>,
    selected: Set<String>,
    onToggle: (String, Boolean) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        options.chunked(2).forEach { rowItems ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                rowItems.forEach { (pkg, label) ->
                    val on = pkg in selected
                    Text(
                        (if (on) "✓ " else "") + label,
                        color = if (on) Ink.onAccent else Ink.text2,
                        fontSize = 13.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (on) Ink.accent else Ink.fill)
                            .border(
                                BorderStroke(1.dp, if (on) Ink.accent else Ink.cardBorder),
                                RoundedCornerShape(8.dp),
                            )
                            .clickable { onToggle(pkg, !on) }
                            .padding(vertical = 8.dp),
                    )
                }
                if (rowItems.size == 1) Spacer(Modifier.weight(1f))
            }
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

/** Battery exemption + OEM autostart guidance (used by System Authorizations). */
@Composable
fun KeepAliveCard() {
    val context = LocalContext.current
    val pm = remember(context) {
        context.getSystemService(Context.POWER_SERVICE) as PowerManager
    }
    var ignoring by remember {
        mutableStateOf(pm.isIgnoringBatteryOptimizations(context.packageName))
    }
    val manufacturer = remember { Build.MANUFACTURER.lowercase(Locale.ROOT) }
    val autostartComponent = remember(manufacturer) { oemAutostartComponent(manufacturer) }

    JCard(title = "BACKGROUND SURVIVAL") {
        if (!ignoring) {
            Button(
                onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                Uri.parse("package:${context.packageName}")
                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }.onFailure {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:${context.packageName}")
                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                    ignoring = pm.isIgnoringBatteryOptimizations(context.packageName)
                },
                colors = ButtonDefaults.buttonColors(containerColor = Ink.accent, contentColor = Ink.onAccent),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Allow unrestricted battery") }
            JHint("Without this the phone may pause replies when the screen is off.")
        } else {
            JHint("Battery: unrestricted — good.")
        }

        if (autostartComponent != null) {
            ApprovalButton("Open auto-start settings") {
                val primary = Intent().setComponent(autostartComponent)
                val fallback = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:${context.packageName}")
                )
                runCatching {
                    context.startActivity(primary.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }.onFailure {
                    runCatching {
                        context.startActivity(fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }
            }
            JHint("Your phone ($manufacturer) kills background apps unless Sentry has auto-start on.")
        }
    }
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
