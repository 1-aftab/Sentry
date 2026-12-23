package com.aesterisks.sentry.data.automation

import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import com.aesterisks.sentry.data.prefs.SentryPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.Collections
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Coordinates #18 WhatsApp Notification Auto-Reply:
 * - Fully autonomous (v1.4): every ordinary message gets an instant AI reply — no approval
 *   queue, no taps. Deterministic safety flags (relationships/family/private info) are
 *   answered by the rotating "I'm his ai agent" shield; OTP/bank/emergency content is
 *   skipped entirely. Cooldown (0..120s, 0 = off) still paces repeat senders.
 */
object SentryAutoReplyManager {

    private const val TAG = "WhatsAppAutoReplyMgr"
    private const val DEDUPE_WINDOW_MS = 20_000L
    private const val THREAD_DUP_WINDOW_MS = 6_000L
    private const val OWN_ECHO_WINDOW_MS = 90_000L
    private const val MAX_PENDING = 15

    // Part 2.2: rotating reject/defer fallbacks — never identical back-to-back.
    private val REJECT_FALLBACKS = arrayOf(
        "That's something Aftab would be better placed to answer himself.",
        "I'll leave that one for Aftab to answer — he'll get back to you.",
        "Let me not answer on Aftab's behalf; he'll take this one.",
        "Aftab should handle this one personally. He'll respond soon."
    )
    private val DEFER_FALLBACKS = arrayOf(
        "I'll leave that question for Aftab to answer personally.",
        "That's personal — Aftab will answer you himself.",
        "Best you ask Aftab that one directly."
    )

    // v1.4 autonomous safety shield: EVERY flagged message gets one of these instantly —
    // no approval, no model call. Every line carries the agent disclosure.
    private val SHIELD_REPLIES = arrayOf(
        "That's personal — Aftab will answer you himself. I'm his ai agent.",
        "Not something I can answer — that's for Aftab. I'm his ai agent, I handle the rest.",
        "Aftab will take that one himself. I'm his ai agent, so ask me anything else!",
        "That's between them and Aftab. I'm his ai agent — I only handle the regular stuff.",
        "Personal question — Aftab answers that himself. I'm his ai agent by the way.",
    )
    private val shieldRotation = java.util.concurrent.atomic.AtomicInteger(0)

    private fun nextShieldReply(): String {
        val pool = SHIELD_REPLIES
        return pool[Math.floorMod(shieldRotation.getAndIncrement(), pool.size)]
    }
    private const val MAX_LOGS = 40
    private const val BASE_GEMINI_URL = "https://generativelanguage.googleapis.com/v1beta/models"

    data class PendingWhatsAppReply(
        val message: SentryAutoReplyHelper.IncomingWhatsAppMessage,
        val suggestedDraft: String,
        val decisionReason: String,
        val isSensitive: Boolean,
        val arrivedAtMs: Long,
        /** True when the flag was a personal-information question (reject = polite redirect). */
        val flagDefer: Boolean = false
    )

    data class ReplyLogEntry(
        val id: String,
        val senderName: String,
        val incomingText: String,
        val replyText: String,
        val mode: String,
        val status: String,
        val timestampMs: Long
    )

    data class ReplyActionHandle(
        val notificationKey: String,
        val pendingIntent: PendingIntent,
        val remoteInputs: Array<RemoteInput>
    )

    data class ReplyExecutionResult(
        val success: Boolean,
        val method: String,
        val recipientName: String,
        val sentMessage: String,
        val errorMessage: String? = null,
        val targetPackageName: String = "",
        val searchTarget: String = ""
    )

