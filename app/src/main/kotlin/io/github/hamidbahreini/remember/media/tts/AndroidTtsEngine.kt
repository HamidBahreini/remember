package io.github.hamidbahreini.remember.media.tts

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import io.github.hamidbahreini.remember.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Text-to-speech with the engines installed on the phone (for example Samsung's and Google's).
 *
 * For each language the first engine that has an installed voice is used: the phone's default engine
 * if it can, otherwise another one. So French works as soon as any engine has a French voice.
 *
 * Speed and pitch are always set here. Without that an engine uses the phone's defaults
 * (Settings › Text-to-speech), which on my phone were 3.05× speed and 2.12× pitch.
 */
@Singleton
class AndroidTtsEngine @Inject constructor(@ApplicationContext private val context: Context) : TtsEngine {

    private class Engine(val name: String, val tts: TextToSpeech, val waiting: ConcurrentHashMap<String, (Boolean) -> Unit>)

    private val lock = Mutex()
    private val engines = LinkedHashMap<String, Engine?>() // engine package ("" = the default engine) → engine, null if it failed to start
    private val chosen = HashMap<String, Pair<Engine, Locale?>?>() // locale → the engine that reads it
    private val nextId = AtomicLong()
    @Volatile private var speaking: Engine? = null

    override suspend fun status(locale: String): VoiceStatus = lock.withLock {
        if (engineFor(locale) != null) return VoiceStatus.Ready
        val wanted = parse(locale) ?: return VoiceStatus.NotSupported // no engine at all
        val missing = allEngines().any { it.tts.isLanguageAvailable(wanted) == TextToSpeech.LANG_MISSING_DATA || hasUninstalledVoice(it, wanted) }
        if (missing) VoiceStatus.MissingData else VoiceStatus.NotSupported
    }

    override suspend fun speak(text: String, locale: String, rate: Float): Boolean {
        val (engine, voiceLocale) = lock.withLock { engineFor(locale) } ?: return false
        val id = "remember-${nextId.incrementAndGet()}"
        val started = System.nanoTime()
        val spoken = request(engine, id) {
            speaking = engine
            setVoice(engine, voiceLocale, rate)
            engine.tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
        }
        // How long the engine spoke is the only sign of working audio that can be checked without ears.
        // The text itself is only written to the log of the dev and UI test apps, where on-device checks read it.
        val what = if (BuildConfig.DEBUG) "\"$text\"" else "${text.length} characters"
        Log.i(Tag, "spoke $what in $locale at ${rate}x with ${engine.name}: ${if (spoken) "done" else "not spoken"} after ${(System.nanoTime() - started) / 1_000_000} ms")
        return spoken
    }

    /**
     * Writes [text] as it would be read aloud to a WAV [file] instead of the speaker. Only the dev tools
     * use this, to measure on the phone that the speed setting works.
     * @param rate null leaves speed and pitch unset, so the phone's defaults apply (only on a fresh engine)
     */
    suspend fun synthesizeToFile(text: String, locale: String, rate: Float?, file: File): Boolean {
        val (engine, voiceLocale) = lock.withLock { engineFor(locale) } ?: return false
        return request(engine, "remember-file-${nextId.incrementAndGet()}") { id ->
            if (rate == null) {
                if (voiceLocale != null) engine.tts.language = voiceLocale
            } else {
                setVoice(engine, voiceLocale, rate)
            }
            engine.tts.synthesizeToFile(text, Bundle(), file, id)
        }
    }

    private fun setVoice(engine: Engine, voiceLocale: Locale?, rate: Float) {
        if (voiceLocale != null) engine.tts.language = voiceLocale
        engine.tts.setSpeechRate(rate)
        engine.tts.setPitch(1f)
    }

    /** Starts a request with [start] and waits until the engine reports it done (true) or stopped/failed (false). */
    private suspend fun request(engine: Engine, id: String, start: (id: String) -> Int): Boolean =
        suspendCancellableCoroutine { continuation ->
            engine.waiting[id] = { spoken -> if (continuation.isActive) continuation.resume(spoken) }
            continuation.invokeOnCancellation {
                engine.waiting.remove(id)
                engine.tts.stop()
            }
            if (start(id) != TextToSpeech.SUCCESS) {
                engine.waiting.remove(id)?.invoke(false)
            }
        }

