package io.github.hamidbahreini.remember.dev

import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import io.github.hamidbahreini.remember.ai.AiClients
import io.github.hamidbahreini.remember.ai.AiEvent
import io.github.hamidbahreini.remember.ai.AiException
import io.github.hamidbahreini.remember.ai.AiRequest
import io.github.hamidbahreini.remember.ai.AiTurn
import io.github.hamidbahreini.remember.ai.ApiKeyStore
import io.github.hamidbahreini.remember.ai.CardContext
import io.github.hamidbahreini.remember.ai.Prompts
import io.github.hamidbahreini.remember.ai.QuickAction
import io.github.hamidbahreini.remember.data.entities.AiFeature
import io.github.hamidbahreini.remember.data.entities.AiProvider
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.settings.AppSettings
import io.github.hamidbahreini.remember.ui.theme.RememberTheme
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Dev and UI test apps only: asks several Gemini models the same "Is my sentence correct?" checks and one "Explain
 * this", the way the app asks them (the app's prompts, the learner profile and the thinking levels set in Settings →
 * AI), to choose the default models (task 3.16). It needs the key typed into this app; it writes nothing to the
 * database (no usage records, no chats) and never retries, so every refusal counts.
 *
 * Start (in Remember Dev, which holds the key):
 * `scripts/ui.sh -t phone start io.github.hamidbahreini.remember.dev io.github.hamidbahreini.remember.dev.ModelCompareActivity`
 * (optional extras: `--es models "a,b,c" --ei rounds 2 --ei pause 5`). Each try is a line in
 * `files/model-compare/results.jsonl` (the answers are there, never in the log); the log tag RememberModelCompare shows
 * only each try's model, item, times and problem, then "finished". The screen stays on while it runs.
 */
class ModelCompareActivity : ComponentActivity() {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Parts {
        fun clients(): AiClients
        fun keys(): ApiKeyStore
        fun settings(): AppSettings
        fun prompts(): Prompts
    }

