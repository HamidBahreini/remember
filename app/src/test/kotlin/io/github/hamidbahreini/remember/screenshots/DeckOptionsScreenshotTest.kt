package io.github.hamidbahreini.remember.screenshots

import io.github.hamidbahreini.remember.ui.screens.deckoptions.DeckOptionsScreen
import io.github.hamidbahreini.remember.ui.screens.deckoptions.DeckOptionsUiState
import io.github.hamidbahreini.remember.ui.screens.deckoptions.PresetField
import io.github.hamidbahreini.remember.ui.screens.deckoptions.PresetForm
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A very tall screen, so the whole form is in one image. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h2000dp-420dpi")
class DeckOptionsScreenshotTest(private val variant: ScreenshotVariant) {
    private val french = HomeSamples.presets.first { it.name == "Français" }
    private val state = DeckOptionsUiState(
        deckTitle = "Français › Verbes", presets = HomeSamples.presets, presetId = french.id, sharedWith = listOf("Français"), form = PresetForm.from(french),
    )

    private fun options(name: String, state: DeckOptionsUiState) = captureScreen(name, variant) {
        DeckOptionsScreen(state = state, onSelectPreset = {}, onEdit = {}, onSave = {}, onSaveOnlyForThisDeck = {}, onBack = {})
    }

    @Test
    fun `options of a deck that shares its preset`() = options("deck_options", state)

    @Test
    fun `options with wrong values`() = options(
        "deck_options_errors",
        state.copy(
            sharedWith = emptyList(), changed = true, nameTaken = true,
            form = state.form!!.copy(newPerDay = "lots", retentionPercent = "50", learningSteps = "1x"),
            wrongFields = setOf(PresetField.NewPerDay, PresetField.Retention, PresetField.LearningSteps),
        ),
    )

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun variants(): List<ScreenshotVariant> = ScreenshotVariant.all
    }
}
