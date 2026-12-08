package io.github.hamidbahreini.remember.ui.screens.ai

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Settings → AI connected to its data. */
@Composable
fun AiSettingsDestination(onBack: () -> Unit, onOpenUsage: () -> Unit, viewModel: AiSettingsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    AiSettingsScreen(state = state, actions = viewModel, onBack = onBack, onOpenUsage = onOpenUsage)
}
