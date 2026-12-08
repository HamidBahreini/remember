package io.github.hamidbahreini.remember.ai

import io.github.hamidbahreini.remember.settings.ThinkingLevel
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The Gemini client (SPEC §6.1) against a fake server: what it sends, how it reads the stream, retries and refusals. */
class GeminiClientTest {
    private val server = MockWebServer()
    private val logs = mutableListOf<String>()
    private val pauses = mutableListOf<Long>()
    private lateinit var client: GeminiClient

    /** Not a real key. */
    private val key = "AIzaTEST-not-a-real-key-WXYZ"

    private val question = AiRequest(
        model = "gemini-3.8-flash",
        system = "Explain briefly, in English.",
        turns = listOf(AiTurn.User("Que veut dire « bref » ?")),
        thinking = ThinkingLevel.Low,
    )

    @Before
    fun start() {
        server.start()
        client = GeminiClient(OkHttpClient(), server.url("/"), pause = { pauses += it }, random = Random(7), log = { logs += it })
    }

    @After
    fun stop() = server.close()

    private fun stream(vararg events: String, done: Boolean = true) = server.enqueue(
        MockResponse.Builder().code(200).addHeader("Content-Type", "text/event-stream")
            .body(events.joinToString("") { "event: e\ndata: $it\n\n" } + if (done) "event: done\ndata: [DONE]\n\n" else "")
            .build(),
    )

    private fun refuse(status: Int, code: String, message: String = "Refused by the fake server.") =
        server.enqueue(MockResponse.Builder().code(status).body("""{"error":{"code":"$code","message":"$message"}}""").build())

    private fun text(index: Int, text: String) = """{"index":$index,"delta":{"type":"text","text":${JsonPrimitive(text)}},"event_type":"step.delta"}"""

    private val created = """{"interaction":{"id":"v1_1","status":"in_progress","object":"interaction","model":"gemini-3.8-flash"},"event_type":"interaction.created"}"""

    private fun completed(status: String = "completed", steps: String? = null) =
        """{"interaction":{"id":"v1_1","status":"$status","usage":{"total_tokens":346,"total_input_tokens":11,"total_output_tokens":90,"total_thought_tokens":245,"total_cached_tokens":4}${steps?.let { ""","steps":$it""" }.orEmpty()}},"event_type":"interaction.completed"}"""

    /** A whole answer the way Google's docs show one: a thought step with its signature, then the text in pieces. */
    private fun answer(vararg pieces: String, status: String = "completed") = arrayOf(
        created,
        """{"index":0,"step":{"type":"thought","signature":""},"event_type":"step.start"}""",
        """{"index":0,"delta":{"signature":"sig-abc","type":"thought_signature"},"event_type":"step.delta"}""",
        """{"index":0,"event_type":"step.stop"}""",
        """{"index":1,"step":{"type":"model_output"},"event_type":"step.start"}""",
        *pieces.map { text(1, it) }.toTypedArray(),
        """{"index":1,"event_type":"step.stop"}""",
        completed(status),
    )

    private fun failure(block: suspend () -> Unit): AiException = runBlocking {
        try {
            block()
            throw AssertionError("no failure")
        } catch (e: AiException) {
            e
        }
    }

    private fun bodyOfNextRequest(): JsonObject = Json.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject

    private fun JsonObject.text(name: String) = get(name)!!.jsonPrimitive.content

