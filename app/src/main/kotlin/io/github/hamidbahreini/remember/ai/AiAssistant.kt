package io.github.hamidbahreini.remember.ai

import android.util.Log
import io.github.hamidbahreini.remember.data.dao.UsageDao
import io.github.hamidbahreini.remember.data.entities.AiFeature
import io.github.hamidbahreini.remember.data.entities.AiOutcome
import io.github.hamidbahreini.remember.data.entities.AiProvider
import io.github.hamidbahreini.remember.data.entities.UsageRecordEntity
import io.github.hamidbahreini.remember.settings.AiFeatureSettings
import io.github.hamidbahreini.remember.settings.AppSettings
import io.github.hamidbahreini.remember.settings.ThinkingLevel
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext

/**
 * Asks the AI for the app's features (SPEC §6): with my key, the model and thinking level chosen for the feature in
 * Settings → AI, and a usage record for every call (SPEC §6.1) — also for an answer I stopped or one that failed.
 * When the model is busy or its answer doesn't start in time, the question goes once to the second model of
 * Settings → AI. Logs only steps and counts, never the key, a question or an answer.
 */
@Singleton
class AiAssistant(
    private val clients: AiClients,
    private val keys: ApiKeyStore,
    private val settings: AppSettings,
    private val usage: UsageDao,
    private val clock: Clock,
    private val log: (String) -> Unit,
) {
    @Inject
    constructor(clients: AiClients, keys: ApiKeyStore, settings: AppSettings, usage: UsageDao, clock: Clock) :
        this(clients, keys, settings, usage, clock, { Log.i(AiLogTag, it) })

    /**
     * Streams the answer to [turns] (the last one is the new question) for [feature]; see [AiClient.stream]. The
     * [AiEvent.Done] carries the id of the call's usage record.
     *
     * With a second model set (SPEC §6.1), the first model is asked once, without retries, and its answer must start
     * within [StartWithinMillis]. If it is busy, has a problem on its side or doesn't start in time, and none of its
     * answer came, an [AiEvent.Switched] tells so and the second model gets the same question, with the usual retries.
     */
    fun ask(feature: AiFeature, system: String?, turns: List<AiTurn>, maxOutputTokens: Int? = null, provider: AiProvider = AiProvider.Gemini): Flow<AiEvent> = flow {
        val key = keys.key(provider) ?: throw AiException(AiProblem.NoKey)
        val chosen = chosenFor(feature)
        val second = secondModelFor(chosen.model)
        var started = false
        try {
            askOnce(provider, feature, key, firstRequest(chosen, system, turns, maxOutputTokens, second)).collect { event ->
                if (event is AiEvent.Text && event.text.isNotEmpty()) started = true
                emit(event)
            }
        } catch (e: AiException) {
            if (second == null || started || !e.anotherModelMayAnswer) throw e
            log("${feature.code}: ${chosen.model} gave no answer (${e.problem.name}); asking the second model, $second")
            emit(AiEvent.Switched(from = chosen.model, to = second, problem = e.problem))
            // Another model can't use the first one's steps (its thought signatures): earlier answers go as plain text.
            val plain = turns.map { if (it is AiTurn.Model) it.copy(providerData = null) else it }
            emitAll(askOnce(provider, feature, key, AiRequest(second, system, plain, chosen.thinking, maxOutputTokens)))
        }
    }

    /** One model's answer to [request], with its usage record: complete, stopped or failed. */
    private fun askOnce(provider: AiProvider, feature: AiFeature, key: String, request: AiRequest): Flow<AiEvent> = flow {
        val sent = (request.system?.length ?: 0) + request.turns.sumOf { it.text.length }
        log(
            "${feature.code}: asking ${request.model}, thinking ${request.thinking.code}, ${request.turns.size} turns, $sent characters" +
                (request.startWithinMillis?.let { ", no retries, the answer must start within ${it / 1000} s" }.orEmpty()),
        )
        var received = 0
        var recorded = false
        try {
            clients.of(provider).stream(key, request).collect { event ->
                when (event) {
                    is AiEvent.Text -> {
                        received += event.text.length
                        emit(event)
                    }
                    is AiEvent.Done -> {
                        val id = record(provider, feature, request.model, event.answer.model, event.answer.usage, AiOutcome.Complete)
                        recorded = true
                        emit(event.copy(usageId = id))
                    }
                    is AiEvent.Switched -> emit(event)
                }
            }
        } catch (e: CancellationException) {
            if (!recorded) {
                log("${feature.code}: stopped after $received characters of the answer")
                withContext(NonCancellable) { record(provider, feature, request.model, request.model, estimate(sent, received), AiOutcome.Stopped) }
            }
            throw e
        } catch (e: AiException) {
            if (!recorded) {
                // Google bills what the model made; a refusal before the answer made nothing.
                val tokens = if (received > 0) estimate(sent, received) else AiUsage(0, 0)
                withContext(NonCancellable) { record(provider, feature, request.model, request.model, tokens, AiOutcome.Failed) }
            }
            throw e
        }
    }

    /**
     * "Test connection" in Settings → AI: a tiny question to the model Ask AI uses, then to the second model, if one
     * is set; each is asked the way Ask AI asks it, and each gets its own result. Any answer counts, even one cut short.
     */
    suspend fun testConnection(provider: AiProvider = AiProvider.Gemini): List<ConnectionResult> {
        val chosen = chosenFor(AiFeature.TestConnection)
        val second = secondModelFor(chosen.model)
        val question = listOf(AiTurn.User(TestQuestion))
        val requests = listOfNotNull(
            firstRequest(chosen, system = null, question, TestMaxTokens, second),
            second?.let { AiRequest(it, null, question, chosen.thinking, TestMaxTokens) },
        )
        return requests.map { request ->
            try {
                val key = keys.key(provider) ?: throw AiException(AiProblem.NoKey)
                val done = askOnce(provider, AiFeature.TestConnection, key, request).filterIsInstance<AiEvent.Done>().first()
                ConnectionResult.Connected(done.answer.model)
            } catch (e: AiException) {
                ConnectionResult.Failed(e.problem, request.model, e.detail)
            }
        }
    }

    /** The model and thinking level for [feature]; the connection test uses Ask AI's model, thinking little. */
    private suspend fun chosenFor(feature: AiFeature): AiFeatureSettings = when (feature) {
        AiFeature.TestConnection -> settings.aiFeature(AiFeature.AskAi).first().copy(thinking = ThinkingLevel.Low)
        else -> settings.aiFeature(feature).first()
    }

    /** The second model of Settings → AI, or null if there is none or it is the [first] one. */
    private suspend fun secondModelFor(first: String): String? = settings.aiSecondModel.first()?.takeIf { it != first }

    /** The question to the [chosen] model: when a [second] model waits, without retries and with a time to start. */
    private fun firstRequest(chosen: AiFeatureSettings, system: String?, turns: List<AiTurn>, maxOutputTokens: Int?, second: String?) = AiRequest(
        model = chosen.model,
        system = system,
        turns = turns,
        thinking = chosen.thinking,
        maxOutputTokens = maxOutputTokens,
        retries = second == null,
        startWithinMillis = if (second == null) null else StartWithinMillis,
    )

    /**
     * Writes the usage record of one call and returns its id. The cost is estimated at the price of the answering
     * model (or, if the table has none for it, of the model asked for) on the day of the call in Pacific time. It is
     * written on the free tier too, marked as not paid: there nothing is charged.
     */
    private suspend fun record(provider: AiProvider, feature: AiFeature, asked: String, answered: String, tokens: AiUsage?, outcome: AiOutcome): Long {
        val at = clock.instant()
        val counted = tokens ?: AiUsage(0, 0)
        val output = counted.output + counted.thinking
        val prices = settings.aiPrices.first()
        val cost = prices.estimateMicroUsd(provider, answered, at, counted.input, output, counted.cached)
            ?: prices.estimateMicroUsd(provider, asked, at, counted.input, output, counted.cached)
            ?: 0
        return usage.insert(
            UsageRecordEntity(
                provider = provider,
                model = answered,
                feature = feature,
                tokensIn = counted.input,
                tokensOut = output,
                tokensThinking = counted.thinking,
                tokensCached = counted.cached,
                estCostMicroUsd = cost,
                paidTier = settings.aiPaidTier.first(),
                outcome = outcome,
                at = at,
            ),
        )
    }

    companion object {
        /**
         * How long the first model may take to start its answer when a second model waits: about 30 s (the owner's
         * choice, 2026-12-07). On the free tier gemini-3.8-flash's headers alone took about 15 s.
         */
        const val StartWithinMillis = 30_000L

        /** The connection test's question: short, so it costs next to nothing. */
        const val TestQuestion = "Reply with the single word OK."
        private const val TestMaxTokens = 512

        /** About four characters per token: an estimate for a call whose real counts never came. */
        private const val CharactersPerToken = 4

        internal fun estimate(sentCharacters: Int, receivedCharacters: Int) =
            AiUsage(input = ceilDiv(sentCharacters), output = ceilDiv(receivedCharacters))

        private fun ceilDiv(characters: Int): Long = ((characters + CharactersPerToken - 1) / CharactersPerToken).toLong()
    }
}

/** What "Test connection" found. */
sealed interface ConnectionResult {
    /** [model] answered. */
    data class Connected(val model: String) : ConnectionResult

    /** No answer from [model], because of [problem]; [detail] is the provider's own message. */
    data class Failed(val problem: AiProblem, val model: String, val detail: String?) : ConnectionResult
}
