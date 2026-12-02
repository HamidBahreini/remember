package io.github.hamidbahreini.remember.ui.screens.browse

import android.text.BidiFormatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.hamidbahreini.remember.ui.components.embedded
import io.github.hamidbahreini.remember.R
import io.github.hamidbahreini.remember.data.entities.CardFlag
import io.github.hamidbahreini.remember.data.entities.FieldDirection
import io.github.hamidbahreini.remember.ui.components.FlagDot
import io.github.hamidbahreini.remember.ui.components.color
import io.github.hamidbahreini.remember.ui.components.inOwnDirection
import io.github.hamidbahreini.remember.ui.components.label
import io.github.hamidbahreini.remember.ui.components.localizedNumber

/** What Browse can do; the view model does it. Every action does nothing by default (for previews and tests). */
interface BrowseActions {
    fun search(text: String) {}
    fun filterDeck(deckId: Long?) {}
    fun filterTag(tag: String?) {}
    fun filterState(state: StateFilter?) {}
    fun filterFlag(flag: FlagFilter?) {}
    fun filterAddedToday(on: Boolean) {}
    fun filterNoPicture(on: Boolean) {}
    fun clearFilters() {}
    fun sortBy(sort: BrowseSort) {}
    fun toggle(noteId: Long) {}
    fun selectAll() {}
    fun clearSelection() {}
    fun move(deckId: Long) {}
    fun addTags(text: String) {}
    fun removeTags(tags: Collection<String>) {}
    fun setSuspended(suspended: Boolean) {}
    fun setFlag(flag: CardFlag?) {}
    fun delete() {}
    fun undoDelete() {}
    fun messageShown() {}
}

/** The dialog that is open on the Browse screen, if any. */
enum class BrowseDialog { Move, AddTags, RemoveTags, Flag, Delete }

private val StateFilter.label: Int
    get() = when (this) {
        StateFilter.New -> R.string.browse_state_new
        StateFilter.Learning -> R.string.browse_state_learning
        StateFilter.Review -> R.string.browse_state_review
        StateFilter.Suspended -> R.string.browse_state_suspended
    }

private val BrowseSort.label: Int
    get() = when (this) {
        BrowseSort.Newest -> R.string.browse_sort_newest
        BrowseSort.Oldest -> R.string.browse_sort_oldest
        BrowseSort.Alphabetical -> R.string.browse_sort_az
        BrowseSort.Due -> R.string.browse_sort_due
        BrowseSort.Changed -> R.string.browse_sort_changed
    }

