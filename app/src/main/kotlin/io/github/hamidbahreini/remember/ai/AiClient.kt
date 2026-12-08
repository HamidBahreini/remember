package io.github.hamidbahreini.remember.ai

import io.github.hamidbahreini.remember.data.entities.AiProvider
import io.github.hamidbahreini.remember.settings.ThinkingLevel
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.flow.Flow

/**
 * The provider layer (SPEC §6.1): one way to ask any AI provider. Gemini is the only provider for now; Claude can be
 * added later as another [AiClient].
 */
interface AiClient {
    val provider: AiProvider

    /**
     * Streams the answer to [request], asked with [key]: [AiEvent.Text] for each piece of the answer as it arrives, then
     * one [AiEvent.Done] (never an [AiEvent.Switched]: a client asks only the model it is given). A refusal or a failure
     * ends the flow with an [AiException]. Cancelling the collection stops the answer.
     */
    fun stream(key: String, request: AiRequest): Flow<AiEvent>
}

/** The AI clients of the app, one per provider. */
class AiClients(private val all: List<AiClient>) {
    fun of(provider: AiProvider): AiClient = all.firstOrNull { it.provider == provider } ?: error("no client for ${provider.code}")
}

/**
 * One question to a model.
 *
 * @property system the instructions for the whole conversation (from the prompt templates), or null
 * @property turns the conversation so far, oldest first, ending with the new question
 * @property maxOutputTokens the most the answer may use, thinking included; null: the provider's own limit
 * @property retries ask again by itself, after a pause, when the provider is busy or has a problem on its side; false
 *   when a second model waits (SPEC §6.1)
 * @property startWithinMillis the answer must start (the provider's first event arrive) this soon after asking, or the
 *   question ends with [AiProblem.Timeout]; null: only the provider's own limits
 */
data class AiRequest(
    val model: String,
    val system: String?,
    val turns: List<AiTurn>,
    val thinking: ThinkingLevel,
    val maxOutputTokens: Int? = null,
    val retries: Boolean = true,
    val startWithinMillis: Long? = null,
)

/** One turn of a conversation. */
sealed interface AiTurn {
    val text: String

    data class User(override val text: String) : AiTurn

    /**
     * An earlier answer of the model.
     *
     * @property providerData what the provider needs back exactly as it sent it ([AiAnswer.providerData]), or null
     */
    data class Model(override val text: String, val providerData: String? = null) : AiTurn
}

/**
 * Token counts as the provider reported them.
 *
 * @property input every input token, [cached] included
 * @property output the answer's tokens, without thinking
 * @property thinking the thinking tokens (billed as output)
 */
data class AiUsage(val input: Long, val output: Long, val thinking: Long = 0, val cached: Long = 0)

/**
 * A finished answer.
 *
 * @property model the model that answered, as the provider named it
 * @property usage the provider's token counts, or null if it sent none
 * @property providerData what the provider needs back with this answer in the next turn (Gemini: the answer's steps,
 *   thought signatures included), or null
 * @property cutShort the answer reached the length limit and is incomplete
 */
data class AiAnswer(
    val text: String,
    val model: String,
    val usage: AiUsage?,
    val providerData: String?,
    val cutShort: Boolean = false,
)

sealed interface AiEvent {
    /** The next piece of the answer. */
    data class Text(val text: String) : AiEvent

    /** The whole answer; [usageId] is its usage record, once the app wrote one. */
    data class Done(val answer: AiAnswer, val usageId: Long? = null) : AiEvent

    /**
     * [from] gave no answer because of [problem] (busy, a problem on its side, no start in time, or its daily limit used
     * up), so the same question went to the second model, [to] (SPEC §6.1). Comes before any text. [limitUntil]: for a
     * used-up daily limit, when it starts again; until then questions go straight to [to].
     */
    data class Switched(val from: String, val to: String, val problem: AiProblem, val limitUntil: Instant? = null) : AiEvent
}

/** Why an answer didn't come. Each has its own message in the app (en/fa). */
enum class AiProblem {
    /** No key is saved for the provider. */
    NoKey,

    /** The provider didn't accept the key (missing, wrong or expired). */
    WrongKey,

    /** The daily limit is used up; it resets at midnight Pacific time. Never retried. */
    DailyLimit,

    /** Too many questions in a short time, still after the retries. */
    Busy,

    /** The prepaid credit is used up. */
    NoCredit,

    /** A requirement of the key's project isn't met (for example billing is off). */
    BillingOff,

    /** The key may not do this (a restricted project, verification needed, a key reported as leaked). */
    PermissionDenied,

    /** The provider doesn't know the model named in Settings → AI. */
    UnknownModel,

    /** The provider's safety rules stopped the answer. */
    Blocked,

    /** The provider refused the request as written. */
    BadRequest,

    /** A problem on the provider's side, still after the retries. */
    ServerError,

    /** No connection to the provider. */
    Offline,

    /** The provider took too long. */
    Timeout,

    /** The provider's answer couldn't be read, or it broke off. */
    BadAnswer,

    /** On the paid tier, this month's budget is used up: the app didn't ask (SPEC §6.2). "Ask anyway" asks all the same. */
    BudgetUsedUp,
}

/**
 * The provider refused a question or no answer came.
 *
 * @property status the HTTP status, if there was one
 * @property code the provider's own error code ("quota_exceeded", …), if it sent one
 * @property detail the provider's own message, shown to me under the app's message; never logged
 */
class AiException(
    val problem: AiProblem,
    val status: Int? = null,
    val code: String? = null,
    val detail: String? = null,
    cause: Throwable? = null,
) : IOException("${problem.name}${status?.let { " $it" }.orEmpty()}${code?.let { " $it" }.orEmpty()}", cause) {

    /** Worth asking again by itself after a pause (only before any of the answer arrived). */
    val retryable: Boolean get() = problem == AiProblem.Busy || problem == AiProblem.ServerError

    /**
     * Worth asking the second model instead (only before any of the answer arrived): the first is busy or slow, or its
     * daily limit is used up (each model has its own).
     */
    val anotherModelMayAnswer: Boolean get() = retryable || problem == AiProblem.Timeout || problem == AiProblem.DailyLimit
}
