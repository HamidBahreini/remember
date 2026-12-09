package io.github.hamidbahreini.remember.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.data.repositories.DeckRepository
import io.github.hamidbahreini.remember.data.repositories.LessonInstaller
import io.github.hamidbahreini.remember.data.repositories.NoteRepository
import io.github.hamidbahreini.remember.data.repositories.StudyRepository
import io.github.hamidbahreini.remember.data.seed.BuiltInLessons
import io.github.hamidbahreini.remember.review.template.DeckIntro
import io.github.hamidbahreini.remember.review.template.PlayItem
import io.github.hamidbahreini.remember.settings.AppSettings
import io.github.hamidbahreini.remember.srs.CardState
import io.github.hamidbahreini.remember.srs.StudyCalendar
import java.io.File
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** The grammar lesson "Poser des questions" (SPEC §5.7). */
@RunWith(RobolectricTestRunner::class)
class QuestionsLessonTest {
    private lateinit var db: RememberDatabase
    private lateinit var notes: NoteRepository
    private lateinit var settings: AppSettings
    private lateinit var installer: LessonInstaller
    private val lesson = BuiltInLessons.PoserDesQuestions
    private val deckName = "Français::Grammaire::03 Poser des questions"
    private val cloze = Regex("""\{\{c(\d+)::([^}]+)\}\}""")

    @Before fun open() {
        val app = RuntimeEnvironment.getApplication()
        db = testDatabase(starterContent = true)
        notes = NoteRepository(db, TestClock)
        settings = AppSettings(PreferenceDataStoreFactory.create { File(app.cacheDir, "questions-${System.nanoTime()}.preferences_pb") })
        installer = LessonInstaller(db, DeckRepository(db, TestClock), notes, settings)
    }

    @After fun close() { db.close() }

    private fun plain(html: String) = html.replace(Regex("<[^>]+>"), "")
    private fun ofType(key: String) = lesson.notes.filter { it.noteTypeKey == key }
    private val words get() = ofType("french-word")
    private fun id(guid: String) = guid.removePrefix("remember:fr-g03:")

    // ---------- the content

    @Test
    fun `ten question words, eighteen questions with a gap, one pair and ten questions to say`() {
        assertEquals(
            listOf("qui", "quoi", "où", "quand", "comment", "combien", "pourquoi", "quel", "est-ce que", "qu'est-ce que"),
            words.map { it.fields.getValue("Word") },
        )
        assertEquals(18, ofType("cloze").size)
        assertEquals(1, ofType("minimal-pair").size)
        assertEquals(10, ofType("phrase").size)
        assertEquals(lesson.notes.size, lesson.notes.map { it.guid }.toSet().size)
        assertTrue(lesson.notes.all { it.guid.startsWith("remember:fr-g03:") })
        for (note in lesson.notes) assertFalse("${note.guid}: the IPA is stored without slashes", '/' in note.fields["IPA"].orEmpty())
        // Each "Say it" cue points to one word: the two words for "what" say where they go.
        assertEquals(words.size, words.map { it.fields.getValue("Meaning") }.toSet().size)
    }

    @Test
    fun `every question word comes with a question that uses it`() {
        for (note in words) {
            val f = note.fields
            val word = f.getValue("Word")
            val sentence = f.getValue("Sentence")
            val bold = Regex("<b>(.*?)</b>").find(sentence)?.groupValues?.get(1).orEmpty()
            assertEquals("$word in “$sentence”", word, bold.lowercase())
            assertTrue(sentence, plain(sentence).first().isUpperCase() && plain(sentence).endsWith("\u00A0?"))
            assertTrue(word, "?" in f.getValue("SentenceMeaning"))
        }
    }

