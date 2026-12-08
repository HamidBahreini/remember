package io.github.hamidbahreini.remember.ui.screens.ai

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.hamidbahreini.remember.ai.AiException
import io.github.hamidbahreini.remember.ai.AiSpending
import io.github.hamidbahreini.remember.ai.ApiKeyStore
import io.github.hamidbahreini.remember.ai.AskAi
import io.github.hamidbahreini.remember.ai.AskEvent
import io.github.hamidbahreini.remember.ai.AskKind
import io.github.hamidbahreini.remember.ai.Prompts
import io.github.hamidbahreini.remember.ai.QuickAction
import io.github.hamidbahreini.remember.ai.SaveToCard
import io.github.hamidbahreini.remember.data.entities.AiProvider
import io.github.hamidbahreini.remember.settings.AppSettings
import java.time.Clock
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the chat screen keeps for itself: the answer arriving, the last refusal, and my choices on the screen. */
private data class Live(
    val ready: Boolean = false,
    val cardTitle: String? = null,
    val streaming: String? = null,
    /** The second model is answering the question being asked. */
    val switched: ModelSwitch? = null,
    /** The saved answer that replaces [streaming] once the database shows it (no empty moment in between). */
    val answeredId: Long? = null,
    val problem: ChatProblem? = null,
    val checkMode: Boolean = false,
    val revealed: Set<Long> = emptySet(),
    val notice: ChatNotice? = null,
    val closed: Boolean = false,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class AskAiChatViewModel @Inject constructor(
    private val askAi: AskAi,
    private val prompts: Prompts,
    private val settings: AppSettings,
    private val keys: ApiKeyStore,
    private val spending: AiSpending,
    private val clock: Clock,
    savedStateHandle: SavedStateHandle,
) : ViewModel(), AskAiChatActions {
    private val noteId: Long? = savedStateHandle.get<Long>("noteId")?.takeIf { it > 0 }
    private val threadId = MutableStateFlow(savedStateHandle.get<Long>("threadId")?.takeIf { it > 0 })
    private val live = MutableStateFlow(Live())
    private var job: Job? = null

    init {
        viewModelScope.launch {
            keys.refresh()
            // From a card: the chat about it I used last, if there is one.
            if (threadId.value == null && noteId != null) threadId.value = askAi.latestThreadOf(noteId)?.id
            val cardTitle = noteId?.let { askAi.noteTitle(it) }
            live.update { it.copy(ready = true, cardTitle = cardTitle) }
        }
    }

    val state: StateFlow<AskAiChatUiState> = combine(
        threadId.flatMapLatest { id -> if (id == null) flowOf(null to emptyList()) else combine(askAi.thread(id), askAi.messages(id), ::Pair) },
        live,
        settings.profile,
        spending.budget(),
        keys.keyHints,
    ) { (thread, messages), live, profile, budget, hints ->
        AskAiChatUiState(
            loaded = live.ready && hints != null,
            title = thread?.title ?: live.cardTitle.orEmpty(),
            aboutCard = noteId != null || thread?.noteId != null,
            hasThread = thread != null,
            hasKey = hints?.containsKey(AiProvider.Gemini) == true,
            messages = messages.map(ChatLine::of),
            streaming = live.streaming.takeUnless { live.answeredId != null && messages.any { it.message.id == live.answeredId } },
            switched = live.switched,
            problem = live.problem,
            checkMode = live.checkMode,
            revealed = live.revealed,
            paidTier = budget.paidTier,
            comparePersian = profile.alsoExplainInPersian,
            budget = budget,
            notice = live.notice,
            closed = live.closed,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AskAiChatUiState())

    override fun send(text: String) {
        if (text.isBlank()) return
        val kind = if (live.value.checkMode) AskKind.CheckSentence else AskKind.Question
        live.update { it.copy(checkMode = false) }
        run(kind) { askAi.ask(threadId.value, noteId, text, kind) }
    }

    override fun quickAction(action: QuickAction) {
        if (job?.isActive == true) return
        viewModelScope.launch {
            val text = prompts.quickAction(action, settings.profile.first())
            run(AskKind.Question) { askAi.ask(threadId.value, noteId, text, AskKind.Question) }
        }
    }

    override fun setCheckMode(on: Boolean) = live.update { it.copy(checkMode = on) }

    override fun stop() {
        job?.cancel()
    }

    override fun retry() {
        val id = threadId.value ?: return
        val kind = if (state.value.messages.lastOrNull()?.check == true) AskKind.CheckSentence else AskKind.Question
        run(kind) { askAi.retry(id) }
    }

    override fun askAnyway() {
        val id = threadId.value ?: return
        val kind = if (state.value.messages.lastOrNull()?.check == true) AskKind.CheckSentence else AskKind.Question
        run(kind) { askAi.retry(id, overBudget = true) }
    }

    override fun reveal(messageId: Long) = live.update { it.copy(revealed = it.revealed + messageId) }

    override fun rename(title: String) {
        val id = threadId.value ?: return
        viewModelScope.launch { askAi.rename(id, title) }
    }

    override fun delete() {
        val id = threadId.value ?: return
        job?.cancel()
        viewModelScope.launch {
            askAi.delete(id)
            live.update { it.copy(closed = true) }
        }
    }

    override fun newChat() {
        job?.cancel()
        threadId.value = null
        live.update { Live(ready = true, cardTitle = it.cardTitle) }
    }

    override fun saveToCard(messageId: Long) {
        viewModelScope.launch {
            val notice = when (val result = askAi.saveToCard(messageId)) {
                is SaveToCard.Saved -> ChatNotice.Saved(result)
                SaveToCard.NoNotesField -> ChatNotice.NoNotesField
                SaveToCard.NoCard -> null
            }
            live.update { it.copy(notice = notice) }
        }
    }

    override fun undoSave() {
        val saved = (live.value.notice as? ChatNotice.Saved)?.saved ?: return
        live.update { it.copy(notice = null) }
        viewModelScope.launch { askAi.undoSave(saved) }
    }

    override fun noticeShown() = live.update { it.copy(notice = null) }

    /** Runs one question; only one at a time. */
    private fun run(kind: AskKind, ask: () -> Flow<AskEvent>) {
        if (job?.isActive == true) return
        live.update { it.copy(problem = null, streaming = "", switched = null, answeredId = null) }
        job = viewModelScope.launch {
            var answered = false
            try {
                ask().collect { event ->
                    when (event) {
                        is AskEvent.Started -> threadId.value = event.threadId
                        is AskEvent.Text -> live.update { it.copy(streaming = event.soFar) }
                        is AskEvent.Switched -> live.update { it.copy(switched = ModelSwitch(event.from, event.to, event.limitUntil)) }
                        is AskEvent.Answered -> {
                            answered = true
                            live.update { it.copy(answeredId = event.messageId) }
                        }
                    }
                }
            } catch (e: AiException) {
                // The model that refused: the second one, if it was asked.
                val model = live.value.switched?.to ?: settings.aiFeature(kind.feature).first().model
                live.update { it.copy(problem = ChatProblem(e.problem, model, e.detail, clock.instant())) }
            } finally {
                // A whole answer stays until the database shows it; a stopped or failed one is saved already.
                if (!answered) live.update { it.copy(streaming = null) }
            }
        }
    }
}
