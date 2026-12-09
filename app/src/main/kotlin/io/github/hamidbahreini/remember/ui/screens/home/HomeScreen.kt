package io.github.hamidbahreini.remember.ui.screens.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.hamidbahreini.remember.R
import io.github.hamidbahreini.remember.data.backup.BackupAlert
import io.github.hamidbahreini.remember.data.repositories.GoalStatus
import io.github.hamidbahreini.remember.ui.screens.stats.goalText
import io.github.hamidbahreini.remember.ui.screens.stats.streakText
import io.github.hamidbahreini.remember.ui.components.Dates
import io.github.hamidbahreini.remember.ui.components.currentLocale
import io.github.hamidbahreini.remember.ui.components.inOwnDirection
import io.github.hamidbahreini.remember.ui.components.localizedNumber
import io.github.hamidbahreini.remember.ui.components.momentText
import java.time.Instant

/** The width of one number column (new, learning, review) in the deck list. */
private val CountColumnWidth = 52.dp

/**
 * The Home screen: my decks with today's cards.
 *
 * Tapping a deck starts studying it (a lesson deck shows its introduction first); the ⋮ button opens its menu.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    state: HomeUiState,
    onOpenSettings: () -> Unit,
    onOpenBackup: () -> Unit,
    onOpenNoteTypes: () -> Unit,
    onOpenStats: () -> Unit,
    versionName: String,
    onOpenDeck: (DeckRow) -> Unit,
    onNewDeck: () -> Unit,
    onAddSubDeck: (DeckRow) -> Unit,
    onAddNote: (DeckRow) -> Unit,
    onRename: (DeckRow) -> Unit,
    onOptions: (DeckRow) -> Unit,
    onDelete: (DeckRow) -> Unit,
    onExamDate: () -> Unit,
    /** All notes (null), or the notes of one deck. */
    onBrowse: (DeckRow?) -> Unit,
    modifier: Modifier = Modifier,
    onOpenAskAi: () -> Unit = {},
    onAddCardsFromText: (DeckRow) -> Unit = {},
    /** The button of a backup alert: "Reconnect" (true) or "Open backups" (false). */
    onBackupAlert: (reconnect: Boolean) -> Unit = {},
    /** The offer on a new installation (no study of mine yet): restore from Drive (true) or from a file (false); or "Not now". */
    onRestore: (fromDrive: Boolean) -> Unit = {},
    onDismissRestoreOffer: () -> Unit = {},
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    IconButton(onClick = { onBrowse(null) }) {
                        Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.home_browse))
                    }
                    AppMenu(onOpenAskAi, onOpenSettings, onOpenBackup, onOpenNoteTypes, onOpenStats, versionName)
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onNewDeck,
                // Material's extended button hides its text from screen readers and expects the icon to
                // carry the name; without it the button had no name at all (found with the UI dump).
                icon = { Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.home_new_deck)) },
                text = { Text(stringResource(R.string.home_new_deck)) },
            )
        },
    ) { innerPadding ->
        val decks = state.decks ?: return@Scaffold // still loading: an empty screen for a moment
        val listState = rememberLazyListState()
        KeepTopCardsInSight(listOfNotNull(state.backupAlert, state.offerRestore.takeIf { it }).size, listState)
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            // Room below the last deck, so the "New deck" button never covers it.
            contentPadding = PaddingValues(bottom = 96.dp),
        ) {
            state.backupAlert?.let { alert -> item(key = "backup-alert") { BackupAlertCard(alert, onBackupAlert) } }
            if (state.offerRestore) item(key = "restore-offer") { RestoreOfferCard(onRestore, onDismissRestoreOffer) }
            item(key = "exam") { ExamCard(state.exam, onExamDate) }
            state.goal?.let { goal -> item(key = "goal") { GoalLine(goal, onOpenStats) } }
            item(key = "header") { DeckListHeader() }
            if (decks.isEmpty()) {
                item(key = "empty") {
                    Text(
                        text = stringResource(R.string.home_no_decks),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            items(decks, key = { it.id }) { deck ->
                DeckLine(deck, onOpenDeck, onAddSubDeck, onAddNote, onAddCardsFromText, onBrowse, onRename, onOptions, onDelete)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}

/**
 * A list keeps its first visible item in place when an item comes above it, so a backup alert that comes while Home
 * is open would land above the screen, unseen. That is the usual case: opening the app lets an upload that waited
 * (Battery Saver, no network) run at once, and it finds the problem a second later (seen on the phone). A list at its
 * top stays at its top, so the alert is seen; a list I scrolled down stays where it is. The same for the offer to
 * restore a backup, which can come while Home is open (the last note deleted).
 */
@Composable
private fun KeepTopCardsInSight(topCards: Int, listState: LazyListState) {
    val before = remember { IntArray(1) } // not state: only this effect reads it
    SideEffect {
        // Runs before the list is measured with the new item, so the list's position is still the one I see.
        if (topCards > before[0] && listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0) {
            listState.requestScrollToItem(0)
        }
        before[0] = topCards
    }
}

/**
 * A backup problem (SPEC §9.1): shown only when I must act (Drive access removed, Drive full) or when it lasted more
 * than 2 days, with the one thing to do.
 */
@Composable
private fun BackupAlertCard(alert: BackupAlert, onAction: (reconnect: Boolean) -> Unit) {
    val title: String
    val body: String
    when (alert) {
        BackupAlert.DriveReconnect -> {
            title = stringResource(R.string.home_backup_reconnect_title)
            body = stringResource(R.string.home_backup_reconnect_body)
        }
        BackupAlert.DriveFull -> {
            title = stringResource(R.string.home_backup_full_title)
            body = stringResource(R.string.home_backup_full_body)
        }
        is BackupAlert.DriveStale -> if (alert.lastUploadAt != null) {
            title = pluralStringResource(R.plurals.home_backup_stale_title, alert.days.toInt(), alert.days.toInt())
            body = stringResource(R.string.home_backup_stale_body, momentText(alert.lastUploadAt))
        } else {
            title = stringResource(R.string.home_backup_never_title)
            body = stringResource(R.string.home_backup_never_body, momentText(alert.connectedAt ?: Instant.EPOCH))
        }
        is BackupAlert.DailyFailing -> {
            title = stringResource(R.string.home_backup_daily_title)
            body = alert.lastSuccessAt?.let { stringResource(R.string.home_backup_daily_body, momentText(it)) } ?: stringResource(R.string.home_backup_daily_never_body)
        }
    }
    val reconnect = alert == BackupAlert.DriveReconnect
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 16.dp, end = 16.dp),
    ) {
        Column(modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onErrorContainer)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
            TextButton(onClick = { onAction(reconnect) }, modifier = Modifier.align(Alignment.End)) {
                Text(stringResource(if (reconnect) R.string.backup_drive_reconnect else R.string.home_backup_open))
            }
        }
    }
}

/**
 * On a new installation (only the built-in lessons, no study of mine): bring my data from another phone (SPEC §9.1). From Google Drive opens the list
 * of backups there (connecting Drive first); from a file opens the system file picker.
 */
@Composable
private fun RestoreOfferCard(onRestore: (fromDrive: Boolean) -> Unit, onDismiss: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 16.dp, end = 16.dp),
    ) {
        Column(modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.home_restore_offer_title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
            Text(stringResource(R.string.home_restore_offer_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
            FlowRow(modifier = Modifier.align(Alignment.End), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.home_restore_offer_not_now)) }
                TextButton(onClick = { onRestore(false) }) { Text(stringResource(R.string.home_restore_offer_file)) }
                TextButton(onClick = { onRestore(true) }) { Text(stringResource(R.string.home_restore_offer_drive)) }
            }
        }
    }
}

