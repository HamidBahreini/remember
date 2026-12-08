package io.github.hamidbahreini.remember.ui.screens.ai

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.hamidbahreini.remember.R
import io.github.hamidbahreini.remember.ai.AiProblem
import io.github.hamidbahreini.remember.ai.Budget
import io.github.hamidbahreini.remember.ai.Prompts
import io.github.hamidbahreini.remember.ai.QuickAction
import io.github.hamidbahreini.remember.ai.SaveToCard
import io.github.hamidbahreini.remember.data.dao.ChatMessageWithCost
import io.github.hamidbahreini.remember.data.entities.AiFeature
import io.github.hamidbahreini.remember.data.entities.AiOutcome
import io.github.hamidbahreini.remember.data.entities.ChatRole
import io.github.hamidbahreini.remember.ui.components.MarkdownText
import io.github.hamidbahreini.remember.ui.components.localizedNumber
import io.github.hamidbahreini.remember.ui.components.usdMicroText
import io.github.hamidbahreini.remember.ui.components.usdText
import java.time.Instant
import java.time.ZoneId

/** What Ask AI's chat can do; its view model does it. Nothing by default (for screenshot tests). */
interface AskAiChatActions {
    fun send(text: String) {}
    fun quickAction(action: QuickAction) {}
    fun setCheckMode(on: Boolean) {}
    fun stop() {}
    fun retry() {}

    /** Asks for an answer to my last message although this month's budget is used up (after a confirmation). */
    fun askAnyway() {}
    fun reveal(messageId: Long) {}
    fun rename(title: String) {}
    fun delete() {}
    fun newChat() {}
    fun saveToCard(messageId: Long) {}
    fun undoSave() {}
    fun noticeShown() {}
}

/**
 * One message of a chat as the screen shows it. [check]: a "Is my sentence correct?" question or its answer. [model]:
 * the model that wrote an answer.
 */
data class ChatLine(
    val id: Long,
    val fromMe: Boolean,
    val text: String,
    val check: Boolean = false,
    val outcome: AiOutcome = AiOutcome.Complete,
    val model: String? = null,
    val costMicroUsd: Long? = null,
    val paidTier: Boolean? = null,
) {
    companion object {
        fun of(row: ChatMessageWithCost) = ChatLine(
            id = row.message.id,
            fromMe = row.message.role == ChatRole.User,
            text = row.message.text,
            check = row.message.feature == AiFeature.CheckSentence,
            outcome = row.message.outcome,
            model = row.message.model,
            costMicroUsd = row.costMicroUsd,
            paidTier = row.paidTier,
        )
    }
}

/** Why the last answer didn't come: [problem], for [model], with Google's own words in [detail], at [at]. */
data class ChatProblem(val problem: AiProblem, val model: String, val detail: String?, val at: Instant)

/**
 * The first model, [from], gave no answer, and the second, [to], is being asked (SPEC §6.1). [limitUntil]: [from]'s
 * daily limit is used up until then.
 */
data class ModelSwitch(val from: String, val to: String, val limitUntil: Instant? = null)

/** A message at the bottom of the chat. */
sealed interface ChatNotice {
    /** "Save to card" worked: "Undo" can take it back. */
    data class Saved(val saved: SaveToCard.Saved) : ChatNotice

    data object NoNotesField : ChatNotice
}

/**
 * Ask AI's chat (SPEC §6.4): what the screen shows.
 *
 * @property title the thread's name, or for a new chat about a card the card's name
 * @property streaming the answer arriving so far ("" before its first words), or null when nothing is asked
 * @property switched the second model is answering the question being asked, or null
 * @property revealed the sentence checks whose answer I opened with "Show answer"
 * @property budget the monthly budget and this month's use of it (SPEC §6.2), or null until known
 * @property closed the thread was deleted: the screen closes
 */
