package io.github.hamidbahreini.remember.data.repositories

import androidx.room.withTransaction
import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.data.entities.CardEntity
import io.github.hamidbahreini.remember.data.entities.CardTemplate
import io.github.hamidbahreini.remember.data.entities.FieldDef
import io.github.hamidbahreini.remember.data.entities.FieldDirection
import io.github.hamidbahreini.remember.data.entities.FieldKind
import io.github.hamidbahreini.remember.data.entities.NoteTypeEntity
import io.github.hamidbahreini.remember.data.entities.NoteTypeKind
import io.github.hamidbahreini.remember.review.template.TemplateRenderer
import java.time.Clock
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/** One field while its note type is edited. [original] is its name in the stored type; null for a new field. */
data class FieldDraft(
    val original: String?,
    val name: String,
    val kind: FieldKind = FieldKind.Text,
    val dir: FieldDirection = FieldDirection.Ltr,
)

/** One card layout while its note type is edited. [stored] is false for a layout added in this edit. */
data class TemplateDraft(val ord: Int, val name: String, val front: String, val back: String, val enabled: Boolean = true, val stored: Boolean = true)

/** A note type as the note type editor changes it, before it is saved. */
data class NoteTypeDraft(
    val id: Long,
    val name: String,
    val kind: NoteTypeKind,
    val fields: List<FieldDraft>,
    val templates: List<TemplateDraft>,
    val css: String,
) {
    /** The type this draft would be stored as. */
    fun toEntity(stored: NoteTypeEntity? = null): NoteTypeEntity = NoteTypeEntity(
        id = id,
        name = name.trim(),
        kind = kind,
        fields = fields.map { FieldDef(it.name.trim(), it.dir, it.kind) },
        templates = templates.map { CardTemplate(it.ord, it.name.trim(), it.front, it.back, it.enabled) },
        css = css,
        builtInKey = stored?.builtInKey,
        builtInVersion = stored?.builtInVersion ?: 0,
    )

    /** Renames a field here and in every layout that shows it (`{{Old}}`, `{{#Old}}`, `{{cloze:Old}}`, `{{tts fr_FR:Old}}`, …). */
    fun renameField(index: Int, newName: String): NoteTypeDraft {
        val old = fields[index].name
        return copy(
            fields = fields.mapIndexed { i, field -> if (i == index) field.copy(name = newName) else field },
            templates = templates.map { it.copy(front = TemplateFields.rename(it.front, old, newName), back = TemplateFields.rename(it.back, old, newName)) },
        )
    }

    companion object {
        fun of(type: NoteTypeEntity) = NoteTypeDraft(
            id = type.id, name = type.name, kind = type.kind,
            fields = type.fields.map { FieldDraft(it.name, it.name, it.kind, it.dir) },
            templates = type.templates.map { TemplateDraft(it.ord, it.name, it.front, it.back, it.enabled) },
            css = type.css,
        )
    }
}

/** Why a note type can't be saved as it is. */
sealed interface NoteTypeProblem {
    data object NameEmpty : NoteTypeProblem
    data object NameTaken : NoteTypeProblem
    data object NoFields : NoteTypeProblem
    data object FieldNameEmpty : NoteTypeProblem

    /** Two fields with the same name. */
    data class FieldNameTwice(val name: String) : NoteTypeProblem

    /** A field name may not contain braces, a colon, or start with #, ^ or /: templates couldn't refer to it. */
    data class FieldNameInvalid(val name: String) : NoteTypeProblem

    /** A removed field still has content in [notes] notes. Removing it would delete that content. */
    data class FieldHasContent(val name: String, val notes: Int) : NoteTypeProblem

    /** No card layout is turned on, so notes would make no cards. */
    data object NoLayout : NoteTypeProblem
    data object LayoutNameEmpty : NoteTypeProblem

    /** A layout that was removed or turned off has [cards] cards. Their review history would be lost or orphaned. */
    data class LayoutHasCards(val name: String, val cards: Int) : NoteTypeProblem

    /** A gap-sentence type needs `{{cloze:Field}}` on its front. */
    data object NoGapField : NoteTypeProblem
}

