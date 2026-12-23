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
                JHint("Relationships, family, salary, address, health, feelings, plans")
                StatusPill("Auto-replied", Ink.success)
            }
            JHint(
                "Sentry answers on its own with a rotating line like “That’s personal — " +
                    "Aftab will answer you himself. I’m his ai agent.” No approval, no tap, no queue."
            )
        }

        SectionLabel("OTP / BANK / EMERGENCY — NEVER REPLIED")
        JCard {
            Row(horizontalArrangement = Arrangement.SpaceBetween) {
                JHint("OTP codes, payments, bank and emergency content")
                StatusPill("Skipped", Ink.warning)
            }
            JHint("Ignored automatically — nothing is sent and nothing waits for you.")
        }

        SectionLabel("NO APPROVAL QUEUE")
        JCard {
            JHint(
                "Every ordinary message gets an instant AI reply. There is nothing to " +
                    "approve, reject or edit — the Auto-Reply switch is the only switch you need."
            )
        }
    }
}
