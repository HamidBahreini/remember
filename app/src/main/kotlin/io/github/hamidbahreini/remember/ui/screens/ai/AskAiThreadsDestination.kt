package io.github.hamidbahreini.remember.ui.screens.ai

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.hamidbahreini.remember.ai.AskAi
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

@HiltViewModel
class AskAiThreadsViewModel @Inject constructor(askAi: AskAi) : ViewModel() {
    val state: StateFlow<AskAiThreadsUiState> = askAi.threads()
        .map { threads -> AskAiThreadsUiState(loaded = true, threads = threads.map(ThreadLine::of)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AskAiThreadsUiState())
}

/** Ask AI's saved chats connected to their data. */
@Composable
fun AskAiThreadsDestination(onOpen: (Long) -> Unit, onNewChat: () -> Unit, onBack: () -> Unit, viewModel: AskAiThreadsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    AskAiThreadsScreen(state = state, onOpen = onOpen, onNewChat = onNewChat, onBack = onBack)
}