/**
 * Browse: all my notes, with search, filters and an order. Tapping a note opens it in the editor;
 * a long press starts selecting notes, which can then be moved, tagged, set aside, flagged or deleted.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowseScreen(
    state: BrowseUiState,
    actions: BrowseActions,
    onOpenNote: (Long) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    initialDialog: BrowseDialog? = null,
) {
    var dialog by remember { mutableStateOf(initialDialog) }
    var query by rememberSaveable { mutableStateOf(state.filter.text) }
    BackHandler(enabled = state.selecting) { actions.clearSelection() }

    // A new search, filter or order starts at the top of the list (a list keeps its first line otherwise).
    // Coming back from the editor keeps the place: the last list is remembered with the screen.
    val list = rememberLazyListState()
    val listKey = "${state.filter}|${state.sort}"
    var shownList by rememberSaveable { mutableStateOf(listKey) }
    LaunchedEffect(listKey) {
        if (listKey != shownList) {
            shownList = listKey
            list.scrollToItem(0)
        }
    }

    val snackbar = remember { SnackbarHostState() }
    val message = state.message?.let { messageText(it) }
    val undo = stringResource(R.string.browse_undo)
    LaunchedEffect(state.message) {
        val shown = state.message ?: return@LaunchedEffect
        if (shown is BrowseMessage.Deleted) {
            // Without backups yet (Phase 2), "Undo" is the way back from a mistake: it stays until I close it,
            // undo, change something else or leave Browse.
            val result = snackbar.showSnackbar(message!!, actionLabel = undo, withDismissAction = true, duration = SnackbarDuration.Indefinite)
            if (result == SnackbarResult.ActionPerformed) actions.undoDelete() else actions.messageShown()
        } else {
            snackbar.showSnackbar(message!!)
            actions.messageShown()
        }
    }

    Scaffold(
        modifier = modifier,
        contentWindowInsets = ScaffoldDefaults.contentWindowInsets.union(WindowInsets.ime),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            if (state.selecting) {
                SelectionBar(state, actions, onOpenDialog = { dialog = it })
            } else {
                TopAppBar(
                    title = { Text(stringResource(R.string.browse_title)) },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                        }
                    },
                    actions = { SortMenu(state.sort, actions::sortBy) },
                )
            }
        },
    ) { innerPadding ->
        Column(Modifier.fillMaxSize().padding(innerPadding)) {
            SearchField(query, onChange = { query = it; actions.search(it) })
            FilterChips(state, actions)
            CountLine(state, actions)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            when {
                state.loading -> Unit
                state.totalNotes == 0 -> EmptyText(stringResource(R.string.browse_empty))
                state.rows.isEmpty() -> EmptyText(stringResource(R.string.browse_no_match))
                else -> LazyColumn(Modifier.fillMaxSize(), state = list) {
                    items(state.rows, key = { it.id }) { row ->
                        NoteLine(
                            row = row,
                            selecting = state.selecting,
                            selected = row.id in state.selected,
                            onClick = { if (state.selecting) actions.toggle(row.id) else onOpenNote(row.id) },
                            onLongClick = { actions.toggle(row.id) },
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
        }
    }

    val close = { dialog = null }
    when (dialog) {
        null -> Unit
        BrowseDialog.Move -> MoveDialog(state, onMove = { close(); actions.move(it) }, onDismiss = close)
        BrowseDialog.AddTags -> AddTagsDialog(onAdd = { close(); actions.addTags(it) }, onDismiss = close)
        BrowseDialog.RemoveTags -> RemoveTagsDialog(state.selectionTags, onRemove = { close(); actions.removeTags(it) }, onDismiss = close)
        BrowseDialog.Flag -> FlagDialog(onPick = { close(); actions.setFlag(it) }, onDismiss = close)
        BrowseDialog.Delete -> DeleteDialog(state, onDelete = { close(); actions.delete() }, onDismiss = close)
    }
}

@Composable
private fun messageText(message: BrowseMessage): String {
    val count = localizedNumber(message.notes)
    return when (message) {
        is BrowseMessage.Moved -> pluralStringResource(R.plurals.browse_moved, message.notes, count, embedded(message.deck))
        is BrowseMessage.TagsChanged -> pluralStringResource(R.plurals.browse_tags_changed, message.notes, count)
        is BrowseMessage.Suspended -> pluralStringResource(if (message.suspended) R.plurals.browse_suspended else R.plurals.browse_unsuspended, message.notes, count)
        is BrowseMessage.FlagChanged -> pluralStringResource(R.plurals.browse_flag_changed, message.notes, count)
        is BrowseMessage.Deleted -> pluralStringResource(R.plurals.browse_deleted, message.notes, count)
        is BrowseMessage.Restored -> pluralStringResource(R.plurals.browse_restored, message.notes, count)
    }
}

/** The top bar while notes are selected: how many, delete, and the other changes in a menu. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectionBar(state: BrowseUiState, actions: BrowseActions, onOpenDialog: (BrowseDialog) -> Unit) {
    var menuOpen by remember { mutableStateOf(false) }
    TopAppBar(
        title = { Text(pluralStringResource(R.plurals.browse_selected, state.selected.size, localizedNumber(state.selected.size))) },
        navigationIcon = {
            IconButton(onClick = actions::clearSelection) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.browse_end_selection))
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        actions = {
            IconButton(onClick = { onOpenDialog(BrowseDialog.Delete) }) {
                Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.action_delete))
            }
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.more_options))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    @Composable
                    fun item(label: Int, action: () -> Unit) = DropdownMenuItem(
                        text = { Text(stringResource(label)) },
                        onClick = {
                            menuOpen = false
                            action()
                        },
                    )
                    if (state.selected.size < state.rows.size) item(R.string.browse_select_all, actions::selectAll)
                    item(R.string.browse_move) { onOpenDialog(BrowseDialog.Move) }
                    item(R.string.browse_add_tags) { onOpenDialog(BrowseDialog.AddTags) }
                    item(R.string.browse_remove_tags) { onOpenDialog(BrowseDialog.RemoveTags) }
                    if (state.selectionSuspended) {
                        item(R.string.browse_unsuspend) { actions.setSuspended(false) }
                    } else {
                        item(R.string.browse_suspend) { actions.setSuspended(true) }
                    }
                    item(R.string.browse_flag) { onOpenDialog(BrowseDialog.Flag) }
                }
            }
        },
    )
}

@Composable
private fun SortMenu(sort: BrowseSort, onSort: (BrowseSort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.more_options))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Text(
                text = stringResource(R.string.browse_sort),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            )
            for (choice in BrowseSort.entries) {
                DropdownMenuItem(
                    text = { Text(stringResource(choice.label)) },
                    leadingIcon = { if (choice == sort) Icon(Icons.Filled.Check, contentDescription = null) else Spacer(Modifier.width(24.dp)) },
                    onClick = {
                        open = false
                        onSort(choice)
                    },
                )
            }
        }
    }
}

@Composable
private fun SearchField(query: String, onChange: (String) -> Unit) {
    val keyboard = LocalSoftwareKeyboardController.current
    OutlinedTextField(
        value = query,
        onValueChange = onChange,
        placeholder = { Text(stringResource(R.string.browse_search)) },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        trailingIcon = if (query.isNotEmpty()) {
            {
                IconButton(onClick = { onChange("") }) {
                    Icon(Icons.Filled.Clear, contentDescription = stringResource(R.string.browse_search_clear))
                }
            }
        } else {
            null
        },
        singleLine = true,
        // French, English or Persian: the text keeps its own direction.
        textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Content),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp),
    )
}

/** Deck, tag, state and flag open a list to choose from; "Added today" and "No picture" switch on and off. */
@Composable
private fun FilterChips(state: BrowseUiState, actions: BrowseActions) {
    val filter = state.filter
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ChoiceChip(
            label = state.deckTitle(filter.deckId) ?: stringResource(R.string.browse_filter_deck),
            active = filter.deckId != null,
            choices = state.decks.map { it.title to { actions.filterDeck(it.id) } },
            onShowAll = { actions.filterDeck(null) },
            ownDirection = true,
        )
        if (state.tags.isNotEmpty() || filter.tag != null) {
            ChoiceChip(
                label = filter.tag ?: stringResource(R.string.browse_filter_tag),
                active = filter.tag != null,
                choices = state.tags.map { tag -> tag to { actions.filterTag(tag) } },
                onShowAll = { actions.filterTag(null) },
                ownDirection = true,
            )
        }
        ChoiceChip(
            label = stringResource(filter.state?.label ?: R.string.browse_filter_state),
            active = filter.state != null,
            choices = StateFilter.entries.map { choice -> stringResource(choice.label) to { actions.filterState(choice) } },
            onShowAll = { actions.filterState(null) },
        )
        val flag = filter.flag
        ChoiceChip(
            label = when (flag) {
                null -> stringResource(R.string.browse_filter_flag)
                FlagFilter.Any -> stringResource(R.string.browse_filter_any_flag)
                is FlagFilter.Only -> stringResource(flag.flag.label)
            },
            active = flag != null,
            dot = (flag as? FlagFilter.Only)?.flag?.color,
            choices = listOf(stringResource(R.string.browse_filter_any_flag) to { actions.filterFlag(FlagFilter.Any) }) +
                CardFlag.entries.map { choice -> stringResource(choice.label) to { actions.filterFlag(FlagFilter.Only(choice)) } },
            onShowAll = { actions.filterFlag(null) },
        )
        FilterChip(
            selected = filter.addedToday,
            onClick = { actions.filterAddedToday(!filter.addedToday) },
            label = { Text(stringResource(R.string.browse_filter_added_today)) },
            leadingIcon = if (filter.addedToday) { { Icon(Icons.Filled.Check, contentDescription = null, Modifier.size(18.dp)) } } else null,
        )
        FilterChip(
            selected = filter.noPicture,
            onClick = { actions.filterNoPicture(!filter.noPicture) },
            label = { Text(stringResource(R.string.browse_filter_no_picture)) },
            leadingIcon = if (filter.noPicture) { { Icon(Icons.Filled.Check, contentDescription = null, Modifier.size(18.dp)) } } else null,
        )
    }
}