    @Test
    fun `the request carries the conversation as steps, the key in a header, store false and no sampling settings`() = runBlocking {
        stream(*answer("OK"))
        val saved = """[{"type":"thought","signature":"s1"},{"type":"model_output","content":[{"type":"text","text":"Salut !"}]}]"""
        val conversation = question.copy(
            turns = listOf(
                AiTurn.User("Bonjour"),
                AiTurn.Model("Salut !", providerData = saved),
                AiTurn.Model("An answer kept without steps."),
                AiTurn.User("Et « bref » ?"),
            ),
            maxOutputTokens = 512,
        )
        client.stream(key, conversation).toList()

        val request = server.takeRequest()
        assertEquals("/v1beta/interactions", request.url.encodedPath)
        assertEquals(key, request.headers["x-goog-api-key"])
        assertEquals(GeminiClient.ApiRevision, request.headers["Api-Revision"])
        assertNull("the key is never in the address", request.url.queryParameter("key"))
        val body = Json.parseToJsonElement(request.body!!.utf8()).jsonObject
        assertEquals("gemini-3.8-flash", body.text("model"))
        assertEquals("false", body.text("store"))
        assertEquals("true", body.text("stream"))
        assertEquals("Explain briefly, in English.", body.text("system_instruction"))
        val config = body["generation_config"]!!.jsonObject
        assertEquals("low", config.text("thinking_level"))
        assertEquals("none", config.text("thinking_summaries"))
        assertEquals("512", config.text("max_output_tokens"))
        listOf("temperature", "top_p", "top_k").forEach { assertFalse(it, request.body!!.utf8().contains(it)) }
        val expected = Json.parseToJsonElement(
            """[
              {"type":"user_input","content":[{"type":"text","text":"Bonjour"}]},
              {"type":"thought","signature":"s1"},
              {"type":"model_output","content":[{"type":"text","text":"Salut !"}]},
              {"type":"model_output","content":[{"type":"text","text":"An answer kept without steps."}]},
              {"type":"user_input","content":[{"type":"text","text":"Et « bref » ?"}]}
            ]""",
        )
        assertEquals(expected, body["input"])
    }

    @Test
    fun `the answer streams in pieces and ends with Gemini's token counts and the steps to send back`() = runBlocking {
        stream(*answer("« Bref » veut dire ", "*court*."))
        val events = client.stream(key, question).toList()

        assertEquals(listOf("« Bref » veut dire ", "*court*."), events.filterIsInstance<AiEvent.Text>().map { it.text })
        val done = events.last() as AiEvent.Done
        assertEquals("« Bref » veut dire *court*.", done.answer.text)
        assertEquals("gemini-3.8-flash", done.answer.model)
        assertEquals(AiUsage(input = 11, output = 90, thinking = 245, cached = 4), done.answer.usage)
        assertFalse(done.answer.cutShort)
        val steps = Json.parseToJsonElement(done.answer.providerData!!)
        assertEquals(
            Json.parseToJsonElement("""[{"type":"thought","signature":"sig-abc"},{"type":"model_output","content":[{"type":"text","text":"« Bref » veut dire *court*."}]}]"""),
            steps,
        )

        // The next turn sends those steps back exactly as they are.
        stream(*answer("OK"))
        server.takeRequest()
        client.stream(key, question.copy(turns = question.turns + AiTurn.Model(done.answer.text, done.answer.providerData) + AiTurn.User("Merci"))).toList()
        val input = bodyOfNextRequest()["input"]!!.jsonArray
        assertEquals(steps, JsonArray(input.subList(1, 3)))
    }

    @Test
    fun `steps sent with the completed event are used as they are`() = runBlocking {
        val steps = """[{"type":"user_input","content":[{"type":"text","text":"Que veut dire « bref » ?"}]},{"type":"thought","signature":"from-completed"},{"type":"model_output","content":[{"type":"text","text":"Court."}]}]"""
        stream(created, """{"index":0,"step":{"type":"model_output"},"event_type":"step.start"}""", text(0, "Court."), completed(steps = steps))
        val done = client.stream(key, question).toList().last() as AiEvent.Done
        // The question's own step is not part of the answer.
        assertEquals(
            Json.parseToJsonElement("""[{"type":"thought","signature":"from-completed"},{"type":"model_output","content":[{"type":"text","text":"Court."}]}]"""),
            Json.parseToJsonElement(done.answer.providerData!!),
        )
    }

    @Test
    fun `an answer cut short by the length limit is marked`() = runBlocking {
        stream(*answer("Le début", status = "incomplete"))
        val done = client.stream(key, question).toList().last() as AiEvent.Done
        assertTrue(done.answer.cutShort)
        assertEquals("Le début", done.answer.text)
    }

