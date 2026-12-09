package io.github.hamidbahreini.remember.data.interop

import androidx.room.withTransaction
import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.data.entities.CardEntity
import io.github.hamidbahreini.remember.data.entities.NoteSource
import io.github.hamidbahreini.remember.data.entities.NoteTypeEntity
import io.github.hamidbahreini.remember.data.entities.Tags
import io.github.hamidbahreini.remember.data.repositories.NoteRepository
import io.github.hamidbahreini.remember.srs.CardState
import java.time.Clock
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/** A note of the text that isn't added because it would be there twice. */
sealed interface SkippedNote {
    val line: Int

    /** The field that makes it the same note ([CardImportType.keyField]), without markup. */
    val first: String

    /** A note of this type with the same word (or sentence, phrase, front) is in my cards already, in [deck]. */
    data class InMyCards(override val line: Int, override val first: String, val deck: String) : SkippedNote

    /** The text has this note already, on [firstLine]. */
    data class Repeated(override val line: Int, override val first: String, val firstLine: Int) : SkippedNote
}

/** What adding the text would do: the notes to add, in order, and what it leaves out and why. */
data class ImportPreview(
    val type: CardImportType,
    val notes: List<ParsedNote>,
    val skipped: List<SkippedNote>,
    val problems: List<LineProblem>,
    val warnings: List<ImportWarning>,
    /** The text is the prompt for Gemini, pasted by mistake instead of Gemini's answer. */
    val isPrompt: Boolean = false,
) {
    /** The text holds nothing that looks like a card. */
    val empty: Boolean get() = notes.isEmpty() && skipped.isEmpty() && problems.isEmpty()
}

/** A batch of notes added from text: its tag, and the notes, so that it can be taken back. */
data class ImportedBatch(val tag: String, val deckId: Long, val noteIds: List<Long>)

/**
 * Adds notes from text (SPEC §9.2): a preview first, then the batch, with source "import", a tag of its own and the
 * cards in the text's order; undo takes the batch back.
 */
@Singleton
class CardImporter @Inject constructor(
    private val database: RememberDatabase,
    private val notes: NoteRepository,
    private val clock: Clock,
) {
    suspend fun preview(type: CardImportType, text: String): ImportPreview {
        if (CardImportPrompts.isPrompt(text)) return ImportPreview(type, emptyList(), emptyList(), emptyList(), emptyList(), isPrompt = true)
        val parsed = CardTextParser.parse(text, type)
        val noteType = noteTypeOf(type)
        val keyField = type.keyField
        val mine = database.noteDao().ofType(noteType.id)
            .filter { it.fields[keyField].orEmpty().isNotBlank() }
            .associateBy { CardTextParser.sameKey(it.fields[keyField].orEmpty()) }
        val seen = mutableMapOf<String, Int>()
        val toAdd = mutableListOf<ParsedNote>()
        val skipped = mutableListOf<SkippedNote>()
        for (note in parsed.notes) {
            val value = note.fields[keyField].orEmpty()
            val key = CardTextParser.sameKey(value)
            val existing = mine[key]
            val earlier = seen[key]
            when {
                existing != null -> skipped += SkippedNote.InMyCards(note.line, CardTextParser.plain(value), deckNameOf(existing.id))
                earlier != null -> skipped += SkippedNote.Repeated(note.line, CardTextParser.plain(value), earlier)
                else -> {
                    seen[key] = note.line
                    toAdd += note
                }
            }
        }
        return ImportPreview(type, toAdd, skipped, parsed.problems, parsed.warnings)
    }

    /** Adds the notes of [preview] to [deckId], all or none. */
    suspend fun add(deckId: Long, preview: ImportPreview): ImportedBatch {
        val noteType = noteTypeOf(preview.type)
        return database.withTransaction {
            val tag = nextTag()
            val ids = preview.notes.map { notes.addNote(noteType.id, deckId, it.fields, tags = listOf(tag), source = NoteSource.Import) }
            orderNewCards(ids, preview.type)
            ImportedBatch(tag, deckId, ids)
        }
    }

    /** Takes a batch back: its notes go, with their cards and history. */
    suspend fun undo(batch: ImportedBatch) {
        database.withTransaction {
            for (chunk in batch.noteIds.chunked(500)) database.noteDao().deleteByIds(chunk)
        }
    }

    private suspend fun noteTypeOf(type: CardImportType): NoteTypeEntity =
        notes.noteTypes().firstOrNull { it.builtInKey == type.noteTypeKey } ?: error("No built-in note type ${type.noteTypeKey}")

    /** The deck of a note's first card, by its last name part ("01 La maison" of "Français::Vocabulaire::01 La maison"). */
    private suspend fun deckNameOf(noteId: Long): String {
        val deckId = database.cardDao().ofNote(noteId).firstOrNull()?.deckId ?: return ""
        return database.deckDao().all().firstOrNull { it.id == deckId }?.name?.substringAfterLast("::").orEmpty()
    }

    /** `import-2026-12-09`, or `import-2026-12-09-2` (and so on) when a batch of that day has the tag already. */
    private suspend fun nextTag(): String {
        val base = "import-${clock.instant().atZone(ZoneId.systemDefault()).toLocalDate()}"
        val used = database.noteDao().all().flatMap { Tags.decode(it.tags) }.filter { it == base || it.startsWith("$base-") }.toSet()
        if (base !in used) return base
        var number = 2
        while ("$base-$number" in used) number++
        return "$base-$number"
    }

    /**
     * The new cards in the order of the text, each note's cards in the type's order. For a new card "due" is its place
     * in the queue (the moment it was added), so the cards get the earliest of their times, one millisecond apart, as a
     * lesson's do (`LessonInstaller`). They come after the new cards that were there before.
     */
    private suspend fun orderNewCards(noteIds: List<Long>, type: CardImportType) {
        val cards = noteIds.flatMap { id ->
            database.cardDao().ofNote(id).sortedBy { type.cardOrder.indexOf(it.ord).let { rank -> if (rank >= 0) rank else type.cardOrder.size + it.ord } }
        }.filter { it.state == CardState.New }
        val start = cards.minOfOrNull(CardEntity::due) ?: return
        database.cardDao().updateAll(cards.mapIndexed { index, card -> card.copy(due = start.plusMillis(index.toLong())) })
    }
}
