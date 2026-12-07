package io.github.hamidbahreini.remember.ui.screens.ai

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.hamidbahreini.remember.ai.ApiKeyStore
import io.github.hamidbahreini.remember.ai.ModelPrice
import io.github.hamidbahreini.remember.data.entities.AiFeature
import io.github.hamidbahreini.remember.data.entities.AiProvider
import io.github.hamidbahreini.remember.settings.AiFeatureSettings
import io.github.hamidbahreini.remember.settings.AppSettings
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class AiSettingsViewModel @Inject constructor(
    private val settings: AppSettings,
    private val keys: ApiKeyStore,
) : ViewModel(), AiSettingsActions {

    val state: StateFlow<AiSettingsUiState> = combine(
        keys.keyHints,
        settings.aiPaidTier,
        settings.aiFreeTierNoticeSeen,
        combine(AiFeatureSettings.Adjustable.map { settings.aiFeature(it) }) { values -> AiFeatureSettings.Adjustable.zip(values.toList()).toMap() },
        combine(settings.aiMonthlyBudgetUsd, settings.aiPrices, settings.aiPricesChanged, ::Triple),
    ) { hints, paid, noticeSeen, features, (budget, prices, changed) ->
        AiSettingsUiState(
            loaded = hints != null,
            keyHint = hints?.get(AiProvider.Gemini),
            paidTier = paid,
            freeTierNoticeSeen = noticeSeen,
            features = features,
            budgetUsd = budget,
            prices = prices,
            pricesChanged = changed,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AiSettingsUiState())

    init {
        viewModelScope.launch { keys.refresh() }
    }

    override fun saveKey(key: String) {
        viewModelScope.launch { keys.save(AiProvider.Gemini, key) }
    }

    override fun removeKey() {
        viewModelScope.launch { keys.remove(AiProvider.Gemini) }
    }

    override fun setPaidTier(paid: Boolean) {
        viewModelScope.launch { settings.setAiPaidTier(paid) }
    }

    override fun freeTierNoticeRead() {
        viewModelScope.launch { settings.setAiFreeTierNoticeSeen() }
    }

    override fun setFeature(feature: AiFeature, settings: AiFeatureSettings) {
        viewModelScope.launch { this@AiSettingsViewModel.settings.setAiFeature(feature, settings) }
    }

    override fun setBudget(usd: Int) {
        viewModelScope.launch { settings.setAiMonthlyBudgetUsd(usd) }
    }

    override fun setPrice(index: Int, price: ModelPrice) {
        viewModelScope.launch {
            val table = settings.aiPrices.first()
            if (index !in table.prices.indices) return@launch
            settings.setAiPrices(table.copy(prices = table.prices.toMutableList().also { it[index] = price }))
        }
    }

    override fun resetPrices() {
        viewModelScope.launch { settings.setAiPrices(null) }
    }
}
