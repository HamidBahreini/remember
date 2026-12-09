package io.github.hamidbahreini.remember.ui.screens.importcards

import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hamidbahreini.remember.R
import kotlinx.coroutines.launch

/** "Add cards from text" connected to its data, the clipboard and the system file picker. */
@Composable
fun AddCardsDestination(onBack: () -> Unit, viewModel: AddCardsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipLabel = stringResource(R.string.add_cards_title)
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(viewModel::openFile) }
    val clipboard = context.getSystemService(ClipboardManager::class.java)
    AddCardsScreen(
        state = state,
        actions = viewModel,
        onBack = onBack,
        onCopyPrompt = {
            scope.launch { clipboard?.setPrimaryClip(ClipData.newPlainText(clipLabel, viewModel.prompt())) }
        },
        onPaste = {
            val clip = clipboard?.primaryClip
            val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
            viewModel.paste(text)
        },
        // Text files of any kind: chatbots and spreadsheets name them text/plain, text/csv, text/tab-separated-values…
        onOpenFile = { open.launch(arrayOf("text/*", "application/csv", "application/vnd.ms-excel")) },
    )
}
