package io.github.hamidbahreini.remember.data.repositories

import androidx.room.withTransaction
import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.data.entities.CardEntity
import io.github.hamidbahreini.remember.data.entities.DeckConfigEntity
import io.github.hamidbahreini.remember.data.entities.DeckEntity
import io.github.hamidbahreini.remember.data.entities.NoteEntity
import io.github.hamidbahreini.remember.data.entities.NoteTypeEntity
import io.github.hamidbahreini.remember.data.entities.ReviewLogEntity
import io.github.hamidbahreini.remember.data.entities.Tags
import io.github.hamidbahreini.remember.srs.CardSchedule
import io.github.hamidbahreini.remember.srs.DoneToday
import io.github.hamidbahreini.remember.srs.Fsrs6Scheduler
import io.github.hamidbahreini.remember.srs.Rating
import io.github.hamidbahreini.remember.srs.Reviewer
import io.github.hamidbahreini.remember.srs.StudyCalendar
import io.github.hamidbahreini.remember.srs.StudyQueue
import io.github.hamidbahreini.remember.srs.StudyQueueBuilder
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.time.Clock
import java.time.Instant
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Says when my study day starts (time zone and day start hour). */
fun interface StudyCalendarProvider {
    fun calendar(): StudyCalendar
}

/** What is needed to take back one answer: the rows as they were, and what the answer added. */
data class UndoableAnswer(val logId: Long, val rowsBefore: List<CardEntity>, val leechTagAddedToNote: Long?)

/** Today's cards of a deck (sub-decks included), and how many cards it holds in total. */
data class DeckCounts(val newCards: Int, val learning: Int, val reviews: Int, val total: Int) {
    val dueToday: Int get() = newCards + learning + reviews
}

data class CardToShow(val card: CardEntity, val note: NoteEntity, val noteType: NoteTypeEntity, val deck: DeckEntity)

data class AnswerOutcome(val becameLeech: Boolean, val undo: UndoableAnswer)

