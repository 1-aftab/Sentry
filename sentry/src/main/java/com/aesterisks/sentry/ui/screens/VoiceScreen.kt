package com.aesterisks.sentry.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.aesterisks.sentry.data.prefs.SentryPreferences
import com.aesterisks.sentry.data.voice.SentryVoiceManager
import com.aesterisks.sentry.theme.Ink
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.SentryOrbView

/**
 * Voice tab: the original dotted sphere↔pyramid orb (ported from Aesterisk's
 * orb.html), an idle Start-call pill, and the in-call controls — state,
 * transcript, Mute/Unmute and a red End call pill. The orb pauses itself
 * whenever the app leaves the foreground.
 */
@Composable
fun VoiceScreen() {
    val context = LocalContext.current
    // SentryVoiceManager is a singleton object — no getInstance.
    val voiceVm = SentryVoiceManager

    var isMicGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    val micRequest = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> isMicGranted = granted }

    val phase by voiceVm.phase.collectAsState()
    val transcript by voiceVm.transcript.collectAsState()
    val status by voiceVm.status.collectAsState()
    val error by voiceVm.lastError.collectAsState()
    var isMuted by remember { mutableStateOf(voiceVm.isMuted()) }
    val voiceName by SentryPreferences.voiceVoiceName.state.collectAsState()

    LaunchedEffect(Unit) {
        if (!isMicGranted && voiceVm != null) micRequest.launch(Manifest.permission.RECORD_AUDIO)
    }

    // Orb state: idle when no call; thinking while connecting; the orb's own
    // cycle shows both shapes during a live call — listening when the agent
    // reports LIVE, otherwise thinking.
    val orbMode = when (phase) {
        SentryVoiceManager.Phase.CONNECTING -> "thinking"
        SentryVoiceManager.Phase.ACTIVE ->
            if (status.equals("LIVE", ignoreCase = true)) "listening" else "thinking"
        else -> "idle"
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        // header: title + active voice
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Voice", color = Ink.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(voiceName, color = Ink.text2, fontSize = 15.sp)
        }

        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                // the ported animation
                SentryOrbView(
                    mode = orbMode,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(300.dp),
                )

                when (phase) {
                    SentryVoiceManager.Phase.IDLE -> {
                        if (!isMicGranted) {
                            Text("Mic access is required to talk.", color = Ink.danger, fontSize = 14.sp)
                            ApprovalButton("Enable microphone") {
                                val intent = Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.fromParts("package", context.packageName, null),
                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                context.startActivity(intent)
                            }
                        } else {
                            ApprovalButton("Start call") { voiceVm.startCall() }
                            JHint("Talk to Sentry like an agent — it listens, thinks, and replies.")
                        }
                    }

                    SentryVoiceManager.Phase.CONNECTING -> {
                        Text(
                            status.ifBlank { "Connecting…" },
                            color = Ink.text,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }

                    else -> {
                        // in-call: state, transcript, Mute + End call
                        Text(
                            if (status.equals("LIVE", ignoreCase = true)) "Listening" else status,
                            color = Ink.text,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        if (transcript.isNotBlank()) {
                            Text(
                                "“$transcript”",
                                color = Ink.text2,
                                fontSize = 15.sp,
                                fontStyle = FontStyle.Italic,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 24.dp),
                            )
                        } else {
                            Text("Listening…", color = Ink.text2, fontSize = 15.sp)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                if (isMuted) "Unmute" else "Mute",
                                color = Ink.text,
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(Ink.fill)
                                    .clickable { isMuted = voiceVm.toggleMute() }
                                    .padding(horizontal = 24.dp, vertical = 12.dp),
                            )
                            ApprovalButton(danger = true, label = "End call") { voiceVm.stopCall() }
                        }
                        Text(
                            "Tap End call to hang up.",
                            color = Ink.text2,
                            fontSize = 12.5.sp,
                        )
                    }
                }

                error?.let { Text(it, color = Ink.danger, fontSize = 13.5.sp, textAlign = TextAlign.Center) }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}
