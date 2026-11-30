package io.github.hamidbahreini.remember.ui.screens.deckoptions

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch

/** The deck options screen connected to its data. After a successful save it goes back. */
@Composable
fun DeckOptionsDestination(onBack: () -> Unit, viewModel: DeckOptionsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    DeckOptionsScreen(
        state = state,
        onSelectPreset = viewModel::selectPreset,
        onEdit = viewModel::edit,
        onSave = { scope.launch { if (viewModel.save()) onBack() } },
        onSaveOnlyForThisDeck = { scope.launch { if (viewModel.saveOnlyForThisDeck()) onBack() } },
        onBack = onBack,
    )
}
