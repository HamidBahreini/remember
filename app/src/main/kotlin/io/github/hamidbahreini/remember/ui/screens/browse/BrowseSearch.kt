package io.github.hamidbahreini.remember.ui.screens.browse

import io.github.hamidbahreini.remember.data.entities.CardEntity
import io.github.hamidbahreini.remember.data.entities.CardFlag
import io.github.hamidbahreini.remember.data.entities.DeckEntity
import io.github.hamidbahreini.remember.data.entities.FieldDirection
import io.github.hamidbahreini.remember.data.entities.FieldKind
import io.github.hamidbahreini.remember.data.entities.NoteEntity
import io.github.hamidbahreini.remember.data.entities.NoteTypeEntity
import io.github.hamidbahreini.remember.data.entities.Tags
import io.github.hamidbahreini.remember.review.template.HtmlSanitizer
import io.github.hamidbahreini.remember.review.template.TemplateRenderer
import io.github.hamidbahreini.remember.srs.CardState
import io.github.hamidbahreini.remember.srs.StudyCalendar
import java.text.Collator
import java.text.Normalizer
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Which cards a note must have (at least one) to be listed. */
enum class StateFilter { New, Learning, Review, Suspended }

/** Notes with a flag of any colour, or of one colour. */
sealed interface FlagFilter {
    data object Any : FlagFilter
    data class Only(val flag: CardFlag) : FlagFilter
}

/** The order of the list. [key] is what the settings store. */
enum class BrowseSort(val key: String) {
    Newest("newest"),
    Oldest("oldest"),
    Alphabetical("az"),
    Due("due"),
    Changed("changed"),
    ;

    companion object {
        fun of(key: String?): BrowseSort = entries.firstOrNull { it.key == key } ?: Newest
    }
}

/**
 * What Browse lists. A null or false value doesn't filter.
 *
 * [deckId] includes the deck's sub-decks. [state], [flag] and [deckId] must hold for the same card of a note.
 * [noPicture] lists the notes whose type has a picture field and that have no picture yet.
 */
data class BrowseFilter(
    val text: String = "",
    val deckId: Long? = null,
    val tag: String? = null,
    val state: StateFilter? = null,
    val flag: FlagFilter? = null,
    val addedToday: Boolean = false,
    val noPicture: Boolean = false,
) {
    /** True if anything but the search text is set. */
    val hasFilters: Boolean get() = deckId != null || tag != null || state != null || flag != null || addedToday || noPicture
}

/** How far a note is: all its cards suspended, all new, or the day its next card is due (0 = today or overdue). */
sealed interface NoteStatus {
    data object Suspended : NoteStatus
    data object New : NoteStatus
    data class Due(val days: Int) : NoteStatus
}

/** One note as Browse sees it: what the list shows, and what the search looks at. */
class BrowseNote(val note: NoteEntity, val type: NoteTypeEntity, val cards: List<CardEntity>) {
    val id: Long get() = note.id
    val tags: List<String> = Tags.decode(note.tags)

    private val texts = type.fields.filter { it.kind == FieldKind.Text }
        .map { def -> Triple(def.name, def.dir, note.fields[def.name].orEmpty()) }
        .filter { it.third.isNotBlank() }

    /** The first text with content: the word, the front, the sentence (with its gaps in brackets). */
    val title: String = texts.firstOrNull()?.let { SearchText.display(it.third) }.orEmpty()
    val titleDirection: FieldDirection = texts.firstOrNull()?.second ?: FieldDirection.Auto

    /** The next text: the meaning, the back. A gender is skipped: it is a single letter and the cards show it. */
    private val second = texts.drop(1).firstOrNull { it.first != "Gender" }
    val subtitle: String = second?.let { SearchText.display(it.third) }.orEmpty()
    val subtitleDirection: FieldDirection = second?.second ?: FieldDirection.Auto

    /** False if the type has picture fields and none of them is filled in; true otherwise. */
    val hasPicture: Boolean = type.fields.filter { it.kind == FieldKind.Image }.let { images ->
        images.isEmpty() || images.any { note.fields[it.name].orEmpty().isNotBlank() }
    }

    internal val searchText: String = SearchText.normalize(texts.joinToString(" ") { SearchText.plain(it.third) })

    val flag: CardFlag? get() = cards.firstNotNullOfOrNull { CardFlag.of(it.flag) }
    val suspendedCards: Int get() = cards.count { it.suspended }
    val deckId: Long? get() = cards.firstOrNull()?.deckId

    fun status(calendar: StudyCalendar, now: Instant): NoteStatus {
        val active = cards.filterNot { it.suspended }
        if (active.isEmpty()) return NoteStatus.Suspended
        val next = active.filter { it.state != CardState.New }.minOfOrNull { it.due } ?: return NoteStatus.New
        val days = ChronoUnit.DAYS.between(calendar.studyDate(now), calendar.studyDate(next)).toInt()
        return NoteStatus.Due(days.coerceAtLeast(0))
    }
}

