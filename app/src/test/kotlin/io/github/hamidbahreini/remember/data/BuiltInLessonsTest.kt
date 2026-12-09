package io.github.hamidbahreini.remember.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.data.entities.NoteSource
import io.github.hamidbahreini.remember.data.entities.ReviewLogEntity
import io.github.hamidbahreini.remember.data.entities.Tags
import io.github.hamidbahreini.remember.srs.Rating
import io.github.hamidbahreini.remember.data.repositories.DeckRepository
import io.github.hamidbahreini.remember.data.repositories.LessonInstaller
import io.github.hamidbahreini.remember.data.repositories.NoteRepository
import io.github.hamidbahreini.remember.data.repositories.StudyRepository
import io.github.hamidbahreini.remember.data.seed.BuiltInLessons
import io.github.hamidbahreini.remember.review.template.CardFaces
import io.github.hamidbahreini.remember.review.template.DeckIntro
import io.github.hamidbahreini.remember.review.template.PlayItem
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.settings.AppSettings
import io.github.hamidbahreini.remember.ui.screens.settings.SettingsViewModel
import io.github.hamidbahreini.remember.srs.CardState
import io.github.hamidbahreini.remember.srs.StudyCalendar
import java.io.File
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class BuiltInLessonsTest {
    private lateinit var db: RememberDatabase
    private lateinit var decks: DeckRepository
    private lateinit var notes: NoteRepository
    private lateinit var settings: AppSettings
    private lateinit var installer: LessonInstaller
    private val lesson = BuiltInLessons.EtreAvoirPresent
    private val deckName = "Français::Grammaire::01 être & avoir (présent)"

    private fun newSettings() = AppSettings(
        PreferenceDataStoreFactory.create { File(RuntimeEnvironment.getApplication().cacheDir, "lessons-${System.nanoTime()}.preferences_pb") },
    )

    @Before fun open() {
        db = testDatabase(starterContent = true)
        decks = DeckRepository(db, TestClock)
        notes = NoteRepository(db, TestClock)
        settings = newSettings()
        installer = LessonInstaller(db, decks, notes, settings)
    }

    @After fun close() { db.close() }

    private suspend fun lessonDeck() = db.deckDao().byName(deckName)

    // ---------- the content

    @Test
    fun `the lesson has every form of both verbs, the sentences and the two pairs`() {
        assertEquals(deckName, lesson.deckName)
        val words = lesson.notes.filter { it.noteTypeKey == "french-word" }.map { it.fields.getValue("Word") }
        assertEquals(
            listOf(
                "je suis", "tu es", "il est", "elle est", "on est", "nous sommes", "vous êtes", "ils sont", "elles sont",
                "j'ai", "tu as", "il a", "elle a", "on a", "nous avons", "vous avez", "ils ont", "elles ont",
            ),
            words,
        )
        val sentences = lesson.notes.filter { it.noteTypeKey == "cloze" }
        assertEquals(18, sentences.size)
        // Every form appears in at least one sentence.
        val fullSentences = sentences.map { it.fields.getValue("Text").replace(Regex("""\{\{c1::([^}]+)\}\}"""), "$1").lowercase() }
        for (form in words) {
            assertTrue("'$form' in a sentence", fullSentences.any { Regex("(^|\\s)${Regex.escape(form)}(\\s|$)").containsMatchIn(it) })
        }
        assertEquals(2, lesson.notes.count { it.noteTypeKey == "minimal-pair" })
        assertEquals("every note has its own guid", lesson.notes.size, lesson.notes.map { it.guid }.toSet().size)

        for (note in lesson.notes.filter { it.noteTypeKey == "french-word" }) {
            assertTrue("${note.guid}: meaning", note.fields.getValue("Meaning").isNotBlank())
            assertTrue("${note.guid}: IPA", note.fields.getValue("IPA").isNotBlank())
        }
        for (note in sentences) {
            val text = note.fields.getValue("Text")
            assertEquals("${note.guid}: exactly one gap", 1, Regex("""\{\{c1::[^}]+\}\}""").findAll(text).count())
            assertTrue("${note.guid}: English meaning", note.fields.getValue("Meaning").isNotBlank())
            assertTrue("${note.guid}: ends like a sentence", text.endsWith(".") || text.endsWith(" ?"))
        }
    }

    @Test
    fun `French text has a non-breaking space before question and exclamation marks`() {
        val french = lesson.notes.flatMap { note -> listOf("Word", "Text", "WordA", "WordB").mapNotNull { note.fields[it] } } +
            Regex("""\[tts fr_FR:([^\]]+)]""").findAll(lesson.intro).map { it.groupValues[1] } +
            SettingsViewModel.Samples.getValue(DeckLanguage.French)
        val unprotected = Regex("""(?<![\u00A0\u202F])[?!]""")
        for (text in french) assertFalse(text, unprotected.containsMatchIn(text))
        assertTrue(french.any { it.endsWith("\u00A0?") })
    }

    @Test
    fun `liaison is marked in the IPA of exactly the forms that have one`() {
        val withLiaison = lesson.notes.filter { "‿" in it.fields["IPA"].orEmpty() }.map { it.fields.getValue("Word") }
        assertEquals(listOf("on est", "vous êtes", "on a", "nous avons", "vous avez", "ils ont", "elles ont"), withLiaison)
        // "ils sont" has /s/, "ils ont" has /z/: the pair the lesson is about.
        fun ipa(word: String) = lesson.notes.first { it.fields["Word"] == word }.fields.getValue("IPA")
        assertEquals("il sɔ̃", ipa("ils sont"))
        assertEquals("il.z‿ɔ̃", ipa("ils ont"))
        assertEquals("ʒe", ipa("j'ai"))
        assertEquals("ty ɛ", ipa("tu es"))
    }

    @Test
    fun `the introduction shows both tables with a play button for every form`() {
        val intro = DeckIntro.render(lesson.intro)
        assertFalse("no mark is left unrendered", intro.html.contains("[tts"))
        assertTrue(intro.playItems.all { it is PlayItem.Tts && it.locale == "fr_FR" })
        val spoken = intro.playItems.map { (it as PlayItem.Tts).text }
        // The 18 forms come first, in table order; the tie ‿ is never read aloud.
        assertEquals(lesson.notes.filter { it.noteTypeKey == "french-word" }.map { it.fields.getValue("Word") }, spoken.take(18))
        assertTrue(spoken.none { "‿" in it })
        for (phrase in listOf("tu", "tout", "ils sont", "ils ont", "On a faim.", "J'ai trente ans.", "J'ai faim.", "J'ai soif.", "J'ai froid.", "J'ai chaud.", "J'ai peur.")) {
            assertTrue("a play button for '$phrase'", phrase in spoken.drop(18))
        }
        assertEquals(2, Regex("<table class=\"forms\">").findAll(intro.html).count())
        assertTrue(intro.html.contains("vous<span class=\"tie\">‿</span>êtes"))
        assertTrue(intro.html.contains("/il.z‿ɔ̃/"))
    }

    // ---------- installing

    @Test
    fun `the lesson is added once, with its parent decks, cards and introduction`() = runTest {
        installer.installMissing(listOf(lesson))

        assertEquals(listOf("English", "Français", "Français::Grammaire", deckName), db.deckDao().all().map { it.name })
        val deck = lessonDeck()!!
        assertEquals(db.deckDao().byName("Français")!!.configId, deck.configId) // the preset of the deck above
        assertTrue(deck.description.contains("être and avoir"))
        assertEquals("", db.deckDao().byName("Français::Grammaire")!!.description)
        assertEquals(lesson.notes.size, db.noteDao().count())
        // 18 forms with a "say it" and a "listen" card, 18 sentences, 2 pairs with two cards each.
        assertEquals(18 * 2 + 18 + 2 * 2, db.cardDao().countInDeck(deck.id))
        assertEquals(setOf("fr-g01:3"), settings.installedLessons.first())

        installer.installMissing(listOf(lesson)) // the next app start
        assertEquals(lesson.notes.size, db.noteDao().count())
    }

    @Test
    fun `every card of the lesson renders, and has French audio where it should`() = runTest {
        installer.installMissing(listOf(lesson))
        val types = notes.noteTypes().associateBy { it.id }
        for (lessonNote in lesson.notes) {
            val note = db.noteDao().byGuid(lessonNote.guid)!!
            val type = types.getValue(note.noteTypeId)
            for (card in db.cardDao().ofNote(note.id)) {
                val faces = CardFaces.render(type, note.fields, card.ord, "fr_FR")!!
                val name = "${lessonNote.guid} card ${card.ord}"
                assertEquals(name, emptyList<String>(), faces.front.problems + faces.back.problems)
                val spoken = (faces.front.playItems + faces.back.playItems).filterIsInstance<PlayItem.Tts>()
                assertTrue("$name: audio", spoken.isNotEmpty() && spoken.all { it.locale == "fr_FR" && "{{" !in it.text })
                when (type.builtInKey) {
                    "french-word" -> {
                        val word = note.fields.getValue("Word")
                        if (card.ord == 0) { // say it: the English cue, no French and no audio before the answer
                            assertTrue(name, faces.front.html.contains(note.fields.getValue("Meaning")) && !faces.front.html.contains(">$word<"))
                            assertTrue(name, faces.front.playItems.isEmpty())
                            assertEquals(name, listOf(PlayItem.Tts("fr_FR", word)), faces.back.playItems)
                        } else { // listen: the audio, no text before the answer
                            assertEquals(name, listOf(PlayItem.Tts("fr_FR", word)), faces.front.playItems)
                            assertFalse(name, faces.front.html.contains(note.fields.getValue("Meaning")))
                        }
                        assertTrue(name, faces.back.html.contains(note.fields.getValue("IPA")))
                    }
                    "cloze" -> {
                        assertTrue(name, faces.front.html.contains("[...]") && faces.front.html.contains(note.fields.getValue("Meaning")))
                        assertTrue(name, faces.front.playItems.isEmpty())
                        val full = note.fields.getValue("Text").replace(Regex("""\{\{c1::([^}]+)\}\}"""), "$1").replace(' ', ' ')
                        assertEquals(name, listOf(PlayItem.Tts("fr_FR", full)), faces.back.playItems)
                    }
                    "minimal-pair" -> {
                        val heard = note.fields.getValue(if (card.ord == 0) "WordA" else "WordB")
                        assertEquals(name, listOf(PlayItem.Tts("fr_FR", heard)), faces.front.playItems)
                        // Without pictures, the two written options are shown.
                        assertTrue(name, faces.front.html.contains(note.fields.getValue("WordA")) && faces.front.html.contains(note.fields.getValue("WordB")))
                        assertFalse(name, faces.front.html.contains("they are") || faces.front.html.contains("they have"))
                        assertTrue(name, faces.back.html.contains(if (card.ord == 0) "they are" else "they have"))
                    }
                }
            }
        }
    }

    @Test
    fun `no lesson reads digits aloud - its French says times, prices and numbers in words`() = runTest {
        // A voice reads "21 h" or "4,99 $" its own way. The English and the notes show the digits.
        installer.installMissing(BuiltInLessons.All)
        val types = notes.noteTypes().associateBy { it.id }
        for (lesson in BuiltInLessons.All) {
            for (item in DeckIntro.render(lesson.intro).playItems.filterIsInstance<PlayItem.Tts>()) {
                assertFalse("${lesson.key} introduction: ${item.text}", item.text.any { it.isDigit() })
            }
            for (lessonNote in lesson.notes) {
                val note = db.noteDao().byGuid(lessonNote.guid)!!
                for (card in db.cardDao().ofNote(note.id)) {
                    val faces = CardFaces.render(types.getValue(note.noteTypeId), note.fields, card.ord, "fr_FR")!!
                    for (item in (faces.front.playItems + faces.back.playItems).filterIsInstance<PlayItem.Tts>()) {
                        assertFalse("${lessonNote.guid} card ${card.ord}: ${item.text}", item.text.any { it.isDigit() })
                    }
                }
            }
        }
    }

    /** The lesson's new cards in the order they are introduced, as "guid-end:ord". */
    private suspend fun newCardOrder(): List<String> =
        db.cardDao().inDecks(listOf(lessonDeck()!!.id))
            .filter { it.state == CardState.New }
            .sortedWith(compareBy({ it.due }, { it.id }))
            .map { "${db.noteDao().byId(it.noteId)!!.guid.removePrefix("remember:fr-g01:")}:${it.ord}" }

    @Test
    fun `every form is heard before it is said, and each pair follows both of its forms`() = runTest {
        installer.installMissing(listOf(lesson))
        val order = newCardOrder()
        assertEquals(58, order.size)
        for (form in lesson.notes.filter { it.noteTypeKey == "french-word" }) {
            val id = form.guid.removePrefix("remember:fr-g01:")
            assertTrue("$id: listen (1) before say it (0)", order.indexOf("$id:1") < order.indexOf("$id:0"))
        }
        assertEquals(order.indexOf("form-avoir-ils:0") + 1, order.indexOf("pair-ils:0"))
        assertEquals(order.indexOf("form-avoir-elles:0") + 1, order.indexOf("pair-elles:0"))
        assertTrue(order.indexOf("form-etre-ils:1") < order.indexOf("pair-ils:0"))
        assertTrue(order.indexOf("form-etre-elles:1") < order.indexOf("pair-elles:0"))
    }

    @Test
    fun `the first study day brings the être forms to listen to, then sentences`() = runTest {
        installer.installMissing(listOf(lesson))
        val study = StudyRepository(db, TestClock) { StudyCalendar(ZoneOffset.UTC, dayStartHour = 4) }
        val queue = study.queue(lessonDeck()!!.id)
        assertEquals(15, queue.newCards.size) // the "Français" preset
        val firstCards = queue.newCards.map { "${db.noteDao().byId(it.noteId)!!.guid.removePrefix("remember:fr-g01:")}:${db.cardDao().byId(it.id)!!.ord}" }
        val etre = listOf("je", "tu", "il", "elle", "on", "nous", "vous", "ils", "elles")
        assertEquals(etre.map { "form-etre-$it:1" } + (1..6).map { "cloze-etre-$it:0" }, firstCards)
        // The parent decks count the lesson's cards too.
        assertEquals(15, study.deckCounts().getValue(db.deckDao().byName("Français")!!.id).newCards)
    }

    /** Version 1, as on my phone since 2026-11-29: say-it first, pairs last, fewer sentences and notes, another intro. */
    private val firstVersion = lesson.copy(
        version = 1,
        intro = "<h2>être and avoir</h2><p>The first introduction.</p>",
        notes = (lesson.notes.filter { it.noteTypeKey != "minimal-pair" } + lesson.notes.filter { it.noteTypeKey == "minimal-pair" })
            .filter { it.since == 1 }
            .map { note -> note.copy(cardOrder = emptyList(), fields = if (note.noteTypeKey == "cloze") note.fields + ("Extra" to "") else note.fields) },
    )

    private suspend fun noteOf(id: String) = db.noteDao().byGuid("remember:fr-g01:$id")

    @Test
    fun `a new version adds its notes, updates the ones I did not edit and re-orders only unstudied cards`() = runTest {
        installer.installMissing(listOf(firstVersion))
        assertEquals("form-etre-je:0", newCardOrder().first())
        // I studied the first card, deleted one sentence and edited another.
        val studied = db.cardDao().ofNote(noteOf("form-etre-je")!!.id).first { it.ord == 0 }
            .copy(state = CardState.Review, due = TestClock.instant().plusSeconds(86_400), reps = 1)
        db.cardDao().update(studied)
        notes.deleteNote(noteOf("cloze-etre-8")!!.id)
        val mine = noteOf("cloze-etre-1")!!
        notes.updateNote(mine.id, mine.fields + ("Meaning" to "I'm a student."), listOf(lesson.tag))

        installer.installMissing(listOf(lesson)) // the app with version 3 starts
        assertEquals(setOf("fr-g01:1", "fr-g01:3"), settings.installedLessons.first())
        assertEquals(studied, db.cardDao().byId(studied.id)) // untouched
        assertNull(noteOf("cloze-etre-8")) // not brought back
        assertEquals(lesson.notes.size - 1, db.noteDao().count()) // the three new sentences were added
        val deckId = lessonDeck()!!.id
        for (id in listOf("cloze-etre-9", "cloze-avoir-8", "cloze-avoir-9")) {
            assertEquals(id, deckId, db.cardDao().ofNote(noteOf(id)!!.id).single().deckId)
        }
        // My edit stays; a note I didn't edit gets the new content, and its old content stays in the history.
        assertEquals("I'm a student.", noteOf("cloze-etre-1")!!.fields["Meaning"])
        assertEquals("", noteOf("cloze-etre-1")!!.fields["Extra"])
        val updated = noteOf("cloze-etre-3")!!
        assertTrue(updated.fields.getValue("Extra").contains("no article"))
        assertEquals(listOf("", updated.fields["Extra"]), db.noteDao().versionsOf(updated.id).map { it.fields["Extra"] }.reversed())
        assertTrue(noteOf("cloze-avoir-5")!!.fields.getValue("Extra").contains("deux‿enfants"))
        // The introduction was still the app's own, so it was replaced.
        assertEquals(lesson.intro, lessonDeck()!!.description)

        val order = newCardOrder()
        assertEquals(58 - 2, order.size) // without the studied card and the deleted sentence
        assertEquals(listOf("form-etre-je:1", "form-etre-tu:1", "form-etre-tu:0"), order.take(3))
        assertEquals(order.indexOf("cloze-avoir-2:0") + 1, order.indexOf("cloze-avoir-8:0"))
        assertEquals(order.indexOf("form-avoir-ils:0") + 1, order.indexOf("pair-ils:0"))

        installer.installMissing(listOf(lesson)) // later starts change nothing
        assertEquals(order, newCardOrder())
    }

    @Test
    fun `a new version keeps an introduction I changed`() = runTest {
        installer.installMissing(listOf(firstVersion))
        decks.setDescription(lessonDeck()!!.id, "my own notes")
        installer.installMissing(listOf(lesson))
        assertEquals("my own notes", lessonDeck()!!.description)
        assertEquals(lesson.notes.size, db.noteDao().count()) // the rest was updated
    }

    @Test
    fun `a new version does not bring back a lesson I deleted`() = runTest {
        installer.installMissing(listOf(firstVersion))
        decks.deleteDeck(lessonDeck()!!.id, withCards = true)
        installer.installMissing(listOf(lesson))
        assertNull(lessonDeck())
        assertEquals(0, db.noteDao().count())
        assertEquals(setOf("fr-g01:1", "fr-g01:3"), settings.installedLessons.first())
    }

    @Test
    fun `a lesson I deleted or changed is never brought back`() = runTest {
        installer.installMissing(listOf(lesson))
        val deck = lessonDeck()!!
        decks.setDescription(deck.id, "my own notes")
        installer.installMissing(listOf(lesson))
        assertEquals("my own notes", lessonDeck()!!.description)

        decks.deleteDeck(deck.id, withCards = true)
        installer.installMissing(listOf(lesson))
        assertNull(lessonDeck())
        assertEquals(0, db.noteDao().count())
    }

    @Test
    fun `notes that are already there are not added twice when the settings are lost`() = runTest {
        installer.installMissing(listOf(lesson))
        val before = db.cardDao().countInDeck(lessonDeck()!!.id)

        // New settings, same database: for example after restoring a backup of the database only.
        LessonInstaller(db, decks, notes, newSettings()).installMissing(listOf(lesson))
        assertEquals(lesson.notes.size, db.noteDao().count())
        assertEquals(before, db.cardDao().countInDeck(lessonDeck()!!.id))
        assertNotNull(lessonDeck())
    }

    @Test
    fun `the built-in lessons alone are no study of mine - an answer, a note of my own or an edit is`() = runTest {
        /** A new installation: the starter content and every built-in lesson, as after the first start. */
        suspend fun newInstallation(): RememberDatabase = testDatabase(starterContent = true).also { fresh ->
            LessonInstaller(fresh, DeckRepository(fresh, TestClock), NoteRepository(fresh, TestClock), newSettings()).installMissing()
        }
        suspend fun RememberDatabase.holdsMyStudy() = DeckRepository(this, TestClock).observeHoldsMyStudy().first()

        val fresh = newInstallation()
        assertTrue(fresh.noteDao().count() > 0)
        assertFalse("only the built-in lessons", fresh.holdsMyStudy())
        fresh.close()

        val answered = newInstallation()
        val card = answered.cardDao().ofNote(answered.noteDao().byId(1)!!.id).first()
        answered.reviewLogDao().insert(
            ReviewLogEntity(cardId = card.id, rating = Rating.Good, reviewedAt = TestNow, durationMs = 4200, stateBefore = CardState.New, stabilityAfter = 2.0, difficultyAfter = 5.0, scheduledDays = 1),
        )
        assertTrue("an answer", answered.holdsMyStudy())
        answered.close()

        for (source in listOf(NoteSource.Manual, NoteSource.Ai, NoteSource.Import)) {
            val added = newInstallation()
            val lessonNote = added.noteDao().byId(1)!!
            val deckId = added.cardDao().ofNote(lessonNote.id).first().deckId
            NoteRepository(added, TestClock).addNote(lessonNote.noteTypeId, deckId, lessonNote.fields, source = source) // no lesson tag
            assertTrue("a note of my own: $source", added.holdsMyStudy())
            added.close()
        }

        val edited = newInstallation()
        val lessonNote = edited.noteDao().byId(1)!!
        NoteRepository(edited, TestClock).updateNote(lessonNote.id, lessonNote.fields.mapValues { (_, value) -> "$value!" }, Tags.decode(lessonNote.tags))
        assertTrue("a lesson note I changed", edited.holdsMyStudy())
        edited.close()
    }

}

