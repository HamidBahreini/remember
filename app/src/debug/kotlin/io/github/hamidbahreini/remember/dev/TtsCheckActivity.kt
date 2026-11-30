package io.github.hamidbahreini.remember.dev

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import io.github.hamidbahreini.remember.media.tts.AndroidTtsEngine
import io.github.hamidbahreini.remember.ui.theme.RememberTheme
import java.io.File
import java.io.RandomAccessFile
import kotlinx.coroutines.launch

/**
 * Dev and UI test apps only: writes one phrase at several speeds to WAV files, so that speech speed can
 * be measured on the phone without ears. A fresh engine is used, so the first file ("default") shows
 * what the phone's own text-to-speech settings do when the app sets nothing.
 *
 * Start: `scripts/ui.sh -t phone start io.github.hamidbahreini.remember.uitest io.github.hamidbahreini.remember.dev.TtsCheckActivity`
 * (optional extras: `--es text "..." --es locale fr_FR`). The files go to `files/tts-check/`, and each
 * result is logged with the tag RememberTtsCheck: `name rate seconds`.
 */
class TtsCheckActivity : ComponentActivity() {
    private val lines = mutableStateListOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = intent.getStringExtra("text") ?: "Bonjour\u00A0! Je suis étudiant, et j'ai trente ans."
        val locale = intent.getStringExtra("locale") ?: "fr_FR"
        setContent {
            RememberTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                    Column(modifier = Modifier.safeDrawingPadding().padding(16.dp)) {
                        Text("Speech check: \"$text\" in $locale", style = MaterialTheme.typography.titleSmall)
                        for (line in lines) Text(line, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
        lifecycleScope.launch { measure(text, locale) }
    }

    private suspend fun measure(text: String, locale: String) {
        val engine = AndroidTtsEngine(applicationContext)
        val folder = File(filesDir, "tts-check").apply { deleteRecursively(); mkdirs() }
        // "default" must come first: once a speed is set, the engine keeps it.
        val runs = listOf<Pair<String, Float?>>("default" to null) + Rates.map { "rate-$it" to it }
        for ((name, rate) in runs) {
            val file = File(folder, "$name.wav")
            val done = engine.synthesizeToFile(text, locale, rate, file)
            val line = "$name ${rate ?: "-"} ${if (done) "%.3f".format(seconds(file)) else "failed"}"
            Log.i(Tag, line)
            lines += line
        }
        Log.i(Tag, "finished")
        lines += "finished"
    }

    /** The length of a PCM WAV file: data bytes / bytes per second. */
    private fun seconds(file: File): Double = RandomAccessFile(file, "r").use { wav ->
        fun intAt(position: Long): Int {
            wav.seek(position)
            val bytes = ByteArray(4).also(wav::readFully)
            return (bytes[0].toInt() and 0xFF) or ((bytes[1].toInt() and 0xFF) shl 8) or
                ((bytes[2].toInt() and 0xFF) shl 16) or ((bytes[3].toInt() and 0xFF) shl 24)
        }
        val byteRate = intAt(28)
        // Find the "data" chunk after the "fmt " chunk.
        var position = 12L
        while (position + 8 <= wav.length()) {
            wav.seek(position)
            val id = ByteArray(4).also(wav::readFully).toString(Charsets.US_ASCII)
            val size = intAt(position + 4)
            if (id == "data") return size.toDouble() / byteRate
            position += 8 + size
        }
        return -1.0
    }

    private companion object {
        const val Tag = "RememberTtsCheck"
        val Rates = listOf(0.5f, 0.6f, 0.85f, 1.0f, 1.5f)
    }
}
