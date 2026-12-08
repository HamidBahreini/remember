package io.github.hamidbahreini.remember.ai

import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.review.template.HtmlSanitizer
import io.github.hamidbahreini.remember.settings.LearnerProfile
import javax.inject.Inject
import javax.inject.Singleton

/** What a chat about a card knows about it: its deck and its fields, in the note type's order. */
data class CardContext(val deck: String, val language: DeckLanguage, val fields: List<Pair<String, String>>)

/** Ask AI's quick actions (SPEC §6.4), each a template of its own. "Is my sentence correct?" is [Prompts.checkSentence]. */
enum class QuickAction(val template: String) {
    Explain("action_explain"),
    MoreExamples("action_examples"),
    CompareEnglish("action_compare_english"),
    ComparePersian("action_compare_persian"),
    MemoryHook("action_memory_hook"),
}

/** "Is my sentence correct?" split for the screen: the [hint] shown at once, the [answer] kept for "Show answer". */
data class SentenceCheck(val hint: String, val answer: String?)

/**
 * The prompts of Ask AI (SPEC §6.3, §8), filled in from the templates: the learner profile (§2) in every one, with
 * the support language (English) and whether a Persian line is wanted; no template names a language for explanations
 * itself.
 */
@Singleton
class Prompts @Inject constructor(private val templates: PromptTemplates) {

    /** The instructions for an Ask AI chat, about [card] or (without one) a general chat. */
    suspend fun askAi(profile: LearnerProfile, card: CardContext?): String = templates.get(AskAi).render(values(profile, card))

    /** The instructions for "Is my sentence correct?": a hint first, then [AnswerMarker], then the answer. */
    suspend fun checkSentence(profile: LearnerProfile, card: CardContext?): String =
        templates.get(CheckSentence).render(values(profile, card) + mapOf("language" to languageToCheck(card), "answer_marker" to AnswerMarker))

    /** What a quick action asks, as my message in the chat. */
    suspend fun quickAction(action: QuickAction, profile: LearnerProfile): String = templates.get(action.template).render(values(profile, card = null))

    companion object {
        const val AskAi = "ask_ai"
        const val CheckSentence = "check_sentence"

        /** Every template of the app, for the prompt editor and the tests. */
        val All: List<String> = listOf(AskAi, CheckSentence) + QuickAction.entries.map { it.template }

        /** The language explanations are in (SPEC §2): English for now. */
        const val SupportLanguage = "English"

        /** The line between the hint and the answer of "Is my sentence correct?". */
        const val AnswerMarker = "===ANSWER==="

        /** The longest text of one field the prompt carries; a longer field is cut. */
        private const val MaxFieldCharacters = 1500

        private const val NotGiven = "not given"

        /** SPEC §2: the known difficulties of Persian speakers learning French. */
        private const val PersianSpeakerDifficulties =
            "the front rounded vowels /y ø œ/, nasal vowels, liaison and enchaînement, spelling-to-sound rules, " +
                "grammatical gender and articles (Persian has neither), verb conjugation (passé composé or imparfait, " +
                "the subjonctif), and listening to fast connected speech"

        private val Sound = Regex("""\[sound:[^\]]*\]""")

        internal fun values(profile: LearnerProfile, card: CardContext?): Map<String, String> = mapOf(
            "learner_profile" to profileText(profile),
            "support_language" to SupportLanguage,
            "persian_rule" to persianRule(profile),
            "card_context" to (card?.let(::cardText) ?: ""),
        )

        internal fun profileText(profile: LearnerProfile): String = buildList {
            add("- Native language: ${profile.nativeLanguage.trim().ifEmpty { NotGiven }}")
            add("- French level (CEFR): ${profile.frenchLevel.ifEmpty { NotGiven }}")
            add("- English level (CEFR): ${profile.englishLevel.ifEmpty { NotGiven }}")
            add("- Explanations: in $SupportLanguage" + if (profile.alsoExplainInPersian) ", each followed by one short line in Persian." else ".")
            if (speaksPersian(profile)) add("- Known difficulties of Persian speakers learning French: $PersianSpeakerDifficulties.")
        }.joinToString("\n")

        private fun persianRule(profile: LearnerProfile): String =
            if (profile.alsoExplainInPersian) {
                "After each explanation, add one short line in Persian, in Persian script, that says the same."
            } else {
                "Don't write in Persian unless the learner asks for it."
            }

        private fun speaksPersian(profile: LearnerProfile): Boolean {
            val native = profile.nativeLanguage.lowercase()
            return listOf("persian", "farsi", "فارسی", "پارسی").any { it in native }
        }

        internal fun cardText(card: CardContext): String = buildString {
            append("\n## The card\n")
            append("The learner's questions are about this card unless they say otherwise.\n")
            append("- Deck: ${card.deck} (${languageName(card.language)})")
            for ((name, value) in card.fields) {
                val text = HtmlSanitizer.plainText(Sound.replace(value, " ")).take(MaxFieldCharacters)
                if (text.isNotEmpty()) append("\n- $name: $text")
            }
        }

        private fun languageName(language: DeckLanguage) = when (language) {
            DeckLanguage.French -> "French"
            DeckLanguage.English -> "English"
            DeckLanguage.Other -> "language not set"
        }

        private fun languageToCheck(card: CardContext?) = when (card?.language) {
            DeckLanguage.French -> "French"
            DeckLanguage.English -> "English"
            else -> "French or English (find out which)"
        }

        /**
         * The marker as the prompt asks for it, and as a model sometimes writes it: gemini-3.5-flash-lite once wrote
         * "===ANSWERS===" (the model comparison, 2026-12-08), and the whole answer then showed as the hint.
         */
        private val MarkerPattern = Regex("""===\s*ANSWERS?\s*===""")
        private val MarkerSpellings = listOf(AnswerMarker, "===ANSWERS===")

        /** Splits a finished "Is my sentence correct?" answer; without the marker, all of it is the hint. */
        fun splitCheck(text: String): SentenceCheck {
            val marker = MarkerPattern.find(text) ?: return SentenceCheck(text.trim(), null)
            return SentenceCheck(text.substring(0, marker.range.first).trim(), text.substring(marker.range.last + 1).trim().ifEmpty { null })
        }

        /**
         * The part of a "Is my sentence correct?" answer to show while it is still arriving: everything before the
         * marker, and never the start of a marker that is still arriving.
         */
        fun hintSoFar(text: String): String {
            MarkerPattern.find(text)?.let { return text.substring(0, it.range.first).trimEnd() }
            for (spelling in MarkerSpellings) {
                for (length in spelling.length - 1 downTo 1) {
                    if (text.endsWith(spelling.substring(0, length))) return text.dropLast(length).trimEnd()
                }
            }
            return text
        }
    }
}