@Composable
private fun ChoiceChip(
    label: String,
    active: Boolean,
    choices: List<Pair<String, () -> Unit>>,
    onShowAll: () -> Unit,
    ownDirection: Boolean = false,
    dot: Color? = null,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = active,
            onClick = { open = true },
            label = {
                Text(
                    text = label,
                    style = if (ownDirection) LocalTextStyle.current.inOwnDirection else LocalTextStyle.current,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 200.dp),
                )
            },
            leadingIcon = dot?.let { { FlagDot(it) } },
            trailingIcon = { Icon(Icons.Filled.ArrowDropDown, contentDescription = null, Modifier.size(18.dp)) },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.browse_filter_show_all)) },
                onClick = {
                    open = false
                    onShowAll()
                },
            )
            HorizontalDivider()
            for ((text, pick) in choices) {
                DropdownMenuItem(
                    text = { Text(text, style = if (ownDirection) LocalTextStyle.current.inOwnDirection else LocalTextStyle.current) },
                    onClick = {
                        open = false
                        pick()
                    },
                )
            }
        }
    }
}

@Composable
private fun CountLine(state: BrowseUiState, actions: BrowseActions) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp).heightIn(min = 40.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val shown = state.rows.size
        Text(
            text = if (state.loading) "" else if (shown == state.totalNotes) {
                pluralStringResource(R.plurals.browse_count, shown, localizedNumber(shown))
            } else {
                pluralStringResource(R.plurals.browse_count_of, state.totalNotes, localizedNumber(shown), localizedNumber(state.totalNotes))
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        if (state.filter.hasFilters) {
            TextButton(onClick = actions::clearFilters) { Text(stringResource(R.string.browse_clear_filters)) }
        }
    }
}

@Composable
private fun EmptyText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(32.dp),
    )
}

