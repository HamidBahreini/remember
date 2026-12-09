package io.github.hamidbahreini.remember.data.interop

import io.github.hamidbahreini.remember.ai.PromptTemplates
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.settings.LearnerProfile
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The prompt I give the Gemini app (or another chatbot) to write cards I can paste (SPEC §9.2). It is always in
 * English; its header line comes from [CardImportType.columns], so the prompt and the reading of the answer agree.
 */
@Singleton
class CardImportPrompts @Inject constructor(private val templates: PromptTemplates) {

    suspend fun prompt(type: CardImportType, language: DeckLanguage, profile: LearnerProfile, topic: String, count: Int): String =
        templates.get(type.template).render(values(type, language, profile, topic, count))

    companion object {
        const val DefaultCount = 20
        const val MaxCount = 100

        /** Lines every prompt has and an answer doesn't: the prompt itself was pasted instead of Gemini's answer. */
        private val PromptMarkers = listOf("## The format", "Write nothing else inside the code block.")

        fun isPrompt(text: String): Boolean = PromptMarkers.all { it in text }

        /** The templates of this prompt, for the tests. */
        val Templates: List<String> = CardImportType.entries.map { it.template }.distinct()

        internal fun values(type: CardImportType, language: DeckLanguage, profile: LearnerProfile, topic: String, count: Int): Map<String, String> {
            val persian = type == CardImportType.FrenchWord && profile.alsoExplainInPersian
            val columns = if (persian) type.columns else type.columns.take(type.minColumns)
            return mapOf(
                "count" to count.coerceIn(1, MaxCount).toString(),
                "topic_line" to if (topic.isBlank()) "Choose a useful everyday topic yourself." else "Topic: ${topic.trim()}.",
                "language" to languageName(language),
                "level" to level(language, profile),
                "meaning_rule" to meaningRule(language),
                "context_rule" to contextRule(language),
                "header" to columns.joinToString(" | ") { it.field },
                "persian_rule" to if (persian) "\n- MeaningFa: the meaning in Persian, in Persian script." else "",
                "gap_meaning_rule" to if (language == DeckLanguage.English) {
                    "what the hidden words mean, in simple English."
                } else {
                    "the whole sentence in English."
                },
                "situation_rule" to if (language == DeckLanguage.English) {
                    "a short everyday situation, or what I want to say in it, in simple English."
                } else {
                    "in English, a short everyday situation, or what I want to say in it."
                },
                "back_rule" to if (language == DeckLanguage.English) {
                    "its meaning in simple English, then a short example sentence."
                } else {
                    "its meaning in English, then a short example sentence in ${languageName(language)}."
                },
                "example" to example(type, language) + if (persian) " | مدرسه" else "",
            )
        }

        private fun languageName(language: DeckLanguage) = when (language) {
            DeckLanguage.French -> "French"
            DeckLanguage.English -> "English"
            DeckLanguage.Other -> "the language I am learning"
        }

        private fun level(language: DeckLanguage, profile: LearnerProfile): String {
            val cefr = when (language) {
                DeckLanguage.French -> profile.frenchLevel
                DeckLanguage.English -> profile.englishLevel
                DeckLanguage.Other -> ""
            }
            return if (cefr.isBlank()) "not given" else "$cefr (CEFR)"
        }

        private fun meaningRule(language: DeckLanguage) = when (language) {
            DeckLanguage.English -> "Meanings and explanations in simple English: easier words than the ones I learn."
            else -> "Meanings and explanations in English, short and plain."
        }

        private fun contextRule(language: DeckLanguage) = when (language) {
            DeckLanguage.French ->
                "Standard French, as in the TEF Canada exam, with Canadian contexts where they are natural (prices like 4,99 \$, times like 14 h 30). Where Québec usage differs, say so in a note."
            DeckLanguage.English -> "Natural, current English as it is spoken in Canada, at home, at work and in services."
            DeckLanguage.Other -> "Natural, current usage."
        }

        /** One line as the answer should have it, so the chatbot sees the format. */
        private fun example(type: CardImportType, language: DeckLanguage): String = when (type) {
            CardImportType.FrenchWord -> "l'école | f | school | le.kɔl | Ma fille va à **l'école** à 8 h. | My daughter goes to school at 8. | l' hides the gender: une école."
            CardImportType.Cloze -> if (language == DeckLanguage.English) {
                "I'll {{c1::look into}} it tomorrow. | find out more about it, check it | A phrasal verb: look into something."
            } else {
                "Le pain {{c1::coûte}} 4,99 \$. | The bread costs \$4.99. | coûter: to cost."
            }
            CardImportType.Phrase -> if (language == DeckLanguage.English) {
                "You didn't hear what your colleague said in a meeting. | Sorry, could you say that again? | Sorry, I didn't catch that. | Polite and common at work."
            } else {
                "You ask the baker how much the bread is. | Combien coûte le pain ? | C'est combien, le pain ? | The second one is more informal."
            }
            CardImportType.Basic, CardImportType.BasicReverse -> if (language == DeckLanguage.English) {
                "to run out of | to have none left: We've run out of milk."
            } else {
                "le dépanneur | a corner store (Québec): Je vais au **dépanneur**."
            }
        }
    }
}
