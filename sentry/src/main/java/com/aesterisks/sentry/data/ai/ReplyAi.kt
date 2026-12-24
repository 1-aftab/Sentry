package com.aesterisks.sentry.data.ai

import com.aesterisks.sentry.data.activity.ActivityLog
import com.aesterisks.sentry.data.activity.EventType
import com.aesterisks.sentry.data.activity.Outcome
import com.aesterisks.sentry.data.automation.Decision
import com.aesterisks.sentry.data.automation.ReplyPrompt
import com.aesterisks.sentry.data.gemini.GeminiApi
import com.aesterisks.sentry.data.prefs.SentryPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * Finds an AI that can answer a message: Gemini first, then the owner's backup providers in their order.
 * All of them get the same prompt and must answer in the same format. Only auto-replies come through here.
 */
object ReplyAi {
    /** @param model which model answered, also naming the provider when it wasn't Gemini. */
    class Answer(val decision: Decision, val model: String)

    /** [answer] is null when nobody gave a readable one, and [problem] says why. */
    class Result(val answer: Answer?, val problem: String)

    private const val GEMINI_MS = 10_000L
    private const val BACKUP_MS = 8_000L

    val hasGemini: Boolean get() = SentryPreferences.liveApiKey.value.isNotBlank()

    /** False when there is no AI to ask at all. */
    val available: Boolean get() = hasGemini || Providers.usable.isNotEmpty()

    suspend fun ask(prompt: ReplyPrompt.Prompt, app: String, sender: String): Result {
        val backups = Providers.usable
        val problems = mutableListOf<String>()
        if (hasGemini) {
            val result = GeminiApi.generate(
                platform = app, sender = sender, budgetMs = GEMINI_MS, attemptTimeoutMs = GEMINI_MS,
                switchAfterMs = GEMINI_MS / 2, disableThinking = true, hasBackup = backups.isNotEmpty(),
            ) { ReplyPrompt.payload(prompt, it) }
            result.text?.let(Decision::parse)?.let { return Result(Answer(it, result.model), "") }
            problems += "Gemini: ${if (result.text != null) UNREADABLE else result.error.removePrefix("Gemini ")}"
        }
        for (provider in backups) {
            val label = "${provider.name} · ${provider.model}"
            val attempt = try {
                OpenAiApi.ask(provider, prompt, BACKUP_MS)
            } catch (e: CancellationException) {
                withContext(NonCancellable) { record(app, sender, label, Outcome.CANCELLED, 0, 1, "no longer needed") }
                throw e
            } catch (e: Exception) {
                Attempt.Failed(Failure.ERROR, "the request could not be made")
            }
            val decision = (attempt as? Attempt.Text)?.let { Decision.parse(it.text) }
            val problem = if (attempt is Attempt.Failed) attempt.reason else UNREADABLE
            when {
                attempt is Attempt.Failed -> record(
                    app, sender, label, if (attempt.failure == Failure.OFFLINE) Outcome.NO_CONNECTION else Outcome.FAILED,
                    attempt.status, attempt.requests, problem,
                )
                decision == null -> record(app, sender, label, Outcome.FAILED, 200, 1, problem)
                else -> record(app, sender, label, Outcome.OK, 200, 1, "")
            }
            if (decision != null) return Result(Answer(decision, label), "")
            problems += "${provider.name}: $problem"
        }
        return Result(null, problems.joinToString(", ").ifEmpty { "No AI is set up" })
    }

    private const val UNREADABLE = "unreadable answer"

    private suspend fun record(app: String, sender: String, model: String, outcome: String, status: Int, attempt: Int, reason: String) =
        ActivityLog.record(
            type = EventType.BACKUP_REQUEST, platform = app, sender = sender, model = model,
            attempt = attempt, outcome = outcome, httpStatus = status, reason = reason,
        )

    class Test(val ok: Boolean, val message: String)

    /** Sends one harmless message to a backup provider, in the same way as a real one. */
    suspend fun test(provider: AiProvider): Test {
        val prompt = ReplyPrompt.Prompt(
            "You answer messages for the owner of a phone. Answer with JSON: action, reason, reply. " +
                "The action is always reply, and the reply is a short friendly greeting.\n",
            "{\"new_messages\":[{\"from\":\"them\",\"text\":\"hi, how are you?\"}]}",
        )
        val started = System.currentTimeMillis()
        val attempt = try {
            OpenAiApi.ask(provider, prompt, 20_000)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return Test(false, "The request could not be made. Check the address and key.")
        }
        val seconds = (System.currentTimeMillis() - started) / 1000.0
        return when {
            attempt is Attempt.Failed -> Test(false, attempt.reason.replaceFirstChar(Char::uppercase))
            Decision.parse((attempt as Attempt.Text).text) == null -> Test(false, "It answered, but not in the format Sentry needs. Try another model.")
            else -> Test(true, "Works. It answered in %.1f s.".format(java.util.Locale.US, seconds))
        }
    }
}