    override fun stop() {
        speaking?.tts?.stop()
    }

    /** The engine and voice locale for [locale] (null locale = keep the engine's default voice); null if nothing can read it. */
    private suspend fun engineFor(locale: String): Pair<Engine, Locale?>? {
        if (chosen.containsKey(locale)) return chosen[locale]
        val wanted = parse(locale)
        val found = if (wanted == null) {
            engine("")?.let { it to null }
        } else {
            allEngines().firstOrNull { canRead(it, wanted) }?.let { it to wanted }
        }
        Log.i(Tag, "voice for $locale: ${found?.first?.name ?: "none"}")
        // Only a success is remembered: a missing voice may be installed a minute later.
        if (found != null) chosen[locale] = found
        return found
    }

    private fun canRead(engine: Engine, locale: Locale): Boolean {
        if (engine.tts.isLanguageAvailable(locale) < TextToSpeech.LANG_AVAILABLE) return false
        val voices = voicesFor(engine, locale)
        // Some engines list no voices at all; then isLanguageAvailable is all there is to go by.
        return voices.isEmpty() || voices.any { TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty() }
    }

    private fun hasUninstalledVoice(engine: Engine, locale: Locale): Boolean =
        voicesFor(engine, locale).any { TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED in it.features.orEmpty() }

    private fun voicesFor(engine: Engine, locale: Locale): List<Voice> = try {
        engine.tts.voices.orEmpty().filter { it.locale.language == locale.language && (locale.country.isEmpty() || it.locale.country == locale.country) }
    } catch (_: RuntimeException) {
        emptyList() // some engines fail here instead of returning an empty list
    }

    /** The default engine first, then the others. */
    private suspend fun allEngines(): List<Engine> {
        val default = engine("") ?: return emptyList()
        val others = default.tts.engines.map { it.name }.filter { it != default.tts.defaultEngine }
        return listOf(default) + others.mapNotNull { engine(it) }
    }

    private suspend fun engine(packageName: String): Engine? {
        if (engines.containsKey(packageName)) return engines[packageName]
        val started = CompletableDeferred<Boolean>()
        val waiting = ConcurrentHashMap<String, (Boolean) -> Unit>()
        // TextToSpeech must be created on a thread with a looper; the main thread is the safe choice.
        val tts = withContext(Dispatchers.Main) {
            TextToSpeech(context, { status -> started.complete(status == TextToSpeech.SUCCESS) }, packageName.ifEmpty { null })
        }
        val engine = if (started.await()) {
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String) = Unit
                override fun onDone(utteranceId: String) { waiting.remove(utteranceId)?.invoke(true) }
                override fun onStop(utteranceId: String, interrupted: Boolean) { waiting.remove(utteranceId)?.invoke(false) }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String) { waiting.remove(utteranceId)?.invoke(false) }
                override fun onError(utteranceId: String, errorCode: Int) {
                    Log.w(Tag, "speech failed with error $errorCode")
                    waiting.remove(utteranceId)?.invoke(false)
                }
            })
            Engine(packageName.ifEmpty { tts.defaultEngine.orEmpty() }, tts, waiting)
        } else {
            tts.shutdown()
            null
        }
        engines[packageName] = engine
        return engine
    }

    /** "fr_FR" → French (France); "und" or something unreadable → null, the engine's default voice. */
    private fun parse(locale: String): Locale? {
        val parts = locale.split('_', '-')
        if (parts[0].isEmpty() || parts[0] == "und") return null
        return try {
            Locale.Builder().setLanguage(parts[0]).setRegion(parts.getOrNull(1).orEmpty()).build()
        } catch (_: java.util.IllformedLocaleException) {
            null
        }
    }

    private companion object {
        const val Tag = "RememberTts"
    }
}
