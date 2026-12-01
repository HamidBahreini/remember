package io.github.hamidbahreini.remember.ui.screens.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** The Settings screen connected to its data. */
@Composable
fun SettingsDestination(onBack: () -> Unit, viewModel: SettingsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    SettingsScreen(
        state = state,
        onSpeedChange = viewModel::setSpeed,
        onPlaySample = viewModel::playSample,
        onGoalChange = viewModel::setGoal,
        onRemoveUnusedMedia = viewModel::removeUnusedMedia,
        onRemovedShown = viewModel::removedShown,
        onBack = onBack,
    )
}
