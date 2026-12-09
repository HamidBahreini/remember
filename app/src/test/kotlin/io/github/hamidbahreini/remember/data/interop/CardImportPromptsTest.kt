package io.github.hamidbahreini.remember.data.interop

import io.github.hamidbahreini.remember.ai.PromptTemplates
import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.data.testDatabase
import io.github.hamidbahreini.remember.settings.LearnerProfile
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** The prompt for the Gemini app (SPEC §9.2): filled in for each deck, and its own format reads back without a problem. */
@RunWith(RobolectricTestRunner::class)
class CardImportPromptsTest {
    private val database: RememberDatabase = testDatabase()
    private val templates = PromptTemplates(RuntimeEnvironment.getApplication(), database.promptOverrideDao())
    private val prompts = CardImportPrompts(templates)

    private val me = LearnerProfile(nativeLanguage = "Persian", frenchLevel = "A1", englishLevel = "B2")
    private val profiles = listOf(me, me.copy(alsoExplainInPersian = true), LearnerProfile())

    @After
    fun close() = database.close()

    private val Variable = Regex("""\{\{[a-z_]+\}\}""")

    private fun offered() = DeckLanguage.entries.flatMap { language -> CardImportType.forLanguage(language).map { language to it } }

    @Test
    fun `every prompt has a version and is filled in completely, with the header line the app reads`() = runBlocking {
        for (name in CardImportPrompts.Templates) assertTrue(name, templates.builtIn(name).version >= 1)
        for ((language, type) in offered()) for (profile in profiles) {
            val text = prompts.prompt(type, language, profile, topic = "", count = 20)
            val values = CardImportPrompts.values(type, language, profile, "", 20)
            val what = "$language $type $profile"
            assertFalse(what, Variable.containsMatchIn(text))
            assertFalse(what, text.contains("\n\n\n"))
            assertTrue(what, text.lines().contains(values.getValue("header")))
            assertTrue(what, text.lines().contains(values.getValue("example")))
            assertTrue(what, text.contains("Write 20 "))
            assertTrue(what, text.contains("code block"))
            assertTrue(what, text.contains("Never use \"|\" inside a field."))
            assertTrue(what, CardImportPrompts.isPrompt(text))
        }
    }

    @Test
    fun `the prompt's own example line reads back as one card, with its header line and without it`() {
        for ((language, type) in offered()) for (profile in profiles) {
            val values = CardImportPrompts.values(type, language, profile, "", 20)
            val what = "$language $type $profile"
            for (text in listOf(values.getValue("header") + "\n" + values.getValue("example"), values.getValue("example"))) {
                assertFalse(what, CardImportPrompts.isPrompt(text))
                val parsed = CardTextParser.parse(text, type)
                assertEquals(what, 1, parsed.notes.size)
                assertTrue("$what: ${parsed.problems}", parsed.problems.isEmpty())
                assertTrue("$what: ${parsed.warnings}", parsed.warnings.isEmpty())
            }
        }
    }

    @Test
    fun `a French deck asks for my level, TEF Canada and Canadian contexts, and nouns with article and gender`() = runBlocking {
        val text = prompts.prompt(CardImportType.FrenchWord, DeckLanguage.French, me, topic = "  à l'épicerie ", count = 30)
        assertTrue(text.contains("Write 30 French vocabulary cards"))
        assertTrue(text.contains("Topic: à l'épicerie."))
        assertTrue(text.contains("My level in French: A1 (CEFR)."))
        assertTrue(text.contains("TEF Canada"))
        assertTrue(text.contains("4,99 $") && text.contains("14 h 30"))
        assertTrue(text.contains("A noun always with its article"))
        assertTrue(text.contains("m or f for every noun, even when the article shows it"))
        assertTrue(text.lines().contains("Word | Gender | Meaning | IPA | Sentence | SentenceMeaning | Notes"))
        assertFalse(text.contains("MeaningFa") || text.contains("Persian"))

        val other = prompts.prompt(CardImportType.FrenchWord, DeckLanguage.French, LearnerProfile(), topic = "", count = 500)
        assertTrue(other.contains("Write 100 French vocabulary cards for my flashcard app. Choose a useful everyday topic yourself."))
        assertTrue(other.contains("My level in French: not given."))
    }

    @Test
    fun `a Persian meaning is asked for only on French Word cards, when I want Persian`() = runBlocking {
        val persian = me.copy(alsoExplainInPersian = true)
        val words = prompts.prompt(CardImportType.FrenchWord, DeckLanguage.French, persian, topic = "", count = 20)
        assertTrue(words.lines().contains("Word | Gender | Meaning | IPA | Sentence | SentenceMeaning | Notes | MeaningFa"))
        assertTrue(words.contains("- MeaningFa: the meaning in Persian, in Persian script."))

        val parsed = CardTextParser.parse(CardImportPrompts.values(CardImportType.FrenchWord, DeckLanguage.French, persian, "", 20).getValue("example"), CardImportType.FrenchWord)
        assertEquals("مدرسه", parsed.notes.single().fields["MeaningFa"])

        val phrases = prompts.prompt(CardImportType.Phrase, DeckLanguage.French, persian, topic = "", count = 20)
        assertFalse(phrases.contains("Persian"))
    }

    @Test
    fun `an English deck asks for meanings in simple English, at my English level`() = runBlocking {
        for (type in CardImportType.forLanguage(DeckLanguage.English)) {
            val text = prompts.prompt(type, DeckLanguage.English, me, topic = "", count = 20)
            assertTrue("$type", text.contains("B2 (CEFR)"))
            assertTrue("$type", text.contains("simple English"))
            assertFalse("$type", text.contains("TEF") || text.contains("French"))
        }
    }
}
