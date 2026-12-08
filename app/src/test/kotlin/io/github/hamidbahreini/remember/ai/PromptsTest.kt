package io.github.hamidbahreini.remember.ai

import io.github.hamidbahreini.remember.data.TestNow
import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.data.entities.PromptOverrideEntity
import io.github.hamidbahreini.remember.data.testDatabase
import io.github.hamidbahreini.remember.settings.LearnerProfile
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** The prompt templates (SPEC §6.3) and what they ask of the AI (SPEC §8). */
@RunWith(RobolectricTestRunner::class)
class PromptsTest {
    private val database: RememberDatabase = testDatabase()
    private val templates = PromptTemplates(RuntimeEnvironment.getApplication(), database.promptOverrideDao())
    private val prompts = Prompts(templates)

    private val profile = LearnerProfile(nativeLanguage = "Persian", frenchLevel = "A2", englishLevel = "B2")
    private val card = CardContext(
        deck = "Mots du jour",
        language = DeckLanguage.French,
        fields = listOf(
            "Front" to "<b>la pomme</b>&nbsp;[sound:pomme.mp3]",
            "Back" to "apple<br>a fruit",
            "Notes" to "",
        ),
    )

    @After
    fun close() = database.close()

    @Test
    fun `every template of the app has a version and is filled in completely`() = runBlocking {
        for (name in Prompts.All) {
            val template = templates.builtIn(name)
            assertTrue(name, template.version >= 1)
        }
        val filled = listOf(
            prompts.askAi(profile, card),
            prompts.askAi(profile, null),
            prompts.checkSentence(profile, card),
            prompts.checkSentence(profile.copy(alsoExplainInPersian = true), null),
        ) + QuickAction.entries.map { prompts.quickAction(it, profile) }
        filled.forEach { text ->
            assertFalse(text, text.contains("{{"))
            assertFalse(text, text.contains("---"))
        }
    }

    @Test
    fun `explanations are in English by default, with a Persian line only when I asked for one`() = runBlocking {
        val english = prompts.askAi(profile, null)
        assertTrue(english.contains("Explain in English"))
        assertTrue(english.contains("Don't write in Persian unless the learner asks for it."))
        assertTrue(english.contains("- Explanations: in English."))

        val withPersian = prompts.askAi(profile.copy(alsoExplainInPersian = true), null)
        assertTrue(withPersian.contains("add one short line in Persian"))
        assertTrue(withPersian.contains("each followed by one short line in Persian"))
        assertFalse(withPersian.contains("Don't write in Persian"))
    }

    @Test
    fun `the profile gives the levels, and the known difficulties of Persian speakers to them only`() {
        val persian = Prompts.profileText(profile)
        assertTrue(persian.contains("- Native language: Persian"))
        assertTrue(persian.contains("- French level (CEFR): A2"))
        assertTrue(persian.contains("- English level (CEFR): B2"))
        assertTrue(persian.contains("nasal vowels"))
        assertTrue(Prompts.profileText(profile.copy(nativeLanguage = "فارسی")).contains("nasal vowels"))

        val empty = Prompts.profileText(LearnerProfile())
        assertTrue(empty.contains("- Native language: not given"))
        assertTrue(empty.contains("- French level (CEFR): not given"))
        assertFalse(empty.contains("nasal vowels"))
        assertFalse(Prompts.profileText(profile.copy(nativeLanguage = "Spanish")).contains("nasal vowels"))
    }

    @Test
    fun `a card chat carries the card as plain text, a general chat carries none`() = runBlocking {
        val about = prompts.askAi(profile, card)
        assertTrue(about.contains("- Deck: Mots du jour (French)"))
        assertTrue(about.contains("- Front: la pomme"))
        assertTrue(about.contains("- Back: apple a fruit"))
        listOf("<b>", "&nbsp;", "[sound:", "- Notes:").forEach { assertFalse(it, about.contains(it)) }

        assertFalse(prompts.askAi(profile, null).contains("## The card"))
    }

