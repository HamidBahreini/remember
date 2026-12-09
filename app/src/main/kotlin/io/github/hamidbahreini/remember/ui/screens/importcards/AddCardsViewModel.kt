package io.github.hamidbahreini.remember.ui.screens.importcards

import android.content.Context
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.data.interop.CardImportPrompts
import io.github.hamidbahreini.remember.data.interop.CardImportType
import io.github.hamidbahreini.remember.data.interop.CardImporter
import io.github.hamidbahreini.remember.data.interop.ImportPreview
import io.github.hamidbahreini.remember.data.interop.ImportedBatch
import io.github.hamidbahreini.remember.data.repositories.DeckRepository
import io.github.hamidbahreini.remember.settings.AppSettings
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Why a file couldn't be used. */
enum class FileProblem { Unreadable, TooBig }

/**
 * "Add cards from text" (SPEC §9.2).
 *
 * @property count how many cards the prompt asks for, as typed (blank or 0: [CardImportPrompts.DefaultCount])
 * @property preview what the pasted text would add; null while there is no text or it is being read
 * @property added the batch just added, while Undo is offered
 * @property removed the number of notes Undo took back
 */
data class AddCardsUiState(
    val loaded: Boolean = false,
    val deckTitle: String = "",
    val language: DeckLanguage = DeckLanguage.French,
    val types: List<CardImportType> = CardImportType.forLanguage(DeckLanguage.French),
    val type: CardImportType = types.first(),
    val topic: String = "",
    val count: String = CardImportPrompts.DefaultCount.toString(),
    val promptCopied: Boolean = false,
    val text: String = "",
    val preview: ImportPreview? = null,
    val fileProblem: FileProblem? = null,
    val clipboardEmpty: Boolean = false,
    val adding: Boolean = false,
    val added: ImportedBatch? = null,
    val removed: Int? = null,
)

/** What the screen can do; the defaults do nothing, for screenshots. */
interface AddCardsActions {
    fun chooseType(type: CardImportType) {}
    fun setTopic(topic: String) {}
    fun setCount(count: String) {}
    fun setText(text: String) {}
    fun add() {}
    fun undo() {}
}

@HiltViewModel
class AddCardsViewModel @Inject constructor(
    private val decks: DeckRepository,
    private val importer: CardImporter,
    private val prompts: CardImportPrompts,
    private val settings: AppSettings,
    @ApplicationContext private val context: Context,
    savedStateHandle: SavedStateHandle,
) : ViewModel(), AddCardsActions {
    private val deckId: Long = checkNotNull(savedStateHandle["deckId"]) { "deckId is missing" }

    private val mutableState = MutableStateFlow(AddCardsUiState())
    val state: StateFlow<AddCardsUiState> = mutableState.asStateFlow()

    private var reading: Job? = null

    init {
        viewModelScope.launch {
            val deck = decks.deck(deckId) ?: return@launch
            val types = CardImportType.forLanguage(deck.language)
            mutableState.update {
                it.copy(loaded = true, deckTitle = deck.name.substringAfterLast("::"), language = deck.language, types = types, type = types.first())
            }
        }
    }

    override fun chooseType(type: CardImportType) {
        mutableState.update { it.copy(type = type, promptCopied = false) }
        read()
    }

    override fun setTopic(topic: String) = mutableState.update { it.copy(topic = topic, promptCopied = false) }

    override fun setCount(count: String) = mutableState.update { it.copy(count = count.filter(Char::isDigit).take(3), promptCopied = false) }

    override fun setText(text: String) {
        mutableState.update { it.copy(text = text, fileProblem = null, clipboardEmpty = false, removed = null) }
        read()
    }

    /** What the clipboard held when I tapped "Paste"; null or blank: it held no text. */
    fun paste(text: String?) {
        if (text.isNullOrBlank()) mutableState.update { it.copy(clipboardEmpty = true) } else setText(text)
    }

    /** The prompt for the Gemini app, for the clipboard. */
    suspend fun prompt(): String {
        val current = state.value
        val count = current.count.toIntOrNull()?.takeIf { it > 0 } ?: CardImportPrompts.DefaultCount
        val text = prompts.prompt(current.type, current.language, settings.profile.first(), current.topic, count)
        mutableState.update { it.copy(promptCopied = true) }
        return text
    }

    /** Reads a text file I picked; a file over 1 MB isn't cards from a chatbot. */
    fun openFile(uri: Uri) {
        viewModelScope.launch {
            val text = withContext(Dispatchers.IO) {
                try {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        val bytes = stream.readNBytes(MaxFileBytes + 1)
                        if (bytes.size > MaxFileBytes) null to FileProblem.TooBig else bytes.toString(Charsets.UTF_8) to null
                    } ?: (null to FileProblem.Unreadable)
                } catch (_: IOException) {
                    null to FileProblem.Unreadable
                } catch (_: SecurityException) {
                    null to FileProblem.Unreadable
                }
            }
            val (content, problem) = text
            if (content != null) setText(content) else mutableState.update { it.copy(fileProblem = problem) }
        }
    }

    override fun add() {
        val preview = state.value.preview ?: return
        if (preview.notes.isEmpty() || state.value.adding) return
        mutableState.update { it.copy(adding = true) }
        viewModelScope.launch {
            val batch = importer.add(deckId, preview)
            mutableState.update { it.copy(adding = false, added = batch, preview = null, text = "", removed = null) }
        }
    }

    override fun undo() {
        val batch = state.value.added ?: return
        viewModelScope.launch {
            importer.undo(batch)
            mutableState.update { it.copy(added = null, removed = batch.noteIds.size) }
        }
    }

    /** Reads the text again a moment after the last change, so typing stays quick. */
    private fun read() {
        reading?.cancel()
        val current = state.value
        if (current.text.isBlank()) {
            mutableState.update { it.copy(preview = null) }
            return
        }
        reading = viewModelScope.launch {
            delay(ReadDelayMillis)
            val preview = importer.preview(current.type, current.text)
            mutableState.update { if (it.text == current.text && it.type == current.type) it.copy(preview = preview) else it }
        }
    }

    companion object {
        private const val MaxFileBytes = 1_000_000
        private const val ReadDelayMillis = 300L
    }
}
