package io.github.hamidbahreini.remember.data

import io.github.hamidbahreini.remember.data.seed.BuiltInLessons
import io.github.hamidbahreini.remember.data.seed.Lesson
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Keeps `docs/lessons/` in step with the built-in lessons: every lesson's full content as Markdown,
 * for a second reviewer to check the French.
 *
 * After changing a lesson, write the files with `REMEMBER_WRITE_LESSON_DOCS=1 ./gradlew :app:testDebugUnitTest
 * --tests '*LessonDocTest*'`; without that variable this test only checks that they are up to date.
 */
class LessonDocTest {
    private val docs = mapOf(
        BuiltInLessons.EtreAvoirPresent to "01-etre-avoir.md",
        BuiltInLessons.MaisonVieQuotidienne to "vocabulaire-01-la-maison.md",
        BuiltInLessons.VerbesEnEr to "02-verbes-en-er-ne-pas.md",
        BuiltInLessons.NombresHeuresJoursPrix to "vocabulaire-02-nombres-heure-jours-prix.md",
        BuiltInLessons.PoserDesQuestions to "03-poser-des-questions.md",
        BuiltInLessons.AllerFaireVenirPrendre to "04-aller-faire-venir-prendre.md",
    )

    @Test
    fun `every lesson that comes with the app has a document`() {
        assertEquals(BuiltInLessons.All.toSet(), docs.keys)
    }

    @Test
    fun `the lesson documents match the lessons`() {
        val folder = File("../docs/lessons") // tests run in the app module's folder
        val write = System.getenv("REMEMBER_WRITE_LESSON_DOCS") == "1"
        for ((lesson, fileName) in docs) {
            val file = File(folder, fileName)
            val markdown = LessonDoc.markdown(lesson)
            if (write) {
                folder.mkdirs()
                file.writeText(markdown)
            }
            assertEquals("$fileName is out of date: see the top of LessonDocTest", markdown, if (file.exists()) file.readText() else "")
        }
    }
}

/** A lesson as Markdown. The intro HTML is simple and written by me, so a few patterns are enough. */
object LessonDoc {
    private const val Nbsp = ' '
    private const val NoBreakHyphen = '\u2011'

    /** A lesson of nouns with pictures gets its own layout; the others (grammar, and words without pictures) share another one. */
    fun markdown(lesson: Lesson): String = if (lesson.notes.any { it.media.isNotEmpty() }) vocabulary(lesson) else grammar(lesson)

    private fun vocabulary(lesson: Lesson): String = buildString {
        appendLine("# Lesson: ${lesson.deckName.substringAfterLast("::")}")
        appendLine()
        appendLine("Built-in lesson `${lesson.key}`, version ${lesson.version}, deck “${lesson.deckName.replace("::", " › ")}”.")
        appendLine("Generated from `BuiltInLessons.kt` by `LessonDocTest`. Don’t edit this file by hand.")
        appendLine()
        appendLine("**For the reviewer.** Please check for every noun: the spelling and accents, the article and the gender,")
        appendLine("the IPA (it includes the article), the English meaning, and whether the sentence is correct and sounds")
        appendLine("natural for a beginner (A1). Please also check the gender rules and their exceptions in the introduction.")
        appendLine("Notation: ‿ marks a liaison; in the IPA a dot separates syllables. ▶ in the app is a button that reads")
        appendLine("the French aloud (text-to-speech, fr-FR), 🐢 reads it slowly. In the app a non-breaking space comes")
        appendLine("before ? and ! in French; here it looks like a normal space.")
        appendLine()
        appendLine("## 1. Introduction (shown before studying)")
        appendLine()
        appendLine(introMarkdown(lesson.intro))
        appendLine()
        appendLine("## 2. The ${lesson.notes.size} nouns")
        appendLine()
        appendLine("Every noun has two cards: **Listen** (I hear the word and say what it means) and, a day later,")
        appendLine("**Picture** (I see the picture and say the French word aloud, with its article). The back of both shows")
        appendLine("the word in the colour of its gender, the picture, the meaning, the IPA, the sentence (read aloud) with")
        appendLine("its meaning, and the note.")
        appendLine()
        appendLine("The pictures are from Microsoft’s Fluent UI Emoji (MIT licence; see `THIRD_PARTY_NOTICES.md`).")
        appendLine()
        appendLine("| # | Picture | French | Gender | IPA | English | Sentence | Meaning of the sentence | Note |")
        appendLine("|---|---|---|---|---|---|---|---|---|")
        lesson.notes.forEachIndexed { index, note ->
            val f = note.fields
            val picture = "<img src=\"../../app/src/main/assets/${note.media.getValue("Picture")}\" width=\"48\" alt=\"\">"
            val gender = when (f["Gender"]) { "m" -> "masculine"; "f" -> "feminine"; else -> "?" }
            appendLine(
                "| ${index + 1} | $picture | ${f["Word"]} | $gender | /${f["IPA"]}/ | ${inline(f["Meaning"])} | ${inline(f["Sentence"])} | " +
                    "${inline(f["SentenceMeaning"])} | ${inline(f["Notes"])} |",
            )
        }
    }