/**
 * Notes keep their content by field name, and my phone holds notes of these types since 2026-11-29.
 * So a field of a built-in type may never be removed or renamed without a database migration that moves
 * its content; a new field or a changed template needs a higher `builtInVersion`, which makes the app
 * update the stored type.
 */
class BuiltInNoteTypesFrozenTest {
    /**
     * Key → version and field names, as they are stored on my phone.
     *
     * History: french-word version 1 also had "MyPhoto" (between Picture and Audio). Version 2 removed it;
     * database migration 1 → 2 moved its content into "Picture" (`Migration1To2`, `Migration1To2Test`).
     */
    private val onMyPhone = mapOf(
        "basic" to (1 to "Front Back"),
        "basic-reverse" to (1 to "Front Back"),
        "french-word" to (2 to "Word Gender Meaning MeaningFa Picture Audio Sentence SentenceMeaning IPA Notes"),
        "minimal-pair" to (1 to "WordA MeaningA PictureA AudioA WordB MeaningB PictureB AudioB Note"),
        "phrase" to (1 to "Situation Phrase Example Audio Notes"),
        "cloze" to (1 to "Text Meaning Extra Audio"),
        "error-fix" to (1 to "Intended Correct MyAttempt Explanation Category"),
    )
    /** A fingerprint of everything in a type that the stored copy has: fields, templates, CSS. */
    private val contentOnMyPhone = mapOf(
        "basic" to FrozenContent.basic, "basic-reverse" to FrozenContent.basicReverse, "french-word" to FrozenContent.frenchWord,
        "minimal-pair" to FrozenContent.minimalPair, "phrase" to FrozenContent.phrase, "cloze" to FrozenContent.cloze, "error-fix" to FrozenContent.errorFix,
    )

