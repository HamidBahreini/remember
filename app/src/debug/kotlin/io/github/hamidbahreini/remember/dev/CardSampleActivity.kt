package io.github.hamidbahreini.remember.dev

import android.graphics.Canvas
import android.graphics.Paint
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.WorkerThread
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import io.github.hamidbahreini.remember.data.entities.NoteTypeEntity
import io.github.hamidbahreini.remember.data.seed.BuiltInLessons
import io.github.hamidbahreini.remember.data.seed.BuiltInNoteTypes
import io.github.hamidbahreini.remember.review.template.CardFaces
import io.github.hamidbahreini.remember.review.template.CardPage
import io.github.hamidbahreini.remember.ui.components.CardView
import io.github.hamidbahreini.remember.ui.components.cardColors
import io.github.hamidbahreini.remember.ui.theme.RememberTheme
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Dev and UI test apps only: a gallery of sample cards of every built-in note type, front and back
 * side by side, to check on a device what host tests can't show: how the WebView draws a card.
 * After every template change it is looked at in all four states (CLAUDE.md, Definition of done).
 *
 * `--ei page N` chooses the page (0 to 4). Its own texts are not translated: it is a tool.
 * Cards are drawn smaller than in the app, so that four fit on one screen.
 */
class CardSampleActivity : ComponentActivity() {

    private class Sample(val title: String, val noteType: NoteTypeEntity, val ord: Int, val fields: Map<String, String>, val ttsLocale: String = "fr_FR")

    private fun type(key: String) = BuiltInNoteTypes.All.first { it.builtInKey == key }
    private fun lessonNote(guidEnd: String) = BuiltInLessons.EtreAvoirPresent.notes.first { it.guid.endsWith(guidEnd) }.fields

