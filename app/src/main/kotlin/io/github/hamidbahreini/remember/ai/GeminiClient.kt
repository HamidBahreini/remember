package io.github.hamidbahreini.remember.ai

import android.util.Log
import io.github.hamidbahreini.remember.data.entities.AiProvider
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToLong
import kotlin.random.Random
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSource

/** The log tag of the AI features: steps, token counts and errors; never a key, a question or an answer. */
const val AiLogTag = "RememberAi"

/**
 * Gemini through the Interactions API (SPEC §6.1; Google's docs checked on 2026-12-07): `POST /v1beta/interactions`,
 * streamed, with `store: false`, so Google keeps no conversation. The app sends the whole conversation each time,
 * the model's earlier steps exactly as they came (they carry the thought signatures Gemini needs back).
 *
 * Per-minute limits and problems on Google's side are retried with growing pauses and jitter, but only before any of
 * the answer arrived and not when a second model waits ([AiRequest.retries]); the daily limit, a wrong key, an empty
 * balance or billing that is off never are.
 */
class GeminiClient(
    http: OkHttpClient,
    private val baseUrl: HttpUrl = GeminiApi,
    private val pause: suspend (Long) -> Unit = { delay(it) },
    private val random: Random = Random.Default,
    private val log: (String) -> Unit = { Log.i(AiLogTag, it) },
    private val stallMillis: Long = StallMillis,
) : AiClient {
    override val provider = AiProvider.Gemini

    // While the model thinks, no byte arrives for a while.
    private val http = http.newBuilder().readTimeout(ReadTimeoutSeconds, TimeUnit.SECONDS).build()

    override fun stream(key: String, request: AiRequest): Flow<AiEvent> = flow {
        val body = requestJson(request)
        val maxRetries = if (request.retries) MaxRetries else 0
        var retries = 0
        while (true) {
            val answer = AnswerBuilder(request.model)
            try {
                events(key, body, request.startWithinMillis).collect { event -> answer.take(event)?.let { emit(AiEvent.Text(it)) } }
                val done = answer.finish()
                val usage = done.usage
                log(
                    "Gemini: ${done.model} answered, status ${answer.status}" +
                        (usage?.let { ", tokens in ${it.input} (cached ${it.cached}), out ${it.output}, thinking ${it.thinking}" } ?: ", no token counts") +
                        ", ${answer.stepCount} steps" +
                        (if (answer.ignoredText > 0) ", ${answer.ignoredText} characters outside the answer left out" else ""),
                )
                emit(AiEvent.Done(done))
                return@flow
            } catch (e: AiException) {
                // A problem that arrives after I stopped the question doesn't change that I stopped it.
                currentCoroutineContext().ensureActive()
                if (!e.retryable || answer.hasText || retries >= maxRetries) {
                    log(
                        "Gemini: failed: ${e.message}${if (answer.hasText) ", after part of the answer" else ""}" +
                            (if (answer.ignoredText > 0) ", ${answer.ignoredText} characters outside the answer left out" else ""),
                    )
                    throw e
                }
                val wait = backoffMillis(retries)
                log("Gemini: try ${retries + 1} failed: ${e.message}; again in $wait ms")
                pause(wait)
                retries++
            }
        }
    }

    /** About 1, 2 and 4 seconds, each between half and one and a half times that, so retries don't arrive together. */
    internal fun backoffMillis(retry: Int): Long = (BaseBackoffMillis * (1L shl retry) * (0.5 + random.nextDouble())).roundToLong()

    /**
     * The events of one try, each `data:` of the stream as a JSON object. A try that hears no event for
     * [stallMillis] ends with [AiProblem.Timeout]. Google keeps a stream open with keep-alive comments, which reset
     * the read timeout, so without this a stream that never gets an answer would wait for ever (seen on the phone on
     * 2026-12-07 on the free tier: streams with nothing but keep-alives for 90 s and more, next to good answers that
     * came 79 s after the headers). With [startWithinMillis], a try whose first event hasn't come that long after
     * asking ends with [AiProblem.Timeout] too (code `slow_start`): a second model is waiting.
     */
    private fun events(key: String, body: String, startWithinMillis: Long?): Flow<JsonObject> = callbackFlow {
        val asked = System.nanoTime()
        val heard = AtomicLong(asked)
        val firstEvent = AtomicLong()
        val events = AtomicInteger()
        // Every line by its kind, never its text: tells a silent stream from one that sends only keep-alives.
        val lines = LineKinds()
        val kinds = EventKinds() // each event's type and its step's or delta's type, never their content
        fun since(start: Long) = String.format(Locale.ROOT, "%.1f s", (System.nanoTime() - start) / 1e9)
        fun heardSoFar() = "${events.get()} events ($lines)" + kinds.toString().takeIf { it.isNotEmpty() }?.let { ": $it" }.orEmpty() +
            firstEvent.get().takeIf { it != 0L }?.let { String.format(Locale.ROOT, ", the first %.1f s after asking", (it - asked) / 1e9) }.orEmpty()
        val stopping = AtomicBoolean() // the app stops this try itself: a break after that is no news
        val url = baseUrl.newBuilder().addPathSegments("v1beta/interactions").build()
        val call = http.newCall(
            Request.Builder().url(url)
                .header("x-goog-api-key", key)
                .header("Api-Revision", ApiRevision)
                .header("Accept", "text/event-stream")
                .post(body.toRequestBody(JsonType))
                .build(),
        )
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                // The app stopped this try itself (Stop, or the watchdog): the cancelled call is no news, and closing
                // with a problem here could reach the question before the stop does (seen on the phone, 2026-12-08).
                if (stopping.get()) return
                log("Gemini: no connection: ${e.javaClass.simpleName}")
                close(networkProblem(e))
            }

            override fun onResponse(call: Call, response: Response) {
                response.use {
                    try {
                        if (!response.isSuccessful) {
                            close(httpProblem(response))
                            return
                        }
                        log("Gemini: HTTP ${response.code} after ${since(asked)}, streaming")
                        heard.set(System.nanoTime())
                        readEvents(response.body.source(), onLine = lines::count) { data ->
                            heard.set(System.nanoTime())
                            firstEvent.compareAndSet(0, System.nanoTime())
                            events.incrementAndGet()
                            if (data.trim() == "[DONE]") return@readEvents false
                            val event = parse(data)
                            kinds.add(event)
                            trySendBlocking(event).isSuccess
                        }
                        log("Gemini: stream ended after ${heardSoFar()}")
                        close()
                    } catch (e: AiException) {
                        close(e)
                    } catch (e: IOException) {
                        if (stopping.get()) return // as in onFailure
                        log("Gemini: connection lost after ${heardSoFar()}: ${e.javaClass.simpleName}")
                        close(networkProblem(e))
                    }
                }
            }
        })
        val watchdog = launch {
            val limit = minOf(stallMillis, startWithinMillis ?: stallMillis)
            while (true) {
                delay((limit / 4).coerceIn(1, 1_000)) // so a limit is noticed within a second
                val now = System.nanoTime()
                val waited = (now - asked) / 1_000_000
                val quiet = (now - heard.get()) / 1_000_000
                val stop = when {
                    startWithinMillis != null && firstEvent.get() == 0L && waited >= startWithinMillis -> {
                        log("Gemini: no answer started ${waited / 1000} s after asking (${heardSoFar()}); stopped")
                        AiException(AiProblem.Timeout, code = "slow_start")
                    }
                    quiet >= stallMillis -> {
                        log("Gemini: nothing heard for ${quiet / 1000} s after ${heardSoFar()}; stopped")
                        AiException(AiProblem.Timeout)
                    }
                    else -> null
                }
                if (stop != null) {
                    stopping.set(true)
                    close(stop)
                    call.cancel()
                    break
                }
            }
        }
        awaitClose {
            stopping.set(true)
            watchdog.cancel()
            call.cancel()
        }
    }

    companion object {
        val GeminiApi: HttpUrl = "https://generativelanguage.googleapis.com/".toHttpUrl()

        /** The API revision the examples in Google's docs use (checked on 2026-12-07), so answers keep their shape. */
        const val ApiRevision = "2026-05-20"

        const val MaxRetries = 3
        private const val BaseBackoffMillis = 1000L
        private const val ReadTimeoutSeconds = 120L

        /**
         * How long a try may hear nothing of the answer (no event, only keep-alives) before it gives up: about twice
         * the longest wait for a good answer seen on the free tier (79 s). Stop ends a wait sooner.
         */
        const val StallMillis = 150_000L
        private val JsonType = "application/json; charset=utf-8".toMediaType()
        private val json = Json { ignoreUnknownKeys = true }

        /** Codes Google uses when its safety rules or similar stop an answer ("generation blocked"). */
        private val BlockCodes = setOf(
            "safety", "recitation", "language", "prohibited_content", "spii", "blocklist", "content_blocked",
            "image_safety", "image_prohibited_content", "image_recitation", "image_other",
        )

        /** The request body: the conversation as steps, no sampling settings (Gemini 3.6 and later ignore them). */
        internal fun requestJson(request: AiRequest): String = buildJsonObject {
            put("model", request.model)
            putJsonArray("input") { request.turns.forEach { turn -> stepsOf(turn).forEach { add(it) } } }
            request.system?.takeIf { it.isNotBlank() }?.let { put("system_instruction", it) }
            putJsonObject("generation_config") {
                put("thinking_level", request.thinking.code)
                put("thinking_summaries", "none")
                request.maxOutputTokens?.let { put("max_output_tokens", it) }
            }
            put("stream", true)
            put("store", false)
        }.toString()

        /** A user turn as a `user_input` step; an answer as the steps Gemini sent, or as plain text if it sent none. */
        private fun stepsOf(turn: AiTurn): List<JsonElement> = when (turn) {
            is AiTurn.User -> listOf(textStep("user_input", turn.text))
            is AiTurn.Model -> turn.providerData?.let(::savedSteps) ?: listOf(textStep("model_output", turn.text))
        }

        private fun savedSteps(data: String): List<JsonElement>? = try {
            (json.parseToJsonElement(data) as? JsonArray)?.takeIf { it.isNotEmpty() }
        } catch (_: SerializationException) {
            null
        }

        private fun textStep(type: String, text: String) = buildJsonObject {
            put("type", type)
            putJsonArray("content") { addJsonObject { put("type", "text"); put("text", text) } }
        }

        /** What a Gemini error code (or, without one, the HTTP status) means for me. */
        internal fun problemOf(status: Int?, code: String?): AiProblem = when (code) {
            "quota_exceeded" -> AiProblem.DailyLimit
            "rate_limit_exceeded", "too_many_requests" -> AiProblem.Busy
            "authentication" -> AiProblem.WrongKey
            "payment_required" -> AiProblem.NoCredit
            "failed_precondition" -> AiProblem.BillingOff
            "permission_denied" -> AiProblem.PermissionDenied
            "not_found", "model_not_found" -> AiProblem.UnknownModel
            in BlockCodes -> AiProblem.Blocked
            "api_error", "service_unavailable", "deadline_exceeded", "gateway_timeout" -> AiProblem.ServerError
            "invalid_request", "parameter_unknown", "out_of_range" -> AiProblem.BadRequest
            else -> when (status) {
                null -> AiProblem.BadAnswer
                401 -> AiProblem.WrongKey
                402 -> AiProblem.NoCredit
                403 -> AiProblem.PermissionDenied
                404 -> AiProblem.UnknownModel
                408, 429 -> AiProblem.Busy
                in 500..599 -> AiProblem.ServerError
                else -> AiProblem.BadRequest
            }
        }

        private fun httpProblem(response: Response): AiException {
            val error = try {
                (json.parseToJsonElement(response.body.string()) as? JsonObject)?.obj("error")
            } catch (_: SerializationException) {
                null
            } catch (_: IOException) {
                null
            }
            return errorOf(error, response.code)
        }

        /** An `error` object of an answer or of an `error` event: `{"code": "quota_exceeded", "message": "…"}`. */
        internal fun errorOf(error: JsonObject?, status: Int?): AiException {
            // The newer API sends a word as the code; the older one a number, with the word in "status".
            val code = (error?.get("code") as? JsonPrimitive)?.takeIf { it.isString }?.content
            return AiException(problemOf(status, code), status, code, error?.string("message")?.takeIf { it.isNotBlank() })
        }

        private fun networkProblem(e: IOException): AiException = when (e) {
            is AiException -> e
            is UnknownHostException, is ConnectException, is NoRouteToHostException -> AiException(AiProblem.Offline, cause = e)
            is InterruptedIOException -> AiException(AiProblem.Timeout, cause = e)
            else -> AiException(AiProblem.BadAnswer, code = "connection_lost", cause = e)
        }

        private fun parse(data: String): JsonObject = try {
            json.parseToJsonElement(data).jsonObject
        } catch (e: SerializationException) {
            throw AiException(AiProblem.BadAnswer, code = "unreadable_event", cause = e)
        } catch (e: IllegalArgumentException) {
            throw AiException(AiProblem.BadAnswer, code = "unreadable_event", cause = e)
        }

        /**
         * Reads server-sent events: hands the `data:` of each event to [onData] (several `data:` lines joined by a
         * line break) until the stream ends or [onData] returns false. `event:`, `id:` and comment lines are skipped:
         * each Gemini event names its type in its JSON too.
         */
        internal fun readEvents(source: BufferedSource, onLine: (String) -> Unit = {}, onData: (String) -> Boolean) {
            val data = StringBuilder()
            while (true) {
                val line = source.readUtf8Line() ?: break
                onLine(line)
                when {
                    line.isEmpty() -> if (data.isNotEmpty()) {
                        val text = data.toString()
                        data.clear()
                        if (!onData(text)) return
                    }
                    line.startsWith("data:") -> {
                        if (data.isNotEmpty()) data.append('\n')
                        data.append(line.removePrefix("data:").removePrefix(" "))
                    }
                }
            }
            if (data.isNotEmpty()) onData(data.toString())
        }
    }

    /**
     * The kinds of a stream's events in order, for the log: "step.start:thought, step.delta:text ×12, …" (each event's
     * type and its step's or delta's type; no content).
     */
    private class EventKinds {
        private val runs = mutableListOf<Pair<String, Int>>()

        @Synchronized
        fun add(event: JsonObject) {
            val type = event.string("event_type") ?: "?"
            val kind = (event.obj("step") ?: event.obj("delta"))?.string("type")?.let { "$type:$it" } ?: type
            val last = runs.lastOrNull()
            if (last?.first == kind) runs[runs.lastIndex] = kind to last.second + 1 else runs += kind to 1
        }

        @Synchronized
        override fun toString() = runs.joinToString(", ") { (kind, n) -> if (n > 1) "$kind ×$n" else kind }
    }

    /** How many lines of each kind a stream sent, for the log: no text of any line. */
    private class LineKinds {
        private val counts = ConcurrentHashMap<String, AtomicInteger>()

        fun count(line: String) {
            val kind = when {
                line.isEmpty() -> "blank"
                line.startsWith(":") -> "comment"
                else -> line.substringBefore(':', "other").takeIf { it in Fields } ?: "other"
            }
            counts.getOrPut(kind) { AtomicInteger() }.incrementAndGet()
        }

        override fun toString() = counts.entries.sortedBy { it.key }.joinToString(", ") { "${it.value.get()} ${it.key}" }
            .ifEmpty { "no lines" }

        private companion object {
            val Fields = setOf("event", "data", "id", "retry")
        }
    }

    /**
     * Puts one answer together from its events: the text of its `model_output` steps, and every step the model made,
     * rebuilt the way Google's docs describe ("each element in `steps` is the fully assembled version of one
     * `step.start` → `step.delta`(s) → `step.stop` cycle"), to send back in the next turn.
     */
    private class AnswerBuilder(private val asked: String) {
        private val starts = sortedMapOf<Int, JsonObject>()
        private val texts = sortedMapOf<Int, StringBuilder>()
        private val signatures = mutableMapOf<Int, String>()
        private val summaries = mutableMapOf<Int, MutableList<JsonElement>>()
        private var model: String? = null
        private var usage: AiUsage? = null
        private var sentSteps: JsonArray? = null
        private var completed = false
        var status: String? = null
            private set

        val hasText: Boolean get() = texts.values.any { it.isNotEmpty() }

        /** Characters of text that came in other steps than the answer's (left out of it). */
        var ignoredText = 0
            private set
        val stepCount: Int get() = sentSteps?.size ?: starts.size

        /** Takes one event; returns the next piece of the answer's text, if it brought one. */
        fun take(event: JsonObject): String? {
            when (event.string("event_type")) {
                "interaction.created" -> event.obj("interaction")?.string("model")?.let { model = it }
                "step.start" -> {
                    val index = event.int("index") ?: return null
                    val step = event.obj("step") ?: JsonObject(emptyMap())
                    starts[index] = step
                    if (step.string("type") == "model_output") return textOf(step).takeIf { it.isNotEmpty() }?.also { textAt(index).append(it) }
                }
                "step.delta" -> {
                    val index = event.int("index") ?: return null
                    val delta = event.obj("delta") ?: return null
                    when (delta.string("type")) {
                        "text" -> {
                            val text = delta.string("text").orEmpty()
                            if (index !in starts) starts[index] = buildJsonObject { put("type", "model_output") }
                            // Only a model_output step is the answer: text in a thought step is the model's thinking.
                            if (starts[index]?.string("type") != "model_output") {
                                ignoredText += text.length
                                return null
                            }
                            textAt(index).append(text)
                            return text.takeIf { it.isNotEmpty() }
                        }
                        "thought_signature" -> delta.string("signature")?.let { signatures[index] = it }
                        // Each summary delta is a new summary item (none come with `thinking_summaries: none`).
                        "thought_summary" -> delta["content"]?.let { summaries.getOrPut(index) { mutableListOf() } += it }
                    }
                }
                "interaction.completed" -> {
                    completed = true
                    val interaction = event.obj("interaction") ?: return null
                    interaction.string("model")?.let { model = it }
                    usage = interaction.obj("usage")?.let { AiUsage(it.long("total_input_tokens"), it.long("total_output_tokens"), it.long("total_thought_tokens"), it.long("total_cached_tokens")) }
                    status = interaction.string("status")
                    // Google's docs differ on whether this event carries the steps; if it does, they are the steps as Gemini keeps them.
                    (interaction["steps"] as? JsonArray)?.let { steps -> sentSteps = JsonArray(steps.filter { (it as? JsonObject)?.string("type") !in InputSteps }) }
                    interaction.obj("error")?.let { throw errorOf(it, null) }
                    if (status == "failed" || status == "cancelled") throw AiException(AiProblem.BadAnswer, code = status)
                }
                "error" -> throw errorOf(event.obj("error"), null)
            }
            return null
        }

        fun finish(): AiAnswer {
            if (!completed) throw AiException(AiProblem.BadAnswer, code = "stream_ended_early")
            val steps = sentSteps?.takeIf { it.isNotEmpty() } ?: rebuiltSteps()
            return AiAnswer(
                text = texts.values.joinToString(""),
                model = model ?: asked,
                usage = usage,
                providerData = steps.takeIf { it.isNotEmpty() }?.toString(),
                cutShort = status == "incomplete" || status == "requires_continuation",
            )
        }

        private fun textAt(index: Int) = texts.getOrPut(index) { StringBuilder() }

        private fun textOf(step: JsonObject): String =
            (step["content"] as? JsonArray).orEmpty().mapNotNull { item -> (item as? JsonObject)?.takeIf { it.string("type") == "text" }?.string("text") }.joinToString("")

        private fun rebuiltSteps(): JsonArray = buildJsonArray {
            starts.forEach { (index, start) ->
                val step = start.toMutableMap()
                when (start.string("type")) {
                    "thought" -> {
                        signatures[index]?.let { step["signature"] = JsonPrimitive(it) }
                        summaries[index]?.let { added -> step["summary"] = JsonArray((start["summary"] as? JsonArray).orEmpty() + added) }
                    }
                    "model_output" -> step["content"] = buildJsonArray { addJsonObject { put("type", "text"); put("text", texts[index]?.toString().orEmpty()) } }
                }
                add(JsonObject(step))
            }
        }

        private companion object {
            /** Steps that are part of the question, not of the answer. */
            val InputSteps = setOf("user_input", "system_input")
        }
    }
}

private fun JsonObject.string(name: String): String? = (get(name) as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun JsonObject.obj(name: String): JsonObject? = get(name) as? JsonObject

private fun JsonObject.long(name: String): Long = (get(name) as? JsonPrimitive)?.longOrNull ?: 0

private fun JsonObject.int(name: String): Int? = (get(name) as? JsonPrimitive)?.intOrNull
