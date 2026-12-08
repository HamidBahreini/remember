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
import io.github.hamidbahreini.remember.settings.ThinkingLevel
import java.io.File
import java.time.Instant
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
        assertEquals(AiFeatureSettings.DefaultSecondModel, second.model)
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
    fun `only a busy or slow model gives way, and only before any of its answer came`() = runBlocking {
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
        val others = AiProblem.entries - setOf(AiProblem.Busy, AiProblem.ServerError, AiProblem.Timeout)
        for (problem in others) assertFalse(problem.name, switches(problem))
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
