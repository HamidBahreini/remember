package io.github.hamidbahreini.remember.ui.screens.notetypes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.hamidbahreini.remember.data.repositories.NoteRepository
import io.github.hamidbahreini.remember.data.repositories.NoteTypeInfo
import io.github.hamidbahreini.remember.data.repositories.NoteTypeRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * @property types the built-in types first, then my own, each by name
 * @property copied the id of a copy that was just made: the screen opens it in the editor
 */
data class NoteTypesUiState(val loading: Boolean = true, val types: List<NoteTypeInfo> = emptyList(), val copied: Long? = null)

/** The list of note types (SPEC §5.1): the built-in ones can be copied, my own can be edited and deleted. */
@HiltViewModel
class NoteTypesViewModel @Inject constructor(
    private val types: NoteTypeRepository,
    private val notes: NoteRepository,
) : ViewModel() {
    private val copied = MutableStateFlow<Long?>(null)

    val state: StateFlow<NoteTypesUiState> =
        combine(types.observe().onStart { notes.ensureBuiltInNoteTypes() }, copied) { list, copy ->
            NoteTypesUiState(loading = false, types = list.sortedWith(compareBy({ it.type.builtInKey == null }, { it.type.name.lowercase() })), copied = copy)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NoteTypesUiState())

    fun duplicate(typeId: Long) {
        viewModelScope.launch { copied.value = types.duplicate(typeId) }
    }

    fun copyOpened() {
        copied.value = null
    }

    fun delete(typeId: Long) {
        viewModelScope.launch { types.delete(typeId) }
    }
}
