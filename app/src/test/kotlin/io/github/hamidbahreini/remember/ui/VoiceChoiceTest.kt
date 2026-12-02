package io.github.hamidbahreini.remember.ui

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.media.MediaFiles
import io.github.hamidbahreini.remember.media.RecordingSoundPlayer
import io.github.hamidbahreini.remember.media.tts.TtsEngine
import io.github.hamidbahreini.remember.media.tts.VoiceStatus
import io.github.hamidbahreini.remember.review.CardAudioPlayer
import io.github.hamidbahreini.remember.review.template.PlayItem
import io.github.hamidbahreini.remember.settings.AppSettings
import io.github.hamidbahreini.remember.settings.LearnerProfile
import io.github.hamidbahreini.remember.settings.ThemeChoice
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** The voice of a language (French from France or from Canada), autoplay, and the other new settings. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class VoiceChoiceTest {
    private class Voice : TtsEngine {
        val installed = mutableSetOf("fr_FR", "en_US")
        val spoken: MutableList<String> = java.util.Collections.synchronizedList(ArrayList())
        // Like a phone: any French voice can read French, but "fr_CA" is only there once Canadian French is installed.
        override suspend fun status(locale: String) = if (installed.any { it.take(2) == locale.take(2) }) VoiceStatus.Ready else VoiceStatus.MissingData
        override suspend fun exactStatus(locale: String) = if (locale in installed) VoiceStatus.Ready else VoiceStatus.MissingData
        override suspend fun speak(text: String, locale: String, rate: Float): Boolean {
            spoken += "$locale: $text"
            return true
        }
        override fun stop() = Unit
    }

    private val voice = Voice()
    private lateinit var settings: AppSettings
    private lateinit var player: CardAudioPlayer

    @Before fun open() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val app = RuntimeEnvironment.getApplication()
        settings = AppSettings(PreferenceDataStoreFactory.create { File(app.cacheDir, "voices-${System.nanoTime()}.preferences_pb") })
        player = CardAudioPlayer(voice, settings, RecordingSoundPlayer(), MediaFiles(app))
    }

    @After fun close() = Dispatchers.resetMain()

    private suspend fun spoken(count: Int): List<String> = withContext(Dispatchers.Default) {
        withTimeout(5_000) { while (voice.spoken.size < count) delay(10) }
        voice.spoken.toList()
    }

    private val bonjour = listOf(PlayItem.Tts("fr_FR", "bonjour"))

    @Test
    fun `French is read with the voice I chose, or with French from France until mine is installed`() = runTest {
        assertEquals("fr_FR", settings.voice(DeckLanguage.French).first()) // the exam's accent is the default
        player.play(bonjour)
        assertEquals(listOf("fr_FR: bonjour"), spoken(1))

        // Canadian French is chosen but not on the phone yet.
        settings.setVoice(DeckLanguage.French, "fr_CA")
        assertEquals("fr_FR", player.voiceFor("fr_FR"))
        player.play(bonjour)
        assertEquals("fr_FR: bonjour", spoken(2).last())

        // Installed: from now on cards are read in Canadian French; English is not touched.
        voice.installed += "fr_CA"
        player.play(bonjour + PlayItem.Tts("en_US", "hello"))
        assertEquals(listOf("fr_CA: bonjour", "en_US: hello"), spoken(4).takeLast(2))

        // A template that names a voice itself keeps it, whatever is chosen.
        settings.setVoice(DeckLanguage.French, "fr_FR")
        assertEquals("fr_CA", player.voiceFor("fr_CA"))
        // A voice that is not one of the language's choices is not stored.
        settings.setVoice(DeckLanguage.French, "de_DE")
        assertEquals("fr_FR", settings.voice(DeckLanguage.French).first())
    }

    @Test
    fun `without autoplay a card stays silent until I tap play`() = runTest {
        player.autoplay(bonjour)
        assertEquals(listOf("fr_FR: bonjour"), spoken(1))
        settings.setAutoplay(false)
        player.autoplay(bonjour)
        player.autoplay(emptyList())
        player.play(listOf(PlayItem.Tts("fr_FR", "merci")))
        assertEquals(listOf("fr_FR: bonjour", "fr_FR: merci"), spoken(2))
    }

    @Test
    fun `the other settings keep what I set, within their limits`() = runTest {
        assertEquals(ThemeChoice.System, settings.theme.first())
        settings.setTheme(ThemeChoice.Dark)
        assertEquals(ThemeChoice.Dark, settings.theme.first())

        assertEquals(4, settings.dayStartHour.first())
        settings.setDayStartHour(30)
        assertEquals(23, settings.dayStartHour.first())

        val profile = LearnerProfile(nativeLanguage = "Persian", alsoExplainInPersian = true, frenchLevel = "A1", englishLevel = "B2")
        settings.setProfile(profile)
        assertEquals(profile, settings.profile.first())
    }
}
