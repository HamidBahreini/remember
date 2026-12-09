package io.github.hamidbahreini.remember.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.data.repositories.DeckRepository
import io.github.hamidbahreini.remember.data.repositories.LessonInstaller
import io.github.hamidbahreini.remember.data.repositories.NoteRepository
import io.github.hamidbahreini.remember.data.repositories.StudyRepository
import io.github.hamidbahreini.remember.data.seed.BuiltInLessons
import io.github.hamidbahreini.remember.review.template.CardFaces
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

/** The grammar lesson "Les verbes en -er au présent + ne … pas" (SPEC §5.7). */
@RunWith(RobolectricTestRunner::class)
class VerbsLessonTest {
    private lateinit var db: RememberDatabase
    private lateinit var notes: NoteRepository
    private lateinit var settings: AppSettings
    private lateinit var installer: LessonInstaller
    private val lesson = BuiltInLessons.VerbesEnEr
    private val deckName = "Français::Grammaire::02 Les verbes en -er + ne … pas"
    private val cloze = Regex("""\{\{c(\d+)::([^}]+)\}\}""")

    @Before fun open() {
        val app = RuntimeEnvironment.getApplication()
        db = testDatabase(starterContent = true)
        notes = NoteRepository(db, TestClock)
        settings = AppSettings(PreferenceDataStoreFactory.create { File(app.cacheDir, "verbs-${System.nanoTime()}.preferences_pb") })
        installer = LessonInstaller(db, DeckRepository(db, TestClock), notes, settings)
    }

    @After fun close() { db.close() }

    private fun plain(html: String) = html.replace(Regex("<[^>]+>"), "")
    private fun ofType(key: String) = lesson.notes.filter { it.noteTypeKey == key }
    private val forms get() = ofType("french-word").filter { it.fields["Sentence"].isNullOrEmpty() }
    private val verbs get() = ofType("french-word").filter { !it.fields["Sentence"].isNullOrEmpty() }
    private fun id(guid: String) = guid.removePrefix("remember:fr-g02:")

    // ---------- the content

    @Test
    fun `the nine forms of aimer, ten verbs, seventeen sentences and two pairs`() {
        assertEquals(
            listOf("j'aime", "tu aimes", "il aime", "elle aime", "on aime", "nous aimons", "vous aimez", "ils aiment", "elles aiment"),
            forms.map { it.fields.getValue("Word") },
        )
        assertEquals(10, verbs.size)
        assertEquals(17, ofType("cloze").size)
        assertEquals(2, ofType("minimal-pair").size)
        assertEquals(lesson.notes.size, lesson.notes.map { it.guid }.toSet().size)
        assertTrue(lesson.notes.all { it.guid.startsWith("remember:fr-g02:") })
        for (note in lesson.notes) assertFalse("${note.guid}: the IPA is stored without slashes", '/' in note.fields["IPA"].orEmpty())
    }

    @Test
    fun `every verb is an -er verb, with its IPA and a sentence that uses it`() {
        for (note in verbs) {
            val f = note.fields
            val verb = f.getValue("Word")
            assertTrue(verb, verb.endsWith("er"))
            assertTrue("$verb: /${f["IPA"]}/ ends in /e/", f.getValue("IPA").endsWith("e"))
            assertTrue("$verb: meaning", f.getValue("Meaning").startsWith("to "))
            val sentence = f.getValue("Sentence")
            val bold = Regex("<b>(.*?)</b>").find(sentence)?.groupValues?.get(1).orEmpty()
            assertTrue("$verb: “$bold” in “$sentence” is a form of it", bold.startsWith(verb.removeSuffix("er")))
            assertTrue("$verb: the sentence ends like a sentence", plain(sentence).last() in ".?!")
            assertTrue("$verb: the sentence starts with a capital", plain(sentence).first().isUpperCase())
            assertTrue("$verb: meaning of the sentence", f.getValue("SentenceMeaning").isNotBlank())
        }
    }

