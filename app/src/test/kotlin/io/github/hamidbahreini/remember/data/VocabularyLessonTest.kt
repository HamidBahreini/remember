package io.github.hamidbahreini.remember.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.data.entities.ChangedBy
import io.github.hamidbahreini.remember.data.entities.MediaOrigin
import io.github.hamidbahreini.remember.data.repositories.AssetLessonMedia
import io.github.hamidbahreini.remember.data.repositories.DeckRepository
import io.github.hamidbahreini.remember.data.repositories.LessonInstaller
import io.github.hamidbahreini.remember.data.repositories.LessonMedia
import io.github.hamidbahreini.remember.data.repositories.NoteRepository
import io.github.hamidbahreini.remember.data.seed.BuiltInLessons
import io.github.hamidbahreini.remember.media.ImageImport
import io.github.hamidbahreini.remember.media.MediaFiles
import io.github.hamidbahreini.remember.media.MediaLibrary
import io.github.hamidbahreini.remember.review.template.CardFaces
import io.github.hamidbahreini.remember.review.template.DeckIntro
import io.github.hamidbahreini.remember.review.template.PlayItem
import io.github.hamidbahreini.remember.settings.AppSettings
import io.github.hamidbahreini.remember.srs.CardState
import io.github.hamidbahreini.remember.ui.screens.editor.FrenchGender
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** The vocabulary lesson "La maison et la vie quotidienne": thirty nouns, each with a picture that comes with the app. */
@RunWith(RobolectricTestRunner::class)
class VocabularyLessonTest {
    private lateinit var db: RememberDatabase
    private lateinit var decks: DeckRepository
    private lateinit var notes: NoteRepository
    private lateinit var settings: AppSettings
    private lateinit var files: MediaFiles
    private lateinit var library: MediaLibrary
    private lateinit var installer: LessonInstaller
    private val lesson = BuiltInLessons.MaisonVieQuotidienne
    private val deckName = "Français::Vocabulaire::01 La maison et la vie quotidienne"
    private val assets = File("src/main/assets") // tests run in the app module's folder

    @Before fun open() {
        val app = RuntimeEnvironment.getApplication()
        db = testDatabase(starterContent = true)
        decks = DeckRepository(db, TestClock)
        notes = NoteRepository(db, TestClock)
        settings = AppSettings(PreferenceDataStoreFactory.create { File(app.cacheDir, "vocabulary-${System.nanoTime()}.preferences_pb") })
        files = MediaFiles(app)
        files.directory.deleteRecursively()
        library = MediaLibrary(app, db, files, settings, TestClock)
        installer = LessonInstaller(db, decks, notes, settings, AssetLessonMedia(app, library))
    }

    @After fun close() { db.close() }

    private fun plain(html: String) = html.replace(Regex("<[^>]+>"), "")

    // ---------- the content

    @Test
    fun `thirty nouns, each with its article, gender, IPA, meaning and a sentence that uses it`() {
        assertEquals(30, lesson.notes.size)
        assertEquals("no word twice", 30, lesson.notes.map { it.fields.getValue("Word") }.toSet().size)
        assertEquals("no note twice", 30, lesson.notes.map { it.guid }.toSet().size)
        for (note in lesson.notes) {
            val f = note.fields
            val word = f.getValue("Word")
            assertEquals(word, "french-word", note.noteTypeKey)
            val article = Regex("^(le |la |l')").find(word)?.value
            assertTrue("$word: starts with le, la or l'", article != null)
            val noun = word.removePrefix(article!!)

            // The gender is set, and it is the one the article shows (l' doesn't show it).
            val gender = f.getValue("Gender")
            assertTrue("$word: gender", gender == FrenchGender.Masculine || gender == FrenchGender.Feminine)
            FrenchGender.fromArticle(word)?.let { assertEquals("$word: gender and article agree", it, gender) }

            // The IPA has the article too: /lə …/, /la …/, or /l…/ in one word after an elision.
            val ipa = f.getValue("IPA")
            when (article) {
                "le " -> assertTrue("$word: /$ipa/", ipa.startsWith("lə "))
                "la " -> assertTrue("$word: /$ipa/", ipa.startsWith("la "))
                else -> assertTrue("$word: /$ipa/", ipa.startsWith("l") && ' ' !in ipa)
            }
            assertFalse("$word: the IPA is stored without slashes", '/' in ipa)

            assertTrue("$word: meaning", f.getValue("Meaning").isNotBlank())
            val sentence = f.getValue("Sentence")
            val bold = Regex("<b>(.*?)</b>").find(sentence)?.groupValues?.get(1).orEmpty()
            assertTrue("$word: the noun is in bold in “$sentence”", bold.lowercase().contains(noun.lowercase()))
            assertTrue("$word: the sentence ends like a sentence", plain(sentence).last() in ".?!")
            assertTrue("$word: the sentence starts with a capital", plain(sentence).first().isUpperCase())
            assertTrue("$word: meaning of the sentence", f.getValue("SentenceMeaning").isNotBlank())
        }
    }

