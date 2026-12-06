package io.github.hamidbahreini.remember.ui

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.SavedStateHandle
import io.github.hamidbahreini.remember.data.TestClock
import io.github.hamidbahreini.remember.data.TestNow
import io.github.hamidbahreini.remember.data.backup.BackupAlerts
import io.github.hamidbahreini.remember.data.db.RememberDatabase
import io.github.hamidbahreini.remember.data.entities.DeckEntity
import io.github.hamidbahreini.remember.data.entities.DeckLanguage
import io.github.hamidbahreini.remember.data.repositories.DeckCounts
import io.github.hamidbahreini.remember.data.repositories.DeckRepository
import io.github.hamidbahreini.remember.data.repositories.StatsRepository
import io.github.hamidbahreini.remember.data.repositories.StudyCalendarProvider
import io.github.hamidbahreini.remember.data.repositories.StudyRepository
import io.github.hamidbahreini.remember.data.testDatabase
import io.github.hamidbahreini.remember.settings.AppSettings
import io.github.hamidbahreini.remember.ui.screens.deckoptions.DeckOptionsViewModel
import io.github.hamidbahreini.remember.ui.screens.deckoptions.PresetField
import io.github.hamidbahreini.remember.ui.screens.home.DeckNameProblem
import io.github.hamidbahreini.remember.ui.screens.home.DeckTree
import io.github.hamidbahreini.remember.ui.screens.home.ExamCountdown
import io.github.hamidbahreini.remember.ui.screens.home.HomeViewModel
import io.github.hamidbahreini.remember.srs.StudyCalendar
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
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

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class DeckScreensLogicTest {
    private lateinit var db: RememberDatabase
    private lateinit var decks: DeckRepository
    private lateinit var home: HomeViewModel
    private lateinit var settings: AppSettings

    @Before fun open() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        db = testDatabase(starterContent = true)
        decks = DeckRepository(db, TestClock)
        // A fresh settings file for every test.
        val settingsFile = File(RuntimeEnvironment.getApplication().cacheDir, "settings-${System.nanoTime()}.preferences_pb")
        settings = AppSettings(PreferenceDataStoreFactory.create { settingsFile })
        val calendars = StudyCalendarProvider { StudyCalendar(ZoneOffset.UTC, dayStartHour = 4) }
        val study = StudyRepository(db, TestClock, calendars)
        home = models.track(HomeViewModel(decks, study, settings, StatsRepository(db, study, settings, calendars, TestClock), TestClock, BackupAlerts(settings)))
    }

    private val models = TestViewModels()

    @After fun close() {
        models.finish()
        db.close()
        Dispatchers.resetMain()
    }

    private suspend fun deckId(name: String) = db.deckDao().byName(name)!!.id
    private suspend fun presetId(name: String) = db.deckConfigDao().byName(name)!!.id
    private suspend fun rows() = DeckTree.rows(db.deckDao().all(), emptyMap())
    private suspend fun options(deck: String): DeckOptionsViewModel =
        models.track(DeckOptionsViewModel(decks, SavedStateHandle(mapOf("deckId" to deckId(deck))))).also { model -> model.state.first { it.form != null } }

    // ---------- the deck list

    @Test
    fun `decks are listed as a tree, sub-decks under their deck`() {
        fun deck(id: Long, name: String) = DeckEntity(id = id, name = name, language = DeckLanguage.French, configId = 1, createdAt = TestNow)
        val counts = mapOf(2L to DeckCounts(newCards = 4, learning = 1, reviews = 9, total = 150))
        val rows = DeckTree.rows(
            listOf(deck(5, "français2"), deck(3, "Français::Verbes::Passé"), deck(1, "Français"), deck(4, "English"), deck(2, "Français::Verbes"), deck(6, "Old::Lost::Deck")),
            counts,
        )
        assertEquals(
            listOf("English" to 0, "Français" to 0, "Verbes" to 1, "Passé" to 2, "français2" to 0, "Old::Lost::Deck" to 0),
            rows.map { it.title to it.depth },
        )
        assertEquals(counts.getValue(2), rows[2].counts)
        assertEquals(0, rows[0].counts.total) // a deck without counts shows zeros
    }

    @Test
    fun `a new deck needs a usable name`() = runTest {
        val french = presetId("Français")
        assertEquals(DeckNameProblem.Empty, home.createDeck("  ", null, DeckLanguage.French, french))
        assertEquals(DeckNameProblem.HasSeparator, home.createDeck("A::B", null, DeckLanguage.French, french))
        assertEquals(DeckNameProblem.Taken, home.createDeck("english", null, DeckLanguage.English, french))
        assertEquals(2, db.deckDao().all().size)

        assertNull(home.createDeck(" Verbes ", "Français", DeckLanguage.French, french))
        assertEquals(DeckNameProblem.Taken, home.createDeck("Verbes", "Français", DeckLanguage.French, french))
        assertNull(home.createDeck("Verbes", "English", DeckLanguage.English, presetId("English"))) // the same title under another deck is fine
        assertEquals(listOf("English", "English::Verbes", "Français", "Français::Verbes"), db.deckDao().all().map { it.name })
    }

    @Test
    fun `renaming keeps a sub-deck under its deck`() = runTest {
        home.createDeck("Verbes", "Français", DeckLanguage.French, presetId("Français"))
        val verbs = rows().first { it.title == "Verbes" }

        assertNull(home.renameDeck(verbs, "Verbs"))
        assertEquals(listOf("English", "Français", "Français::Verbs"), db.deckDao().all().map { it.name })
        assertEquals(DeckNameProblem.Taken, home.renameDeck(rows().first { it.title == "Français" }, "English"))
        assertEquals(DeckNameProblem.Empty, home.renameDeck(rows().first { it.title == "Français" }, ""))
    }

    @Test
    fun `the home screen shows the decks with today's counts`() = runTest {
        home.createDeck("Verbes", "Français", DeckLanguage.French, presetId("Français"))
        val state = home.state.first { it.decks != null }
        assertEquals(listOf("English", "Français", "Verbes"), state.decks!!.map { it.title })
        assertEquals(listOf("English", "Français"), state.presets.map { it.name })
    }

    @Test
    fun `the exam date is remembered and counted down in calendar days`() = runTest {
        assertNull(home.state.first { it.decks != null }.exam)

        val today = TestNow.atZone(ZoneId.systemDefault()).toLocalDate()
        home.setExamDate(today.plusDays(200))
        val exam = home.state.first { it.exam != null }.exam!!
        assertEquals(200, exam.daysLeft)
        assertEquals(today.plusDays(200), settings.examDate.first())

        home.setExamDate(null)
        assertNull(home.state.first { it.decks != null && it.exam == null }.exam)

        assertEquals(0, ExamCountdown.until(today, today).daysLeft)
        assertEquals(-3, ExamCountdown.until(today.minusDays(3), today).daysLeft)
        assertEquals(365, ExamCountdown.until(LocalDate.of(2027, 3, 10), LocalDate.of(2026, 3, 10)).daysLeft)
    }

    // ---------- deck options

    @Test
    fun `I can change the new cards per day of my deck`() = runTest {
        val model = options("English")
        assertEquals("5", model.state.value.form!!.newPerDay)
        assertEquals(emptyList<String>(), model.state.value.sharedWith)
        assertFalse(model.state.value.changed)

        model.edit { it.copy(newPerDay = "8") }
        assertTrue(model.state.value.changed)
        assertTrue(model.save())
        assertEquals(8, db.deckConfigDao().byName("English")!!.newPerDay)
        assertEquals(15, db.deckConfigDao().byName("Français")!!.newPerDay)
    }

    @Test
    fun `a wrong value is marked and nothing is stored`() = runTest {
        val model = options("Français")
        model.edit { it.copy(newPerDay = "lots", retentionPercent = "50") }
        assertFalse(model.save())
        assertEquals(setOf(PresetField.NewPerDay, PresetField.Retention), model.state.value.wrongFields)
        assertEquals(15, db.deckConfigDao().byName("Français")!!.newPerDay)

        model.edit { it.copy(newPerDay = "20", retentionPercent = "90", name = "English") }
        assertEquals(emptySet<PresetField>(), model.state.value.wrongFields) // typing clears the marks
        assertFalse(model.save())
        assertTrue(model.state.value.nameTaken)
        assertEquals(15, db.deckConfigDao().byName("Français")!!.newPerDay)
    }

    @Test
    fun `a shared preset can be changed for all its decks or only for this one`() = runTest {
        home.createDeck("Verbes", "Français", DeckLanguage.French, presetId("Français"))

        var model = options("Français::Verbes")
        assertEquals("Français › Verbes", model.state.value.deckTitle)
        assertEquals(listOf("Français"), model.state.value.sharedWith)
        model.edit { it.copy(newPerDay = "3") }
        assertTrue(model.saveOnlyForThisDeck())
        // The copy is named after the deck; the shared preset is untouched.
        val copy = db.deckConfigDao().byName("Français › Verbes")!!
        assertEquals(3, copy.newPerDay)
        assertEquals(copy.id, db.deckDao().byName("Français::Verbes")!!.configId)
        assertEquals(15, db.deckConfigDao().byName("Français")!!.newPerDay)

        // Now back to the shared preset, changing it for both decks.
        model = options("Français::Verbes")
        assertEquals(emptyList<String>(), model.state.value.sharedWith)
        val shared = presetId("Français")
        model.selectPreset(shared)
        model.state.first { it.presetId == shared } // the preset is read in the background
        assertEquals(listOf("Français"), model.state.value.sharedWith)
        assertEquals("15", model.state.value.form!!.newPerDay)
        assertTrue(model.state.value.changed)
        model.edit { it.copy(newPerDay = "12") }
        assertTrue(model.save())
        assertEquals(12, db.deckConfigDao().byName("Français")!!.newPerDay)
        assertEquals(shared, db.deckDao().byName("Français::Verbes")!!.configId)
        assertEquals(3, db.deckConfigDao().byName("Français › Verbes")!!.newPerDay)
    }
}
