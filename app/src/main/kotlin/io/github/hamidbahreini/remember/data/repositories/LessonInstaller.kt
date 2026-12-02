package io.github.hamidbahreini.remember.data.repositories

import androidx.room.withTransaction
import io.github.hamidbahreini.remember.data.db.StarterPreset
import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.data.entities.CardEntity
import io.github.hamidbahreini.remember.data.entities.ChangedBy
import io.github.hamidbahreini.remember.data.entities.NoteEntity
import io.github.hamidbahreini.remember.data.entities.NoteSource
import io.github.hamidbahreini.remember.data.entities.NoteTypeEntity
import io.github.hamidbahreini.remember.data.entities.Tags
import io.github.hamidbahreini.remember.data.seed.BuiltInLessons
import io.github.hamidbahreini.remember.data.seed.Lesson
import io.github.hamidbahreini.remember.data.seed.LessonNote
import io.github.hamidbahreini.remember.settings.AppSettings
import io.github.hamidbahreini.remember.srs.CardState
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Adds the lessons that come with the app to my decks, and brings them up to date when a newer
 * version of a lesson comes with an app update (SPEC §5.7).
 *
 * A lesson that was added is remembered in the settings, so a deck I delete is never brought back.
 * As a second guard its notes have fixed guids: a note that is already in the database (for example
 * after restoring a backup) is not added again.
 *
 * A lesson's pictures come with the app; they are copied into my media folder ([LessonMedia]). A picture I
 * replace with my own is an edit like any other, so an update never brings the lesson's picture back.
 *
 * A newer version of a lesson:
 * - adds the notes that are new in that version ([LessonNote.since]), never ones I deleted;
 * - updates the notes I haven't edited myself; their old content stays in the note's history;
 * - replaces the introduction only while it is still the one the app wrote;
 * - puts the cards I haven't studied yet in the lesson's order.
 * It never deletes anything, and studied cards keep their schedule. If none of the lesson's notes is
 * left, I deleted the lesson, and it stays deleted.
 */
