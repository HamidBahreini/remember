package io.github.hamidbahreini.remember.media.tts

import android.content.Context
import android.os.Bundle
import android.os.SystemClock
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Text-to-speech with the engines installed on the phone (for example Samsung's and Google's).
 *
 * For each language the first engine that has an installed voice is used: the phone's default engine
 * if it can, otherwise another one. So French works as soon as any engine has a French voice.
 * An engine with a voice of the wanted country (France or Canada) goes before one with another country's voice.
 *
 * Speed and pitch are always set here. Without that an engine uses the phone's defaults
 * (Settings › Text-to-speech), which on my phone were 3.05× speed and 2.12× pitch.
 */
@Singleton
class AndroidTtsEngine @Inject constructor(@ApplicationContext private val context: Context) : TtsEngine {

    private class Engine(val name: String, val tts: TextToSpeech, val waiting: ConcurrentHashMap<String, (Boolean) -> Unit>) {
        var voices: List<Voice> = emptyList()
        var voicesReadAt = 0L

        /** Whether the engine has ever listed its voices; null until it was asked. Samsung's engine never does. */
        var listsVoices: Boolean? = null
    }

    private val lock = Mutex()
    private val engines = LinkedHashMap<String, Engine?>() // engine package ("" = the default engine) → engine, null if it failed to start
    private val chosen = HashMap<String, Pair<Engine, Locale?>?>() // locale → the engine that reads it
    private val nextId = AtomicLong()
    @Volatile private var speaking: Engine? = null

    override suspend fun status(locale: String): VoiceStatus = asking {
        if (engineFor(locale) != null) return@asking VoiceStatus.Ready
        val wanted = parse(locale) ?: return@asking VoiceStatus.NotSupported // no engine at all
        if (canBeInstalled(wanted, country = false)) VoiceStatus.MissingData else VoiceStatus.NotSupported
    }

    override suspend fun exactStatus(locale: String): VoiceStatus = asking {
        val wanted = parse(locale) ?: return@asking if (engineFor(locale) != null) VoiceStatus.Ready else VoiceStatus.NotSupported
        when {
            allEngines().any { match(it, wanted) == Match.Exact } -> VoiceStatus.Ready
            canBeInstalled(wanted, country = true) -> VoiceStatus.MissingData
            else -> VoiceStatus.NotSupported
        }
    }

    /**
     * Questions to the engines (which languages, which voices) are calls into another app that can take a
     * second when the engine has just started. So they are asked one at a time and never on the main thread.
     */
    private suspend fun <T> asking(question: suspend () -> T): T = withContext(Dispatchers.IO) { lock.withLock { question() } }

    override suspend fun offeredBy(locale: String): String? = asking {
        val wanted = parse(locale) ?: return@asking null
        if (allEngines().any { match(it, wanted) == Match.Exact }) return@asking null
        val engine = allEngines().firstOrNull { offers(it, wanted, country = true) } ?: return@asking null
        // The name the phone's settings show for the engine; its package name if it has none.
        engine.tts.engines.firstOrNull { it.name == engine.name }?.label?.takeIf { it.isNotBlank() } ?: engine.name
    }

    /** An engine offers the language (and, with [country], this country's voice), but its data is not on the phone. */
    private suspend fun canBeInstalled(wanted: Locale, country: Boolean): Boolean = allEngines().any { offers(it, wanted, country) }

    private suspend fun offers(engine: Engine, wanted: Locale, country: Boolean): Boolean =
        engine.tts.isLanguageAvailable(wanted) == TextToSpeech.LANG_MISSING_DATA ||
            voicesFor(engine, wanted.language).any { !it.installed && (!country || wanted.country.isEmpty() || it.locale.country == wanted.country) }

