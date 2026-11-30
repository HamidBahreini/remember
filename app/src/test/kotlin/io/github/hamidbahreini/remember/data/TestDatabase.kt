package io.github.hamidbahreini.remember.data

import androidx.room.Room
import io.github.hamidbahreini.remember.data.db.StarterContent
import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.data.entities.CardEntity
import io.github.hamidbahreini.remember.data.entities.DeckConfigEntity
import io.github.hamidbahreini.remember.data.entities.DeckEntity
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.data.entities.FieldDef
import io.github.hamidbahreini.remember.data.entities.NoteEntity
import io.github.hamidbahreini.remember.data.entities.NoteTypeEntity
import org.robolectric.RuntimeEnvironment
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/** A fixed moment for tests. Database times have millisecond precision. */
val TestNow: Instant = Instant.parse("2026-03-10T10:00:00.123Z")
val TestClock: Clock = Clock.fixed(TestNow, ZoneOffset.UTC)

/** An in-memory database. With [starterContent] it starts like a new installation, otherwise empty. */
fun testDatabase(starterContent: Boolean = false): RememberDatabase =
    Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), RememberDatabase::class.java)
        .allowMainThreadQueries()
        .apply { if (starterContent) addCallback(StarterContent(TestClock)) }
        .build()

/** Inserts a preset, a deck, a note type, a note and one card, and returns their ids. */
class Fixture(val presetId: Long, val deckId: Long, val noteTypeId: Long, val noteId: Long, val cardId: Long)

suspend fun RememberDatabase.insertFixture(): Fixture {
    val presetId = deckConfigDao().insert(DeckConfigEntity(name = "Test preset"))
    val deckId = deckDao().insert(DeckEntity(name = "Test deck", language = DeckLanguage.French, configId = presetId, createdAt = TestNow))
    val noteTypeId = noteTypeDao().insert(NoteTypeEntity(name = "Test type", fields = listOf(FieldDef("Front"), FieldDef("Back")), templates = emptyList()))
    val noteId = noteDao().insert(
        NoteEntity(guid = "guid-1", noteTypeId = noteTypeId, fields = mapOf("Front" to "la pomme", "Back" to "سیب"), createdAt = TestNow, updatedAt = TestNow),
    )
    val cardId = cardDao().insert(CardEntity(noteId = noteId, ord = 0, deckId = deckId, due = TestNow))
    return Fixture(presetId, deckId, noteTypeId, noteId, cardId)
}
