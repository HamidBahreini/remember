package io.github.hamidbahreini.remember.ui.screens.browse

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.hamidbahreini.remember.data.entities.CardFlag
import io.github.hamidbahreini.remember.data.entities.FieldDirection
import io.github.hamidbahreini.remember.data.repositories.BrowseData
import io.github.hamidbahreini.remember.data.repositories.BrowseRepository
import io.github.hamidbahreini.remember.data.repositories.DeletedNotes
import io.github.hamidbahreini.remember.data.repositories.StudyCalendarProvider
import io.github.hamidbahreini.remember.settings.AppSettings
import io.github.hamidbahreini.remember.ui.screens.editor.DeckChoice
import java.text.Collator
import java.time.Clock
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One line of the list: a note. */
data class BrowseRow(
    val id: Long,
    val title: String,
    val titleDirection: FieldDirection,
    val subtitle: String,
    val subtitleDirection: FieldDirection,
    /** The deck's own name, without its parents ("01 être & avoir (présent)"). */
    val deck: String,
    val status: NoteStatus,
    val cards: Int,
    val suspendedCards: Int,
    val flag: CardFlag?,
    val tags: List<String>,
)

/** What the message at the bottom of the screen says after a change to the selected notes. */
sealed interface BrowseMessage {
    val notes: Int

    data class Moved(override val notes: Int, val deck: String) : BrowseMessage
    data class TagsChanged(override val notes: Int) : BrowseMessage
    data class Suspended(override val notes: Int, val suspended: Boolean) : BrowseMessage
    data class FlagChanged(override val notes: Int) : BrowseMessage

    /** Comes with an "Undo" button. */
    data class Deleted(override val notes: Int) : BrowseMessage
    data class Restored(override val notes: Int) : BrowseMessage
}

/**
 * @property rows the notes that match the search and the filters, in the chosen order
 * @property totalNotes all my notes
 * @property tags every tag in use, for the tag filter
 * @property selected the notes picked for a change (long press); while it isn't empty, the screen is in selection mode
 */
data class BrowseUiState(
    val loading: Boolean = true,
    val rows: List<BrowseRow> = emptyList(),
    val totalNotes: Int = 0,
    val filter: BrowseFilter = BrowseFilter(),
    val sort: BrowseSort = BrowseSort.Newest,
    val decks: List<DeckChoice> = emptyList(),
    val tags: List<String> = emptyList(),
    val selected: Set<Long> = emptySet(),
    val message: BrowseMessage? = null,
) {
    val selecting: Boolean get() = selected.isNotEmpty()
    private val selectedRows: List<BrowseRow> get() = rows.filter { it.id in selected }

    /** "Suspend" turns into "Unsuspend" when every card of the selected notes is suspended already. */
    val selectionSuspended: Boolean get() = selectedRows.let { rows -> rows.isNotEmpty() && rows.all { it.suspendedCards == it.cards } }

    /** The tags the selected notes have, for "Remove tags". */
    val selectionTags: List<String> get() = selectedRows.flatMap { it.tags }.distinct().sorted()

    fun deckTitle(deckId: Long?): String? = decks.firstOrNull { it.id == deckId }?.title
}

