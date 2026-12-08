package io.github.hamidbahreini.remember.ai

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import io.github.hamidbahreini.remember.data.TestClock
import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.data.entities.AiFeature
import io.github.hamidbahreini.remember.data.entities.AiOutcome
import io.github.hamidbahreini.remember.data.entities.AiProvider
import io.github.hamidbahreini.remember.data.entities.UsageRecordEntity
import io.github.hamidbahreini.remember.data.testDatabase
import io.github.hamidbahreini.remember.settings.AiFeatureSettings
import io.github.hamidbahreini.remember.settings.AppSettings
import io.github.hamidbahreini.remember.settings.DailyLimitMark
import io.github.hamidbahreini.remember.settings.ThinkingLevel
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Asking the AI for a feature (SPEC §6.1): the chosen model and thinking, my key, and a usage record for every call. */
@RunWith(RobolectricTestRunner::class)
class AiAssistantTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val database: RememberDatabase = testDatabase()
    private val settings = AppSettings(PreferenceDataStoreFactory.create { File(context.cacheDir, "settings-${System.nanoTime()}.preferences_pb") })
    private val keys = ApiKeyStore(File(context.cacheDir, "keys-${System.nanoTime()}"), TestCipher)
    private val logs = mutableListOf<String>()

    /** Not a real key. */
    private val key = "AIzaTEST-not-a-real-key-WXYZ"

    /** A stand-in for Gemini that answers with [answer] and remembers what it was asked. */
    private class FakeClient(var answer: (AiRequest) -> Flow<AiEvent>) : AiClient {
        override val provider = AiProvider.Gemini
        val asked = mutableListOf<Pair<String, AiRequest>>()

        override fun stream(key: String, request: AiRequest): Flow<AiEvent> {
            asked += key to request
            return answer(request)
        }
    }

    private val client = FakeClient { request ->
        flow {
            emit(AiEvent.Text("Il manque "))
            emit(AiEvent.Text("un accord."))
            emit(AiEvent.Done(AiAnswer("Il manque un accord.", request.model, AiUsage(input = 1000, output = 500, thinking = 1500, cached = 0), "[]")))
        }
    }

    private val assistant = AiAssistant(AiClients(listOf(client)), keys, settings, database.usageDao(), TestClock) { logs += it }

    @Before
    fun twoModels() = runBlocking { settings.useTwoModels() }

    @After
    fun close() = database.close()

    private suspend fun records(): List<UsageRecordEntity> = database.usageDao().since(Instant.EPOCH)

    @Test
    fun `without a key nothing is asked and nothing is recorded`() = runBlocking {
        val problem = try {
            assistant.ask(AiFeature.AskAi, null, listOf(AiTurn.User("Bonjour"))).toList()
            null
        } catch (e: AiException) {
            e.problem
        }
        assertEquals(AiProblem.NoKey, problem)
        assertTrue(client.asked.isEmpty())
        assertTrue(records().isEmpty())
    }

    @Test
    fun `a question goes to the feature's model with its thinking level, and its usage is recorded with the estimated cost`() = runBlocking {
        keys.save(AiProvider.Gemini, key)
        val events = assistant.ask(AiFeature.CheckSentence, "Check the sentence.", listOf(AiTurn.User("Je suis allé à la plage hier."))).toList()

        val (sentKey, request) = client.asked.single()
        assertEquals(key, sentKey)
        assertEquals("gemini-3.8-flash", request.model)
        assertEquals(ThinkingLevel.Medium, request.thinking)
        assertEquals("Check the sentence.", request.system)
        assertEquals(listOf("Il manque ", "un accord."), events.filterIsInstance<AiEvent.Text>().map { it.text })

        val record = records().single()
        assertEquals((events.last() as AiEvent.Done).usageId, record.id)
        assertEquals(AiFeature.CheckSentence, record.feature)
        assertEquals("gemini-3.8-flash", record.model)
        assertEquals(1000L, record.tokensIn)
        assertEquals(2000L, record.tokensOut) // thinking counts as output
        assertEquals(1500L, record.tokensThinking)
        // 1000 × $0.75 + 2000 × $3.75 per million tokens, at the introductory price of 2026.
        assertEquals(8250L, record.estCostMicroUsd)
        assertFalse(record.paidTier)
        assertEquals(AiOutcome.Complete, record.outcome)
        assertEquals(TestClock.instant(), record.at)
    }

    @Test
    fun `a key marked as paid is recorded so`() = runBlocking {
        keys.save(AiProvider.Gemini, key)
        settings.setAiPaidTier(true)
        assistant.ask(AiFeature.AskAi, null, listOf(AiTurn.User("Bonjour"))).toList()
        assertTrue(records().single().paidTier)
    }

    @Test
    fun `an answer I stop is recorded as stopped, with tokens estimated from the characters`() = runBlocking {
        keys.save(AiProvider.Gemini, key)
        client.answer = {
            flow {
                emit(AiEvent.Text("abcdefghijkl"))
                awaitCancellation()
            }
        }
        // The first piece arrives, then I stop the answer.
        assistant.ask(AiFeature.AskAi, "abcd", listOf(AiTurn.User("efgh"))).first()

        val record = records().single()
        assertEquals(AiOutcome.Stopped, record.outcome)
        assertEquals(2L, record.tokensIn) // 8 characters sent
        assertEquals(3L, record.tokensOut) // 12 characters received
        assertTrue(record.estCostMicroUsd > 0)
    }

    @Test
    fun `a refusal is recorded as failed, with no tokens when no answer came`() = runBlocking {
        keys.save(AiProvider.Gemini, key)
        settings.setAiSecondModel("") // a used-up limit would send the question on
        client.answer = { flow { throw AiException(AiProblem.DailyLimit, 429, "quota_exceeded") } }
        val problem = try {
            assistant.ask(AiFeature.AskAi, null, listOf(AiTurn.User("Bonjour"))).toList()
            null
        } catch (e: AiException) {
            e.problem
        }
        assertEquals(AiProblem.DailyLimit, problem)
        val record = records().single()
        assertEquals(AiOutcome.Failed, record.outcome)
        assertEquals(0L, record.tokensIn)
        assertEquals(0L, record.tokensOut)
        assertEquals(0L, record.estCostMicroUsd)
    }

    @Test
    fun `the connection test asks Ask AI's model, thinking little, and says which model answered`() = runBlocking {
        keys.save(AiProvider.Gemini, key)
        settings.setAiFeature(AiFeature.AskAi, AiFeatureSettings("gemini-3.5-flash-lite", ThinkingLevel.High))
        client.answer = { request -> flow { emit(AiEvent.Done(AiAnswer("OK", "${request.model}-001", AiUsage(10, 1), null))) } }

        // The second model is the same one: asked only once.
        assertEquals(listOf(ConnectionResult.Connected("gemini-3.5-flash-lite-001")), assistant.testConnection())
        val request = client.asked.single().second
        assertEquals("gemini-3.5-flash-lite", request.model)
        assertEquals(ThinkingLevel.Low, request.thinking)
        assertEquals(listOf<AiTurn>(AiTurn.User(AiAssistant.TestQuestion)), request.turns)
        val record = records().single()
        assertEquals(AiFeature.TestConnection, record.feature)
        assertEquals(AiOutcome.Complete, record.outcome)
        // No price for the answering model's own name, so the price of the model asked for: 10 × $0.30 + 1 × $2.50
        // per million tokens = 5.5 millionths of a dollar, rounded.
        assertEquals(6L, record.estCostMicroUsd)
    }

    @Test
    fun `a failed connection test says why`() = runBlocking {
        keys.save(AiProvider.Gemini, key)
        client.answer = { flow { throw AiException(AiProblem.WrongKey, 401, "authentication", "API key not valid.") } }
        assertEquals(
            listOf(
                ConnectionResult.Failed(AiProblem.WrongKey, "gemini-3.8-flash", "API key not valid."),
                ConnectionResult.Failed(AiProblem.WrongKey, "gemini-3.5-flash-lite", "API key not valid."),
            ),
            assistant.testConnection(),
        )
        keys.remove(AiProvider.Gemini)
        assertEquals(
            listOf(ConnectionResult.Failed(AiProblem.NoKey, "gemini-3.8-flash", null), ConnectionResult.Failed(AiProblem.NoKey, "gemini-3.5-flash-lite", null)),
            assistant.testConnection(),
        )
    }

    @Test
    fun `the connection test tries both models, each the way Ask AI asks it`() = runBlocking {
        keys.save(AiProvider.Gemini, key)
        client.answer = { request ->
            if (request.model == "gemini-3.8-flash") {
                flow { throw AiException(AiProblem.ServerError, 503, "service_unavailable", "High demand.") }
            } else {
                flow { emit(AiEvent.Done(AiAnswer("OK", request.model, AiUsage(10, 1), null))) }
            }
        }
        assertEquals(
            listOf(ConnectionResult.Failed(AiProblem.ServerError, "gemini-3.8-flash", "High demand."), ConnectionResult.Connected("gemini-3.5-flash-lite")),
            assistant.testConnection(),
        )
        val (first, second) = client.asked.map { it.second }
        assertFalse(first.retries)
        assertEquals(AiAssistant.StartWithinMillis, first.startWithinMillis)
        assertTrue(second.retries)
        assertNull(second.startWithinMillis)
    }

    @Test
    fun `when the model is busy the second model answers the same question, and each call has its own record`() = runBlocking {
        keys.save(AiProvider.Gemini, key)
        client.answer = { request ->
            if (request.model == "gemini-3.8-flash") {
                flow { throw AiException(AiProblem.ServerError, 503, "service_unavailable", "This model is currently experiencing high demand.") }
            } else {
                flow {
                    emit(AiEvent.Text("Bref."))
                    emit(AiEvent.Done(AiAnswer("Bref.", request.model, AiUsage(input = 1000, output = 500, thinking = 500), "[]")))
                }
            }
        }
        val turns = listOf(AiTurn.User("Bonjour"), AiTurn.Model("Salut !", providerData = "[{\"type\":\"thought\"}]"), AiTurn.User("Que veut dire « bref » ?"))
        val events = assistant.ask(AiFeature.AskAi, "Explain.", turns).toList()

        val (first, second) = client.asked.map { it.second }
        assertEquals("gemini-3.8-flash", first.model)
        assertFalse("no retries while a second model waits", first.retries)
        assertEquals(AiAssistant.StartWithinMillis, first.startWithinMillis)
        assertEquals(turns, first.turns)
        assertEquals(SecondTestModel, second.model)
        assertTrue(second.retries)
        assertNull(second.startWithinMillis)
        assertEquals(ThinkingLevel.Low, second.thinking)
        assertEquals("Explain.", second.system)
        // The first model's steps don't go to another model: its answer goes as plain text.
        assertEquals(listOf(AiTurn.User("Bonjour"), AiTurn.Model("Salut !"), AiTurn.User("Que veut dire « bref » ?")), second.turns)

        assertEquals(AiEvent.Switched("gemini-3.8-flash", "gemini-3.5-flash-lite", AiProblem.ServerError), events.first())
        val done = events.last() as AiEvent.Done
        assertEquals("Bref.", done.answer.text)

        val (failed, answered) = records().sortedBy { it.id }
        assertEquals("gemini-3.8-flash" to AiOutcome.Failed, failed.model to failed.outcome)
        assertEquals(0L, failed.estCostMicroUsd)
        assertEquals("gemini-3.5-flash-lite" to AiOutcome.Complete, answered.model to answered.outcome)
        assertEquals(done.usageId, answered.id)
        // At the second model's price: 1000 × $0.30 + 1000 × $2.50 per million tokens (thinking counts as output).
        assertEquals(2800L, answered.estCostMicroUsd)
        assertTrue(logs.joinToString("\n"), logs.any { "gemini-3.8-flash gave no answer (ServerError); asking the second model, gemini-3.5-flash-lite" in it })
    }

    @Test
    fun `stopping while the second model is asked is a stop, recorded as stopped`() = runBlocking {
        // The real client against a fake Google: the first model is busy, the second slow to answer (seen on the phone
        // on 2026-12-08: Stop then showed "Gemini's answer broke off").
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse.Builder().code(429).body("""{"error":{"code":"too_many_requests","message":"Slow down."}}""").build())
            server.enqueue(
                MockResponse.Builder().code(200).addHeader("Content-Type", "text/event-stream")
                    .headersDelay(3, TimeUnit.SECONDS).body("event: e\ndata: {}\n\n").build(),
            )
            val gemini = GeminiClient(OkHttpClient(), server.url("/"), pause = {}, log = { logs += it })
            val real = AiAssistant(AiClients(listOf(gemini)), keys, settings, database.usageDao(), TestClock) { logs += it }
            keys.save(AiProvider.Gemini, key)

            var seen: Throwable? = null
            val job = launch(Dispatchers.Default) {
                try {
                    real.ask(AiFeature.AskAi, "Explain.", listOf(AiTurn.User("Bonjour"))).collect {}
                } catch (e: Throwable) {
                    seen = e
                    throw e
                }
            }
            while (server.requestCount < 2) delay(20)
            delay(200)
            job.cancel()
            job.join()

            assertTrue("seen: $seen\n" + logs.joinToString("\n"), seen is CancellationException)
            val (busy, stopped) = records().sortedBy { it.id }
            assertEquals(AiOutcome.Failed, busy.outcome)
            assertEquals("gemini-3.5-flash-lite" to AiOutcome.Stopped, stopped.model to stopped.outcome)
            assertTrue(logs.joinToString("\n"), logs.any { "stopped after 0 characters" in it })
        } finally {
            server.close()
        }
    }

    @Test
    fun `only a busy, slow or used-up model gives way, and only before any of its answer came`() = runBlocking {
        keys.save(AiProvider.Gemini, key)
        suspend fun switches(problem: AiProblem, textFirst: Boolean = false): Boolean {
            client.answer = { request ->
                flow {
                    if (request.model == "gemini-3.8-flash") {
                        if (textFirst) emit(AiEvent.Text("Br"))
                        throw AiException(problem)
                    }
                    emit(AiEvent.Done(AiAnswer("Bref.", request.model, AiUsage(10, 1), null)))
                }
            }
            return try {
                assistant.ask(AiFeature.AskAi, null, listOf(AiTurn.User("Bonjour"))).toList().any { it is AiEvent.Switched }
            } catch (e: AiException) {
                assertEquals(problem, e.problem)
                false
            }
        }
        assertTrue(switches(AiProblem.Busy))
        assertTrue(switches(AiProblem.ServerError))
        assertTrue(switches(AiProblem.Timeout))
        assertFalse("part of the answer came", switches(AiProblem.Timeout, textFirst = true))
        val others = AiProblem.entries - setOf(AiProblem.Busy, AiProblem.ServerError, AiProblem.Timeout, AiProblem.DailyLimit)
        for (problem in others) assertFalse(problem.name, switches(problem))
        assertTrue(switches(AiProblem.DailyLimit))
    }

    /** A clock I can move. */
    private class MovableClock(var now: Instant) : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId?): Clock = this
        override fun instant(): Instant = now
    }

    @Test
    fun `after the first model's daily limit is used up, questions go straight to the second model until midnight Pacific time`() = runBlocking {
        keys.save(AiProvider.Gemini, key)
        val clock = MovableClock(Instant.parse("2026-12-08T10:00:00Z")) // 2:00 in the morning in California
        val assistant = AiAssistant(AiClients(listOf(client)), keys, settings, database.usageDao(), clock) { logs += it }
        var limited = true
        client.answer = { request ->
            flow {
                if (request.model == "gemini-3.8-flash" && limited) throw AiException(AiProblem.DailyLimit, 429, "RESOURCE_EXHAUSTED")
                emit(AiEvent.Text("Bref."))
                emit(AiEvent.Done(AiAnswer("Bref.", request.model, AiUsage(10, 1), null)))
            }
        }
        suspend fun ask(): Pair<List<AiEvent>, List<String>> {
            client.asked.clear()
            val events = assistant.ask(AiFeature.AskAi, null, listOf(AiTurn.User("Bonjour"))).toList()
            return events to client.asked.map { it.second.model }
        }
        val reset = Instant.parse("2026-12-09T08:00:00Z") // the next midnight in California
        val switched = AiEvent.Switched("gemini-3.8-flash", "gemini-3.5-flash-lite", AiProblem.DailyLimit, limitUntil = reset)

        val (events, asked) = ask()
        assertEquals(listOf("gemini-3.8-flash", "gemini-3.5-flash-lite"), asked)
        assertEquals(switched, events.first())
        assertEquals(DailyLimitMark("gemini-3.8-flash", reset), settings.aiDailyLimit.first())

        // Until the limit starts again, the first model isn't asked, and the chat is told so each time.
        clock.now = Instant.parse("2026-12-09T07:59:00Z")
        val (later, askedLater) = ask()
        assertEquals(listOf("gemini-3.5-flash-lite"), askedLater)
        assertEquals(switched, later.first())
        assertEquals("Bref.", (later.last() as AiEvent.Done).answer.text)
        assertTrue(logs.joinToString("\n"), logs.any { "gemini-3.8-flash's daily limit is used up until $reset; asking the second model" in it })

        // Another first model has its own limit.
        settings.setAiFeature(AiFeature.AskAi, AiFeatureSettings("gemini-4-test", ThinkingLevel.Low))
        assertEquals(listOf("gemini-4-test"), ask().second)
        settings.setAiFeature(AiFeature.AskAi, AiFeatureSettings("gemini-3.8-flash", ThinkingLevel.Low))

        // After midnight in California the first model is asked again.
        limited = false
        clock.now = reset
        val (next, askedNext) = ask()
        assertEquals(listOf("gemini-3.8-flash"), askedNext)
        assertFalse(next.any { it is AiEvent.Switched })
    }

    @Test
    fun `without a second model a used-up daily limit ends the question and isn't noted`() = runBlocking {
        keys.save(AiProvider.Gemini, key)
        settings.setAiSecondModel("")
        client.answer = { flow { throw AiException(AiProblem.DailyLimit, 429, "RESOURCE_EXHAUSTED") } }
        val problem = try {
            assistant.ask(AiFeature.AskAi, null, listOf(AiTurn.User("Bonjour"))).toList()
            null
        } catch (e: AiException) {
            e.problem
        }
        assertEquals(AiProblem.DailyLimit, problem)
        assertNull(settings.aiDailyLimit.first())
    }

    @Test
    fun `the connection test notes a used-up daily limit and clears it when the first model answers again`() = runBlocking {
        keys.save(AiProvider.Gemini, key)
        var limited = true
        client.answer = { request ->
            flow {
                if (request.model == "gemini-3.8-flash" && limited) throw AiException(AiProblem.DailyLimit, 429, "RESOURCE_EXHAUSTED")
                emit(AiEvent.Done(AiAnswer("OK", request.model, AiUsage(10, 1), null)))
            }
        }
        assertEquals(
            listOf(ConnectionResult.Failed(AiProblem.DailyLimit, "gemini-3.8-flash", null), ConnectionResult.Connected("gemini-3.5-flash-lite")),
            assistant.testConnection(),
        )
        // TestClock is 10:00 UTC on 2026-03-10, after the change to summer time in California (UTC−7).
        assertEquals(DailyLimitMark("gemini-3.8-flash", Instant.parse("2026-03-11T07:00:00Z")), settings.aiDailyLimit.first())

        // The test still asks the first model (it may have a new limit, a paid key), and its answer clears the mark.
        limited = false
        client.asked.clear()
        assertEquals(
            listOf(ConnectionResult.Connected("gemini-3.8-flash"), ConnectionResult.Connected("gemini-3.5-flash-lite")),
            assistant.testConnection(),
        )
        assertEquals("gemini-3.8-flash", client.asked.first().second.model)
        assertNull(settings.aiDailyLimit.first())
    }

    @Test
    fun `without a second model the model is retried and waited for, as before`() = runBlocking {
        keys.save(AiProvider.Gemini, key)
        client.answer = { flow { throw AiException(AiProblem.Busy, 429, "too_many_requests") } }
        for (second in listOf("", " gemini-3.8-flash ")) {
            settings.setAiSecondModel(second)
            client.asked.clear()
            val problem = try {
                assistant.ask(AiFeature.AskAi, null, listOf(AiTurn.User("Bonjour"))).toList()
                null
            } catch (e: AiException) {
                e.problem
            }
            assertEquals(AiProblem.Busy, problem)
            val request = client.asked.single().second
            assertTrue(request.retries)
            assertNull(request.startWithinMillis)
        }
    }

    /** A call this month on the paid tier that cost $1.50: 2M input tokens of gemini-3.8-flash. */
    private suspend fun spentOnePointFive(paid: Boolean = true) {
        database.usageDao().insert(
            UsageRecordEntity(
                provider = AiProvider.Gemini,
                model = "gemini-3.8-flash",
                feature = AiFeature.AskAi,
                tokensIn = 2_000_000,
                tokensOut = 0,
                estCostMicroUsd = 1_500_000,
                paidTier = paid,
                outcome = AiOutcome.Complete,
                at = TestClock.instant(),
            ),
        )
    }

    @Test
    fun `on the paid tier a used-up budget stops questions until I ask anyway`() = runBlocking {
        keys.save(AiProvider.Gemini, key)
        settings.setAiPaidTier(true)
        settings.setAiMonthlyBudgetUsd(1)
        spentOnePointFive()

        val problem = try {
            assistant.ask(AiFeature.AskAi, null, listOf(AiTurn.User("Bonjour"))).toList()
            null
        } catch (e: AiException) {
            e.problem
        }
        assertEquals(AiProblem.BudgetUsedUp, problem)
        assertTrue("nothing was asked", client.asked.isEmpty())
        assertTrue(logs.joinToString("\n"), logs.any { "ask_ai: this month's budget is used up (150 %); not asked" in it })

        val events = assistant.ask(AiFeature.AskAi, null, listOf(AiTurn.User("Bonjour")), overBudget = true).toList()
        assertEquals("Il manque un accord.", (events.last() as AiEvent.Done).answer.text)
        assertEquals(1, client.asked.size)
        assertTrue(logs.any { "budget is used up (150 %); asked anyway" in it })

        // A higher budget, or none, lets questions through again.
        settings.setAiMonthlyBudgetUsd(2)
        assistant.ask(AiFeature.AskAi, null, listOf(AiTurn.User("Bonjour"))).toList()
        settings.setAiMonthlyBudgetUsd(0)
        assistant.ask(AiFeature.AskAi, null, listOf(AiTurn.User("Bonjour"))).toList()
        assertEquals(3, client.asked.size)
    }

    @Test
    fun `on the free tier the budget never stops a question, and the connection test is never stopped`() = runBlocking {
        keys.save(AiProvider.Gemini, key)
        settings.setAiMonthlyBudgetUsd(1)
        spentOnePointFive(paid = false)
        assistant.ask(AiFeature.AskAi, null, listOf(AiTurn.User("Bonjour"))).toList()
        assertEquals(1, client.asked.size)

        settings.setAiPaidTier(true)
        spentOnePointFive(paid = true)
        assertTrue(assistant.testConnection().all { it is ConnectionResult.Connected })
    }

    @Test
    fun `the log has the feature, the model and counts, never the key, the question or the answer`() = runBlocking {
        keys.save(AiProvider.Gemini, key)
        assistant.ask(AiFeature.CheckSentence, "Check the sentence.", listOf(AiTurn.User("Je suis allé à la plage hier."))).toList()
        val all = logs.joinToString("\n")
        assertTrue(all.contains("check_sentence"))
        assertTrue(all.contains("gemini-3.8-flash"))
        listOf(key, "Check the sentence", "plage", "accord").forEach { assertFalse(it, all.contains(it)) }
    }
}
