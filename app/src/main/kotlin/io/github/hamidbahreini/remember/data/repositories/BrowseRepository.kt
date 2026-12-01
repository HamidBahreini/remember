package io.github.hamidbahreini.remember.data.repositories

import androidx.room.withTransaction
import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.data.entities.CardEntity
import io.github.hamidbahreini.remember.data.entities.DeckEntity
import io.github.hamidbahreini.remember.data.entities.NoteEntity
import io.github.hamidbahreini.remember.data.entities.NoteTypeEntity
import io.github.hamidbahreini.remember.data.entities.NoteVersionEntity
import io.github.hamidbahreini.remember.data.entities.Tags
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.time.Clock
import java.time.Instant
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Everything Browse lists: all notes with their cards, and the note types and decks to show them with. */
data class BrowseData(
    val notes: List<NoteEntity>,
    val cards: List<CardEntity>,
    val noteTypes: List<NoteTypeEntity>,
    val decks: List<DeckEntity>,
)

/**
 * Notes as they were before [BrowseRepository.deleteNotes] removed them, so that "Undo" can bring them back
 * exactly: the same ids, history, cards with their schedules, and the links of past answers to their cards.
 */
class DeletedNotes(
    val notes: List<NoteEntity>,
    val versions: List<NoteVersionEntity>,
    val cards: List<CardEntity>,
    /** card id → the ids of its answers in the review log */
    val answers: Map<Long, List<Long>>,
)

/** Browse (SPEC §5.4): the list of notes and the changes made to many notes at once. */
@Singleton
class BrowseRepository @Inject constructor(
    private val database: RememberDatabase,
    private val clock: Clock,
) {
    private val notes get() = database.noteDao()
    private val cards get() = database.cardDao()
    private val logs get() = database.reviewLogDao()

    /** Emits again after every change to notes, cards, note types or decks. */
    fun observe(): Flow<BrowseData> =
        combine(notes.observeAll(), cards.observeAll(), database.noteTypeDao().observeAll(), database.deckDao().observeAll(), ::BrowseData)

    /** Moves all cards of the notes to [deckId]. Their schedules and history stay as they are. */
    suspend fun moveNotes(noteIds: Collection<Long>, deckId: Long) = database.withTransaction {
        noteIds.inChunks { cards.moveNotes(it, deckId) }
    }

    suspend fun addTags(noteIds: Collection<Long>, tags: Collection<String>) = changeTags(noteIds) { it + tags }

    suspend fun removeTags(noteIds: Collection<Long>, tags: Collection<String>) {
        val remove = tags.toSet()
        changeTags(noteIds) { old -> old.filterNot { it in remove } }
    }

    /** Suspends (or brings back) all cards of the notes. */
    suspend fun setSuspended(noteIds: Collection<Long>, suspended: Boolean) = database.withTransaction {
        noteIds.inChunks { cards.setSuspended(it, suspended) }
    }

    /** Gives all cards of the notes a flag (1–4), or removes it (0). */
    suspend fun setFlag(noteIds: Collection<Long>, flag: Int) {
        require(flag in 0..4) { "A flag is 0 (none) or 1–4, not $flag" }
        database.withTransaction { noteIds.inChunks { cards.setFlag(it, flag) } }
    }

    /**
     * Deletes the notes with their cards and history. Past answers stay in the review log without their card,
     * so statistics don't change (SPEC §4). Returns what is needed to [restore] them.
     */
    suspend fun deleteNotes(noteIds: Collection<Long>): DeletedNotes = database.withTransaction {
        val chunks = noteIds.distinct().chunked(Chunk)
        val deletedCards = chunks.flatMap { cards.ofNotes(it) }
        val deleted = DeletedNotes(
            notes = chunks.flatMap { notes.byIds(it) },
            versions = chunks.flatMap { notes.versionsOfNotes(it) },
            cards = deletedCards,
            answers = deletedCards.map { it.id }.chunked(Chunk).flatMap { logs.linksOf(it) }.groupBy({ it.cardId }, { it.id }),
        )
        chunks.forEach { notes.deleteByIds(it) } // cards and versions go with them; answers lose their card
        deleted
    }

    /** Undoes [deleteNotes]. */
    suspend fun restore(deleted: DeletedNotes) = database.withTransaction {
        notes.insertAll(deleted.notes)
        notes.insertVersions(deleted.versions)
        cards.insertAll(deleted.cards)
        for ((cardId, logIds) in deleted.answers) logIds.chunked(Chunk).forEach { logs.link(it, cardId) }
    }

    private suspend fun changeTags(noteIds: Collection<Long>, change: (List<String>) -> List<String>) {
        val now = now()
        database.withTransaction {
            for (chunk in noteIds.distinct().chunked(Chunk)) {
                val changed = notes.byIds(chunk).mapNotNull { note ->
                    val tags = Tags.encode(change(Tags.decode(note.tags)))
                    if (tags == note.tags) null else note.copy(tags = tags, updatedAt = now)
                }
                notes.updateAll(changed)
            }
        }
    }

    private suspend fun Collection<Long>.inChunks(action: suspend (List<Long>) -> Unit) {
        for (chunk in distinct().chunked(Chunk)) action(chunk)
    }

    private fun now(): Instant = clock.instant().truncatedTo(ChronoUnit.MILLIS)

    private companion object {
        /** Ids per query: well below SQLite's limit of 999 variables on older phones. */
        const val Chunk = 500
    }
}
