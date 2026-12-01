package io.github.hamidbahreini.remember.ui.screens.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.data.repositories.StatsRepository
import io.github.hamidbahreini.remember.data.repositories.StatsSummary
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn

/** @property summary null while the numbers are being counted */
data class StatsUiState(val summary: StatsSummary? = null)

/** The statistics screen (SPEC §5.6): the numbers follow every answer and every change of the goal. */
@HiltViewModel
class StatsViewModel @Inject constructor(private val stats: StatsRepository) : ViewModel() {
    private val language = MutableStateFlow<DeckLanguage?>(null)

    /** Raised when the screen comes back to the front: a new study day may have started. */
    private val refreshes = MutableStateFlow(0)

    val state: StateFlow<StatsUiState> =
        combine(language, stats.observeChanges(), refreshes) { chosen, _, _ -> StatsUiState(stats.summary(chosen)) }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StatsUiState())

    /** null shows all languages. */
    fun chooseLanguage(chosen: DeckLanguage?) {
        language.value = chosen
    }

    fun refresh() {
        refreshes.value++
    }
}
