package io.github.hamidbahreini.remember.ui.screens.ai

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hamidbahreini.remember.R

/** Ask AI's chat connected to its data. */
@Composable
fun AskAiChatDestination(onBack: () -> Unit, onOpenAiSettings: () -> Unit, viewModel: AskAiChatViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val clipLabel = stringResource(R.string.ask_ai)
    AskAiChatScreen(
        state = state,
        actions = viewModel,
        onBack = onBack,
        onOpenAiSettings = onOpenAiSettings,
        onCopy = { text ->
            context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(clipLabel, text))
        },
    )
}
