package io.github.hamidbahreini.remember.ui.screens.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import io.github.hamidbahreini.remember.R
import io.github.hamidbahreini.remember.ai.Budget
import io.github.hamidbahreini.remember.ai.ConnectionResult
import io.github.hamidbahreini.remember.ai.MonthUsage
import io.github.hamidbahreini.remember.ai.ModelPrice
import io.github.hamidbahreini.remember.ai.PriceTable
import io.github.hamidbahreini.remember.data.entities.AiFeature
import io.github.hamidbahreini.remember.settings.AiFeatureSettings
import io.github.hamidbahreini.remember.settings.ThinkingLevel
import io.github.hamidbahreini.remember.ui.components.Dates
import io.github.hamidbahreini.remember.ui.components.currentLocale
import io.github.hamidbahreini.remember.ui.components.localizedNumber
import io.github.hamidbahreini.remember.ui.components.usdMicroText
import io.github.hamidbahreini.remember.ui.components.usdText
import io.github.hamidbahreini.remember.ui.screens.settings.SectionTitle
import io.github.hamidbahreini.remember.ui.screens.settings.SwitchLine
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.time.Instant

/** What Settings → AI can do; its view model does it. Nothing by default (for screenshot tests). */
interface AiSettingsActions {
    fun saveKey(key: String) {}
    fun removeKey() {}
    fun setPaidTier(paid: Boolean) {}
    fun freeTierNoticeRead() {}
    fun setFeature(feature: AiFeature, settings: AiFeatureSettings) {}
    fun setSecondModel(model: String) {}
    fun setBudget(usd: Int) {}
    fun setPrice(index: Int, price: ModelPrice) {}
    fun resetPrices() {}
    fun testConnection() {}
}

/**
 * Settings → AI (SPEC §6.1): what the screen shows.
 *
 * @property keyHint the last four characters of the saved Gemini key, or null when there is none
 * @property secondModel the second model (SPEC §6.1); blank: none
 * @property test the last connection test since the screen opened, or null
 * @property usage this month's AI use (SPEC §6.2), or null until known
 */
data class AiSettingsUiState(
    val loaded: Boolean = false,
    val keyHint: String? = null,
    val paidTier: Boolean = false,
    val freeTierNoticeSeen: Boolean = true,
    val features: Map<AiFeature, AiFeatureSettings> = AiFeatureSettings.Adjustable.associateWith(AiFeatureSettings::defaultFor),
    val secondModel: String = AiFeatureSettings.DefaultSecondModel,
    val budgetUsd: Int = AiFeatureSettings.DefaultMonthlyBudgetUsd,
    val prices: PriceTable = PriceTable.Default,
    val pricesChanged: Boolean = false,
    val test: ConnectionTest? = null,
    val usage: MonthUsage? = null,
) {
    /** The free-tier notice is due once: a key is saved, it isn't marked as paid, and I haven't read the notice. */
    val freeTierNoticeDue: Boolean get() = loaded && keyHint != null && !paidTier && !freeTierNoticeSeen
}

/** "Test connection" in Settings → AI. */
sealed interface ConnectionTest {
    data object Running : ConnectionTest

    /** The test made at [at] found [results]: the first model's, then the second model's, if one is set. */
    data class Finished(val results: List<ConnectionResult>, val at: Instant) : ConnectionTest
}

/** A dialog of Settings → AI that a screenshot test can open. */
sealed interface AiSettingsDialog {
    data object Key : AiSettingsDialog
    data object RemoveKey : AiSettingsDialog
    data class Price(val index: Int) : AiSettingsDialog
}

