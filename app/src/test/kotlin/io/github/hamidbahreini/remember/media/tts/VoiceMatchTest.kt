package io.github.hamidbahreini.remember.media.tts

import android.speech.tts.TextToSpeech.LANG_AVAILABLE
import android.speech.tts.TextToSpeech.LANG_COUNTRY_AVAILABLE
import android.speech.tts.TextToSpeech.LANG_MISSING_DATA
import android.speech.tts.TextToSpeech.LANG_NOT_SUPPORTED
import org.junit.Assert.assertEquals
import org.junit.Test

/** Which engine may read a language, and whether "Canadian French" really is Canadian French. */
class VoiceMatchTest {
    private val france = EngineVoice("FR", installed = true)
    private val canada = EngineVoice("CA", installed = true)
    private val canadaNotOnPhone = EngineVoice("CA", installed = false) // not downloaded, or only over the internet

    @Test
    fun `a voice of the wanted country is an exact match`() {
        assertEquals(Match.Exact, Match.of(LANG_COUNTRY_AVAILABLE, "CA", listOf(france, canada)))
        assertEquals(Match.Exact, Match.of(LANG_COUNTRY_AVAILABLE, "FR", listOf(france)))
        // No country asked for: any installed voice of the language will do.
        assertEquals(Match.Exact, Match.of(LANG_AVAILABLE, "", listOf(canada)))
    }

    @Test
    fun `French from France is not Canadian French, but it can still read French`() {
        // The engine has no Canadian voice at all and says "language only".
        assertEquals(Match.Language, Match.of(LANG_AVAILABLE, "CA", listOf(france)))
        // The engine knows Canadian French, but its voice is not on the phone (or needs the internet).
        assertEquals(Match.Language, Match.of(LANG_COUNTRY_AVAILABLE, "CA", listOf(france, canadaNotOnPhone)))
        // The other way round: only the Canadian voice is installed, and a card asks for France.
        assertEquals(Match.Language, Match.of(LANG_COUNTRY_AVAILABLE, "FR", listOf(EngineVoice("FR", installed = false), canada)))
    }

    @Test
    fun `an engine without an installed voice of the language can't read it`() {
        assertEquals(Match.None, Match.of(LANG_COUNTRY_AVAILABLE, "CA", listOf(canadaNotOnPhone)))
        assertEquals(Match.None, Match.of(LANG_MISSING_DATA, "CA", listOf(canada)))
        assertEquals(Match.None, Match.of(LANG_NOT_SUPPORTED, "FR", emptyList()))
    }

    @Test
    fun `an engine that lists no voices is taken at its word`() {
        assertEquals(Match.Exact, Match.of(LANG_COUNTRY_AVAILABLE, "CA", emptyList()))
        assertEquals(Match.Language, Match.of(LANG_AVAILABLE, "CA", emptyList()))
        assertEquals(Match.Exact, Match.of(LANG_AVAILABLE, "", emptyList()))
    }
}