/** Searching, filtering and sorting the notes. */
object BrowseSearch {
    fun apply(
        notes: List<BrowseNote>,
        filter: BrowseFilter,
        sort: BrowseSort,
        decks: List<DeckEntity>,
        todayStart: Instant,
        collator: Collator = Collator.getInstance(Locale.ROOT),
    ): List<BrowseNote> {
        val words = SearchText.normalize(filter.text).split(' ').filter { it.isNotEmpty() }
        val deckIds = filter.deckId?.let { id ->
            val deck = decks.firstOrNull { it.id == id }
            decks.filter { it.id == id || (deck != null && it.name.startsWith(deck.name + "::")) }.map { it.id }.toSet()
        }
        val cardFilter = deckIds != null || filter.state != null || filter.flag != null
        val found = notes.filter { note ->
            words.all { it in note.searchText } &&
                (filter.tag == null || filter.tag in note.tags) &&
                (!filter.addedToday || note.note.createdAt >= todayStart) &&
                (!filter.noPicture || !note.hasPicture) &&
                (!cardFilter || note.cards.any { card -> card.matches(deckIds, filter.state, filter.flag) })
        }
        return when (sort) {
            BrowseSort.Newest -> found.sortedWith(compareByDescending<BrowseNote> { it.note.createdAt }.thenByDescending { it.id })
            BrowseSort.Oldest -> found.sortedWith(compareBy<BrowseNote> { it.note.createdAt }.thenBy { it.id })
            BrowseSort.Changed -> found.sortedWith(compareByDescending<BrowseNote> { it.note.updatedAt }.thenByDescending { it.id })
            BrowseSort.Alphabetical -> found.sortedWith(compareBy<BrowseNote, String>(collator) { it.title }.thenBy { it.id })
            // Cards I have started, by when they are due; then new cards in the order they will come; then suspended notes.
            BrowseSort.Due -> found.sortedWith(compareBy<BrowseNote>({ dueGroup(it) }, { dueTime(it) }, { it.id }))
        }
    }

    private fun CardEntity.matches(deckIds: Set<Long>?, state: StateFilter?, flag: FlagFilter?): Boolean =
        (deckIds == null || deckId in deckIds) &&
            (flag == null || (if (flag is FlagFilter.Only) this.flag == flag.flag.number else this.flag != 0)) &&
            when (state) {
                null -> true
                StateFilter.New -> !suspended && this.state == CardState.New
                StateFilter.Learning -> !suspended && (this.state == CardState.Learning || this.state == CardState.Relearning)
                StateFilter.Review -> !suspended && this.state == CardState.Review
                StateFilter.Suspended -> suspended
            }

    private fun active(note: BrowseNote) = note.cards.filterNot { it.suspended }
    private fun dueGroup(note: BrowseNote): Int = active(note).let { cards ->
        when {
            cards.isEmpty() -> 2
            cards.any { it.state != CardState.New } -> 0
            else -> 1
        }
    }
    private fun dueTime(note: BrowseNote): Instant = active(note).let { cards ->
        (cards.filter { it.state != CardState.New }.ifEmpty { cards }).minOfOrNull { it.due } ?: Instant.MAX
    }
}

/** Field content as text: for showing in a list, and for searching. */
object SearchText {
    private val Sound = Regex("""\[sound:[^\]]*\]""")

    /** What a list shows: plain text, with the words of a gap in brackets ("Je [suis] étudiant."). */
    fun display(html: String): String =
        HtmlSanitizer.plainText(TemplateRenderer.ClozeDeletion.replace(Sound.replace(html, "")) { "[" + it.groupValues[2] + "]" })

    /** Plain text with the words of a gap as they are. */
    fun plain(html: String): String =
        HtmlSanitizer.plainText(TemplateRenderer.ClozeDeletion.replace(Sound.replace(html, "")) { it.groupValues[2] })

    /**
     * A form in which small differences don't matter: no accents ("etre" finds "être"), lower case,
     * the same apostrophe, œ as oe, and Persian written with Arabic letters (ي, ك) or without the
     * zero-width non-joiner ("میروم" finds "می‌روم").
     */
    fun normalize(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .lowercase(Locale.ROOT)
            .replace('’', '\'').replace('ʼ', '\'')
            .replace("œ", "oe").replace("æ", "ae")
            .replace('ي', 'ی').replace('ى', 'ی').replace('ك', 'ک')
            .replace("‌", "")
            .replace(Regex("[\\s  ]+"), " ")
            .trim()
}