    override suspend fun speak(text: String, locale: String, rate: Float): Boolean {
        val (engine, voiceLocale) = asking { engineFor(locale) } ?: return false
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
        val (engine, voiceLocale) = asking { engineFor(locale) } ?: return false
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
    private suspend fun request(engine: Engine, id: String, start: (id: String) -> Int): Boolean = withContext(Dispatchers.IO) {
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
    }

    override fun stop() {
        speaking?.tts?.stop()
    }

    /**
     * The engine and voice locale for [locale] (null locale = keep the engine's default voice); null if nothing can read it.
     * An engine with a voice of the locale's own country comes first ("fr_CA": Canadian French); without one,
     * any engine with a voice of the language reads it, so French is never silent while some French voice is installed.
     */
    private suspend fun engineFor(locale: String): Pair<Engine, Locale?>? {
        chosen[locale]?.let { return it }
        val wanted = parse(locale)
        var exact = wanted == null
        val found = if (wanted == null) {
            engine("")?.let { it to null }
        } else {
            val matches = allEngines().map { it to match(it, wanted) }
            val best = matches.firstOrNull { it.second == Match.Exact } ?: matches.firstOrNull { it.second == Match.Language }
            exact = best?.second == Match.Exact
            best?.let { it.first to wanted }
        }
        Log.i(Tag, "voice for $locale: ${found?.first?.name ?: "none"}${if (found != null && !exact) " (another country's voice)" else ""}")
        // Only a voice of the right country is remembered: a missing voice may be installed a minute later.
        if (found != null && exact) chosen[locale] = found
        return found
    }

    /** How well [engine] can read [locale] with the voices that are on the phone. */
    private suspend fun match(engine: Engine, locale: Locale): Match {
        val availability = engine.tts.isLanguageAvailable(locale)
        val voices = voicesFor(engine, locale.language)
        val match = Match.of(availability, locale.country, voices.map { EngineVoice(it.locale.country, it.installed) })
        if (BuildConfig.DEBUG) {
            // For checks on a device: what the engine itself says about this language's voices.
            val listed = voices.joinToString(" ") { voice ->
                val state = when {
                    voice.isNetworkConnectionRequired -> "network"
                    TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED in voice.features.orEmpty() -> "not-installed"
                    else -> "installed"
                }
                "${voice.name}[${voice.locale.country},$state]"
            }
            Log.d(Tag, "$locale in ${engine.name}: availability $availability, $match; voices: ${listed.ifEmpty { "none listed" }}")
        }
        return match
    }

    private val Voice.installed: Boolean
        get() = !isNetworkConnectionRequired && TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in features.orEmpty()

    /**
     * The engine's voices of [language]. The whole list (hundreds of voices for Google's engine) is fetched
     * once and kept for a few seconds: checking four voices in Settings asks for it a dozen times.
     * A voice that was installed a moment ago is seen at the next check.
     *
     * An empty list can mean two things: the engine never lists voices (then what it says about a language
     * is all there is to go by), or it has not loaded its list yet. So an empty answer is asked again a few
     * times, and an engine that has listed voices before keeps its last list rather than an empty one:
     * otherwise a voice that is not installed could look installed for a moment.
     */
    private suspend fun voicesFor(engine: Engine, language: String): List<Voice> {
        val now = SystemClock.elapsedRealtime()
        if (engine.voicesReadAt == 0L || now - engine.voicesReadAt > VoicesKeptMs) {
            var listed = readVoices(engine)
            var tries = 1
            while (listed.isEmpty() && engine.listsVoices != false && tries < VoiceListTries) {
                delay(VoiceListRetryMs)
                listed = readVoices(engine)
                tries++
            }
            if (listed.isNotEmpty()) {
                engine.voices = listed
                engine.listsVoices = true
            } else if (engine.listsVoices == null) {
                engine.listsVoices = false
            }
            engine.voicesReadAt = SystemClock.elapsedRealtime()
        }
        return engine.voices.filter { it.locale.language == language }
    }

    private fun readVoices(engine: Engine): List<Voice> = try {
        engine.tts.voices.orEmpty().toList()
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
        const val VoicesKeptMs = 3_000L
        const val VoiceListTries = 4
        const val VoiceListRetryMs = 150L
    }
}