data class AskAiChatUiState(
    val loaded: Boolean = false,
    val title: String = "",
    val aboutCard: Boolean = false,
    val hasThread: Boolean = false,
    val hasKey: Boolean = false,
    val messages: List<ChatLine> = emptyList(),
    val streaming: String? = null,
    val switched: ModelSwitch? = null,
    val problem: ChatProblem? = null,
    val checkMode: Boolean = false,
    val revealed: Set<Long> = emptySet(),
    val paidTier: Boolean = false,
    val comparePersian: Boolean = false,
    val budget: Budget? = null,
    val notice: ChatNotice? = null,
    val closed: Boolean = false,
) {
    val busy: Boolean get() = streaming != null

    /** The answer arriving is a sentence check's: only its hint is shown while it comes. */
    val streamingCheck: Boolean get() = messages.lastOrNull()?.let { it.fromMe && it.check } == true

    /** "Try again" can ask for an answer to my last message. */
    val canRetry: Boolean get() = !busy && messages.lastOrNull()?.fromMe == true

    /**
     * My last question has no answer and no problem is shown: the chat was opened again after a refusal, or I stopped
     * the answer before any of it came. "Try again" is offered all the same.
     */
    val unanswered: Boolean get() = canRetry && problem == null
}

/** A dialog of the chat that a screenshot test can open. */
enum class AskAiChatDialog { Rename, Delete, AskAnyway }

/** The problems a change in Settings → AI can fix. */
private val SettingsProblems =
    setOf(AiProblem.NoKey, AiProblem.WrongKey, AiProblem.NoCredit, AiProblem.BillingOff, AiProblem.PermissionDenied, AiProblem.UnknownModel, AiProblem.BudgetUsedUp)

