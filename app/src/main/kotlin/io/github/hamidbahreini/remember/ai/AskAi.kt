package io.github.hamidbahreini.remember.ai

import io.github.hamidbahreini.remember.data.dao.ChatMessageWithCost
import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.data.entities.AiFeature
import io.github.hamidbahreini.remember.data.entities.AiOutcome
import io.github.hamidbahreini.remember.data.entities.AiProvider
import io.github.hamidbahreini.remember.data.entities.ChatContext
import io.github.hamidbahreini.remember.data.entities.ChatMessageEntity
import io.github.hamidbahreini.remember.data.entities.ChatRole
import io.github.hamidbahreini.remember.data.entities.ChangedBy
import io.github.hamidbahreini.remember.data.entities.ChatThreadEntity
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.data.entities.Tags
import io.github.hamidbahreini.remember.data.repositories.NoteRepository
import io.github.hamidbahreini.remember.review.template.HtmlSanitizer
import io.github.hamidbahreini.remember.settings.AppSettings
import java.time.Clock
import java.time.Instant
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

    /**
     * [from] gave no answer, so [to], the second model, is asked (SPEC §6.1). [limitUntil]: [from]'s daily limit is
     * used up until then.
     */
    data class Switched(val from: String, val to: String, val limitUntil: Instant? = null) : AskEvent

    /** The whole answer is saved as the message [messageId]; [cutShort] if it reached the length limit. */
    data class Answered(val messageId: Long, val cutShort: Boolean) : AskEvent
}

/** What "Save to card" did. */
sealed interface SaveToCard {
    /** The answer was added to the [field] of the note [noteId], which was [before] and is now [after]: for "Undo". */
    data class Saved(val noteId: Long, val field: String, val before: String, val after: String) : SaveToCard

    /** The note's type has no Notes field, so nothing was saved. */
    data object NoNotesField : SaveToCard

    /** The chat isn't about a card (any more): nothing was saved. */
    data object NoCard : SaveToCard
}

/**
 * Ask AI's chats (SPEC §6.4): threads and messages are kept in the database (readable offline), and the next answer
 * comes from the AI with the thread's history, the learner profile and, in a chat about a card, the card.
 */
@Singleton
class AskAi @Inject constructor(
    private val database: RememberDatabase,
    private val notes: NoteRepository,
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

    /**
     * "Save to card" (SPEC §6.4, the owner's decision 4): adds the answer [messageId] to the end of the Notes field of
     * the chat's note, after what is there, never instead of it. The note's history records the change as the AI's,
     * with the model and the time. A sentence check is saved as its hint and its answer.
     */
    suspend fun saveToCard(messageId: Long): SaveToCard {
        val message = chats.messageById(messageId)?.takeIf { it.role == ChatRole.Model } ?: return SaveToCard.NoCard
        val noteId = chats.threadById(message.threadId)?.noteId ?: return SaveToCard.NoCard
        val note = notes.note(noteId) ?: return SaveToCard.NoCard
        val type = database.noteTypeDao().byId(note.noteTypeId) ?: return SaveToCard.NoCard
        val field = type.fields.firstOrNull { it.name == NotesField }?.name ?: return SaveToCard.NoNotesField
        val text = if (message.feature == AiFeature.CheckSentence) Prompts.splitCheck(message.text).let { listOfNotNull(it.hint, it.answer).joinToString("\n\n") } else message.text
        val addition = AnswerHtml.of(text)
        if (addition.isBlank()) return SaveToCard.NoCard
        val before = note.fields[field].orEmpty()
        val after = if (before.isBlank()) addition else "$before<br><br>$addition"
        notes.updateNote(noteId, note.fields + (field to after), Tags.decode(note.tags), ChangedBy.Ai, aiModel = message.model)
        return SaveToCard.Saved(noteId, field, before, after)
    }

    /** "Undo" after "Save to card": the field goes back to what it was, unless it has been changed since. */
    suspend fun undoSave(saved: SaveToCard.Saved): Boolean {
        val note = notes.note(saved.noteId) ?: return false
        if (note.fields[saved.field].orEmpty() != saved.after) return false
        notes.updateNote(saved.noteId, note.fields + (saved.field to saved.before), Tags.decode(note.tags), ChangedBy.User)
        return true
    }

    /**
     * Asks again for an answer to my last message in [threadId], if it has none (after a refusal, for example).
     * [overBudget]: I chose "Ask anyway" after this month's budget was used up (SPEC §6.2).
     */
    fun retry(threadId: Long, overBudget: Boolean = false): Flow<AskEvent> = answer(threadId, overBudget)

    private fun answer(threadId: Long, overBudget: Boolean = false): Flow<AskEvent> = flow {
        val thread = requireNotNull(chats.threadById(threadId)) { "no thread $threadId" }
        val messages = chats.messagesOf(threadId)
        val question = messages.lastOrNull()?.takeIf { it.role == ChatRole.User } ?: return@flow
        val profile = settings.profile.first()
        val card = thread.noteId?.let { cardContext(it) }
        val feature = question.feature
        // The model the answer comes from (AiAssistant reads the same setting, and says when the second one takes
        // over); kept with a part that was stopped too.
        var model = settings.aiFeature(feature).first().model
        val (system, turns) = if (feature == AiFeature.CheckSentence) {
            // The check stands alone: its own instructions and only the sentence.
            prompts.checkSentence(profile, card) to listOf(AiTurn.User(question.text))
        } else {
            prompts.askAi(profile, card) to turnsOf(messages, model)
        }

        val received = StringBuilder()
        var saved = false
        suspend fun save(text: String, outcome: AiOutcome, by: String, providerData: String? = null, usageId: Long? = null): Long {
            val id = chats.insertMessage(
                ChatMessageEntity(
                    threadId = threadId,
                    role = ChatRole.Model,
                    text = text,
                    feature = feature,
                    provider = AiProvider.Gemini,
                    model = by,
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
            assistant.ask(feature, system, turns, overBudget = overBudget).collect { event ->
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
                    is AiEvent.Switched -> {
                        model = event.to
                        emit(AskEvent.Switched(event.from, event.to, event.limitUntil))
                    }
                }
            }
        } catch (e: CancellationException) {
            if (!saved && received.isNotBlank()) withContext(NonCancellable) { save(received.toString(), AiOutcome.Stopped, model) }
            throw e
        } catch (e: AiException) {
            if (!saved && received.isNotBlank()) withContext(NonCancellable) { save(received.toString(), AiOutcome.Failed, model) }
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

        /** The field "Save to card" adds to (the built-in Word and Phrase types have it). */
        const val NotesField = "Notes"

        private val Sound = Regex("""\[sound:[^\]]*\]""")

        private fun plain(text: String) = HtmlSanitizer.plainText(Sound.replace(text, " "))

        /**
         * The thread's history for the next question, oldest first, ending with it. An answer goes back with what
         * the provider needs (its thought signatures) only if it is a whole Ask AI answer of [model]: steps of
         * another model or of a sentence check are sent as plain text. A question that got no answer (stopped before
         * any text came, or refused) stays in the chat but is left out: sent again, it would be answered along with
         * the next one (seen on the phone on 2026-12-07).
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
            }.let { turns -> turns.filterIndexed { i, turn -> turn !is AiTurn.User || i == turns.lastIndex || turns[i + 1] is AiTurn.Model } }
                .dropWhile { it is AiTurn.Model }
    }
}