    private val lines = mutableStateListOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val models = (intent.getStringExtra("models") ?: DefaultModels).split(",").map { it.trim() }.filter { it.isNotEmpty() }
        val rounds = intent.getIntExtra("rounds", 2).coerceIn(1, 5)
        val pauseSeconds = intent.getIntExtra("pause", 5).coerceIn(1, 60)
        setContent {
            RememberTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                    Column(modifier = Modifier.safeDrawingPadding().padding(16.dp).verticalScroll(rememberScrollState())) {
                        Text("Model comparison: ${models.joinToString()}, $rounds rounds", style = MaterialTheme.typography.titleSmall)
                        for (line in lines) Text(line, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        lifecycleScope.launch {
            try {
                compare(models, rounds, pauseSeconds * 1000L)
            } finally {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    /** One question: a sentence to check, or the card to explain. */
    private data class Item(val id: String, val feature: AiFeature, val text: String)

    private data class Try(val model: String, val item: Item, val round: Int)

    private suspend fun compare(models: List<String>, rounds: Int, pauseMillis: Long) {
        val parts = EntryPointAccessors.fromApplication(applicationContext, Parts::class.java)
        val key = parts.keys().key(AiProvider.Gemini) ?: return show("no key: type one in Settings → AI first")
        val client = parts.clients().of(AiProvider.Gemini)
        val settings = parts.settings()
        val profile = settings.profile.first()
        val checkSystem = parts.prompts().checkSentence(profile, card = null)
        val explainSystem = parts.prompts().askAi(profile, ExplainCard)
        val explainText = parts.prompts().quickAction(QuickAction.Explain, profile)
        val checkThinking = settings.aiFeature(AiFeature.CheckSentence).first().thinking
        val explainThinking = settings.aiFeature(AiFeature.AskAi).first().thinking
        val items = Sentences.map { (id, sentence) -> Item(id, AiFeature.CheckSentence, sentence) } + Item("explain-oeuf", AiFeature.AskAi, explainText)

        val folder = File(filesDir, "model-compare").apply { deleteRecursively(); mkdirs() }
        val results = File(folder, "results.jsonl")
        show("thinking: check ${checkThinking.name}, explain ${explainThinking.name}; ${items.size} items")

        suspend fun ask(t: Try, attempt: Int): Boolean {
            val check = t.item.feature == AiFeature.CheckSentence
            val request = AiRequest(
                model = t.model,
                system = if (check) checkSystem else explainSystem,
                turns = listOf(AiTurn.User(t.item.text)),
                thinking = if (check) checkThinking else explainThinking,
                retries = false,
                startWithinMillis = StartLimitMillis,
            )
            val started = SystemClock.elapsedRealtime()
            var firstText: Long? = null
            val text = StringBuilder()
            val row = JSONObject().put("model", t.model).put("item", t.item.id).put("round", t.round).put("attempt", attempt)
            val ok = try {
                client.stream(key, request).collect { event ->
                    when (event) {
                        is AiEvent.Text -> if (event.text.isNotEmpty()) {
                            if (firstText == null) firstText = SystemClock.elapsedRealtime() - started
                            text.append(event.text)
                        }
                        is AiEvent.Done -> event.answer.usage?.let { row.put("input", it.input).put("output", it.output).put("thinking", it.thinking) }
                        else -> Unit
                    }
                }
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: AiException) {
                row.put("problem", e.problem.name).put("status", e.status ?: JSONObject.NULL).put("code", e.code ?: JSONObject.NULL)
                false
            }
            val total = SystemClock.elapsedRealtime() - started
            row.put("firstTextMs", firstText ?: JSONObject.NULL).put("totalMs", total).put("text", text.toString())
            results.appendText(row.toString() + "\n")
            val times = "first text ${firstText?.let { "%.1f s".format(it / 1000.0) } ?: "-"}, total ${"%.1f s".format(total / 1000.0)}"
            show("${t.model} ${t.item.id} r${t.round}${if (attempt > 1) " again" else ""}: ${row.optString("problem").ifEmpty { "ok" }}, $times")
            return ok
        }

        val failed = mutableListOf<Try>()
        for (round in 1..rounds) {
            for ((i, item) in items.withIndex()) {
                // The models take turns going first, so no model is always asked right after another one.
                val order = models.indices.map { models[(it + i + round) % models.size] }
                for (model in order) {
                    val t = Try(model, item, round)
                    if (!ask(t, attempt = 1)) failed += t
                    delay(pauseMillis)
                }
            }
        }
        if (failed.isNotEmpty()) {
            show("asking the ${failed.size} failed ones once more")
            delay(20_000)
            for (t in failed) {
                ask(t, attempt = 2)
                delay(pauseMillis)
            }
        }
        show("finished")
    }

    private fun show(line: String) {
        Log.i(Tag, line)
        lines += line
    }

    private companion object {
        const val Tag = "RememberModelCompare"
        const val DefaultModels = "gemini-3.8-flash,gemini-3.5-flash-lite,gemini-4-hydrogen"

        /** Long enough to see how long a slow model takes; the app itself gives way after 30 s. */
        const val StartLimitMillis = 90_000L

        /** French sentences: seven with one known mistake each, five correct ones. */
        val Sentences = listOf(
            "m1-adjective" to "J'ai acheté des pommes rouge au marché.", // rouges
            "m2-participle" to "Voici les pommes que j'ai acheté hier.", // achetées
            "m3-si-conditional" to "Si j'aurais su, je serais venu.", // Si j'avais su
            "m4-subjunctive" to "Il faut que tu viens avec nous ce soir.", // viennes
            "m5-pronominal" to "Les enfants se sont lavés les mains avant de manger.", // lavé
            "m6-contraction" to "J'ai besoin de le livre que tu m'as prêté.", // du livre
            "m7-gender" to "Je cherche une appartement près de la gare.", // un appartement
            "c1-dont" to "Je me souviens de cette histoire dont tu m'as parlé hier.",
            "c2-passe-compose" to "Nous sommes allés à la plage et nous avons nagé pendant deux heures.",
            "c3-bien-que" to "Bien qu'il soit fatigué, il continue à travailler.",
            "c4-rendre-compte" to "Elle s'est rendu compte de son erreur.",
            "c5-agreement" to "Les lettres que je leur ai envoyées sont arrivées en retard.",
        )

        /** A card of the built-in lesson "Vocabulaire 01 · La maison" (docs/lessons/vocabulaire-01-la-maison.md, #14). */
        val ExplainCard = CardContext(
            deck = "Vocabulaire 01 · La maison",
            language = DeckLanguage.French,
            fields = listOf(
                "French" to "l'œuf",
                "Gender" to "masculine",
                "IPA" to "/lœf/",
                "English" to "egg",
                "Sentence" to "J'ai <b>un œuf</b> et du pain.",
                "Meaning of the sentence" to "I have an egg and some bread.",
                "Note" to "Masculine: <i>un‿œuf</i> /œ̃.n‿œf/. In the plural the f and the s are silent and the vowel changes: " +
                    "<i>des‿œufs</i> /de.z‿ø/.",
            ),
        )
    }
}
