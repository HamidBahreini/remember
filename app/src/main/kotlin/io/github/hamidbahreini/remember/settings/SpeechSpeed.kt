package io.github.hamidbahreini.remember.settings

import io.github.hamidbahreini.remember.data.entities.DeckLanguage

/**
 * How fast the phone reads aloud, in percent of the voice's normal speed (SPEC §5.5).
 *
 * The app always tells the voice its speed itself. It never relies on the phone's own speech-rate
 * setting, which on my phone was 3.05× and made every word far too fast.
 */
object SpeechSpeed {
    const val Min = 50
    const val Max = 150

    /** The slider moves in steps of 0.1×. */
    const val Step = 10

    /** The 🐢 buttons: 0.6×, or the normal speed if that is even slower. */
    const val Slow = 60

    /** The languages that have their own speed in Settings. Any other language is read at 1.0×. */
    val Adjustable = listOf(DeckLanguage.French, DeckLanguage.English)

    fun defaultFor(language: DeckLanguage): Int = when (language) {
        DeckLanguage.French -> 85
        else -> 100
    }

    /** The language whose speed applies to a TTS locale: "fr_FR" → French; "und" or unknown → null. */
    fun languageOf(locale: String): DeckLanguage? {
        val code = locale.substringBefore('_').substringBefore('-')
        return Adjustable.firstOrNull { it.code.equals(code, ignoreCase = true) }
    }

    /** A value from the slider, rounded to the nearest step and kept within [Min]..[Max]. */
    fun snap(percent: Float): Int = (Math.round(percent / Step) * Step).coerceIn(Min, Max)

    /** The speed the voice is given: 85 → 0.85. */
    fun rate(percent: Int): Float = percent / 100f
}
