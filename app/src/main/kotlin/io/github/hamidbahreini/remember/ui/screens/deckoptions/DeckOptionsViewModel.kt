package io.github.hamidbahreini.remember.ui.screens.deckoptions

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.hamidbahreini.remember.data.entities.DeckConfigEntity
import io.github.hamidbahreini.remember.data.repositories.DeckRepository
import io.github.hamidbahreini.remember.data.repositories.InvalidPresetException
import io.github.hamidbahreini.remember.data.repositories.NameTakenException
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * @property form null while the screen is loading
 * @property sharedWith the other decks that use the selected preset
 * @property wrongFields the values that must be fixed before saving
 * @property nameTaken another preset already has the typed name
 * @property changed something on the screen differs from what is stored
 */
data class DeckOptionsUiState(
    val deckTitle: String = "",
    val presets: List<DeckConfigEntity> = emptyList(),
    val presetId: Long = 0,
    val sharedWith: List<String> = emptyList(),
    val form: PresetForm? = null,
    val wrongFields: Set<PresetField> = emptySet(),
    val nameTaken: Boolean = false,
    val changed: Boolean = false,
)

@HiltViewModel
class DeckOptionsViewModel @Inject constructor(
    private val decks: DeckRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {
    private val deckId: Long = checkNotNull(savedStateHandle["deckId"]) { "deckId is missing" }
    private var storedPresetId = 0L

    private val mutableState = MutableStateFlow(DeckOptionsUiState())
    val state: StateFlow<DeckOptionsUiState> = mutableState.asStateFlow()

    init {
        viewModelScope.launch {
            val deck = decks.deck(deckId) ?: return@launch
            storedPresetId = deck.configId
            mutableState.value = DeckOptionsUiState(deckTitle = deck.name.replace("::", " › "), presets = decks.observePresets().first())
            showPreset(deck.configId)
        }
    }

    /** Lets the deck use another preset (stored with Save) and shows that preset's values. */
    fun selectPreset(presetId: Long) {
        viewModelScope.launch { showPreset(presetId) }
    }

    fun edit(change: (PresetForm) -> PresetForm) = mutableState.update { state ->
        state.copy(form = state.form?.let(change), changed = true, wrongFields = emptySet(), nameTaken = false)
    }

    /** Stores the values in the preset (for every deck that uses it). True if it worked. */
    suspend fun save(): Boolean {
        val preset = validPreset() ?: return false
        return store {
            decks.updatePreset(preset)
            decks.setPreset(deckId, preset.id)
        }
    }

    /** Stores the values as a new preset that only this deck uses; the shared preset stays as it was. True if it worked. */
    suspend fun saveOnlyForThisDeck(): Boolean {
        val preset = validPreset() ?: return false
        val original = mutableState.value.presets.first { it.id == preset.id }
        // If I didn't type a new name, the copy is named after the deck.
        val wanted = if (preset.name == original.name) mutableState.value.deckTitle else preset.name
        val taken = mutableState.value.presets.map { it.name }.toSet()
        val name = generateSequence(1) { it + 1 }.map { if (it == 1) wanted else "$wanted $it" }.first { it !in taken }
        return store {
            val copyId = decks.createPreset(preset.copy(id = 0, name = name))
            decks.setPreset(deckId, copyId)
        }
    }

    private suspend fun showPreset(presetId: Long) {
        val preset = mutableState.value.presets.firstOrNull { it.id == presetId } ?: return
        val others = decks.decksUsingPreset(presetId).filter { it.id != deckId }.map { it.name.replace("::", " › ") }
        mutableState.update {
            it.copy(
                presetId = presetId, sharedWith = others, form = PresetForm.from(preset),
                wrongFields = emptySet(), nameTaken = false, changed = presetId != storedPresetId,
            )
        }
    }

    private fun validPreset(): DeckConfigEntity? {
        val state = mutableState.value
        val base = state.presets.firstOrNull { it.id == state.presetId } ?: return null
        return when (val result = state.form?.toPreset(base)) {
            is PresetForm.Result.Valid -> result.preset
            is PresetForm.Result.Invalid -> null.also { mutableState.update { it.copy(wrongFields = result.fields) } }
            null -> null
        }
    }

    private suspend fun store(action: suspend () -> Unit): Boolean = try {
        action()
        true
    } catch (_: NameTakenException) {
        mutableState.update { it.copy(nameTaken = true) }
        false
    } catch (e: InvalidPresetException) {
        // The form checks the same ranges, so this is only a safety net.
        val fields = when (e.field) {
            "name" -> setOf(PresetField.Name)
            "newPerDay" -> setOf(PresetField.NewPerDay)
            "reviewsPerDay" -> setOf(PresetField.ReviewsPerDay)
            "maxIntervalDays" -> setOf(PresetField.MaxInterval)
            "leechThreshold" -> setOf(PresetField.LeechThreshold)
            "steps" -> setOf(PresetField.LearningSteps, PresetField.RelearningSteps)
            else -> setOf(PresetField.Retention)
        }
        mutableState.update { it.copy(wrongFields = fields) }
        false
    }
}