    @Test
    fun `every sentence has a gap, and the last six are negative`() {
        val sentences = ofType("cloze")
        for (note in sentences) {
            val text = note.fields.getValue("Text")
            val gaps = cloze.findAll(text).toList()
            assertTrue("$text: a gap", gaps.isNotEmpty())
            assertTrue("$text: one card", gaps.all { it.groupValues[1] == "1" })
            val full = plain(text.replace(cloze, "$2"))
            assertTrue(text, full.first().isUpperCase() && full.last() in ".?!")
            assertTrue(text, note.fields.getValue("Meaning").isNotBlank())
        }
        val negative = sentences.filter { Regex("""\bpas\b""").containsMatchIn(it.fields.getValue("Text").replace(cloze, "$2")) }
        assertEquals(sentences.takeLast(6), negative)
    }

    @Test
    fun `French text has a non-breaking space before question marks, hours and dollars`() {
        val french = lesson.notes.flatMap { note -> listOf("Word", "Sentence", "Text", "WordA", "WordB").mapNotNull { note.fields[it] } } +
            Regex("""\[tts fr_FR:([^\]]+)]""").findAll(lesson.intro).map { it.groupValues[1] }
        val all = french + lesson.notes.flatMap { note -> listOf("Notes", "Extra").mapNotNull { note.fields[it] } }
        for (text in all) {
            assertFalse(text, Regex("""(?<!\u00A0)[?!]""").containsMatchIn(plain(text)))
            assertFalse(text, Regex("""\d( |\u00A0)?(h|\$)(?![a-z])""").findAll(text).any { it.groupValues[1] != "\u00A0" })
        }
        assertTrue(french.any { it.endsWith("\u00A0?") })
        assertTrue(french.any { "8\u00A0h\u00A015" in it })
    }

    @Test
    fun `liaison is marked in the IPA of exactly the forms that have one`() {
        val withLiaison = forms.filter { "‿" in it.fields.getValue("IPA") }.map { it.fields.getValue("Word") }
        assertEquals(listOf("on aime", "nous aimons", "vous aimez", "ils aiment", "elles aiment"), withLiaison)
        fun ipa(word: String) = forms.first { it.fields["Word"] == word }.fields.getValue("IPA")
        assertEquals("ʒɛm", ipa("j'aime"))
        assertEquals("il ɛm", ipa("il aime"))
        assertEquals("il.z‿ɛm", ipa("ils aiment"))
        // The pairs: the singular has no liaison, the plural one with /z/.
        for (pair in ofType("minimal-pair")) {
            val note = pair.fields.getValue("Note")
            assertTrue(note, note.contains("/il.z‿ɛm/") || note.contains("/ɛl.z‿a.bit/"))
        }
    }

    @Test
    fun `the introduction shows both tables, the endings and ne pas, with a play button for each example`() {
        val intro = DeckIntro.render(lesson.intro)
        assertFalse("no mark is left unrendered", intro.html.contains("[tts"))
        val spoken = intro.playItems.map { (it as PlayItem.Tts).also { item -> assertEquals("fr_FR", item.locale) }.text }
        assertTrue(spoken.none { "‿" in it })
        // The two tables first: parler, then the forms of aimer that the cards teach.
        val parler = listOf("je parle", "tu parles", "il parle", "elle parle", "on parle", "nous parlons", "vous parlez", "ils parlent", "elles parlent")
        assertEquals(parler + forms.map { it.fields.getValue("Word") }, spoken.take(18))
        assertEquals(2, Regex("<table class=\"forms\">").findAll(intro.html).count())
        assertTrue(intro.html.contains("nous<span class=\"tie\">‿</span>aimons"))
        for (phrase in listOf(
            "ils aiment", "nous mangeons", "nous commençons", "J'habite à Toronto depuis deux ans.", "Je t'aime.",
            "Je ne parle pas anglais.", "Je n'aime pas le froid.", "Je n'ai pas de voiture.", "Il n'a pas d'enfants.",
            "Je n'aime pas le café.", "Ce n'est pas un problème.", "Je parle pas anglais.",
        )) {
            assertTrue("a play button for '$phrase'", phrase in spoken.drop(18))
        }
        assertTrue(intro.html.contains("<b>\u2011e, \u2011es, \u2011e, \u2011ons, \u2011ez, \u2011ent</b>"))
    }