    private val samples by lazy {
        val pomme = mapOf(
            "Word" to "la pomme", "Gender" to "f", "Meaning" to "apple", "MeaningFa" to "سیب", "Picture" to "pomme.png",
            "Sentence" to "Je mange <b>une pomme</b> chaque matin.", "SentenceMeaning" to "I eat an apple every morning.", "IPA" to "la pɔm",
            "Notes" to "Feminine: une pomme, la pomme.",
        )
        val livre = mapOf("Word" to "le livre", "Gender" to "m", "Meaning" to "book", "Picture" to "livre.png", "IPA" to "lə livʁ")
        listOf(
            Sample("Basic", type("basic"), 0, mapOf("Front" to "What is the capital of France?", "Back" to "Paris"), "en_US"),
            Sample("Basic + reverse, card 2 (Persian)", type("basic-reverse"), 1, mapOf("Front" to "پایتخت فرانسه کجاست؟", "Back" to "پاریس"), "und"),
            Sample("French Word: picture → word (feminine, every field)", type("french-word"), 0, pomme),
            Sample("French Word: audio → meaning (masculine)", type("french-word"), 1, livre),
            Sample("French Word: word → meaning (off by default)", type("french-word"), 2, pomme),
            Sample("Lesson form, say it: no picture, English cue", type("french-word"), 0, lessonNote("form-etre-vous")),
            Sample("Lesson form, listen", type("french-word"), 1, lessonNote("form-avoir-ils")),
            Sample("Lesson pair without pictures, hear B", type("minimal-pair"), 1, lessonNote("pair-ils")),
            Sample(
                "Minimal Pair with pictures, hear A", type("minimal-pair"), 0,
                mapOf("WordA" to "la rue", "MeaningA" to "street", "PictureA" to "rue.png", "WordB" to "la roue", "MeaningB" to "wheel", "PictureB" to "roue.png", "Note" to "u /y/ ≠ ou /u/"),
            ),
            Sample(
                "Phrase (English deck)", type("phrase"), 0,
                mapOf("Situation" to "You didn't hear what someone said.", "Phrase" to "Sorry, could you say that again?", "Example" to "Sorry, could you say that again? It's loud in here.", "Notes" to "Polite and neutral."),
                "en_US",
            ),
            Sample("Lesson sentence (cloze) with a note", type("cloze"), 0, lessonNote("cloze-avoir-1")),
            Sample("Cloze, second of two gaps, with a hint", type("cloze"), 1, mapOf("Text" to "Je {{c1::suis}} allé {{c2::au::à + le}} marché.", "Meaning" to "I went to the market.")),
            Sample(
                "Error Fix", type("error-fix"), 0,
                mapOf(
                    "Intended" to "I am twenty years old.", "Correct" to "J'ai vingt ans.", "MyAttempt" to "Je suis vingt ans.",
                    "Explanation" to "French gives an age with <b>avoir</b>, not être.", "Category" to "word-choice",
                ),
            ),
            Sample(
                "Blocked content: no picture and no script may appear", type("basic"), 0,
                mapOf(
                    "Front" to "Internet picture: <img src=\"https://example.com/a.png\"> · script: <script>document.title='x'</script>ok",
                    "Back" to "Local picture still works: <img src=\"pomme.png\">",
                ),
                "en_US",
            ),
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val mediaDirectory = File(cacheDir, "card-samples")
        // Grouped by hand so that every page fits on one screen.
        val pages = PageSizes.runningFold(0, Int::plus).zipWithNext { from, to -> samples.subList(from, to) }
        val page = intent.getIntExtra("page", 0).coerceIn(pages.indices)
        setContent {
            RememberTheme {
                var lastTap by remember { mutableStateOf("nothing yet") }
                val picturesReady by produceState(initialValue = false) {
                    withContext(Dispatchers.IO) { writeSamplePictures(mediaDirectory) }
                    value = true
                }
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                    Column(modifier = Modifier.safeDrawingPadding()) {
                        Text(
                            text = "Card samples ${page + 1}/${pages.size} · front | back · last tapped: $lastTap",
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                        HorizontalDivider()
                        if (picturesReady) {
                            CardView(
                                // All built-in types share one stylesheet, so one page can hold several of them.
                                page = CardPage.build(gallery(pages[page]), BuiltInNoteTypes.All.first().css + GalleryCss, cardColors()),
                                mediaDirectory = mediaDirectory,
                                onPlay = { lastTap = it.toString() },
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                            )
                        } else {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }

    private fun gallery(samples: List<Sample>): String = samples.joinToString("") { sample ->
        val faces = CardFaces.render(sample.noteType, sample.fields, sample.ord, sample.ttsLocale)!!
        "<div class=\"g-title\">${sample.title}</div>" +
            "<div class=\"g-row\"><div class=\"card g-cell\">${faces.front.html}</div><div class=\"card g-cell\">${faces.back.html}</div></div>"
    }

    /** Draws simple placeholder pictures, so no image files have to be kept in the project. */
    @WorkerThread
    private fun writeSamplePictures(directory: File) {
        directory.mkdirs()
        val pictures = mapOf("pomme.png" to 0xFFC62828.toInt(), "livre.png" to 0xFF1565C0.toInt(), "rue.png" to 0xFF546E7A.toInt(), "roue.png" to 0xFF6D4C41.toInt())
        for ((name, color) in pictures) {
            val file = File(directory, name)
            if (file.exists()) continue
            val bitmap = createBitmap(640, 480)
            Canvas(bitmap).apply {
                drawColor(color)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0xFFFFFFFF.toInt(); textSize = 96f; textAlign = Paint.Align.CENTER }
                drawText(name.substringBefore('.'), 320f, 270f, paint)
            }
            file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
    }

    private companion object {
        /** How many samples each page holds, in the order of the sample list. */
        val PageSizes = listOf(3, 2, 3, 2, 4)

        // Front and back side by side, each in a frame, in a smaller font than in the app.
        const val GalleryCss = """
            body { padding: 6px; }
            .g-title { font-size: 12px; text-align: left; opacity: 0.75; margin: 8px 2px 3px; }
            .g-row { display: flex; gap: 6px; align-items: flex-start; }
            .g-cell { flex: 1; min-width: 0; border: 1px solid var(--line, #BEC9C6); border-radius: 8px; padding: 6px; font-size: 14px; }
            .g-cell img.field { max-height: 14vh; }
            .g-cell a.play { margin: 4px; padding: 2px 12px; }
        """
    }
}