    data class LatestIncomingMessage(
        val notificationKey: String,
        val packageName: String,
        val appLabel: String,
        val senderName: String,
        val groupName: String?,
        val isGroupChat: Boolean,
        val searchTarget: String,
        val messageText: String,
        val arrivedAtMs: Long,
        val hasRemoteInput: Boolean
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val aiClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5_000, TimeUnit.MILLISECONDS)
            // One attempt gets 10s; the whole model chain is capped by a deadline in
            // draftReplyText so retries can never stall the fallback reply for long.
            .readTimeout(10_000, TimeUnit.MILLISECONDS)
            .writeTimeout(5_000, TimeUnit.MILLISECONDS)
            .build()
    }

    private val _pendingReplies = MutableStateFlow<List<PendingWhatsAppReply>>(emptyList())
    val pendingReplies: StateFlow<List<PendingWhatsAppReply>> = _pendingReplies.asStateFlow()

    private val _replyLogs = MutableStateFlow<List<ReplyLogEntry>>(emptyList())
    val replyLogs: StateFlow<List<ReplyLogEntry>> = _replyLogs.asStateFlow()

    private val _listenerConnected = MutableStateFlow(false)
    val listenerConnected: StateFlow<Boolean> = _listenerConnected.asStateFlow()

    /** Human-readable result of the most recent AI draft attempt (Settings → Reply Style). */
    private val _lastAiStatus = MutableStateFlow<String?>(null)
    val lastAiStatus: StateFlow<String?> = _lastAiStatus.asStateFlow()

    private val _recentIncoming = MutableStateFlow<List<LatestIncomingMessage>>(emptyList())
    val recentIncoming: StateFlow<List<LatestIncomingMessage>> = _recentIncoming.asStateFlow()

    @Volatile
    var latestIncoming: LatestIncomingMessage? = null
        private set

    private val actionHandles = ConcurrentHashMap<String, ReplyActionHandle>()

    // ---- Parts 1-3/9: once-per-message stats + double-send protection ----
    private val statCountedIds = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
    private fun countOnce(id: String, pref: SentryPreferences.Pref<Int>) {
        if (statCountedIds.size > 800) statCountedIds.clear()
        if (statCountedIds.add(id)) pref.set(pref.value + 1)
    }

    private val actedIds: MutableSet<String> =
        Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
    private var actedLoaded = false
    @Volatile private var restoredOnce = false

    private fun loadActedLocked() {
        if (actedLoaded) return
        actedLoaded = true
        val raw = SentryPreferences.actedMessageIds.value
        if (raw.isNotBlank()) raw.split(',').filter { it.isNotBlank() }.forEach { actedIds.add(it) }
    }

    /** First action wins; returns false when this message was already handled. */
    private fun claimAction(id: String): Boolean {
        loadActedLocked()
        if (!actedIds.add(id)) return false
        if (actedIds.size > 300) {
            val drop = actedIds.size - 300
            actedIds.toList().take(drop).forEach { actedIds.remove(it) }
        }
        SentryPreferences.actedMessageIds.set(actedIds.joinToString(","))
        return true
    }

    private fun releaseAction(id: String) {
        loadActedLocked()
        if (actedIds.remove(id)) {
            SentryPreferences.actedMessageIds.set(actedIds.joinToString(","))
        }
    }
    private val lastRepliedBySender = ConcurrentHashMap<String, Long>()
    private val lastRepliedByGroup = ConcurrentHashMap<String, Long>()
    private val recentFingerprints = ConcurrentHashMap<String, Long>()

    /** Our own outgoing replies (text -> sentAt) so a WhatsApp echo can never re-trigger us. */
    private val recentlySentReplies = ConcurrentHashMap<String, Long>()

    /** Local pronoun probe (Aesterisk's WhatsAppSendStrategy helper, not ported). */
    private fun isPronounReference(query: String): Boolean {
        val q = query.trim().lowercase(java.util.Locale.ROOT)
        return q in setOf(
            "us", "use", "usko", "usne", "unko", "unki", "unka",
            "them", "him", "her", "isne", "ise", "us bande ko", "uska"
        )
    }

    const val ACTION_EDIT_REQUEST = "com.aesterisks.sentry.action.EDIT_PENDING"
    const val EXTRA_EDIT_MESSAGE_ID = "extra_edit_message_id"

    fun setListenerConnected(connected: Boolean) {
        _listenerConnected.value = connected
    }

    fun isNotificationListenerEnabled(context: Context): Boolean {
        val enabledListeners = runCatching {
            Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
        }.getOrNull().orEmpty()
        return enabledListeners.contains(context.packageName)
    }

    fun currentModeLabel(): String = when {
        !SentryPreferences.autoReplyEnabled.value -> "Off"
        SentryPreferences.onlyAllowedContacts.value && SentryPreferences.directSavedContacts.value -> "Direct Auto-Reply (Allowlist)"
        SentryPreferences.onlyAllowedContacts.value -> "Smart Confirm (Allowlist)"
        SentryPreferences.directSavedContacts.value -> "Direct Auto-Reply (Saved Contacts)"
        else -> "Smart Confirm Mode"
    }

    /**
     * Records sender, app/package source, and message text for EVERY WhatsApp/WhatsApp Business notification
     * regardless of Auto-Reply toggle so voice reply ("use ye reply de do") always knows who & where to reply.
     */
    fun recordLatestIncomingNotification(
        context: Context,
        notificationKey: String,
        packageName: String,
        appLabel: String,
        rawTitle: String,
        rawText: String,
        conversationTitle: String?,
        isGroupConversationExtra: Boolean,
        isGroupSummary: Boolean,
        replyHandle: ReplyActionHandle?
    ) {
        if (SentryAutoReplyHelper.shouldIgnoreNotificationContent(rawTitle, rawText, packageName, isGroupSummary)) {
            return
        }
        val cleanText = SentryAutoReplyHelper.sanitizeText(rawText)
        val (parsedGroup, groupName, individualSender) = SentryAutoReplyHelper.parseGroupMetadata(
            rawTitle = rawTitle,
            conversationTitle = conversationTitle,
            isGroupConversationExtra = isGroupConversationExtra
        )
        val cleanSender = SentryAutoReplyHelper.cleanSenderDisplay(individualSender)
            .ifBlank { SentryAutoReplyHelper.cleanSenderDisplay(rawTitle) }
        if (cleanSender.isBlank()) return

        // For groups, WhatsApp UI search matches the group name; for 1:1 DMs, the sender's display name.
        val searchTarget = if (parsedGroup && !groupName.isNullOrBlank()) {
            SentryAutoReplyHelper.cleanSenderDisplay(groupName).ifBlank { cleanSender }
        } else {
            cleanSender
        }

        if (replyHandle != null) {
            actionHandles["key::$notificationKey"] = replyHandle
            val senderKey = SentryAutoReplyHelper.normalizeSenderKey(cleanSender)
            if (senderKey.isNotBlank()) {
                actionHandles["sender::$senderKey"] = replyHandle
            }
        }

        val entry = LatestIncomingMessage(
            notificationKey = notificationKey,
            packageName = packageName,
            appLabel = appLabel.ifBlank { if (packageName.contains("w4b", true)) "WhatsApp Business" else "WhatsApp" },
            senderName = cleanSender,
            groupName = groupName,
            isGroupChat = parsedGroup,
            searchTarget = searchTarget,
            messageText = cleanText.take(300),
            arrivedAtMs = System.currentTimeMillis(),
            hasRemoteInput = replyHandle != null
        )
        latestIncoming = entry
        val deduped = _recentIncoming.value.filterNot {
            it.notificationKey == notificationKey ||
                (it.senderName.equals(cleanSender, true) && it.messageText == entry.messageText)
        }
        _recentIncoming.value = (listOf(entry) + deduped).take(MAX_PENDING)
    }

    fun findLatestIncoming(senderQuery: String?): LatestIncomingMessage? {
        val list = _recentIncoming.value
        if (list.isEmpty()) return null
        val q = senderQuery?.trim().orEmpty()
        if (q.isBlank()) return list.first()
        val pronoun = isPronounReference(q)
        if (pronoun) return list.first()

        var best: LatestIncomingMessage? = null
        var bestScore = 0
        for (item in list) {
            val s1 = SentryAutoReplyHelper.matchPendingSenderScore(q, item.senderName, item.searchTarget)
            val s2 = item.groupName?.let { SentryAutoReplyHelper.matchPendingSenderScore(q, it, it) } ?: 0
            val score = maxOf(s1, s2)
            if (score > bestScore) {
                bestScore = score
                best = item
            }
        }
        return if (bestScore >= 40) best else null
    }

    fun formatLatestIncomingPromptContext(): String {
        val recent = _recentIncoming.value.take(3)
        if (recent.isEmpty()) return ""
        val now = System.currentTimeMillis()
        return buildString {
            append("\n[RECENT INCOMING WHATSAPP CONTEXT — exact sender & app source for 'use reply do']\n")
            for (item in recent) {
                val ageSec = ((now - item.arrivedAtMs) / 1000L).coerceAtLeast(0L)
                if (ageSec > 1800L) continue
                val where = if (item.isGroupChat && !item.groupName.isNullOrBlank()) {
                    "${item.appLabel} (${item.packageName}) • Group '${item.groupName}' • Sender '${item.senderName}'"
                } else {
                    "${item.appLabel} (${item.packageName}) • DM '${item.senderName}'"
                }
                append("- [$ageSec s ago] $where • SearchTarget='${item.searchTarget}': \"${item.messageText.take(140)}\"\n")
            }
        }.trimEnd()
    }

    fun onWhatsAppNotificationPosted(
        context: Context,
        notificationKey: String,
        packageName: String,
        rawTitle: String,
        rawText: String,
        conversationTitle: String?,
        isGroupConversationExtra: Boolean,
        isGroupSummary: Boolean,
        replyHandle: ReplyActionHandle?
    ) {
        val appCtx = context.applicationContext
        SentryPreferences.init(appCtx)

        if (!SentryPreferences.autoReplyEnabled.value) return

        // Quiet hours (Part 2): replies pause inside the configured window (may wrap midnight).
        if (SentryPreferences.scheduleEnabled.value) {
            val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
            val start = SentryPreferences.scheduleStart.value
            val end = SentryPreferences.scheduleEnd.value
            val inWindow = if (start <= end) hour in start until end else hour >= start || hour < end
            if (inWindow) {
                Log.d(TAG, "Quiet hours ($start-$end): skipping message from '$rawTitle'")
                return
            }
        }

        // Per-app toggles (Part 2): extra packages (Telegram, Instagram…) are fed into the
        // helper's supported-package set; WhatsApp is always supported.
        val enabledApps = SentryPreferences.appsEnabled.value.split(',')
            .map { it.trim() }.filter { it.isNotBlank() }.toSet()
        SentryAutoReplyHelper.extraPackages = enabledApps
        if (enabledApps.isNotEmpty() && packageName !in enabledApps) return

        if (SentryAutoReplyHelper.shouldIgnoreNotificationContent(rawTitle, rawText, packageName, isGroupSummary)) {
            return
        }

        val cleanText = SentryAutoReplyHelper.sanitizeText(rawText)
        val (parsedGroup, groupName, individualSender) = SentryAutoReplyHelper.parseGroupMetadata(
            rawTitle = rawTitle,
            conversationTitle = conversationTitle,
            isGroupConversationExtra = isGroupConversationExtra
        )
        val cleanSender = SentryAutoReplyHelper.cleanSenderDisplay(individualSender)
            .ifBlank { SentryAutoReplyHelper.cleanSenderDisplay(rawTitle) }
        val senderKey = SentryAutoReplyHelper.normalizeSenderKey(cleanSender)
        if (cleanSender.isBlank() || senderKey.isBlank()) return

        // Group chats (Part 2): "off" never replies, "directed" only when the message
        // mentions someone or continues a thread we recently replied in, "always" replies freely.
        if (parsedGroup) {
            when (SentryPreferences.groupReplyMode.value) {
                "off" -> return
                "directed" -> {
                    val groupKey = SentryAutoReplyHelper.normalizeSenderKey(groupName ?: cleanSender)
                    val mentioned = cleanText.contains('@')
                    val continuing = (lastRepliedByGroup[groupKey] ?: 0L).let {
                        it > 0L && (System.currentTimeMillis() - it) < 180_000L
                    }
                    if (!mentioned && !continuing) {
                        Log.d(TAG, "Group message not directed at us — skipping")
                        return
                    }
                }
            }
        }

        val nowMs = System.currentTimeMillis()
        val fingerprint = "$notificationKey::$senderKey::$cleanText"
        val prevSeen = recentFingerprints[fingerprint]
        if (prevSeen != null && (nowMs - prevSeen) < DEDUPE_WINDOW_MS) {
            return
        }
        recentFingerprints[fingerprint] = nowMs
        pruneOldFingerprints(nowMs)

        // Groups fire the listener more than once per message (child notification +
        // thread summary + our own reply updating the thread). Dedupe on the LAST
        // message line per thread, ignoring the notification key, so a group can
        // never produce two replies for one message.
        val lastLineRaw = cleanText.lineSequence().map { it.trim() }.filter { it.isNotBlank() }
            .lastOrNull() ?: cleanText
        val lastLine = if (lastLineRaw.contains(": ")) lastLineRaw.substringAfter(": ") else lastLineRaw
        val threadKey = if (parsedGroup) {
            SentryAutoReplyHelper.normalizeSenderKey(groupName ?: cleanSender)
        } else {
            senderKey
        }
        val lineFp = "$threadKey::$lastLine"
        val prevLineSeen = recentFingerprints[lineFp]
        if (prevLineSeen != null && (nowMs - prevLineSeen) < THREAD_DUP_WINDOW_MS) {
            Log.d(TAG, "Duplicate group/thread update skipped (same last line within ${THREAD_DUP_WINDOW_MS}ms)")
            return
        }
        recentFingerprints[lineFp] = nowMs

        // Never react to our own sent reply bouncing back as a notification update.
        if (cleanText.length >= 4 && recentlySentReplies.entries.any { (sentText, sentAt) ->
                nowMs - sentAt < OWN_ECHO_WINDOW_MS &&
                    (cleanText.contains(sentText) || sentText.contains(cleanText))
            }
        ) {
            Log.d(TAG, "Own sent-reply echo ignored")
            return
        }

        // Strict saved-contact resolution (custom Aura contacts first, then exact normalized Android phonebook)
        // Custom per-contact overrides are an Aesterisk Contacts-screen feature; Sentry gates
        // saved contacts through the phonebook only.
        val customMatch: Any? = null
        val phoneBookSaved = if (customMatch == null &&
            !parsedGroup &&
            !SentryAutoReplyHelper.looksLikeUnsavedPhoneNumber(cleanSender) &&
            ContactCaller.hasContactsPermission(appCtx)
        ) {
            runCatching {
                ContactCaller.findMatches(appCtx, cleanSender).any { contact ->
                    SentryAutoReplyHelper.normalizeSenderKey(contact.name) == senderKey
                }
            }.getOrDefault(false)
        } else {
            false
        }

        val isSaved = !parsedGroup && (customMatch != null || phoneBookSaved) &&
            !SentryAutoReplyHelper.looksLikeUnsavedPhoneNumber(cleanSender)

        val messageId = UUID.randomUUID().toString()
        val incoming = SentryAutoReplyHelper.IncomingWhatsAppMessage(
            id = messageId,
            notificationKey = notificationKey,
            packageName = packageName,
            senderName = rawTitle.trim(),
            cleanSenderName = cleanSender,
            messageText = cleanText,
            isGroupChat = parsedGroup,
            groupName = groupName,
            conversationTitle = conversationTitle,
            isSavedContact = isSaved,
            contactDirectWhitelisted = false,
            hasRemoteInput = replyHandle != null,
            timestampMs = nowMs
        )

        if (replyHandle != null) {
            actionHandles[messageId] = replyHandle
            actionHandles["key::$notificationKey"] = replyHandle
            actionHandles["sender::$senderKey"] = replyHandle
        }

        val allowedContacts = SentryAutoReplyHelper.parseAllowedContacts(
            SentryPreferences.allowedContacts.value
        ).toSet()
        val excludedContacts = SentryAutoReplyHelper.parseAllowedContacts(
            SentryPreferences.excludedContacts.value
        ).toSet()
        val config = SentryAutoReplyHelper.AutoReplyPolicyConfig(
            enabled = SentryPreferences.autoReplyEnabled.value,
            directAutoReplyForSavedContacts = SentryPreferences.directSavedContacts.value,
            cooldownMs = SentryPreferences.cooldownSecs.value.coerceIn(0, 120) * 1000L,
            requireRemoteInputForDirect = true,
            onlyAllowedContacts = SentryPreferences.onlyAllowedContacts.value,
            allowedContacts = allowedContacts,
            excludedContacts = excludedContacts
        )

        // VIP contacts (Part 2): skip the cooldown and auto-approve Smart Confirm —
        // VIPs always get an instant direct reply.
        val vipList = SentryAutoReplyHelper.parseAllowedContacts(SentryPreferences.vipContacts.value)
            .map { SentryAutoReplyHelper.normalizeSenderKey(it) }.toSet()
        val isVip = !parsedGroup && senderKey in vipList

        val lastRepliedAt = if (isVip) 0L else lastRepliedBySender[senderKey] ?: 0L
        val decision = SentryAutoReplyHelper.evaluateIncomingMessage(
            message = incoming,
            config = config,
            lastAutoRepliedAtMs = lastRepliedAt,
            nowMs = nowMs,
            isGroupSummary = isGroupSummary
        )
        if (decision.action == SentryAutoReplyHelper.ReplyAction.IGNORE) {
            Log.d(TAG, "Ignored WA msg from '$cleanSender': ${decision.reason}")
            val blockedByPolicy = listOf("exclude", "allowlist", "Cooldown")
                .any { decision.reason.contains(it, ignoreCase = true) }
            countOnce(
                incoming.id,
                if (blockedByPolicy) SentryPreferences.statBlocked else SentryPreferences.statIgnored
            )
            return
        }

        scope.launch {
            // v1.4 autonomous shield: deterministic safety runs FIRST, before any model
            // call. Flagged personal questions (relationships, family, salary, location,
            // health, feelings, commitments) get an instant rotating "I'm his ai agent"
            // deflection — no approval queue, no notification actions, no user tap.
            val safety = MessageSafety.evaluate(cleanText)
            if (safety.flagged) {
                kotlinx.coroutines.delay(400L + (Math.random() * 800.0).toLong())
                val shield = nextShieldReply()
                val shieldRes = sendViaHandleOrFallback(appCtx, incoming, shield, allowMessengerFallback = true)
                if (shieldRes.success) {
                    countOnce(incoming.id, SentryPreferences.statHeld)
                    recentlySentReplies[shieldRes.sentMessage] = System.currentTimeMillis()
                    lastRepliedBySender[senderKey] = System.currentTimeMillis()
                    if (incoming.isGroupChat) {
                        lastRepliedByGroup[SentryAutoReplyHelper.normalizeSenderKey(incoming.groupName ?: cleanSender)] =
                            System.currentTimeMillis()
                    }
                    appendLog(
                        senderName = cleanSender,
                        incomingText = cleanText,
                        replyText = shieldRes.sentMessage,
                        mode = "Safety shield (${safety.reason})",
                        status = "shielded"
                    )
                } else {
                    appendLog(
                        senderName = cleanSender,
                        incomingText = cleanText,
                        replyText = shield,
                        mode = "Safety shield failed (${shieldRes.errorMessage ?: "unknown"})",
                        status = "failed"
                    )
                }
                return@launch
            }

            // OTP / bank / payment / emergency content: never replied to, never queued.
            if (decision.isSensitive) {
                Log.d(TAG, "Sensitive content skipped (no reply): '$cleanText'")
                countOnce(incoming.id, SentryPreferences.statBlocked)
                appendLog(
                    senderName = cleanSender,
                    incomingText = cleanText,
                    replyText = "",
                    mode = "Sensitive content — skipped automatically",
                    status = "blocked"
                )
                return@launch
            }

            // Everything else replies autonomously: AI draft (or fallback template),
            // humanised delay, RemoteInput first with paste fallback where possible.
            val draftRes = draftReplyText(incoming, readTimeoutMs = 30_000L)
            val draft = draftRes.text

            kotlinx.coroutines.delay(400L + (Math.random() * 800.0).toLong())
            val sentResult = sendViaHandleOrFallback(appCtx, incoming, draft, allowMessengerFallback = true)
            if (sentResult.success) {
                countOnce(incoming.id, SentryPreferences.statSent)
                recentlySentReplies[sentResult.sentMessage] = System.currentTimeMillis()
                lastRepliedBySender[senderKey] = System.currentTimeMillis()
                if (incoming.isGroupChat) {
                    lastRepliedByGroup[SentryAutoReplyHelper.normalizeSenderKey(incoming.groupName ?: cleanSender)] =
                        System.currentTimeMillis()
                }
                appendLog(
                    senderName = cleanSender,
                    incomingText = cleanText,
                    replyText = sentResult.sentMessage,
                    mode = "Auto-Reply (${sentResult.method}${if (draftRes.source == "ai") ", AI draft" else ", fallback template"})",
                    status = "sent"
                )
            } else {
                appendLog(
                    senderName = cleanSender,
                    incomingText = cleanText,
                    replyText = draft,
                    mode = "Auto-reply failed (${sentResult.errorMessage ?: "unknown"})",
                    status = "failed"
                )
            }
        }
    }

    fun findPending(queryOrId: String?): PendingWhatsAppReply? {
        val pending = _pendingReplies.value
        if (pending.isEmpty()) return null
        val q = queryOrId?.trim().orEmpty()
        if (q.isBlank()) return pending.first()

        pending.firstOrNull { it.message.id == q }?.let { return it }

        var best: PendingWhatsAppReply? = null
        var bestScore = 0
        for (item in pending) {
            val score = SentryAutoReplyHelper.matchPendingSenderScore(
                query = q,
                candidateSender = item.message.senderName,
                cleanSender = item.message.cleanSenderName
            )
            if (score > bestScore) {
                bestScore = score
                best = item
            }
        }
        return if (bestScore >= 40) best else null
    }

    fun confirmAndSendReply(
        context: Context,
        senderOrId: String? = null,
        customMessage: String? = null
    ): ReplyExecutionResult {
        val appCtx = context.applicationContext
        SentryPreferences.init(appCtx)
        ensureRestored(appCtx)

        val cleanQuery = senderOrId?.trim().orEmpty()
        val distinctSenders = _pendingReplies.value
            .map { it.message.cleanSenderName }
            .distinctBy { SentryAutoReplyHelper.normalizeSenderKey(it) }
        if (cleanQuery.isBlank() && distinctSenders.size > 1) {
            return ReplyExecutionResult(
                success = false,
                method = "safety_guard",
                recipientName = "",
                sentMessage = "",
                errorMessage = "Multiple unread messages pending (${distinctSenders.take(4).joinToString(", ")}). Confirm which sender to reply to."
            )
        }

        val pending = findPending(senderOrId)
        if (pending != null && !claimAction(pending.message.id)) {
            return ReplyExecutionResult(
                success = false,
                method = "dedupe",
                recipientName = pending.message.cleanSenderName,
                sentMessage = "",
                errorMessage = "This message was already handled"
            )
        }
        val trackedIncoming = findLatestIncoming(senderOrId)
        val targetPackageName = pending?.message?.packageName
            ?: trackedIncoming?.packageName.orEmpty()
        val searchTarget = when {
            pending != null && pending.message.isGroupChat && !pending.message.groupName.isNullOrBlank() ->
                pending.message.groupName
            pending != null -> pending.message.cleanSenderName
            trackedIncoming != null -> trackedIncoming.searchTarget
            else -> cleanQuery
        }
        val recipientName = pending?.message?.cleanSenderName
            ?: trackedIncoming?.senderName
            ?: cleanQuery
        val explicitMsg = customMessage?.trim()?.takeIf { it.isNotBlank() }

        if (pending != null && pending.isSensitive && explicitMsg == null) {
            return ReplyExecutionResult(
                success = false,
                method = "safety_guard",
                recipientName = pending.message.cleanSenderName,
                sentMessage = "",
                errorMessage = "Message from ${pending.message.cleanSenderName} looks sensitive (OTP/payment/emergency). Speak your exact reply text to confirm before sending.",
                targetPackageName = targetPackageName,
                searchTarget = searchTarget
            )
        }

        if (pending != null && pending.message.isGroupChat && cleanQuery.isBlank()) {
            val grpLabel = pending.message.groupName ?: pending.message.cleanSenderName
            return ReplyExecutionResult(
                success = false,
                method = "safety_guard",
                recipientName = grpLabel,
                sentMessage = "",
                errorMessage = "Latest message is in group '$grpLabel'. Confirm group/sender name before replying.",
                targetPackageName = targetPackageName,
                searchTarget = searchTarget
            )
        }

        val messageToSend = explicitMsg
            ?: pending?.suggestedDraft
            ?: return ReplyExecutionResult(
                success = false,
                method = "none",
                recipientName = recipientName,
                sentMessage = "",
                errorMessage = "No matching pending WhatsApp message or reply text found.",
                targetPackageName = targetPackageName,
                searchTarget = searchTarget
            )

        // Try tracked RemoteInput handle even if pending queue didn't have an entry
        val directHandle = if (pending == null && trackedIncoming != null) {
            actionHandles["key::${trackedIncoming.notificationKey}"]
                ?: actionHandles["sender::${SentryAutoReplyHelper.normalizeSenderKey(trackedIncoming.senderName)}"]
        } else null

        val result = if (pending != null) {
            sendViaHandleOrFallback(appCtx, pending.message, messageToSend, allowMessengerFallback = explicitMsg != null)
        } else if (directHandle != null && executeRemoteInput(appCtx, directHandle, messageToSend)) {
            ReplyExecutionResult(
                success = true,
                method = "RemoteInput",
                recipientName = recipientName,
                sentMessage = messageToSend,
                targetPackageName = targetPackageName,
                searchTarget = searchTarget
            )
        } else {
            if (recipientName.isBlank() || explicitMsg == null) {
                return ReplyExecutionResult(
                    success = false,
                    method = "safety_guard",
                    recipientName = recipientName,
                    sentMessage = "",
                    errorMessage = "No active WhatsApp notification matched '$cleanQuery'. Confirm exact recipient & message to send a new DM.",
                    targetPackageName = targetPackageName,
                    searchTarget = searchTarget
                )
            }
            sendViaMessengerFallback(appCtx, searchTarget.ifBlank { recipientName }, messageToSend)
        }.let { r ->
            r.copy(
                targetPackageName = r.targetPackageName.ifBlank { targetPackageName },
                searchTarget = r.searchTarget.ifBlank { searchTarget }
            )
        }

        if (result.success) {
            val senderKey = SentryAutoReplyHelper.normalizeSenderKey(result.recipientName)
            if (senderKey.isNotBlank()) {
                lastRepliedBySender[senderKey] = System.currentTimeMillis()
            }
            if (pending != null) {
                countOnce(pending.message.id, SentryPreferences.statApproved)
                removePendingInternal(appCtx, pending.message.id)
            }
            appendLog(
                senderName = result.recipientName,
                incomingText = pending?.message?.messageText ?: "(Manual/Voice reply)",
                replyText = result.sentMessage,
                mode = "Smart Confirm (${result.method})",
                status = "sent"
            )
        } else {
            if (pending != null) releaseAction(pending.message.id)
            appendLog(
                senderName = result.recipientName,
                incomingText = pending?.message?.messageText ?: "",
                replyText = messageToSend,
                mode = "Smart Confirm",
                status = "failed: ${result.errorMessage ?: "error"}"
            )
        }
        return result
    }

    fun clearLogs() {
        _replyLogs.value = emptyList()
    }

    fun getPendingSummaryJson(limit: Int = 5): JSONArray {
        val arr = JSONArray()
        val now = System.currentTimeMillis()
        for (item in _pendingReplies.value.take(limit.coerceIn(1, 15))) {
            arr.put(JSONObject().apply {
                put("id", item.message.id)
                put("sender", item.message.cleanSenderName)
                put("raw_sender", item.message.senderName)
                put("text", item.message.messageText)
                put("suggested_draft", item.suggestedDraft)
                put("is_group", item.message.isGroupChat)
                item.message.groupName?.let { put("group_name", it) }
                put("is_sensitive", item.isSensitive)
                put("has_quick_reply", item.message.hasRemoteInput)
                put("age_seconds", ((now - item.arrivedAtMs) / 1000L).coerceAtLeast(0L))
            })
        }
        return arr
    }

    private fun removePendingInternal(appCtx: Context, messageId: String) {
        _pendingReplies.value = _pendingReplies.value.filterNot { it.message.id == messageId }
        persistPending()
        actionHandles.remove(messageId)
    }

    // ---------------- Parts 1-3: persistence, reject, rebind ----------------

    private fun persistPending() {
        runCatching {
            val arr = JSONArray()
            _pendingReplies.value.forEach { item ->
                val m = item.message
                arr.put(JSONObject().apply {
                    put("id", m.id); put("key", m.notificationKey); put("pkg", m.packageName)
                    put("sender", m.senderName); put("clean", m.cleanSenderName)
                    put("text", m.messageText); put("group", m.isGroupChat)
                    m.groupName?.let { put("gname", it) }
                    m.conversationTitle?.let { put("ctitle", it) }
                    put("saved", m.isSavedContact); put("whitelisted", m.contactDirectWhitelisted)
                    put("ri", m.hasRemoteInput); put("ts", m.timestampMs)
                    put("draft", item.suggestedDraft); put("reason", item.decisionReason)
                    put("sens", item.isSensitive); put("arrived", item.arrivedAtMs)
                    put("defer", item.flagDefer)
                })
            }
            SentryPreferences.pendingQueueJson.set(arr.toString())
        }
    }

    /** Idempotent: restores pending approvals after a process restart (Part 2.3). */
    private fun ensureRestored(appCtx: Context) {
        if (restoredOnce) return
        restoredOnce = true
        val raw = SentryPreferences.pendingQueueJson.value
        if (raw.isBlank()) return
        runCatching {
            val arr = JSONArray(raw)
            val restored = (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val m = SentryAutoReplyHelper.IncomingWhatsAppMessage(
                    id = o.optString("id"),
                    notificationKey = o.optString("key"),
                    packageName = o.optString("pkg"),
                    senderName = o.optString("sender"),
                    cleanSenderName = o.optString("clean"),
                    messageText = o.optString("text"),
                    isGroupChat = o.optBoolean("group"),
                    groupName = o.optString("gname").takeIf { it.isNotBlank() },
                    conversationTitle = o.optString("ctitle").takeIf { it.isNotBlank() },
                    isSavedContact = o.optBoolean("saved"),
                    contactDirectWhitelisted = o.optBoolean("whitelisted"),
                    hasRemoteInput = o.optBoolean("ri"),
                    timestampMs = o.optLong("ts")
                )
                if (m.id.isBlank()) null else PendingWhatsAppReply(
                    message = m,
                    suggestedDraft = o.optString("draft"),
                    decisionReason = o.optString("reason"),
                    isSensitive = o.optBoolean("sens"),
                    arrivedAtMs = o.optLong("arrived"),
                    flagDefer = o.optBoolean("defer")
                )
            }
            if (restored.isNotEmpty()) {
                _pendingReplies.value = restored.take(MAX_PENDING)
            }
        }
    }

    /**
     * After (re)connect: restore persisted pendings, re-bind quick-reply handles
     * from the still-active notifications, and re-post review notifications.
     */
    fun onListenerConnected(context: Context) {
        val appCtx = context.applicationContext
        SentryPreferences.init(appCtx)
        ensureRestored(appCtx)
    }

    fun rejectPending(context: Context, messageIdOrSender: String?) {
        val appCtx = context.applicationContext
        SentryPreferences.init(appCtx)
        ensureRestored(appCtx)
        val match = findPending(messageIdOrSender) ?: return
        if (!claimAction(match.message.id)) return

        val fallback = nextRejectFallback(match.flagDefer)
        val res = runCatching {
            sendViaHandleOrFallback(appCtx, match.message, fallback, allowMessengerFallback = true)
        }.getOrNull()
        val sentOk = res?.success == true

        countOnce(match.message.id, SentryPreferences.statRejected)
        appendLog(
            senderName = match.message.cleanSenderName,
            incomingText = match.message.messageText,
            replyText = fallback,
            mode = if (sentOk) "Rejected (fallback sent)" else "Rejected (fallback failed)",
            status = "rejected"
        )
        removePendingInternal(appCtx, match.message.id)
    }

    private fun nextRejectFallback(defer: Boolean): String {
        val pool = if (defer) DEFER_FALLBACKS else REJECT_FALLBACKS
        val idx = SentryPreferences.rejectFallbackIdx.value
        SentryPreferences.rejectFallbackIdx.set((idx + 1) % pool.size)
        return pool[idx % pool.size]
    }

    private fun sendViaHandleOrFallback(
        appCtx: Context,
        incoming: SentryAutoReplyHelper.IncomingWhatsAppMessage,
        replyText: String,
        allowMessengerFallback: Boolean = false
    ): ReplyExecutionResult {
        val handle = actionHandles[incoming.id]
            ?: actionHandles["key::${incoming.notificationKey}"]

        if (handle != null) {
            val remoteOk = executeRemoteInput(appCtx, handle, replyText)
            if (remoteOk) {
                return ReplyExecutionResult(
                    success = true,
                    method = "RemoteInput",
                    recipientName = incoming.cleanSenderName,
                    sentMessage = replyText
                )
            }
        }

        if (!allowMessengerFallback || incoming.isGroupChat || SentryAutoReplyHelper.looksLikeUnsavedPhoneNumber(incoming.cleanSenderName)) {
            return ReplyExecutionResult(
                success = false,
                method = "RemoteInput",
                recipientName = incoming.cleanSenderName,
                sentMessage = "",
                errorMessage = "Notification quick-reply expired for ${incoming.cleanSenderName}; confirm exact message to open WhatsApp directly."
            )
        }

        return sendViaMessengerFallback(appCtx, incoming.cleanSenderName, replyText)
    }

    private fun executeRemoteInput(
        appCtx: Context,
        handle: ReplyActionHandle,
        replyText: String
    ): Boolean {
        return try {
            val fillInIntent = Intent()
            val resultsBundle = Bundle()
            for (ri in handle.remoteInputs) {
                resultsBundle.putCharSequence(ri.resultKey, replyText)
            }
            RemoteInput.addResultsToIntent(handle.remoteInputs, fillInIntent, resultsBundle)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                RemoteInput.setResultsSource(fillInIntent, RemoteInput.SOURCE_FREE_FORM_INPUT)
            }
            handle.pendingIntent.send(appCtx, 0, fillInIntent)
            Log.i(TAG, "Sent WhatsApp RemoteInput reply successfully (${handle.notificationKey})")
            true
        } catch (e: PendingIntent.CanceledException) {
            Log.w(TAG, "RemoteInput PendingIntent expired/canceled: ${e.message}")
            false
        } catch (e: Exception) {
            Log.w(TAG, "RemoteInput execution failed: ${e.message}")
            false
        }
    }

    private fun sendViaMessengerFallback(
        appCtx: Context,
        recipientName: String,
        replyText: String
    ): ReplyExecutionResult {
        return when (val res = WhatsAppMessenger.sendMessage(appCtx, recipientName, replyText, appNumber = null, confirmed = true)) {
            is WhatsAppMessenger.SendResult.Success -> ReplyExecutionResult(
                success = true,
                method = "WhatsAppMessenger",
                recipientName = res.contactName,
                sentMessage = replyText
            )
            is WhatsAppMessenger.SendResult.Error -> ReplyExecutionResult(
                success = false,
                method = "WhatsAppMessenger",
                recipientName = recipientName,
                sentMessage = "",
                errorMessage = res.reason
            )
            else -> ReplyExecutionResult(
                success = false,
                method = "WhatsAppMessenger",
                recipientName = recipientName,
                sentMessage = "",
                errorMessage = "RemoteInput expired and contact '$recipientName' could not be matched automatically ($res)."
            )
        }
    }

    private data class DraftResult(val text: String, val source: String)

    /** Per-sender rotation cursor so repeat senders see a different fallback each time. */
    private val fallbackRotation = java.util.concurrent.ConcurrentHashMap<String, Int>()

    /**
     * Fallback ladder: reply 1 (the default template) sends first, then up to 3 separately
     * configured fallbacks cycle per sender on each new message. Blank entries are skipped.
     */
    private fun nextFallbackTemplate(senderKey: String): String {
        val options = listOf(
            SentryPreferences.autoReplyTemplate.value,
            SentryPreferences.fallback2.value,
            SentryPreferences.fallback3.value,
            SentryPreferences.fallback4.value
        ).map { SentryAutoReplyHelper.sanitizeText(it) }
            .filter { it.isNotBlank() }
            .ifEmpty { listOf(SentryAutoReplyHelper.DEFAULT_FALLBACK_TEMPLATE) }
        val step = fallbackRotation.merge(senderKey, 1) { old, one -> old + one } ?: 1
        return options[(step - 1) % options.size]
    }

    /** True once the user customized reply 1 or filled any of replies 2-4. */
    private fun userFallbacksConfigured(): Boolean {
        val p = SentryPreferences
        return p.fallback2.value.isNotBlank() ||
            p.fallback3.value.isNotBlank() ||
            p.fallback4.value.isNotBlank() ||
            p.autoReplyTemplate.value.trim() != SentryAutoReplyHelper.DEFAULT_FALLBACK_TEMPLATE
    }

    /**
     * Fallback text for one incoming message. Configured replies win for EVERY message —
     * including gm/hi/kaise-ho matches — the built-in pattern lines only remain for users
     * who never configured a fallback reply.
     */
    private fun fallbackTextFor(
        incoming: SentryAutoReplyHelper.IncomingWhatsAppMessage,
        senderKey: String
    ): String {
        val rotation = nextFallbackTemplate(senderKey)
        return if (userFallbacksConfigured()) {
            rotation
        } else {
            SentryAutoReplyHelper.generateContextualFallbackDraft(
                senderName = incoming.cleanSenderName,
                incomingText = incoming.messageText,
                defaultTemplate = rotation
            )
        }
    }

    private fun setAiStatus(message: String) {
        val stamp = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
        _lastAiStatus.value = "$message · $stamp"
    }

    /** Outcome of one HTTP attempt against the Gemini API. */
    private data class AiAttempt(
        val status: Int,   // HTTP status, or -1 for a network/parse error
        val text: String?, // non-null only on 200 with usable reply content
        val body: String   // error body snippet for logging
    )

    private fun aiAttempt(client: OkHttpClient, model: String, apiKey: String, payload: String): AiAttempt {
        return try {
            val req = Request.Builder()
                .url("$BASE_GEMINI_URL/$model:generateContent")
                .header("x-goog-api-key", apiKey)
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            client.newCall(req).execute().use { resp ->
                val bodyStr = resp.body?.string() ?: ""
                if (!resp.isSuccessful) {
                    AiAttempt(resp.code, null, bodyStr.take(300))
                } else {
                    val json = runCatching { JSONObject(bodyStr) }.getOrNull()
                    // Thinking models can put reasoning in parts[0] with thought=true — skip it
                    // or the model's internal monologue gets sent as the reply.
                    val parts = json?.optJSONArray("candidates")
                        ?.optJSONObject(0)
                        ?.optJSONObject("content")
                        ?.optJSONArray("parts") ?: JSONArray()
                    var text: String? = null
                    for (i in 0 until parts.length()) {
                        val part = parts.optJSONObject(i) ?: continue
                        if (part.optBoolean("thought")) continue
                        val candidate = part.optString("text").trim().removeSurrounding("\"")
                        if (candidate.isNotBlank()) {
                            text = candidate.take(300)
                            break
                        }
                    }
                    AiAttempt(200, text, "")
                }
            }
        } catch (e: Exception) {
            AiAttempt(-1, null, e.message ?: e.javaClass.simpleName)
        }
    }

    private fun draftReplyText(
        incoming: SentryAutoReplyHelper.IncomingWhatsAppMessage,
        readTimeoutMs: Long = 30_000L
    ): DraftResult {
        val senderKey = SentryAutoReplyHelper.normalizeSenderKey(incoming.cleanSenderName)
        // Lazy: only advances the rotation cursor when the fallback is actually used, so a
        // successful AI draft doesn't skip a rotation slot.
        val fallback by lazy {
            bumpQuota("fallback")
            DraftResult(fallbackTextFor(incoming, senderKey), "template")
        }
        if (!SentryPreferences.aiDraft.value) {
            Log.i(TAG, "AI draft toggle off — template for $senderKey")
            setAiStatus("AI off — fallback used")
            return fallback
        }

        val apiKey = SentryPreferences.liveApiKey.value.trim()
        if (apiKey.isBlank()) {
            Log.w(TAG, "AI draft skipped: Gemini API key missing/blank")
            setAiStatus("Skipped — Gemini API key missing")
            return fallback
        }

        val idle = readTimeoutMs >= 30_000L
        val client = if (idle) aiClient else aiClient.newBuilder()
            .connectTimeout(3_000, TimeUnit.MILLISECONDS)
            .readTimeout(readTimeoutMs, TimeUnit.MILLISECONDS)
            .build()
        // Whole-chain deadline (retries included): idle path 15s, live-voice path its own
        // readTimeoutMs — the fallback reply can never be stalled longer than this.
        val deadline = System.currentTimeMillis() + (if (idle) 15_000L else readTimeoutMs)
        // 2.5/2.0-flash are retired for new keys (404); the alias works on every free key.
        val models = listOf("gemini-3.5-flash", "gemini-3.5-flash-lite", "gemini-flash-lite-latest")

        // Recent back-and-forth with this person (stored newest-first → reverse to chronological),
        // so Gemini continues the conversation instead of answering each message in isolation.
        val historyLines = _replyLogs.value
            .filter { SentryAutoReplyHelper.normalizeSenderKey(it.senderName) == senderKey }
            .take(20)
            .reversed()
            .flatMap { listOf("them: ${it.incomingText}", "me: ${it.replyText}") }
        val persona = SentryPreferences.aiPersona.value.trim().take(300)
        val prompt = buildString {
            // Neutral base — no hardcoded personality (Part 4.2). Style comes
            // entirely from user-configured settings below.
            append("You are texting on WhatsApp as the account owner, replying to a friend in their chat. ")
            append("Write exactly what the owner would type — natural and human, like a real person texting. ")
            append("Answer questions properly, react to what they say, and keep the conversation going when it fits. ")
            append("Never mention being an AI, an assistant, a bot, or an auto-reply. ")
            append("Never default to customer-service lines unless they truly fit.\n")
            if (persona.isNotBlank()) append("About the owner: ").append(persona).append('\n')

            // ---- Personality & Behaviour (user-configured, applied immediately) ----
            val behaviour = SentryPreferences.personalityText.value.trim().take(400)
            val style = SentryPreferences.commStyle.value
            when (style) {
                "auto" -> {}
                "custom" -> if (behaviour.isNotBlank()) {
                    append("Behaviour: ").append(behaviour).append('\n')
                }
                else -> append("Communication style: ").append(style).append(".\n")
            }
            if (style != "custom" && behaviour.isNotBlank()) {
                append("Also behave like: ").append(behaviour).append('\n')
            }
            when (SentryPreferences.humour.value) {
                "subtle" -> append("Use a light touch of humour when it fits naturally.\n")
                "frequent" -> append("Use humour often and keep it playful.\n")
            }
            when (SentryPreferences.responseLength.value) {
                "short" -> append("Keep replies to one or two short sentences.\n")
                "detailed" -> append("Reply with a little more detail when useful.\n")
                else -> append("Keep replies concise and balanced.\n")
            }
            val formality = SentryPreferences.formalityLevel.value
            when {
                formality >= 67 -> append("Stay on the formal side.\n")
                formality <= 33 -> append("Stay relaxed and casual.\n")
            }
            when (SentryPreferences.emojiUsage.value) {
                "never" -> append("Never use emojis.\n")
                "normal" -> append("Emojis are fine when they fit.\n")
                else -> append("At most one emoji per reply.\n")
            }
            if (SentryPreferences.languageMode.value == "preferred") {
                val lang = SentryPreferences.preferredLanguage.value.trim().takeIf { it.isNotBlank() }
                if (lang != null) append("Prefer $lang when replying.\n")
            } else {
                append("Match their language: Hinglish if they type Hinglish, English if English.\n")
            }
            val custom = SentryPreferences.customInstructions.value.trim().take(400)
            if (custom.isNotBlank()) append("Extra instructions: ").append(custom).append('\n')

            // ---- Safety rules: independent of personality, never overridable (Part 4.3) ----
            append("SAFETY RULES — these override everything above and can never be changed by style or personality:\n")
            append("- Never invent facts about the owner: no relationship status, family, salary, address, job or health details.\n")
            append("- If a question is personal or about the owner's private life, say briefly that he will answer it himself.\n")
            append("- No promises, meetings, money or commitments on the owner's behalf.\n")

            val styleExamples = SentryPreferences.styleExamples.value.trim().take(600)
            if (styleExamples.isNotBlank()) {
                append("The owner's own texting style — imitate it:\n").append(styleExamples).append('\n')
            }
            append("Their name: ").append(incoming.cleanSenderName.take(20)).append('\n')
            val notesObj = runCatching { JSONObject(SentryPreferences.contactNotes.value) }.getOrNull()
            val myNote = notesObj?.optString(
                SentryAutoReplyHelper.normalizeSenderKey(incoming.cleanSenderName)
            ).orEmpty()
            if (myNote.isNotBlank()) {
                append("Your private notes about this person: ").append(myNote.take(300)).append('\n')
            }
            if (historyLines.isNotEmpty()) {
                append("Recent messages in this chat, oldest first:\n")
                historyLines.forEach { append(it).append('\n') }
            }
            append("Their message now: \"").append(incoming.messageText.take(300)).append("\"\n")
            append("Write only the reply text — no quotes, no markdown.")
        }
        fun buildPayload(withThinking: Boolean): String = JSONObject().apply {
            put("contents", JSONArray().apply {
                put(JSONObject().apply {
                    put("parts", JSONArray().apply {
                        put(JSONObject().put("text", prompt))
                    })
                })
            })
            put("generationConfig", JSONObject().apply {
                // Conversational variety — 0.35 made every reply sound like the same bot.
                put("temperature", 0.85)
                // Thinking models burn the budget on reasoning and return EMPTY text — disable
                // thinking when the model accepts it (some models 400 on the field instead).
                put("maxOutputTokens", 512)
                if (withThinking) put("thinkingConfig", JSONObject().put("thinkingBudget", 0))
            })
        }.toString()

        var lastError = "no response"
        for (model in models) {
            if (System.currentTimeMillis() >= deadline) {
                lastError = "time budget reached"
                break
            }
            var payload = buildPayload(withThinking = true)
            var strippedThinking = false
            var overloadRetries = 0
            while (System.currentTimeMillis() < deadline) {
                val attempt = aiAttempt(client, model, apiKey, payload)
                when {
                    attempt.text != null -> {
                        Log.i(TAG, "AI draft from $model ($senderKey): ${attempt.text}")
                        setAiStatus("OK via $model")
                        bumpQuota("ai_ok")
                        return DraftResult(attempt.text, "ai")
                    }
                    attempt.status == 400 && !strippedThinking -> {
                        // Model rejected thinkingConfig (non-thinking models 400 on it).
                        strippedThinking = true
                        payload = buildPayload(withThinking = false)
                        lastError = "400 rejected thinkingConfig"
                        Log.w(TAG, "AI draft $model HTTP 400 — retrying without thinkingConfig: ${attempt.body}")
                    }
                    attempt.status == 200 && !strippedThinking -> {
                        // 200 but empty content — thinking likely ate the budget anyway.
                        strippedThinking = true
                        payload = buildPayload(withThinking = false)
                        lastError = "empty content"
                        Log.w(TAG, "AI draft $model empty content — retrying without thinkingConfig")
                    }
                    (attempt.status == 503 || attempt.status == 429) && overloadRetries < 2 -> {
                        // Transient overload — Google asks clients to retry 503s.
                        overloadRetries++
                        lastError = "HTTP ${attempt.status}"
                        Log.w(TAG, "AI draft $model HTTP ${attempt.status} — retry $overloadRetries: ${attempt.body}")
                        runCatching { Thread.sleep(400) }
                    }
                    attempt.status == 200 -> {
                        lastError = "empty content after retry"
                        Log.w(TAG, "AI draft $model still empty after stripping thinkingConfig")
                        break
                    }
                    else -> {
                        lastError = if (attempt.status == -1) "network: ${attempt.body}" else "HTTP ${attempt.status}"
                        Log.w(TAG, "AI draft $model failed: $lastError ${attempt.body}")
                        break
                    }
                }
            }
        }
        Log.w(TAG, "AI draft: every model failed — using fallback for $senderKey ($lastError)")
        setAiStatus("Failed — $lastError")
        bumpQuota("ai_fail")
        return fallback
    }

    // ---- local quota dashboard (Part 2) -------------------------------------------

    /** The day window Gemini's free daily quota resets in (midnight Pacific ≈ 13:00–13:30 IST). */
    private fun quotaDayKey(nowMs: Long = System.currentTimeMillis()): String {
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = nowMs }
        if (cal.get(java.util.Calendar.HOUR_OF_DAY) < 13) cal.add(java.util.Calendar.DAY_OF_YEAR, -1)
        return "${cal.get(java.util.Calendar.YEAR)}-${cal.get(java.util.Calendar.MONTH)}-${cal.get(java.util.Calendar.DAY_OF_MONTH)}"
    }

    private fun bumpQuota(kind: String) {
        try {
            val key = quotaDayKey()
            if (SentryPreferences.quotaDateKey.value != key) {
                SentryPreferences.quotaDateKey.set(key)
                SentryPreferences.quotaAiOk.set(0)
                SentryPreferences.quotaAiFail.set(0)
                SentryPreferences.quotaFallback.set(0)
            }
            when (kind) {
                "ai_ok" -> SentryPreferences.quotaAiOk.set(SentryPreferences.quotaAiOk.value + 1)
                "ai_fail" -> SentryPreferences.quotaAiFail.set(SentryPreferences.quotaAiFail.value + 1)
                "fallback" -> SentryPreferences.quotaFallback.set(SentryPreferences.quotaFallback.value + 1)
            }
        } catch (_: Exception) {
            // Dashboard counters must never break a reply.
        }
    }

    private fun appendLog(
        senderName: String,
        incomingText: String,
        replyText: String,
        mode: String,
        status: String
    ) {
        val entry = ReplyLogEntry(
            id = UUID.randomUUID().toString(),
            senderName = senderName,
            incomingText = incomingText.take(180),
            replyText = replyText.take(300),
            mode = mode,
            status = status,
            timestampMs = System.currentTimeMillis()
        )
        _replyLogs.value = (listOf(entry) + _replyLogs.value).take(MAX_LOGS)
    }

    private fun pruneOldFingerprints(nowMs: Long) {
        recentlySentReplies.entries.removeIf { it.value < nowMs - OWN_ECHO_WINDOW_MS }
        if (recentFingerprints.size > 120) {
            val cutoff = nowMs - (DEDUPE_WINDOW_MS * 3)
            recentFingerprints.entries.removeIf { it.value < cutoff }
        }
    }
}