/** One note: its first text, its meaning, and where it is (deck, when it is due, set aside, flag). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NoteLine(row: BrowseRow, selecting: Boolean, selected: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(start = if (selecting) 4.dp else 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selecting) Checkbox(checked = selected, onCheckedChange = { onClick() })
        Column(Modifier.weight(1f)) {
            Text(
                text = row.title,
                style = fieldStyle(MaterialTheme.typography.bodyLarge, row.titleDirection),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
            if (row.subtitle.isNotEmpty()) {
                Text(
                    text = row.subtitle,
                    style = fieldStyle(MaterialTheme.typography.bodyMedium, row.subtitleDirection),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            // The line reads in the interface's direction; the deck name, often French, is wrapped as a piece of
            // its own direction inside it, so that "موعد: ۱۲ روز دیگر" after it isn't turned around.
            val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
            Text(
                text = listOfNotNull(
                    row.deck.takeIf { it.isNotEmpty() }?.let { BidiFormatter.getInstance(rtl).unicodeWrap(it) },
                    statusText(row.status),
                    row.suspendedCards.takeIf { it in 1 until row.cards }?.let {
                        pluralStringResource(R.plurals.browse_status_some_suspended, it, localizedNumber(it))
                    },
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall.copy(textDirection = if (rtl) TextDirection.Rtl else TextDirection.Ltr),
                color = MaterialTheme.colorScheme.outline,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        row.flag?.let { flag ->
            val description = stringResource(R.string.browse_flag_description, stringResource(flag.label))
            FlagDot(flag.color, Modifier.padding(start = 12.dp).semantics { contentDescription = description })
        }
    }
}

/**
 * A field's text keeps its own direction (French left to right, Persian right to left), but always starts
 * on the side where the list starts, so that the lines stay aligned in both interfaces.
 */
