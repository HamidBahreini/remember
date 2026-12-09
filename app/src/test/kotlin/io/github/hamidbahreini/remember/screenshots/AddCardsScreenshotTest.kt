package io.github.hamidbahreini.remember.screenshots

import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.data.interop.CardImportType
import io.github.hamidbahreini.remember.data.interop.ImportPreview
import io.github.hamidbahreini.remember.data.interop.ImportWarning
import io.github.hamidbahreini.remember.data.interop.ImportedBatch
import io.github.hamidbahreini.remember.data.interop.LineProblem
import io.github.hamidbahreini.remember.data.interop.ParsedNote
import io.github.hamidbahreini.remember.data.interop.SkippedNote
import io.github.hamidbahreini.remember.ui.screens.importcards.AddCardsActions
import io.github.hamidbahreini.remember.ui.screens.importcards.AddCardsScreen
import io.github.hamidbahreini.remember.ui.screens.importcards.AddCardsUiState
import io.github.hamidbahreini.remember.ui.screens.importcards.FileProblem
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** "Add cards from text" (SPEC §9.2). A tall screen, so that the whole list is in one image. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h1900dp-420dpi")
class AddCardsScreenshotTest(private val variant: ScreenshotVariant) {

    private fun screen(name: String, state: AddCardsUiState) = captureScreen(name, variant) {
        AddCardsScreen(state = state, actions = object : AddCardsActions {}, onBack = {}, onCopyPrompt = {}, onPaste = {}, onOpenFile = {})
    }

    private val french = AddCardsUiState(loaded = true, deckTitle = "Mots du jour")

    private val answer = """
        ```
        Word | Gender | Meaning | IPA | Sentence | SentenceMeaning | Notes | Level
        l'épicerie | f | grocery store | le.pis.ʁi | Je vais à **l'épicerie** à 14 h 30. | I go to the grocery store at 2:30. | une épicerie | A1
        le lait | m | milk | lə lɛ | Le **lait** coûte 4,99 ${'$'}. | Milk costs ${'$'}4.99. | | A1
        les œufs | | eggs | le.zø | J'achète des **œufs**. | I buy eggs. | | A1
        ```
    """.trimIndent()

    private fun word(line: Int, word: String, gender: String, meaning: String) =
        ParsedNote(line, mapOf("Word" to word, "Gender" to gender, "Meaning" to meaning))

    private val preview = ImportPreview(
        type = CardImportType.FrenchWord,
        notes = listOf(
            word(3, "l'épicerie", "f", "grocery store"),
            word(4, "le lait", "m", "milk"),
            word(5, "les œufs", "", "eggs"),
            word(8, "le fromage", "m", "cheese"),
        ),
        skipped = listOf(SkippedNote.InMyCards(6, "la pomme", "01 La maison et la vie quotidienne"), SkippedNote.Repeated(9, "le lait", 4)),
        problems = listOf(LineProblem.ColumnCount(7, 5, 7)),
        warnings = listOf(ImportWarning.UnusedColumn("Level"), ImportWarning.NoGender(5, "les œufs")),
    )

    @Test
    fun `a French deck, before anything is pasted`() = screen("add_cards_start", french)

    @Test
    fun `Gemini's answer pasted, with notes to add, a line it couldn't read, warnings and notes left out`() =
        screen("add_cards_preview", french.copy(topic = "à l'épicerie", promptCopied = true, text = answer, preview = preview))

    @Test
    fun `the batch is added, with its tag and Undo`() =
        screen("add_cards_added", french.copy(added = ImportedBatch("import-2026-12-09", 1, (1L..12L).toList())))

    @Test
    fun `an English deck, the clipboard was empty`() {
        val types = CardImportType.forLanguage(DeckLanguage.English)
        screen(
            "add_cards_english",
            AddCardsUiState(loaded = true, deckTitle = "Work English", language = DeckLanguage.English, types = types, type = types.first(), topic = "meetings at work", count = "15", clipboardEmpty = true),
        )
    }

    @Test
    fun `a gap sentence answer with nothing to add, and a file that was too big`() = screen(
        "add_cards_nothing",
        french.copy(
            type = CardImportType.Cloze,
            text = "Sure! Here are your gap sentences about the bakery.",
            fileProblem = FileProblem.TooBig,
            preview = ImportPreview(CardImportType.Cloze, emptyList(), emptyList(), emptyList(), emptyList()),
        ),
    )

    @Test
    fun `the prompt pasted instead of Gemini's answer`() = screen(
        "add_cards_pasted_prompt",
        french.copy(
            promptCopied = true,
            text = "Write 20 French vocabulary cards for my flashcard app. Choose a useful everyday topic yourself.\n\n## About me",
            preview = ImportPreview(CardImportType.FrenchWord, emptyList(), emptyList(), emptyList(), emptyList(), isPrompt = true),
        ),
    )

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun variants(): List<ScreenshotVariant> = ScreenshotVariant.all
    }
}