    @Test
    fun `French text has a non-breaking space before question and exclamation marks`() {
        val french = lesson.notes.map { it.fields.getValue("Sentence") } +
            Regex("""\[tts fr_FR:([^\]]+)]""").findAll(lesson.intro).map { it.groupValues[1] }
        for (text in french) assertFalse(text, Regex("""[^ ][?!]""").containsMatchIn(plain(text)))
        assertEquals(3, french.count { '?' in it })
    }

    @Test
    fun `every noun has its own picture among the app's files, and no picture is left over`() {
        val paths = lesson.notes.map { it.media.getValue("Picture") }
        assertEquals(30, paths.toSet().size)
        for (path in paths) {
            val file = File(assets, path)
            assertTrue("$path is missing", file.isFile)
            assertEquals("$path: a 256 × 256 PNG", 256 to 256, ImageImport.pngSize(file.readBytes()))
        }
        assertEquals(paths.map { it.substringAfterLast('/') }.sorted(), File(assets, "lessons/fr-v01").list()!!.sorted())
    }

    @Test
    fun `the introduction explains the articles and plays its examples`() {
        val intro = DeckIntro.render(lesson.intro)
        assertFalse("no mark is left unrendered", intro.html.contains("[tts"))
        val spoken = intro.playItems.map { (it as PlayItem.Tts).also { item -> assertEquals("fr_FR", item.locale) }.text }
        assertTrue(spoken.none { "‿" in it })
        for (phrase in listOf("le livre", "la porte", "l'eau", "l'homme", "les livres", "un livre", "une porte", "des livres", "un œuf", "les hommes", "des œufs")) {
            assertTrue("a play button for '$phrase'", phrase in spoken)
        }
        for (ending in listOf("-tion", "-sion", "-ette", "-ment", "-age", "-eau")) assertTrue(ending, intro.html.contains("<b>$ending</b>"))
        for (exception in listOf("le squelette", "la jument", "la plage", "la peau")) assertTrue(exception, intro.html.contains(exception))
    }

    // ---------- installing

    @Test
    fun `the lesson is added with its deck, its sixty cards and its thirty pictures`() = runTest {
        installer.installMissing(listOf(lesson))

        assertEquals(listOf("English", "Français", "Français::Vocabulaire", deckName), db.deckDao().all().map { it.name })
        val deck = db.deckDao().byName(deckName)!!
        assertEquals(db.deckDao().byName("Français")!!.configId, deck.configId)
        assertTrue(deck.description.contains("Always learn a noun with its article"))
        assertEquals(30, db.noteDao().count())
        assertEquals(60, db.cardDao().countInDeck(deck.id))
        assertEquals(setOf("fr-v01:${lesson.version}"), settings.installedLessons.first())

        for (lessonNote in lesson.notes) {
            val note = db.noteDao().byGuid(lessonNote.guid)!!
            val asset = lessonNote.media.getValue("Picture")
            val name = note.fields.getValue("Picture")
            assertEquals(LessonMedia.fileName(asset), name)
            assertTrue(name, name.matches(Regex("lesson-fr-v01-[a-z]+\\.png")))
            // The same file as the one that comes with the app, with a row that says where it is from.
            assertArrayEquals(name, File(assets, asset).readBytes(), File(files.directory, name).readBytes())
            val row = db.mediaDao().byFileName(name)!!
            assertEquals(name, Triple(MediaOrigin.Import, "image/png", 256 to 256), Triple(row.origin, row.mime, row.width to row.height))
            assertEquals(listOf("lesson-fr-v01"), io.github.hamidbahreini.remember.data.entities.Tags.decode(note.tags))
        }
        assertEquals(30, db.mediaDao().all().size)
        assertEquals("every picture is in use", 0, library.usage().unusedFiles)

        installer.installMissing(listOf(lesson)) // the next app start
        assertEquals(30, db.noteDao().count())
        assertEquals(30, db.mediaDao().all().size)
    }