    @Test
    fun `an ending never breaks after its hyphen, and French read aloud keeps plain hyphens`() {
        val startsWithHyphen = Regex("""(?<=[\s>(])-(?=\p{L})""")
        val texts = lesson.notes.flatMap { it.fields.values } + lesson.intro
        for (text in texts) assertFalse(text, startsWithHyphen.containsMatchIn(text))
        assertTrue(lesson.intro.contains("<h2>\u2011er verbs"))
        assertTrue(lesson.notes.any { "<b>\u2011ent</b>" in it.fields["Notes"].orEmpty() })
        // Nothing that is spoken: the words, the sentences and the French of the introduction.
        val spoken = lesson.notes.flatMap { note -> listOf("Word", "Sentence", "Text", "WordA", "WordB").mapNotNull { note.fields[it] } } +
            DeckIntro.render(lesson.intro).playItems.map { (it as PlayItem.Tts).text }
        for (text in spoken) assertFalse(text, '\u2011' in text)
    }

    // ---------- installing

    @Test
    fun `the lesson is added once, with its deck, cards and introduction`() = runTest {
        installer.installMissing(listOf(lesson))

        assertEquals(listOf("English", "Français", "Français::Grammaire", deckName), db.deckDao().all().map { it.name })
        val deck = db.deckDao().byName(deckName)!!
        assertEquals(db.deckDao().byName("Français")!!.configId, deck.configId)
        assertTrue(deck.description.contains("verbs in the present tense, and ne … pas"))
        // 9 forms and 10 verbs with a "listen" and a "say it" card, 17 sentences, 2 pairs with two cards each.
        assertEquals(9 * 2 + 10 * 2 + 17 + 2 * 2, db.cardDao().countInDeck(deck.id))
        assertEquals(lesson.notes.size, db.noteDao().count())
        assertEquals(setOf("fr-g02:1"), settings.installedLessons.first())

        installer.installMissing(listOf(lesson)) // the next app start
        assertEquals(lesson.notes.size, db.noteDao().count())
    }

