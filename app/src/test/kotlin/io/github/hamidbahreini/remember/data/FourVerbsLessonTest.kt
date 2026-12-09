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

/** The grammar lesson "aller, faire, venir, prendre + le futur proche" (SPEC §5.7). */
@RunWith(RobolectricTestRunner::class)
class FourVerbsLessonTest {
    private lateinit var db: RememberDatabase
    private lateinit var notes: NoteRepository
    private lateinit var settings: AppSettings
    private lateinit var installer: LessonInstaller
    private val lesson = BuiltInLessons.AllerFaireVenirPrendre
    private val deckName = "Français::Grammaire::04 aller, faire, venir, prendre"
    private val cloze = Regex("""\{\{c(\d+)::([^}]+)\}\}""")
    private val forms = listOf(
        "je vais", "tu vas", "il va", "nous allons", "vous allez", "ils vont",
        "je fais", "tu fais", "il fait", "nous faisons", "vous faites", "ils font",
        "je viens", "tu viens", "il vient", "nous venons", "vous venez", "ils viennent",
        "je prends", "tu prends", "il prend", "nous prenons", "vous prenez", "ils prennent",
    )

    @Before fun open() {
        val app = RuntimeEnvironment.getApplication()
        db = testDatabase(starterContent = true)
        notes = NoteRepository(db, TestClock)
        settings = AppSettings(PreferenceDataStoreFactory.create { File(app.cacheDir, "fourverbs-${System.nanoTime()}.preferences_pb") })
        installer = LessonInstaller(db, DeckRepository(db, TestClock), notes, settings)
    }

    @After fun close() { db.close() }

    private fun plain(html: String) = html.replace(Regex("<[^>]+>"), "")
    private fun ofType(key: String) = lesson.notes.filter { it.noteTypeKey == key }
    private fun id(guid: String) = guid.removePrefix("remember:fr-g04:")

    /** Everything that is read aloud: the forms, the sentences, the pairs and the French of the introduction. */
    private val spoken get() = lesson.notes.flatMap { note -> listOf("Word", "Text", "WordA", "WordB").mapNotNull { note.fields[it] } }
        .map { it.replace(cloze, "$2") } + DeckIntro.render(lesson.intro).playItems.map { (it as PlayItem.Tts).text }

    // ---------- the content

    @Test
    fun `six forms of each of the four verbs, eighteen sentences and three pairs`() {
        assertEquals(forms, ofType("french-word").map { it.fields.getValue("Word") })
        assertEquals(18, ofType("cloze").size)
        assertEquals(
            listOf("ils vont" to "ils font", "il vient" to "ils viennent", "il prend" to "ils prennent"),
            ofType("minimal-pair").map { it.fields.getValue("WordA") to it.fields.getValue("WordB") },
        )
        assertEquals(lesson.notes.size, lesson.notes.map { it.guid }.toSet().size)
        assertTrue(lesson.notes.all { it.guid.startsWith("remember:fr-g04:") })
        for (note in lesson.notes) assertFalse("${note.guid}: the IPA is stored without slashes", '/' in note.fields["IPA"].orEmpty())
        // Each "Say it" cue points to exactly one form.
        assertEquals(forms.size, ofType("french-word").map { it.fields.getValue("Meaning") }.toSet().size)
    }

    @Test
    fun `liaison is marked in the IPA of exactly the forms that have one`() {
        val words = ofType("french-word")
        assertEquals(listOf("nous allons", "vous allez"), words.filter { "‿" in it.fields.getValue("IPA") }.map { it.fields.getValue("Word") })
        fun ipa(word: String) = words.first { it.fields["Word"] == word }.fields.getValue("IPA")
        assertEquals("il vɔ̃", ipa("ils vont"))
        assertEquals("il fɔ̃", ipa("ils font"))
        assertEquals("il vjɛn", ipa("ils viennent"))
        assertEquals("il pʁɛn", ipa("ils prennent"))
        assertEquals("nu fə.zɔ̃", ipa("nous faisons"))
    }

    @Test
    fun `every sentence has one gap, and the last five are in the near future`() {
        val sentences = ofType("cloze")
        for (note in sentences) {
            val text = note.fields.getValue("Text")
            val gaps = cloze.findAll(text).toList()
            assertEquals(text, 1, gaps.size)
            assertEquals(text, "1", gaps.single().groupValues[1])
            val full = plain(text.replace(cloze, "$2"))
            assertTrue(text, full.first().isUpperCase() && full.last() in ".?!")
            assertTrue(text, note.fields.getValue("Meaning").isNotBlank())
        }
        val future = Regex("""\b(vais|vas|va|allons|allez|vont)( pas)? (\p{L}+(er|ir|re))\b""")
        assertEquals(sentences.takeLast(5), sentences.filter { future.containsMatchIn(it.fields.getValue("Text").replace(cloze, "$2")) })
    }

    @Test
    fun `French text has a non-breaking space before question marks, hours and dollars`() {
        val introFrench = Regex("""\[tts fr_FR:([^\]]+)]""").findAll(lesson.intro).map { it.groupValues[1] }.toList()
        val french = lesson.notes.flatMap { note -> listOf("Word", "Text", "WordA", "WordB").mapNotNull { note.fields[it] } } + introFrench
        for (text in french) assertFalse(text, Regex("""(?<!\u00A0)[?!]""").containsMatchIn(plain(text)))
        assertTrue(french.any { it.endsWith("\u00A0?") })
        for (text in lesson.notes.flatMap { it.fields.values } + lesson.intro) {
            assertFalse(text, Regex("""\d( |\u00A0)?(h|\$)(?![a-z])""").findAll(text).any { it.groupValues[1] != "\u00A0" })
        }
        for (text in spoken) assertFalse(text, text.any { it.isDigit() })
    }

