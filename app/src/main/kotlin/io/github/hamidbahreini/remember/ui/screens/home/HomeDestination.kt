package io.github.hamidbahreini.remember.ui.screens.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hamidbahreini.remember.data.repositories.DeckDeletion
import java.time.LocalDate
import kotlinx.coroutines.launch

/** The dialog that is open on the Home screen, if any. */
private sealed interface HomeDialog {
    data class Create(val parent: DeckRow?) : HomeDialog
    data class Rename(val deck: DeckRow) : HomeDialog
    data class Delete(val deck: DeckRow, val contents: DeckDeletion) : HomeDialog
    data object ExamDate : HomeDialog
}

/** The Home screen connected to its data. */
@Composable
fun HomeDestination(
    versionName: String,
    onOpenDeckOptions: (deckId: Long) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenBackup: (reconnect: Boolean) -> Unit,
    /** Home's offer on a new installation: restore from Drive (true) or from a file (false). */
    onRestore: (fromDrive: Boolean) -> Unit,
    onOpenNoteTypes: () -> Unit,
    onOpenStats: () -> Unit,
    onOpenAskAi: () -> Unit,
    onAddNote: (deckId: Long) -> Unit,
    onAddCardsFromText: (deckId: Long) -> Unit,
    onBrowse: (deckId: Long?) -> Unit,
    onOpenDeck: (deckId: Long, hasIntro: Boolean) -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var dialog by remember { mutableStateOf<HomeDialog?>(null) }

    // Coming back to the app on another day must show that day's cards.
    LifecycleResumeEffect(viewModel) {
        viewModel.refresh()
        onPauseOrDispose { }
    }

    HomeScreen(
        state = state,
        versionName = versionName,
        onOpenSettings = onOpenSettings,
        onOpenBackup = { onOpenBackup(false) },
        onBackupAlert = onOpenBackup,
        onOpenNoteTypes = onOpenNoteTypes,
        onOpenStats = onOpenStats,
        onOpenAskAi = onOpenAskAi,
        onOpenDeck = { onOpenDeck(it.id, it.hasIntro) },
        onNewDeck = { dialog = HomeDialog.Create(parent = null) },
        onAddSubDeck = { dialog = HomeDialog.Create(parent = it) },
        onAddNote = { onAddNote(it.id) },
        onAddCardsFromText = { onAddCardsFromText(it.id) },
        onBrowse = { onBrowse(it?.id) },
        onRename = { dialog = HomeDialog.Rename(it) },
        onOptions = { onOpenDeckOptions(it.id) },
        onDelete = { deck -> scope.launch { dialog = HomeDialog.Delete(deck, viewModel.deletionPreview(deck.id)) } },
        onExamDate = { dialog = HomeDialog.ExamDate },
        onRestore = onRestore,
        onDismissRestoreOffer = viewModel::dismissRestoreOffer,
    )

    when (val open = dialog) {
        null -> Unit
        is HomeDialog.Create -> CreateDeckDialog(
            parent = open.parent,
            presets = state.presets,
            onCreate = { name, deckLanguage, presetId -> viewModel.createDeck(name, open.parent?.name, deckLanguage, presetId) },
            onDismiss = { dialog = null },
        )
        is HomeDialog.Rename -> RenameDeckDialog(
            deck = open.deck,
            onRename = { viewModel.renameDeck(open.deck, it) },
            onDismiss = { dialog = null },
        )
        HomeDialog.ExamDate -> ExamDateDialog(
            current = state.exam?.date,
            today = LocalDate.now(),
            onPick = {
                dialog = null
                viewModel.setExamDate(it)
            },
            onDismiss = { dialog = null },
        )
        is HomeDialog.Delete -> DeleteDeckDialog(
            deck = open.deck,
            contents = open.contents,
            onDelete = {
                dialog = null
                scope.launch { viewModel.deleteDeck(open.deck.id) }
            },
            onDismiss = { dialog = null },
        )
    }
}