    @Test
    fun `the daily limit is never retried`() {
        refuse(429, "quota_exceeded", "You have exceeded your daily quota.")
        val e = failure { client.stream(key, question).toList() }
        assertEquals(AiProblem.DailyLimit, e.problem)
        assertEquals(429, e.status)
        assertEquals("You have exceeded your daily quota.", e.detail)
        assertTrue(pauses.isEmpty())
    }

    @Test
    fun `per-minute limits and problems on Google's side are retried with growing pauses, then the answer comes`() = runBlocking {
        refuse(429, "rate_limit_exceeded")
        refuse(503, "service_unavailable")
        stream(*answer("Enfin."))
        val done = client.stream(key, question).toList().last() as AiEvent.Done
        assertEquals("Enfin.", done.answer.text)
        assertEquals(3, server.requestCount)
        assertEquals(2, pauses.size)
        assertTrue(pauses[0] in 500L..1500L)
        assertTrue(pauses[1] in 1000L..3000L)
    }

    @Test
    fun `after three retries the app gives up`() {
        repeat(4) { refuse(500, "api_error") }
        val e = failure { client.stream(key, question).toList() }
        assertEquals(AiProblem.ServerError, e.problem)
        assertEquals(4, server.requestCount)
        assertEquals(3, pauses.size)
        assertTrue(pauses[2] in 2000L..6000L)
    }

    @Test
    fun `a wrong key, an empty balance, billing that is off, a refused key and an unknown model are not retried`() {
        val cases = listOf(
            Triple(401, "authentication", AiProblem.WrongKey),
            Triple(402, "payment_required", AiProblem.NoCredit),
            Triple(400, "failed_precondition", AiProblem.BillingOff),
            Triple(403, "permission_denied", AiProblem.PermissionDenied),
            Triple(404, "model_not_found", AiProblem.UnknownModel),
            Triple(400, "invalid_request", AiProblem.BadRequest),
        )
        cases.forEachIndexed { done, (status, code, problem) ->
            refuse(status, code, "Message for $code.")
            val e = failure { client.stream(key, question).toList() }
            assertEquals(code, problem, e.problem)
            assertEquals(code, e.code)
            assertEquals("Message for $code.", e.detail)
            assertEquals(done + 1, server.requestCount)
        }
        assertTrue(pauses.isEmpty())
    }

    @Test
    fun `an error event before any text is retried, one after part of the answer is not`() = runBlocking {
        stream(created, """{"error":{"code":"rate_limit_exceeded","message":"Slow down."},"event_type":"error"}""")
        stream(*answer("Voilà."))
        assertEquals("Voilà.", (client.stream(key, question).toList().last() as AiEvent.Done).answer.text)
        assertEquals(2, server.requestCount)

        stream(created, """{"index":0,"step":{"type":"model_output"},"event_type":"step.start"}""", text(0, "Le début"), """{"error":{"code":"service_unavailable","message":"Gone."},"event_type":"error"}""")
        val received = mutableListOf<AiEvent>()
        val e = failure { client.stream(key, question).collect { received += it } }
        assertEquals(AiProblem.ServerError, e.problem)
        assertEquals(listOf<AiEvent>(AiEvent.Text("Le début")), received)
        assertEquals(3, server.requestCount)
    }

    @Test
    fun `a stream that ends before Gemini says the answer is complete can't be read`() {
        stream(created, """{"index":0,"step":{"type":"model_output"},"event_type":"step.start"}""", text(0, "Le début"), done = false)
        val e = failure { client.stream(key, question).toList() }
        assertEquals(AiProblem.BadAnswer, e.problem)
    }

    @Test
    fun `a safety block is its own problem`() {
        stream(created, """{"error":{"code":"safety","message":"Blocked."},"event_type":"error"}""")
        assertEquals(AiProblem.Blocked, failure { client.stream(key, question).toList() }.problem)
    }

    @Test
    fun `without a connection the problem is "offline"`() {
        val url = server.url("/")
        server.close()
        val offline = GeminiClient(OkHttpClient(), url, pause = { pauses += it }, log = { logs += it })
        assertEquals(AiProblem.Offline, failure { offline.stream(key, question).toList() }.problem)
        assertTrue(pauses.isEmpty())
    }

