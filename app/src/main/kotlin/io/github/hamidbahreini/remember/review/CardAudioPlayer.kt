package io.github.hamidbahreini.remember.review

import io.github.hamidbahreini.remember.media.MediaFiles
import io.github.hamidbahreini.remember.media.sound.SoundPlayer
import io.github.hamidbahreini.remember.media.tts.TtsEngine
import io.github.hamidbahreini.remember.media.tts.VoiceStatus
import io.github.hamidbahreini.remember.review.template.PlayItem
import io.github.hamidbahreini.remember.settings.AppSettings
import io.github.hamidbahreini.remember.settings.SpeechSpeed
import io.github.hamidbahreini.remember.settings.Voices
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Plays the audio of a card or a deck introduction: the items one after the other.
 * Starting something new stops what was playing. Everything the app reads aloud goes through here,
 * so the speech speed from Settings applies everywhere (cards, lesson introductions, later the tutor).
 *
 * Read-aloud items use the phone's text-to-speech; files (my recordings) are played as they are, at 1.0×.
 * The 🐢 button plays both at [SpeechSpeed.Slow].
 */
@Singleton
class CardAudioPlayer @Inject constructor(
    private val tts: TtsEngine,
    private val settings: AppSettings,
    private val sound: SoundPlayer,
    private val media: MediaFiles,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var playing: Job? = null

    /**
     * @param slow the 🐢 button: [SpeechSpeed.Slow] instead of the speed from Settings
     * @param then a recording to play after the items, at its own speed: my attempt, right after the model
     *   audio ("Record and compare")
     */
    fun play(items: List<PlayItem>, slow: Boolean = false, then: File? = null) {
        stop()
        if (items.isEmpty() && then == null) return
        playing = scope.launch { playAll(items, slow, then) }
    }

    private suspend fun playAll(items: List<PlayItem>, slow: Boolean, then: File?) {
        for (item in items) {
            when (item) {
                is PlayItem.Tts -> tts.speak(item.text, voiceFor(item.locale), SpeechSpeed.rate(speedFor(item.locale, slow)))
                is PlayItem.File -> sound.play(File(media.directory, item.fileName), if (slow) SpeechSpeed.rate(SpeechSpeed.Slow) else 1f)
            }
        }
        if (then != null) sound.play(then, 1f)
    }

    /**
     * Reads [text] at exactly [percent] speed, for "Play sample" in Settings.
     * [onDone] learns whether it could be spoken (false: no voice for the language).
     */
    /** Plays a card's audio by itself when the card or its answer appears, unless autoplay is turned off in Settings. */
    fun autoplay(items: List<PlayItem>) {
        stop()
        if (items.isEmpty()) return
        playing = scope.launch { if (settings.autoplay.first()) playAll(items, slow = false, then = null) }
    }

    /**
     * The voice that reads [locale]. The app's default voice of a language (fr_FR, en_US) stands for "the voice
     * I chose for that language" (Settings → Voices); if the chosen one is not installed, the default reads.
     * A template that names another voice itself (`{{tts fr_CA:Word}}`) keeps it.
     */
    suspend fun voiceFor(locale: String): String {
        val language = SpeechSpeed.languageOf(locale) ?: return locale
        if (locale != Voices.defaultFor(language)) return locale
        val chosen = settings.voice(language).first()
        return if (chosen == locale || tts.exactStatus(chosen) == VoiceStatus.Ready) chosen else locale
    }

    fun playSample(text: String, locale: String, percent: Int, onDone: (spoken: Boolean) -> Unit) {
        stop()
        playing = scope.launch { onDone(tts.speak(text, locale, SpeechSpeed.rate(percent))) }
    }

    fun stop() {
        playing?.cancel()
        playing = null
        tts.stop()
        sound.stop()
    }

    private suspend fun speedFor(locale: String, slow: Boolean): Int {
        val normal = SpeechSpeed.languageOf(locale)?.let { settings.speechSpeed(it).first() } ?: 100
        return if (slow) minOf(SpeechSpeed.Slow, normal) else normal
    }
}
