package io.github.hamidbahreini.remember.ui.browse

import io.github.hamidbahreini.remember.data.entities.CardEntity
import io.github.hamidbahreini.remember.data.entities.DeckEntity
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.data.entities.NoteEntity
import io.github.hamidbahreini.remember.data.entities.Tags
import io.github.hamidbahreini.remember.data.seed.BuiltInNoteTypes
import io.github.hamidbahreini.remember.srs.CardState
import io.github.hamidbahreini.remember.srs.StudyCalendar
import io.github.hamidbahreini.remember.ui.screens.browse.BrowseFilter
import io.github.hamidbahreini.remember.ui.screens.browse.BrowseNote
import io.github.hamidbahreini.remember.ui.screens.browse.BrowseSearch
import io.github.hamidbahreini.remember.ui.screens.browse.BrowseSort
import io.github.hamidbahreini.remember.data.entities.CardFlag
import io.github.hamidbahreini.remember.ui.screens.browse.FlagFilter
import io.github.hamidbahreini.remember.ui.screens.browse.NoteStatus
import io.github.hamidbahreini.remember.ui.screens.browse.SearchText
import io.github.hamidbahreini.remember.ui.screens.browse.StateFilter
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Searching, filtering and sorting in Browse, without a database. */
class BrowseSearchTest {
    private val now = Instant.parse("2026-03-10T10:00:00Z")
    private val calendar = StudyCalendar(ZoneOffset.UTC, dayStartHour = 4)
    private val todayStart = calendar.dayStart(now)

    private val types = BuiltInNoteTypes.All.mapIndexed { index, type -> type.copy(id = index + 1L) }
    private fun type(key: String) = types.first { it.builtInKey == key }

    private val decks = listOf(
        DeckEntity(id = 1, name = "Français", language = DeckLanguage.French, configId = 1, createdAt = now),
        DeckEntity(id = 2, name = "Français::Grammaire", language = DeckLanguage.French, configId = 1, createdAt = now),
        DeckEntity(id = 3, name = "English", language = DeckLanguage.English, configId = 1, createdAt = now),
    )

    private var nextId = 1L
    private fun note(
        typeKey: String,
        fields: Map<String, String>,
        deckId: Long = 1,
        tags: List<String> = emptyList(),
        created: Instant = now.minus(Duration.ofDays(3)),
        cards: List<CardEntity.() -> CardEntity> = listOf({ this }),
    ): BrowseNote {
        val id = nextId++
        val type = type(typeKey)
        val entity = NoteEntity(
            id = id, guid = "g$id", noteTypeId = type.id, fields = type.fields.associate { it.name to "" } + fields,
            tags = Tags.encode(tags), createdAt = created, updatedAt = created,
        )
        val cardRows = cards.mapIndexed { ord, change -> CardEntity(id = id * 10 + ord, noteId = id, ord = ord, deckId = deckId, due = now).change() }
        return BrowseNote(entity, type, cardRows)
    }

    private fun search(notes: List<BrowseNote>, filter: BrowseFilter, sort: BrowseSort = BrowseSort.Newest) =
        BrowseSearch.apply(notes, filter, sort, decks, todayStart).map { it.id }

    @Test
    fun `a line shows the first text and the meaning, with a gap in brackets and without the gender`() {
        val word = note("french-word", mapOf("Word" to "la pomme", "Gender" to "f", "Meaning" to "apple"))
        assertEquals("la pomme", word.title)
        assertEquals("apple", word.subtitle)

        val gap = note("cloze", mapOf("Text" to "Je {{c1::suis}} étudiant<b>.</b>", "Meaning" to "I am a student."))
        assertEquals("Je [suis] étudiant.", gap.title)
        assertEquals("I am a student.", gap.subtitle)
    }

    @Test
    fun `search ignores accents, case, apostrophes and gap marks, and needs every word`() {
        val etre = note("cloze", mapOf("Text" to "Tu {{c1::es}} prêt ?", "Meaning" to "Are you ready?"))
        val avoir = note("french-word", mapOf("Word" to "j’ai", "Meaning" to "I have"))
        val coeur = note("basic", mapOf("Front" to "le cœur", "Back" to "heart"))
        val all = listOf(etre, avoir, coeur)

        assertEquals(listOf(etre.id), search(all, BrowseFilter(text = "PRET")))
        assertEquals(listOf(etre.id), search(all, BrowseFilter(text = "tu es")))
        assertEquals(listOf(avoir.id), search(all, BrowseFilter(text = "j'ai")))
        assertEquals(listOf(coeur.id), search(all, BrowseFilter(text = "coeur")))
        assertEquals(listOf(avoir.id), search(all, BrowseFilter(text = "have I")))
        assertEquals(emptyList<Long>(), search(all, BrowseFilter(text = "ready have")))
    }

    @Test
    fun `Persian text is found with Arabic letters and without the zero-width non-joiner`() {
        val word = note("french-word", mapOf("Word" to "je vais", "Meaning" to "I go", "MeaningFa" to "می‌روم، یکی"))
        assertTrue(SearchText.normalize("می‌روم، یکی").contains(SearchText.normalize("ميروم")))
        assertEquals(listOf(word.id), search(listOf(word), BrowseFilter(text = "يكي")))
    }

