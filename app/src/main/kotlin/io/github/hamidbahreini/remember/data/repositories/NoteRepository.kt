package io.github.hamidbahreini.remember.data.repositories

import androidx.room.withTransaction
import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.data.entities.CardEntity
import io.github.hamidbahreini.remember.data.entities.ChangedBy
import io.github.hamidbahreini.remember.data.entities.FieldKind
import io.github.hamidbahreini.remember.data.entities.MediaOrigin
import io.github.hamidbahreini.remember.data.entities.NoteEntity
import io.github.hamidbahreini.remember.data.entities.NoteSource
import io.github.hamidbahreini.remember.data.entities.NoteTypeEntity
import io.github.hamidbahreini.remember.data.entities.NoteVersionEntity
import io.github.hamidbahreini.remember.data.entities.Tags
import io.github.hamidbahreini.remember.data.seed.BuiltInNoteTypes
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** The note would make no card at all, for example because the fields its cards need are empty. */
class NoCardsException : IllegalArgumentException("This note makes no cards; fill in the fields its cards need")

/** Notes, their history and their cards; also the note types. */
@Singleton
class NoteRepository @Inject constructor(
    private val database: RememberDatabase,
    private val clock: Clock,
) {
    private val notes get() = database.noteDao()
    private val cards get() = database.cardDao()
    private val noteTypes get() = database.noteTypeDao()

    private val builtInsLock = Mutex()
    private var builtInsReady = false

    /**
     * Makes sure the built-in note types are in the database and up to date.
     * It is cheap after the first call, so everything that needs note types calls it first.
     */
    suspend fun ensureBuiltInNoteTypes() = builtInsLock.withLock {
        if (builtInsReady) return@withLock
        database.withTransaction {
            for (builtIn in BuiltInNoteTypes.All) {
                val stored = noteTypes.byBuiltInKey(builtIn.builtInKey!!)
                when {
                    stored == null -> noteTypes.insert(builtIn)
                    stored.builtInVersion < builtIn.builtInVersion -> noteTypes.update(builtIn.copy(id = stored.id))
                }
            }
        }
        builtInsReady = true
    }

    suspend fun noteTypes(): List<NoteTypeEntity> {
        ensureBuiltInNoteTypes()
        return noteTypes.all()
    }

    /**
     * Adds a note to [deckId] with its cards and its first history entry, and returns the note's id.
     *
     * @param guid only for notes that come with the app (built-in lessons); every other note gets a random one
     * @throws NoCardsException if the fields are too empty to make any card
     */
    suspend fun addNote(
        noteTypeId: Long,
        deckId: Long,
        fields: Map<String, String>,
        tags: Collection<String> = emptyList(),
        source: NoteSource = NoteSource.Manual,
        guid: String? = null,
    ): Long {
        ensureBuiltInNoteTypes()
        val now = now()
        return database.withTransaction {
            val noteType = requireNotNull(noteTypes.byId(noteTypeId)) { "Note type $noteTypeId does not exist" }
            val content = completeFields(noteType, fields)
            val ords = CardGenerator.cardOrds(noteType, content)
            if (ords.isEmpty()) throw NoCardsException()

            val noteId = notes.insert(
                // The guid is random and never changes; it is not made from the content (SPEC §5.1).
                // Only notes that come with the app bring their own fixed guid, so they are never added twice.
                NoteEntity(guid = guid ?: UUID.randomUUID().toString(), noteTypeId = noteTypeId, fields = content, tags = Tags.encode(tags), source = source, createdAt = now, updatedAt = now),
            )
            notes.insertVersion(NoteVersionEntity(noteId = noteId, fields = content, changedBy = source.asChangedBy(), at = now))
            cards.insertAll(ords.map { CardEntity(noteId = noteId, ord = it, deckId = deckId, due = now) })
            noteId
        }
    }

    /**
     * Stores new content for a note and adds a history entry.
     *
     * Cards the new content needs are added to the deck of the note's first card. Cards are never
     * removed here, even if the content no longer needs them: that would delete their review history.
     *
     * A change made by AI never replaces or removes a picture or recording that I added myself (camera,
     * gallery, paste, my own recording, an import): the field keeps my file (CLAUDE.md rule 3).
     * Where a file came from is recorded in the `media` table; only files the AI made count as its own.
     *
     * @param replaceMyMedia true only when I approved, for this very change, that the AI's picture or
     *   recording replaces mine (the AI Inbox asks; auto-accept never sets it)
     */
    suspend fun updateNote(
        noteId: Long,
        fields: Map<String, String>,
        tags: Collection<String>,
        changedBy: ChangedBy = ChangedBy.User,
        replaceMyMedia: Boolean = false,
        aiModel: String? = null,
    ) {
        val now = now()
        database.withTransaction {
            val note = requireNotNull(notes.byId(noteId)) { "Note $noteId does not exist" }
            val noteType = noteTypes.byId(note.noteTypeId)!!
            var content = completeFields(noteType, fields)
            if (changedBy == ChangedBy.Ai && !replaceMyMedia) content = keepMyMedia(noteType, note.fields, content)

            notes.update(note.copy(fields = content, tags = Tags.encode(tags), updatedAt = now))
            if (content != note.fields) notes.insertVersion(NoteVersionEntity(noteId = noteId, fields = content, changedBy = changedBy, at = now, aiModel = aiModel))

            val existing = cards.ofNote(noteId)
            val missing = CardGenerator.cardOrds(noteType, content) - existing.map { it.ord }.toSet()
            if (missing.isNotEmpty()) {
                val deckId = existing.first().deckId
                cards.insertAll(missing.map { CardEntity(noteId = noteId, ord = it, deckId = deckId, due = now) })
            }
        }
    }

    suspend fun note(noteId: Long): NoteEntity? = notes.byId(noteId)

    /** The deck of the note's first card (all cards of a note normally share one deck); null if it has no cards. */
    suspend fun deckOf(noteId: Long): Long? = cards.ofNote(noteId).firstOrNull()?.deckId

    /** Moves all cards of a note to another deck. Their schedules and history stay as they are. */
    suspend fun moveNote(noteId: Long, deckId: Long) {
        cards.moveNote(noteId, deckId)
    }

    /** The history of a note, newest first. */
    suspend fun history(noteId: Long): List<NoteVersionEntity> = notes.versionsOf(noteId)

    /** Makes an older version the current content again. This is itself a new history entry. */
    suspend fun restoreVersion(noteId: Long, versionId: Long) {
        val version = requireNotNull(notes.versionsOf(noteId).firstOrNull { it.id == versionId }) { "Version $versionId of note $noteId does not exist" }
        val note = notes.byId(noteId)!!
        updateNote(noteId, version.fields, Tags.decode(note.tags), ChangedBy.User)
    }

    /** Deletes a note with its cards and its history. The review log entries stay (SPEC §4). */
    suspend fun deleteNote(noteId: Long) {
        notes.byId(noteId)?.let { notes.delete(it) }
    }

    /** [next] with every picture and recording of mine put back where [next] would replace or remove it. */
    private suspend fun keepMyMedia(noteType: NoteTypeEntity, current: Map<String, String>, next: Map<String, String>): Map<String, String> {
        val kept = next.toMutableMap()
        for (def in noteType.fields) {
            if (def.kind == FieldKind.Text) continue
            val mine = current[def.name].orEmpty().trim()
            if (mine.isEmpty() || next[def.name].orEmpty().trim() == mine) continue
            // A file without a row is of unknown origin: it counts as mine.
            if (database.mediaDao().byFileName(mine)?.origin != MediaOrigin.Ai) kept[def.name] = current.getValue(def.name)
        }
        return kept
    }

    /** Every field of the type gets a value; a field the type does not have is a mistake. */
    private fun completeFields(noteType: NoteTypeEntity, fields: Map<String, String>): Map<String, String> {
        val names = noteType.fields.map { it.name }
        val unknown = fields.keys - names.toSet()
        require(unknown.isEmpty()) { "Note type '${noteType.name}' has no field named $unknown" }
        return names.associateWith { fields[it].orEmpty() }
    }

    private fun NoteSource.asChangedBy() = when (this) {
        NoteSource.Manual -> ChangedBy.User
        NoteSource.Ai -> ChangedBy.Ai
        NoteSource.Import -> ChangedBy.Import
    }

    private fun now(): Instant = clock.instant().truncatedTo(ChronoUnit.MILLIS)
}
