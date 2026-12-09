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

/** The vocabulary lesson "Les nombres, l'heure, les jours et les prix" (SPEC §5.7). */
@RunWith(RobolectricTestRunner::class)
class NumbersLessonTest {
    private lateinit var db: RememberDatabase
    private lateinit var notes: NoteRepository
    private lateinit var settings: AppSettings
    private lateinit var installer: LessonInstaller
    private val lesson = BuiltInLessons.NombresHeuresJoursPrix
    private val deckName = "Français::Vocabulaire::02 Nombres, heure, jours et prix"
    private val cloze = Regex("""\{\{c(\d+)::([^}]+)\}\}""")
    private val days = listOf("lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi", "dimanche")

    @Before fun open() {
        val app = RuntimeEnvironment.getApplication()
        db = testDatabase(starterContent = true)
        notes = NoteRepository(db, TestClock)
        settings = AppSettings(PreferenceDataStoreFactory.create { File(app.cacheDir, "numbers-${System.nanoTime()}.preferences_pb") })
        installer = LessonInstaller(db, DeckRepository(db, TestClock), notes, settings)
    }

    @After fun close() { db.close() }

    private fun plain(html: String) = html.replace(Regex("<[^>]+>"), "")
    private fun ofType(key: String) = lesson.notes.filter { it.noteTypeKey == key }
    private val numbers get() = ofType("french-word").filter { it.fields["Sentence"].isNullOrEmpty() }
    private val dayNotes get() = ofType("french-word").filter { !it.fields["Sentence"].isNullOrEmpty() }
    private fun id(guid: String) = guid.removePrefix("remember:fr-v02:")

    /** Everything that is read aloud: the words, the sentences, the pairs and the French of the introduction. */
    private val spoken get() = lesson.notes.flatMap { note -> listOf("Word", "Sentence", "Text", "WordA", "WordB").mapNotNull { note.fields[it] } }
        .map { it.replace(cloze, "$2") } + DeckIntro.render(lesson.intro).playItems.map { (it as PlayItem.Tts).text }

    // ---------- the content