    @Test
    fun `a deck includes its sub-decks, and a tag must match exactly`() {
        val top = note("basic", mapOf("Front" to "a"), deckId = 1, tags = listOf("verb"))
        val sub = note("basic", mapOf("Front" to "b"), deckId = 2, tags = listOf("verbs"))
        val english = note("basic", mapOf("Front" to "c"), deckId = 3)
        val all = listOf(top, sub, english)

        assertEquals(setOf(top.id, sub.id), search(all, BrowseFilter(deckId = 1)).toSet())
        assertEquals(listOf(sub.id), search(all, BrowseFilter(deckId = 2)))
        assertEquals(listOf(top.id), search(all, BrowseFilter(tag = "verb")))
    }

    @Test
    fun `state and flag must hold for the same card, and set-aside cards count only as set aside`() {
        val fresh = note("basic", mapOf("Front" to "new"))
        val learning = note("basic", mapOf("Front" to "learning"), cards = listOf({ copy(state = CardState.Relearning) }))
        val mixed = note(
            "basic-reverse", mapOf("Front" to "mixed", "Back" to "x"),
            cards = listOf({ copy(state = CardState.Review, flag = 1) }, { copy(suspended = true) }),
        )
        val all = listOf(fresh, learning, mixed)

        assertEquals(listOf(fresh.id), search(all, BrowseFilter(state = StateFilter.New)))
        assertEquals(listOf(learning.id), search(all, BrowseFilter(state = StateFilter.Learning)))
        assertEquals(listOf(mixed.id), search(all, BrowseFilter(state = StateFilter.Review)))
        assertEquals(listOf(mixed.id), search(all, BrowseFilter(state = StateFilter.Suspended)))
        assertEquals(listOf(mixed.id), search(all, BrowseFilter(flag = FlagFilter.Any)))
        assertEquals(listOf(mixed.id), search(all, BrowseFilter(flag = FlagFilter.Only(CardFlag.Red))))
        assertEquals(emptyList<Long>(), search(all, BrowseFilter(flag = FlagFilter.Only(CardFlag.Blue))))
        // The flagged card is not the set-aside one.
        assertEquals(emptyList<Long>(), search(all, BrowseFilter(state = StateFilter.Suspended, flag = FlagFilter.Any)))
    }

    @Test
    fun `added today starts at the study day's start, and no picture means a picture field left empty`() {
        val yesterday = note("basic", mapOf("Front" to "old"), created = todayStart.minusSeconds(1))
        val today = note("basic", mapOf("Front" to "new"), created = todayStart)
        val withPicture = note("french-word", mapOf("Word" to "le chat", "Picture" to "cat.webp"))
        val withPhoto = note("french-word", mapOf("Word" to "le chien", BuiltInNoteTypes.MyPhotoField to "dog.webp"))
        val without = note("french-word", mapOf("Word" to "la maison"))
        val all = listOf(yesterday, today, withPicture, withPhoto, without)

        assertEquals(listOf(today.id), search(all, BrowseFilter(addedToday = true)))
        assertEquals(listOf(without.id), search(all, BrowseFilter(noPicture = true)))
        assertFalse(without.hasPicture)
        assertTrue(today.hasPicture) // a basic note can't have a picture: it is not "missing" one
    }

    @Test
    fun `sorting`() {
        val b = note("basic", mapOf("Front" to "Bonjour"), created = now.minusSeconds(30), cards = listOf({ copy(state = CardState.Review, due = now.plus(Duration.ofDays(5))) }))
        val a = note("basic", mapOf("Front" to "à bientôt"), created = now.minusSeconds(20), cards = listOf({ copy(due = now.plusMillis(2)) }))
        val c = note("basic", mapOf("Front" to "chat"), created = now.minusSeconds(10), cards = listOf({ copy(state = CardState.Learning, due = now) }))
        val set = note("basic", mapOf("Front" to "ça"), created = now.minusSeconds(40), cards = listOf({ copy(suspended = true) }))
        val all = listOf(a, b, c, set)

        assertEquals(listOf(c.id, a.id, b.id, set.id), search(all, BrowseFilter(), BrowseSort.Newest))
        assertEquals(listOf(set.id, b.id, a.id, c.id), search(all, BrowseFilter(), BrowseSort.Oldest))
        assertEquals(listOf(a.id, b.id, set.id, c.id), search(all, BrowseFilter(), BrowseSort.Alphabetical))
        // Started cards by due date, then new cards in their order, then notes that are all set aside.
        assertEquals(listOf(c.id, b.id, a.id, set.id), search(all, BrowseFilter(), BrowseSort.Due))
    }

    @Test
    fun `status of a note`() {
        assertEquals(NoteStatus.New, note("basic", mapOf("Front" to "x")).status(calendar, now))
        assertEquals(NoteStatus.Suspended, note("basic", mapOf("Front" to "x"), cards = listOf({ copy(suspended = true) })).status(calendar, now))
        val overdue = note("basic", mapOf("Front" to "x"), cards = listOf({ copy(state = CardState.Review, due = now.minus(Duration.ofDays(2))) }))
        assertEquals(NoteStatus.Due(0), overdue.status(calendar, now))
        // Due at 3:00 tomorrow is still today's study day (it starts at 4:00).
        val early = note("basic", mapOf("Front" to "x"), cards = listOf({ copy(state = CardState.Review, due = Instant.parse("2026-03-11T03:00:00Z")) }))
        assertEquals(NoteStatus.Due(0), early.status(calendar, now))
        val later = note("basic", mapOf("Front" to "x"), cards = listOf({ copy(state = CardState.Review, due = Instant.parse("2026-03-13T09:00:00Z")) }))
        assertEquals(NoteStatus.Due(3), later.status(calendar, now))
    }
}