    @Test
    fun `the log has steps and counts but never the key, the question or the answer`() = runBlocking {
        stream(*answer("« Bref » veut dire court."))
        client.stream(key, question).toList()
        refuse(401, "authentication", "API key not valid: AIzaTEST")
        failure { client.stream(key, question).toList() }

        assertTrue(logs.any { "tokens in 11" in it })
        assertTrue(logs.any { "WrongKey" in it })
        val all = logs.joinToString("\n")
        listOf(key, "AIzaTEST", "bref", "Bref", "Explain briefly", "court").forEach { assertFalse(it, all.contains(it)) }
    }

    @Test
    fun `text inside a thought step is the model's thinking, not the answer, and the log tells the event kinds`() = runBlocking {
        stream(
            created,
            """{"index":0,"step":{"type":"thought"},"event_type":"step.start"}""",
            """{"index":0,"delta":{"type":"text","text":"Thinking Process: analyse the request."},"event_type":"step.delta"}""",
            """{"index":0,"event_type":"step.stop"}""",
            """{"index":1,"step":{"type":"model_output"},"event_type":"step.start"}""",
            text(1, "Bref means "),
            text(1, "short."),
            """{"index":1,"event_type":"step.stop"}""",
            completed(),
        )
        val events = client.stream(key, question).toList()

        assertEquals(listOf("Bref means ", "short."), events.filterIsInstance<AiEvent.Text>().map { it.text })
        assertEquals("Bref means short.", (events.last() as AiEvent.Done).answer.text)
        val all = logs.joinToString("\n")
        assertTrue(all, logs.any { "38 characters outside the answer left out" in it })
        assertTrue(all, logs.any { "interaction.created, step.start:thought, step.delta:text, step.stop, step.start:model_output, step.delta:text ×2, step.stop, interaction.completed" in it })
        assertFalse(all, all.contains("Thinking Process"))
    }

    @Test
    fun `a stream that stays open without events stops with a timeout, once, though bytes keep arriving`() {
        val stalling = GeminiClient(OkHttpClient(), server.url("/"), pause = { pauses += it }, random = Random(7), log = { logs += it }, stallMillis = 500)
        // One event, then only keep-alive comments, slowly: the read timeout never fires on such a stream.
        val body = "event: e\ndata: $created\n\n" + ": keep-alive\n".repeat(600)
        server.enqueue(
            MockResponse.Builder().code(200).addHeader("Content-Type", "text/event-stream")
                .body(body).throttleBody(64, 50, TimeUnit.MILLISECONDS).build(),
        )

        val started = System.nanoTime()
        val e = failure { stalling.stream(key, question).toList() }
        val tookMillis = (System.nanoTime() - started) / 1_000_000

        assertEquals(AiProblem.Timeout, e.problem)
        assertNull("the app's own stop is not something Gemini said", e.detail)
        // The comments alone would take about 6 s.
        assertTrue("took $tookMillis ms", tookMillis < 3_000)
        assertTrue(pauses.isEmpty())
        assertTrue(logs.joinToString("\n"), logs.any { "HTTP 200 after" in it && "streaming" in it })
        assertTrue(logs.joinToString("\n"), logs.any { "nothing heard for" in it && "after 1 events (" in it && "comment" in it && "the first" in it && "keep-alive" !in it })
    }