/** A note type with the number of notes that use it. */
data class NoteTypeInfo(val type: NoteTypeEntity, val notes: Int)

/** Field names inside templates. */
object TemplateFields {
    private val Placeholder = Regex("""\{\{([^{}]+)\}\}""")
    private val Invalid = Regex("""[{}:"<>]""")

    fun isValidName(name: String): Boolean =
        name.isNotBlank() && !Invalid.containsMatchIn(name) && name.trim().first() !in "#^/" && name.trim() != "FrontSide"

    /** [template] with every reference to the field [old] pointing to [new]. Text outside `{{…}}` is not touched. */
    fun rename(template: String, old: String, new: String): String = Placeholder.replace(template) { match ->
        val content = match.groupValues[1]
        val trimmed = content.trim()
        val (prefix, name) = when {
            trimmed.isNotEmpty() && trimmed.first() in "#^/" -> trimmed.take(1) to trimmed.drop(1).trim()
            ':' in trimmed -> (trimmed.substringBefore(':') + ":") to trimmed.substringAfter(':').trim()
            else -> "" to trimmed
        }
        if (name == old.trim()) "{{$prefix${new.trim()}}}" else match.value
    }
}

/** The note types: the ones that come with the app, and my own (copies that I can change), SPEC §5.1. */
@Singleton
class NoteTypeRepository @Inject constructor(
    private val database: RememberDatabase,
    private val clock: Clock,
) {
    private val types get() = database.noteTypeDao()
    private val notes get() = database.noteDao()
    private val cards get() = database.cardDao()

    fun observe(): Flow<List<NoteTypeInfo>> = combine(types.observeAll(), notes.observeAll()) { allTypes, allNotes ->
        val counts = allNotes.groupingBy { it.noteTypeId }.eachCount()
        allTypes.map { NoteTypeInfo(it, counts[it.id] ?: 0) }
    }

    suspend fun type(id: Long): NoteTypeEntity? = types.byId(id)

    /** The fields of a note of this type, for the preview: the newest note, or null if there is none. */
    suspend fun sampleFields(typeId: Long): Map<String, String>? = notes.ofType(typeId).lastOrNull()?.fields

    /**
     * Makes a copy of a note type that I can change: "French Word (picture) (copy)". The copy is my own type
     * (no built-in key), so app updates never touch it. Returns its id.
     */
    suspend fun duplicate(typeId: Long): Long = database.withTransaction {
        val original = requireNotNull(types.byId(typeId)) { "Note type $typeId does not exist" }
        var number = 1
        var name: String
        do {
            name = if (number == 1) "${original.name} (copy)" else "${original.name} (copy $number)"
            number++
        } while (types.byName(name) != null)
        types.insert(original.copy(id = 0, name = name, builtInKey = null, builtInVersion = 0))
    }

    /** Deletes one of my own note types. Only a type without notes can be deleted; returns false otherwise. */
    suspend fun delete(typeId: Long): Boolean = database.withTransaction {
        val type = types.byId(typeId) ?: return@withTransaction false
        if (type.builtInKey != null || notes.ofType(typeId).isNotEmpty()) return@withTransaction false
        types.delete(type)
        true
    }

    /** What stands in the way of saving [draft]; empty if it can be saved. */
    suspend fun problems(draft: NoteTypeDraft): List<NoteTypeProblem> {
        val stored = requireNotNull(types.byId(draft.id)) { "Note type ${draft.id} does not exist" }
        // The types that come with the app are changed by app updates only; I change a copy.
        require(stored.builtInKey == null) { "The built-in note type '${stored.name}' can't be edited; duplicate it first" }
        val problems = ArrayList<NoteTypeProblem>()
        if (draft.name.isBlank()) problems += NoteTypeProblem.NameEmpty
        else if (types.byName(draft.name.trim())?.let { it.id != draft.id } == true) problems += NoteTypeProblem.NameTaken

        val names = draft.fields.map { it.name.trim() }
        if (names.isEmpty()) problems += NoteTypeProblem.NoFields
        if (names.any { it.isEmpty() }) problems += NoteTypeProblem.FieldNameEmpty
        names.filter { it.isNotEmpty() }.groupingBy { it }.eachCount().filterValues { it > 1 }.keys.forEach { problems += NoteTypeProblem.FieldNameTwice(it) }
        names.filter { it.isNotEmpty() && !TemplateFields.isValidName(it) }.distinct().forEach { problems += NoteTypeProblem.FieldNameInvalid(it) }

        val ofType = notes.ofType(draft.id)
        val kept = draft.fields.mapNotNull { it.original }.toSet()
        for (removed in stored.fields.map { it.name } - kept) {
            val withContent = ofType.count { it.fields[removed].orEmpty().isNotBlank() }
            if (withContent > 0) problems += NoteTypeProblem.FieldHasContent(removed, withContent)
        }

        if (draft.templates.none { it.enabled }) problems += NoteTypeProblem.NoLayout
        if (draft.templates.any { it.name.isBlank() }) problems += NoteTypeProblem.LayoutNameEmpty
        if (draft.kind == NoteTypeKind.Cloze && draft.templates.firstOrNull()?.let { TemplateRenderer.clozeFields(it.front).isEmpty() } != false) {
            problems += NoteTypeProblem.NoGapField
        }
        if (draft.kind == NoteTypeKind.Standard) {
            val cardsByOrd = ofType.map { it.id }.chunked(Chunk).flatMap { cards.ofNotes(it) }.groupingBy { it.ord }.eachCount()
            val on = draft.templates.filter { it.enabled }.map { it.ord }.toSet()
            for (template in stored.templates) {
                val count = cardsByOrd[template.ord] ?: 0
                if (count > 0 && template.ord !in on) problems += NoteTypeProblem.LayoutHasCards(template.name, count)
            }
        }
        return problems
    }

    /**
     * Stores [draft] if nothing stands in the way, and returns the problems otherwise. In one transaction:
     * - a renamed field is renamed in every note of the type and in their history, so no content is lost;
     * - a removed field (it has no content anywhere, or [problems] would say so) disappears from the notes;
     * - a layout that is new or newly turned on gets its cards for the notes that already exist.
     * Cards are never deleted here.
     */
    suspend fun save(draft: NoteTypeDraft): List<NoteTypeProblem> = database.withTransaction {
        val found = problems(draft)
        if (found.isNotEmpty()) return@withTransaction found
        val stored = types.byId(draft.id)!!
        val type = draft.toEntity(stored)

        val renames = draft.fields.filter { it.original != null && it.original != it.name.trim() }.associate { it.original!! to it.name.trim() }
        val keep = type.fields.map { it.name }.toSet()
        fun moved(fields: Map<String, String>, dropUnknown: Boolean): Map<String, String> {
            val result = LinkedHashMap<String, String>()
            for ((key, value) in fields) {
                val name = renames[key] ?: key
                if (!dropUnknown || name in keep) result[name] = value
            }
            return result
        }
        val ofType = notes.ofType(draft.id)
        if (renames.isNotEmpty() || ofType.any { note -> note.fields.keys.any { (renames[it] ?: it) !in keep } }) {
            notes.updateAll(ofType.map { it.copy(fields = moved(it.fields, dropUnknown = true)) })
            // The history keeps everything it had, under the new names.
            if (renames.isNotEmpty()) {
                for (chunk in ofType.map { it.id }.chunked(Chunk)) {
                    notes.updateVersions(notes.versionsOfNotes(chunk).map { it.copy(fields = moved(it.fields, dropUnknown = false)) })
                }
            }
        }
        types.update(type)

        // Cards for layouts that are new or newly on.
        val now = clock.instant().truncatedTo(ChronoUnit.MILLIS)
        for (note in notes.ofType(draft.id)) {
            val existing = cards.ofNote(note.id)
            val deckId = existing.firstOrNull()?.deckId ?: continue
            val missing = CardGenerator.cardOrds(type, note.fields) - existing.map { it.ord }.toSet()
            if (missing.isNotEmpty()) cards.insertAll(missing.map { CardEntity(noteId = note.id, ord = it, deckId = deckId, due = now) })
        }
        emptyList()
    }

    private companion object {
        const val Chunk = 500
    }
}