    /**
     * What a lesson's gap sentences leave out, the title of its pairs, and what its words are: [form] and [forms] are
     * the words without an example sentence, shown with [cue] on the "Say it" card; [examples] are the words with one.
     */
    private class GrammarWords(
        val gap: String, val pairs: String,
        val form: String = "form", val forms: String = "forms", val cue: String = "the English cue",
        val examples: String = "verbs", val everyExample: String = "Every verb",
    )

    private val grammarWords = mapOf(
        "fr-g01" to GrammarWords("the verb", "sont or ont?"),
        "fr-g02" to GrammarWords("a verb, or <i>ne … pas</i>,", "Singular or plural?"),
        "fr-v02" to GrammarWords(
            "a number or a day", "Numbers that sound alike",
            form = "number", forms = "numbers", cue = "the number in digits", examples = "days", everyExample = "Every day of the week",
        ),
        "fr-g03" to GrammarWords(
            "one word or phrase", "<i>est-ce que</i> or <i>qu'est-ce que</i>?",
            examples = "question words", everyExample = "Every question word",
        ),
        "fr-g04" to GrammarWords("the verb (or <i>ne … pas</i> with it)", "Which one did you hear?"),
    )

    private fun grammar(lesson: Lesson): String = buildString {
        val words = grammarWords.getValue(lesson.key)
        // A verb to learn comes with its example sentence; a form doesn't.
        val forms = lesson.notes.filter { it.noteTypeKey == "french-word" && it.fields["Sentence"].isNullOrEmpty() }
        val verbs = lesson.notes.filter { it.noteTypeKey == "french-word" && !it.fields["Sentence"].isNullOrEmpty() }
        var section = 1
        val sentences = lesson.notes.filter { it.noteTypeKey == "cloze" }
        val pairs = lesson.notes.filter { it.noteTypeKey == "minimal-pair" }
        appendLine("# Lesson: ${lesson.deckName.substringAfterLast("::")}")
        appendLine()
        appendLine("Built-in lesson `${lesson.key}`, version ${lesson.version}, deck “${lesson.deckName.replace("::", " › ")}”.")
        appendLine("Generated from `BuiltInLessons.kt` by `LessonDocTest`. Don’t edit this file by hand.")
        appendLine()
        appendLine("**For the reviewer.** Please check the spelling, accents, IPA and liaisons, and whether the English")
        appendLine("meanings and the sentences sound natural. Notation: ‿ marks a liaison; in the IPA a dot separates")
        appendLine("syllables. ▶ in the app is a button that reads the French aloud (text-to-speech, fr-FR), 🐢 reads it")
        appendLine("slowly. In the app a non-breaking space comes before ? and ! in French; here it looks like a normal space.")
        appendLine()
        appendLine("## ${section++}. Introduction (shown before studying)")
        appendLine()
        appendLine(introMarkdown(lesson.intro))
        appendLine()
        if (forms.isNotEmpty()) {
            appendLine("## ${section++}. The ${forms.size} ${words.forms}")
            appendLine()
            appendLine("Every ${words.form} has two cards: **Listen** (I hear the French and say what it means) and, a day later,")
            appendLine("**Say it** (I see ${words.cue} and say the French aloud). The note is shown on the back of both.")
            appendLine()
            appendLine("| # | French | IPA | English cue | Note |")
            appendLine("|---|---|---|---|---|")
            forms.forEachIndexed { index, note ->
                val f = note.fields
                appendLine("| ${index + 1} | ${f["Word"]} | /${f["IPA"]}/ | ${inline(f["Meaning"])} | ${inline(f["Notes"])} |")
            }
        }
        if (verbs.isNotEmpty()) {
            appendLine()
            appendLine("## ${section++}. The ${verbs.size} ${words.examples}")
            appendLine()
            if (forms.isEmpty()) {
                appendLine("${words.everyExample} has two cards: **Listen** (I hear the French and say what it means) and, a day later,")
                appendLine("**Say it** (I see the English cue and say the French aloud). The back of both shows")
            } else {
                appendLine("${words.everyExample} has the same two cards, **Listen** first and **Say it** a day later. The back of both shows")
            }
            appendLine("the example sentence and reads it aloud.")
            appendLine()
            appendLine("| # | French | IPA | English | Example | Note |")
            appendLine("|---|---|---|---|---|---|")
            verbs.forEachIndexed { index, note ->
                val f = note.fields
                val example = "${inline(f["Sentence"])} (${inline(f["SentenceMeaning"])})"
                appendLine("| ${index + 1} | ${f["Word"]} | /${f["IPA"]}/ | ${inline(f["Meaning"])} | $example | ${inline(f["Notes"])} |")
            }
        }
        appendLine()
        appendLine("## ${section++}. Gap sentences (${sentences.size})")
        appendLine()
        appendLine("The card shows the sentence with ${inline(words.gap)} missing and the English meaning; the back reads the")
        appendLine("whole sentence aloud. The answer is in [brackets] here.")
        appendLine()
        appendLine("| # | French | English | Note |")
        appendLine("|---|---|---|---|")
        sentences.forEachIndexed { index, note ->
            val f = note.fields
            val french = f.getValue("Text").replace(Regex("""\{\{c1::([^}]+)\}\}"""), "[$1]").replace(Nbsp, ' ')
            appendLine("| ${index + 1} | $french | ${inline(f["Meaning"])} | ${inline(f["Extra"])} |")
        }
        appendLine()
        appendLine("## ${section++}. ${inline(words.pairs)} (${pairs.size} ${if (pairs.size == 1) "pair" else "pairs"})")
        appendLine()
        appendLine("The card reads one of the two aloud and shows both written; I pick the one I heard.")
        appendLine("Each pair has two cards, one for each word.")
        appendLine()
        appendLine("| A | meaning | B | meaning | Note |")
        appendLine("|---|---|---|---|---|")
        for (note in pairs) {
            val f = note.fields
            appendLine("| ${f["WordA"]} | ${f["MeaningA"]} | ${f["WordB"]} | ${f["MeaningB"]} | ${inline(f["Note"])} |")
        }
        val phrases = lesson.notes.filter { it.noteTypeKey == "phrase" }
        if (phrases.isNotEmpty()) {
            appendLine()
            appendLine("## ${section++}. What do you say? (${phrases.size})")
            appendLine()
            appendLine("The card shows a situation in English; I say the French aloud, then the back shows it and reads it aloud.")
            appendLine()
            appendLine("| # | Situation | French | Note |")
            appendLine("|---|---|---|---|")
            phrases.forEachIndexed { index, note ->
                val f = note.fields
                appendLine("| ${index + 1} | ${inline(f["Situation"])} | ${inline(f["Phrase"])} | ${inline(f["Notes"])} |")
            }
        }
    }