    @Test
    fun `every gap sentence is a question with one gap`() {
        for (note in ofType("cloze")) {
            val text = note.fields.getValue("Text")
            val gaps = cloze.findAll(text).toList()
            assertEquals(text, 1, gaps.size)
            assertEquals(text, "1", gaps.single().groupValues[1])
            val full = plain(text.replace(cloze, "$2"))
            assertTrue(text, full.first().isUpperCase() && "\u00A0?" in full && full.last() in ".?!")
            assertTrue(text, "?" in note.fields.getValue("Meaning"))
        }
    }

    /** The other correct answers on the back of a "What do you say?" card, each a whole question or sentence. */
    private fun alsoCorrect(fields: Map<String, String>) =
        Regex("<i>([^<]+[.?!])</i>").findAll(fields.getValue("Notes").substringAfter("Also correct: ", "")).map { it.groupValues[1] }.toList()

    @Test
    fun `the questions to say and their other correct answers use vous, except the one to a classmate`() {
        // \b would treat the û of "coûte" as a word boundary.
        val tu = Regex("""(?<!\p{L})(tu|te|ton|ta|tes)(?!\p{L})""", RegexOption.IGNORE_CASE)
        for (note in ofType("phrase")) {
            val situation = note.fields.getValue("Situation")
            val phrase = note.fields.getValue("Phrase")
            assertEquals(phrase, "<i>tu</i>" in situation, phrase.startsWith("Tu "))
            for (answer in listOf(phrase) + alsoCorrect(note.fields)) {
                assertTrue(answer, answer.first().isUpperCase() && answer.last() in ".?!")
                assertEquals(answer, "<i>tu</i>" in situation, tu.containsMatchIn(answer))
            }
        }
        assertEquals(1, ofType("phrase").count { "<i>tu</i>" in it.fields.getValue("Situation") })
    }

    @Test
    fun `the back of each question to say also shows its other correct answers`() {
        val also = ofType("phrase").associate { id(it.guid) to alsoCorrect(it.fields) }
        for ((id, answers) in also) assertTrue(id, answers.isNotEmpty())
        for (note in ofType("phrase")) assertFalse(id(note.guid), note.fields.getValue("Phrase") in alsoCorrect(note.fields))
        // The reviewer's examples: answers that are correct and must not feel wrong.
        assertTrue("Vous parlez anglais\u00A0?" in also.getValue("ask-anglais"))
        assertTrue("La pharmacie ferme à quelle heure\u00A0?" in also.getValue("ask-heure"))
        assertTrue("Où est-ce que tu habites\u00A0?" in also.getValue("ask-habites"))
    }

    @Test
    fun `French has a non-breaking space before every question mark and exclamation mark`() {
        // The French as it is written (speech turns the non-breaking space into an ordinary one).
        val introFrench = Regex("""\[tts fr_FR:([^\]]+)]""").findAll(lesson.intro).map { it.groupValues[1] }.toList()
        val french = lesson.notes.flatMap { note -> listOf("Word", "Sentence", "Text", "WordA", "WordB", "Phrase").mapNotNull { note.fields[it] } } +
            lesson.notes.flatMap { note -> listOf("Notes", "Extra").mapNotNull { note.fields[it] } }.flatMap { Regex("<i>(.*?)</i>").findAll(it).map { m -> m.groupValues[1] } } +
            introFrench
        for (text in french) assertFalse(text, Regex("""(?<!\u00A0)[?!]""").containsMatchIn(plain(text)))
        assertTrue(introFrench.count { it.endsWith("\u00A0?") } > 10)
    }

