package com.aesterisks.sentry.data.automation

/** What happens to a message that no AI could answer safely. */
object FallbackRule {
    enum class Step { SEND, TELL_OWNER, TELL_OWNER_LOUDLY }

    /** Minutes between two fallback replies in one chat. 0 sends one every time. */
    val GAPS = listOf(0, 10, 20, 30, 60)

    /**
     * @param lastSentAt when this chat last got a fallback reply, or 0.
     * @param allowed false when this person has fallback replies switched off.
     */
    fun next(urgent: Boolean, lastSentAt: Long, now: Long, gapMinutes: Int, allowed: Boolean = true): Step = when {
        // Nobody should hear "busy, talk later" in an emergency.
        urgent -> Step.TELL_OWNER_LOUDLY
        !allowed -> Step.TELL_OWNER
        now - lastSentAt < gapMinutes * 60_000L -> Step.TELL_OWNER
        else -> Step.SEND
    }
}