/**
 * Ask AI's chat: a general chat, or a chat about a card (SPEC §6.4). Answers arrive as they are written and can be
 * stopped; each shows its estimated cost, or "free tier". In a chat about a card, quick actions ask the usual
 * questions, and "Save to card" adds an answer to the card's Notes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AskAiChatScreen(
    state: AskAiChatUiState,
    actions: AskAiChatActions,
    onBack: () -> Unit,
    onOpenAiSettings: () -> Unit,
    onCopy: (String) -> Unit,
    modifier: Modifier = Modifier,
    input: TextFieldState = rememberTextFieldState(),
    initialDialog: AskAiChatDialog? = null,
) {
    var dialog by remember { mutableStateOf(initialDialog) }
    LaunchedEffect(state.closed) { if (state.closed) onBack() }

    val snackbar = remember { SnackbarHostState() }
    val savedText = stringResource(R.string.ask_ai_saved_to_card)
    val undoText = stringResource(R.string.ask_ai_undo)
    val noNotesText = stringResource(R.string.ask_ai_no_notes_field)
    LaunchedEffect(state.notice) {
        when (state.notice) {
            is ChatNotice.Saved -> {
                val result = snackbar.showSnackbar(savedText, actionLabel = undoText, withDismissAction = true, duration = SnackbarDuration.Long)
                if (result == SnackbarResult.ActionPerformed) actions.undoSave() else actions.noticeShown()
            }
            ChatNotice.NoNotesField -> {
                snackbar.showSnackbar(noNotesText)
                actions.noticeShown()
            }
            null -> Unit
        }
    }

    Scaffold(
        modifier = modifier,
        contentWindowInsets = ScaffoldDefaults.contentWindowInsets.union(WindowInsets.ime),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { ChatTitle(state) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
                actions = { if (state.hasThread) ChatMenu(onNewChat = actions::newChat, onRename = { dialog = AskAiChatDialog.Rename }, onDelete = { dialog = AskAiChatDialog.Delete }) },
            )
        },
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            when {
                !state.loaded -> Spacer(Modifier.weight(1f))
                !state.hasKey -> NoKey(onOpenAiSettings, Modifier.weight(1f))
                else -> {
                    // Android (13 and later, the app's minimum) says "Copied" itself.
                    Messages(state, actions, onOpenAiSettings, onAskAnyway = { dialog = AskAiChatDialog.AskAnyway }, onCopy, Modifier.weight(1f))
                    Composer(state, actions, input)
                }
            }
        }
    }

    when (dialog) {
        AskAiChatDialog.Rename -> RenameDialog(state.title, onRename = { dialog = null; actions.rename(it) }, onDismiss = { dialog = null })
        AskAiChatDialog.Delete -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(stringResource(R.string.ask_ai_delete_title)) },
            text = { Text(stringResource(R.string.ask_ai_delete_body)) },
            confirmButton = { TextButton(onClick = { dialog = null; actions.delete() }) { Text(stringResource(R.string.ask_ai_delete)) } },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
        AskAiChatDialog.AskAnyway -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(stringResource(R.string.ask_ai_ask_anyway_title)) },
            text = {
                val budget = state.budget
                if (budget != null) {
                    Text(stringResource(R.string.ask_ai_ask_anyway_body, usdMicroText(budget.spentMicroUsd), usdText(budget.usd.toDouble())))
                }
            },
            confirmButton = { TextButton(onClick = { dialog = null; actions.askAnyway() }) { Text(stringResource(R.string.ask_ai_ask_anyway)) } },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
        null -> Unit
    }
}

@Composable
private fun ChatTitle(state: AskAiChatUiState) {
    Column(modifier = Modifier.fillMaxWidth()) {
        val title = state.title.ifEmpty { stringResource(R.string.ask_ai) }
        Text(
            title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleLarge.copy(textDirection = TextDirection.Content),
            textAlign = lineStart(),
            modifier = Modifier.fillMaxWidth(),
        )
        if (state.title.isNotEmpty()) {
            Text(
                stringResource(if (state.aboutCard) R.string.ask_ai_card_chat else R.string.ask_ai_general),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ChatMenu(onNewChat: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.more_options))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.ask_ai_new_chat)) }, onClick = { open = false; onNewChat() })
            DropdownMenuItem(text = { Text(stringResource(R.string.ask_ai_rename)) }, onClick = { open = false; onRename() })
            DropdownMenuItem(text = { Text(stringResource(R.string.ask_ai_delete)) }, onClick = { open = false; onDelete() })
        }
    }
}

@Composable
private fun NoKey(onOpenAiSettings: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(R.string.ask_ai_no_key), style = MaterialTheme.typography.bodyLarge)
        Button(onClick = onOpenAiSettings) { Text(stringResource(R.string.ask_ai_open_settings)) }
    }
}

@Composable
private fun Messages(
    state: AskAiChatUiState,
    actions: AskAiChatActions,
    onOpenAiSettings: () -> Unit,
    onAskAnyway: () -> Unit,
    onCopy: (String) -> Unit,
    modifier: Modifier,
) {
    val list = rememberLazyListState()
    // The newest message is item 0 of the reversed list: a new message or a new answer brings it into view.
    LaunchedEffect(state.messages.size, state.busy) { if (state.messages.isNotEmpty() || state.busy) list.animateScrollToItem(0) }
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        state = list,
        reverseLayout = true,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.Top),
    ) {
        state.problem?.let { problem ->
            item(key = "problem") { ProblemCard(problem, state.paidTier, state.canRetry, actions::retry, onAskAnyway, onOpenAiSettings) }
        }
        if (state.unanswered) item(key = "unanswered") { Unanswered(actions::retry) }
        state.streaming?.let { text -> item(key = "streaming") { Arriving(text, state.streamingCheck, state.switched) } }
        items(state.messages.asReversed(), key = { it.id }) { line ->
            if (line.fromMe) {
                MyMessage(line)
            } else {
                Answer(line, revealed = line.id in state.revealed, canSave = state.aboutCard && !state.busy, actions = actions, onCopy = onCopy)
            }
        }
        if (state.messages.isEmpty() && !state.busy) {
            item(key = "start") {
                Text(
                    stringResource(if (state.aboutCard) R.string.ask_ai_start_card else R.string.ask_ai_start_general),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun MyMessage(line: ChatLine) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.widthIn(max = 320.dp),
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (line.check) Text(stringResource(R.string.ask_ai_check_label), style = MaterialTheme.typography.labelMedium)
                Text(line.text, style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content))
            }
        }
    }
}

@Composable
private fun Answer(line: ChatLine, revealed: Boolean, canSave: Boolean, actions: AskAiChatActions, onCopy: (String) -> Unit) {
    val check = if (line.check) Prompts.splitCheck(line.text) else null
    // What Copy and "Save to card" take: what the screen shows (a hidden answer stays hidden).
    val shown = when {
        check == null -> line.text
        check.answer != null && revealed -> "${check.hint}\n\n${check.answer}"
        else -> check.hint
    }
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (check == null) {
            MarkdownText(line.text)
        } else {
            MarkdownText(check.hint)
            if (check.answer != null) {
                if (revealed) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    MarkdownText(check.answer)
                } else {
                    OutlinedButton(onClick = { actions.reveal(line.id) }) { Text(stringResource(R.string.ask_ai_show_answer)) }
                }
            }
        }
        when (line.outcome) {
            AiOutcome.Stopped -> Caption(stringResource(R.string.ask_ai_stopped))
            AiOutcome.Failed -> Caption(stringResource(R.string.ask_ai_broke_off))
            AiOutcome.Complete -> Unit
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Which model wrote it (the second model may have), and what it cost.
            Column(Modifier.weight(1f)) {
                line.model?.let { Caption(it) }
                costText(line)?.let { Caption(it) }
            }
            TextButton(onClick = { onCopy(shown) }) { Text(stringResource(R.string.ask_ai_copy)) }
            // A sentence check is saved with its answer, so only once the answer is open.
            if (canSave && (check?.answer == null || revealed)) {
                TextButton(onClick = { actions.saveToCard(line.id) }) { Text(stringResource(R.string.ask_ai_save_to_card)) }
            }
        }
    }
}

/** The answer's estimated cost ("≈ $0.002"), or "free tier" when the key wasn't marked as paid; null without a record. */
@Composable
private fun costText(line: ChatLine): String? = when {
    line.paidTier == false -> stringResource(R.string.ask_ai_free_tier)
    line.costMicroUsd == null -> null
    line.costMicroUsd < 1_000 -> stringResource(R.string.ask_ai_cost_below, usdText(0.001))
    else -> stringResource(R.string.ask_ai_cost, usdText(line.costMicroUsd / 1_000_000.0))
}

