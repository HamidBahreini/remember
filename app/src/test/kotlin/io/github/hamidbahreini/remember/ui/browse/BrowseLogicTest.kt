package io.github.hamidbahreini.remember.ui.browse

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.SavedStateHandle
import io.github.hamidbahreini.remember.ui.TestViewModels
import io.github.hamidbahreini.remember.data.TestClock
import io.github.hamidbahreini.remember.data.TestNow
import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.data.entities.ChangedBy
import io.github.hamidbahreini.remember.data.entities.ReviewLogEntity
import io.github.hamidbahreini.remember.data.entities.Tags
import io.github.hamidbahreini.remember.data.repositories.BrowseRepository
import io.github.hamidbahreini.remember.data.repositories.NoteRepository
import io.github.hamidbahreini.remember.data.repositories.StudyCalendarProvider
import io.github.hamidbahreini.remember.data.testDatabase
import io.github.hamidbahreini.remember.settings.AppSettings
import io.github.hamidbahreini.remember.srs.CardState
import io.github.hamidbahreini.remember.srs.Rating
import io.github.hamidbahreini.remember.srs.StudyCalendar
import io.github.hamidbahreini.remember.ui.screens.browse.BrowseMessage
import io.github.hamidbahreini.remember.ui.screens.browse.BrowseSort
import io.github.hamidbahreini.remember.ui.screens.browse.BrowseUiState
import io.github.hamidbahreini.remember.ui.screens.browse.BrowseViewModel
import io.github.hamidbahreini.remember.data.entities.CardFlag
import io.github.hamidbahreini.remember.ui.screens.browse.StateFilter
import java.io.File
import java.time.Duration
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Browse through its view model, with a real database. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class BrowseLogicTest {
    private lateinit var db: RememberDatabase
    private lateinit var notes: NoteRepository
    private lateinit var settings: AppSettings
    private var french = 0L
    private var english = 0L
    private val calendars = StudyCalendarProvider { StudyCalendar(ZoneOffset.UTC, dayStartHour = 4) }

    @Before fun open() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        settings = AppSettings(PreferenceDataStoreFactory.create { File(RuntimeEnvironment.getApplication().cacheDir, "browse-${System.nanoTime()}.preferences_pb") })
        db = testDatabase(starterContent = true)
        notes = NoteRepository(db, TestClock)
        notes.ensureBuiltInNoteTypes()
        french = db.deckDao().byName("Français")!!.id
        english = db.deckDao().byName("English")!!.id
    }

    private val models = TestViewModels()

    @After fun close() {
        models.finish()
        db.close()
        Dispatchers.resetMain()
    }

    private suspend fun typeId(key: String) = notes.noteTypes().first { it.builtInKey == key }.id

    private suspend fun word(word: String, meaning: String, tags: List<String> = emptyList()) =
        notes.addNote(typeId("french-word"), french, mapOf("Word" to word, "Meaning" to meaning), tags)

    private suspend fun basic(front: String, back: String) = notes.addNote(typeId("basic"), english, mapOf("Front" to front, "Back" to back))

    /** A view model with someone watching its state, as the screen does. */
    private fun TestScope.browse(deckId: Long = 0): BrowseViewModel {
        val model = models.track(BrowseViewModel(BrowseRepository(db, TestClock), settings, calendars, TestClock, SavedStateHandle(mapOf("deckId" to deckId))))
        backgroundScope.launch { model.state.collect {} }
        return model
    }

    private suspend fun BrowseViewModel.until(condition: (BrowseUiState) -> Boolean): BrowseUiState = state.first { !it.loading && condition(it) }

    private suspend fun BrowseViewModel.select(vararg noteIds: Long) {
        noteIds.forEach { toggle(it) }
        until { it.selected == noteIds.toSet() }
    }

    @Test
    fun `opened from a deck it lists that deck's notes, and search and filters narrow the list`() = runTest {
        val pomme = word("la pomme", "apple", listOf("food"))
        val chat = word("le chat", "cat")
        val hello = basic("hello", "bonjour")

        val model = browse(deckId = french)
        var state = model.until { it.rows.size == 2 }
        assertEquals(3, state.totalNotes)
        assertEquals(french, state.filter.deckId)
        assertEquals(listOf(chat, pomme), state.rows.map { it.id }) // newest first; both added at the same moment
        assertEquals(listOf("food"), state.tags)

        model.filterDeck(null)
        model.search("BONJOUR")
        state = model.until { it.filter.deckId == null && it.filter.text == "BONJOUR" }
        assertEquals(hello, state.rows.single().id)
        assertEquals("hello", state.rows.single().title)
        assertEquals("bonjour", state.rows.single().subtitle)

        model.search("")
        model.filterTag("food")
        assertEquals(listOf(pomme), model.until { it.filter.text == "" && it.filter.tag == "food" }.rows.map { it.id })
        model.clearFilters()
        model.filterState(StateFilter.Suspended)
        assertEquals(0, model.until { it.filter.tag == null && it.filter.state == StateFilter.Suspended }.rows.size)
        model.clearFilters()
        assertEquals(3, model.until { !it.filter.hasFilters }.rows.size)
    }

    @Test
    fun `move, tags, set aside and flag change every card of the selected notes`() = runTest {
        val pomme = word("la pomme", "apple", listOf("food"))
        val chat = word("le chat", "cat")
        val hello = basic("hello", "bonjour")
        val model = browse()
        model.until { it.rows.size == 3 }

        model.select(pomme, chat)
        model.move(english)
        assertEquals(BrowseMessage.Moved(2, "English"), model.until { it.message is BrowseMessage.Moved }.message)
        assertTrue(model.state.value.selected.isEmpty())
        assertEquals(setOf(english), db.cardDao().ofNotes(listOf(pomme, chat)).map { it.deckId }.toSet())
        model.messageShown()

        model.select(pomme, hello)
        model.addTags(" verb  food ")
        model.until { it.message is BrowseMessage.TagsChanged }
        assertEquals(listOf("food", "verb"), Tags.decode(db.noteDao().byId(pomme)!!.tags))
        assertEquals(listOf("verb", "food"), Tags.decode(db.noteDao().byId(hello)!!.tags))
        model.messageShown()

        model.select(pomme, hello)
        assertEquals(listOf("food", "verb"), model.state.value.selectionTags)
        model.removeTags(listOf("food"))
        model.until { it.message is BrowseMessage.TagsChanged }
        assertEquals(listOf("verb"), Tags.decode(db.noteDao().byId(pomme)!!.tags))
        assertEquals(listOf("verb"), Tags.decode(db.noteDao().byId(hello)!!.tags))
        model.messageShown()

        model.select(chat)
        assertFalse(model.state.value.selectionSuspended)
        model.setSuspended(true)
        model.until { it.message == BrowseMessage.Suspended(1, suspended = true) }
        assertTrue(db.cardDao().ofNote(chat).all { it.suspended })
        model.until { state -> state.rows.first { it.id == chat }.suspendedCards == 2 }
        model.messageShown()
        model.select(chat)
        assertTrue(model.state.value.selectionSuspended)
        model.setSuspended(false)
        model.until { it.message == BrowseMessage.Suspended(1, suspended = false) }
        assertFalse(db.cardDao().ofNote(chat).any { it.suspended })
        model.messageShown()

        model.select(hello, chat)
        model.setFlag(CardFlag.Green)
        model.until { it.message is BrowseMessage.FlagChanged }
        assertEquals(setOf(3), db.cardDao().ofNotes(listOf(hello, chat)).map { it.flag }.toSet())
        model.until { state -> state.rows.first { it.id == chat }.flag == CardFlag.Green }
        model.messageShown()
        model.select(chat)
        model.setFlag(null)
        model.until { it.message is BrowseMessage.FlagChanged }
        assertEquals(setOf(0), db.cardDao().ofNote(chat).map { it.flag }.toSet())
    }

    @Test
    fun `deleting can be undone exactly - cards with their schedules, history, and past answers`() = runTest {
        val pomme = word("la pomme", "apple")
        notes.updateNote(pomme, mapOf("Word" to "la pomme", "Meaning" to "an apple"), emptyList(), ChangedBy.User)
        val chat = word("le chat", "cat")
        val studied = db.cardDao().ofNote(pomme).first().copy(state = CardState.Review, due = TestNow.plus(Duration.ofDays(4)), stability = 5.0, difficulty = 4.0, reps = 3)
        db.cardDao().update(studied)
        val answer = db.reviewLogDao().insert(
            ReviewLogEntity(cardId = studied.id, rating = Rating.Good, reviewedAt = TestNow, durationMs = 2000, stateBefore = CardState.New, stabilityAfter = 5.0, difficultyAfter = 4.0, scheduledDays = 4),
        )
        val before = Triple(db.noteDao().byId(pomme), db.cardDao().ofNote(pomme), db.noteDao().versionsOf(pomme))

        val model = browse()
        model.until { it.rows.size == 2 }
        model.select(pomme)
        model.delete()
        assertEquals(BrowseMessage.Deleted(1), model.until { it.message is BrowseMessage.Deleted }.message)
        assertNull(db.noteDao().byId(pomme))
        assertEquals(emptyList<Any>(), db.cardDao().ofNote(pomme))
        assertEquals(1, db.reviewLogDao().count()) // the answer stays, without its card
        assertEquals(emptyList<Any>(), db.reviewLogDao().ofCard(studied.id))
        assertEquals(listOf(chat), model.until { it.rows.size == 1 }.rows.map { it.id })

        model.undoDelete()
        assertEquals(BrowseMessage.Restored(1), model.until { it.message is BrowseMessage.Restored }.message)
        assertEquals(before, Triple(db.noteDao().byId(pomme), db.cardDao().ofNote(pomme), db.noteDao().versionsOf(pomme)))
        assertEquals(listOf(answer), db.reviewLogDao().ofCard(studied.id).map { it.id })
        assertEquals(2, model.until { it.rows.size == 2 }.rows.size)
    }

    @Test
    fun `the order is remembered`() = runTest {
        word("le chat", "cat")
        word("à bientôt", "see you")
        val first = browse()
        assertEquals(BrowseSort.Newest, first.until { true }.sort)
        first.sortBy(BrowseSort.Alphabetical)
        assertEquals(listOf("à bientôt", "le chat"), first.until { it.sort == BrowseSort.Alphabetical }.rows.map { it.title })
        assertEquals(BrowseSort.Alphabetical, browse().until { true }.sort)
    }
}
