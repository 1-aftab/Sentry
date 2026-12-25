package com.aesterisks.sentry.data.ai

import com.aesterisks.sentry.data.activity.ActivityLog
import com.aesterisks.sentry.data.activity.EventType
import com.aesterisks.sentry.data.activity.Outcome
import com.aesterisks.sentry.data.automation.Decision
import com.aesterisks.sentry.data.automation.FlagAction
import com.aesterisks.sentry.data.automation.PrivateContent
import com.aesterisks.sentry.data.automation.ReplyPrompt
import com.aesterisks.sentry.data.gemini.GeminiApi
import com.aesterisks.sentry.data.prefs.SentryPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Finds an AI that can answer a message: Gemini first, then the owner's backup providers in their order.
 * All of them get the same prompt, and their answers go through the same checks. Only auto-replies come
 * through here.
 */
object ReplyAi {
    /** @param model which model answered, also naming the provider when it wasn't Gemini. */
    class Answer(val decision: Decision, val model: String)

    /**
     * [answer] is null when there is nothing to send, and [problem] says why. [trace] is who was asked and
     * how long each one took.
     */
    class Result(val answer: Answer?, val problem: String, val trace: String)

    /** All providers and retries together. */
    const val BUDGET_MS = 10_000L
    /** Without an answer after this, the next provider is asked too. */
    const val NEXT_AFTER_MS = 3_000L

    val hasGemini: Boolean get() = SentryPreferences.liveApiKey.value.isNotBlank()

    /** False when there is no AI to ask at all. */
    val available: Boolean get() = hasGemini || Providers.usable.isNotEmpty()

    /** An answer that may be sent, or [problem] when it must not be. */
    private class Found(val answer: Answer, val problem: String?)

    suspend fun ask(prompt: ReplyPrompt.Prompt, app: String, sender: String): Result {
        val started = System.currentTimeMillis()
        val trace = Trace()
        val (resting, backups) = Providers.usable.partition { Health.shared.rest(it.tag) != null }
        var geminiRests = false

        val runners = mutableListOf<suspend () -> Race.End<Found>>()
        if (hasGemini) {
            runners += {
                val gemini = askGemini(prompt, app, sender, trace, hasBackup = backups.isNotEmpty())
                geminiRests = gemini == null
                gemini ?: Race.Lost
            }
        }
        backups.forEach { runners += { askBackup(it, prompt, app, sender, trace) } }
        var found = Race.first(runners, NEXT_AFTER_MS, BUDGET_MS)

        // Better to try those that kept failing than to give up.
        val left = BUDGET_MS - (System.currentTimeMillis() - started)
        if (found == null && left > 1_000) {
            val again = mutableListOf<suspend () -> Race.End<Found>>()
            if (geminiRests) again += { askGemini(prompt, app, sender, trace, hasBackup = false) ?: Race.Lost }
            resting.filter { Health.shared.rest(it.tag)?.limit != true }.forEach { again += { askBackup(it, prompt, app, sender, trace) } }
            found = Race.first(again, NEXT_AFTER_MS, left)
        }
        resting.filter { !trace.has(it.name) }.forEach { trace.skipped(it.name, Health.shared.rest(it.tag)?.reason.orEmpty()) }

        val problem = when {
            found != null -> found.problem.orEmpty()
            System.currentTimeMillis() - started >= BUDGET_MS - 100 -> "No AI answered in time"
            else -> "No AI could answer"
        }
        return Result(found?.answer?.takeIf { found.problem == null }, problem, trace.toString())
    }

    private fun judge(decision: Decision, model: String): Race.End<Found> {
        val problem = if (decision.action == FlagAction.REPLY) PrivateContent.problemWithReply(decision.reply) else null
        val found = Found(Answer(decision, model), problem)
        return if (problem == null) Race.Won(found) else Race.Refused(found)
    }

    /** Null when nothing was asked, because every model has been failing. */
    private suspend fun askGemini(
        prompt: ReplyPrompt.Prompt, app: String, sender: String, trace: Trace, hasBackup: Boolean,
    ): Race.End<Found>? {
        val step = trace.start("Gemini")
        try {
            val result = GeminiApi.generate(
                platform = app, sender = sender, budgetMs = BUDGET_MS, attemptTimeoutMs = BUDGET_MS,
                switchAfterMs = BUDGET_MS / 2, disableThinking = true, hasBackup = hasBackup,
            ) { ReplyPrompt.payload(prompt, it) }
            val text = result.text
            if (text == null) {
                when {
                    result.resting -> trace.remove(step)
                    result.asked -> step.end(result.error.removePrefix("Gemini "))
                    else -> step.skip(result.error)
                }
                return if (result.resting) null else Race.Lost
            }
            val decision = Decision.parse(text)
            if (decision == null) {
                Health.shared.failed(GeminiApi.healthKey(result.model), UNREADABLE)
                step.end(UNREADABLE)
                return Race.Lost
            }
            Health.shared.ok(GeminiApi.healthKey(result.model))
            step.end()
            return judge(decision, result.model)
        } finally {
            step.end(STOPPED)
        }
    }

