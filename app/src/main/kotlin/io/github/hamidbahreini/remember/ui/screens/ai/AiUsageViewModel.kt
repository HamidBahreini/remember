package io.github.hamidbahreini.remember.ui.screens.ai

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.hamidbahreini.remember.ai.AiSpending
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/** Settings → AI → Usage: this month's use and the budget, kept up to date. */
@HiltViewModel
class AiUsageViewModel @Inject constructor(spending: AiSpending) : ViewModel() {
    val state: StateFlow<AiUsageUiState> = combine(spending.month(), spending.budget(), ::AiUsageUiState)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AiUsageUiState())
}