    private fun fingerprint(type: io.github.hamidbahreini.remember.data.entities.NoteTypeEntity): String {
        val text = type.fields.joinToString("|") + "\n" + type.templates.joinToString("|") + "\n" + type.css + "\n" + type.kind
        return java.security.MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }.take(16)
    }

    @Test
    fun `no field of a built-in note type was removed or renamed`() {
        for (type in io.github.hamidbahreini.remember.data.seed.BuiltInNoteTypes.All) {
            val (_, fields) = onMyPhone.getValue(type.builtInKey!!)
            val now = type.fields.map { it.name }
            assertTrue("${type.name}: the fields ${fields.split(' ') - now.toSet()} are on my phone and must stay", now.containsAll(fields.split(' ')))
        }
    }

    @Test
    fun `a changed built-in note type has a higher version, so the app updates the stored copy`() {
        val changed = ArrayList<String>()
        for (type in io.github.hamidbahreini.remember.data.seed.BuiltInNoteTypes.All) {
            val (version, _) = onMyPhone.getValue(type.builtInKey!!)
            assertTrue("${type.name}: the version can only go up", type.builtInVersion >= version)
            if (type.builtInVersion == version && contentOnMyPhone.getValue(type.builtInKey) != fingerprint(type)) {
                changed += "${type.builtInKey} (fingerprint now ${fingerprint(type)})"
            }
        }
        assertEquals(
            "These types changed but kept their builtInVersion. Raise the version, then record it and the new fingerprint here.",
            emptyList<String>(), changed,
        )
    }

    private object FrozenContent {
        const val basic = "0b2f3eed4d2cdaa7"
        const val basicReverse = "661ae9332b971e4e"
        const val frenchWord = "18e1c60182dbcd27" // version 2; version 1 was d330eb5b5dfe4cd9
        const val minimalPair = "bef660cdab4f88f7"
        const val phrase = "bd3f82c6eb6c05d8"
        const val cloze = "7f267026362e283e"
        const val errorFix = "bb0fc3e2ab445246"
    }
}