/** Browse (SPEC §5.4): search, filter and sort my notes, and change many at once. */
@HiltViewModel
class BrowseViewModel @Inject constructor(
    private val browse: BrowseRepository,
    private val settings: AppSettings,
    private val calendars: StudyCalendarProvider,
    private val clock: Clock,
    savedStateHandle: SavedStateHandle,
) : ViewModel(), BrowseActions {
    // Opened from a deck's menu, the list starts with that deck as a filter.
    private val filter = MutableStateFlow(BrowseFilter(deckId = savedStateHandle.get<Long>("deckId")?.takeIf { it > 0 }))
    private val selected = MutableStateFlow<Set<Long>>(emptySet())
    private val message = MutableStateFlow<BrowseMessage?>(null)
    private var deleted: DeletedNotes? = null

    /** The notes are prepared once per change in the database, not again for every letter I type. */
    private val notes = browse.observe().map { data -> data to prepare(data) }

    val state: StateFlow<BrowseUiState> =
        combine(notes, filter, settings.browseSort, selected, message) { (data, all), filter, sortKey, selected, message ->
            val sort = BrowseSort.of(sortKey)
            val now = clock.instant()
            val calendar = calendars.calendar()
            val collator = Collator.getInstance(Locale.ROOT)
            val deckNames = data.decks.associate { it.id to it.name.substringAfterLast("::") }
            val rows = BrowseSearch.apply(all, filter, sort, data.decks, calendar.dayStart(now), collator).map { note ->
                BrowseRow(
                    id = note.id,
                    title = note.title,
                    titleDirection = note.titleDirection,
                    subtitle = note.subtitle,
                    subtitleDirection = note.subtitleDirection,
                    deck = deckNames[note.deckId].orEmpty(),
                    status = note.status(calendar, now),
                    cards = note.cards.size,
                    suspendedCards = note.suspendedCards,
                    flag = note.flag,
                    tags = note.tags,
                )
            }
            BrowseUiState(
                loading = false,
                rows = rows,
                totalNotes = all.size,
                filter = filter,
                sort = sort,
                decks = data.decks.map { DeckChoice(it.id, it.name.replace("::", " › "), it.language) },
                tags = all.flatMap { it.tags }.distinct().sortedWith(collator),
                // Only notes that are still listed stay selected (a filter or a change can hide some).
                selected = selected.intersect(rows.map { it.id }.toSet()),
                message = message,
            )
        }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BrowseUiState())

    private fun prepare(data: BrowseData): List<BrowseNote> {
        val types = data.noteTypes.associateBy { it.id }
        val cardsByNote = data.cards.groupBy { it.noteId }
        return data.notes.mapNotNull { note ->
            types[note.noteTypeId]?.let { BrowseNote(note, it, cardsByNote[note.id].orEmpty().sortedBy { card -> card.ord }) }
        }
    }

    override fun search(text: String) = filter.update { it.copy(text = text) }
    override fun filterDeck(deckId: Long?) = filter.update { it.copy(deckId = deckId) }
    override fun filterTag(tag: String?) = filter.update { it.copy(tag = tag) }
    override fun filterState(state: StateFilter?) = filter.update { it.copy(state = state) }
    override fun filterFlag(flag: FlagFilter?) = filter.update { it.copy(flag = flag) }
    override fun filterAddedToday(on: Boolean) = filter.update { it.copy(addedToday = on) }
    override fun filterNoPicture(on: Boolean) = filter.update { it.copy(noPicture = on) }
    override fun clearFilters() = filter.update { BrowseFilter(text = it.text) }

    override fun sortBy(sort: BrowseSort) {
        viewModelScope.launch { settings.setBrowseSort(sort.key) }
    }

    /** A long press starts selecting; then a tap adds or removes a note. */
    override fun toggle(noteId: Long) = selected.update { if (noteId in it) it - noteId else it + noteId }
    override fun selectAll() = selected.update { state.value.rows.map { it.id }.toSet() }
    override fun clearSelection() = selected.update { emptySet() }

    override fun move(deckId: Long) = change { ids ->
        browse.moveNotes(ids, deckId)
        BrowseMessage.Moved(ids.size, state.value.deckTitle(deckId).orEmpty())
    }

    /** [text] holds one or more tags, separated by spaces. */
    override fun addTags(text: String) {
        val tags = text.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (tags.isEmpty()) return
        change { ids ->
            browse.addTags(ids, tags)
            BrowseMessage.TagsChanged(ids.size)
        }
    }

    override fun removeTags(tags: Collection<String>) {
        if (tags.isEmpty()) return
        change { ids ->
            browse.removeTags(ids, tags)
            BrowseMessage.TagsChanged(ids.size)
        }
    }

    override fun setSuspended(suspended: Boolean) = change { ids ->
        browse.setSuspended(ids, suspended)
        BrowseMessage.Suspended(ids.size, suspended)
    }

    /** null removes the flag. */
    override fun setFlag(flag: CardFlag?) = change { ids ->
        browse.setFlag(ids, flag?.number ?: 0)
        BrowseMessage.FlagChanged(ids.size)
    }

    /** Deletes the selected notes (the screen asks first). "Undo" brings them back while its message is shown. */
    override fun delete() = change { ids ->
        deleted = browse.deleteNotes(ids)
        BrowseMessage.Deleted(ids.size)
    }

    override fun undoDelete() {
        val notes = deleted ?: return
        deleted = null
        viewModelScope.launch {
            browse.restore(notes)
            message.value = BrowseMessage.Restored(notes.notes.size)
        }
    }

    override fun messageShown() {
        message.value = null
        deleted = null
    }

    private fun change(action: suspend (Set<Long>) -> BrowseMessage) {
        val ids = state.value.selected
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val done = action(ids)
            selected.value = emptySet()
            if (done !is BrowseMessage.Deleted) deleted = null
            message.value = done
        }
    }
}