@Composable
private fun fieldStyle(base: TextStyle, direction: FieldDirection): TextStyle = base.copy(
    textDirection = when (direction) {
        FieldDirection.Ltr -> TextDirection.Ltr
        FieldDirection.Rtl -> TextDirection.Rtl
        FieldDirection.Auto -> TextDirection.Content
    },
    textAlign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) TextAlign.Right else TextAlign.Left,
)

@Composable
private fun statusText(status: NoteStatus): String = when (status) {
    NoteStatus.New -> stringResource(R.string.browse_status_new)
    NoteStatus.Suspended -> stringResource(R.string.browse_status_suspended)
    is NoteStatus.Due -> when (status.days) {
        0 -> stringResource(R.string.browse_status_due_today)
        1 -> stringResource(R.string.browse_status_due_tomorrow)
        else -> pluralStringResource(R.plurals.browse_status_due_in, status.days, localizedNumber(status.days))
    }
}

@Composable
private fun MoveDialog(state: BrowseUiState, onMove: (Long) -> Unit, onDismiss: () -> Unit) {
    var choice by remember { mutableStateOf<Long?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.browse_move_title)) },
        text = {
            LazyColumn {
                items(state.decks, key = { it.id }) { deck ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { choice = deck.id }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = choice == deck.id, onClick = { choice = deck.id })
                        Text(deck.title, style = MaterialTheme.typography.bodyLarge.inOwnDirection)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { choice?.let(onMove) }, enabled = choice != null) { Text(stringResource(R.string.browse_move_confirm)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun AddTagsDialog(onAdd: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.browse_add_tags_title)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text(stringResource(R.string.editor_tags)) },
                supportingText = { Text(stringResource(R.string.editor_tags_help)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
                textStyle = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
            )
        },
        confirmButton = {
            TextButton(onClick = { onAdd(text) }, enabled = text.isNotBlank()) { Text(stringResource(R.string.browse_add_tags_confirm)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun RemoveTagsDialog(tags: List<String>, onRemove: (List<String>) -> Unit, onDismiss: () -> Unit) {
    var chosen by remember { mutableStateOf(emptySet<String>()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.browse_remove_tags_title)) },
        text = {
            if (tags.isEmpty()) {
                Text(stringResource(R.string.browse_remove_tags_none))
            } else {
                LazyColumn {
                    items(tags, key = { it }) { tag ->
                        val toggle = { chosen = if (tag in chosen) chosen - tag else chosen + tag }
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable(onClick = toggle),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = tag in chosen, onCheckedChange = { toggle() })
                            Text(tag, style = MaterialTheme.typography.bodyLarge.inOwnDirection)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onRemove(chosen.toList()) }, enabled = chosen.isNotEmpty()) { Text(stringResource(R.string.browse_remove_tags_confirm)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun FlagDialog(onPick: (CardFlag?) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.browse_flag_title)) },
        text = {
            Column {
                for (flag in CardFlag.entries + listOf(null)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { onPick(flag) }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (flag != null) FlagDot(flag.color) else Box(Modifier.size(12.dp))
                        Text(
                            text = stringResource(flag?.label ?: R.string.browse_flag_none),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(start = 16.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun DeleteDialog(state: BrowseUiState, onDelete: () -> Unit, onDismiss: () -> Unit) {
    val notes = state.selected.size
    val cards = state.rows.filter { it.id in state.selected }.sumOf { it.cards }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(pluralStringResource(R.plurals.browse_delete_title, notes, localizedNumber(notes))) },
        text = { Text(pluralStringResource(R.plurals.browse_delete_body, cards, localizedNumber(cards))) },
        confirmButton = {
            TextButton(onClick = onDelete) { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