/**
 * Settings → AI: the Gemini key, whether it is on the paid tier, the model and thinking level of each feature, the
 * monthly budget and the prices costs are estimated with (SPEC §6.1–6.2). Gemini is the only provider for now.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiSettingsScreen(
    state: AiSettingsUiState,
    actions: AiSettingsActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenUsage: () -> Unit = {},
    initialDialog: AiSettingsDialog? = null,
) {
    var dialog by remember { mutableStateOf(initialDialog) }
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.ai_settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            SectionTitle(stringResource(R.string.ai_gemini))
            Help(stringResource(R.string.ai_gemini_help))
            KeyLine(state.keyHint, onAdd = { dialog = AiSettingsDialog.Key }, onRemove = { dialog = AiSettingsDialog.RemoveKey })
            if (state.keyHint != null) TestLine(state.test, state.paidTier, actions::testConnection)
            SwitchLine(stringResource(R.string.ai_paid_tier), stringResource(R.string.ai_paid_tier_help), state.paidTier, actions::setPaidTier)
            Divider()

            SectionTitle(stringResource(R.string.ai_models))
            Help(stringResource(R.string.ai_thinking_help))
            if (state.loaded) {
                for (feature in AiFeatureSettings.Adjustable) {
                    FeatureLine(feature, state.features[feature] ?: AiFeatureSettings.defaultFor(feature)) { actions.setFeature(feature, it) }
                }
                SecondModelLine(state.secondModel, actions::setSecondModel)
            }
            Divider()

            SectionTitle(stringResource(R.string.ai_budget))
            if (state.loaded) BudgetField(state.budgetUsd, actions::setBudget)
            Help(stringResource(R.string.ai_budget_help))
            UsageSummary(state, onOpenUsage)
            Divider()

            SectionTitle(stringResource(R.string.ai_prices))
            Help(stringResource(R.string.ai_prices_help))
            state.prices.prices.forEachIndexed { index, price -> PriceLine(price, onEdit = { dialog = AiSettingsDialog.Price(index) }) }
            if (state.pricesChanged) {
                TextButton(onClick = actions::resetPrices, modifier = Modifier.padding(horizontal = 8.dp)) { Text(stringResource(R.string.ai_prices_reset)) }
            }
        }
    }

    when (val open = dialog) {
        AiSettingsDialog.Key -> KeyDialog(onSave = { dialog = null; actions.saveKey(it) }, onDismiss = { dialog = null })
        AiSettingsDialog.RemoveKey -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(stringResource(R.string.ai_key_remove_title)) },
            text = { Text(stringResource(R.string.ai_key_remove_body)) },
            confirmButton = {
                TextButton(onClick = { dialog = null; actions.removeKey() }) { Text(stringResource(R.string.ai_key_remove), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
        is AiSettingsDialog.Price -> state.prices.prices.getOrNull(open.index)?.let { price ->
            PriceDialog(price, onSave = { dialog = null; actions.setPrice(open.index, it) }, onDismiss = { dialog = null })
        }
        null -> if (state.freeTierNoticeDue) {
            AlertDialog(
                onDismissRequest = {}, // read it once, on purpose
                title = { Text(stringResource(R.string.ai_free_notice_title)) },
                text = { Text(stringResource(R.string.ai_free_notice_body)) },
                confirmButton = { TextButton(onClick = actions::freeTierNoticeRead) { Text(stringResource(R.string.ai_free_notice_ok)) } },
                dismissButton = {
                    TextButton(onClick = { actions.setPaidTier(true); actions.freeTierNoticeRead() }) { Text(stringResource(R.string.ai_free_notice_paid)) }
                },
            )
        }
    }
}

@Composable
private fun Help(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
}

@Composable
private fun Divider() = HorizontalDivider(modifier = Modifier.padding(top = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)

/** "Test connection", and what the last test found. */
@Composable
private fun TestLine(test: ConnectionTest?, paidTier: Boolean, onTest: () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        val running = test == ConnectionTest.Running
        OutlinedButton(onClick = onTest, enabled = !running) {
            Text(stringResource(if (running) R.string.ai_testing else R.string.ai_test_connection))
        }
        val finished = test as? ConnectionTest.Finished ?: return@Column
        for (result in finished.results) when (result) {
            is ConnectionResult.Connected -> Text(
                stringResource(R.string.ai_test_ok, "\u2066${result.model}\u2069"),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 4.dp),
            )
            is ConnectionResult.Failed -> {
                Text(
                    // Each model has its own limits: the line says which one it is about.
                    stringResource(R.string.ai_test_failed, "\u2066${result.model}\u2069", aiProblemText(result.problem, result.model, paidTier, finished.at)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 4.dp),
                )
                result.detail?.let {
                    Text(
                        // Google's message keeps its own direction (usually English) inside Persian text.
                        stringResource(R.string.ai_problem_detail, "\u2068$it\u2069"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun KeyLine(hint: String?, onAdd: () -> Unit, onRemove: () -> Unit) {
    // A filled button needs the full margin; text buttons bring their own padding.
    val end = if (hint == null) 16.dp else 8.dp
    Row(modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = end, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = if (hint == null) stringResource(R.string.ai_key_none) else stringResource(R.string.ai_key_saved, "\u2066…$hint\u2069"),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        if (hint == null) {
            Button(onClick = onAdd) { Text(stringResource(R.string.ai_key_add)) }
        } else {
            TextButton(onClick = onAdd) { Text(stringResource(R.string.ai_key_change)) }
            TextButton(onClick = onRemove) { Text(stringResource(R.string.ai_key_remove)) }
        }
    }
}

@Composable
private fun KeyDialog(onSave: (String) -> Unit, onDismiss: () -> Unit) {
    val key = rememberTextFieldState()
    var visible by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ai_key_dialog_title)) },
        text = {
            Column {
                Text(stringResource(R.string.ai_key_dialog_help), style = MaterialTheme.typography.bodyMedium)
                OutlinedSecureTextField(
                    state = key,
                    label = { Text(stringResource(R.string.ai_key_label)) },
                    // Hidden: not even the last character typed shows.
                    textObfuscationMode = if (visible) TextObfuscationMode.Visible else TextObfuscationMode.Hidden,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr),
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                )
                TextButton(onClick = { visible = !visible }) {
                    Text(stringResource(if (visible) R.string.ai_key_hide else R.string.ai_key_show))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(key.text.toString()) }, enabled = key.text.isNotBlank()) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FeatureLine(feature: AiFeature, settings: AiFeatureSettings, onChange: (AiFeatureSettings) -> Unit) {
    Text(
        text = stringResource(if (feature == AiFeature.CheckSentence) R.string.ai_feature_check_sentence else R.string.ai_feature_ask_ai),
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
    )
    // The text lives here while I type; it is stored with every change (blank: the default model).
    var model by remember { mutableStateOf(settings.model) }
    OutlinedTextField(
        value = model,
        onValueChange = {
            model = it
            onChange(settings.copy(model = it))
        },
        label = { Text(stringResource(R.string.ai_model_label)) },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    )
    FlowRow(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.ai_thinking), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        for (level in ThinkingLevel.entries) {
            FilterChip(selected = settings.thinking == level, onClick = { onChange(settings.copy(thinking = level)) }, label = { Text(stringResource(level.labelRes)) })
        }
    }
}

/** The second model (SPEC §6.1): asked instead when the first is busy or slow to start. Blank: none. */
@Composable
private fun SecondModelLine(saved: String, onChange: (String) -> Unit) {
    Text(
        text = stringResource(R.string.ai_second_model),
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
    )
    // The text lives here while I type; it is stored with every change.
    var model by remember { mutableStateOf(saved) }
    OutlinedTextField(
        value = model,
        onValueChange = {
            model = it
            onChange(it)
        },
        label = { Text(stringResource(R.string.ai_model_label)) },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    )
    Help(stringResource(R.string.ai_second_model_help))
}

private val ThinkingLevel.labelRes: Int
    get() = when (this) {
        ThinkingLevel.Low -> R.string.ai_thinking_low
        ThinkingLevel.Medium -> R.string.ai_thinking_medium
        ThinkingLevel.High -> R.string.ai_thinking_high
    }

@Composable
private fun BudgetField(usd: Int, onChange: (Int) -> Unit) {
    var text by remember { mutableStateOf(usd.toString()) }
    OutlinedTextField(
        value = text,
        onValueChange = { typed ->
            text = typed.filter { it.isDigit() }.take(5)
            text.toIntOrNull()?.let(onChange)
        },
        label = { Text(stringResource(R.string.ai_budget_label)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    )
}

/** This month's use in one line, against the budget on the paid tier, with the way to the Usage screen. */
@Composable
private fun UsageSummary(state: AiSettingsUiState, onOpenUsage: () -> Unit) {
    val usage = state.usage ?: return
    val budget = Budget(state.paidTier, state.budgetUsd, usage.paidMicroUsd)
    val spent = usdMicroText(usage.paidMicroUsd)
    val summary = when {
        !state.paidTier -> stringResource(R.string.ai_usage_free, usdMicroText(usage.total.costMicroUsd))
        budget.applies -> stringResource(R.string.ai_usage_of_budget, spent, usdText(budget.usd.toDouble()), localizedNumber(budget.percent))
        else -> stringResource(R.string.ai_usage_paid_no_budget, spent)
    }
    Row(modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(stringResource(R.string.ai_usage_month), style = MaterialTheme.typography.bodyLarge)
            Text(
                summary,
                style = MaterialTheme.typography.bodySmall,
                color = if (budget.usedUp || budget.warning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = onOpenUsage) { Text(stringResource(R.string.ai_usage_see)) }
    }
}

@Composable
private fun PriceLine(price: ModelPrice, onEdit: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(price.model, style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr))
            Text(spanText(price), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                stringResource(R.string.ai_price_line, usdText(price.inputPerMillion), usdText(price.outputPerMillion)),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        IconButton(onClick = onEdit) { Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.ai_price_edit, price.model)) }
    }
}

/** The days a price applies to: "Always", "Until December 31, 2026", "From January 1, 2027", or both. */
@Composable
private fun spanText(price: ModelPrice): String {
    val locale = currentLocale
    fun day(text: String?): String? = text?.let { runCatching { Dates.gregorian(LocalDate.parse(it), locale) }.getOrDefault(it) }
    val from = day(price.from)
    val until = day(price.until)
    return when {
        from != null && until != null -> stringResource(R.string.ai_price_between, from, until)
        from != null -> stringResource(R.string.ai_price_from, from)
        until != null -> stringResource(R.string.ai_price_until, until)
        else -> stringResource(R.string.ai_price_always)
    }
}

@Composable
private fun PriceDialog(price: ModelPrice, onSave: (ModelPrice) -> Unit, onDismiss: () -> Unit) {
    var input by remember { mutableStateOf(price.inputPerMillion.toString()) }
    var output by remember { mutableStateOf(price.outputPerMillion.toString()) }
    var cached by remember { mutableStateOf(price.cachedInputPerMillion?.toString().orEmpty()) }
    var from by remember { mutableStateOf(price.from.orEmpty()) }
    var until by remember { mutableStateOf(price.until.orEmpty()) }
    val edited = editedPrice(price, input, output, cached, from, until)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ai_price_edit_title, price.model)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                @Composable
                fun field(value: String, label: Int, number: Boolean, onChange: (String) -> Unit) = OutlinedTextField(
                    value = value,
                    onValueChange = onChange,
                    label = { Text(stringResource(label)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Decimal else KeyboardType.Ascii),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr),
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                )
                field(input, R.string.ai_price_input, true) { input = it }
                field(output, R.string.ai_price_output, true) { output = it }
                field(cached, R.string.ai_price_cached, true) { cached = it }
                field(from, R.string.ai_price_from_label, false) { from = it }
                field(until, R.string.ai_price_until_label, false) { until = it }
                if (edited == null) {
                    Text(stringResource(R.string.ai_price_invalid), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                }
            }
        },
        confirmButton = { TextButton(onClick = { edited?.let(onSave) }, enabled = edited != null) { Text(stringResource(R.string.action_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** [price] with the typed values, or null if one of them can't be read (blank dates and a blank cached price are allowed). */
internal fun editedPrice(price: ModelPrice, input: String, output: String, cached: String, from: String, until: String): ModelPrice? {
    fun money(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it >= 0 && it.isFinite() }
    fun day(text: String): Pair<Boolean, String?> = when {
        text.isBlank() -> true to null
        else -> try {
            true to LocalDate.parse(text.trim()).toString()
        } catch (_: DateTimeParseException) {
            false to null
        }
    }
    val (fromOk, fromDay) = day(from)
    val (untilOk, untilDay) = day(until)
    if (!fromOk || !untilOk) return null
    if (fromDay != null && untilDay != null && LocalDate.parse(fromDay).isAfter(LocalDate.parse(untilDay))) return null
    return price.copy(
        inputPerMillion = money(input) ?: return null,
        outputPerMillion = money(output) ?: return null,
        cachedInputPerMillion = if (cached.isBlank()) null else money(cached) ?: return null,
        from = fromDay,
        until = untilDay,
    )
}