    @Test
    fun `every card renders, with French audio where it should`() = runTest {
        installer.installMissing(listOf(lesson))
        val types = notes.noteTypes().associateBy { it.id }
        for (lessonNote in lesson.notes) {
            val note = db.noteDao().byGuid(lessonNote.guid)!!
            val type = types.getValue(note.noteTypeId)
            for (card in db.cardDao().ofNote(note.id)) {
                val faces = CardFaces.render(type, note.fields, card.ord, "fr_FR")!!
                val name = "${id(lessonNote.guid)} card ${card.ord}"
                assertEquals(name, emptyList<String>(), faces.front.problems + faces.back.problems)
                val spoken = (faces.front.playItems + faces.back.playItems).filterIsInstance<PlayItem.Tts>()
                assertTrue("$name: audio", spoken.isNotEmpty() && spoken.all { it.locale == "fr_FR" && "{{" !in it.text })
                when (type.builtInKey) {
                    "french-word" -> {
                        val word = note.fields.getValue("Word")
                        // A verb's sentence is read aloud on the back, without the bold and with an ordinary space.
                        val sentence = note.fields["Sentence"]?.takeIf { it.isNotEmpty() }?.let { PlayItem.Tts("fr_FR", plain(it).replace('\u00A0', ' ')) }
                        if (card.ord == 0) { // say it: the English cue, no French and no audio before the answer
                            assertTrue(name, faces.front.html.contains(note.fields.getValue("Meaning")) && !faces.front.html.contains(">$word<"))
                            assertTrue(name, faces.front.playItems.isEmpty())
                            assertEquals(name, listOfNotNull(PlayItem.Tts("fr_FR", word), sentence), faces.back.playItems)
                        } else { // listen: the audio, no text before the answer
                            assertEquals(name, listOf(PlayItem.Tts("fr_FR", word)), faces.front.playItems)
                            assertFalse(name, plain(faces.front.html).contains(note.fields.getValue("Meaning")))
                        }
                        assertTrue(name, faces.back.html.contains(note.fields.getValue("IPA")))
                    }
                    "cloze" -> {
                        assertTrue(name, faces.front.html.contains("[...]") && faces.front.html.contains(note.fields.getValue("Meaning")))
                        assertTrue(name, faces.front.playItems.isEmpty())
                        val full = note.fields.getValue("Text").replace(cloze, "$2").replace('\u00A0', ' ')
                        assertEquals(name, listOf(PlayItem.Tts("fr_FR", full)), faces.back.playItems)
                    }
                    "minimal-pair" -> {
                        val (heard, meaning, other) = if (card.ord == 0) Triple("WordA", "MeaningA", "MeaningB") else Triple("WordB", "MeaningB", "MeaningA")
                        assertEquals(name, listOf(PlayItem.Tts("fr_FR", note.fields.getValue(heard))), faces.front.playItems)
                        assertTrue(name, faces.front.html.contains(note.fields.getValue("WordA")) && faces.front.html.contains(note.fields.getValue("WordB")))
                        assertFalse(name, faces.front.html.contains(note.fields.getValue("MeaningA")))
                        assertTrue(name, faces.back.html.contains(note.fields.getValue(meaning)) && !faces.back.html.contains(">${note.fields.getValue(other)}<"))
                    }
                }
            }
        }
    }

    @Test
    fun `everything is heard before it is said, and each pair comes after what it needs`() = runTest {
        installer.installMissing(listOf(lesson))
        val deck = db.deckDao().byName(deckName)!!
        val order = db.cardDao().inDecks(listOf(deck.id)).filter { it.state == CardState.New }.sortedWith(compareBy({ it.due }, { it.id }))
            .map { "${id(db.noteDao().byId(it.noteId)!!.guid)}:${it.ord}" }
        assertEquals(59, order.size)
        for (note in ofType("french-word")) {
            val id = id(note.guid)
            assertTrue("$id: listen (1) before say it (0)", order.indexOf("$id:1") < order.indexOf("$id:0"))
        }
        assertEquals(order.indexOf("form-aimer-ils:0") + 1, order.indexOf("pair-il-aime:0"))
        assertTrue(order.indexOf("form-aimer-il:1") < order.indexOf("pair-il-aime:0"))
        assertEquals(order.indexOf("verb-habiter:0") + 1, order.indexOf("pair-elle-habite:0"))
        // The sentences come after the verbs they use.
        assertTrue(order.indexOf("verb-couter:0") < order.indexOf("cloze-present-je:0"))
    }

    @Test
    fun `the first study day brings the forms of aimer to listen to, the first pair and the first verbs`() = runTest {
        installer.installMissing(listOf(lesson))
        val study = StudyRepository(db, TestClock) { StudyCalendar(ZoneOffset.UTC, dayStartHour = 4) }
        val queue = study.queue(db.deckDao().byName(deckName)!!.id)
        val first = queue.newCards.map { "${id(db.noteDao().byId(it.noteId)!!.guid)}:${db.cardDao().byId(it.id)!!.ord}" }
        val aimer = listOf("je", "tu", "il", "elle", "on", "nous", "vous", "ils").map { "form-aimer-$it:1" }
        assertEquals(
            aimer + "pair-il-aime:0" + "form-aimer-elles:1" + listOf("parler", "habiter").map { "verb-$it:1" } + "pair-elle-habite:0" +
                listOf("travailler", "etudier").map { "verb-$it:1" },
            first,
        )
    }
}