    private suspend fun askBackup(
        provider: AiProvider, prompt: ReplyPrompt.Prompt, app: String, sender: String, trace: Trace,
    ): Race.End<Found> {
        val label = "${provider.name} · ${provider.model}"
        val step = trace.start(provider.name)
        val attempt = try {
            OpenAiApi.ask(provider, prompt, BUDGET_MS)
        } catch (e: CancellationException) {
            step.end(STOPPED)
            if (step.tookMs >= NEXT_AFTER_MS) Health.shared.failed(provider.tag, "too slow")
            withContext(NonCancellable) { record(app, sender, label, Outcome.CANCELLED, 0, 1, "no longer needed", step.tookMs) }
            throw e
        } catch (e: Exception) {
            // Not logged, because the message could quote a header.
            Attempt.Failed(Failure.ERROR, "the request could not be made")
        }
        val decision = (attempt as? Attempt.Text)?.let { Decision.parse(it.text) }
        if (decision != null) {
            step.end()
            Health.shared.ok(provider.tag)
            record(app, sender, label, Outcome.OK, 200, attempt.requests, "", step.tookMs)
            return judge(decision, label)
        }
        val failed = attempt as? Attempt.Failed ?: Attempt.Failed(Failure.ERROR, UNREADABLE, 200)
        step.end(failed.reason)
        when (failed.failure) {
            Failure.LIMIT -> Health.shared.limited(provider.tag, failed.until ?: (System.currentTimeMillis() + 60_000L), failed.reason)
            Failure.KEY, Failure.MODEL -> Health.shared.broken(provider.tag, failed.reason)
            Failure.ERROR -> Health.shared.failed(provider.tag, failed.reason)
            Failure.OFFLINE -> Unit
        }
        val outcome = if (failed.failure == Failure.OFFLINE) Outcome.NO_CONNECTION else Outcome.FAILED
        record(app, sender, label, outcome, failed.status, failed.requests, failed.reason, step.tookMs)
        return Race.Lost
    }

    private const val UNREADABLE = "unreadable answer"
    private const val STOPPED = "stopped"

    private suspend fun record(
        app: String, sender: String, model: String, outcome: String, status: Int, attempt: Int, reason: String, tookMs: Long,
    ) = ActivityLog.record(
        type = EventType.BACKUP_REQUEST, platform = app, sender = sender, model = model,
        attempt = attempt, outcome = outcome, httpStatus = status, reason = reason, tookMs = tookMs,
    )

    /**
     * Asks for plain text, such as the summary of a chat: Gemini first, then the backups in their
     * order. It never touches a reply, so it runs outside the 10 second budget.
     */
    suspend fun askText(system: String, user: String, app: String, budgetMs: Long = 15_000L): String? {
        if (hasGemini) {
            val result = try {
                GeminiApi.generate(
                    platform = app, sender = "", budgetMs = budgetMs, attemptTimeoutMs = budgetMs,
                    switchAfterMs = budgetMs, disableThinking = true, hasBackup = Providers.usable.isNotEmpty(),
                ) { ReplyPrompt.textPayload(system, user, it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            result?.text?.takeIf { it.isNotBlank() }?.let { return it }
        }
        val prompt = ReplyPrompt.Prompt(system, user)
        for (provider in Providers.usable.filter { Health.shared.rest(it.tag) == null }) {
            val attempt = try {
                OpenAiApi.askText(provider, prompt, budgetMs)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            (attempt as? Attempt.Text)?.text?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return null
    }

    // ---------------------------------------------------------------- testing a provider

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
        val took = seconds(System.currentTimeMillis() - started)
        if (attempt is Attempt.Failed) return Test(false, attempt.reason.replaceFirstChar(Char::uppercase))
        if (Decision.parse((attempt as Attempt.Text).text) == null) {
            return Test(false, "It answered, but not in the format Sentry needs. Try another model.")
        }
        Health.shared.ok(provider.tag)
        return Test(true, "Works. It answered in $took.")
    }

    fun seconds(ms: Long): String = String.format(Locale.US, "%.1f s", ms / 1000.0)
}

/** Who was asked for one reply, how long each took and how it ended. Holds no message text. */
internal class Trace(private val now: () -> Long = System::currentTimeMillis) {
    inner class Step(val name: String) {
        private val startedAt = now()
        var tookMs = -1L
            private set
        var problem = ""
            private set
        private var ended = false

        /** Only the first call counts. */
        fun end(problem: String = "") {
            if (ended) return
            ended = true
            tookMs = now() - startedAt
            this.problem = problem
        }

        fun skip(reason: String) {
            ended = true
            problem = reason
        }
    }

    private val steps = mutableListOf<Step>()

    @Synchronized fun start(name: String): Step = Step(name).also { steps += it }

    @Synchronized fun skipped(name: String, reason: String) {
        steps += Step(name).also { it.skip(reason) }
    }

    @Synchronized fun remove(step: Step) {
        steps -= step
    }

    @Synchronized fun has(name: String): Boolean = steps.any { it.name == name }

    /** "Gemini 3.8 s, stopped → Groq 0.8 s" */
    @Synchronized override fun toString(): String = steps.joinToString(" → ") { step ->
        val time = if (step.tookMs < 0) "skipped" else ReplyAi.seconds(step.tookMs)
        "${step.name} $time" + if (step.problem.isEmpty()) "" else ", ${step.problem}"
    }
}