@Composable
private fun Caption(text: String) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** The answer as it arrives; a sentence check shows only its hint. Until it starts, a [switched] model says so. */
@Composable
private fun Arriving(text: String, check: Boolean, switched: ModelSwitch?) {
    val shown = if (check) Prompts.hintSoFar(text) else text
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (shown.isNotBlank()) MarkdownText(shown)
        Caption(
            when {
                switched == null || text.isNotEmpty() -> stringResource(R.string.ask_ai_writing)
                switched.limitUntil != null -> stringResource(
                    R.string.ask_ai_switched_limit,
                    "\u2066${switched.from}\u2069",
                    "\u2066${switched.to}\u2069",
                    localTimeText(switched.limitUntil.atZone(ZoneId.systemDefault())),
                )
                else -> stringResource(R.string.ask_ai_switched, "\u2066${switched.from}\u2069", "\u2066${switched.to}\u2069")
            },
        )
    }
}

@Composable
private fun Unanswered(onRetry: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Caption(stringResource(R.string.ask_ai_unanswered))
        Spacer(Modifier.weight(1f))
        OutlinedButton(onClick = onRetry) { Text(stringResource(R.string.ask_ai_try_again)) }
    }
}

@Composable
private fun ProblemCard(problem: ChatProblem, paidTier: Boolean, canRetry: Boolean, onRetry: () -> Unit, onAskAnyway: () -> Unit, onOpenAiSettings: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(aiProblemText(problem.problem, problem.model, paidTier, problem.at), style = MaterialTheme.typography.bodyMedium)
            // Google's own words are English: isolated, so their end stays in place in Persian text.
            problem.detail?.let { Text(stringResource(R.string.ai_problem_detail, "\u2068$it\u2069"), style = MaterialTheme.typography.bodySmall) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    !canRetry || problem.problem == AiProblem.NoKey -> Unit
                    problem.problem == AiProblem.BudgetUsedUp -> Button(onClick = onAskAnyway) { Text(stringResource(R.string.ask_ai_ask_anyway)) }
                    else -> Button(onClick = onRetry) { Text(stringResource(R.string.ask_ai_try_again)) }
                }
                if (problem.problem in SettingsProblems) OutlinedButton(onClick = onOpenAiSettings) { Text(stringResource(R.string.ask_ai_open_settings)) }
            }
        }
    }
}