@Singleton
class LessonInstaller @Inject constructor(
    private val database: RememberDatabase,
    private val decks: DeckRepository,
    private val notes: NoteRepository,
    private val settings: AppSettings,
    private val media: LessonMedia = LessonMedia.NamesOnly,
) {
    private val lock = Mutex()

    /** Adds every built-in lesson that is not in my decks yet, and updates older versions. Safe to call at every app start. */
    suspend fun installMissing(lessons: List<Lesson> = BuiltInLessons.All) = lock.withLock {
        // First of all at every app start: the built-in note types are brought up to date, so that everything
        // (studying, Browse, the editor) sees the same version of them.
        notes.ensureBuiltInNoteTypes()
        val installed = settings.installedLessons.first()
        for (lesson in lessons) {
            val versions = installed.filter { it.substringBefore(':') == lesson.key }.map { it.substringAfter(':').toIntOrNull() ?: 0 }
            val current = versions.maxOrNull()
            when {
                current == null -> install(lesson)
                current < lesson.version -> update(lesson, from = current)
                else -> continue
            }
            settings.markLessonInstalled("${lesson.key}:${lesson.version}")
        }
    }

    private suspend fun install(lesson: Lesson) {
        val deckId = database.withTransaction {
            val deckId = deckFor(lesson)
            addNotes(lesson, deckId, lesson.notes)
            orderNewCards(lesson)
            deckId
        }
        rememberIntro(lesson, deckId)
    }

    private suspend fun update(lesson: Lesson, from: Int) {
        val writtenIntro = settings.lessonIntroHash(lesson.key).first()
        val deckId = database.withTransaction {
            val existing = lesson.notes.mapNotNull { lessonNote -> database.noteDao().byGuid(lessonNote.guid)?.let { lessonNote to it } }
            if (existing.isEmpty()) return@withTransaction null // I deleted the lesson
            // New notes go where the lesson's notes are now, even if I moved or renamed the deck.
            val deckId = database.cardDao().ofNote(existing.first().second.id).firstOrNull()?.deckId ?: return@withTransaction null

            addNotes(lesson, deckId, lesson.notes.filter { it.since > from })

            val types = notes.noteTypes().associateBy { it.id }
            for ((lessonNote, stored) in existing) {
                val wanted = fullFields(types.getValue(stored.noteTypeId), withMedia(lessonNote))
                if (wanted == stored.fields || editedByMe(stored)) continue
                notes.updateNote(stored.id, wanted, Tags.decode(stored.tags), ChangedBy.Import)
            }

            val deck = decks.deck(deckId)
            // Before version 3 the app wrote no fingerprint; descriptions could not be edited in the app then.
            if (deck != null && deck.description != lesson.intro && (writtenIntro == null || sha256(deck.description) == writtenIntro)) {
                decks.setDescription(deckId, lesson.intro)
            }
            orderNewCards(lesson)
            deckId
        }
        if (deckId != null) rememberIntro(lesson, deckId)
    }

    private suspend fun addNotes(lesson: Lesson, deckId: Long, lessonNotes: List<LessonNote>) {
        val types = notes.noteTypes().associateBy { it.builtInKey }
        for (note in lessonNotes) {
            if (database.noteDao().byGuid(note.guid) != null) continue
            val type = requireNotNull(types[note.noteTypeKey]) { "Lesson ${lesson.key} uses the unknown note type ${note.noteTypeKey}" }
            notes.addNote(type.id, deckId, withMedia(note).filterValues { it.isNotEmpty() }, tags = listOf(lesson.tag), source = NoteSource.Import, guid = note.guid)
        }
    }

    /** The note's fields, with each picture that comes with the lesson stored in my media folder and named in its field. */
    private suspend fun withMedia(note: LessonNote): Map<String, String> =
        note.fields + note.media.mapValues { (_, assetPath) -> media.store(assetPath) }

    /** Every field of the note type, with the lesson's content (empty where the lesson has none). */
    private fun fullFields(type: NoteTypeEntity, fields: Map<String, String>): Map<String, String> =
        type.fields.associate { it.name to fields[it.name].orEmpty() }

    /** Whether I (or AI) changed the note: its history has more than the app's own imports. */
    private suspend fun editedByMe(note: NoteEntity): Boolean =
        database.noteDao().versionsOf(note.id).any { it.changedBy != ChangedBy.Import }

    /** Remembers the fingerprint of the introduction, if the deck shows the lesson's own one. */
    private suspend fun rememberIntro(lesson: Lesson, deckId: Long) {
        val deck = decks.deck(deckId) ?: return
        if (deck.description == lesson.intro) settings.setLessonIntroHash(lesson.key, sha256(lesson.intro))
    }

    /**
     * Puts the lesson's new cards in the lesson's order. For a new card "due" is its place in the queue
     * (the moment it was added), so the cards get the earliest of their times, one millisecond apart.
     * Cards I have studied, and notes I have deleted, are left alone.
     */
    private suspend fun orderNewCards(lesson: Lesson) = database.withTransaction {
        val inOrder = lesson.notes.flatMap { note ->
            val stored = database.noteDao().byGuid(note.guid) ?: return@flatMap emptyList<CardEntity>()
            database.cardDao().ofNote(stored.id).sortedBy { rank(note, it.ord) }
        }
        val newCards = inOrder.filter { it.state == CardState.New }
        val start = newCards.minOfOrNull { it.due } ?: return@withTransaction
        database.cardDao().updateAll(newCards.mapIndexed { index, card -> card.copy(due = start.plusMillis(index.toLong())) })
    }

    private fun rank(note: LessonNote, ord: Int): Int = note.cardOrder.indexOf(ord).let { if (it >= 0) it else note.cardOrder.size + ord }

    /** The lesson's deck; it and its missing parent decks are created, each with the preset of the deck above it. */
    private suspend fun deckFor(lesson: Lesson): Long {
        val parts = lesson.deckName.split("::")
        var presetId: Long? = null
        var deckId = 0L
        for (depth in 1..parts.size) {
            val name = parts.take(depth).joinToString("::")
            val existing = decks.deckByName(name)
            if (existing != null) {
                deckId = existing.id
                presetId = existing.configId
            } else {
                val preset = presetId ?: defaultPreset(lesson)
                deckId = decks.createDeck(name, lesson.language, preset)
                presetId = preset
            }
        }
        val deck = decks.deck(deckId)!!
        if (deck.description.isBlank()) decks.setDescription(deckId, lesson.intro)
        return deckId
    }

    /** The ready-made preset of the lesson's language ("Français" for French), or else any preset. */
    private suspend fun defaultPreset(lesson: Lesson): Long {
        val presets = database.deckConfigDao().all()
        val starter = StarterPreset.entries.firstOrNull { it.language == lesson.language }
        val preset = presets.firstOrNull { it.name == starter?.presetName } ?: presets.firstOrNull()
        return preset?.id ?: decks.createPreset((starter ?: StarterPreset.French).toConfig())
    }

    private fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
}
