package io.github.hamidbahreini.remember.settings

import io.github.hamidbahreini.remember.data.entities.DeckLanguage

/** Light or dark screens: as the phone says, or always one of them. */
enum class ThemeChoice(val code: String) {
    System("system"),
    Light("light"),
    Dark("dark"),
    ;

    companion object {
        fun of(code: String?): ThemeChoice = entries.firstOrNull { it.code == code } ?: System
    }
}

/**
 * The voices a language can be read in (SPEC §5.5). The first one is the default: French from France,
 * because that is the accent of the TEF exam; Canadian French is there to train the ear for it.
 */
object Voices {
    private val choices = mapOf(
        DeckLanguage.French to listOf("fr_FR", "fr_CA"),
        DeckLanguage.English to listOf("en_US", "en_GB"),
    )

    /** The languages with a choice of voice. */
    val Languages: List<DeckLanguage> = choices.keys.toList()

    fun of(language: DeckLanguage): List<String> = choices[language].orEmpty()

    fun defaultFor(language: DeckLanguage): String = choices[language]?.first() ?: language.ttsLocale

    /** [stored] if it is one of the language's voices, else the default. */
    fun valid(language: DeckLanguage, stored: String?): String = stored?.takeIf { it in of(language) } ?: defaultFor(language)
}

/**
 * What I say about myself (SPEC §2). Only on this phone; the AI features (from Phase 3 on) put it into their
 * prompts, nothing else uses it yet.
 *
 * @property frenchLevel, englishLevel a CEFR level ("A1" … "C2"), or "" if I haven't said
 */
data class LearnerProfile(
    val nativeLanguage: String = "",
    val alsoExplainInPersian: Boolean = false,
    val frenchLevel: String = "",
    val englishLevel: String = "",
) {
    companion object {
        val Levels = listOf("A1", "A2", "B1", "B2", "C1", "C2")
    }
}
