package io.github.hamidbahreini.remember.review

import io.github.hamidbahreini.remember.media.tts.TtsEngine
import io.github.hamidbahreini.remember.review.template.PlayItem
import io.github.hamidbahreini.remember.settings.AppSettings
import io.github.hamidbahreini.remember.settings.SpeechSpeed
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
 * Read-aloud items use the phone's text-to-speech. Recorded files are played from task 1.11 on;
 * until then they are skipped (no built-in card has one).
 */
@Singleton
class CardAudioPlayer @Inject constructor(private val tts: TtsEngine, private val settings: AppSettings) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var playing: Job? = null

    /** @param slow the 🐢 button: [SpeechSpeed.Slow] instead of the speed from Settings */
    fun play(items: List<PlayItem>, slow: Boolean = false) {
        stop()
        if (items.isEmpty()) return
        playing = scope.launch {
            for (item in items) {
                when (item) {
                    is PlayItem.Tts -> tts.speak(item.text, item.locale, SpeechSpeed.rate(speedFor(item.locale, slow)))
                    is PlayItem.File -> Unit
                }
            }
        }
    }

    /**
     * Reads [text] at exactly [percent] speed, for "Play sample" in Settings.
     * [onDone] learns whether it could be spoken (false: no voice for the language).
     */
    fun playSample(text: String, locale: String, percent: Int, onDone: (spoken: Boolean) -> Unit) {
        stop()
        playing = scope.launch { onDone(tts.speak(text, locale, SpeechSpeed.rate(percent))) }
    }

    fun stop() {
        playing?.cancel()
        playing = null
        tts.stop()
    }

    private suspend fun speedFor(locale: String, slow: Boolean): Int {
        val normal = SpeechSpeed.languageOf(locale)?.let { settings.speechSpeed(it).first() } ?: 100
        return if (slow) minOf(SpeechSpeed.Slow, normal) else normal
    }
}
