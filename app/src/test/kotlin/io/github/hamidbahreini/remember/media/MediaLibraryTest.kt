package io.github.hamidbahreini.remember.media

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import io.github.hamidbahreini.remember.data.TestClock
import io.github.hamidbahreini.remember.data.TestNow
import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.data.entities.ChangedBy
import io.github.hamidbahreini.remember.data.entities.MediaEntity
import io.github.hamidbahreini.remember.data.entities.MediaOrigin
import io.github.hamidbahreini.remember.data.repositories.NoteRepository
import io.github.hamidbahreini.remember.data.testDatabase
import io.github.hamidbahreini.remember.settings.AppSettings
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

/** Storing pictures and recordings, and removing the ones nothing uses (SPEC §5.5). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MediaLibraryTest {
    private lateinit var db: RememberDatabase
    private lateinit var files: MediaFiles
    private lateinit var library: MediaLibrary
    private lateinit var notes: NoteRepository

    @Before fun open() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val settings = AppSettings(PreferenceDataStoreFactory.create { File(app.cacheDir, "media-${System.nanoTime()}.preferences_pb") })
        db = testDatabase(starterContent = true)
        files = MediaFiles(app)
        files.directory.deleteRecursively()
        library = MediaLibrary(app, db, files, settings, TestClock)
        notes = NoteRepository(db, TestClock)
        notes.ensureBuiltInNoteTypes()
    }

    @After fun close() = db.close()

    private fun png(color: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).drawColor(color)
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    private fun stored(name: String) = File(files.directory, name)

    @Test
    fun `the same picture is stored once, and another one gets its own file`() = runTest {
        val first = library.addImage(png(Color.RED), MediaOrigin.Gallery)
        val again = library.addImage(png(Color.RED), MediaOrigin.Clipboard)
        val other = library.addImage(png(Color.BLUE), MediaOrigin.Camera)
        assertEquals(first, again)
        assertNotEquals(first, other)
        assertTrue(first.matches(Regex("img-[0-9a-f]{16}\\.webp")))
        assertTrue(stored(first).isFile)
        val rows = db.mediaDao().all()
        assertEquals(listOf(first, other), rows.map { it.fileName })
        assertEquals(MediaOrigin.Gallery, rows.first().origin) // where it first came from
        assertEquals("image/webp", rows.first().mime)
        assertEquals(64 to 48, rows.first().width to rows.first().height)
        assertFalse(files.directory.listFiles()!!.any { it.name.endsWith(".tmp") })
    }

    @Test
    fun `a picture the AI made becomes mine when I add the same picture myself, and never the other way`() = runTest {
        val name = library.addImage(png(Color.YELLOW), MediaOrigin.Ai)
        assertEquals(MediaOrigin.Ai, db.mediaDao().byFileName(name)!!.origin)
        assertEquals(name, library.addImage(png(Color.YELLOW), MediaOrigin.Clipboard))
        assertEquals(MediaOrigin.Clipboard, db.mediaDao().byFileName(name)!!.origin)
        assertEquals(name, library.addImage(png(Color.YELLOW), MediaOrigin.Ai))
        assertEquals(MediaOrigin.Clipboard, db.mediaDao().byFileName(name)!!.origin)
    }

    @Test
    fun `a recording is stored as an m4a file`() = runTest {
        val recording = library.incomingFile("m4a").apply { writeBytes("fake audio".toByteArray()) }
        val name = library.addRecording(recording)
        assertTrue(name.matches(Regex("rec-[0-9a-f]{16}\\.m4a")))
        assertEquals("fake audio", stored(name).readText())
        assertEquals(MediaOrigin.Recording to "audio/mp4", db.mediaDao().byFileName(name)!!.let { it.origin to it.mime })
    }

    @Test
    fun `cleanup removes only files that nothing uses, not even an older version of a note`() = runTest {
        val french = db.deckDao().byName("Français")!!
        val wordType = notes.noteTypes().first { it.builtInKey == "french-word" }.id
        val basicType = notes.noteTypes().first { it.builtInKey == "basic" }.id

        val oldPicture = library.addImage(png(Color.RED), MediaOrigin.Camera)
        val newPicture = library.addImage(png(Color.GREEN), MediaOrigin.Camera)
        val noteId = notes.addNote(wordType, french.id, mapOf("Word" to "la pomme", "Picture" to oldPicture))
        // The picture is replaced: only the note's history still has the old one.
        notes.updateNote(noteId, mapOf("Word" to "la pomme", "Picture" to newPicture), emptyList(), ChangedBy.User)
        // In the text of a field, and in a deck introduction.
        files.directory.resolve("inline.webp").writeText("x")
        notes.addNote(basicType, french.id, mapOf("Front" to "<img src=\"inline.webp\">", "Back" to "b"))
        files.directory.resolve("intro.m4a").writeText("x")
        db.deckDao().update(french.copy(description = "Écoute : [sound:intro.m4a]"))
        // A file of a note type (Anki's convention), a file nothing uses, and a row whose file is gone.
        files.directory.resolve("_logo.png").writeText("x")
        val unused = library.addImage(png(Color.BLUE), MediaOrigin.Gallery)
        db.mediaDao().insert(MediaEntity(fileName = "gone.webp", sha256 = "0".repeat(64), mime = "image/webp", origin = MediaOrigin.Gallery, createdAt = TestNow))

        val usage = library.usage()
        assertEquals(6, usage.files)
        assertEquals(1, usage.unusedFiles)
        assertEquals(stored(unused).length(), usage.unusedBytes)

        assertEquals(1, library.deleteUnused())
        assertFalse(stored(unused).exists())
        for (kept in listOf(oldPicture, newPicture, "inline.webp", "intro.m4a", "_logo.png")) assertTrue(kept, stored(kept).isFile)
        assertEquals(setOf(oldPicture, newPicture), db.mediaDao().all().map { it.fileName }.toSet())
        assertEquals(0, library.usage().unusedFiles)
    }
}
