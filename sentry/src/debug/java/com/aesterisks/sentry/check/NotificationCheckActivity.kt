package com.aesterisks.sentry.check

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aesterisks.sentry.data.automation.ChatApps
import com.aesterisks.sentry.theme.Ink
import com.aesterisks.sentry.theme.SentryTheme
import com.aesterisks.sentry.ui.components.JDivider
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.StatusPill
import com.aesterisks.sentry.ui.screens.ApprovalButton

/** Shows every field of the latest notifications of the supported apps. */
class NotificationCheckActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { SentryTheme { CheckScreen() } }
    }
}

@Composable
private fun CheckScreen() {
    val context = LocalContext.current
    val entries by NotificationCheckListener.entries.collectAsState()
    val connected by NotificationCheckListener.connected.collectAsState()
    var open by remember { mutableStateOf<Entry?>(null) }

    LazyColumn(
        Modifier.fillMaxSize().background(Ink.bg).systemBarsPadding().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Column(Modifier.padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Notification check", color = Ink.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                if (!connected) {
                    JHint("Allow \"Notification check\" to read notifications. Leave \"Sentry Auto-Reply\" off for this debug app.")
                    ApprovalButton("Open notification access") {
                        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    }
                } else {
                    JHint("Ask someone to message you in each app, once privately and once in a group. This app never answers.")
                }
                ChatApps.all.forEach { app ->
                    val own = entries.filter { it.pkg == app.pkg }
                    val works = own.any { it.hasText && it.hasReply }
                    JHint("${app.name}: " + if (own.isEmpty()) "nothing yet" else if (works) "text and reply button found" else "not usable so far")
                }
                if (entries.isNotEmpty()) {
                    ApprovalButton("Share report") {
                        val report = entries.joinToString("\n") { it.report() }.take(90_000)
                        context.startActivity(
                            Intent.createChooser(
                                Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report), "Share report",
                            ),
                        )
                    }
                    JHint("The report replaces names and messages with x, and numbers with 9.")
                }
            }
        }
        items(entries) { entry ->
            Column(
                Modifier.fillMaxWidth().clickable { open = if (open === entry) null else entry }.padding(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(entry.app, color = Ink.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                StatusPill(if (entry.hasText) "Has text" else "No text", if (entry.hasText) Ink.success else Ink.danger)
                StatusPill(if (entry.hasReply) "Has reply button" else "No reply button", if (entry.hasReply) Ink.success else Ink.danger)
                if (open === entry) {
                    entry.fields.forEach { Text("${it.name}: ${it.value}", color = Ink.text2, fontSize = 12.5.sp, lineHeight = 17.sp) }
                }
                JDivider()
            }
        }
    }
}
