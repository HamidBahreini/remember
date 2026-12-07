package io.github.hamidbahreini.remember.ai

import io.github.hamidbahreini.remember.data.dao.ChatMessageWithCost
import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.data.entities.AiFeature
import io.github.hamidbahreini.remember.data.entities.AiOutcome
import io.github.hamidbahreini.remember.data.entities.AiProvider
import io.github.hamidbahreini.remember.data.entities.ChatContext
import io.github.hamidbahreini.remember.data.entities.ChatMessageEntity
import io.github.hamidbahreini.remember.data.entities.ChatRole
import io.github.hamidbahreini.remember.data.entities.ChatThreadEntity
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.review.template.HtmlSanitizer
import io.github.hamidbahreini.remember.settings.AppSettings
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext

/** What I ask in a chat: a question (or a quick action), or "Is my sentence correct?" with the sentence. */
enum class AskKind(val feature: AiFeature) {
    Question(AiFeature.AskAi),
    CheckSentence(AiFeature.CheckSentence),
}

/** What happens while an answer comes. */
sealed interface AskEvent {
    /** My message is saved in [threadId] (a new thread if the chat had none yet). */
    data class Started(val threadId: Long) : AskEvent

    /** The answer so far. */
    data class Text(val soFar: String) : AskEvent

    /** The whole answer is saved as the message [messageId]; [cutShort] if it reached the length limit. */
    data class Answered(val messageId: Long, val cutShort: Boolean) : AskEvent
}

/**
 * Ask AI's chats (SPEC §6.4): threads and messages are kept in the database (readable offline), and the next answer
 * comes from the AI with the thread's history, the learner profile and, in a chat about a card, the card.
 */
