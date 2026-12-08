package io.github.hamidbahreini.remember.ui.screens.ai

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Settings → AI → Usage connected to its data. */
@Composable
fun AiUsageDestination(onBack: () -> Unit, viewModel: AiUsageViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    AiUsageScreen(state = state, onBack = onBack)
}