    @Test
    fun `a question I stop is a stop, even when the cancelled call reports a lost connection first`() = runBlocking {
        // Seen on the phone on 2026-12-08: Stop while Google's headers were still on their way showed "Gemini's answer
        // broke off". OkHttp reports the cancelled call on its own thread; here that report comes before the stop is
        // through (the listener holds the stopping thread just after the cancel, as a busy main thread can).
        val holding = OkHttpClient.Builder().eventListener(
            object : EventListener() {
                override fun canceled(call: Call) = Thread.sleep(300)
            },
        ).build()
        val stoppable = GeminiClient(holding, server.url("/"), pause = { pauses += it }, random = Random(7), log = { logs += it })
        server.enqueue(
            MockResponse.Builder().code(200).addHeader("Content-Type", "text/event-stream")
                .headersDelay(5, TimeUnit.SECONDS).body("event: e\ndata: $created\n\n").build(),
        )
        var seen: Throwable? = null
        val job = launch(Dispatchers.Unconfined) {
            try {
                stoppable.stream(key, question).collect {}
            } catch (e: Throwable) {
                seen = e
                throw e
            }
        }
        while (server.requestCount < 1) delay(20)
        delay(200)
        job.cancel()
        job.join()

        assertTrue("seen: $seen", seen is CancellationException)
        assertFalse(logs.joinToString("\n"), logs.any { "failed" in it || "no connection" in it })
    }

    @Test
    fun `while a second model waits, the first busy answer ends the question at once`() {
        refuse(503, "service_unavailable", "This model is currently experiencing high demand.")
        val e = failure { client.stream(key, question.copy(retries = false)).toList() }
        assertEquals(AiProblem.ServerError, e.problem)
        assertEquals(1, server.requestCount)
        assertTrue(pauses.isEmpty())
    }

    @Test
    fun `an answer that hasn't started in time ends with a timeout, though keep-alives come`() {
        // No event at all, only keep-alive comments, slowly: about 6 s of them.
        server.enqueue(
            MockResponse.Builder().code(200).addHeader("Content-Type", "text/event-stream")
                .body(": keep-alive\n".repeat(600)).throttleBody(64, 50, TimeUnit.MILLISECONDS).build(),
        )

        val started = System.nanoTime()
        val e = failure { client.stream(key, question.copy(retries = false, startWithinMillis = 500)).toList() }
        val tookMillis = (System.nanoTime() - started) / 1_000_000

        assertEquals(AiProblem.Timeout, e.problem)
        assertEquals("slow_start", e.code)
        assertNull(e.detail)
        assertTrue("took $tookMillis ms", tookMillis < 3_000)
        assertEquals(1, server.requestCount)
        assertTrue(logs.joinToString("\n"), logs.any { "no answer started" in it && "after asking (0 events (" in it && "comment" in it })
    }

    @Test
    fun `an answer that started in time may take longer to finish`() = runBlocking {
        // The first event comes at once, the rest of the answer in pieces over about two seconds.
        server.enqueue(
            MockResponse.Builder().code(200).addHeader("Content-Type", "text/event-stream")
                .body(answer("Bref.").joinToString("") { "event: e\ndata: $it\n\n" } + "event: done\ndata: [DONE]\n\n")
                .throttleBody(256, 600, TimeUnit.MILLISECONDS).build(),
        )
        val started = System.nanoTime()
        val done = client.stream(key, question.copy(retries = false, startWithinMillis = 1_000)).toList().last() as AiEvent.Done
        val tookMillis = (System.nanoTime() - started) / 1_000_000
        assertEquals("Bref.", done.answer.text)
        assertTrue("took $tookMillis ms", tookMillis > 1_000)
    }

    @Test
    fun `a Gemini code decides the problem, and without one the HTTP status does`() {
        assertEquals(AiProblem.DailyLimit, GeminiClient.problemOf(429, "quota_exceeded"))
        assertEquals(AiProblem.Busy, GeminiClient.problemOf(429, "too_many_requests"))
        assertEquals(AiProblem.Busy, GeminiClient.problemOf(429, null))
        assertEquals(AiProblem.ServerError, GeminiClient.problemOf(null, "gateway_timeout"))
        assertEquals(AiProblem.ServerError, GeminiClient.problemOf(502, null))
        assertEquals(AiProblem.WrongKey, GeminiClient.problemOf(401, null))
        assertEquals(AiProblem.BadAnswer, GeminiClient.problemOf(null, "something_new"))
        // The older API sends a number as the code; then the status decides.
        assertEquals(AiProblem.Busy, GeminiClient.errorOf(Json.parseToJsonElement("""{"code":429,"message":"x","status":"RESOURCE_EXHAUSTED"}""").jsonObject, 429).problem)
    }
}
