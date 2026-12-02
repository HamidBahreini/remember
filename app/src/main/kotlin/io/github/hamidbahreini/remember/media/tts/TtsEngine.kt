package io.github.hamidbahreini.remember.media.tts

/** Whether the phone can read a language aloud. */
enum class VoiceStatus {
    /** A voice for the language is installed and works. */
    Ready,

    /** An engine knows the language, but its voice data is not on the phone yet. */
    MissingData,

    /** No text-to-speech engine on the phone offers the language. */
    NotSupported,
}

/**
 * Reads text aloud (SPEC §3). The Android implementation uses the phone's own text-to-speech engines,
 * so it works offline once a voice is installed.
 *
 * A locale is written like in card templates: "fr_FR", "en_US"; "und" means the phone's default voice.
 */
interface TtsEngine {
    /** Whether [locale]'s language can be read at all: any installed voice of the language counts, whatever its country. */
    suspend fun status(locale: String): VoiceStatus

    /**
     * Whether a voice of exactly this language and country is on the phone ("fr_CA": Canadian French, not
     * just any French) and works offline. This is what the choice of a voice in Settings goes by.
     */
    suspend fun exactStatus(locale: String): VoiceStatus = status(locale)

    /**
     * The name of the speech engine that offers this voice for download ("Speech Recognition and Synthesis
     * from Google"), as the phone's settings show it; null if the voice is installed or no engine offers it.
     * A phone can have several engines, and the voice must be installed in the one that has it.
     */
    suspend fun offeredBy(locale: String): String? = null

    /**
     * Reads [text] aloud and returns when it has been spoken (or stopped).
     * @param rate the speed: 1.0 is the voice's normal speed, 0.5 half as fast. The phone's own
     *   speech-rate and pitch settings are never used (see `SpeechSpeed`).
     * @return false if it could not be spoken, for example because no voice is installed
     */
    suspend fun speak(text: String, locale: String, rate: Float = 1f): Boolean

    /** Stops speaking at once. */
    fun stop()
}
