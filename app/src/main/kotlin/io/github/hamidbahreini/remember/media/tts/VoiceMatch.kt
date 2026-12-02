package io.github.hamidbahreini.remember.media.tts

import android.speech.tts.TextToSpeech

/** One voice of the wanted language that an engine lists. A voice that needs the internet is not [installed]. */
internal data class EngineVoice(val country: String, val installed: Boolean)

/** How well an engine can read a language with the voices that are on the phone. */
internal enum class Match {
    /** Not at all: it doesn't know the language, or none of its voices is on the phone. */
    None,

    /** With a voice of the language, but of another country: French from France when Canadian French was asked for. */
    Language,

    /** With a voice of the wanted country. */
    Exact;

    companion object {
        /**
         * @param availability what `TextToSpeech.isLanguageAvailable` answered for the language and country
         * @param country the wanted country ("CA"), or empty if any country will do
         * @param voices the engine's voices of the language; some engines list none at all, and then
         *   [availability] is all there is to go by
         */
        fun of(availability: Int, country: String, voices: List<EngineVoice>): Match {
            if (availability < TextToSpeech.LANG_AVAILABLE) return None
            val countryKnown = country.isEmpty() || availability >= TextToSpeech.LANG_COUNTRY_AVAILABLE
            if (voices.isEmpty()) return if (countryKnown) Exact else Language
            val installed = voices.filter { it.installed }
            return when {
                installed.isEmpty() -> None
                countryKnown && (country.isEmpty() || installed.any { it.country == country }) -> Exact
                else -> Language
            }
        }
    }
}