/** My streak and where I stand today against my daily goal. Tapping it opens the statistics. */
@Composable
private fun GoalLine(goal: GoalStatus, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(streakText(goal), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        Text(goalText(goal), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
    }
}

/** My exam date as a countdown (SPEC §7.5.7). Tapping it sets, changes or removes the date. */
@Composable
private fun ExamCard(exam: ExamCountdown?, onClick: () -> Unit) {
    val title: String
    val body: String
    when {
        exam == null -> {
            title = stringResource(R.string.exam_set_title)
            body = stringResource(R.string.exam_set_body)
        }
        exam.daysLeft < 0 -> {
            title = stringResource(R.string.exam_passed)
            body = stringResource(R.string.exam_passed_body)
        }
        else -> {
            title = if (exam.daysLeft == 0L) {
                stringResource(R.string.exam_today)
            } else {
                pluralStringResource(R.plurals.exam_days_left, exam.daysLeft.toInt(), exam.daysLeft.toInt())
            }
            // The exam is booked by the Gregorian calendar. In Persian the Jalali date follows in brackets.
            val gregorian = Dates.gregorian(exam.date, currentLocale)
            val date = if (Dates.showsJalali(currentLocale)) {
                stringResource(R.string.exam_date_with_jalali, gregorian, Dates.jalali(exam.date))
            } else {
                gregorian
            }
            body = stringResource(R.string.exam_date_line, date)
        }
    }
    val upcoming = exam != null && exam.daysLeft >= 0
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(
            containerColor = if (upcoming) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = if (upcoming) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
        ),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(title, style = if (upcoming) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium)
            Text(body, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** The colours of the three numbers, the same everywhere in the app. */
object CountColors {
    val new: Color @Composable get() = MaterialTheme.colorScheme.tertiary
    val learning: Color @Composable get() = MaterialTheme.colorScheme.error
    val review: Color @Composable get() = MaterialTheme.colorScheme.primary
}

@Composable
private fun DeckListHeader() {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.home_decks_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f),
        )
        CountLabel(stringResource(R.string.count_new), CountColors.new)
        CountLabel(stringResource(R.string.count_learning), CountColors.learning)
        CountLabel(stringResource(R.string.count_review), CountColors.review)
        Box(Modifier.width(48.dp)) // above the menu buttons
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun CountLabel(text: String, color: Color) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = color,
        textAlign = TextAlign.Center,
        maxLines = 1,
        modifier = Modifier.width(CountColumnWidth),
    )
}