/** On the paid tier, from 80 % of the monthly budget: how much of it is used (SPEC §6.2). */
@Composable
private fun BudgetLine(budget: Budget) {
    val spent = usdMicroText(budget.spentMicroUsd)
    val limit = usdText(budget.usd.toDouble())
    Text(
        if (budget.usedUp) {
            stringResource(R.string.ask_ai_budget_used_up, limit, spent)
        } else {
            stringResource(R.string.ask_ai_budget_warning, spent, limit, localizedNumber(budget.percent))
        },
        style = MaterialTheme.typography.labelMedium,
        color = if (budget.usedUp) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
    )
}

/** Quick actions, "Is my sentence correct?" and the question field. */
@Composable
private fun Composer(state: AskAiChatUiState, actions: AskAiChatActions, input: TextFieldState) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
            state.budget?.takeIf { it.warning || it.usedUp }?.let { BudgetLine(it) }
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = state.checkMode,
                    onClick = { actions.setCheckMode(!state.checkMode) },
                    label = { Text(stringResource(R.string.ask_ai_action_check)) },
                    enabled = !state.busy,
                )
                if (state.aboutCard) {
                    for (action in QuickAction.entries) {
                        if (action == QuickAction.ComparePersian && !state.comparePersian) continue
                        AssistChip(onClick = { actions.quickAction(action) }, label = { Text(stringResource(action.label)) }, enabled = !state.busy)
                    }
                }
            }
            Row(modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    state = input,
                    modifier = Modifier.weight(1f),
                    placeholder = { Text(stringResource(if (state.checkMode) R.string.ask_ai_input_check else R.string.ask_ai_input)) },
                    lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 1, maxHeightInLines = 5),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
                )
                if (state.busy) {
                    TextButton(onClick = actions::stop) { Text(stringResource(R.string.ask_ai_stop)) }
                } else {
                    IconButton(
                        onClick = {
                            actions.send(input.text.toString())
                            input.clearText()
                        },
                        enabled = input.text.isNotBlank(),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = stringResource(R.string.ask_ai_send))
                    }
                }
            }
        }
    }
}

private val QuickAction.label: Int
    get() = when (this) {
        QuickAction.Explain -> R.string.ask_ai_action_explain
        QuickAction.MoreExamples -> R.string.ask_ai_action_examples
        QuickAction.CompareEnglish -> R.string.ask_ai_action_compare_english
        QuickAction.ComparePersian -> R.string.ask_ai_action_compare_persian
        QuickAction.MemoryHook -> R.string.ask_ai_action_memory_hook
    }

@Composable
private fun RenameDialog(current: String, onRename: (String) -> Unit, onDismiss: () -> Unit) {
    val name = rememberTextFieldState(current)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ask_ai_rename_title)) },
        text = {
            OutlinedTextField(
                state = name,
                label = { Text(stringResource(R.string.ask_ai_name)) },
                lineLimits = TextFieldLineLimits.SingleLine,
                textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
            )
        },
        confirmButton = {
            TextButton(onClick = { onRename(name.text.toString()) }, enabled = name.text.isNotBlank()) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
