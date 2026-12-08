package io.github.hamidbahreini.remember.ui.screens.ai

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.hamidbahreini.remember.ai.AiAssistant
import io.github.hamidbahreini.remember.ai.AiSpending
import io.github.hamidbahreini.remember.ai.ApiKeyStore
import io.github.hamidbahreini.remember.ai.ModelPrice
import io.github.hamidbahreini.remember.data.entities.AiFeature
import io.github.hamidbahreini.remember.data.entities.AiProvider
import io.github.hamidbahreini.remember.settings.AiFeatureSettings
import io.github.hamidbahreini.remember.settings.AppSettings
import java.time.Clock
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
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
    private val assistant: AiAssistant,
    private val spending: AiSpending,
    private val clock: Clock,
) : ViewModel(), AiSettingsActions {

    private val test = MutableStateFlow<ConnectionTest?>(null)

    val state: StateFlow<AiSettingsUiState> = combine(
        combine(keys.keyHints, test, ::Pair),
        settings.aiPaidTier,
        settings.aiFreeTierNoticeSeen,
        combine(
            combine(AiFeatureSettings.Adjustable.map { settings.aiFeature(it) }) { values -> AiFeatureSettings.Adjustable.zip(values.toList()).toMap() },
            settings.aiSecondModel,
            ::Pair,
        ),
        combine(combine(settings.aiMonthlyBudgetUsd, settings.aiPrices, settings.aiPricesChanged, ::Triple), spending.month(), ::Pair),
    ) { (hints, testing), paid, noticeSeen, (features, second), (money, usage) ->
        val (budget, prices, changed) = money
        AiSettingsUiState(
            loaded = hints != null,
            keyHint = hints?.get(AiProvider.Gemini),
            paidTier = paid,
            freeTierNoticeSeen = noticeSeen,
            features = features,
            secondModel = second.orEmpty(),
            budgetUsd = budget,
            prices = prices,
            pricesChanged = changed,
            test = testing,
            usage = usage,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AiSettingsUiState())

    init {
        viewModelScope.launch { keys.refresh() }
    }

    override fun saveKey(key: String) {
        test.value = null
        viewModelScope.launch { keys.save(AiProvider.Gemini, key) }
    }

    override fun removeKey() {
        test.value = null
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

    override fun setSecondModel(model: String) {
        viewModelScope.launch { settings.setAiSecondModel(model) }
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

    override fun testConnection() {
        if (test.value == ConnectionTest.Running) return
        test.value = ConnectionTest.Running
        viewModelScope.launch { test.value = ConnectionTest.Finished(assistant.testConnection(), clock.instant()) }
    }
}
