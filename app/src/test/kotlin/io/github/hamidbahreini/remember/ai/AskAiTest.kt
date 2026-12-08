package io.github.hamidbahreini.remember.ai

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import io.github.hamidbahreini.remember.data.TestClock
import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.data.entities.AiFeature
import io.github.hamidbahreini.remember.data.entities.AiOutcome
import io.github.hamidbahreini.remember.data.entities.AiProvider
import io.github.hamidbahreini.remember.data.entities.CardEntity
import io.github.hamidbahreini.remember.data.entities.ChangedBy
import io.github.hamidbahreini.remember.data.entities.ChatContext
import io.github.hamidbahreini.remember.data.entities.ChatRole
import io.github.hamidbahreini.remember.data.entities.FieldDef
import io.github.hamidbahreini.remember.data.entities.NoteEntity
import io.github.hamidbahreini.remember.data.entities.NoteTypeEntity
import io.github.hamidbahreini.remember.data.entities.UsageRecordEntity
import io.github.hamidbahreini.remember.data.TestNow
import io.github.hamidbahreini.remember.data.insertFixture
import io.github.hamidbahreini.remember.data.repositories.NoteRepository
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Ask AI's chats (SPEC §6.4): threads, saved messages, the history and the card sent with a question. */
@RunWith(RobolectricTestRunner::class)
class AskAiTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val database: RememberDatabase = testDatabase()
    private val settings = AppSettings(PreferenceDataStoreFactory.create { File(context.cacheDir, "settings-${System.nanoTime()}.preferences_pb") })
    private val keys = ApiKeyStore(File(context.cacheDir, "keys-${System.nanoTime()}"), TestCipher)

    /** A stand-in for Gemini: answers "Answer N" with steps of its own, and remembers every request. */
    private class FakeClient : AiClient {
        override val provider = AiProvider.Gemini
        val asked = mutableListOf<AiRequest>()
        var answer: ((AiRequest) -> Flow<AiEvent>)? = null

        override fun stream(key: String, request: AiRequest): Flow<AiEvent> {
            asked += request
            answer?.let { return it(request) }
            val n = asked.size
            return flow {
                emit(AiEvent.Text("Answer "))
                emit(AiEvent.Text("$n"))
                emit(AiEvent.Done(AiAnswer("Answer $n", request.model, AiUsage(100, 20, 30), """[{"type":"thought","signature":"s$n"}]""")))
            }
        }
    }

    private val client = FakeClient()
    private val assistant = AiAssistant(AiClients(listOf(client)), keys, settings, database.usageDao(), TestClock) {}
    private val notes = NoteRepository(database, TestClock)
    private val askAi = AskAi(database, notes, assistant, Prompts(PromptTemplates(context, database.promptOverrideDao())), settings, TestClock)

    @Before
    fun key() = runBlocking {
        keys.save(AiProvider.Gemini, "AIzaTEST-not-a-real-key")
        settings.useTwoModels()
    }

    @After
    fun close() = database.close()

    private suspend fun messages(threadId: Long) = database.chatDao().messagesOf(threadId)

    /** Asks [text] and waits for the whole answer; returns the thread. */
    private suspend fun ask(threadId: Long?, text: String, noteId: Long? = null, kind: AskKind = AskKind.Question): Long =
        (askAi.ask(threadId, noteId, text, kind).toList().first() as AskEvent.Started).threadId

    private suspend fun failure(block: suspend () -> Unit): AiException? = try {
        block()
        null
    } catch (e: AiException) {
        e
    }

    @Test
    fun `a first question makes a thread named after it, and the answer is saved with its model, steps and cost`() = runBlocking {
        val events = askAi.ask(null, null, "  Que veut dire « bref » ?\nEt « court » ?  ", AskKind.Question).toList()

        val threadId = (events.first() as AskEvent.Started).threadId
        assertEquals(listOf("Answer ", "Answer 1"), events.filterIsInstance<AskEvent.Text>().map { it.soFar })
        val answered = events.last() as AskEvent.Answered
        val thread = database.chatDao().threadById(threadId)!!
        assertEquals("Que veut dire « bref » ?", thread.title)
        assertEquals(ChatContext.General, thread.context)
        assertNull(thread.noteId)

        val (question, answer) = messages(threadId)
        assertEquals(ChatRole.User, question.role)
        assertEquals("Que veut dire « bref » ?\nEt « court » ?", question.text)
        assertEquals(answered.messageId, answer.id)
        assertEquals("Answer 1", answer.text)
        assertEquals("gemini-3.8-flash", answer.model)
        assertEquals("""[{"type":"thought","signature":"s1"}]""", answer.providerData)
        assertEquals(AiOutcome.Complete, answer.outcome)
        val shown = askAi.messages(threadId).first()
        assertTrue(shown.last().costMicroUsd!! > 0)
        assertFalse(shown.last().paidTier!!)
        assertNull(shown.first().costMicroUsd)
    }

    @Test
    fun `a chat about a card is named after the card, and every question carries the card`() = runBlocking {
        val fixture = database.insertFixture()
        val threadId = ask(null, "Explain this card.", noteId = fixture.noteId)
        val thread = database.chatDao().threadById(threadId)!!
        assertEquals("la pomme", thread.title)
        assertEquals(ChatContext.Note, thread.context)
        assertEquals(thread, askAi.latestThreadOf(fixture.noteId))

        val system = client.asked.single().system!!
        assertTrue(system.contains("- Deck: Test deck (French)"))
        assertTrue(system.contains("- Front: la pomme"))
        assertTrue(system.contains("- Back: سیب"))
    }

    @Test
    fun `the next question carries the history, and steps go back only to the model that made them`() = runBlocking {
        val threadId = ask(null, "One")
        ask(threadId, "Two")
        assertEquals(
            listOf(AiTurn.User("One"), AiTurn.Model("Answer 1", """[{"type":"thought","signature":"s1"}]"""), AiTurn.User("Two")),
            client.asked[1].turns,
        )

        settings.setAiFeature(AiFeature.AskAi, AiFeatureSettings("gemini-3.5-flash-lite", ThinkingLevel.Low))
        ask(threadId, "Three")
        val turns = client.asked[2].turns
        assertEquals(5, turns.size)
        assertTrue(turns.filterIsInstance<AiTurn.Model>().all { it.providerData == null })
    }

    @Test
    fun `a sentence check sends only the sentence with its own instructions, and later questions see it without the marker`() = runBlocking {
        val threadId = ask(null, "Hello")
        client.answer = { request ->
            flow { emit(AiEvent.Done(AiAnswer("Look at « allé ».\n${Prompts.AnswerMarker}\n**Je suis allée.**", request.model, AiUsage(50, 10), null))) }
        }
        ask(threadId, "Je suis allé à la plage.", kind = AskKind.CheckSentence)
        val check = client.asked[1]
        assertEquals(listOf<AiTurn>(AiTurn.User("Je suis allé à la plage.")), check.turns)
        assertTrue(check.system!!.contains(Prompts.AnswerMarker))
        assertEquals(listOf(AiFeature.AskAi, AiFeature.AskAi, AiFeature.CheckSentence, AiFeature.CheckSentence), messages(threadId).map { it.feature })

        client.answer = null
        ask(threadId, "Why?")
        val shownCheck = client.asked[2].turns[3] as AiTurn.Model
        assertEquals("Look at « allé ».\n\n**Je suis allée.**", shownCheck.text)
        assertNull(shownCheck.providerData)
    }

    @Test
    fun `an answer I stop keeps what came, marked as stopped`() = runBlocking {
        client.answer = {
            flow {
                emit(AiEvent.Text("Le début"))
                awaitCancellation()
            }
        }
        askAi.ask(null, null, "Long question", AskKind.Question).first { it is AskEvent.Text }
        val threadId = database.chatDao().observeThreads().first().single().id
        val answer = messages(threadId).last()
        assertEquals(ChatRole.Model, answer.role)
        assertEquals("Le début", answer.text)
        assertEquals(AiOutcome.Stopped, answer.outcome)
        assertEquals("gemini-3.8-flash", answer.model)
    }

    @Test
    fun `a question left without an answer stays in the chat but isn't sent again with the next one`() = runBlocking {
        val threadId = ask(null, "One")
        client.answer = { flow { throw AiException(AiProblem.Offline) } }
        assertEquals(AiProblem.Offline, failure { askAi.ask(threadId, null, "Two", AskKind.Question).toList() }?.problem)
        client.answer = { flow { emit(AiEvent.Text("")); awaitCancellation() } } // stopped before any text came
        askAi.ask(threadId, null, "Three", AskKind.Question).first { it is AskEvent.Text }

        client.answer = null
        ask(threadId, "Four")
        assertEquals(
            listOf(AiTurn.User("One"), AiTurn.Model("Answer 1", """[{"type":"thought","signature":"s1"}]"""), AiTurn.User("Four")),
            client.asked.last().turns,
        )
        assertEquals(listOf("One", "Answer 1", "Two", "Three", "Four", "Answer 4"), messages(threadId).map { it.text })
    }

    @Test
    fun `with this month's budget used up, the question waits until I ask anyway`() = runBlocking {
        settings.setAiPaidTier(true)
        settings.setAiMonthlyBudgetUsd(1)
        database.usageDao().insert(
            UsageRecordEntity(
                provider = AiProvider.Gemini,
                model = "gemini-3.8-flash",
                feature = AiFeature.AskAi,
                tokensIn = 2_000_000,
                tokensOut = 0,
                estCostMicroUsd = 1_500_000,
                paidTier = true,
                outcome = AiOutcome.Complete,
                at = TestClock.instant(),
            ),
        )
        val events = mutableListOf<AskEvent>()
        val problem = failure { askAi.ask(null, null, "Bonjour", AskKind.Question).toList(events) }
        assertEquals(AiProblem.BudgetUsedUp, problem?.problem)
        assertTrue(client.asked.isEmpty())
        val threadId = (events.first() as AskEvent.Started).threadId
        assertEquals(listOf("Bonjour"), messages(threadId).map { it.text })
        assertEquals(AiProblem.BudgetUsedUp, failure { askAi.retry(threadId).toList() }?.problem)

        askAi.retry(threadId, overBudget = true).toList()
        assertEquals(listOf("Bonjour", "Answer 1"), messages(threadId).map { it.text })
    }

    @Test
    fun `when the second model answers, the chat says so and the answer is saved with its model`() = runBlocking {
        val threadId = ask(null, "One")
        fun secondAnswers(answer: Flow<AiEvent>) {
            client.answer = { request -> if (request.model == "gemini-3.8-flash") flow { throw AiException(AiProblem.Busy, 429, "too_many_requests") } else answer }
        }

        secondAnswers(flow { emit(AiEvent.Text("Le début")); awaitCancellation() })
        val events = mutableListOf<AskEvent>()
        askAi.ask(threadId, null, "Two", AskKind.Question).first { events += it; it is AskEvent.Text }
        assertEquals(listOf(AskEvent.Switched("gemini-3.8-flash", "gemini-3.5-flash-lite")), events.filterIsInstance<AskEvent.Switched>())
        val stopped = messages(threadId).last()
        assertEquals(Triple("Le début", "gemini-3.5-flash-lite", AiOutcome.Stopped), Triple(stopped.text, stopped.model, stopped.outcome))
        // The second model gets the history without the first one's steps.
        assertEquals(listOf(AiTurn.User("One"), AiTurn.Model("Answer 1"), AiTurn.User("Two")), client.asked.last().turns)

        secondAnswers(flow { emit(AiEvent.Done(AiAnswer("Answer B", "gemini-3.5-flash-lite", AiUsage(100, 20, 30), null))) })
        ask(threadId, "Three")
        val answer = messages(threadId).last()
        assertEquals(Triple("Answer B", "gemini-3.5-flash-lite", AiOutcome.Complete), Triple(answer.text, answer.model, answer.outcome))
        assertNotNull(answer.usageId)

        // A used-up daily limit: the chat learns until when.
        client.answer = { request ->
            if (request.model == "gemini-3.8-flash") {
                flow { throw AiException(AiProblem.DailyLimit, 429, "RESOURCE_EXHAUSTED") }
            } else {
                flow { emit(AiEvent.Done(AiAnswer("Answer C", "gemini-3.5-flash-lite", AiUsage(100, 20, 30), null))) }
            }
        }
        val limited = askAi.ask(threadId, null, "Four", AskKind.Question).toList().filterIsInstance<AskEvent.Switched>().single()
        assertNotNull(limited.limitUntil)
        assertEquals("Answer C", messages(threadId).last().text)
    }

    @Test
    fun `a refusal keeps my question, and retry asks again`() = runBlocking {
        client.answer = { flow { throw AiException(AiProblem.DailyLimit, 429, "quota_exceeded") } }
        var threadId = 0L
        val problem = failure {
            askAi.ask(null, null, "Bonjour", AskKind.Question).collect { if (it is AskEvent.Started) threadId = it.threadId }
        }
        assertEquals(AiProblem.DailyLimit, problem?.problem)
        assertEquals(listOf(ChatRole.User), messages(threadId).map { it.role })

        client.answer = null
        val events = askAi.retry(threadId).toList()
        assertTrue(events.last() is AskEvent.Answered)
        assertEquals(listOf(ChatRole.User, ChatRole.Model), messages(threadId).map { it.role })
        assertEquals(listOf<AiTurn>(AiTurn.User("Bonjour")), client.asked.last().turns)
        // Nothing left to answer: retry does nothing.
        assertTrue(askAi.retry(threadId).toList().isEmpty())
    }

    @Test
    fun `a thread can be renamed and deleted, and the usage records stay`() = runBlocking {
        val threadId = ask(null, "Bonjour")
        askAi.rename(threadId, "  Greetings  ")
        assertEquals("Greetings", database.chatDao().threadById(threadId)!!.title)
        askAi.rename(threadId, "   ")
        assertEquals("Greetings", database.chatDao().threadById(threadId)!!.title)

        askAi.delete(threadId)
        assertNull(database.chatDao().threadById(threadId))
        assertTrue(messages(threadId).isEmpty())
        assertNotNull(database.usageDao().since(Instant.EPOCH).singleOrNull())
    }

    /** A note with a Notes field holding [notesText], in [deckId] or the fixture's deck; returns its id. */
    private suspend fun noteWithNotes(notesText: String, deckId: Long? = null): Long {
        val deck = deckId ?: database.insertFixture().deckId
        val typeId = database.noteTypeDao().insert(
            NoteTypeEntity(name = "Word", fields = listOf(FieldDef("Word"), FieldDef("Meaning"), FieldDef("Notes")), templates = emptyList()),
        )
        val noteId = database.noteDao().insert(
            NoteEntity(guid = "guid-notes", noteTypeId = typeId, fields = mapOf("Word" to "bref", "Meaning" to "short", "Notes" to notesText), createdAt = TestNow, updatedAt = TestNow),
        )
        database.cardDao().insert(CardEntity(noteId = noteId, ord = 0, deckId = deck, due = TestNow))
        return noteId
    }

    @Test
    fun `"Save to card" adds the answer after the Notes, as the AI's change with its model, and can be undone`() = runBlocking {
        val noteId = noteWithNotes("Mon mot.")
        client.answer = { request -> flow { emit(AiEvent.Done(AiAnswer("**bref** means *short*.\n\n- en bref", request.model, AiUsage(10, 5), null))) } }
        val threadId = ask(null, "Explain", noteId = noteId)
        val answerId = messages(threadId).last().id

        val saved = askAi.saveToCard(answerId) as SaveToCard.Saved
        val after = "Mon mot.<br><br><b>bref</b> means <i>short</i>.<br><br>• en bref"
        assertEquals(SaveToCard.Saved(noteId, "Notes", "Mon mot.", after), saved)
        assertEquals(after, notes.note(noteId)!!.fields["Notes"])
        assertEquals("bref", notes.note(noteId)!!.fields["Word"])
        val version = notes.history(noteId).first()
        assertEquals(ChangedBy.Ai, version.changedBy)
        assertEquals("gemini-3.8-flash", version.aiModel)

        assertTrue(askAi.undoSave(saved))
        assertEquals("Mon mot.", notes.note(noteId)!!.fields["Notes"])
        assertEquals(ChangedBy.User, notes.history(noteId).first().changedBy)
        assertFalse(askAi.undoSave(saved))
    }

    @Test
    fun `"Save to card" puts a sentence check's hint and answer into empty Notes, without the marker`() = runBlocking {
        val noteId = noteWithNotes("")
        client.answer = { request -> flow { emit(AiEvent.Done(AiAnswer("Look at the article.\n===ANSWER===\n*la* pomme", request.model, AiUsage(10, 5), null))) } }
        val threadId = ask(null, "le pomme", noteId = noteId, kind = AskKind.CheckSentence)

        askAi.saveToCard(messages(threadId).last().id)
        assertEquals("Look at the article.<br><br><i>la</i> pomme", notes.note(noteId)!!.fields["Notes"])
    }

    @Test
    fun `"Save to card" needs a card chat and a Notes field, and undo leaves a field changed since`() = runBlocking {
        val general = ask(null, "Bonjour")
        assertEquals(SaveToCard.NoCard, askAi.saveToCard(messages(general).last().id))
        assertEquals(SaveToCard.NoCard, askAi.saveToCard(messages(general).first().id)) // my own message

        val fixture = database.insertFixture()
        val withoutNotes = ask(null, "Explain", noteId = fixture.noteId)
        assertEquals(SaveToCard.NoNotesField, askAi.saveToCard(messages(withoutNotes).last().id))

        val noteId = noteWithNotes("", fixture.deckId)
        val threadId = ask(null, "Explain", noteId = noteId)
        val saved = askAi.saveToCard(messages(threadId).last().id) as SaveToCard.Saved
        val note = notes.note(noteId)!!
        notes.updateNote(noteId, note.fields + ("Notes" to "My own words."), emptyList())
        assertFalse(askAi.undoSave(saved))
        assertEquals("My own words.", notes.note(noteId)!!.fields["Notes"])
    }
}