    /** One table cell: HTML bold/italic as Markdown, no line breaks or pipes. */
    private fun inline(html: String?): String = (html ?: "")
        .replace(Regex("<br>"), " ")
        .replace(Regex("</?b>"), "**")
        .replace(Regex("</?i>"), "*")
        .replace("|", "\\|")
        .replace(Nbsp, ' ')
        .replace(NoBreakHyphen, '-')
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun introMarkdown(html: String): String {
        var text = html
            .replace(Regex("""\s*\[tts [^]]+]"""), " ▶") // a play button
            .replace("<span class=\"tie\">‿</span>", "‿")
            // A sentence that may wrap has a span for each word but the last: one sentence again.
            .replace(Regex("""((?:<span class="fr word">[^<]*</span> )+)<span class="say"><span class="fr">""")) { sentence ->
                "<span class=\"say\"><span class=\"fr\">" + Regex("""<span class="fr word">([^<]*)</span> """).replace(sentence.groupValues[1], "$1 ")
            }
            .replace(Regex("""<span class="fr">(.*?)</span>"""), "<b>$1</b>")
            .replace(Regex("""</?span[^>]*>"""), "")
        // Tables: one row per line.
        text = Regex("""<table class="forms">(.*?)</table>""", RegexOption.DOT_MATCHES_ALL).replace(text) { table ->
            val rows = Regex("""<tr>(.*?)</tr>""").findAll(table.groupValues[1]).map { row ->
                Regex("""<td[^>]*>(.*?)</td>""").findAll(row.groupValues[1]).map { inline(it.groupValues[1]) }.toList()
            }.toList()
            "\n| French | IPA | Meaning | |\n|---|---|---|---|\n" + rows.joinToString("\n") { "| " + it.joinToString(" | ") + " |" } + "\n"
        }
        // Numbered and plain lists.
        text = Regex("""<ol>(.*?)</ol>""", RegexOption.DOT_MATCHES_ALL).replace(text) { list ->
            var number = 0
            "\n" + Regex("""<li>(.*?)</li>""", RegexOption.DOT_MATCHES_ALL).findAll(list.groupValues[1])
                .joinToString("\n") { "${++number}. " + inline(it.groupValues[1]) } + "\n"
        }
        text = Regex("""<ul>(.*?)</ul>""", RegexOption.DOT_MATCHES_ALL).replace(text) { list ->
            "\n" + Regex("""<li>(.*?)</li>""", RegexOption.DOT_MATCHES_ALL).findAll(list.groupValues[1])
                .joinToString("\n") { "- " + inline(it.groupValues[1]) } + "\n"
        }
        text = text
            .replace(Regex("""<h2>(.*?)</h2>""")) { "\n### " + inline(it.groupValues[1]) + "\n" }
            .replace(Regex("""<h3>(.*?)</h3>""")) { "\n#### " + inline(it.groupValues[1]) + "\n" }
            .replace(Regex("""<p>(.*?)</p>""", RegexOption.DOT_MATCHES_ALL)) { "\n" + inline(it.groupValues[1]) + "\n" }
        return text.lines().joinToString("\n") { it.trim() }.replace(Regex("\n{3,}"), "\n\n").trim()
    }
}