    @Test
    fun `the introduction shows the four verbs and the near future, with a play button for each example`() {
        val intro = DeckIntro.render(lesson.intro)
        assertFalse("no mark is left unrendered", intro.html.contains("[tts"))
        val spoken = intro.playItems.map { (it as PlayItem.Tts).also { item -> assertEquals("fr_FR", item.locale) }.text }
        assertTrue(spoken.none { "‿" in it })
        assertEquals(forms, spoken.take(forms.size))
        assertEquals(4, Regex("<table class=\"forms\">").findAll(intro.html).count())
        assertTrue(intro.html.contains("nous<span class=\"tie\">‿</span>allons"))
        for (phrase in listOf(
            "Je vais au travail.", "Elle va à la pharmacie.", "Tu vas à l'épicerie ?", "Ils font du ski.", "Il fait froid.",
            "Je viens du Mexique.", "Elle vient de France.", "Je prends le métro.", "Je prends un café.", "il vient", "ils viennent",
            "il prend", "ils prennent", "ils vont", "ils font", "Je vais étudier ce soir.", "Il va neiger demain.",
            "Je ne vais pas travailler samedi.", "demain", "ce soir", "la semaine prochaine", "en fin de semaine",
        )) {
            assertTrue("a play button for '$phrase'", phrase in spoken.drop(forms.size))
        }
    }

    @Test
    fun `an ending never breaks after its hyphen, and French read aloud keeps plain hyphens`() {
        val startsWithHyphen = Regex("""(?<=[\s>(])-(?=\p{L})""")
        for (text in lesson.notes.flatMap { it.fields.values } + lesson.intro) assertFalse(text, startsWithHyphen.containsMatchIn(text))
        assertTrue(lesson.notes.any { "‑tes" in it.fields["Notes"].orEmpty() })
        for (text in spoken) assertFalse(text, '‑' in text)
    }

    // ---------- installing

    @Test
    fun `the lesson is added once, with its deck, cards and introduction`() = runTest {
        installer.installMissing(listOf(lesson))

        assertEquals(listOf("English", "Français", "Français::Grammaire", deckName), db.deckDao().all().map { it.name })
        val deck = db.deckDao().byName(deckName)!!
        assertEquals(db.deckDao().byName("Français")!!.configId, deck.configId)
        assertTrue(deck.description.contains("aller, faire, venir, prendre, and the near future"))
        // 24 forms with a "listen" and a "say it" card, 18 sentences, 3 pairs with two cards each.
        assertEquals(24 * 2 + 18 + 3 * 2, db.cardDao().countInDeck(deck.id))
        assertEquals(lesson.notes.size, db.noteDao().count())
        assertEquals(setOf("fr-g04:${lesson.version}"), settings.installedLessons.first())

        installer.installMissing(listOf(lesson)) // the next app start
        assertEquals(lesson.notes.size, db.noteDao().count())
    }

    @Test
    fun `every card renders, with French audio where it should`() = runTest {
        installer.installMissing(listOf(lesson))
        assertEveryCardRenders(db, notes, lesson)
    }

    @Test
    fun `everything is heard before it is said, and each pair comes after both its forms`() = runTest {
        installer.installMissing(listOf(lesson))
        val deck = db.deckDao().byName(deckName)!!
        val order = db.cardDao().inDecks(listOf(deck.id)).filter { it.state == CardState.New }.sortedWith(compareBy({ it.due }, { it.id }))
            .map { "${id(db.noteDao().byId(it.noteId)!!.guid)}:${it.ord}" }
        assertEquals(72, order.size)
        for (note in ofType("french-word")) {
            val id = id(note.guid)
            assertTrue("$id: listen (1) before say it (0)", order.indexOf("$id:1") < order.indexOf("$id:0"))
        }
        assertEquals(order.indexOf("form-faire-ils:0") + 1, order.indexOf("pair-vont-font:0"))
        assertEquals(order.indexOf("form-venir-ils:0") + 1, order.indexOf("pair-vient-viennent:0"))
        assertEquals(order.indexOf("form-prendre-ils:0") + 1, order.indexOf("pair-prend-prennent:0"))
        assertTrue(order.indexOf("pair-prend-prennent:1") < order.indexOfFirst { it.startsWith("cloze-") })
    }

    @Test
    fun `the first study day brings aller and faire to listen to, the first pair and the start of venir`() = runTest {
        installer.installMissing(listOf(lesson))
        val study = StudyRepository(db, TestClock) { StudyCalendar(ZoneOffset.UTC, dayStartHour = 4) }
        val queue = study.queue(db.deckDao().byName(deckName)!!.id)
        val first = queue.newCards.map { "${id(db.noteDao().byId(it.noteId)!!.guid)}:${db.cardDao().byId(it.id)!!.ord}" }
        val persons = listOf("je", "tu", "il", "nous", "vous", "ils")
        assertEquals(
            persons.map { "form-aller-$it:1" } + persons.map { "form-faire-$it:1" } + "pair-vont-font:0" +
                listOf("je", "tu").map { "form-venir-$it:1" },
            first,
        )
    }
}
