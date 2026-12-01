package io.github.hamidbahreini.remember.screenshots

import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.data.entities.FieldDirection
import io.github.hamidbahreini.remember.ui.screens.browse.BrowseActions
import io.github.hamidbahreini.remember.ui.screens.browse.BrowseDialog
import io.github.hamidbahreini.remember.ui.screens.browse.BrowseFilter
import io.github.hamidbahreini.remember.ui.screens.browse.BrowseRow
import io.github.hamidbahreini.remember.ui.screens.browse.BrowseScreen
import io.github.hamidbahreini.remember.ui.screens.browse.BrowseUiState
import io.github.hamidbahreini.remember.data.entities.CardFlag
import io.github.hamidbahreini.remember.ui.screens.browse.NoteStatus
import io.github.hamidbahreini.remember.ui.screens.browse.StateFilter
import io.github.hamidbahreini.remember.ui.screens.editor.DeckChoice
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode


@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = RobolectricDeviceQualifiers.Pixel7)
class BrowseScreenshotTest(private val variant: ScreenshotVariant) {
    private val decks = listOf(
        DeckChoice(1, "English", DeckLanguage.English),
        DeckChoice(2, "Français", DeckLanguage.French),
        DeckChoice(3, "Français › Grammaire › 01 être & avoir (présent)", DeckLanguage.French),
    )
    private val lesson = "01 être & avoir (présent)"
    private fun row(id: Long, title: String, subtitle: String, deck: String, status: NoteStatus, cards: Int = 2, suspended: Int = 0, flag: CardFlag? = null, tags: List<String> = emptyList(), subtitleDirection: FieldDirection = FieldDirection.Ltr) =
        BrowseRow(id, title, FieldDirection.Ltr, subtitle, subtitleDirection, deck, status, cards, suspended, flag, tags)

    private val rows = listOf(
        row(1, "la pomme", "apple", "Français", NoteStatus.New, tags = listOf("food")),
        row(2, "le chat", "cat", "Français", NoteStatus.Due(0), flag = CardFlag.Red),
        row(3, "Je [suis] étudiant.", "I am a student.", lesson, NoteStatus.Due(1), cards = 1),
        row(4, "nous avons", "we have", lesson, NoteStatus.Due(12), suspended = 1, flag = CardFlag.Blue),
        row(5, "ils sont", "they are", lesson, NoteStatus.Suspended, suspended = 2),
        row(6, "the weather", "هوا", "English", NoteStatus.Due(3), subtitleDirection = FieldDirection.Auto),
    )
    private val listed = BrowseUiState(loading = false, rows = rows, totalNotes = 64, decks = decks, tags = listOf("food", "lesson-fr-g01"))

    private fun browse(name: String, state: BrowseUiState, dialog: BrowseDialog? = null) = captureScreen(name, variant) {
        BrowseScreen(state = state, actions = object : BrowseActions {}, onOpenNote = {}, onBack = {}, initialDialog = dialog)
    }

    @Test
    fun `the list`() = browse("browse_list", listed)

    @Test
    fun `filtered by deck`() = browse("browse_filtered", listed.copy(rows = rows.filter { it.deck == lesson }, filter = BrowseFilter(deckId = 3, state = StateFilter.Review)))

    @Test
    fun `nothing matches`() = browse("browse_no_match", listed.copy(rows = emptyList(), filter = BrowseFilter(text = "xyz", addedToday = true)))

    @Test
    fun `selecting notes`() = browse("browse_selecting", listed.copy(selected = setOf(2L, 4L)))

    @Test
    fun `asking before deleting`() = browse("browse_delete", listed.copy(selected = setOf(2L, 4L)), BrowseDialog.Delete)

    @Test
    fun `choosing a flag`() = browse("browse_flag", listed.copy(selected = setOf(1L)), BrowseDialog.Flag)

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun variants(): List<ScreenshotVariant> = ScreenshotVariant.all
    }
}