    @Test
    fun `each word is heard first, and its picture card shows only the picture`() = runTest {
        installer.installMissing(listOf(lesson))
        val deck = db.deckDao().byName(deckName)!!
        val order = db.cardDao().inDecks(listOf(deck.id)).filter { it.state == CardState.New }.sortedWith(compareBy({ it.due }, { it.id }))
        assertEquals(60, order.size)
        // Note by note in the lesson's order, the listening card (1) before the picture card (0).
        assertEquals(lesson.notes.flatMap { listOf("${it.guid}:1", "${it.guid}:0") }, order.map { "${db.noteDao().byId(it.noteId)!!.guid}:${it.ord}" })

        val types = notes.noteTypes().associateBy { it.id }
        for (lessonNote in lesson.notes) {
            val note = db.noteDao().byGuid(lessonNote.guid)!!
            val type = types.getValue(note.noteTypeId)
            val word = note.fields.getValue("Word")
            val picture = note.fields.getValue("Picture")
            // Read aloud without the non-breaking space that French writes before a question mark.
            val sentence = plain(note.fields.getValue("Sentence")).replace('\u00A0', ' ')

            val say = CardFaces.render(type, note.fields, 0, "fr_FR")!!
            assertEquals(word, emptyList<Any>(), say.front.problems + say.back.problems)
            assertTrue("$word: the picture is the question", say.front.html.contains(picture))
            assertEquals("$word: the question is the picture alone, without a word", "", plain(say.front.html).trim())
            assertTrue(word, say.front.playItems.isEmpty())
            assertEquals(word, listOf(PlayItem.Tts("fr_FR", word), PlayItem.Tts("fr_FR", sentence)), say.back.playItems)
            assertTrue(word, say.back.html.contains("gender-${note.fields.getValue("Gender")}") && say.back.html.contains(note.fields.getValue("IPA")))

            val listen = CardFaces.render(type, note.fields, 1, "fr_FR")!!
            assertEquals(word, emptyList<Any>(), listen.front.problems + listen.back.problems)
            assertEquals(word, listOf(PlayItem.Tts("fr_FR", word)), listen.front.playItems)
            assertFalse("$word: only the sound", listen.front.html.contains(picture) || plain(listen.front.html).contains(note.fields.getValue("Meaning")))
            assertTrue(word, listen.back.html.contains(picture) && listen.back.html.contains(note.fields.getValue("Meaning")))
        }
    }

    @Test
    fun `a picture I replaced with my own stays mine when the lesson is updated`() = runTest {
        installer.installMissing(listOf(lesson))
        val apple = db.noteDao().byGuid("remember:fr-v01:word-pomme")!!
        File(files.directory, "my-apple.webp").apply { parentFile!!.mkdirs() }.writeText("my photo")
        notes.updateNote(apple.id, apple.fields + ("Picture" to "my-apple.webp"), listOf("lesson-fr-v01"), ChangedBy.User)

        // A later version of the lesson changes two meanings.
        val newer = lesson.copy(
            version = lesson.version + 1,
            notes = lesson.notes.map { if (it.guid.endsWith("word-pomme") || it.guid.endsWith("word-porte")) it.copy(fields = it.fields + ("Meaning" to "changed")) else it },
        )
        installer.installMissing(listOf(newer))

        val mine = db.noteDao().byGuid("remember:fr-v01:word-pomme")!!
        assertEquals("my-apple.webp", mine.fields["Picture"])
        assertEquals("apple", mine.fields["Meaning"]) // a note I edited is left as it is
        val door = db.noteDao().byGuid("remember:fr-v01:word-porte")!!
        assertEquals("changed", door.fields["Meaning"])
        assertEquals("lesson-fr-v01-porte.png", door.fields["Picture"])
        // The lesson's apple is still in the note's history, so the cleanup keeps its file.
        assertEquals(0, library.deleteUnused())
        assertTrue(File(files.directory, "lesson-fr-v01-pomme.png").isFile)
    }

    @Test
    fun `the lessons that come with the app are added side by side`() = runTest {
        installer.installMissing()
        assertEquals(
            listOf(
                "English", "Français", "Français::Grammaire", "Français::Grammaire::01 être & avoir (présent)",
                "Français::Grammaire::02 Les verbes en -er + ne … pas", "Français::Grammaire::03 Poser des questions",
                "Français::Grammaire::04 aller, faire, venir, prendre",
                "Français::Vocabulaire", deckName,
                "Français::Vocabulaire::02 Nombres, heure, jours et prix",
            ),
            db.deckDao().all().map { it.name },
        )
        assertEquals(BuiltInLessons.All.sumOf { it.notes.size }, db.noteDao().count())
        assertEquals(BuiltInLessons.All.map { "${it.key}:${it.version}" }.toSet(), settings.installedLessons.first())
    }
}
