package com.aesterisks.sentry.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import com.aesterisks.sentry.theme.Ink
import com.aesterisks.sentry.ui.components.JCard
import com.aesterisks.sentry.ui.components.JHint
import com.aesterisks.sentry.ui.components.SectionLabel
import com.aesterisks.sentry.ui.components.StatusPill
import com.aesterisks.sentry.ui.components.SubScreenScaffold
import com.aesterisks.sentry.ui.nav.SentryNav

/** Autonomous safety: what the shield answers instantly and what it never touches. */
@Composable
fun ApprovalSafetyScreen() {
    SubScreenScaffold(title = "Safety Shield", onBack = { SentryNav.back() }) {
        SectionLabel("PERSONAL QUESTIONS — AUTO-ANSWERED")
        JCard {
            Row(horizontalArrangement = Arrangement.SpaceBetween) {
                JHint("Questions about your relationships, family, salary, address, health or feelings")
                StatusPill("Auto-replied", Ink.success)
            }
            JHint(
                "Sentry answers on its own with a rotating line like “That’s personal — " +
                    "Aftab will answer you himself. I’m his ai agent.” Everyday talk that only mentions these words still gets a normal AI reply."
            )
        }

        SectionLabel("OTP / BANK / EMERGENCY — NEVER REPLIED")
        JCard {
            Row(horizontalArrangement = Arrangement.SpaceBetween) {
                JHint("OTP codes, payments, bank and emergency content")
                StatusPill("Skipped", Ink.warning)
            }
            JHint("Nothing is sent and the text never goes to Gemini.")
        }

        SectionLabel("REVIEW THEM LATER")
        JCard {
            JHint(
                "Flagged messages are listed with their reason in the daily report and " +
                    "under Stats, Daily activity. Mark them reviewed there."
            )
        }
    }
}