    @Test
    fun `both system prompts carry the teaching rules`() = runBlocking {
        for (text in listOf(prompts.askAi(profile, card), prompts.checkSentence(profile, card))) {
            listOf("TEF Canada", "Québec", "false friend", "article", "Don't invent").forEach { assertTrue(it, text.contains(it)) }
        }
        val ask = prompts.askAi(profile, card)
        listOf("cognates", "don't rewrite it for them", "unofficial estimate").forEach { assertTrue(it, ask.contains(it)) }
    }

    @Test
    fun `checking a sentence asks for a hint first and the answer after the marker`() = runBlocking {
        val check = prompts.checkSentence(profile, card)
        assertTrue(check.contains("the learner wrote in French."))
        assertTrue(check.contains("contains only ${Prompts.AnswerMarker}"))
        assertTrue(check.contains("Don't write the corrected words or the corrected sentence in part 1."))
        assertTrue(check.contains("\"Show answer\""))
        assertTrue(prompts.checkSentence(profile, card.copy(language = DeckLanguage.English)).contains("the learner wrote in English."))
        assertTrue(prompts.checkSentence(profile, null).contains("the learner wrote in French or English (find out which)."))
    }

    @Test
    fun `an answer is split at the marker, also while it is still arriving`() {
        val marker = Prompts.AnswerMarker
        assertEquals(SentenceCheck("Look at « allé ».", "**Je suis allée à la plage.**"), Prompts.splitCheck("Look at « allé ».\n$marker\n**Je suis allée à la plage.**"))
        assertEquals(SentenceCheck("All of it.", null), Prompts.splitCheck("All of it."))
        assertNull(Prompts.splitCheck("Correct.\n$marker\n").answer)

        assertEquals("Look at « allé ».", Prompts.hintSoFar("Look at « allé ».\n===ANS"))
        assertEquals("Look at « allé ».", Prompts.hintSoFar("Look at « allé ».\n$marker\n**Je suis"))
        assertEquals("Look at", Prompts.hintSoFar("Look at"))
    }

    @Test
    fun `a marker written as ANSWERS splits the answer too`() {
        // gemini-3.5-flash-lite wrote it so once (the model comparison, 2026-12-08).
        assertEquals(SentenceCheck("Your sentence is correct!", "**Nous sommes allés à la plage.**"), Prompts.splitCheck("Your sentence is correct!\n===ANSWERS===\n**Nous sommes allés à la plage.**"))
        assertEquals("Your sentence is correct!", Prompts.hintSoFar("Your sentence is correct!\n===ANSWERS"))
        assertEquals("Your sentence is correct!", Prompts.hintSoFar("Your sentence is correct!\n===ANSWERS===\n**Nous"))
        assertEquals("Use === for a heading", Prompts.hintSoFar("Use === for a heading"))
    }

    @Test
    fun `my edited template is used instead of the app's own`() = runBlocking {
        database.promptOverrideDao().upsert(PromptOverrideEntity(name = Prompts.AskAi, baseVersion = 1, content = "Mine, in {{support_language}}.", updatedAt = TestNow))
        assertEquals("Mine, in English.", prompts.askAi(profile, card))
        assertTrue(templates.builtIn(Prompts.AskAi).body.contains("TEF Canada"))
    }

    @Test
    fun `a template without a version isn't read, and a missing value is an error`() {
        assertNull(PromptTemplate.parse("x", "No header {{a}}"))
        val template = PromptTemplate.parse("x", "---\nversion: 3\n---\nHello {{name}}, in {{ support_language }}.\n")!!
        assertEquals(3, template.version)
        assertEquals(listOf("name", "support_language"), template.variables)
        assertEquals("Hello Ana, in English.", template.render(mapOf("name" to "Ana", "support_language" to "English")))
        val error = runCatching { template.render(mapOf("name" to "Ana")) }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }
}