@Singleton
class AskAi @Inject constructor(
    private val database: RememberDatabase,
    private val assistant: AiAssistant,
    private val prompts: Prompts,
    private val settings: AppSettings,
    private val clock: Clock,
) {
    private val chats get() = database.chatDao()

    fun threads(): Flow<List<ChatThreadEntity>> = chats.observeThreads()

    fun thread(id: Long): Flow<ChatThreadEntity?> = chats.observeThread(id)

    fun messages(threadId: Long): Flow<List<ChatMessageWithCost>> = chats.observeMessagesWithCost(threadId)

    /** The chat about the note [noteId] I used last, or null if there is none. */
    suspend fun latestThreadOf(noteId: Long): ChatThreadEntity? = chats.threadsOfNote(noteId).firstOrNull()

    suspend fun rename(threadId: Long, title: String) {
        val thread = chats.threadById(threadId) ?: return
        val clean = title.trim().take(MaxTitle)
        if (clean.isNotEmpty()) chats.updateThread(thread.copy(title = clean))
    }

    /** Deletes the thread and its messages; the usage records stay, so the month's costs stay right. */
    suspend fun delete(threadId: Long) {
        chats.deleteThread(threadId)
    }

    /**
     * Saves [text] as my message in [threadId] (or, if null, in a new thread, about the note [noteId] if given), then
     * streams the answer and saves it: whole, or the part that came before I stopped it or before it failed. A
     * refusal ends the flow with an [AiException].
     */
    fun ask(threadId: Long?, noteId: Long?, text: String, kind: AskKind): Flow<AskEvent> = flow {
        val question = text.trim()
        require(question.isNotEmpty()) { "nothing to ask" }
        val now = clock.instant()
        val id = threadId ?: chats.insertThread(
            ChatThreadEntity(
                title = titleFor(noteId, question),
                context = if (noteId != null) ChatContext.Note else ChatContext.General,
                noteId = noteId,
                createdAt = now,
                updatedAt = now,
            ),
        )
        chats.insertMessage(ChatMessageEntity(threadId = id, role = ChatRole.User, text = question, feature = kind.feature, createdAt = now))
        chats.touch(id, now)
        emit(AskEvent.Started(id))
        emitAll(answer(id))
    }

    /** Asks again for an answer to my last message in [threadId], if it has none (after a refusal, for example). */
    fun retry(threadId: Long): Flow<AskEvent> = answer(threadId)

    private fun answer(threadId: Long): Flow<AskEvent> = flow {
        val thread = requireNotNull(chats.threadById(threadId)) { "no thread $threadId" }
        val messages = chats.messagesOf(threadId)
        val question = messages.lastOrNull()?.takeIf { it.role == ChatRole.User } ?: return@flow
        val profile = settings.profile.first()
        val card = thread.noteId?.let { cardContext(it) }
        val feature = question.feature
        val (system, turns) = if (feature == AiFeature.CheckSentence) {
            // The check stands alone: its own instructions and only the sentence.
            prompts.checkSentence(profile, card) to listOf(AiTurn.User(question.text))
        } else {
            prompts.askAi(profile, card) to turnsOf(messages, settings.aiFeature(AiFeature.AskAi).first().model)
        }

        val received = StringBuilder()
        var saved = false
        suspend fun save(text: String, outcome: AiOutcome, model: String?, providerData: String? = null, usageId: Long? = null): Long {
            val id = chats.insertMessage(
                ChatMessageEntity(
                    threadId = threadId,
                    role = ChatRole.Model,
                    text = text,
                    feature = feature,
                    provider = AiProvider.Gemini,
                    model = model,
                    providerData = providerData,
                    outcome = outcome,
                    usageId = usageId,
                    createdAt = clock.instant(),
                ),
            )
            chats.touch(threadId, clock.instant())
            saved = true
            return id
        }
        try {
            assistant.ask(feature, system, turns).collect { event ->
                when (event) {
                    is AiEvent.Text -> {
                        received.append(event.text)
                        emit(AskEvent.Text(received.toString()))
                    }
                    is AiEvent.Done -> {
                        val answer = event.answer
                        val id = save(answer.text, AiOutcome.Complete, answer.model, answer.providerData, event.usageId)
                        emit(AskEvent.Answered(id, answer.cutShort))
                    }
                }
            }
        } catch (e: CancellationException) {
            if (!saved && received.isNotBlank()) withContext(NonCancellable) { save(received.toString(), AiOutcome.Stopped, model = null) }
            throw e
        } catch (e: AiException) {
            if (!saved && received.isNotBlank()) withContext(NonCancellable) { save(received.toString(), AiOutcome.Failed, model = null) }
            throw e
        }
    }

    /** The card of the note [noteId] for the prompt: its deck, and its fields in the note type's order. */
    private suspend fun cardContext(noteId: Long): CardContext? {
        val note = database.noteDao().byId(noteId) ?: return null
        val type = database.noteTypeDao().byId(note.noteTypeId)
        val deck = database.cardDao().ofNote(noteId).firstOrNull()?.let { database.deckDao().byId(it.deckId) }
        val names = type?.fields?.map { it.name } ?: note.fields.keys.toList()
        return CardContext(
            deck = deck?.name.orEmpty(),
            language = deck?.language ?: DeckLanguage.Other,
            fields = names.map { it to note.fields[it].orEmpty() },
        )
    }

    /** The note's name in a chat about it: its first filled field as plain text, or null if the note is gone. */
    suspend fun noteTitle(noteId: Long): String? {
        val note = database.noteDao().byId(noteId) ?: return null
        val type = database.noteTypeDao().byId(note.noteTypeId)
        val names = type?.fields?.map { it.name } ?: note.fields.keys.toList()
        return names.firstNotNullOfOrNull { name -> note.fields[name]?.let(::plain)?.takeIf { it.isNotEmpty() } }?.take(MaxTitle)?.trim()
    }

    /** A new thread's name: the card's first words, or the first line of my first question (typed text, not HTML). */
    private suspend fun titleFor(noteId: Long?, question: String): String =
        (noteId?.let { noteTitle(it) } ?: question.lineSequence().first()).take(MaxTitle).trim()

    companion object {
        /** The longest history a question carries, in messages; long threads get summaries in a later task. */
        const val MaxHistory = 40

        private const val MaxTitle = 60

        private val Sound = Regex("""\[sound:[^\]]*\]""")

        private fun plain(text: String) = HtmlSanitizer.plainText(Sound.replace(text, " "))

        /**
         * The thread's history for the next question, oldest first, ending with it. An answer goes back with what
         * the provider needs (its thought signatures) only if it is a whole Ask AI answer of [model]: steps of
         * another model or of a sentence check are sent as plain text.
         */
        internal fun turnsOf(messages: List<ChatMessageEntity>, model: String): List<AiTurn> =
            messages.takeLast(MaxHistory).mapNotNull { message ->
                when (message.role) {
                    ChatRole.User -> AiTurn.User(message.text)
                    ChatRole.Model -> message.text.takeIf { it.isNotBlank() }?.let { text ->
                        val own = message.outcome == AiOutcome.Complete && message.feature == AiFeature.AskAi && message.model == model
                        // A sentence check's answer goes back without its marker line.
                        val shown = if (message.feature == AiFeature.CheckSentence) Prompts.splitCheck(text).let { listOfNotNull(it.hint, it.answer).joinToString("\n\n") } else text
                        AiTurn.Model(shown, message.providerData.takeIf { own })
                    }
                }
            }.dropWhile { it is AiTurn.Model }
    }
}
