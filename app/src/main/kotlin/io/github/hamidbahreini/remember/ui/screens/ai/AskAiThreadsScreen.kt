package io.github.hamidbahreini.remember.ui.screens.ai

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.hamidbahreini.remember.R
import io.github.hamidbahreini.remember.data.entities.ChatContext
import io.github.hamidbahreini.remember.data.entities.ChatThreadEntity
import io.github.hamidbahreini.remember.ui.components.momentText
import java.time.Instant

/** One saved chat in the list. */
data class ThreadLine(val id: Long, val title: String, val aboutCard: Boolean, val updatedAt: Instant) {
    companion object {
        fun of(thread: ChatThreadEntity) = ThreadLine(thread.id, thread.title, thread.context == ChatContext.Note, thread.updatedAt)
    }
}

data class AskAiThreadsUiState(val loaded: Boolean = false, val threads: List<ThreadLine> = emptyList())

/** Ask AI's saved chats, the newest first (SPEC §6.4); they can be read without the internet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AskAiThreadsScreen(
    state: AskAiThreadsUiState,
    onOpen: (Long) -> Unit,
    onNewChat: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.ask_ai)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onNewChat,
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text(stringResource(R.string.ask_ai_new_chat)) },
            )
        },
    ) { innerPadding ->
        if (state.loaded && state.threads.isEmpty()) {
            Text(
                stringResource(R.string.ask_ai_threads_empty),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(innerPadding).padding(24.dp),
            )
        }
        LazyColumn(modifier = Modifier.fillMaxSize().padding(innerPadding), contentPadding = PaddingValues(bottom = 88.dp)) {
            items(state.threads, key = { it.id }) { thread ->
                ListItem(
                    headlineContent = {
                        Text(
                            thread.title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
                            textAlign = lineStart(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    },
                    supportingContent = {
                        val kind = stringResource(if (thread.aboutCard) R.string.ask_ai_card_chat else R.string.ask_ai_general)
                        Text("$kind · ${momentText(thread.updatedAt)}")
                    },
                    modifier = Modifier.clickable { onOpen(thread.id) },
                )
            }
        }
    }
}

/**
 * The side where the app's lines start (right in Persian), for a title read in its own direction: a French title in
 * the Persian app reads left to right, but titles of every length line up on the same side.
 */
@Composable
internal fun lineStart(): TextAlign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) TextAlign.Right else TextAlign.Left