@Composable
private fun DeckLine(
    deck: DeckRow,
    onOpenDeck: (DeckRow) -> Unit,
    onAddSubDeck: (DeckRow) -> Unit,
    onAddNote: (DeckRow) -> Unit,
    onAddCardsFromText: (DeckRow) -> Unit,
    onBrowse: (DeckRow) -> Unit,
    onRename: (DeckRow) -> Unit,
    onOptions: (DeckRow) -> Unit,
    onDelete: (DeckRow) -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpenDeck(deck) }
            .padding(start = 16.dp + 20.dp * deck.depth, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = deck.title,
                style = (if (deck.depth == 0) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge).inOwnDirection,
                // The name keeps its own writing direction, but stays on the side where the list starts.
                textAlign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) TextAlign.Right else TextAlign.Left,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (deck.counts.total == 0) {
                    stringResource(R.string.deck_no_cards)
                } else {
                    pluralStringResource(R.plurals.deck_total_cards, deck.counts.total, deck.counts.total)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        CountNumber(deck.counts.newCards, CountColors.new, stringResource(R.string.count_new))
        CountNumber(deck.counts.learning, CountColors.learning, stringResource(R.string.count_learning))
        CountNumber(deck.counts.reviews, CountColors.review, stringResource(R.string.count_review))
        Box {
            IconButton(onClick = { menuOpen = true }) {
                Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.deck_menu_for, deck.title))
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                @Composable
                fun item(label: Int, action: (DeckRow) -> Unit) = DropdownMenuItem(
                    text = { Text(stringResource(label)) },
                    onClick = {
                        menuOpen = false
                        action(deck)
                    },
                )
                item(R.string.deck_menu_add_note, onAddNote)
                item(R.string.deck_menu_add_from_text, onAddCardsFromText)
                item(R.string.deck_menu_browse, onBrowse)
                item(R.string.deck_menu_options, onOptions)
                item(R.string.deck_menu_add_sub_deck, onAddSubDeck)
                item(R.string.deck_menu_rename, onRename)
                item(R.string.deck_menu_delete, onDelete)
            }
        }
    }
}

/** One of the three numbers of a deck. A zero is shown pale, so the decks with work to do stand out. */
@Composable
private fun CountNumber(count: Int, color: Color, label: String) {
    val number = localizedNumber(count)
    Text(
        text = number,
        style = MaterialTheme.typography.titleMedium,
        color = if (count == 0) MaterialTheme.colorScheme.outline else color,
        textAlign = TextAlign.Center,
        maxLines = 1,
        // A screen reader says "New: 15" instead of a bare number.
        modifier = Modifier.width(CountColumnWidth).clearAndSetSemantics { contentDescription = "$label: $number" },
    )
}

/** The menu in the top bar: Settings, statistics, note types, and the app's version. */
@Composable
private fun AppMenu(
    onOpenAskAi: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenBackup: () -> Unit,
    onOpenNoteTypes: () -> Unit,
    onOpenStats: () -> Unit,
    versionName: String,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.more_options))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.ask_ai)) },
                leadingIcon = { Icon(Icons.Filled.Face, contentDescription = null) },
                onClick = {
                    open = false
                    onOpenAskAi()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.menu_settings)) },
                leadingIcon = { Icon(Icons.Filled.Settings, contentDescription = null) },
                onClick = {
                    open = false
                    onOpenSettings()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.menu_stats)) },
                leadingIcon = { Icon(Icons.Filled.DateRange, contentDescription = null) },
                onClick = {
                    open = false
                    onOpenStats()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.menu_note_types)) },
                leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) },
                onClick = {
                    open = false
                    onOpenNoteTypes()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.menu_backup)) },
                leadingIcon = { Icon(Icons.Filled.Lock, contentDescription = null) },
                onClick = {
                    open = false
                    onOpenBackup()
                },
            )
            HorizontalDivider()
            Text(
                text = stringResource(R.string.home_version, versionName),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }
}