    @Test
    fun `the introduction shows the three ways to ask and the question words, with a play button for each example`() {
        val intro = DeckIntro.render(lesson.intro)
        assertFalse("no mark is left unrendered", intro.html.contains("[tts"))
        val spoken = intro.playItems.map { (it as PlayItem.Tts).also { item -> assertEquals("fr_FR", item.locale) }.text }
        assertEquals(1, Regex("<table class=\"forms\">").findAll(intro.html).count())
        val table = listOf("qui", "quoi", "où", "quand", "comment", "combien", "pourquoi", "quel")
        assertTrue(spoken.windowed(table.size).contains(table))
        for (phrase in listOf(
            "Vous parlez anglais ?", "Est-ce que vous parlez anglais ?", "Est-ce qu'il habite ici ?",
            "Parlez-vous anglais ?", "Comment allez-vous ?", "oui", "non", "si", "Tu n'aimes pas le café ? — Si !",
            "Où est-ce que tu habites ?", "Qu'est-ce que tu cherches ?", "Tu habites où ?", "Tu cherches quoi ?",
            "Quel est votre nom ?", "Quelle heure est-il ?", "Parce que j'habite à Montréal.", "Excusez-moi", "s'il vous plaît",
            "Pouvez-vous répéter, s'il vous plaît ?",
        )) {
            assertTrue("a play button for '$phrase'", phrase in spoken)
        }
    }

    // ---------- installing

    @Test
    fun `the lesson is added once, with its deck, cards and introduction`() = runTest {
        installer.installMissing(listOf(lesson))

        assertEquals(listOf("English", "Français", "Français::Grammaire", deckName), db.deckDao().all().map { it.name })
        val deck = db.deckDao().byName(deckName)!!
        assertEquals(db.deckDao().byName("Français")!!.configId, deck.configId)
        assertTrue(deck.description.contains("Asking questions"))
        // 10 words with a "listen" and a "say it" card, 18 sentences, a pair with two cards, 10 questions to say.
        assertEquals(10 * 2 + 18 + 2 + 10, db.cardDao().countInDeck(deck.id))
        assertEquals(lesson.notes.size, db.noteDao().count())
        assertEquals(setOf("fr-g03:${lesson.version}"), settings.installedLessons.first())

        installer.installMissing(listOf(lesson)) // the next app start
        assertEquals(lesson.notes.size, db.noteDao().count())
    }

    @Test
    fun `every card renders, with French audio where it should`() = runTest {
        installer.installMissing(listOf(lesson))
        assertEveryCardRenders(db, notes, lesson)
    }

    @Test
    fun `everything is heard before it is said, and the questions to say come last`() = runTest {
        installer.installMissing(listOf(lesson))
        val deck = db.deckDao().byName(deckName)!!
        val order = db.cardDao().inDecks(listOf(deck.id)).filter { it.state == CardState.New }.sortedWith(compareBy({ it.due }, { it.id }))
            .map { "${id(db.noteDao().byId(it.noteId)!!.guid)}:${it.ord}" }
        assertEquals(50, order.size)
        for (note in words) {
            val id = id(note.guid)
            assertTrue("$id: listen (1) before say it (0)", order.indexOf("$id:1") < order.indexOf("$id:0"))
        }
        assertEquals(order.indexOf("word-qu-est-ce-que:0") + 1, order.indexOf("pair-est-ce-que:0"))
        val lastSentence = order.indexOfLast { it.startsWith("cloze-") }
        assertTrue(order.withIndex().filter { it.value.startsWith("ask-") }.all { it.index > lastSentence })
        assertTrue(order.indexOf("pair-est-ce-que:1") < order.indexOfFirst { it.startsWith("cloze-") })
    }

    @Test
    fun `the first study day brings the question words to listen to, the pair and the yes-no questions`() = runTest {
        installer.installMissing(listOf(lesson))
        val study = StudyRepository(db, TestClock) { StudyCalendar(ZoneOffset.UTC, dayStartHour = 4) }
        val queue = study.queue(db.deckDao().byName(deckName)!!.id)
        val first = queue.newCards.map { "${id(db.noteDao().byId(it.noteId)!!.guid)}:${db.cardDao().byId(it.id)!!.ord}" }
        assertEquals(
            words.map { "${id(it.guid)}:1" } + "pair-est-ce-que:0" +
                listOf("est-ce-que", "qu", "inversion", "si").map { "cloze-oui-non-$it:0" },
            first,
        )
    }
}