/** Studying with the database: today's queue, answering, undo, bury and suspend. */
@Singleton
class StudyRepository @Inject constructor(
    private val database: RememberDatabase,
    private val clock: Clock,
    private val calendars: StudyCalendarProvider,
) {
    private val cards get() = database.cardDao()
    private val decks get() = database.deckDao()
    private val notes get() = database.noteDao()
    private val logs get() = database.reviewLogDao()

    /**
     * Today's cards for a deck and its sub-decks ("Français" includes "Français::Verbes").
     * The daily limits are those of the deck that is being studied.
     */
    suspend fun queue(deckId: Long): StudyQueue {
        val now = now()
        val calendar = calendars.calendar()
        return database.withTransaction {
            val deck = requireNotNull(decks.byId(deckId)) { "Deck $deckId does not exist" }
            val deckIds = decks.all().filter { it.id == deck.id || it.name.startsWith(deck.name + "::") }.map { it.id }
            val studied = logs.studiedSince(deckIds, calendar.dayStart(now))
            StudyQueueBuilder(preset(deck).toStudyOptions(), calendar)
                .build(cards.inDecks(deckIds).map { it.toStudyCard() }, DoneToday(studied.newCards, studied.reviews), now)
        }
    }

    /**
     * For every deck: how many cards wait today, counted the way [queue] would hand them out
     * (with sub-decks and with the daily limits of that deck).
     */
    suspend fun deckCounts(): Map<Long, DeckCounts> {
        val now = now()
        val calendar = calendars.calendar()
        return database.withTransaction {
            val allDecks = decks.all()
            val presets = database.deckConfigDao().all().associateBy { it.id }
            val cardsByDeck = cards.all().groupBy { it.deckId }
            allDecks.associate { deck ->
                val deckIds = allDecks.filter { it.id == deck.id || it.name.startsWith(deck.name + "::") }.map { it.id }
                val deckCards = deckIds.flatMap { cardsByDeck[it].orEmpty() }
                val studied = logs.studiedSince(deckIds, calendar.dayStart(now))
                val queue = StudyQueueBuilder(presets.getValue(deck.configId).toStudyOptions(), calendar)
                    .build(deckCards.map { it.toStudyCard() }, DoneToday(studied.newCards, studied.reviews), now)
                deck.id to DeckCounts(newCards = queue.newCards.size, learning = queue.learning.size, reviews = queue.reviews.size, total = deckCards.size)
            }
        }
    }

    /** Emits after every change that can alter [deckCounts]: cards, decks or presets. */
    fun observeStudyChanges(): Flow<Unit> =
        combine(cards.observeChanges(), decks.observeAll(), database.deckConfigDao().observeAll()) { _, _, _ -> }

    /** A card with everything needed to show it: its note, its note type and its deck. Null if the card is gone. */
    suspend fun cardToShow(cardId: Long): CardToShow? = database.withTransaction {
        val card = cards.byId(cardId) ?: return@withTransaction null
        val note = notes.byId(card.noteId) ?: return@withTransaction null
        val noteType = database.noteTypeDao().byId(note.noteTypeId) ?: return@withTransaction null
        val deck = decks.byId(card.deckId) ?: return@withTransaction null
        CardToShow(card, note, noteType, deck)
    }

    /** The schedule each rating would give, for the labels on the rating buttons. */
    suspend fun preview(cardId: Long): Map<Rating, CardSchedule> {
        val card = requireNotNull(cards.byId(cardId)) { "Card $cardId does not exist" }
        return reviewerFor(card).preview(card.toStudyCard(), now())
    }

    /** Stores my answer to a card: its new schedule, the review log line, hidden siblings and the leech tag. */
    suspend fun answer(cardId: Long, rating: Rating, durationMs: Long): AnswerOutcome {
        val now = now()
        return database.withTransaction {
            val row = requireNotNull(cards.byId(cardId)) { "Card $cardId does not exist" }
            val siblingRows = cards.ofNote(row.noteId).filter { it.id != row.id }
            val result = reviewerFor(row).answer(row.toStudyCard(), rating, now, siblingRows.map { it.toStudyCard() })

            cards.update(row.withStudy(result.after))
            val buriedRows = siblingRows.filter { sibling -> result.buriedSiblings.any { it.id == sibling.id } }
            cards.updateAll(buriedRows.map { it.copy(buriedUntil = result.buriedUntil) })

            val logId = logs.insert(
                ReviewLogEntity(
                    cardId = row.id, rating = rating, reviewedAt = now, durationMs = durationMs, stateBefore = result.log.stateBefore,
                    stabilityAfter = result.log.stabilityAfter, difficultyAfter = result.log.difficultyAfter, scheduledDays = result.log.scheduledDays,
                ),
            )

            var taggedNote: Long? = null
            if (result.becameLeech) {
                val note = notes.byId(row.noteId)!!
                val tags = Tags.decode(note.tags)
                if (LeechTag !in tags) {
                    notes.update(note.copy(tags = Tags.encode(tags + LeechTag)))
                    taggedNote = note.id
                }
            }
            AnswerOutcome(result.becameLeech, UndoableAnswer(logId, rowsBefore = listOf(row) + buriedRows, leechTagAddedToNote = taggedNote))
        }
    }

    /** Takes back an answer: the cards are as before and the review log line is gone. */
    suspend fun undo(answer: UndoableAnswer) = database.withTransaction {
        cards.updateAll(answer.rowsBefore)
        logs.deleteById(answer.logId)
        answer.leechTagAddedToNote?.let { noteId ->
            notes.byId(noteId)?.let { note -> notes.update(note.copy(tags = Tags.encode(Tags.decode(note.tags) - LeechTag))) }
        }
    }

    /** Hides a card until the next study day. */
    suspend fun bury(cardId: Long) {
        val card = requireNotNull(cards.byId(cardId)) { "Card $cardId does not exist" }
        cards.update(card.copy(buriedUntil = calendars.calendar().nextDayStart(now())))
    }

    /** Gives the card a flag (1–4), or removes it (0). */
    suspend fun setFlag(cardId: Long, flag: Int) {
        require(flag in 0..4) { "A flag is 0 (none) or 1–4, not $flag" }
        val card = requireNotNull(cards.byId(cardId)) { "Card $cardId does not exist" }
        cards.update(card.copy(flag = flag))
    }

    suspend fun setSuspended(cardId: Long, suspended: Boolean) {
        val card = requireNotNull(cards.byId(cardId)) { "Card $cardId does not exist" }
        cards.update(card.copy(suspended = suspended))
    }

    /** A card is scheduled with the preset of its own deck. */
    private suspend fun reviewerFor(card: CardEntity): Reviewer {
        val preset = preset(decks.byId(card.deckId)!!)
        return Reviewer(Fsrs6Scheduler(preset.toFsrsConfig()), preset.toStudyOptions(), calendars.calendar())
    }

    private suspend fun preset(deck: DeckEntity): DeckConfigEntity = database.deckConfigDao().byId(deck.configId)!!

    // Database times have millisecond precision, so the engine gets the same.
    private fun now(): Instant = clock.instant().truncatedTo(ChronoUnit.MILLIS)

    companion object {
        const val LeechTag = "leech"
    }
}