    @Test
    fun `twenty-six numbers, the seven days, fifteen sentences and two pairs`() {
        assertEquals(
            listOf(
                "un", "deux", "trois", "quatre", "cinq", "six", "sept", "huit", "neuf", "dix", "onze", "douze", "treize", "quatorze",
                "quinze", "seize", "vingt", "trente", "quarante", "cinquante", "soixante", "soixante-dix", "quatre-vingts",
                "quatre-vingt-dix", "cent", "mille",
            ),
            numbers.map { it.fields.getValue("Word") },
        )
        // The "Say it" card shows the number in digits; French writes thousands with a space.
        assertEquals(((1..16) + (20..100 step 10)).map { "$it" } + "1\u00A0000", numbers.map { it.fields.getValue("Meaning") })
        assertEquals(days, dayNotes.map { it.fields.getValue("Word") })
        assertEquals(listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"), dayNotes.map { it.fields.getValue("Meaning") })
        assertEquals(15, ofType("cloze").size)
        assertEquals(2, ofType("minimal-pair").size)
        assertEquals(lesson.notes.size, lesson.notes.map { it.guid }.toSet().size)
        assertTrue(lesson.notes.all { it.guid.startsWith("remember:fr-v02:") })
        for (note in lesson.notes) {
            assertFalse("${note.guid}: the IPA is stored without slashes", '/' in note.fields["IPA"].orEmpty())
            assertTrue("${note.guid}: no picture", note.media.isEmpty())
        }
    }

    @Test
    fun `the days are masculine, without a capital, each with a sentence that uses it`() {
        for (note in dayNotes) {
            val f = note.fields
            val day = f.getValue("Word")
            assertEquals(day, "m", f["Gender"])
            assertTrue(day, day.first().isLowerCase())
            val sentence = f.getValue("Sentence")
            val bold = Regex("<b>(.*?)</b>").find(sentence)?.groupValues?.get(1).orEmpty()
            assertEquals("$day in “$sentence”", day, bold.lowercase())
            assertTrue("$day: the sentence starts with a capital and ends like a sentence", plain(sentence).first().isUpperCase() && plain(sentence).last() in ".?!")
            assertTrue("$day: meaning of the sentence", f.getValue("SentenceMeaning").isNotBlank())
        }
    }

    @Test
    fun `every sentence has one gap with a number, a time word or a day`() {
        val words = setOf(
            "un", "une", "deux", "trois", "quatre", "cinq", "six", "sept", "huit", "neuf", "dix", "onze", "douze", "treize", "quatorze",
            "quinze", "seize", "vingt", "vingts", "trente", "quarante", "cinquante", "soixante", "cent", "cents", "mille", "et", "midi", "minuit",
        ) + days
        for (note in ofType("cloze")) {
            val text = note.fields.getValue("Text")
            val gaps = cloze.findAll(text).toList()
            assertEquals(text, 1, gaps.size)
            assertEquals(text, "1", gaps.single().groupValues[1])
            assertTrue(text, gaps.single().groupValues[2].split(' ', '-').all { it in words })
            val full = plain(text.replace(cloze, "$2"))
            assertTrue(text, full.first().isUpperCase() && full.last() in ".?!")
            assertTrue(text, note.fields.getValue("Meaning").isNotBlank())
        }
    }

    @Test
    fun `French that is read aloud has no digits, and every price is written out in the meaning`() {
        // "4,99 $" would be read "quatre virgule quatre-vingt-dix-neuf dollars", so the French says the price in words.
        for (text in spoken) assertFalse(text, text.any { it.isDigit() })
        val prices = ofType("cloze").filter { "dollars" in it.fields.getValue("Text") }
        assertEquals(4, prices.size)
        for (note in prices) assertTrue(note.fields.getValue("Meaning"), Regex("""\d\u00A0\$\)""").containsMatchIn(note.fields.getValue("Meaning")))
    }

    @Test
    fun `French text has a non-breaking space before question marks, in hours and prices and between thousands`() {
        // The French as it is written (speech turns the non-breaking space into an ordinary one).
        val introFrench = Regex("""\[tts fr_FR:([^\]]+)]""").findAll(lesson.intro).map { it.groupValues[1] }.toList()
        val french = lesson.notes.flatMap { note -> listOf("Word", "Sentence", "Text", "WordA", "WordB").mapNotNull { note.fields[it] } } + introFrench
        for (text in french) assertFalse(text, Regex("""(?<!\u00A0)[?!]""").containsMatchIn(plain(text)))
        assertTrue(introFrench.any { it.endsWith("\u00A0?") })
        val written = lesson.notes.flatMap { it.fields.values } + lesson.intro
        for (text in written) {
            assertFalse(text, Regex("""\d( |\u00A0)?(h|\$)(?![a-z])""").findAll(text).any { it.groupValues[1] != "\u00A0" })
            assertFalse(text, Regex("""\d[ ,]\d{3}\b""").containsMatchIn(text.replace(Regex("""\$\d+,\d{3}"""), "")))
        }
        assertTrue(lesson.intro.contains("14\u00A0h\u00A030"))
        assertTrue(lesson.intro.contains("4,99\u00A0$"))
    }

    @Test
    fun `the introduction shows the numbers to twenty and the tens, with a play button for each example`() {
        val intro = DeckIntro.render(lesson.intro)
        assertFalse("no mark is left unrendered", intro.html.contains("[tts"))
        val spoken = intro.playItems.map { (it as PlayItem.Tts).also { item -> assertEquals("fr_FR", item.locale) }.text }
        assertTrue(spoken.none { "‿" in it })
        val toTwenty = listOf(
            "zéro", "un", "deux", "trois", "quatre", "cinq", "six", "sept", "huit", "neuf", "dix", "onze", "douze", "treize", "quatorze",
            "quinze", "seize", "dix-sept", "dix-huit", "dix-neuf", "vingt",
        )
        val tens = listOf("trente", "quarante", "cinquante", "soixante", "soixante-dix", "quatre-vingts", "quatre-vingt-dix", "cent", "mille")
        assertEquals(toTwenty + tens, spoken.take(30))
        assertEquals(2, Regex("<table class=\"forms\">").findAll(intro.html).count())
        for (phrase in listOf(
            "vingt et un", "soixante et onze", "quatre-vingt-un", "deux cent cinquante", "deux mille vingt-six", "dix ans", "neuf heures",
            "Quelle heure est-il ?", "Il est quatorze heures trente.", "vingt et une heures", "cinq heures moins le quart",
            "lundi", "dimanche", "la fin de semaine", "quatre dollars quatre-vingt-dix-neuf", "C'est combien ?", "Ça fait douze dollars.",
        )) {
            assertTrue("a play button for '$phrase'", phrase in spoken.drop(30))
        }
    }

    // ---------- installing

    @Test
    fun `the lesson is added once, with its deck, cards and introduction`() = runTest {
        installer.installMissing(listOf(lesson))

        assertEquals(listOf("English", "Français", "Français::Vocabulaire", deckName), db.deckDao().all().map { it.name })
        val deck = db.deckDao().byName(deckName)!!
        assertEquals(db.deckDao().byName("Français")!!.configId, deck.configId)
        assertTrue(deck.description.contains("Numbers, the time, the days and prices"))
        // 26 numbers and 7 days with a "listen" and a "say it" card, 15 sentences, 2 pairs with two cards each.
        assertEquals(26 * 2 + 7 * 2 + 15 + 2 * 2, db.cardDao().countInDeck(deck.id))
        assertEquals(lesson.notes.size, db.noteDao().count())
        assertEquals(setOf("fr-v02:${lesson.version}"), settings.installedLessons.first())

        installer.installMissing(listOf(lesson)) // the next app start
        assertEquals(lesson.notes.size, db.noteDao().count())
    }

    @Test
    fun `every card renders, with French audio where it should`() = runTest {
        installer.installMissing(listOf(lesson))
        assertEveryCardRenders(db, notes, lesson)
    }

    @Test
    fun `everything is heard before it is said, and each pair comes after both its numbers`() = runTest {
        installer.installMissing(listOf(lesson))
        val deck = db.deckDao().byName(deckName)!!
        val order = db.cardDao().inDecks(listOf(deck.id)).filter { it.state == CardState.New }.sortedWith(compareBy({ it.due }, { it.id }))
            .map { "${id(db.noteDao().byId(it.noteId)!!.guid)}:${it.ord}" }
        assertEquals(85, order.size)
        for (note in ofType("french-word")) {
            val id = id(note.guid)
            assertTrue("$id: listen (1) before say it (0)", order.indexOf("$id:1") < order.indexOf("$id:0"))
        }
        assertEquals(order.indexOf("number-12:0") + 1, order.indexOf("pair-deux-douze:0"))
        assertEquals(order.indexOf("number-16:0") + 1, order.indexOf("pair-treize-seize:0"))
        // The sentences come after the numbers and the days they use.
        assertTrue(order.indexOf("day-dimanche:0") < order.indexOf("cloze-time-14h30:0"))
    }

    @Test
    fun `the first study day brings the numbers one to fourteen to listen to and the first pair`() = runTest {
        installer.installMissing(listOf(lesson))
        val study = StudyRepository(db, TestClock) { StudyCalendar(ZoneOffset.UTC, dayStartHour = 4) }
        val queue = study.queue(db.deckDao().byName(deckName)!!.id)
        val first = queue.newCards.map { "${id(db.noteDao().byId(it.noteId)!!.guid)}:${db.cardDao().byId(it.id)!!.ord}" }
        assertEquals((1..12).map { "number-$it:1" } + "pair-deux-douze:0" + listOf(13, 14).map { "number-$it:1" }, first)
    }
}
